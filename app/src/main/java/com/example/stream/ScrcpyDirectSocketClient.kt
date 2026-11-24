package com.example.stream

import android.util.Log
import com.example.model.ConnectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

class ScrcpyDirectSocketClient(
    private val onStateChanged: (ConnectionState, String) -> Unit,
    private val onVideoDataReceived: (ByteArray, Boolean, Boolean) -> Unit,
    private val onHeaderParsed: (ScrcpyHeader) -> Unit,
    private val onStreamStalled: (String) -> Unit = {}
) {
    companion object {
        private const val TAG = "ScrcpyClient"
    }

    private var videoSocket: Socket? = null
    private var controlSocket: Socket? = null
    private var controlOut: OutputStream? = null
    private val isRunning = AtomicBoolean(false)
    private val demuxer = ScrcpyPacketDemuxer()

    suspend fun connectAndStream(ip: String, port: Int = 27183) = withContext(Dispatchers.IO) {
        var streamingStarted = false
        try {
            onStateChanged(ConnectionState.CONNECTING, "Connecting to Scrcpy server at $ip:$port...")
            val s = Socket()
            s.tcpNoDelay = true
            s.keepAlive = true
            s.receiveBufferSize = 1024 * 1024
            s.connect(InetSocketAddress(ip, port), 5000)
            videoSocket = s
            isRunning.set(true)

            val input = s.getInputStream()
            onStateChanged(ConnectionState.CONNECTING, "Reading Scrcpy handshake header...")

            val header = demuxer.readHeader(input)
            onHeaderParsed(header)
            streamingStarted = true
            try {
                s.soTimeout = 12_000
            } catch (_: Exception) {}
            onStateChanged(ConnectionState.CONNECTED_STREAMING, "Streaming from ${header.deviceName} (${header.width}x${header.height})")

            demuxer.parsePackets(
                input = input,
                isCancelled = { !isRunning.get() }
            ) { data, _, isConfig, isKeyframe ->
                onVideoDataReceived(data, isConfig, isKeyframe)
            }

            if (isRunning.get()) {
                onStateChanged(ConnectionState.DISCONNECTED, "Scrcpy session completed")
            }
        } catch (e: java.net.SocketTimeoutException) {
            Log.w(TAG, "Scrcpy connection timeout: ${e.message}")
            if (isRunning.get()) {
                if (streamingStarted) {
                    onStreamStalled("Scrcpy video stream stalled")
                } else {
                    onStateChanged(ConnectionState.ERROR, "Scrcpy connection timed out to $ip:$port. Verify scrcpy-server is running on TV.")
                }
            }
        } catch (e: java.net.ConnectException) {
            Log.w(TAG, "Scrcpy connection refused by $ip:$port: ${e.message}")
            if (isRunning.get()) {
                onStateChanged(ConnectionState.ERROR, "Scrcpy port $port refused by $ip. Start scrcpy-server or use ADB mode (port 5555).")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Scrcpy connection error: ${e.message}")
            if (isRunning.get()) {
                onStateChanged(ConnectionState.ERROR, "Scrcpy error: ${e.localizedMessage ?: "Failed"}")
            }
        } finally {
            close()
        }
    }

    suspend fun sendKey(keyCode: Int) = withContext(Dispatchers.IO) {
        try {
            val out = controlOut ?: return@withContext
            // Scrcpy control message for key: type=0 (inject_keycode), action=0 (down), keycode, repeat, metastate
            val buf = ByteArray(14)
            buf[0] = 0 // TYPE_INJECT_KEYCODE
            buf[1] = 0 // AKEY_EVENT_ACTION_DOWN
            // Big endian keycode
            buf[2] = (keyCode shr 24).toByte()
            buf[3] = (keyCode shr 16).toByte()
            buf[4] = (keyCode shr 8).toByte()
            buf[5] = keyCode.toByte()
            synchronized(out) {
                out.write(buf)
                buf[1] = 1 // AKEY_EVENT_ACTION_UP
                out.write(buf)
                out.flush()
            }
        } catch (_: Exception) {}
    }

    fun close() {
        isRunning.set(false)
        try {
            videoSocket?.close()
            controlSocket?.close()
        } catch (_: Exception) {}
        videoSocket = null
        controlSocket = null
        controlOut = null
    }
}
