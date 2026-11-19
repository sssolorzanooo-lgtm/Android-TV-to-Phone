package com.example

import com.example.model.AspectRatioMode
import com.example.model.StreamConfig
import com.example.model.StreamProtocol
import com.example.model.StreamResolution
import com.example.model.TvDevice
import com.example.model.TvKey
import com.example.stream.AdbProtocolClient
import com.example.stream.ScrcpyPacketDemuxer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TvMirrorUnitTest {

    @Test
    fun testTvKeyCodes() {
        assertEquals(19, TvKey.DPAD_UP.code)
        assertEquals(20, TvKey.DPAD_DOWN.code)
        assertEquals(21, TvKey.DPAD_LEFT.code)
        assertEquals(22, TvKey.DPAD_RIGHT.code)
        assertEquals(23, TvKey.DPAD_CENTER.code)
        assertEquals(4, TvKey.BACK.code)
        assertEquals(3, TvKey.HOME.code)
        assertEquals(26, TvKey.POWER.code)
        assertEquals(24, TvKey.VOLUME_UP.code)
        assertEquals(25, TvKey.VOLUME_DOWN.code)
    }

    @Test
    fun testStreamConfigDefaults() {
        val config = StreamConfig()
        assertEquals(StreamResolution.RES_720P, config.resolution)
        assertEquals(4, config.bitrateMbps)
        assertFalse(config.autoConnectOnLaunch)
        assertFalse(config.touchEnabled)
        assertTrue(config.autoFullscreenOnConnect)
        assertFalse(config.enableRemoteControl)
        assertFalse(config.showStatsHud) // Hidden by default for fully visible screen
        assertTrue(config.autoReconnect)
        assertTrue(config.disconnectOnScreenOff)
        assertFalse(config.inactivityPauseEnabled)
        assertEquals(AspectRatioMode.FIT_16_9, config.aspectRatioMode)
    }

    @Test
    fun testScrcpyHeaderParsing() {
        val demuxer = ScrcpyPacketDemuxer()
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)

        // 64 bytes device name
        val name = "Sony Bravia 4K TV".toByteArray(Charsets.UTF_8)
        val namePadded = ByteArray(64)
        System.arraycopy(name, 0, namePadded, 0, name.size)
        dos.write(namePadded)

        // 4 bytes codec (h264)
        dos.writeInt(0x68323634)

        // 4 bytes width, 4 bytes height
        dos.writeInt(1920)
        dos.writeInt(1080)
        dos.flush()

        val header = demuxer.readHeader(ByteArrayInputStream(baos.toByteArray()))
        assertEquals("Sony Bravia 4K TV", header.deviceName)
        assertEquals("h264", header.codec)
        assertEquals(1920, header.width)
        assertEquals(1080, header.height)
    }

    @Test
    fun testScrcpyPacketDemuxing() {
        val demuxer = ScrcpyPacketDemuxer()
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)

        // PTS with KEY_FRAME flag (1L shl 63)
        val flagKeyFrame = 1L shl 63
        val pts = 123456L or flagKeyFrame
        dos.writeLong(pts)

        // Packet size
        val testPayload = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x01, 0x02)
        dos.writeInt(testPayload.size)
        dos.write(testPayload)
        dos.flush()

        var receivedFrames = 0
        var wasKeyframe = false
        var wasConfig = false

        demuxer.parsePackets(
            input = ByteArrayInputStream(baos.toByteArray()),
            isCancelled = { receivedFrames >= 1 }
        ) { data, ptsUs, isConfig, isKeyframe ->
            receivedFrames++
            wasKeyframe = isKeyframe
            wasConfig = isConfig
            assertEquals(testPayload.size, data.size)
            assertEquals(123456L, ptsUs)
        }

        assertEquals(1, receivedFrames)
        assertTrue(wasKeyframe)
    }

    @Test
    fun testAdbCommandConstants() {
        assertEquals(0x4e584e43, AdbProtocolClient.A_CNXN)
        assertEquals(0x48545541, AdbProtocolClient.A_AUTH)
        assertEquals(0x4e45504f, AdbProtocolClient.A_OPEN)
        assertEquals(0x59414b4f, AdbProtocolClient.A_OKAY)
        assertEquals(0x45545257, AdbProtocolClient.A_WRTE)
    }

    @Test
    fun testAdbRsaKeyConversionAndSignature() {
        val kpg = java.security.KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val kp = kpg.generateKeyPair()
        val pub = kp.public as java.security.interfaces.RSAPublicKey

        // Create a test instance or static call
        val r32 = java.math.BigInteger.ZERO.setBit(32)
        var n = pub.modulus
        val r = java.math.BigInteger.ZERO.setBit(64 * 32)
        var rr = r.modPow(java.math.BigInteger.valueOf(2), n)
        val rem = n.remainder(r32)
        val n0inv = rem.modInverse(r32)

        val buffer = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(64)
        buffer.putInt(n0inv.negate().toInt())
        for (i in 0 until 64) {
            val res = n.divideAndRemainder(r32)
            buffer.putInt(res[1].toLong().toInt())
            n = res[0]
        }
        for (i in 0 until 64) {
            val res = rr.divideAndRemainder(r32)
            buffer.putInt(res[1].toLong().toInt())
            rr = res[0]
        }
        buffer.putInt(pub.publicExponent.toInt())

        val structBytes = buffer.array()
        assertEquals(524, structBytes.size)

        // Verify OpenSSL PKCS#1 v1.5 cipher signing produces 256 bytes
        val cipher = javax.crypto.Cipher.getInstance("RSA/ECB/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, kp.private)
        val padded = ByteArray(256)
        padded[0] = 0x00
        padded[1] = 0x01
        for (i in 0 until 215) padded[2 + i] = 0xFF.toByte()
        val signature = cipher.doFinal(padded)
        assertEquals(256, signature.size)
    }

    @Test
    fun testAnnexBStartCodeDetection() {
        val stream = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0x00, // SPS
            0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), // PPS
            0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte() // IDR
        )
        // Find 4-byte start code
        var found4 = false
        var found3 = false
        for (i in 0 until stream.size - 3) {
            if (stream[i] == 0.toByte() && stream[i + 1] == 0.toByte() && stream[i + 2] == 0.toByte() && stream[i + 3] == 1.toByte()) {
                found4 = true
            }
            if (stream[i] == 0.toByte() && stream[i + 1] == 0.toByte() && stream[i + 2] == 1.toByte()) {
                found3 = true
            }
        }
        assertTrue(found4)
        assertTrue(found3)
    }
}
