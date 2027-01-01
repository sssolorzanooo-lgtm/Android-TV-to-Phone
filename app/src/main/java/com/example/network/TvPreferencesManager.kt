package com.example.network

import android.content.Context
import android.content.SharedPreferences
import com.example.model.AspectRatioMode
import com.example.model.HdrFixMode
import com.example.model.StreamConfig
import com.example.model.StreamProtocol
import com.example.model.StreamResolution
import com.example.model.TvDevice
import org.json.JSONArray
import org.json.JSONObject

class TvPreferencesManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("tv_mirror_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_LAST_IP = "last_tv_ip"
        private const val KEY_LAST_PORT = "last_tv_port"
        private const val KEY_LAST_NAME = "last_tv_name"
        private const val KEY_AUTO_CONNECT = "auto_connect_on_launch"
        private const val KEY_PROTOCOL = "stream_protocol"
        private const val KEY_RESOLUTION = "stream_resolution"
        private const val KEY_BITRATE = "stream_bitrate"
        private const val KEY_ASPECT_RATIO = "aspect_ratio"
        private const val KEY_AUTO_FULLSCREEN = "auto_fullscreen_on_connect"
        private const val KEY_ENABLE_REMOTE = "enable_remote_control"
        private const val KEY_TOUCH_ENABLED = "touch_mirroring_enabled"
        private const val KEY_SHOW_STATS_HUD = "show_stats_hud_overlay"
        private const val KEY_AUTO_RECONNECT = "auto_reconnect_on_disconnect"
        private const val KEY_DISCONNECT_ON_SCREEN_OFF = "disconnect_on_screen_off"
        private const val KEY_INACTIVITY_PAUSE_ENABLED = "inactivity_pause_enabled"
        private const val KEY_INACTIVITY_TIMEOUT_MINUTES = "inactivity_timeout_minutes"
        private const val KEY_HDR_FIX_ENABLED = "hdr_fix_enabled"
        private const val KEY_HDR_FIX_MODE = "hdr_fix_mode"
        private const val KEY_HAS_SEEN_SETUP_GUIDE = "has_seen_setup_guide"
        private const val KEY_RECENT_DEVICES = "recent_devices_json"
    }

    fun getHdrFixModeForLaunch(): HdrFixMode {
        val raw = prefs.getString(KEY_HDR_FIX_MODE, HdrFixMode.AUTO.name)
        val saved = runCatching { HdrFixMode.valueOf(raw ?: HdrFixMode.AUTO.name) }
            .getOrDefault(HdrFixMode.AUTO)
        // Manual ON is temporary for the current session; revert to OFF on next launch.
        if (saved == HdrFixMode.ON) {
            saveHdrFixMode(HdrFixMode.OFF)
            return HdrFixMode.OFF
        }
        return saved
    }

    fun saveHdrFixMode(mode: HdrFixMode) {
        prefs.edit().putString(KEY_HDR_FIX_MODE, mode.name).apply()
    }

    fun hasSeenSetupGuide(): Boolean = prefs.getBoolean(KEY_HAS_SEEN_SETUP_GUIDE, false)

    fun setHasSeenSetupGuide(seen: Boolean) {
        prefs.edit().putBoolean(KEY_HAS_SEEN_SETUP_GUIDE, seen).apply()
    }

    fun getSavedDevice(): TvDevice {
        val ip = prefs.getString(KEY_LAST_IP, "") ?: ""
        val port = prefs.getInt(KEY_LAST_PORT, 5555)
        val name = prefs.getString(KEY_LAST_NAME, "") ?: ""
        val autoConnect = prefs.getBoolean(KEY_AUTO_CONNECT, false)
        return TvDevice(
            ip = ip,
            port = port,
            name = name,
            isAutoConnect = autoConnect
        )
    }

    fun saveDevice(device: TvDevice) {
        prefs.edit()
            .putString(KEY_LAST_IP, device.ip)
            .putInt(KEY_LAST_PORT, device.port)
            .putString(KEY_LAST_NAME, device.name)
            .putBoolean(KEY_AUTO_CONNECT, device.isAutoConnect)
            .apply()

        addToRecentDevices(device)
    }

    fun getStreamConfig(): StreamConfig {
        val resName = prefs.getString(KEY_RESOLUTION, StreamResolution.RES_720P.name)
        val resolution = runCatching { StreamResolution.valueOf(resName!!) }.getOrDefault(StreamResolution.RES_720P)

        val protoName = prefs.getString(KEY_PROTOCOL, StreamProtocol.AUTO.name)
        val protocol = runCatching { StreamProtocol.valueOf(protoName!!) }.getOrDefault(StreamProtocol.AUTO)

        val aspectName = prefs.getString(KEY_ASPECT_RATIO, AspectRatioMode.FIT_16_9.name)
        val aspect = runCatching { AspectRatioMode.valueOf(aspectName!!) }.getOrDefault(AspectRatioMode.FIT_16_9)

        val bitrate = prefs.getInt(KEY_BITRATE, 4)
        val autoConnect = prefs.getBoolean(KEY_AUTO_CONNECT, false)
        val autoFullscreen = prefs.getBoolean(KEY_AUTO_FULLSCREEN, true)
        val enableRemote = prefs.getBoolean(KEY_ENABLE_REMOTE, false)
        val touchEnabled = prefs.getBoolean(KEY_TOUCH_ENABLED, false)
        val showStatsHud = prefs.getBoolean(KEY_SHOW_STATS_HUD, false)
        val autoReconnect = prefs.getBoolean(KEY_AUTO_RECONNECT, true)
        val disconnectOnScreenOff = prefs.getBoolean(KEY_DISCONNECT_ON_SCREEN_OFF, true)
        val inactivityPauseEnabled = prefs.getBoolean(KEY_INACTIVITY_PAUSE_ENABLED, false)
        val inactivityTimeoutMinutes = prefs.getInt(KEY_INACTIVITY_TIMEOUT_MINUTES, 30).coerceIn(1, 180)
        val hdrFixEnabled = prefs.getBoolean(KEY_HDR_FIX_ENABLED, true)

        return StreamConfig(
            resolution = resolution,
            bitrateMbps = bitrate,
            protocol = protocol,
            aspectRatioMode = aspect,
            autoConnectOnLaunch = autoConnect,
            autoFullscreenOnConnect = autoFullscreen,
            enableRemoteControl = enableRemote,
            touchEnabled = touchEnabled,
            showStatsHud = showStatsHud,
            autoReconnect = autoReconnect,
            disconnectOnScreenOff = disconnectOnScreenOff,
            inactivityPauseEnabled = inactivityPauseEnabled,
            inactivityTimeoutMinutes = inactivityTimeoutMinutes,
            hdrFixEnabled = hdrFixEnabled
        )
    }

    fun saveStreamConfig(config: StreamConfig) {
        prefs.edit()
            .putString(KEY_RESOLUTION, config.resolution.name)
            .putString(KEY_PROTOCOL, config.protocol.name)
            .putString(KEY_ASPECT_RATIO, config.aspectRatioMode.name)
            .putInt(KEY_BITRATE, config.bitrateMbps)
            .putBoolean(KEY_AUTO_CONNECT, config.autoConnectOnLaunch)
            .putBoolean(KEY_AUTO_FULLSCREEN, config.autoFullscreenOnConnect)
            .putBoolean(KEY_ENABLE_REMOTE, config.enableRemoteControl)
            .putBoolean(KEY_TOUCH_ENABLED, config.touchEnabled)
            .putBoolean(KEY_SHOW_STATS_HUD, config.showStatsHud)
            .putBoolean(KEY_AUTO_RECONNECT, config.autoReconnect)
            .putBoolean(KEY_DISCONNECT_ON_SCREEN_OFF, config.disconnectOnScreenOff)
            .putBoolean(KEY_INACTIVITY_PAUSE_ENABLED, config.inactivityPauseEnabled)
            .putInt(KEY_INACTIVITY_TIMEOUT_MINUTES, config.inactivityTimeoutMinutes.coerceIn(1, 180))
            .putBoolean(KEY_HDR_FIX_ENABLED, config.hdrFixEnabled)
            .apply()
    }

    fun getRecentDevices(): List<TvDevice> {
        val jsonStr = prefs.getString(KEY_RECENT_DEVICES, null) ?: return emptyList()
        val list = mutableListOf<TvDevice>()
        return try {
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    TvDevice(
                        ip = obj.getString("ip"),
                        port = obj.getInt("port"),
                        name = obj.getString("name"),
                        model = obj.optString("model", "Android TV"),
                        lastConnected = obj.optLong("lastConnected", 0L)
                    )
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun removeRecentDevice(ip: String) {
        try {
            val current = getRecentDevices().filter { it.ip != ip }
            val arr = JSONArray()
            for (d in current) {
                val obj = JSONObject().apply {
                    put("ip", d.ip)
                    put("port", d.port)
                    put("name", d.name)
                    put("model", d.model)
                    put("lastConnected", d.lastConnected)
                }
                arr.put(obj)
            }
            prefs.edit().putString(KEY_RECENT_DEVICES, arr.toString()).apply()
        } catch (_: Exception) {}
    }

    private fun addToRecentDevices(device: TvDevice) {
        try {
            val current = getRecentDevices().filter { it.ip != device.ip }.toMutableList()
            current.add(0, device.copy(lastConnected = System.currentTimeMillis()))
            val slice = current.take(6)
            val arr = JSONArray()
            for (d in slice) {
                val obj = JSONObject().apply {
                    put("ip", d.ip)
                    put("port", d.port)
                    put("name", d.name)
                    put("model", d.model)
                    put("lastConnected", d.lastConnected)
                }
                arr.put(obj)
            }
            prefs.edit().putString(KEY_RECENT_DEVICES, arr.toString()).apply()
        } catch (_: Exception) {}
    }
}
