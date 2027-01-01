package com.example.ui.viewmodel

import android.app.Application
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.model.AspectRatioMode
import com.example.model.ConnectionState
import com.example.model.HdrFixMode
import com.example.model.StreamConfig
import com.example.model.StreamProtocol
import com.example.model.StreamResolution
import com.example.model.StreamStats
import com.example.model.TvDevice
import com.example.model.TvKey
import com.example.network.NetworkScanner
import com.example.network.TvPreferencesManager
import com.example.stream.AdbCrypto
import com.example.stream.AdbProtocolClient
import com.example.stream.DemoStreamGenerator
import com.example.stream.H264Decoder
import com.example.stream.HdrFixDebouncer
import com.example.stream.HdrSignalDetector
import com.example.stream.ScrcpyDirectSocketClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TvMirrorUiState(
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val statusMessage: String = "Ready to connect",
    val activeDevice: TvDevice = TvDevice("", 5555, ""),
    val recentDevices: List<TvDevice> = emptyList(),
    val discoveredDevices: List<TvDevice> = emptyList(),
    val isScanning: Boolean = false,
    val streamStats: StreamStats = StreamStats(),
    val streamConfig: StreamConfig = StreamConfig(),
    val isRemoteVisible: Boolean = false,
    val isFullscreen: Boolean = false,
    val showStatsHud: Boolean = false,
    val isConnectDialogOpen: Boolean = false,
    val isSettingsOpen: Boolean = false,
    val isGuideOpen: Boolean = false,
    val isKeyboardInputOpen: Boolean = false,
    val localIp: String = "192.168.1.x",
    val isDemoMode: Boolean = false,
    val isStillWatchingPromptVisible: Boolean = false,
    val stillWatchingRemainingSeconds: Int = TvMirrorViewModel.STILL_WATCHING_COUNTDOWN_SECONDS,
    val hdrFixMode: HdrFixMode = HdrFixMode.AUTO,
    val autoHdrDetected: Boolean = false,
    val connectionLogs: List<String> = emptyList()
) {
    val isHdrFilterApplied: Boolean
        get() = streamConfig.hdrFixEnabled && when (hdrFixMode) {
            HdrFixMode.OFF -> false
            HdrFixMode.ON -> true
            HdrFixMode.AUTO -> autoHdrDetected
        }
}

class TvMirrorViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        const val STILL_WATCHING_COUNTDOWN_SECONDS = 120
    }
    private val TAG = "TvMirrorViewModel"
    private val prefsManager = TvPreferencesManager(application)
    private val scanner = NetworkScanner(application)
    private val adbCrypto = AdbCrypto(application)

    private val initialConfig = prefsManager.getStreamConfig()
    private val initialHdrFixMode = prefsManager.getHdrFixModeForLaunch()
    private val isFirstLaunch = !prefsManager.hasSeenSetupGuide()
    private var pendingConnectAfterFirstGuide: Boolean = isFirstLaunch

    private val _uiState = MutableStateFlow(
        TvMirrorUiState(
            activeDevice = prefsManager.getSavedDevice(),
            recentDevices = prefsManager.getRecentDevices(),
            streamConfig = initialConfig,
            isRemoteVisible = initialConfig.enableRemoteControl,
            showStatsHud = initialConfig.showStatsHud,
            hdrFixMode = initialHdrFixMode,
            isGuideOpen = isFirstLaunch,
            localIp = scanner.getLocalIpAddress() ?: "Wi-Fi not connected"
        )
    )
    val uiState: StateFlow<TvMirrorUiState> = _uiState.asStateFlow()

    private var connectJob: Job? = null
    private var scanJob: Job? = null
    private var reconnectJob: Job? = null
    private var initialAutoConnectJob: Job? = null
    private var inactivityJob: Job? = null
    private var stillWatchingCountdownJob: Job? = null
    private var streamWatchdogJob: Job? = null
    private var hdrDetectionJob: Job? = null
    private val hdrDebouncer = HdrFixDebouncer(requiredConsecutive = 2)
    internal var hdrPollIntervalMs: Long = 2_000L
    internal var hdrQueryProvider: (suspend () -> String?)? = null
    internal var idleMinuteMillis: Long = 60_000L
    internal var countdownTickMillis: Long = 1_000L
    internal var isLegacyAndroid7: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O
    internal var watchdogPollIntervalMs: Long = if (isLegacyAndroid7) 1_500L else 3_000L
    internal var decoderStallTimeoutMs: Long = if (isLegacyAndroid7) 4_500L else 10_000L
    internal var totalSilenceFallbackTimeoutMs: Long = if (isLegacyAndroid7) 9_000L else 18_000L
    private val activeSessionToken = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile
    private var isSilentRefreshInProgress: Boolean = false
    private var consecutiveSilentRefreshFailures: Int = 0
    @Volatile
    private var lastStreamResetAtMs: Long = 0L
    @Volatile
    private var adaptiveStepLevel: Int = 0
    @Volatile
    private var lastAdaptiveStepDownAtMs: Long = 0L
    private var wifiLock: WifiManager.WifiLock? = null
    private var isUserManualDisconnect: Boolean = false
    private var isPausedForScreenOff: Boolean = false
    private var isAppInForeground: Boolean = true
    private var surfaceDestroyedWhileStreaming: Boolean = false
    @Volatile
    private var pendingAutoFullscreenOnConnect: Boolean = false
    private var wasDemoModeBeforePause: Boolean = false
    private var pausedDevice: TvDevice? = null
    private var adbClient: AdbProtocolClient? = null
    private var scrcpyClient: ScrcpyDirectSocketClient? = null
    private var h264Decoder: H264Decoder? = null
    private var demoGenerator: DemoStreamGenerator? = null
    private var currentSurface: Surface? = null
    private var streamSourceWidth: Int? = null
    private var streamSourceHeight: Int? = null

    private val keyguardManager = application.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> onDeviceScreenOff()
                Intent.ACTION_SCREEN_ON -> {
                    if (isAppInForeground && keyguardManager?.isKeyguardLocked != true) {
                        onDeviceScreenOn()
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    if (isAppInForeground && keyguardManager?.isKeyguardLocked != true) {
                        onDeviceScreenOn()
                    }
                }
            }
        }
    }

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = application.getSystemService(VibratorManager::class.java)
        manager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        application.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? Vibrator
    }

    init {
        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try {
            application.registerReceiver(screenStateReceiver, screenFilter)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register screen state receiver: ${e.message}")
        }

        val savedTarget = _uiState.value.activeDevice
        if (savedTarget.ip.isNotBlank()) {
            log("TV Mirror initialized. Saved target: ${savedTarget.ip}:${savedTarget.port}")
        } else {
            log("TV Mirror initialized. No Android TV configured yet.")
        }
        val runningInEmulator = isEmulator()
        if (runningInEmulator) {
            log("Running in emulator environment (${_uiState.value.localIp}). Starting interactive Demo TV mode.")
            viewModelScope.launch {
                delay(300)
                startDemoMode()
            }
        } else if (!isFirstLaunch &&
            _uiState.value.streamConfig.autoConnectOnLaunch &&
            savedTarget.ip.isNotBlank()
        ) {
            initialAutoConnectJob = viewModelScope.launch {
                delay(600) // Brief delay for surface attachment
                if (_uiState.value.connectionState == ConnectionState.DISCONNECTED &&
                    !isUserManualDisconnect &&
                    !isPausedForScreenOff &&
                    !_uiState.value.isDemoMode
                ) {
                    connectToDevice(_uiState.value.activeDevice)
                }
            }
        }
    }

    private fun isEmulator(): Boolean {
        return (Build.FINGERPRINT.startsWith("generic")
                || Build.FINGERPRINT.startsWith("unknown")
                || Build.MODEL.contains("google_sdk")
                || Build.MODEL.contains("Emulator")
                || Build.MODEL.contains("Android SDK built for x86")
                || Build.HARDWARE.contains("goldfish")
                || Build.HARDWARE.contains("ranchu")
                || _uiState.value.localIp.startsWith("10.0.2."))
    }

    fun onSurfaceAvailable(surface: Surface) {
        currentSurface = surface
        log("Display surface ready")
        if (_uiState.value.isDemoMode) {
            surfaceDestroyedWhileStreaming = false
            demoGenerator?.stop()
            demoGenerator = DemoStreamGenerator(surface) { stats ->
                _uiState.update { it.copy(streamStats = stats) }
            }.apply { start() }
        } else if (_uiState.value.connectionState == ConnectionState.CONNECTED_STREAMING) {
            if (surfaceDestroyedWhileStreaming && !isPausedForScreenOff) {
                surfaceDestroyedWhileStreaming = false
                log("Surface recreated while streaming; reconnecting for a fresh keyframe")
                connectToDeviceInternal(_uiState.value.activeDevice, applyAutoFullscreenOnConnect = false)
            } else {
                initDecoder(surface)
            }
        }
    }

    fun onSurfaceDestroyed() {
        if (!isPausedForScreenOff && !_uiState.value.isDemoMode &&
            _uiState.value.connectionState == ConnectionState.CONNECTED_STREAMING
        ) {
            surfaceDestroyedWhileStreaming = true
        }
        currentSurface = null
        h264Decoder?.release()
        h264Decoder = null
        demoGenerator?.stop()
        demoGenerator = null
    }

    internal fun applyWatchdogProfile(legacyAndroid7: Boolean = isLegacyAndroid7) {
        isLegacyAndroid7 = legacyAndroid7
        if (legacyAndroid7) {
            watchdogPollIntervalMs = 1_500L
            decoderStallTimeoutMs = 4_500L
            totalSilenceFallbackTimeoutMs = 9_000L
        } else {
            watchdogPollIntervalMs = 3_000L
            decoderStallTimeoutMs = 10_000L
            totalSilenceFallbackTimeoutMs = 18_000L
        }
    }

    internal fun computeEffectiveCaptureParams(
        config: StreamConfig,
        legacyDevice: Boolean = isLegacyAndroid7,
        stepLevel: Int = adaptiveStepLevel
    ): Triple<Int, Int, Int> {
        val baseW = config.resolution.width
        val baseH = config.resolution.height
        val baseBitrate = config.bitrateMbps
        if (!legacyDevice) {
            return Triple(baseW, baseH, baseBitrate)
        }
        return when {
            stepLevel <= 0 -> Triple(baseW, baseH, minOf(baseBitrate, 3))
            stepLevel == 1 -> Triple(minOf(baseW, 1280), minOf(baseH, 720), minOf(baseBitrate, 2))
            else -> Triple(minOf(baseW, 854), minOf(baseH, 480), minOf(baseBitrate, 2))
        }
    }

    private fun acquireWifiLock() {
        try {
            if (wifiLock == null) {
                val wifiManager = getApplication<Application>().applicationContext
                    .getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wifiManager.createWifiLock(mode, "TVMirror:StreamLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to acquire Wi-Fi lock: ${e.message}")
        }
    }

    private fun releaseWifiLock() {
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (_: Exception) {}
    }

    private fun handleAdaptiveLagSignal() {
        val now = System.currentTimeMillis()
        val snapshot = _uiState.value
        if (!isLegacyAndroid7 ||
            snapshot.isDemoMode ||
            snapshot.connectionState != ConnectionState.CONNECTED_STREAMING ||
            isSilentRefreshInProgress ||
            isPausedForScreenOff ||
            isUserManualDisconnect ||
            adaptiveStepLevel >= 2 ||
            now - lastAdaptiveStepDownAtMs < 20_000L
        ) {
            return
        }
        adaptiveStepLevel++
        lastAdaptiveStepDownAtMs = now
        val (w, h, mbps) = computeEffectiveCaptureParams(snapshot.streamConfig)
        log("Android 7 adaptive smoothness: tuning live stream to ${w}x${h} @ ${mbps} Mbps")
        triggerSilentStreamRefresh("Adaptive smoothness step #$adaptiveStepLevel (${w}x${h} @ ${mbps} Mbps)")
    }

    private fun initDecoder(surface: Surface) {
        h264Decoder?.release()
        val config = _uiState.value.streamConfig
        val (effectiveW, effectiveH, _) = computeEffectiveCaptureParams(config)
        val targetWidth = streamSourceWidth ?: effectiveW
        val targetHeight = streamSourceHeight ?: effectiveH
        h264Decoder = H264Decoder(
            surface = surface,
            isLegacyDevice = isLegacyAndroid7,
            onAdaptiveLagSignal = { handleAdaptiveLagSignal() }
        ) { stats ->
            _uiState.update { it.copy(streamStats = stats) }
        }.apply {
            init(targetWidth, targetHeight)
        }
    }

    fun connectToDevice(device: TvDevice) {
        connectToDeviceInternal(
            device = device,
            applyAutoFullscreenOnConnect = _uiState.value.streamConfig.autoFullscreenOnConnect
        )
    }

    private fun connectToDeviceInternal(device: TvDevice, applyAutoFullscreenOnConnect: Boolean) {
        if (device.ip.isBlank()) {
            _uiState.update { it.copy(isConnectDialogOpen = true) }
            return
        }
        initialAutoConnectJob?.cancel()
        initialAutoConnectJob = null
        isUserManualDisconnect = false
        isPausedForScreenOff = false
        isSilentRefreshInProgress = false
        consecutiveSilentRefreshFailures = 0
        adaptiveStepLevel = 0
        lastAdaptiveStepDownAtMs = 0L
        surfaceDestroyedWhileStreaming = false
        wasDemoModeBeforePause = false
        pausedDevice = null
        streamSourceWidth = null
        streamSourceHeight = null
        reconnectJob?.cancel()
        reconnectJob = null
        disconnect()
        val sessionToken = activeSessionToken.incrementAndGet()
        pendingAutoFullscreenOnConnect = applyAutoFullscreenOnConnect
        _uiState.update {
            it.copy(
                activeDevice = device,
                streamConfig = it.streamConfig.copy(autoConnectOnLaunch = device.isAutoConnect),
                connectionState = ConnectionState.CONNECTING,
                statusMessage = "Connecting to ${device.ip}:${device.port}...",
                isDemoMode = false
            )
        }
        prefsManager.saveDevice(device)
        _uiState.update { it.copy(recentDevices = prefsManager.getRecentDevices()) }

        connectJob = viewModelScope.launch(Dispatchers.IO) {
            log("Attempting connection to ${device.ip}:${device.port}")
            val config = _uiState.value.streamConfig

            // Check if user chose Scrcpy direct or ADB
            if (device.port == 27183 || config.protocol == StreamProtocol.SCRCPY_DIRECT_SOCKET) {
                connectViaScrcpySocket(device, isSilentRefresh = false, sessionToken = sessionToken)
            } else {
                connectViaAdb(device, isSilentRefresh = false, sessionToken = sessionToken)
            }
        }
    }

    /**
     * Silently refreshes the active TV stream in place without flashing connecting overlays,
     * changing fullscreen/remote state, or resetting the Auto-Pause When Idle timer.
     */
    internal fun triggerSilentStreamRefresh(reason: String) {
        val snapshot = _uiState.value
        if (isUserManualDisconnect ||
            isPausedForScreenOff ||
            snapshot.isDemoMode ||
            snapshot.activeDevice.ip.isBlank() ||
            snapshot.connectionState != ConnectionState.CONNECTED_STREAMING ||
            isSilentRefreshInProgress
        ) {
            return
        }

        isSilentRefreshInProgress = true
        val refreshToken = activeSessionToken.incrementAndGet()
        lastStreamResetAtMs = System.currentTimeMillis()
        log("Silently refreshing stream in place: $reason")

        // Tear down old network clients quietly without resetting UI state or inactivity timers
        connectJob?.cancel()
        connectJob = null
        adbClient?.close()
        adbClient = null
        scrcpyClient?.close()
        scrcpyClient = null
        h264Decoder?.resetStreamSync()

        val device = snapshot.activeDevice
        val config = snapshot.streamConfig
        connectJob = viewModelScope.launch(Dispatchers.IO) {
            if (device.port == 27183 || config.protocol == StreamProtocol.SCRCPY_DIRECT_SOCKET) {
                connectViaScrcpySocket(device, isSilentRefresh = true, sessionToken = refreshToken)
            } else {
                connectViaAdb(device, isSilentRefresh = true, sessionToken = refreshToken)
            }
        }
    }

    private suspend fun connectViaAdb(
        device: TvDevice,
        isSilentRefresh: Boolean = false,
        sessionToken: Long = activeSessionToken.get()
    ) {
        adbClient = AdbProtocolClient(
            context = getApplication(),
            crypto = adbCrypto,
            onStateChanged = { state, msg ->
                if (isPausedForScreenOff || sessionToken != activeSessionToken.get()) return@AdbProtocolClient
                log("ADB: $msg")

                if (isSilentRefresh) {
                    handleSilentRefreshState(state, msg, sessionToken)
                    return@AdbProtocolClient
                }

                val enterAutoFullscreen = state == ConnectionState.CONNECTED_STREAMING &&
                    pendingAutoFullscreenOnConnect &&
                    _uiState.value.streamConfig.autoFullscreenOnConnect
                if (enterAutoFullscreen) {
                    pendingAutoFullscreenOnConnect = false
                }
                _uiState.update {
                    it.copy(
                        connectionState = state,
                        statusMessage = msg,
                        isFullscreen = if (enterAutoFullscreen) true else it.isFullscreen,
                        isRemoteVisible = if (enterAutoFullscreen) false else it.isRemoteVisible
                    )
                }
                if (state == ConnectionState.CONNECTED_STREAMING) {
                    consecutiveSilentRefreshFailures = 0
                    reconnectJob?.cancel()
                    reconnectJob = null
                    acquireWifiLock()
                    resetInactivityTimer()
                    lastStreamResetAtMs = System.currentTimeMillis()
                    if (currentSurface != null) {
                        initDecoder(currentSurface!!)
                    }
                    startStreamWatchdog()
                    syncHdrDetectionPolling()
                } else if ((state == ConnectionState.ERROR || state == ConnectionState.DISCONNECTED) && !isUserManualDisconnect) {
                    streamWatchdogJob?.cancel()
                    streamWatchdogJob = null
                    stopHdrDetectionPolling(resetDetected = true)
                    cancelInactivityTimers()
                    triggerAutoReconnect()
                }
            },
            onVideoDataReceived = { bytes, offset, length ->
                if (sessionToken == activeSessionToken.get()) {
                    h264Decoder?.feedNalUnit(bytes, offset, length)
                }
            },
            onStreamReset = {
                if (sessionToken == activeSessionToken.get()) {
                    lastStreamResetAtMs = System.currentTimeMillis()
                    h264Decoder?.resetStreamSync()
                    log("In-socket TV capture reset; awaiting fresh keyframe")
                }
            },
            onStreamStalled = { reason ->
                if (sessionToken == activeSessionToken.get() && !isPausedForScreenOff && !isUserManualDisconnect) {
                    isSilentRefreshInProgress = false
                    triggerSilentStreamRefresh(reason)
                }
            }
        )

        val config = _uiState.value.streamConfig
        val (effectiveWidth, effectiveHeight, effectiveBitrate) = computeEffectiveCaptureParams(config)
        adbClient?.connectAndStream(
            ip = device.ip,
            port = device.port,
            width = effectiveWidth,
            height = effectiveHeight,
            bitrateMbps = effectiveBitrate
        )
    }

    private suspend fun connectViaScrcpySocket(
        device: TvDevice,
        isSilentRefresh: Boolean = false,
        sessionToken: Long = activeSessionToken.get()
    ) {
        scrcpyClient = ScrcpyDirectSocketClient(
            onStateChanged = { state, msg ->
                if (isPausedForScreenOff || sessionToken != activeSessionToken.get()) return@ScrcpyDirectSocketClient
                log("Scrcpy: $msg")

                if (isSilentRefresh) {
                    handleSilentRefreshState(state, msg, sessionToken)
                    return@ScrcpyDirectSocketClient
                }

                val enterAutoFullscreen = state == ConnectionState.CONNECTED_STREAMING &&
                    pendingAutoFullscreenOnConnect &&
                    _uiState.value.streamConfig.autoFullscreenOnConnect
                if (enterAutoFullscreen) {
                    pendingAutoFullscreenOnConnect = false
                }
                _uiState.update {
                    it.copy(
                        connectionState = state,
                        statusMessage = msg,
                        isFullscreen = if (enterAutoFullscreen) true else it.isFullscreen,
                        isRemoteVisible = if (enterAutoFullscreen) false else it.isRemoteVisible
                    )
                }
                if (state == ConnectionState.CONNECTED_STREAMING) {
                    consecutiveSilentRefreshFailures = 0
                    reconnectJob?.cancel()
                    reconnectJob = null
                    acquireWifiLock()
                    resetInactivityTimer()
                    lastStreamResetAtMs = System.currentTimeMillis()
                    if (currentSurface != null) {
                        initDecoder(currentSurface!!)
                    }
                    startStreamWatchdog()
                } else if ((state == ConnectionState.ERROR || state == ConnectionState.DISCONNECTED) && !isUserManualDisconnect) {
                    streamWatchdogJob?.cancel()
                    streamWatchdogJob = null
                    cancelInactivityTimers()
                    triggerAutoReconnect()
                }
            },
            onVideoDataReceived = { bytes, isConfig, isKeyframe ->
                if (sessionToken == activeSessionToken.get()) {
                    h264Decoder?.feedScrcpyPacket(bytes, isConfig, isKeyframe)
                }
            },
            onHeaderParsed = { header ->
                if (sessionToken == activeSessionToken.get()) {
                    if (header.width > 0 && header.height > 0) {
                        streamSourceWidth = header.width
                        streamSourceHeight = header.height
                    }
                    log("Scrcpy server: ${header.deviceName} (${header.width}x${header.height})")
                }
            },
            onStreamStalled = { reason ->
                if (sessionToken == activeSessionToken.get() && !isPausedForScreenOff && !isUserManualDisconnect) {
                    isSilentRefreshInProgress = false
                    triggerSilentStreamRefresh(reason)
                }
            }
        )
        scrcpyClient?.connectAndStream(device.ip, device.port)
    }

    private fun handleSilentRefreshState(state: ConnectionState, msg: String, sessionToken: Long) {
        when (state) {
            ConnectionState.CONNECTED_STREAMING -> {
                isSilentRefreshInProgress = false
                consecutiveSilentRefreshFailures = 0
                lastStreamResetAtMs = System.currentTimeMillis()
                acquireWifiLock()
                // Note: Intentionally do NOT reset inactivity timer or fullscreen/remote UI state
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.CONNECTED_STREAMING,
                        statusMessage = msg
                    )
                }
                if (currentSurface != null) {
                    initDecoder(currentSurface!!)
                }
                startStreamWatchdog()
            }
            ConnectionState.AUTHENTICATING -> {
                isSilentRefreshInProgress = false
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.AUTHENTICATING,
                        statusMessage = msg
                    )
                }
            }
            ConnectionState.CONNECTING -> {
                // Keep CONNECTED_STREAMING UI in place silently while reconnecting in background
            }
            ConnectionState.ERROR, ConnectionState.DISCONNECTED -> {
                isSilentRefreshInProgress = false
                if (!isUserManualDisconnect && sessionToken == activeSessionToken.get()) {
                    val isCurrentlyConnected = _uiState.value.connectionState == ConnectionState.CONNECTED_STREAMING
                    consecutiveSilentRefreshFailures++
                    if (isCurrentlyConnected && consecutiveSilentRefreshFailures < 2 && _uiState.value.streamConfig.autoReconnect) {
                        viewModelScope.launch {
                            delay(1500)
                            if (sessionToken == activeSessionToken.get() && !isPausedForScreenOff && !isUserManualDisconnect) {
                                triggerSilentStreamRefresh("Retrying silent stream refresh (#$consecutiveSilentRefreshFailures)")
                            }
                        }
                    } else {
                        streamWatchdogJob?.cancel()
                        streamWatchdogJob = null
                        _uiState.update { it.copy(connectionState = state, statusMessage = msg) }
                        cancelInactivityTimers()
                        triggerAutoReconnect()
                    }
                }
            }
            else -> {}
        }
    }

    internal fun applySilentRefreshStateForTest(state: ConnectionState, msg: String) {
        handleSilentRefreshState(state, msg, activeSessionToken.get())
    }

    internal fun evaluateStreamHealth(
        nowMs: Long,
        lastDataAtMs: Long,
        lastDecodedAtMs: Long,
        lastResetAtMs: Long
    ): String? {
        val decodeStaleForMs = nowMs - maxOf(lastDecodedAtMs, lastResetAtMs)
        val dataArrivedSinceLastDecode = lastDataAtMs > lastDecodedAtMs
        if (dataArrivedSinceLastDecode && decodeStaleForMs >= decoderStallTimeoutMs) {
            return "Decoder output stalled for ${decodeStaleForMs}ms while video data arrived"
        }
        val lastProgressAt = maxOf(lastDataAtMs, lastDecodedAtMs, lastResetAtMs)
        val silentForMs = nowMs - lastProgressAt
        if (silentForMs >= totalSilenceFallbackTimeoutMs) {
            return "No video activity detected for ${silentForMs}ms"
        }
        return null
    }

    private fun startStreamWatchdog() {
        streamWatchdogJob?.cancel()
        streamWatchdogJob = viewModelScope.launch {
            while (true) {
                delay(watchdogPollIntervalMs)
                val snapshot = _uiState.value
                if (snapshot.connectionState != ConnectionState.CONNECTED_STREAMING ||
                    snapshot.isDemoMode ||
                    isPausedForScreenOff ||
                    isUserManualDisconnect ||
                    isSilentRefreshInProgress ||
                    snapshot.isStillWatchingPromptVisible
                ) {
                    continue
                }
                val decoder = h264Decoder ?: continue
                val reason = evaluateStreamHealth(
                    nowMs = System.currentTimeMillis(),
                    lastDataAtMs = decoder.lastDataReceivedAtMs,
                    lastDecodedAtMs = decoder.lastFrameDecodedAtMs,
                    lastResetAtMs = lastStreamResetAtMs
                )
                if (reason != null) {
                    triggerSilentStreamRefresh(reason)
                }
            }
        }
    }

    private fun triggerAutoReconnect() {
        if (isUserManualDisconnect || isPausedForScreenOff || !_uiState.value.streamConfig.autoReconnect || _uiState.value.isDemoMode) {
            return
        }
        if (reconnectJob?.isActive == true) return

        reconnectJob = viewModelScope.launch {
            var attempt = 1
            while (!isUserManualDisconnect && !isPausedForScreenOff && _uiState.value.streamConfig.autoReconnect && !_uiState.value.isDemoMode) {
                delay(3000)
                if (isUserManualDisconnect || isPausedForScreenOff || !_uiState.value.streamConfig.autoReconnect || _uiState.value.isDemoMode) break

                log("Auto-reconnect attempt #$attempt...")
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.CONNECTING,
                        statusMessage = "Connection lost. Reconnecting to ${it.activeDevice.name} (attempt #$attempt)..."
                    )
                }

                val device = _uiState.value.activeDevice
                val config = _uiState.value.streamConfig
                val attemptToken = activeSessionToken.incrementAndGet()
                withContext(Dispatchers.IO) {
                    try {
                        if (device.port == 27183 || config.protocol == StreamProtocol.SCRCPY_DIRECT_SOCKET) {
                            connectViaScrcpySocket(device, isSilentRefresh = false, sessionToken = attemptToken)
                        } else {
                            connectViaAdb(device, isSilentRefresh = false, sessionToken = attemptToken)
                        }
                    } catch (e: Exception) {
                        log("Auto-reconnect attempt #$attempt error: ${e.message}")
                    }
                }

                delay(2000)
                if (_uiState.value.connectionState == ConnectionState.CONNECTED_STREAMING) {
                    log("Auto-reconnect successfully restored stream")
                    break
                }
                attempt++
            }
        }
    }

    fun startDemoMode() {
        initialAutoConnectJob?.cancel()
        initialAutoConnectJob = null
        isUserManualDisconnect = true
        isPausedForScreenOff = false
        surfaceDestroyedWhileStreaming = false
        wasDemoModeBeforePause = false
        pausedDevice = null
        reconnectJob?.cancel()
        reconnectJob = null
        disconnect()
        _uiState.update {
            it.copy(
                isDemoMode = true,
                connectionState = ConnectionState.CONNECTED_STREAMING,
                statusMessage = "Simulated Android TV Mode (Interactive)",
                activeDevice = it.activeDevice.copy(name = "Demo Android TV (Interactive)", model = "Simulated Stream")
            )
        }
        log("Started Interactive Demo TV simulation")
        resetInactivityTimer()
        val surface = currentSurface
        if (surface != null) {
            demoGenerator?.stop()
            demoGenerator = DemoStreamGenerator(surface) { stats ->
                _uiState.update { it.copy(streamStats = stats) }
            }.apply { start() }
        }
    }

    fun onAppBackgrounded(isScreenOff: Boolean = false) {
        isAppInForeground = false
        if (isScreenOff && !_uiState.value.streamConfig.disconnectOnScreenOff) {
            return
        }
        pauseActiveSession(
            statusMessage = if (isScreenOff) {
                "Disconnected while screen is off to save battery (auto-reconnects on unlock)"
            } else {
                "Disconnected while app is in background (auto-reconnects on return)"
            },
            logMessage = if (isScreenOff) {
                "Device screen turned off. Cleanly disconnected TV stream."
            } else {
                "App moved to background. Cleanly disconnected TV stream."
            }
        )
    }

    fun onAppForegrounded() {
        isAppInForeground = true
        if (keyguardManager?.isKeyguardLocked == true) {
            return
        }
        resumePausedSession("App visible & unlocked. Reconnecting stream...")
    }

    fun onDeviceScreenOff() {
        if (!_uiState.value.streamConfig.disconnectOnScreenOff) {
            return
        }
        pauseActiveSession(
            statusMessage = "Disconnected while screen is off to save battery (auto-reconnects on unlock)",
            logMessage = "Device screen turned off. Cleanly disconnected TV stream."
        )
    }

    fun onDeviceScreenOn() {
        if (!isAppInForeground || keyguardManager?.isKeyguardLocked == true) return
        resumePausedSession("Device unlocked with app visible. Reconnecting stream...")
    }

    private fun pauseActiveSession(statusMessage: String, logMessage: String) {
        if (isPausedForScreenOff) return
        val state = _uiState.value.connectionState
        val hasActiveSession = state == ConnectionState.CONNECTED_STREAMING ||
            state == ConnectionState.CONNECTING ||
            state == ConnectionState.AUTHENTICATING ||
            state == ConnectionState.SCANNING ||
            reconnectJob?.isActive == true

        if (!hasActiveSession || (isUserManualDisconnect && !_uiState.value.isDemoMode)) {
            return
        }

        isPausedForScreenOff = true
        surfaceDestroyedWhileStreaming = false
        wasDemoModeBeforePause = _uiState.value.isDemoMode
        pausedDevice = _uiState.value.activeDevice

        cancelInactivityTimers()
        streamWatchdogJob?.cancel()
        streamWatchdogJob = null
        stopHdrDetectionPolling(resetDetected = true)
        activeSessionToken.incrementAndGet()
        isSilentRefreshInProgress = false
        initialAutoConnectJob?.cancel()
        initialAutoConnectJob = null
        connectJob?.cancel()
        connectJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        adbClient?.close()
        adbClient = null
        scrcpyClient?.close()
        scrcpyClient = null
        h264Decoder?.release()
        h264Decoder = null
        demoGenerator?.stop()
        demoGenerator = null
        releaseWifiLock()

        _uiState.update {
            it.copy(
                connectionState = ConnectionState.PAUSED,
                statusMessage = statusMessage,
                streamStats = StreamStats(),
                isStillWatchingPromptVisible = false,
                stillWatchingRemainingSeconds = STILL_WATCHING_COUNTDOWN_SECONDS
            )
        }
        log(logMessage)
    }

    private fun resumePausedSession(logMessage: String) {
        if (!isPausedForScreenOff) return
        isPausedForScreenOff = false
        surfaceDestroyedWhileStreaming = false
        val wasDemo = wasDemoModeBeforePause
        val targetDevice = pausedDevice ?: _uiState.value.activeDevice
        wasDemoModeBeforePause = false
        pausedDevice = null

        log(logMessage)
        if (wasDemo) {
            startDemoMode()
        } else {
            connectToDeviceInternal(targetDevice, applyAutoFullscreenOnConnect = false)
        }
    }

    fun reconnectNow() {
        reportUserInteraction()
        if (isPausedForScreenOff) {
            resumePausedSession("Manual reconnect requested.")
        } else if (_uiState.value.isDemoMode) {
            startDemoMode()
        } else {
            connectToDevice(_uiState.value.activeDevice)
        }
    }

    fun reportUserInteraction() {
        val state = _uiState.value
        if (state.isStillWatchingPromptVisible) return
        if (state.connectionState == ConnectionState.CONNECTED_STREAMING && state.streamConfig.inactivityPauseEnabled) {
            resetInactivityTimer()
        }
    }

    fun confirmStillWatching() {
        cancelInactivityTimers()
        log("Viewer confirmed still watching. Reset inactivity timer.")
        resetInactivityTimer()
    }

    fun pauseForInactivity() {
        cancelInactivityTimers()
        pauseActiveSession(
            statusMessage = "Paused due to inactivity so device can sleep (auto-reconnects on wake/unlock)",
            logMessage = "Paused stream due to inactivity so device can sleep."
        )
    }

    private fun cancelInactivityTimers(hidePrompt: Boolean = true) {
        inactivityJob?.cancel()
        inactivityJob = null
        stillWatchingCountdownJob?.cancel()
        stillWatchingCountdownJob = null
        if (hidePrompt && (_uiState.value.isStillWatchingPromptVisible ||
                _uiState.value.stillWatchingRemainingSeconds != STILL_WATCHING_COUNTDOWN_SECONDS)
        ) {
            _uiState.update {
                it.copy(
                    isStillWatchingPromptVisible = false,
                    stillWatchingRemainingSeconds = STILL_WATCHING_COUNTDOWN_SECONDS
                )
            }
        }
    }

    private fun resetInactivityTimer() {
        inactivityJob?.cancel()
        inactivityJob = null
        stillWatchingCountdownJob?.cancel()
        stillWatchingCountdownJob = null
        if (_uiState.value.isStillWatchingPromptVisible) {
            _uiState.update {
                it.copy(
                    isStillWatchingPromptVisible = false,
                    stillWatchingRemainingSeconds = STILL_WATCHING_COUNTDOWN_SECONDS
                )
            }
        }

        val state = _uiState.value
        if (!state.streamConfig.inactivityPauseEnabled ||
            state.connectionState != ConnectionState.CONNECTED_STREAMING ||
            isPausedForScreenOff
        ) {
            return
        }

        val timeoutMinutes = state.streamConfig.inactivityTimeoutMinutes.coerceIn(1, 180)
        inactivityJob = viewModelScope.launch {
            delay(timeoutMinutes * idleMinuteMillis)
            if (_uiState.value.connectionState == ConnectionState.CONNECTED_STREAMING &&
                _uiState.value.streamConfig.inactivityPauseEnabled &&
                !isPausedForScreenOff
            ) {
                startStillWatchingCountdown()
            }
        }
    }

    private fun startStillWatchingCountdown() {
        stillWatchingCountdownJob?.cancel()
        _uiState.update {
            it.copy(
                isStillWatchingPromptVisible = true,
                stillWatchingRemainingSeconds = STILL_WATCHING_COUNTDOWN_SECONDS
            )
        }
        log("No user interaction detected. Asking 'Are you still watching?' (2 min countdown).")
        stillWatchingCountdownJob = viewModelScope.launch {
            for (remaining in (STILL_WATCHING_COUNTDOWN_SECONDS - 1) downTo 0) {
                delay(countdownTickMillis)
                if (!_uiState.value.isStillWatchingPromptVisible ||
                    _uiState.value.connectionState != ConnectionState.CONNECTED_STREAMING
                ) {
                    return@launch
                }
                _uiState.update { it.copy(stillWatchingRemainingSeconds = remaining) }
                if (remaining == 0) {
                    pauseForInactivity()
                    return@launch
                }
            }
        }
    }

    fun userDisconnect() {
        isUserManualDisconnect = true
        isPausedForScreenOff = false
        surfaceDestroyedWhileStreaming = false
        wasDemoModeBeforePause = false
        pausedDevice = null
        reconnectJob?.cancel()
        reconnectJob = null
        disconnect()
    }

    fun deleteRecentDevice(device: TvDevice) {
        prefsManager.removeRecentDevice(device.ip)
        _uiState.update { it.copy(recentDevices = prefsManager.getRecentDevices()) }
        log("Deleted recent device: ${device.name} (${device.ip})")
    }

    fun disconnect() {
        initialAutoConnectJob?.cancel()
        initialAutoConnectJob = null
        streamWatchdogJob?.cancel()
        streamWatchdogJob = null
        stopHdrDetectionPolling(resetDetected = true)
        activeSessionToken.incrementAndGet()
        isSilentRefreshInProgress = false
        pendingAutoFullscreenOnConnect = false
        cancelInactivityTimers()
        connectJob?.cancel()
        connectJob = null
        adbClient?.close()
        adbClient = null
        scrcpyClient?.close()
        scrcpyClient = null
        h264Decoder?.release()
        h264Decoder = null
        demoGenerator?.stop()
        demoGenerator = null
        releaseWifiLock()

        _uiState.update {
            it.copy(
                connectionState = ConnectionState.DISCONNECTED,
                statusMessage = "Disconnected",
                isDemoMode = false,
                streamStats = StreamStats(),
                isStillWatchingPromptVisible = false,
                stillWatchingRemainingSeconds = STILL_WATCHING_COUNTDOWN_SECONDS
            )
        }
        log("Session disconnected")
    }

    fun scanSubnet() {
        scanJob?.cancel()
        _uiState.update {
            it.copy(
                isScanning = true,
                discoveredDevices = emptyList(),
                statusMessage = "Scanning Wi-Fi subnet for Android TVs..."
            )
        }
        log("Subnet scan started on local network")

        scanJob = viewModelScope.launch {
            val found = scanner.scanLocalSubnet { dev ->
                _uiState.update { current ->
                    val updated = (current.discoveredDevices + dev).distinctBy { it.ip }
                    current.copy(discoveredDevices = updated)
                }
                log("Found device: ${dev.name} at ${dev.ip}:${dev.port} (${dev.latencyMs}ms)")
            }
            _uiState.update {
                it.copy(
                    isScanning = false,
                    statusMessage = if (found.isEmpty()) "No TVs found on local subnet. Check TV IP in Network Settings." else "Scan complete. Found ${found.size} TV(s)."
                )
            }
        }
    }

    fun sendTvKey(key: TvKey) {
        reportUserInteraction()
        triggerHaptic()
        log("Remote key: ${key.description} (${key.code})")
        if (_uiState.value.isDemoMode) {
            demoGenerator?.handleKey(key)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            adbClient?.executeCommand("input keyevent ${key.code}")
            scrcpyClient?.sendKey(key.code)
        }
    }

    fun sendTouchTap(normX: Float, normY: Float) {
        reportUserInteraction()
        if (!_uiState.value.streamConfig.touchEnabled) return
        triggerHaptic()
        val stats = _uiState.value.streamStats
        val tvX = (normX * stats.width).toInt().coerceIn(0, stats.width)
        val tvY = (normY * stats.height).toInt().coerceIn(0, stats.height)
        log("Touch tap at TV coordinates: ($tvX, $tvY)")

        if (_uiState.value.isDemoMode) {
            demoGenerator?.handleTap(normX, normY)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            adbClient?.executeCommand("input tap $tvX $tvY")
        }
    }

    fun sendTextToTv(text: String) {
        reportUserInteraction()
        if (text.isBlank()) return
        log("Typing text to TV: \"$text\"")
        val escaped = text.replace(" ", "%s").replace("\"", "\\\"")
        viewModelScope.launch(Dispatchers.IO) {
            adbClient?.executeCommand("input text \"$escaped\"")
        }
    }

    fun launchAppOnTv(packageName: String) {
        reportUserInteraction()
        triggerHaptic()
        log("Launching app on TV: $packageName")
        viewModelScope.launch(Dispatchers.IO) {
            adbClient?.executeCommand("monkey -p $packageName -c android.intent.category.LAUNCHER 1")
        }
    }

    fun cycleHdrFixMode() {
        reportUserInteraction()
        triggerHaptic()
        if (!_uiState.value.streamConfig.hdrFixEnabled) return
        val nextMode = _uiState.value.hdrFixMode.next()
        prefsManager.saveHdrFixMode(nextMode)
        hdrDebouncer.reset(false)
        _uiState.update {
            it.copy(
                hdrFixMode = nextMode,
                autoHdrDetected = false
            )
        }
        log("HDR Fix mode switched to ${nextMode.name}")
        syncHdrDetectionPolling()
    }

    internal fun syncHdrDetectionPolling() {
        val state = _uiState.value
        val shouldPoll = state.streamConfig.hdrFixEnabled &&
            state.hdrFixMode == HdrFixMode.AUTO &&
            state.connectionState == ConnectionState.CONNECTED_STREAMING &&
            !state.isDemoMode
        if (!shouldPoll) {
            stopHdrDetectionPolling(resetDetected = true)
            return
        }
        if (hdrDetectionJob?.isActive == true) return

        hdrDebouncer.reset(false)
        hdrDetectionJob = viewModelScope.launch {
            while (true) {
                val cur = _uiState.value
                if (!cur.streamConfig.hdrFixEnabled ||
                    cur.hdrFixMode != HdrFixMode.AUTO ||
                    cur.connectionState != ConnectionState.CONNECTED_STREAMING ||
                    cur.isDemoMode
                ) {
                    stopHdrDetectionPolling(resetDetected = true)
                    break
                }

                // Treat query failure, timeout, or empty output as no HDR (falls back to unfiltered playback)
                val rawOutput = try {
                    val custom = hdrQueryProvider
                    if (custom != null) {
                        custom()
                    } else {
                        adbClient?.queryShell(HdrSignalDetector.DUMPSYS_HDR_COMMAND, timeoutMs = 1_500L)
                    }
                } catch (_: Exception) {
                    null
                }
                val detectedThisPoll = if (rawOutput.isNullOrBlank()) {
                    false
                } else {
                    HdrSignalDetector.detectHdr(rawOutput)
                }

                val stableDetected = hdrDebouncer.record(detectedThisPoll)
                if (_uiState.value.autoHdrDetected != stableDetected) {
                    _uiState.update { it.copy(autoHdrDetected = stableDetected) }
                    log(if (stableDetected) "Auto HDR Fix: HDR Filter On" else "Auto HDR Fix: HDR Filter Off")
                }

                delay(hdrPollIntervalMs)
            }
        }
    }

    private fun stopHdrDetectionPolling(resetDetected: Boolean) {
        hdrDetectionJob?.cancel()
        hdrDetectionJob = null
        if (resetDetected) {
            hdrDebouncer.reset(false)
            if (_uiState.value.autoHdrDetected) {
                _uiState.update { it.copy(autoHdrDetected = false) }
            }
        }
    }

    fun updateConfig(config: StreamConfig) {
        adaptiveStepLevel = 0
        lastAdaptiveStepDownAtMs = 0L
        val wasRemoteEnabled = _uiState.value.streamConfig.enableRemoteControl
        val wasHdrEnabled = _uiState.value.streamConfig.hdrFixEnabled
        val nextHdrMode = when {
            !wasHdrEnabled && config.hdrFixEnabled -> prefsManager.getHdrFixModeForLaunch()
            else -> _uiState.value.hdrFixMode
        }
        _uiState.update {
            it.copy(
                activeDevice = it.activeDevice.copy(isAutoConnect = config.autoConnectOnLaunch),
                streamConfig = config,
                showStatsHud = config.showStatsHud,
                hdrFixMode = nextHdrMode,
                autoHdrDetected = if (!config.hdrFixEnabled) false else it.autoHdrDetected,
                isRemoteVisible = when {
                    !config.enableRemoteControl -> false
                    !wasRemoteEnabled && config.enableRemoteControl -> true
                    else -> it.isRemoteVisible
                }
            )
        }
        prefsManager.saveStreamConfig(config)
        syncHdrDetectionPolling()
        if (config.inactivityPauseEnabled) {
            resetInactivityTimer()
        } else {
            cancelInactivityTimers()
        }
        log("Updated stream config: ${config.resolution.label}, ${config.bitrateMbps} Mbps, HUD: ${config.showStatsHud}, AutoReconnect: ${config.autoReconnect}, IdlePause: ${config.inactivityPauseEnabled} (${config.inactivityTimeoutMinutes}m), HDRFix: ${config.hdrFixEnabled}")
    }

    fun toggleRemote() {
        reportUserInteraction()
        triggerHaptic()
        _uiState.update { it.copy(isRemoteVisible = !it.isRemoteVisible) }
    }

    fun toggleFullscreen() {
        reportUserInteraction()
        triggerHaptic()
        _uiState.update { current ->
            val enteringFullscreen = !current.isFullscreen
            if (!enteringFullscreen) {
                pendingAutoFullscreenOnConnect = false
            }
            current.copy(
                isFullscreen = enteringFullscreen,
                isRemoteVisible = if (enteringFullscreen) {
                    false
                } else if (current.streamConfig.enableRemoteControl) {
                    true
                } else {
                    current.isRemoteVisible
                }
            )
        }
    }

    fun toggleStatsHud() {
        reportUserInteraction()
        val newHud = !_uiState.value.showStatsHud
        _uiState.update { it.copy(showStatsHud = newHud) }
        val updatedConfig = _uiState.value.streamConfig.copy(showStatsHud = newHud)
        prefsManager.saveStreamConfig(updatedConfig)
    }

    fun setConnectDialogOpen(open: Boolean) {
        reportUserInteraction()
        _uiState.update { it.copy(isConnectDialogOpen = open) }
    }

    fun setSettingsOpen(open: Boolean) {
        reportUserInteraction()
        _uiState.update { it.copy(isSettingsOpen = open) }
    }

    fun setGuideOpen(open: Boolean) {
        reportUserInteraction()
        if (!open) {
            if (!prefsManager.hasSeenSetupGuide()) {
                prefsManager.setHasSeenSetupGuide(true)
            }
            val shouldOpenConnect = pendingConnectAfterFirstGuide
            pendingConnectAfterFirstGuide = false
            _uiState.update {
                it.copy(
                    isGuideOpen = false,
                    isConnectDialogOpen = if (shouldOpenConnect) true else it.isConnectDialogOpen
                )
            }
        } else {
            _uiState.update { it.copy(isGuideOpen = true) }
        }
    }

    fun setKeyboardInputOpen(open: Boolean) {
        reportUserInteraction()
        _uiState.update { it.copy(isKeyboardInputOpen = open) }
    }

    private fun triggerHaptic() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(20)
            }
        } catch (_: Exception) {}
    }

    private fun log(msg: String) {
        Log.d(TAG, msg)
        _uiState.update {
            val logs = (listOf("[${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())}] $msg") + it.connectionLogs).take(40)
            it.copy(connectionLogs = logs)
        }
    }

    override fun onCleared() {
        super.onCleared()
        releaseWifiLock()
        try {
            getApplication<Application>().unregisterReceiver(screenStateReceiver)
        } catch (_: Exception) {}
        disconnect()
    }
}
