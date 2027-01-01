package com.example

import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.example.model.ConnectionState
import com.example.model.StreamConfig
import com.example.network.TvPreferencesManager
import com.example.ui.components.SettingsDialog
import com.example.ui.screens.MainTvMirrorScreen
import com.example.ui.theme.TVMirrorTheme
import com.example.ui.viewmodel.TvMirrorViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenOffAndFullscreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun streamPausesOnScreenOffAndReconnectsOnScreenOn() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = TvMirrorViewModel(app)

        viewModel.startDemoMode()
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)
        assertTrue(viewModel.uiState.value.isDemoMode)

        // Simulate device screen turning off
        viewModel.onDeviceScreenOff()
        assertEquals(ConnectionState.PAUSED, viewModel.uiState.value.connectionState)

        // Simulate device screen turning back on
        viewModel.onDeviceScreenOn()
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)
        assertTrue(viewModel.uiState.value.isDemoMode)
    }

    @Test
    fun manualDisconnectDoesNotPauseOrAutoReconnectOnScreenCycle() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = TvMirrorViewModel(app)

        viewModel.startDemoMode()
        viewModel.userDisconnect()
        assertEquals(ConnectionState.DISCONNECTED, viewModel.uiState.value.connectionState)

        viewModel.onDeviceScreenOff()
        assertEquals(ConnectionState.DISCONNECTED, viewModel.uiState.value.connectionState)

        viewModel.onDeviceScreenOn()
        assertEquals(ConnectionState.DISCONNECTED, viewModel.uiState.value.connectionState)
    }

    @Test
    fun streamPausesOnAppBackgroundAndReconnectsOnAppForeground() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = TvMirrorViewModel(app)

        viewModel.startDemoMode()
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)

        // Leave the app (Home / switch apps)
        viewModel.onAppBackgrounded(isScreenOff = false)
        assertEquals(ConnectionState.PAUSED, viewModel.uiState.value.connectionState)

        // Screen on/unlock while app is still in background should stay paused
        viewModel.onDeviceScreenOn()
        assertEquals(ConnectionState.PAUSED, viewModel.uiState.value.connectionState)

        // Return to the app -> reconnects automatically
        viewModel.onAppForegrounded()
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)
        assertTrue(viewModel.uiState.value.isDemoMode)
    }

    @Test
    fun screenOffDoesNotDisconnectWhenSettingIsDisabled() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = TvMirrorViewModel(app)

        viewModel.updateConfig(StreamConfig(disconnectOnScreenOff = false))
        viewModel.startDemoMode()
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)

        viewModel.onDeviceScreenOff()
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)

        val prefs = TvPreferencesManager(app)
        assertFalse(prefs.getStreamConfig().disconnectOnScreenOff)

        // Restore default for subsequent tests
        viewModel.updateConfig(StreamConfig(disconnectOnScreenOff = true))
        assertTrue(prefs.getStreamConfig().disconnectOnScreenOff)
    }

    @Test
    fun doesNotReconnectWhileLockedOrInBackgroundAndReconnectsWhenUnlockedAndVisible() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val keyguardManager = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val shadowKeyguard = Shadows.shadowOf(keyguardManager)
        val viewModel = TvMirrorViewModel(app)

        viewModel.startDemoMode()
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)

        // Screen turns off and device locks
        shadowKeyguard.setKeyguardLocked(true)
        viewModel.onDeviceScreenOff()
        viewModel.onAppBackgrounded(isScreenOff = true)
        assertEquals(ConnectionState.PAUSED, viewModel.uiState.value.connectionState)

        // Screen turns on behind lockscreen (app foreground lifecycle starts while still locked) -> must NOT reconnect
        viewModel.onAppForegrounded()
        viewModel.onDeviceScreenOn()
        assertEquals(ConnectionState.PAUSED, viewModel.uiState.value.connectionState)

        // Device unlocks while app is visible in foreground -> reconnects
        shadowKeyguard.setKeyguardLocked(false)
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)

        // Now user moves app to background, locks, and unlocks elsewhere -> must NOT reconnect
        shadowKeyguard.setKeyguardLocked(true)
        viewModel.onAppBackgrounded(isScreenOff = false)
        assertEquals(ConnectionState.PAUSED, viewModel.uiState.value.connectionState)

        shadowKeyguard.setKeyguardLocked(false)
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(ConnectionState.PAUSED, viewModel.uiState.value.connectionState)
    }

    @Test
    fun fullscreenButtonHiddenInitiallyAppearsOnTapAndDisappearsAfter5Seconds() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        TvPreferencesManager(app).setHasSeenSetupGuide(true)
        val viewModel = TvMirrorViewModel(app)
        viewModel.startDemoMode()

        composeTestRule.setContent {
            TVMirrorTheme {
                MainTvMirrorScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Enter fullscreen
        composeTestRule.runOnUiThread {
            viewModel.toggleFullscreen()
        }
        composeTestRule.waitForIdle()
        assertTrue(viewModel.uiState.value.isFullscreen)

        // Fullscreen exit button must be invisible initially
        composeTestRule.onNodeWithTag("fullscreen_exit_button").assertDoesNotExist()

        // Tap the screen once
        composeTestRule.onNodeWithTag("mirrored_video_surface").performTouchInput { click() }
        composeTestRule.waitForIdle()

        // Fullscreen exit button should now be visible
        composeTestRule.onNodeWithTag("fullscreen_exit_button").assertIsDisplayed()

        // Advance time past 5 seconds without pressing the fullscreen button
        composeTestRule.mainClock.advanceTimeBy(5100L)
        composeTestRule.waitForIdle()

        // Fullscreen exit button should disappear again
        composeTestRule.onNodeWithTag("fullscreen_exit_button").assertDoesNotExist()

        // Tap screen again and press the fullscreen exit button to exit fullscreen
        composeTestRule.onNodeWithTag("mirrored_video_surface").performTouchInput { click() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fullscreen_exit_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fullscreen_exit_button").performClick()
        composeTestRule.waitForIdle()

        assertFalse(viewModel.uiState.value.isFullscreen)
    }

    @Test
    fun settingsDialogInactivityToggleAndOneMinuteStepperPersistsConfig() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = TvPreferencesManager(app)
        prefs.saveStreamConfig(StreamConfig(inactivityPauseEnabled = false, inactivityTimeoutMinutes = 10))
        var savedConfig: StreamConfig? = null

        composeTestRule.setContent {
            TVMirrorTheme {
                SettingsDialog(
                    config = prefs.getStreamConfig(),
                    onSaveConfig = {
                        prefs.saveStreamConfig(it)
                        savedConfig = it
                    },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("inactivity_pause_switch"))
        composeTestRule.onNodeWithTag("inactivity_pause_switch").performClick()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("inactivity_minutes_value"))
        composeTestRule.onNodeWithTag("inactivity_minutes_value").assertTextEquals("10 min")

        composeTestRule.onNodeWithTag("inactivity_plus_button").performClick()
        composeTestRule.onNodeWithTag("inactivity_plus_button").performClick()
        composeTestRule.onNodeWithTag("inactivity_minutes_value").assertTextEquals("12 min")

        composeTestRule.onNodeWithTag("inactivity_minus_button").performClick()
        composeTestRule.onNodeWithTag("inactivity_minutes_value").assertTextEquals("11 min")

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("save_settings_button"))
        composeTestRule.onNodeWithTag("save_settings_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(savedConfig?.inactivityPauseEnabled == true)
        assertEquals(11, savedConfig?.inactivityTimeoutMinutes)
        assertTrue(prefs.getStreamConfig().inactivityPauseEnabled)
        assertEquals(11, prefs.getStreamConfig().inactivityTimeoutMinutes)

        // Restore defaults
        prefs.saveStreamConfig(StreamConfig())
    }

    @Test
    fun inactivityTimerShowsTwoMinutePromptPausesAndReconnectsOnWake() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = TvMirrorViewModel(app)
        viewModel.idleMinuteMillis = 30L
        viewModel.countdownTickMillis = 5L
        viewModel.updateConfig(
            StreamConfig(
                inactivityPauseEnabled = true,
                inactivityTimeoutMinutes = 2,
                disconnectOnScreenOff = true
            )
        )
        viewModel.startDemoMode()
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)

        // Advance Robolectric main looper past idle timeout (2 * 30ms = 60ms) -> prompt must appear
        val mainLooper = Shadows.shadowOf(android.os.Looper.getMainLooper())
        repeat(10) {
            if (!viewModel.uiState.value.isStillWatchingPromptVisible) {
                mainLooper.idleFor(java.time.Duration.ofMillis(20))
            }
        }
        assertTrue("Still Watching prompt should appear after idle timeout", viewModel.uiState.value.isStillWatchingPromptVisible)

        // User confirms still watching -> prompt dismisses and stream continues
        viewModel.confirmStillWatching()
        assertFalse(viewModel.uiState.value.isStillWatchingPromptVisible)
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)

        // Advance Robolectric main looper past idle timeout + 120 countdown ticks (60ms + 600ms)
        repeat(40) {
            if (viewModel.uiState.value.connectionState != ConnectionState.PAUSED) {
                mainLooper.idleFor(java.time.Duration.ofMillis(30))
            }
        }
        assertEquals(ConnectionState.PAUSED, viewModel.uiState.value.connectionState)
        assertFalse(viewModel.uiState.value.isStillWatchingPromptVisible)

        // Screen turns off while already paused for sleep, then turns back on unlocked -> reconnects normally
        viewModel.onDeviceScreenOff()
        assertEquals(ConnectionState.PAUSED, viewModel.uiState.value.connectionState)

        viewModel.onDeviceScreenOn()
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)

        // Clean up config defaults
        viewModel.updateConfig(StreamConfig())
    }

    @Test
    fun stillWatchingOverlayButtonsKeepWatchingOrPauseStream() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        TvPreferencesManager(app).setHasSeenSetupGuide(true)
        val viewModel = TvMirrorViewModel(app)
        viewModel.idleMinuteMillis = 25L
        viewModel.countdownTickMillis = 200L
        viewModel.updateConfig(StreamConfig(inactivityPauseEnabled = true, inactivityTimeoutMinutes = 1))
        viewModel.startDemoMode()

        composeTestRule.setContent {
            TVMirrorTheme {
                MainTvMirrorScreen(viewModel = viewModel)
            }
        }

        val mainLooper = Shadows.shadowOf(android.os.Looper.getMainLooper())
        repeat(10) {
            if (!viewModel.uiState.value.isStillWatchingPromptVisible) {
                mainLooper.idleFor(java.time.Duration.ofMillis(20))
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("still_watching_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("still_watching_countdown").assertIsDisplayed()

        // Tap Keep Watching -> overlay disappears and stream remains active
        composeTestRule.onNodeWithTag("still_watching_keep_button").performClick()
        composeTestRule.waitForIdle()
        assertFalse(viewModel.uiState.value.isStillWatchingPromptVisible)
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)

        // Advance clock again for prompt and tap Pause Stream Now
        repeat(10) {
            if (!viewModel.uiState.value.isStillWatchingPromptVisible) {
                mainLooper.idleFor(java.time.Duration.ofMillis(20))
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("still_watching_pause_button").performClick()
        composeTestRule.waitForIdle()

        assertFalse(viewModel.uiState.value.isStillWatchingPromptVisible)
        assertEquals(ConnectionState.PAUSED, viewModel.uiState.value.connectionState)

        viewModel.updateConfig(StreamConfig())
    }

    @Test
    fun firstLaunchShowsSetupGuideThenOpensConnectDialogWithBlankFieldsAndEmptyRecents() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = TvPreferencesManager(app)
        prefs.setHasSeenSetupGuide(false)

        val viewModel = TvMirrorViewModel(app)
        assertTrue(viewModel.uiState.value.isGuideOpen)
        assertFalse(viewModel.uiState.value.isConnectDialogOpen)
        assertEquals("", viewModel.uiState.value.activeDevice.ip)
        assertEquals("", viewModel.uiState.value.activeDevice.name)
        assertTrue(viewModel.uiState.value.recentDevices.isEmpty())

        composeTestRule.setContent {
            TVMirrorTheme {
                MainTvMirrorScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // First launch must show Android TV Setup Guide
        composeTestRule.onNodeWithText("Android TV Setup Guide").assertIsDisplayed()

        // Closing Setup Guide marks it seen and opens Connect Android TV dialog
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("close_guide_button"))
        composeTestRule.onNodeWithTag("close_guide_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(prefs.hasSeenSetupGuide())
        assertFalse(viewModel.uiState.value.isGuideOpen)
        assertTrue(viewModel.uiState.value.isConnectDialogOpen)

        composeTestRule.onNodeWithText("Connect Android TV").assertIsDisplayed()
        composeTestRule.onNodeWithTag("input_tv_ip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("input_tv_name").assertIsDisplayed()
        composeTestRule.onNodeWithText("Recent Android TVs").assertDoesNotExist()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("dialog_connect_button"))
        composeTestRule.onNodeWithTag("dialog_connect_button").assertIsNotEnabled()
    }

    @Test
    fun subsequentLaunchSkipsSetupGuideAndUsesRequestedSettingsDefaults() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = TvPreferencesManager(app)
        prefs.setHasSeenSetupGuide(true)

        val viewModel = TvMirrorViewModel(app)
        assertFalse(viewModel.uiState.value.isGuideOpen)
        assertFalse(viewModel.uiState.value.isConnectDialogOpen)

        val cfg = viewModel.uiState.value.streamConfig
        assertEquals(com.example.model.StreamResolution.RES_720P, cfg.resolution)
        assertEquals(4, cfg.bitrateMbps)
        assertTrue(cfg.autoFullscreenOnConnect)
        assertTrue(cfg.autoReconnect)
        assertTrue(cfg.disconnectOnScreenOff)
        assertFalse(cfg.enableRemoteControl)
        assertFalse(cfg.showStatsHud)
        assertFalse(cfg.inactivityPauseEnabled)
        assertFalse(cfg.touchEnabled)
        assertFalse(cfg.autoConnectOnLaunch)
        assertFalse(viewModel.uiState.value.isRemoteVisible)
    }

    @Test
    fun silentStreamRefreshKeepsUiLayoutAndDoesNotResetIdleAutoPauseTimer() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = TvMirrorViewModel(app)
        viewModel.idleMinuteMillis = 80L
        viewModel.countdownTickMillis = 50L
        viewModel.updateConfig(
            StreamConfig(
                inactivityPauseEnabled = true,
                inactivityTimeoutMinutes = 1,
                enableRemoteControl = true,
                autoFullscreenOnConnect = false
            )
        )
        viewModel.startDemoMode()
        viewModel.toggleFullscreen()
        assertTrue(viewModel.uiState.value.isFullscreen)
        assertFalse(viewModel.uiState.value.isRemoteVisible)

        val mainLooper = Shadows.shadowOf(android.os.Looper.getMainLooper())
        mainLooper.idleFor(java.time.Duration.ofMillis(45))
        assertFalse(viewModel.uiState.value.isStillWatchingPromptVisible)

        // Silent refresh in background must keep CONNECTED_STREAMING and fullscreen state untouched
        viewModel.applySilentRefreshStateForTest(ConnectionState.CONNECTING, "Connecting...")
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)
        assertTrue(viewModel.uiState.value.isFullscreen)

        viewModel.applySilentRefreshStateForTest(ConnectionState.CONNECTED_STREAMING, "Refreshed stream")
        assertEquals(ConnectionState.CONNECTED_STREAMING, viewModel.uiState.value.connectionState)
        assertTrue(viewModel.uiState.value.isFullscreen)
        assertFalse(viewModel.uiState.value.isRemoteVisible)

        // Remaining ~35ms of original 80ms idle timer (NOT reset to a fresh 80ms!) must trigger Still Watching
        mainLooper.idleFor(java.time.Duration.ofMillis(45))
        assertTrue(
            "Expected original Auto-Pause When Idle timer to fire without being reset by silent refresh",
            viewModel.uiState.value.isStillWatchingPromptVisible
        )

        // Even if another silent refresh finishes while the prompt is open, keep the prompt active
        viewModel.applySilentRefreshStateForTest(ConnectionState.CONNECTED_STREAMING, "Refreshed again")
        assertTrue(viewModel.uiState.value.isStillWatchingPromptVisible)

        viewModel.updateConfig(StreamConfig())
    }

    @Test
    fun adbClientRestartsStalledVideoCaptureInSocketWhenControlHeartbeatResponds() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val crypto = com.example.stream.AdbCrypto(app)
        val server = java.net.ServerSocket(0)
        val port = server.localPort

        var resetCount = 0
        var stalledReason: String? = null
        val execOpenCount = java.util.concurrent.atomic.AtomicInteger(0)
        val heartbeatResponded = java.util.concurrent.CountDownLatch(1)
        val secondStreamOpened = java.util.concurrent.CountDownLatch(1)

        fun writeAdbPacket(out: java.io.OutputStream, cmd: Int, arg0: Int, arg1: Int, payload: ByteArray) {
            val buf = java.nio.ByteBuffer.allocate(24 + payload.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            buf.putInt(cmd)
            buf.putInt(arg0)
            buf.putInt(arg1)
            buf.putInt(payload.size)
            var sum = 0
            for (b in payload) sum += (b.toInt() and 0xFF)
            buf.putInt(sum)
            buf.putInt(cmd xor -1)
            if (payload.isNotEmpty()) buf.put(payload)
            synchronized(out) {
                out.write(buf.array())
                out.flush()
            }
        }

        fun readAdbPacket(input: java.io.InputStream): com.example.stream.AdbProtocolClient.AdbMessage? {
            val hdr = ByteArray(24)
            var read = 0
            while (read < 24) {
                val n = input.read(hdr, read, 24 - read)
                if (n < 0) return null
                read += n
            }
            val b = java.nio.ByteBuffer.wrap(hdr).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val cmd = b.getInt()
            val a0 = b.getInt()
            val a1 = b.getInt()
            val len = b.getInt()
            val csum = b.getInt()
            val magic = b.getInt()
            val payload = ByteArray(len)
            var pRead = 0
            while (pRead < len) {
                val n = input.read(payload, pRead, len - pRead)
                if (n < 0) return null
                pRead += n
            }
            return com.example.stream.AdbProtocolClient.AdbMessage(cmd, a0, a1, len, csum, magic, payload)
        }

        val serverThread = Thread {
            try {
                server.accept().use { sock ->
                    val inp = sock.getInputStream()
                    val out = sock.getOutputStream()
                    var controlLocalId = -1
                    val controlRemoteId = 101
                    var videoRemoteSeq = 200

                    while (true) {
                        val msg = readAdbPacket(inp) ?: break
                        when (msg.command) {
                            com.example.stream.AdbProtocolClient.A_CNXN -> {
                                val banner = "device::ro.product.model=TestTV\u0000".toByteArray(Charsets.UTF_8)
                                writeAdbPacket(out, com.example.stream.AdbProtocolClient.A_CNXN, com.example.stream.AdbProtocolClient.ADB_VERSION, 256 * 1024, banner)
                            }
                            com.example.stream.AdbProtocolClient.A_OPEN -> {
                                val dest = String(msg.payload, Charsets.UTF_8)
                                if (dest.startsWith("shell:")) {
                                    controlLocalId = msg.arg0
                                    writeAdbPacket(out, com.example.stream.AdbProtocolClient.A_OKAY, controlRemoteId, controlLocalId, ByteArray(0))
                                } else if (dest.startsWith("exec:")) {
                                    val count = execOpenCount.incrementAndGet()
                                    val vRemote = videoRemoteSeq++
                                    writeAdbPacket(out, com.example.stream.AdbProtocolClient.A_OKAY, vRemote, msg.arg0, ByteArray(0))
                                    // Send one initial H.264 chunk, then intentionally stall video output
                                    val fakeNal = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0x00, 0x1F)
                                    writeAdbPacket(out, com.example.stream.AdbProtocolClient.A_WRTE, vRemote, msg.arg0, fakeNal)
                                    if (count >= 2) {
                                        secondStreamOpened.countDown()
                                    }
                                }
                            }
                            com.example.stream.AdbProtocolClient.A_WRTE -> {
                                writeAdbPacket(out, com.example.stream.AdbProtocolClient.A_OKAY, msg.arg1, msg.arg0, ByteArray(0))
                                val cmdText = String(msg.payload, Charsets.UTF_8)
                                if (msg.arg0 == controlLocalId && cmdText.contains("__TV_ALIVE__")) {
                                    writeAdbPacket(out, com.example.stream.AdbProtocolClient.A_WRTE, controlRemoteId, controlLocalId, "__TV_ALIVE__\n".toByteArray(Charsets.UTF_8))
                                    heartbeatResponded.countDown()
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { server.close() } catch (_: Exception) {}
            }
        }.apply { start() }

        val client = com.example.stream.AdbProtocolClient(
            context = app,
            crypto = crypto,
            onStateChanged = { _, _ -> },
            onVideoDataReceived = { _, _, _ -> },
            onStreamReset = { resetCount++ },
            onStreamStalled = { reason -> stalledReason = reason }
        ).apply {
            readPollTimeoutMs = 50
            videoStallTimeoutMs = 120L
            probeTimeoutMs = 300L
        }

        val job = CoroutineScope(Dispatchers.IO).launch {
            client.connectAndStream("127.0.0.1", port)
        }

        assertTrue(heartbeatResponded.await(3, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(secondStreamOpened.await(3, java.util.concurrent.TimeUnit.SECONDS))
        client.close()
        job.cancel()
        try { server.close() } catch (_: Exception) {}
        serverThread.join(1000)

        assertTrue("Expected in-socket onStreamReset to fire on video stall", resetCount >= 1)
        assertTrue("Expected a second exec: stream to open inside the existing socket", execOpenCount.get() >= 2)
        assertEquals(null, stalledReason)
    }

    @Test
    fun adbClientNotifiesStreamStalledWhenHeartbeatTimesOut() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val crypto = com.example.stream.AdbCrypto(app)
        val server = java.net.ServerSocket(0)
        val port = server.localPort
        val stalledLatch = java.util.concurrent.CountDownLatch(1)
        var stalledReason: String? = null

        fun writeAdbPacket(out: java.io.OutputStream, cmd: Int, arg0: Int, arg1: Int, payload: ByteArray) {
            val buf = java.nio.ByteBuffer.allocate(24 + payload.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            buf.putInt(cmd)
            buf.putInt(arg0)
            buf.putInt(arg1)
            buf.putInt(payload.size)
            var sum = 0
            for (b in payload) sum += (b.toInt() and 0xFF)
            buf.putInt(sum)
            buf.putInt(cmd xor -1)
            if (payload.isNotEmpty()) buf.put(payload)
            synchronized(out) {
                out.write(buf.array())
                out.flush()
            }
        }

        fun readAdbPacket(input: java.io.InputStream): com.example.stream.AdbProtocolClient.AdbMessage? {
            val hdr = ByteArray(24)
            var read = 0
            while (read < 24) {
                val n = input.read(hdr, read, 24 - read)
                if (n < 0) return null
                read += n
            }
            val b = java.nio.ByteBuffer.wrap(hdr).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val cmd = b.getInt()
            val a0 = b.getInt()
            val a1 = b.getInt()
            val len = b.getInt()
            val csum = b.getInt()
            val magic = b.getInt()
            val payload = ByteArray(len)
            var pRead = 0
            while (pRead < len) {
                val n = input.read(payload, pRead, len - pRead)
                if (n < 0) return null
                pRead += n
            }
            return com.example.stream.AdbProtocolClient.AdbMessage(cmd, a0, a1, len, csum, magic, payload)
        }

        val serverThread = Thread {
            try {
                server.accept().use { sock ->
                    val inp = sock.getInputStream()
                    val out = sock.getOutputStream()
                    while (true) {
                        val msg = readAdbPacket(inp) ?: break
                        when (msg.command) {
                            com.example.stream.AdbProtocolClient.A_CNXN -> {
                                val banner = "device::ro.product.model=TestTV\u0000".toByteArray(Charsets.UTF_8)
                                writeAdbPacket(out, com.example.stream.AdbProtocolClient.A_CNXN, com.example.stream.AdbProtocolClient.ADB_VERSION, 256 * 1024, banner)
                            }
                            com.example.stream.AdbProtocolClient.A_OPEN -> {
                                val dest = String(msg.payload, Charsets.UTF_8)
                                if (dest.startsWith("exec:")) {
                                    writeAdbPacket(out, com.example.stream.AdbProtocolClient.A_OKAY, 300, msg.arg0, ByteArray(0))
                                    val fakeNal = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte())
                                    writeAdbPacket(out, com.example.stream.AdbProtocolClient.A_WRTE, 300, msg.arg0, fakeNal)
                                    // Go completely silent on both video and control probes
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { server.close() } catch (_: Exception) {}
            }
        }.apply { start() }

        val client = com.example.stream.AdbProtocolClient(
            context = app,
            crypto = crypto,
            onStateChanged = { _, _ -> },
            onVideoDataReceived = { _, _, _ -> },
            onStreamReset = {},
            onStreamStalled = { reason ->
                stalledReason = reason
                stalledLatch.countDown()
            }
        ).apply {
            readPollTimeoutMs = 50
            videoStallTimeoutMs = 100L
            probeTimeoutMs = 120L
        }

        val job = CoroutineScope(Dispatchers.IO).launch {
            client.connectAndStream("127.0.0.1", port)
        }

        assertTrue("Expected onStreamStalled to fire when ADB heartbeat times out", stalledLatch.await(3, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(stalledReason != null)
        client.close()
        job.cancel()
        try { server.close() } catch (_: Exception) {}
        serverThread.join(1000)
    }

    @Test
    fun legacyDecoderFastForwardsBacklogAtIdrKeyframeAndSignalsAdaptiveLag() {
        val surface = android.view.Surface(android.graphics.SurfaceTexture(0))
        var lagSignaled = false
        val legacyDecoder = com.example.stream.H264Decoder(
            surface = surface,
            isLegacyDevice = true,
            onAdaptiveLagSignal = { lagSignaled = true }
        ) {}
        val modernDecoder = com.example.stream.H264Decoder(
            surface = surface,
            isLegacyDevice = false
        ) {}

        assertEquals(40, legacyDecoder.maxQueueCapacityForTest())
        assertEquals(90, modernDecoder.maxQueueCapacityForTest())

        // Queue SPS + 12 P-frames (> legacy fastForwardThreshold of 6)
        legacyDecoder.enqueueNalForTest(byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x67, 0x42), 7)
        repeat(12) { idx ->
            legacyDecoder.enqueueNalForTest(byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x41, idx.toByte()), 1)
        }
        assertEquals(13, legacyDecoder.queueSizeForTest())

        // Fresh IDR keyframe arrives -> stale P-frames flushed while preserving SPS and queueing IDR
        legacyDecoder.enqueueNalForTest(byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte()), 5)
        assertEquals(2, legacyDecoder.queueSizeForTest())
        assertEquals(12L, legacyDecoder.droppedFramesForTest())
        assertTrue("Expected adaptive lag callback to fire after >=12 backlog drops", lagSignaled)

        surface.release()
    }

    @Test
    fun android7WatchdogCatchesTricklePacketDecodeStallAtFourAndHalfSeconds() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = TvMirrorViewModel(app)
        viewModel.applyWatchdogProfile(legacyAndroid7 = true)

        assertEquals(1_500L, viewModel.watchdogPollIntervalMs)
        assertEquals(4_500L, viewModel.decoderStallTimeoutMs)
        assertEquals(9_000L, viewModel.totalSilenceFallbackTimeoutMs)

        // Sparse trickle packets arriving every ~3.5s while decode stays frozen must NOT blind the watchdog
        val trickleReason = viewModel.evaluateStreamHealth(
            nowMs = 5_500L,
            lastDataAtMs = 5_000L,
            lastDecodedAtMs = 1_000L,
            lastResetAtMs = 1_000L
        )
        assertTrue("Expected 4.5s decode stall with trickle data to trigger refresh", trickleReason != null)

        // Healthy active decoding returns null
        val healthyReason = viewModel.evaluateStreamHealth(
            nowMs = 5_500L,
            lastDataAtMs = 5_200L,
            lastDecodedAtMs = 5_000L,
            lastResetAtMs = 1_000L
        )
        assertEquals(null, healthyReason)

        // Complete silence triggers fallback at 9s on Android 7
        val silentReason = viewModel.evaluateStreamHealth(
            nowMs = 10_000L,
            lastDataAtMs = 1_000L,
            lastDecodedAtMs = 1_000L,
            lastResetAtMs = 1_000L
        )
        assertTrue("Expected 9s total silence fallback on Android 7", silentReason != null)
    }

    @Test
    fun android7AdaptiveCaptureParamsStepDownWithoutMutatingSavedUserConfig() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = TvPreferencesManager(app)
        val userConfig = StreamConfig(
            resolution = com.example.model.StreamResolution.RES_1080P,
            bitrateMbps = 6
        )
        val viewModel = TvMirrorViewModel(app)
        viewModel.updateConfig(userConfig)

        assertEquals(Triple(1920, 1080, 3), viewModel.computeEffectiveCaptureParams(userConfig, legacyDevice = true, stepLevel = 0))
        assertEquals(Triple(1280, 720, 2), viewModel.computeEffectiveCaptureParams(userConfig, legacyDevice = true, stepLevel = 1))
        assertEquals(Triple(854, 480, 2), viewModel.computeEffectiveCaptureParams(userConfig, legacyDevice = true, stepLevel = 2))
        assertEquals(Triple(1920, 1080, 6), viewModel.computeEffectiveCaptureParams(userConfig, legacyDevice = false, stepLevel = 2))

        // Saved user settings must remain completely untouched
        assertEquals(com.example.model.StreamResolution.RES_1080P, prefs.getStreamConfig().resolution)
        assertEquals(6, prefs.getStreamConfig().bitrateMbps)

        // Restore default config
        viewModel.updateConfig(StreamConfig())
    }
}

