package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.model.StreamConfig
import com.example.model.TvDevice
import com.example.network.TvPreferencesManager
import com.example.ui.components.DeviceConnectDialog
import com.example.ui.components.SettingsDialog
import com.example.ui.components.TvKeyboardInputDialog
import com.example.ui.screens.MainTvMirrorScreen
import com.example.ui.theme.TVMirrorTheme
import com.example.ui.viewmodel.TvMirrorViewModel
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
class LandscapeSplitRemoteTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun settingsDialogHidesScreenTouchControlAndPlacesAutoPauseUnderAutoFullscreen() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = TvPreferencesManager(app)
        var savedConfig: StreamConfig? = null

        composeTestRule.setContent {
            TVMirrorTheme {
                SettingsDialog(
                    config = StreamConfig(touchEnabled = true),
                    onSaveConfig = { savedConfig = it },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("inactivity_pause_switch"))
        composeTestRule.waitForIdle()
        val autoFullscreenBounds = composeTestRule.onNodeWithTag("auto_fullscreen_switch").getBoundsInRoot()
        val autoPauseBoundsWhenAbove = composeTestRule.onNodeWithTag("inactivity_pause_switch").getBoundsInRoot()
        assertTrue(
            "Expected Auto-Pause When Idle below Auto Fullscreen on Connect ($autoFullscreenBounds vs $autoPauseBoundsWhenAbove)",
            autoFullscreenBounds.bottom <= autoPauseBoundsWhenAbove.top
        )

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("enable_remote_switch"))
        composeTestRule.waitForIdle()
        val autoPauseBounds = composeTestRule.onNodeWithTag("inactivity_pause_switch").getBoundsInRoot()
        val enableRemoteBounds = composeTestRule.onNodeWithTag("enable_remote_switch").getBoundsInRoot()
        assertTrue(
            "Expected Auto-Pause When Idle above Enable TV Remote Controls ($autoPauseBounds vs $enableRemoteBounds)",
            autoPauseBounds.bottom <= enableRemoteBounds.top
        )

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("auto_reconnect_switch"))
        composeTestRule.waitForIdle()
        val settingsAutoConnectBounds = composeTestRule.onNodeWithTag("settings_auto_connect_switch").getBoundsInRoot()
        val autoReconnectBounds = composeTestRule.onNodeWithTag("auto_reconnect_switch").getBoundsInRoot()
        assertTrue(
            "Expected Auto-Connect on Launch above Auto-Reconnect on Disconnect ($settingsAutoConnectBounds vs $autoReconnectBounds)",
            settingsAutoConnectBounds.bottom <= autoReconnectBounds.top
        )
        composeTestRule.onNodeWithTag("settings_auto_connect_switch").assertIsOff().performClick()
        composeTestRule.onNodeWithTag("settings_auto_connect_switch").assertIsOn()

        composeTestRule.onNodeWithText("Screen Touch Control").assertDoesNotExist()
        composeTestRule.onNodeWithTag("screen_touch_switch").assertDoesNotExist()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("save_settings_button"))
        composeTestRule.onNodeWithText("Screen Touch Control").assertDoesNotExist()
        composeTestRule.onNodeWithTag("screen_touch_switch").assertDoesNotExist()

        composeTestRule.onNodeWithTag("save_settings_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(savedConfig?.touchEnabled == true)
        assertTrue(savedConfig?.autoConnectOnLaunch == true)
        prefs.saveStreamConfig(StreamConfig())
    }

    @Test
    @Config(qualifiers = "w840dp-h420dp-land")
    fun landscapeWindowedRemoteShowsSideBySideSplitWithTopBarFullscreenAndHidesInFullscreen() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = TvPreferencesManager(app)
        prefs.setHasSeenSetupGuide(true)
        prefs.saveStreamConfig(
            StreamConfig(
                enableRemoteControl = true,
                autoFullscreenOnConnect = false
            )
        )

        val viewModel = TvMirrorViewModel(app)
        viewModel.startDemoMode()
        if (!viewModel.uiState.value.isRemoteVisible) {
            viewModel.toggleRemote()
        }

        composeTestRule.setContent {
            TVMirrorTheme {
                MainTvMirrorScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Top bar Fullscreen button sits next to Settings while remote is showing in landscape
        val settingsBounds = composeTestRule.onNodeWithTag("top_bar_settings_button").assertIsDisplayed().getBoundsInRoot()
        val topFullscreenBounds = composeTestRule.onNodeWithTag("top_bar_fullscreen_button").assertIsDisplayed().getBoundsInRoot()
        val topRemoteBounds = composeTestRule.onNodeWithTag("top_bar_remote_button").assertIsDisplayed().getBoundsInRoot()
        assertTrue(settingsBounds.right <= topFullscreenBounds.left)
        assertTrue(topFullscreenBounds.right <= topRemoteBounds.left)

        val videoNode = composeTestRule.onNodeWithTag("mirrored_video_surface")
        val remoteNode = composeTestRule.onNodeWithTag("tv_remote_panel")

        videoNode.assertIsDisplayed()
        remoteNode.assertIsDisplayed()

        val videoBounds = videoNode.getBoundsInRoot()
        val remoteBounds = remoteNode.getBoundsInRoot()

        assertTrue(
            "Expected video to sit strictly to the left of the remote rail in landscape split mode ($videoBounds vs $remoteBounds)",
            videoBounds.right <= remoteBounds.left
        )
        assertTrue(
            "Expected video height to remain large in landscape split mode ($videoBounds)",
            (videoBounds.bottom - videoBounds.top).value >= 240f
        )

        // All existing remote controls remain reachable inside the compact scrollable rail
        listOf(
            "remote_keyboard_button",
            "remote_fullscreen_button",
            "close_remote_button",
            "app_launch_youtube",
            "remote_dpad_ok",
            "remote_power_button",
            "remote_back_button",
            "remote_home_button",
            "remote_menu_button",
            "remote_vol_up",
            "remote_vol_down",
            "remote_mute",
            "remote_play_pause"
        ).forEach { tag ->
            composeTestRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }

        // Entering fullscreen via top-bar Fullscreen button must hide the side remote rail
        composeTestRule.onNodeWithTag("top_bar_fullscreen_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(viewModel.uiState.value.isFullscreen)
        composeTestRule.onNodeWithTag("tv_remote_panel").assertDoesNotExist()
        videoNode.assertIsDisplayed()

        // Cleanup defaults
        prefs.saveStreamConfig(StreamConfig())
    }

    @Test
    @Config(qualifiers = "w840dp-h420dp-land")
    fun landscapeFullscreenExitReturnsToSideBySideSplitWithoutRecreatingSurfaceView() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = TvPreferencesManager(app)
        prefs.setHasSeenSetupGuide(true)
        prefs.saveStreamConfig(
            StreamConfig(
                enableRemoteControl = true,
                autoFullscreenOnConnect = true
            )
        )

        val viewModel = TvMirrorViewModel(app)
        viewModel.startDemoMode()
        var rootAndroidView: android.view.View? = null

        composeTestRule.setContent {
            rootAndroidView = androidx.compose.ui.platform.LocalView.current
            TVMirrorTheme {
                MainTvMirrorScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        fun findSurfaceView(view: android.view.View?): android.view.SurfaceView? {
            if (view is android.view.SurfaceView) return view
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) {
                    findSurfaceView(view.getChildAt(i))?.let { return it }
                }
            }
            return null
        }

        val initialSurfaceView = findSurfaceView(rootAndroidView)
        assertTrue("Expected SurfaceView to be mounted initially", initialSurfaceView != null)

        // Enter fullscreen in landscape
        composeTestRule.onNodeWithTag("top_bar_fullscreen_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(viewModel.uiState.value.isFullscreen)
        assertFalse(viewModel.uiState.value.isRemoteVisible)
        composeTestRule.onNodeWithTag("tv_remote_panel").assertDoesNotExist()

        val fullscreenSurfaceView = findSurfaceView(rootAndroidView)
        org.junit.Assert.assertSame(
            "SurfaceView must be preserved when entering landscape fullscreen",
            initialSurfaceView,
            fullscreenSurfaceView
        )

        // Tap screen to reveal fullscreen_exit_button, then tap it to exit fullscreen
        composeTestRule.onNodeWithTag("mirrored_video_surface").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fullscreen_exit_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // Should cleanly exit fullscreen, stay streaming, preserve SurfaceView, and auto-open side-by-side remote
        assertFalse(viewModel.uiState.value.isFullscreen)
        assertTrue(viewModel.uiState.value.isRemoteVisible)
        org.junit.Assert.assertEquals(
            com.example.model.ConnectionState.CONNECTED_STREAMING,
            viewModel.uiState.value.connectionState
        )

        val afterExitSurfaceView = findSurfaceView(rootAndroidView)
        org.junit.Assert.assertSame(
            "SurfaceView must NOT be recreated when exiting landscape fullscreen",
            initialSurfaceView,
            afterExitSurfaceView
        )

        val videoBounds = composeTestRule.onNodeWithTag("mirrored_video_surface").assertIsDisplayed().getBoundsInRoot()
        val remoteBounds = composeTestRule.onNodeWithTag("tv_remote_panel").assertIsDisplayed().getBoundsInRoot()
        assertTrue(
            "Expected video and remote side by side after exiting landscape fullscreen ($videoBounds vs $remoteBounds)",
            videoBounds.right <= remoteBounds.left
        )
        composeTestRule.onNodeWithTag("top_bar_fullscreen_button").assertIsDisplayed()

        prefs.saveStreamConfig(StreamConfig())
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-port")
    fun portraitModeKeepsRemoteBelowVideoAndShowsTopBarFullscreen() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = TvPreferencesManager(app)
        prefs.setHasSeenSetupGuide(true)
        prefs.saveStreamConfig(
            StreamConfig(
                enableRemoteControl = true,
                autoFullscreenOnConnect = false
            )
        )

        val viewModel = TvMirrorViewModel(app)
        viewModel.startDemoMode()
        if (!viewModel.uiState.value.isRemoteVisible) {
            viewModel.toggleRemote()
        }

        composeTestRule.setContent {
            TVMirrorTheme {
                MainTvMirrorScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        val settingsBounds = composeTestRule.onNodeWithTag("top_bar_settings_button").assertIsDisplayed().getBoundsInRoot()
        val topFullscreenBounds = composeTestRule.onNodeWithTag("top_bar_fullscreen_button").assertIsDisplayed().getBoundsInRoot()
        val topRemoteBounds = composeTestRule.onNodeWithTag("top_bar_remote_button").assertIsDisplayed().getBoundsInRoot()
        assertTrue(settingsBounds.right <= topFullscreenBounds.left)
        assertTrue(topFullscreenBounds.right <= topRemoteBounds.left)

        val videoBounds = composeTestRule.onNodeWithTag("mirrored_video_surface").getBoundsInRoot()
        val remoteBounds = composeTestRule.onNodeWithTag("tv_remote_panel").getBoundsInRoot()

        assertTrue(
            "Expected portrait remote to stay stacked below the video ($videoBounds vs $remoteBounds)",
            videoBounds.bottom <= remoteBounds.top
        )
        assertFalse(viewModel.uiState.value.isFullscreen)

        // Collapsing remote in portrait keeps top-bar Fullscreen visible
        composeTestRule.onNodeWithTag("close_remote_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("top_bar_fullscreen_button").assertIsDisplayed()

        prefs.saveStreamConfig(StreamConfig())
    }

    @Test
    fun keyboardDialogDisplaysMicrophoneVoiceInputButton() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)

        composeTestRule.setContent {
            TVMirrorTheme {
                TvKeyboardInputDialog(
                    onSendText = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Type Text on Android TV").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tv_keyboard_input_field").assertIsDisplayed()
        composeTestRule.onNodeWithTag("voice_input_mic_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // Gracefully updates status when system SpeechRecognizer isn't installed under Robolectric
        composeTestRule.onNodeWithTag("voice_input_status").assertIsDisplayed()
    }

    @Test
    fun firstTvConnectDialogDefaultsAutoConnectOnAndSyncsToSettings() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = TvPreferencesManager(app)
        var connectedDevice: TvDevice? = null

        composeTestRule.setContent {
            TVMirrorTheme {
                DeviceConnectDialog(
                    activeDevice = TvDevice(ip = "", port = 5555, name = "", isAutoConnect = false),
                    recentDevices = emptyList(),
                    discoveredDevices = emptyList(),
                    isScanning = false,
                    localIp = "192.168.1.50",
                    onConnect = { connectedDevice = it },
                    onScan = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // First TV setup must have Auto-Connect on Launch switch enabled by default
        composeTestRule.onNodeWithTag("auto_connect_switch").assertIsOn()

        composeTestRule.onNodeWithTag("input_tv_ip").performTextInput("192.168.1.120")
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("dialog_connect_button"))
        composeTestRule.onNodeWithTag("dialog_connect_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(connectedDevice?.isAutoConnect == true)

        // ViewModel updateConfig also syncs Auto-Connect on Launch to activeDevice & preferences
        val viewModel = TvMirrorViewModel(app)
        viewModel.updateConfig(StreamConfig(autoConnectOnLaunch = true))
        assertTrue(viewModel.uiState.value.streamConfig.autoConnectOnLaunch)
        assertTrue(viewModel.uiState.value.activeDevice.isAutoConnect)
        assertTrue(prefs.getStreamConfig().autoConnectOnLaunch)

        viewModel.updateConfig(StreamConfig(autoConnectOnLaunch = false))
        assertFalse(viewModel.uiState.value.activeDevice.isAutoConnect)
        prefs.saveStreamConfig(StreamConfig())
    }
}
