package com.example.stream

import android.util.Log
import java.io.DataInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets

data class ScrcpyHeader(
    val deviceName: String,
    val codec: String,
    val width: Int,
    val height: Int
)

class ScrcpyPacketDemuxer {
    companion object {
        const val TAG = "ScrcpyDemuxer"
        const val FLAG_KEY_FRAME = 1L shl 63
        const val FLAG_CONFIG = 1L shl 62
        const val PTS_MASK = (1L shl 62) - 1
    }

    fun readHeader(input: InputStream): ScrcpyHeader {
        val dataIn = DataInputStream(input)

        // Read 64 bytes device name
        val nameBytes = ByteArray(64)
        dataIn.readFully(nameBytes)
        val nullIndex = nameBytes.indexOf(0.toByte()).let { if (it == -1) 64 else it }
        val deviceName = String(nameBytes, 0, nullIndex, StandardCharsets.UTF_8).trim()

        // Read 4 bytes codec
        val codecVal = dataIn.readInt()
        val codec = when (codecVal) {
            0x68323634, 0 -> "h264"
            0x68323635, 1 -> "h265"
            0x61763031, 2 -> "av1"
            else -> "h264"
        }

        // Read 4 bytes width, 4 bytes height
        val width = dataIn.readInt()
        val height = dataIn.readInt()

        Log.d(TAG, "Scrcpy Header -> Device: $deviceName, Codec: $codec, Dimensions: ${width}x${height}")
        return ScrcpyHeader(deviceName, codec, if (width > 0) width else 1280, if (height > 0) height else 720)
    }

    fun parsePackets(
        input: InputStream,
        isCancelled: () -> Boolean,
        onFrame: (data: ByteArray, ptsUs: Long, isConfig: Boolean, isKeyframe: Boolean) -> Unit
    ) {
        val dataIn = DataInputStream(input)
        while (!isCancelled()) {
            val ptsRaw = dataIn.readLong()
            val isConfig = (ptsRaw and FLAG_CONFIG) != 0L
            val isKeyframe = (ptsRaw and FLAG_KEY_FRAME) != 0L
            val ptsUs = ptsRaw and PTS_MASK

            val packetSize = dataIn.readInt()
            if (packetSize <= 0 || packetSize > 10 * 1024 * 1024) {
                Log.w(TAG, "Invalid packet size: $packetSize")
                break
            }

            val buffer = ByteArray(packetSize)
            dataIn.readFully(buffer)
            onFrame(buffer, ptsUs, isConfig, isKeyframe)
        }
    }
}
