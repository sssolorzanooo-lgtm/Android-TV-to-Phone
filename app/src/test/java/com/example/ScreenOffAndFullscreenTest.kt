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
}
