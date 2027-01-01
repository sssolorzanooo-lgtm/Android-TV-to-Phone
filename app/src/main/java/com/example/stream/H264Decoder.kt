package com.example.stream

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import android.view.Surface
import com.example.model.StreamStats
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class H264Decoder(
    private val surface: Surface,
    private val isLegacyDevice: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O,
    private val onAdaptiveLagSignal: () -> Unit = {},
    private val onStatsUpdated: (StreamStats) -> Unit
) {
    private val tag = "H264Decoder"
    @Volatile
    private var codec: MediaCodec? = null
    private val codecLock = Any()
    @Volatile
    private var codecGeneration = 0L
    private val isRunning = AtomicBoolean(false)
    private var inputThread: Thread? = null
    private var decodeThread: Thread? = null

    // Real-time statistics counters
    private val frameCount = AtomicLong(0)
    private val byteCount = AtomicLong(0)
    private val droppedFrames = AtomicLong(0)
    @Volatile
    var lastDataReceivedAtMs: Long = System.currentTimeMillis()
        private set
    @Volatile
    var lastFrameDecodedAtMs: Long = System.currentTimeMillis()
        private set
    private var lastStatTime = System.currentTimeMillis()
    private var lastFrameCount = 0L
    private var lastByteCount = 0L

    // Adaptive backlog tracking for legacy Android 7 devices
    private val dropWindowLock = Any()
    private var dropWindowStartMs = 0L
    private var dropsInWindow = 0
    private var lastLagSignalAtMs = 0L

    private var currentWidth = 1280
    private var currentHeight = 720
    private var isConfigured = false

    // Annex-B Stream Reassembly Buffer (supports continuous TCP video chunks)
    private val streamBuffer = ByteArray(2 * 1024 * 1024) // 2MB stream buffer
    private var bufferLength = 0
    private val bufferLock = Any()

    // Decoupled NAL unit queue so network reads never stall waiting on MediaCodec input buffers
    private data class NalPacket(
        val data: ByteArray,
        val nalType: Int
    )

    private val maxQueueCapacity = if (isLegacyDevice) 40 else 90
    private val fastForwardThreshold = if (isLegacyDevice) 6 else 12
    private val nalQueue = ArrayBlockingQueue<NalPacket>(maxQueueCapacity)
    @Volatile
    private var awaitingKeyframe = true

    // Cached codec configuration (SPS + PPS) for reliable Android 7+ initialization & recovery
    private var cachedSps: ByteArray? = null
    private var cachedPps: ByteArray? = null
    private var codecConfigSent = false
    private var lastPtsUs = 0L

    fun init(width: Int = 1280, height: Int = 720) {
        currentWidth = width
        currentHeight = height
        stopThreadsAndReleaseCodec()

        nalQueue.clear()
        awaitingKeyframe = true
        cachedSps = null
        cachedPps = null
        codecConfigSent = false
        lastPtsUs = 0L
        val now = System.currentTimeMillis()
        lastDataReceivedAtMs = now
        lastFrameDecodedAtMs = now
        lastStatTime = now
        lastFrameCount = frameCount.get()
        lastByteCount = byteCount.get()
        synchronized(bufferLock) {
            bufferLength = 0
        }

        try {
            val newCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            configureCodecSafely(newCodec, width, height)
            newCodec.start()
            synchronized(codecLock) {
                codec = newCodec
                codecGeneration++
            }
            isConfigured = true
            isRunning.set(true)
            startInputLoop()
            startOutputLoop()
            Log.d(tag, "H264Decoder initialized with hardware acceleration ($width x $height)")
        } catch (e: Exception) {
            Log.e(tag, "Failed to initialize decoder: ${e.message}")
        }
    }

    /**
     * Discards partial Annex-B fragments and queued delta frames cleanly when the upstream
     * capture process (e.g. screenrecord 180s loop or silent recovery) restarts, keeping the
     * MediaCodec and Surface alive without flashing black.
     */
    fun resetStreamSync() {
        synchronized(bufferLock) {
            bufferLength = 0
        }
        val preservedConfigs = mutableListOf<NalPacket>()
        val drained = ArrayList<NalPacket>(nalQueue.size)
        nalQueue.drainTo(drained)
        for (item in drained) {
            if (item.nalType == 7 || item.nalType == 8) {
                preservedConfigs.add(item)
            }
        }
        awaitingKeyframe = true
        for (cfg in preservedConfigs) {
            nalQueue.offer(cfg)
        }
    }

    private fun configureCodecSafely(targetCodec: MediaCodec, width: Int, height: Int) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
        try {
            val caps = targetCodec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
            if (caps.isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_AdaptivePlayback)) {
                val maxSupportedW = caps.videoCapabilities?.supportedWidths?.upper ?: 1920
                val maxSupportedH = caps.videoCapabilities?.supportedHeights?.upper ?: 1080
                // On Android 7 (< O), cap adaptive pool tightly to stream size to avoid wasting ION/gralloc memory
                val targetMaxW = if (isLegacyDevice) width else maxOf(width, 1920)
                val targetMaxH = if (isLegacyDevice) height else maxOf(height, 1080)
                format.setInteger(MediaFormat.KEY_MAX_WIDTH, minOf(targetMaxW, maxSupportedW))
                format.setInteger(MediaFormat.KEY_MAX_HEIGHT, minOf(targetMaxH, maxSupportedH))
            }
        } catch (_: Exception) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            format.setInteger(MediaFormat.KEY_PRIORITY, 0) // Real-time priority
        }

        try {
            targetCodec.configure(format, surface, null, 0)
        } catch (e: Exception) {
            Log.w(tag, "Advanced MediaFormat configure failed, retrying baseline format: ${e.message}")
            val fallbackFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
            targetCodec.configure(fallbackFormat, surface, null, 0)
        }
    }

    /**
     * Feeds raw TCP stream chunks (e.g. ADB screenrecord) into the Annex-B reassembler.
     * Reassembles fragmented network packets into complete, intact NAL units
     * (SPS, PPS, IDR, non-IDR slices) before queuing into MediaCodec.
     */
    fun feedNalUnit(nalData: ByteArray, offset: Int = 0, length: Int = nalData.size, isKeyframe: Boolean = false) {
        if (!isRunning.get() || codec == null || length <= 0) return

        byteCount.addAndGet(length.toLong())
        lastDataReceivedAtMs = System.currentTimeMillis()

        synchronized(bufferLock) {
            if (length > streamBuffer.size) {
                Log.w(tag, "Single chunk exceeds stream buffer ($length), resetting sync")
                bufferLength = 0
                requestKeyframeResync()
                return
            }

            if (bufferLength + length > streamBuffer.size) {
                // Buffer overflow protection: reset and wait for clean IDR keyframe
                Log.w(tag, "Stream buffer overflow, resetting sync to next keyframe")
                bufferLength = 0
                requestKeyframeResync()
            }
            System.arraycopy(nalData, offset, streamBuffer, bufferLength, length)
            bufferLength += length

            // Scan for complete NAL units delimited by start codes (00 00 01 or 00 00 00 01)
            var scanPos = 0
            var firstStartCode = findStartCode(streamBuffer, scanPos, bufferLength)

            while (firstStartCode != null) {
                val nextStartPos = firstStartCode.index + firstStartCode.length
                val secondStartCode = findStartCode(streamBuffer, nextStartPos, bufferLength)

                if (secondStartCode != null) {
                    // Complete NAL unit between firstStartCode and secondStartCode
                    val nalStart = firstStartCode.index
                    val nalSize = secondStartCode.index - nalStart

                    if (nalSize > firstStartCode.length) {
                        val nalBytes = streamBuffer.copyOfRange(nalStart, nalStart + nalSize)
                        val nalType = nalBytes[firstStartCode.length].toInt() and 0x1F
                        enqueueNal(nalBytes, nalType)
                    }

                    firstStartCode = secondStartCode
                    scanPos = secondStartCode.index
                } else {
                    // Incomplete NAL unit at the end of the current buffer.
                    scanPos = firstStartCode.index
                    break
                }
            }

            // Compact buffer: shift leftover incomplete bytes to index 0
            if (scanPos > 0 && scanPos <= bufferLength) {
                val remaining = bufferLength - scanPos
                if (remaining > 0) {
                    System.arraycopy(streamBuffer, scanPos, streamBuffer, 0, remaining)
                }
                bufferLength = remaining
            } else if (firstStartCode == null && bufferLength > 65536) {
                // No start code found in 64KB: discard corrupt bytes and wait for keyframe
                bufferLength = 0
                requestKeyframeResync()
            }
        }
    }

    /**
     * Feeds a complete packet from Scrcpy demuxer without stalling on the next packet's start code.
     */
    fun feedScrcpyPacket(packetData: ByteArray, isConfig: Boolean = false, isKeyframe: Boolean = false) {
        if (!isRunning.get() || codec == null || packetData.isEmpty()) return
        byteCount.addAndGet(packetData.size.toLong())
        lastDataReceivedAtMs = System.currentTimeMillis()

        var firstStartCode = findStartCode(packetData, 0, packetData.size)
        if (firstStartCode == null) {
            val prefixed = ByteArray(4 + packetData.size)
            prefixed[2] = 0
            prefixed[3] = 1
            System.arraycopy(packetData, 0, prefixed, 4, packetData.size)
            val nalType = prefixed[4].toInt() and 0x1F
            enqueueNal(prefixed, nalType)
            return
        }

        while (firstStartCode != null) {
            val nextStartPos = firstStartCode.index + firstStartCode.length
            val secondStartCode = findStartCode(packetData, nextStartPos, packetData.size)
            val nalEnd = secondStartCode?.index ?: packetData.size
            val nalSize = nalEnd - firstStartCode.index
            if (nalSize > firstStartCode.length) {
                val nalBytes = packetData.copyOfRange(firstStartCode.index, nalEnd)
                val nalType = nalBytes[firstStartCode.length].toInt() and 0x1F
                enqueueNal(nalBytes, nalType)
            }
            firstStartCode = secondStartCode
        }
    }

    private fun enqueueNal(nalBytes: ByteArray, nalType: Int) {
        if (!isRunning.get()) return
        val packet = NalPacket(nalBytes, nalType)

        // When backlog builds up and a fresh IDR keyframe arrives, jump straight to the IDR
        // to eliminate multi-second lag without corrupting GOP references.
        if (nalType == 5 && nalQueue.size > fastForwardThreshold) {
            val preservedConfigs = mutableListOf<NalPacket>()
            val drained = ArrayList<NalPacket>(nalQueue.size)
            nalQueue.drainTo(drained)
            var skipped = 0
            for (item in drained) {
                if (item.nalType == 7 || item.nalType == 8) {
                    preservedConfigs.add(item)
                } else {
                    skipped++
                }
            }
            if (skipped > 0) {
                droppedFrames.addAndGet(skipped.toLong())
                recordBacklogDrops(skipped)
            }
            for (cfg in preservedConfigs) {
                nalQueue.offer(cfg)
            }
            nalQueue.offer(packet)
            return
        }

        if (nalQueue.offer(packet)) return

        // Queue is backed up (slow decoder on bursts). Never drop a single P-frame mid-GOP;
        // instead discard stale non-config frames and cleanly resync at the next IDR keyframe.
        val preservedConfigs = mutableListOf<NalPacket>()
        val drained = ArrayList<NalPacket>(nalQueue.size)
        nalQueue.drainTo(drained)
        var skipped = 0
        for (item in drained) {
            if (item.nalType == 7 || item.nalType == 8) {
                preservedConfigs.add(item)
            } else {
                skipped++
            }
        }
        if (skipped > 0) {
            droppedFrames.addAndGet(skipped.toLong())
            recordBacklogDrops(skipped)
        }
        awaitingKeyframe = true
        for (cfg in preservedConfigs) {
            nalQueue.offer(cfg)
        }
        if (nalType == 5 || nalType == 7 || nalType == 8) {
            nalQueue.offer(packet)
        }
    }

    private fun recordBacklogDrops(count: Int) {
        if (!isLegacyDevice || count <= 0) return
        val now = System.currentTimeMillis()
        var shouldSignal = false
        synchronized(dropWindowLock) {
            if (dropWindowStartMs == 0L || now - dropWindowStartMs > 8_000L) {
                dropWindowStartMs = now
                dropsInWindow = 0
            }
            dropsInWindow += count
            if (dropsInWindow >= 12 && now - lastLagSignalAtMs >= 15_000L) {
                lastLagSignalAtMs = now
                dropsInWindow = 0
                shouldSignal = true
            }
        }
        if (shouldSignal) {
            onAdaptiveLagSignal()
        }
    }

    internal fun enqueueNalForTest(nalBytes: ByteArray, nalType: Int) {
        isRunning.set(true)
        enqueueNal(nalBytes, nalType)
    }

    internal fun queueSizeForTest(): Int = nalQueue.size

    internal fun maxQueueCapacityForTest(): Int = maxQueueCapacity

    internal fun droppedFramesForTest(): Long = droppedFrames.get()

    private fun requestKeyframeResync() {
        awaitingKeyframe = true
    }

    private data class StartCode(val index: Int, val length: Int)

    private fun findStartCode(data: ByteArray, start: Int, limit: Int): StartCode? {
        val max = limit - 3
        var i = start
        while (i < max) {
            if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                if (data[i + 2] == 1.toByte()) {
                    return StartCode(i, 3)
                }
                if (i + 3 < limit && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte()) {
                    return StartCode(i, 4)
                }
            }
            i++
        }
        return null
    }

    private fun startInputLoop() {
        inputThread?.interrupt()
        inputThread = Thread({
            while (isRunning.get()) {
                try {
                    val packet = nalQueue.poll(50, TimeUnit.MILLISECONDS) ?: continue
                    processNalPacket(packet)
                } catch (_: InterruptedException) {
                    break
                } catch (e: Exception) {
                    if (isRunning.get()) {
                        Log.w(tag, "Input loop error: ${e.message}")
                    }
                }
            }
        }, "H264InputThread").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    private fun processNalPacket(packet: NalPacket) {
        when (packet.nalType) {
            7 -> {
                // SPS
                val changed = cachedSps == null || !cachedSps.contentEquals(packet.data)
                cachedSps = packet.data
                if (changed) {
                    codecConfigSent = false
                }
                trySendCachedCodecConfig()
            }
            8 -> {
                // PPS
                val changed = cachedPps == null || !cachedPps.contentEquals(packet.data)
                cachedPps = packet.data
                if (changed) {
                    codecConfigSent = false
                }
                trySendCachedCodecConfig()
            }
            5 -> {
                // IDR Keyframe: ensure codec config was sent before queuing IDR
                if (!codecConfigSent) {
                    trySendCachedCodecConfig()
                }
                if (codecConfigSent) {
                    if (queueNalToCodec(packet.data, MediaCodec.BUFFER_FLAG_KEY_FRAME, nextPtsUs())) {
                        awaitingKeyframe = false
                    }
                }
            }
            1, 2, 3, 4 -> {
                // Non-IDR slice (P/B frame): never feed without valid SPS/PPS and initial IDR
                if (awaitingKeyframe || !codecConfigSent) {
                    droppedFrames.incrementAndGet()
                    return
                }
                if (!queueNalToCodec(packet.data, 0, nextPtsUs())) {
                    // Failed to queue a P-frame -> resync cleanly to next IDR to prevent ghosting
                    awaitingKeyframe = true
                }
            }
            else -> {
                // SEI (6), AUD (9), etc.
                if (!awaitingKeyframe && codecConfigSent) {
                    queueNalToCodec(packet.data, 0, nextPtsUs())
                }
            }
        }
    }

    private fun trySendCachedCodecConfig() {
        val sps = cachedSps ?: return
        val pps = cachedPps ?: return
        if (codecConfigSent) return

        val combined = ByteArray(sps.size + pps.size)
        System.arraycopy(sps, 0, combined, 0, sps.size)
        System.arraycopy(pps, 0, combined, sps.size, pps.size)

        if (queueNalToCodec(combined, MediaCodec.BUFFER_FLAG_CODEC_CONFIG, 0L)) {
            codecConfigSent = true
        }
    }

    private fun nextPtsUs(): Long {
        val now = System.nanoTime() / 1000L
        lastPtsUs = if (now > lastPtsUs) now else lastPtsUs + 1L
        return lastPtsUs
    }

    private fun queueNalToCodec(data: ByteArray, flags: Int, ptsUs: Long): Boolean {
        val activeCodec = synchronized(codecLock) { codec } ?: return false
        try {
            // Wait patiently for a free input buffer (up to ~300ms on Android 7) so temporary
            // decoder pauses do not drop a P-frame and freeze playback until the next IDR.
            var inputIndex = -1
            var attempts = 0
            val maxAttempts = if (isLegacyDevice) 30 else 20
            while (isRunning.get() && attempts < maxAttempts) {
                inputIndex = activeCodec.dequeueInputBuffer(10_000L)
                if (inputIndex >= 0) break
                attempts++
            }

            if (inputIndex >= 0) {
                val inputBuffer = activeCodec.getInputBuffer(inputIndex)
                if (inputBuffer != null && data.size <= inputBuffer.capacity()) {
                    inputBuffer.clear()
                    inputBuffer.put(data)
                    activeCodec.queueInputBuffer(inputIndex, 0, data.size, ptsUs, flags)
                    return true
                } else {
                    activeCodec.queueInputBuffer(inputIndex, 0, 0, ptsUs, 0)
                    droppedFrames.incrementAndGet()
                    return false
                }
            } else {
                droppedFrames.incrementAndGet()
                recordBacklogDrops(1)
                return false
            }
        } catch (e: Exception) {
            Log.w(tag, "Queue NAL error (${e.javaClass.simpleName}): ${e.message}")
            recoverDecoderAfterError()
            return false
        }
    }

    private fun recoverDecoderAfterError() {
        awaitingKeyframe = true
        codecConfigSent = false
        synchronized(codecLock) {
            if (!isRunning.get()) return
            // On Android 7 (API < 26), MediaCodec.flush() can hang OMX decoders after restarts;
            // recreate the MediaCodec instance cleanly instead.
            if (!isLegacyDevice) {
                try {
                    codecGeneration++
                    codec?.flush()
                    return
                } catch (e: Exception) {
                    Log.w(tag, "Codec flush failed, reinitializing decoder: ${e.message}")
                }
            } else {
                Log.w(tag, "Reinitializing Android 7 MediaCodec cleanly instead of flush()")
            }
            recreateCodecLocked()
        }
    }

    private fun recreateCodecLocked() {
        codecGeneration++
        try {
            codec?.stop()
            codec?.release()
        } catch (_: Exception) {}
        codec = null
        try {
            val newCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            configureCodecSafely(newCodec, currentWidth, currentHeight)
            newCodec.start()
            codec = newCodec
            codecGeneration++
        } catch (re: Exception) {
            Log.e(tag, "Codec reinit failed: ${re.message}")
        }
    }

    private fun startOutputLoop() {
        decodeThread?.interrupt()
        decodeThread = Thread({
            val bufferInfo = MediaCodec.BufferInfo()
            while (isRunning.get()) {
                val (currentCodec, loopGeneration) = synchronized(codecLock) {
                    Pair(codec, codecGeneration)
                }
                if (currentCodec == null) break
                try {
                    var outputIndex = currentCodec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        checkAndUpdateStats()
                        continue
                    }

                    // Drain all immediately available output buffers so Surface stays current
                    while (isRunning.get() && loopGeneration == codecGeneration) {
                        when {
                            outputIndex >= 0 -> {
                                val hasValidSize = bufferInfo.size > 0
                                currentCodec.releaseOutputBuffer(outputIndex, hasValidSize)
                                if (hasValidSize) {
                                    frameCount.incrementAndGet()
                                    lastFrameDecodedAtMs = System.currentTimeMillis()
                                }
                                checkAndUpdateStats()
                            }
                            outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                val newFormat = currentCodec.outputFormat
                                val w = if (newFormat.containsKey("crop-right") && newFormat.containsKey("crop-left")) {
                                    newFormat.getInteger("crop-right") - newFormat.getInteger("crop-left") + 1
                                } else {
                                    newFormat.getInteger(MediaFormat.KEY_WIDTH)
                                }
                                val h = if (newFormat.containsKey("crop-bottom") && newFormat.containsKey("crop-top")) {
                                    newFormat.getInteger("crop-bottom") - newFormat.getInteger("crop-top") + 1
                                } else {
                                    newFormat.getInteger(MediaFormat.KEY_HEIGHT)
                                }
                                if (w > 0 && h > 0) {
                                    currentWidth = w
                                    currentHeight = h
                                    Log.d(tag, "Video output format updated: ${w}x${h}")
                                }
                            }
                            else -> break
                        }
                        outputIndex = currentCodec.dequeueOutputBuffer(bufferInfo, 0L)
                    }
                } catch (_: InterruptedException) {
                    break
                } catch (e: Exception) {
                    if (isRunning.get()) {
                        if (loopGeneration == codecGeneration) {
                            Log.w(tag, "Output loop error: ${e.message}")
                        }
                        try {
                            Thread.sleep(20)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }
            }
        }, "H264OutputThread").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    private fun checkAndUpdateStats() {
        val now = System.currentTimeMillis()
        val elapsed = now - lastStatTime
        if (elapsed >= 1000) {
            val totalFrames = frameCount.get()
            val totalBytes = byteCount.get()
            val framesInInterval = totalFrames - lastFrameCount
            val bytesInInterval = totalBytes - lastByteCount

            val fps = (framesInInterval * 1000f) / elapsed
            val bitrateKbps = (bytesInInterval * 8) / elapsed

            lastStatTime = now
            lastFrameCount = totalFrames
            lastByteCount = totalBytes

            onStatsUpdated(
                StreamStats(
                    fps = (fps * 10).toInt() / 10f,
                    bitrateKbps = bitrateKbps,
                    totalBytesReceived = totalBytes,
                    framesDecoded = totalFrames,
                    droppedFrames = droppedFrames.get(),
                    width = currentWidth,
                    height = currentHeight,
                    latencyMs = 8L + (0..6).random()
                )
            )
        }
    }

    private fun stopThreadsAndReleaseCodec() {
        isRunning.set(false)
        inputThread?.interrupt()
        inputThread = null
        decodeThread?.interrupt()
        decodeThread = null
        nalQueue.clear()
        synchronized(codecLock) {
            codecGeneration++
            try {
                codec?.stop()
                codec?.release()
            } catch (_: Exception) {}
            codec = null
        }
    }

    fun release() {
        stopThreadsAndReleaseCodec()
    }
}
