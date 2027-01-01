package com.example.stream

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.model.ConnectionState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class AdbProtocolClient(
    private val context: Context,
    private val crypto: AdbCrypto,
    private val onStateChanged: (ConnectionState, String) -> Unit,
    private val onVideoDataReceived: (ByteArray, Int, Int) -> Unit,
    private val onStreamReset: () -> Unit = {},
    private val onStreamStalled: (String) -> Unit = {}
) {
    companion object {
        private const val TAG = "AdbClient"

        // ADB commands (ASCII integers in little-endian)
        const val A_SYNC = 0x434e5953
        const val A_CNXN = 0x4e584e43
        const val A_AUTH = 0x48545541
        const val A_OPEN = 0x4e45504f
        const val A_OKAY = 0x59414b4f
        const val A_CLSE = 0x45534c43
        const val A_WRTE = 0x45545257

        const val AUTH_TYPE_TOKEN = 1
        const val AUTH_TYPE_SIGNATURE = 2
        const val AUTH_TYPE_RSAPUBLICKEY = 3

        const val ADB_VERSION = 0x01000000
        const val MAX_PAYLOAD = 256 * 1024
    }

    private var socket: Socket? = null
    private var inStream: InputStream? = null
    private var outStream: OutputStream? = null

    private val isRunning = AtomicBoolean(false)
    private val localIdCounter = AtomicInteger(1)
    private val lastVideoDataAtMs = AtomicLong(0L)

    private val isLegacyDevice: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O

    internal var readPollTimeoutMs: Int = if (isLegacyDevice) 2_500 else 4_000
    internal var videoStallTimeoutMs: Long = if (isLegacyDevice) 5_000L else 10_000L
    internal var probeTimeoutMs: Long = if (isLegacyDevice) 2_500L else 4_000L

    private var videoStreamLocalId = -1
    private var videoStreamRemoteId = -1

    private var controlStreamLocalId = -1
    private var controlStreamRemoteId = -1
    private var probeStreamLocalId = -1

    private class PendingQuery(
        val deferred: CompletableDeferred<String?> = CompletableDeferred(),
        val buffer: ByteArrayOutputStream = ByteArrayOutputStream(),
        @Volatile var remoteId: Int = -1
    )

    private val pendingQueries = ConcurrentHashMap<Int, PendingQuery>()
    private val maxQueryBytes = 64 * 1024

    var tvDeviceName: String = "Android TV"
        private set

    data class AdbMessage(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val length: Int,
        val checksum: Int,
        val magic: Int,
        val payload: ByteArray
    )

    suspend fun connectAndStream(
        ip: String,
        port: Int = 5555,
        width: Int = 1280,
        height: Int = 720,
        bitrateMbps: Int = 4
    ) = withContext(Dispatchers.IO) {
        try {
            onStateChanged(ConnectionState.CONNECTING, "Connecting to $ip:$port...")
            Log.d(TAG, "Opening socket to $ip:$port")
            val s = Socket()
            s.tcpNoDelay = true
            s.keepAlive = true
            s.receiveBufferSize = 1024 * 1024
            s.connect(InetSocketAddress(ip, port), 4000)
            socket = s
            inStream = s.getInputStream()
            outStream = s.getOutputStream()
            isRunning.set(true)
            var stalledOut = false

            // Step 1: Send CNXN handshake
            val systemIdentity = "host::features=cmd,shell_v2,stat_v2\u0000".toByteArray(Charsets.UTF_8)
            sendMessage(A_CNXN, ADB_VERSION, MAX_PAYLOAD, systemIdentity)

            // Step 2: Handle handshake & two-phase authentication loop
            var authenticated = false
            var sentSignature = false

            while (isRunning.get() && !authenticated) {
                val msg = readMessage() ?: break
                when (msg.command) {
                    A_AUTH -> {
                        if (msg.arg0 == AUTH_TYPE_TOKEN) {
                            if (!sentSignature) {
                                // Phase 1: Try signing token with persistent RSA private key.
                                // If user clicked "Always allow" before, adbd recognizes this signature
                                // and responds with A_CNXN immediately with NO popup on the TV!
                                Log.d(TAG, "Received AUTH challenge. Signing with persistent private key...")
                                val signature = crypto.sign(msg.payload)
                                sendMessage(A_AUTH, AUTH_TYPE_SIGNATURE, 0, signature)
                                sentSignature = true
                            } else {
                                // Phase 2: Signature was rejected (new device or key not saved in TV yet).
                                // Send Android mincrypt RSAPublicKey struct so the TV displays the authorization prompt.
                                Log.d(TAG, "Signature not recognized. Requesting authorization on TV screen...")
                                onStateChanged(
                                    ConnectionState.AUTHENTICATING,
                                    "Please check 'Always allow' on your TV screen and click OK"
                                )
                                val pubKeyPayload = crypto.getAdbPublicKeyPayload()
                                sendMessage(A_AUTH, AUTH_TYPE_RSAPUBLICKEY, 0, pubKeyPayload)
                            }
                        }
                    }
                    A_CNXN -> {
                        authenticated = true
                        val banner = String(msg.payload, Charsets.UTF_8)
                        tvDeviceName = extractDeviceModel(banner)
                        Log.d(TAG, "Successfully authenticated with TV: $banner")
                        onStateChanged(
                            ConnectionState.CONNECTED_STREAMING,
                            "Connected to $tvDeviceName ($ip)"
                        )
                    }
                    else -> {
                        Log.d(TAG, "Handshake message: ${msg.command}")
                    }
                }
            }

            if (!authenticated || !isRunning.get()) {
                onStateChanged(ConnectionState.ERROR, "Authentication timed out or failed")
                return@withContext
            }

            // Enable socket read timeout only AFTER auth so waiting for on-TV approval never times out
            try {
                s.soTimeout = readPollTimeoutMs
            } catch (_: Exception) {}

            // Step 3: Open an interactive control shell for instant TV remote navigation & commands
            controlStreamLocalId = localIdCounter.getAndIncrement()
            sendMessage(A_OPEN, controlStreamLocalId, 0, "shell:\u0000".toByteArray(Charsets.UTF_8))

            // Step 4: Clean any orphaned screenrecord from a prior session, then open binary-clean
            // video mirroring stream using ADB exec: (equivalent to adb exec-out) to avoid PTY corruption.
            val loopScript = "pkill -2 screenrecord 2>/dev/null || killall -2 screenrecord 2>/dev/null; sleep 0.1; while true; do screenrecord --output-format=h264 --size ${width}x${height} --bit-rate ${bitrateMbps * 1_000_000} --time-limit 180 - 2>/dev/null; sleep 0.1; done"
            var usedShellFallback = false
            var videoBytesReceived = 0L
            var probeSentAtMs = 0L
            var consecutiveZeroByteRestarts = 0
            lastVideoDataAtMs.set(System.currentTimeMillis())

            videoStreamLocalId = localIdCounter.getAndIncrement()
            sendMessage(A_OPEN, videoStreamLocalId, 0, "exec:$loopScript\u0000".toByteArray(Charsets.UTF_8))

            fun sendHeartbeatProbe(nowMs: Long) {
                probeSentAtMs = nowMs
                try {
                    if (controlStreamLocalId > 0 && controlStreamRemoteId > 0) {
                        sendMessage(
                            A_WRTE,
                            controlStreamLocalId,
                            controlStreamRemoteId,
                            "echo __TV_ALIVE__\n".toByteArray(Charsets.UTF_8)
                        )
                    } else {
                        probeStreamLocalId = localIdCounter.getAndIncrement()
                        sendMessage(
                            A_OPEN,
                            probeStreamLocalId,
                            0,
                            "shell:echo __TV_ALIVE__\u0000".toByteArray(Charsets.UTF_8)
                        )
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to send ADB heartbeat probe: ${e.message}")
                }
            }

            fun restartVideoCaptureInSocket() {
                probeSentAtMs = 0L
                consecutiveZeroByteRestarts++
                Log.w(TAG, "Restarting TV video capture stream inside active ADB session (#$consecutiveZeroByteRestarts)")
                onStreamReset()

                val prevLocalId = videoStreamLocalId
                val prevRemoteId = videoStreamRemoteId
                if (prevLocalId > 0 && prevRemoteId > 0) {
                    try {
                        sendMessage(A_CLSE, prevLocalId, prevRemoteId, ByteArray(0))
                    } catch (_: Exception) {}
                }
                if (controlStreamLocalId > 0 && controlStreamRemoteId > 0) {
                    try {
                        sendMessage(
                            A_WRTE,
                            controlStreamLocalId,
                            controlStreamRemoteId,
                            "pkill -2 screenrecord 2>/dev/null || killall -2 screenrecord 2>/dev/null\n".toByteArray(Charsets.UTF_8)
                        )
                    } catch (_: Exception) {}
                }

                videoStreamRemoteId = -1
                videoBytesReceived = 0L
                usedShellFallback = false
                lastVideoDataAtMs.set(System.currentTimeMillis())
                videoStreamLocalId = localIdCounter.getAndIncrement()
                sendMessage(A_OPEN, videoStreamLocalId, 0, "exec:$loopScript\u0000".toByteArray(Charsets.UTF_8))
            }

            // Step 5: Multiplexed Stream packet loop with stall detection & in-socket capture recovery
            while (isRunning.get()) {
                val msg = try {
                    readMessage() ?: break
                } catch (_: SocketTimeoutException) {
                    val now = System.currentTimeMillis()
                    if (probeSentAtMs > 0L && now - probeSentAtMs >= probeTimeoutMs) {
                        Log.w(TAG, "ADB heartbeat timed out after ${now - probeSentAtMs}ms; requesting silent refresh")
                        stalledOut = true
                        onStreamStalled("ADB heartbeat timed out")
                        break
                    }
                    val silenceMs = now - lastVideoDataAtMs.get()
                    if (silenceMs >= videoStallTimeoutMs) {
                        if (consecutiveZeroByteRestarts >= 2) {
                            Log.w(TAG, "Video stream remained silent across $consecutiveZeroByteRestarts in-socket restarts; requesting silent refresh")
                            stalledOut = true
                            onStreamStalled("TV capture stream stayed silent")
                            break
                        }
                        if (probeSentAtMs == 0L) {
                            sendHeartbeatProbe(now)
                        }
                    }
                    continue
                }

                val now = System.currentTimeMillis()
                when (msg.command) {
                    A_OKAY -> {
                        if (msg.arg1 == videoStreamLocalId) {
                            videoStreamRemoteId = msg.arg0
                            Log.d(TAG, "Video stream established: local=$videoStreamLocalId, remote=$videoStreamRemoteId")
                        } else if (msg.arg1 == controlStreamLocalId) {
                            controlStreamRemoteId = msg.arg0
                            Log.d(TAG, "Interactive control shell established: local=$controlStreamLocalId, remote=$controlStreamRemoteId")
                        } else if (msg.arg1 == probeStreamLocalId && probeSentAtMs > 0L) {
                            if (now - lastVideoDataAtMs.get() >= videoStallTimeoutMs) {
                                restartVideoCaptureInSocket()
                            } else {
                                probeSentAtMs = 0L
                            }
                        } else {
                            pendingQueries[msg.arg1]?.remoteId = msg.arg0
                        }
                    }
                    A_WRTE -> {
                        // Acknowledge this specific stream with its own remoteId (msg.arg0) and localId (msg.arg1)
                        sendMessage(A_OKAY, msg.arg1, msg.arg0, ByteArray(0))

                        // Pass video payload if received on video stream
                        if (msg.arg1 == videoStreamLocalId && msg.payload.isNotEmpty()) {
                            videoBytesReceived += msg.payload.size
                            lastVideoDataAtMs.set(now)
                            consecutiveZeroByteRestarts = 0
                            probeSentAtMs = 0L
                            onVideoDataReceived(msg.payload, 0, msg.payload.size)
                        } else if (pendingQueries.containsKey(msg.arg1)) {
                            val pending = pendingQueries[msg.arg1]
                            if (pending != null && msg.payload.isNotEmpty()) {
                                val remaining = maxQueryBytes - pending.buffer.size()
                                if (remaining > 0) {
                                    pending.buffer.write(msg.payload, 0, minOf(remaining, msg.payload.size))
                                }
                            }
                        } else if ((msg.arg1 == controlStreamLocalId || msg.arg1 == probeStreamLocalId) && probeSentAtMs > 0L) {
                            if (now - lastVideoDataAtMs.get() >= videoStallTimeoutMs) {
                                restartVideoCaptureInSocket()
                            } else {
                                probeSentAtMs = 0L
                            }
                        }
                    }
                    A_CLSE -> {
                        // Only handle closures for active primary streams; ignore old closed video stream IDs
                        if (msg.arg1 == videoStreamLocalId) {
                            if (!usedShellFallback && videoBytesReceived == 0L) {
                                Log.w(TAG, "ADB exec: stream closed before receiving video, falling back to raw shell")
                                usedShellFallback = true
                                videoStreamRemoteId = -1
                                videoStreamLocalId = localIdCounter.getAndIncrement()
                                val rawShellCmd = "shell:stty raw -echo 2>/dev/null; $loopScript\u0000"
                                sendMessage(A_OPEN, videoStreamLocalId, 0, rawShellCmd.toByteArray(Charsets.UTF_8))
                            } else if (msg.arg0 == videoStreamRemoteId || videoStreamRemoteId <= 0) {
                                Log.d(TAG, "TV closed video stream")
                                break
                            }
                        } else if (msg.arg1 == controlStreamLocalId) {
                            Log.d(TAG, "Control shell closed, reopening...")
                            controlStreamRemoteId = -1
                            controlStreamLocalId = localIdCounter.getAndIncrement()
                            sendMessage(A_OPEN, controlStreamLocalId, 0, "shell:\u0000".toByteArray(Charsets.UTF_8))
                        } else if (msg.arg1 == probeStreamLocalId) {
                            probeStreamLocalId = -1
                            if (probeSentAtMs > 0L) {
                                if (now - lastVideoDataAtMs.get() >= videoStallTimeoutMs) {
                                    restartVideoCaptureInSocket()
                                } else {
                                    probeSentAtMs = 0L
                                }
                            }
                        } else {
                            val completed = pendingQueries.remove(msg.arg1)
                            if (completed != null) {
                                val text = try {
                                    completed.buffer.toString(Charsets.UTF_8.name())
                                } catch (_: Exception) {
                                    null
                                }
                                completed.deferred.complete(text)
                            } else {
                                Log.d(TAG, "Command stream ${msg.arg1} completed")
                            }
                        }
                    }
                }

                // Also catch video stalls when non-video ADB traffic prevents SocketTimeoutException
                val silenceMs = System.currentTimeMillis() - lastVideoDataAtMs.get()
                if (silenceMs >= videoStallTimeoutMs && probeSentAtMs == 0L) {
                    if (consecutiveZeroByteRestarts >= 2) {
                        stalledOut = true
                        onStreamStalled("TV capture stream stayed silent")
                        break
                    }
                    sendHeartbeatProbe(System.currentTimeMillis())
                } else if (probeSentAtMs > 0L && System.currentTimeMillis() - probeSentAtMs >= probeTimeoutMs) {
                    stalledOut = true
                    onStreamStalled("ADB heartbeat timed out")
                    break
                }
            }

            if (isRunning.get() && !stalledOut) {
                onStateChanged(ConnectionState.DISCONNECTED, "Stream stopped")
            }
        } catch (e: java.net.SocketTimeoutException) {
            val isEmulator = isEmulatorEnvironment()
            val msg = if (isEmulator) {
                "Target TV ($ip:$port) is unreachable from the emulator's virtual network (10.0.2.x). Switch to Demo Mode to test mirroring!"
            } else {
                "Connection timed out to $ip:$port. Verify TV is powered on, on same Wi-Fi, and Wireless Debugging is enabled."
            }
            Log.w(TAG, "ADB timeout connecting to $ip:$port: ${e.message}")
            if (isRunning.get()) {
                onStateChanged(ConnectionState.ERROR, msg)
            }
        } catch (e: java.net.ConnectException) {
            Log.w(TAG, "ADB connection refused by $ip:$port: ${e.message}")
            if (isRunning.get()) {
                onStateChanged(ConnectionState.ERROR, "Connection refused by $ip:$port. Verify Wireless Debugging is enabled in TV Developer Options.")
            }
        } catch (e: java.net.NoRouteToHostException) {
            Log.w(TAG, "No route to host $ip:$port: ${e.message}")
            if (isRunning.get()) {
                onStateChanged(ConnectionState.ERROR, "No network route to $ip:$port. Make sure phone and TV are on the same Wi-Fi network.")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Connection error: ${e.message}")
            if (isRunning.get()) {
                onStateChanged(ConnectionState.ERROR, "Connection error: ${e.localizedMessage ?: "Failed to connect to TV"}")
            }
        } finally {
            close()
        }
    }

    suspend fun executeCommand(command: String) = withContext(Dispatchers.IO) {
        val s = socket ?: return@withContext
        if (s.isClosed || !isRunning.get()) return@withContext
        try {
            // If the persistent interactive control shell is active, send the command line directly to it
            val remoteShellId = controlStreamRemoteId
            val localShellId = controlStreamLocalId
            if (remoteShellId > 0 && localShellId > 0) {
                val cmdPayload = "$command\n".toByteArray(Charsets.UTF_8)
                synchronized(outStream ?: return@withContext) {
                    sendMessage(A_WRTE, localShellId, remoteShellId, cmdPayload)
                }
                Log.d(TAG, "Executed command in active shell: $command")
                return@withContext
            }

            // Fallback: Open a dedicated one-off command stream
            val cmdLocalId = localIdCounter.getAndIncrement()
            val cmdStr = "shell:$command\u0000"
            synchronized(outStream ?: return@withContext) {
                sendMessage(A_OPEN, cmdLocalId, 0, cmdStr.toByteArray(Charsets.UTF_8))
            }
            Log.d(TAG, "Dispatched command stream ($cmdLocalId): $command")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to execute command: ${e.message}")
        }
    }

    /**
     * Runs a lightweight read-only shell command on a dedicated multiplexed stream over the
     * existing ADB socket. Returns null on error, disconnect, or timeout without disrupting video.
     */
    suspend fun queryShell(command: String, timeoutMs: Long = 1_500L): String? = withContext(Dispatchers.IO) {
        val s = socket ?: return@withContext null
        if (s.isClosed || !isRunning.get()) return@withContext null
        val queryLocalId = localIdCounter.getAndIncrement()
        val pending = PendingQuery()
        pendingQueries[queryLocalId] = pending
        return@withContext try {
            val payload = "shell:$command\u0000".toByteArray(Charsets.UTF_8)
            sendMessage(A_OPEN, queryLocalId, 0, payload)
            val result = withTimeoutOrNull(timeoutMs) { pending.deferred.await() }
            if (result == null) {
                val remoteId = pending.remoteId
                if (remoteId > 0 && isRunning.get() && !s.isClosed) {
                    runCatching { sendMessage(A_CLSE, queryLocalId, remoteId, ByteArray(0)) }
                }
            }
            result
        } catch (e: Exception) {
            Log.w(TAG, "Query shell failed: ${e.message}")
            null
        } finally {
            pendingQueries.remove(queryLocalId)
        }
    }

    private fun isEmulatorEnvironment(): Boolean {
        return (android.os.Build.FINGERPRINT.startsWith("generic")
                || android.os.Build.FINGERPRINT.startsWith("unknown")
                || android.os.Build.MODEL.contains("google_sdk")
                || android.os.Build.MODEL.contains("Emulator")
                || android.os.Build.MODEL.contains("Android SDK built for x86")
                || android.os.Build.HARDWARE.contains("goldfish")
                || android.os.Build.HARDWARE.contains("ranchu"))
    }

    private fun extractDeviceModel(banner: String): String {
        return try {
            val parts = banner.split(";")
            for (p in parts) {
                if (p.startsWith("ro.product.model=")) {
                    return p.substringAfter("ro.product.model=")
                }
            }
            "Android TV"
        } catch (_: Exception) {
            "Android TV"
        }
    }

    private fun sendMessage(command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        val out = outStream ?: return
        val buffer = ByteBuffer.allocate(24 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(command)
        buffer.putInt(arg0)
        buffer.putInt(arg1)
        buffer.putInt(payload.size)

        // Checksum is unsigned byte sum
        var checksum = 0
        for (b in payload) {
            checksum += (b.toInt() and 0xFF)
        }
        buffer.putInt(checksum)
        buffer.putInt(command xor 0xFFFFFFFF.toInt())
        if (payload.isNotEmpty()) {
            buffer.put(payload)
        }

        synchronized(out) {
            out.write(buffer.array())
            out.flush()
        }
    }

    private fun readMessage(): AdbMessage? {
        val input = inStream ?: return null
        val header = ByteArray(24)
        var readTotal = 0
        while (readTotal < 24) {
            val count = input.read(header, readTotal, 24 - readTotal)
            if (count < 0) return null
            readTotal += count
        }

        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = buf.getInt()
        val arg0 = buf.getInt()
        val arg1 = buf.getInt()
        val length = buf.getInt()
        val checksum = buf.getInt()
        val magic = buf.getInt()

        val payload = if (length > 0) {
            if (length > 10 * 1024 * 1024) return null // Guard against corrupted frames
            val p = ByteArray(length)
            var pRead = 0
            while (pRead < length) {
                val c = input.read(p, pRead, length - pRead)
                if (c < 0) return null
                pRead += c
            }
            p
        } else {
            ByteArray(0)
        }

        return AdbMessage(command, arg0, arg1, length, checksum, magic, payload)
    }

    fun close() {
        isRunning.set(false)
        val socketToClose = socket
        val out = outStream
        val vLocal = videoStreamLocalId
        val vRemote = videoStreamRemoteId
        val cLocal = controlStreamLocalId
        val cRemote = controlStreamRemoteId

        socket = null
        inStream = null
        outStream = null
        videoStreamLocalId = -1
        videoStreamRemoteId = -1
        controlStreamLocalId = -1
        controlStreamRemoteId = -1

        pendingQueries.values.forEach { it.deferred.complete(null) }
        pendingQueries.clear()

        if (socketToClose != null) {
            Thread({
                try {
                    if (out != null && !socketToClose.isClosed) {
                        if (cLocal > 0 && cRemote > 0) {
                            val stopCmd = "pkill -2 screenrecord 2>/dev/null || killall -2 screenrecord 2>/dev/null\n"
                                .toByteArray(Charsets.UTF_8)
                            sendCloseSafeMessage(out, A_WRTE, cLocal, cRemote, stopCmd)
                            sendCloseSafeMessage(out, A_CLSE, cLocal, cRemote, ByteArray(0))
                        }
                        if (vLocal > 0 && vRemote > 0) {
                            sendCloseSafeMessage(out, A_CLSE, vLocal, vRemote, ByteArray(0))
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    try {
                        socketToClose.close()
                    } catch (_: Exception) {}
                }
            }, "AdbCloseThread").start()
        }
    }

    private fun sendCloseSafeMessage(out: OutputStream, command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        val buffer = ByteBuffer.allocate(24 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(command)
        buffer.putInt(arg0)
        buffer.putInt(arg1)
        buffer.putInt(payload.size)
        var checksum = 0
        for (b in payload) {
            checksum += (b.toInt() and 0xFF)
        }
        buffer.putInt(checksum)
        buffer.putInt(command xor 0xFFFFFFFF.toInt())
        if (payload.isNotEmpty()) {
            buffer.put(payload)
        }
        synchronized(out) {
            out.write(buffer.array())
            out.flush()
        }
    }
}
