package com.example.stream

import android.content.Context
import android.util.Base64
import android.util.Log
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

class AdbCrypto(context: Context) {
    companion object {
        private const val TAG = "AdbCrypto"
        const val KEY_LENGTH_BITS = 2048
        const val KEY_LENGTH_BYTES = KEY_LENGTH_BITS / 8 // 256 bytes
        const val KEY_LENGTH_WORDS = KEY_LENGTH_BYTES / 4 // 64 words
    }

    val keyPair: KeyPair

    init {
        val privFile = File(context.filesDir, "adb_key")
        val pubFile = File(context.filesDir, "adb_key.pub")

        keyPair = if (privFile.exists() && pubFile.exists()) {
            loadKeys(privFile, pubFile) ?: generateAndSave(privFile, pubFile)
        } else {
            generateAndSave(privFile, pubFile)
        }
    }

    private fun generateAndSave(privFile: File, pubFile: File): KeyPair {
        Log.d(TAG, "Generating new persistent 2048-bit RSA key for ADB authentication")
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(KEY_LENGTH_BITS)
        val kp = kpg.generateKeyPair()

        try {
            privFile.writeBytes(kp.private.encoded)
            pubFile.writeBytes(kp.public.encoded)
        } catch (e: Exception) {
            Log.w(TAG, "Could not save keys to disk: ${e.message}")
        }
        return kp
    }

    private fun loadKeys(privFile: File, pubFile: File): KeyPair? {
        return try {
            val kf = KeyFactory.getInstance("RSA")
            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
            val pub = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
            Log.d(TAG, "Loaded existing persistent ADB RSA key pair from storage")
            KeyPair(pub, priv)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load stored keys, regenerating: ${e.message}")
            null
        }
    }

    /**
     * Signs the ADB challenge token using standard OpenSSL RSA_sign formatting:
     * Prepares PKCS#1 v1.5 block with ASN.1 DigestInfo prefix, followed by the raw token digest,
     * and encrypts using RSA/ECB/NoPadding. adbd verifies this directly with RSA_verify().
     */
    fun sign(token: ByteArray): ByteArray {
        return try {
            val cipher = javax.crypto.Cipher.getInstance("RSA/ECB/NoPadding")
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, keyPair.private)

            val padded = ByteArray(256)
            padded[0] = 0x00
            padded[1] = 0x01

            val digestInfo = if (token.size == 32) {
                // SHA-256 DigestInfo prefix
                byteArrayOf(
                    0x30, 0x31, 0x30, 0x0d, 0x06, 0x09, 0x60, 0x86.toByte(),
                    0x48, 0x01, 0x65, 0x03, 0x04, 0x02, 0x01, 0x05, 0x00, 0x04, 0x20
                )
            } else {
                // SHA-1 DigestInfo prefix (standard ADB token challenge: 20 bytes)
                byteArrayOf(
                    0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
                    0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
                )
            }

            val padLen = 256 - 3 - digestInfo.size - token.size
            for (i in 0 until padLen) {
                padded[2 + i] = 0xFF.toByte()
            }
            padded[2 + padLen] = 0x00

            var offset = 3 + padLen
            System.arraycopy(digestInfo, 0, padded, offset, digestInfo.size)
            offset += digestInfo.size
            System.arraycopy(token, 0, padded, offset, token.size)

            cipher.doFinal(padded)
        } catch (e: Exception) {
            Log.w(TAG, "Cipher signing fallback: ${e.message}")
            val sig = Signature.getInstance("SHA1withRSA")
            sig.initSign(keyPair.private)
            sig.update(token)
            sig.sign()
        }
    }

    /**
     * Encodes the RSA public key into the custom Android mincrypt binary RSAPublicKey struct,
     * encodes it in standard Base64, appends the user@host identifier and null-terminates it.
     * This is the exact format required by Android adbd for "Always allow".
     */
    fun getAdbPublicKeyPayload(): ByteArray {
        val pubKey = keyPair.public as RSAPublicKey
        val converted = convertRsaPublicKeyToAdbFormat(pubKey)
        val encoded = Base64.encodeToString(converted, Base64.NO_WRAP)
        val fullString = "$encoded tvmirror@android\u0000"
        return fullString.toByteArray(Charsets.UTF_8)
    }

    /**
     * Converts a Java RSAPublicKey into Android's native RSAPublicKey struct:
     * struct RSAPublicKey {
     *     uint32_t len;                     // 64 (KEY_LENGTH_WORDS)
     *     uint32_t n0inv;                   // -1 / n[0] mod 2^32
     *     uint32_t n[KEY_LENGTH_WORDS];     // Modulus as little-endian words
     *     uint32_t rr[KEY_LENGTH_WORDS];    // Montgomery R^2 mod n as little-endian words
     *     uint32_t exponent;                // 65537 (e)
     * };
     */
    fun convertRsaPublicKeyToAdbFormat(pubkey: RSAPublicKey): ByteArray {
        val r32 = BigInteger.ZERO.setBit(32) // 2^32
        var n = pubkey.modulus
        val r = BigInteger.ZERO.setBit(KEY_LENGTH_WORDS * 32)
        var rr = r.modPow(BigInteger.valueOf(2), n)
        val rem = n.remainder(r32)
        val n0inv = rem.modInverse(r32)

        val myN = IntArray(KEY_LENGTH_WORDS)
        val myRr = IntArray(KEY_LENGTH_WORDS)

        for (i in 0 until KEY_LENGTH_WORDS) {
            val resN = n.divideAndRemainder(r32)
            myN[i] = resN[1].toLong().toInt()
            n = resN[0]

            val resRr = rr.divideAndRemainder(r32)
            myRr[i] = resRr[1].toLong().toInt()
            rr = resRr[0]
        }

        // Structure size: 4 + 4 + (64 * 4) + (64 * 4) + 4 = 524 bytes
        val buffer = ByteBuffer.allocate(524)
        buffer.order(ByteOrder.LITTLE_ENDIAN)

        buffer.putInt(KEY_LENGTH_WORDS)
        buffer.putInt(n0inv.negate().toInt())

        for (w in myN) {
            buffer.putInt(w)
        }
        for (w in myRr) {
            buffer.putInt(w)
        }

        buffer.putInt(pubkey.publicExponent.toInt())
        return buffer.array()
    }
}
