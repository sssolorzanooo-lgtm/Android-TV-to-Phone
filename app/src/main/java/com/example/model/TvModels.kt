package com.example.model

enum class ConnectionState {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    AUTHENTICATING, // Waiting for TV "Allow debugging" authorization
    CONNECTED_STREAMING,
    PAUSED,
    ERROR
}

enum class StreamProtocol {
    AUTO,
    ADB_SCREENRECORD,
    SCRCPY_DIRECT_SOCKET,
    DEMO_SIMULATION
}

enum class StreamResolution(val label: String, val width: Int, val height: Int) {
    RES_1080P("1080p (FHD)", 1920, 1080),
    RES_720P("720p (HD)", 1280, 720),
    RES_480P("480p (Fast)", 854, 480)
}

enum class AspectRatioMode(val label: String) {
    FIT_16_9("16:9 Fit"),
    FILL("Fill Screen"),
    ORIGINAL("Native")
}

data class TvDevice(
    val ip: String,
    val port: Int = 5555,
    val name: String = "Android TV",
    val model: String = "Generic TV",
    val lastConnected: Long = 0L,
    val isAutoConnect: Boolean = true,
    val isDiscovered: Boolean = false,
    val latencyMs: Long = 0L
)

data class StreamConfig(
    val resolution: StreamResolution = StreamResolution.RES_720P,
    val bitrateMbps: Int = 4,
    val maxFps: Int = 60,
    val protocol: StreamProtocol = StreamProtocol.AUTO,
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.FIT_16_9,
    val lowLatencyMode: Boolean = true,
    val autoConnectOnLaunch: Boolean = true,
    val touchEnabled: Boolean = true,
    val autoFullscreenOnConnect: Boolean = true,
    val enableRemoteControl: Boolean = true,
    val showStatsHud: Boolean = false,
    val autoReconnect: Boolean = true,
    val disconnectOnScreenOff: Boolean = true,
    val inactivityPauseEnabled: Boolean = false,
    val inactivityTimeoutMinutes: Int = 30
)

data class StreamStats(
    val fps: Float = 0f,
    val bitrateKbps: Long = 0L,
    val totalBytesReceived: Long = 0L,
    val framesDecoded: Long = 0L,
    val droppedFrames: Long = 0L,
    val width: Int = 1280,
    val height: Int = 720,
    val latencyMs: Long = 18L,
    val protocolUsed: String = "ADB/Scrcpy"
)

enum class TvKey(val code: Int, val description: String) {
    DPAD_UP(19, "Up"),
    DPAD_DOWN(20, "Down"),
    DPAD_LEFT(21, "Left"),
    DPAD_RIGHT(22, "Right"),
    DPAD_CENTER(23, "OK"),
    BACK(4, "Back"),
    HOME(3, "Home"),
    MENU(82, "Menu"),
    POWER(26, "Power"),
    VOLUME_UP(24, "Vol +"),
    VOLUME_DOWN(25, "Vol -"),
    VOLUME_MUTE(164, "Mute"),
    MEDIA_PLAY_PAUSE(85, "Play/Pause"),
    MEDIA_NEXT(87, "Next"),
    MEDIA_PREVIOUS(88, "Previous"),
    SETTINGS(176, "Settings")
}
