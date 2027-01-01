package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.model.ConnectionState
import com.example.model.HdrFixMode
import com.example.model.StreamConfig
import com.example.network.TvPreferencesManager
import com.example.stream.HdrFixDebouncer
import com.example.stream.HdrSignalDetector
import com.example.ui.components.MirroredVideoSurface
import com.example.ui.components.SettingsDialog
import com.example.ui.theme.TVMirrorTheme
import com.example.ui.viewmodel.TvMirrorUiState
import com.example.ui.viewmodel.TvMirrorViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HdrAutoFixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun readCaptureIfPresent(fileName: String): String? {
        val candidates = listOf(
            File("../public/assets/aistudio/$fileName"),
            File("public/assets/aistudio/$fileName")
        )
        return candidates.firstOrNull { it.exists() }?.readText()
    }

    @Test
    fun detectorMatchesAllFiveRealSurfaceFlingerCaptures() {
        val sdr1 = readCaptureIfPresent("sdr_d365b429.txt")
        val sdr2 = readCaptureIfPresent("sdr2_153b4f10.txt")
        val sdr3 = readCaptureIfPresent("sdr_27e2eb9c.txt")
        val hdr1 = readCaptureIfPresent("hdr_732f35fb.txt")
        val dv1 = readCaptureIfPresent("dolbyvision_2772f925.txt")

        if (sdr1 != null && sdr2 != null && sdr3 != null && hdr1 != null && dv1 != null) {
            assertFalse("SDR (tizentube BT709 / 0x146) must be false", HdrSignalDetector.detectHdr(sdr1))
            assertFalse("SDR (nuvio BT709 / 0x146) must be false", HdrSignalDetector.detectHdr(sdr2))
            assertFalse("SDR (nuvio 0xffffffff / 0x146) must be false", HdrSignalDetector.detectHdr(sdr3))
            assertTrue("HDR (nuvio 0x45587e50 / 0x18b / Rec.709 on) must be true", HdrSignalDetector.detectHdr(hdr1))
            assertTrue("Dolby Vision (metadata=2 / 0x10b / Rec.709 on) must be true", HdrSignalDetector.detectHdr(dv1))
        }
    }

    @Test
    fun detectorHandlesInlineSignalsFailureAndBackgroundLayers() {
        // Blank / null / failed output safely returns false
        assertFalse(HdrSignalDetector.detectHdr(null))
        assertFalse(HdrSignalDetector.detectHdr(""))
        assertFalse(HdrSignalDetector.detectHdr("   "))

        // Unknown dataspace 0xffffffff with SDR pixel format 0x146 must NOT trigger HDR
        val sdrUnknown = """
            * Layer 0x1 (SurfaceView - com.nuvio.tv/Main#0)
                  isOpaque=true dataspace=0xffffffff (-1) hdr metadata types=0
                  buffer 0x10, compbits 0x0, format 0x146
        """.trimIndent()
        assertFalse(HdrSignalDetector.detectHdr(sdrUnknown))

        // Background for -SurfaceView must be ignored even if it had metadata
        val backgroundOnly = """
            * Layer 0x1 (Background for -SurfaceView - com.nuvio.tv/Main#0)
                  isOpaque=true dataspace=0x45587e50 hdr metadata types=2
        """.trimIndent()
        assertFalse(HdrSignalDetector.detectHdr(backgroundOnly))

        // Active SurfaceView standard BT.2020 PQ / HLG / metadata > 0
        val bt2020Pq = """
            * Layer 0x2 (SurfaceView - app/Main#0)
                  isOpaque=true dataspace=BT2020_PQ hdr metadata types=0
        """.trimIndent()
        assertTrue(HdrSignalDetector.detectHdr(bt2020Pq))

        val bt2020Hlg = """
            * Layer 0x2 (SurfaceView - app/Main#0)
                  isOpaque=true dataspace=V0_BT2020_HLG hdr metadata types=0
        """.trimIndent()
        assertTrue(HdrSignalDetector.detectHdr(bt2020Hlg))

        val metadataOnly = """
            * Layer 0x2 (SurfaceView - app/Main#0)
                  isOpaque=true dataspace=ARBITRARY (1) hdr metadata types=2
        """.trimIndent()
        assertTrue(HdrSignalDetector.detectHdr(metadataOnly))

        // Pixel format with leading zeros (0x00018b, 0x00010b)
        assertTrue(HdrSignalDetector.detectHdr("defaultPixelFormat=Unknown 0x00018b"))
        assertTrue(HdrSignalDetector.detectHdr("defaultPixelFormat=Unknown 0x00010b"))
        assertFalse(HdrSignalDetector.detectHdr("defaultPixelFormat=Unknown 0x000146"))

        // Nvidia HWC dynamic Rec.709 flag
        assertTrue(HdrSignalDetector.detectHdr("[Dynamically switching Rec.709 on]"))
    }

    @Test
    fun debouncerConfirmsTwoConsecutiveChecksAndRevertsOnFailures() {
        val debouncer = HdrFixDebouncer(requiredConsecutive = 2)
        assertFalse(debouncer.currentState)

        // Single HDR reading must not flip yet
        assertFalse(debouncer.record(true))
        // Flicker back to false resets count
        assertFalse(debouncer.record(false))
        assertFalse(debouncer.record(true))
        // Second consecutive HDR reading flips ON
        assertTrue(debouncer.record(true))

        // Single failure/false reading keeps ON briefly
        assertTrue(debouncer.record(false))
        // Second consecutive failure/false reading reverts to regular playback (OFF)
        assertFalse(debouncer.record(false))
    }

    @Test
    fun modeCycleAndLaunchPersistenceFollowUserRules() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = TvPreferencesManager(app)

        // Fresh state defaults to AUTO
        assertEquals(HdrFixMode.OFF, HdrFixMode.AUTO.next())
        assertEquals(HdrFixMode.ON, HdrFixMode.OFF.next())
        assertEquals(HdrFixMode.AUTO, HdrFixMode.ON.next())

        // AUTO persists across launches
        prefs.saveHdrFixMode(HdrFixMode.AUTO)
        assertEquals(HdrFixMode.AUTO, prefs.getHdrFixModeForLaunch())

        // OFF persists across launches
        prefs.saveHdrFixMode(HdrFixMode.OFF)
        assertEquals(HdrFixMode.OFF, prefs.getHdrFixModeForLaunch())

        // Manual ON reverts to OFF on next launch
        prefs.saveHdrFixMode(HdrFixMode.ON)
        assertEquals(HdrFixMode.OFF, prefs.getHdrFixModeForLaunch())
        // Re-reading after normalization remains OFF
        assertEquals(HdrFixMode.OFF, prefs.getHdrFixModeForLaunch())

        // Restore default AUTO
        prefs.saveHdrFixMode(HdrFixMode.AUTO)
        prefs.saveStreamConfig(StreamConfig())
    }

    @Test
    fun viewModelCyclesModesAndRespectsMasterToggle() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = TvPreferencesManager(app)
        prefs.saveHdrFixMode(HdrFixMode.OFF)
        prefs.saveStreamConfig(StreamConfig(hdrFixEnabled = true))

        val viewModel = TvMirrorViewModel(app)
        assertEquals(HdrFixMode.OFF, viewModel.uiState.value.hdrFixMode)
        assertFalse(viewModel.uiState.value.isHdrFilterApplied)

        // Off -> On -> Auto -> Off
        viewModel.cycleHdrFixMode()
        assertEquals(HdrFixMode.ON, viewModel.uiState.value.hdrFixMode)
        assertTrue(viewModel.uiState.value.isHdrFilterApplied)

        viewModel.cycleHdrFixMode()
        assertEquals(HdrFixMode.AUTO, viewModel.uiState.value.hdrFixMode)
        assertFalse(viewModel.uiState.value.isHdrFilterApplied)

        viewModel.cycleHdrFixMode()
        assertEquals(HdrFixMode.OFF, viewModel.uiState.value.hdrFixMode)

        // Turn ON, then disable feature completely in Settings -> filter must turn OFF
        viewModel.cycleHdrFixMode()
        assertEquals(HdrFixMode.ON, viewModel.uiState.value.hdrFixMode)
        assertTrue(viewModel.uiState.value.isHdrFilterApplied)

        viewModel.updateConfig(viewModel.uiState.value.streamConfig.copy(hdrFixEnabled = false))
        assertFalse(viewModel.uiState.value.streamConfig.hdrFixEnabled)
        assertFalse(viewModel.uiState.value.isHdrFilterApplied)

        // Re-enabling after leaving on manual ON normalizes back to OFF
        viewModel.updateConfig(viewModel.uiState.value.streamConfig.copy(hdrFixEnabled = true))
        assertEquals(HdrFixMode.OFF, viewModel.uiState.value.hdrFixMode)
        assertFalse(viewModel.uiState.value.isHdrFilterApplied)

        prefs.saveHdrFixMode(HdrFixMode.AUTO)
        prefs.saveStreamConfig(StreamConfig())
    }

    @Test
    fun videoOverlayButtonShowsAutoFilterStatusWithoutExperimentalAndHidesWhenDisabled() {
        var state = TvMirrorUiState(
            connectionState = ConnectionState.CONNECTED_STREAMING,
            streamConfig = StreamConfig(hdrFixEnabled = true),
            hdrFixMode = HdrFixMode.AUTO,
            autoHdrDetected = false
        )

        composeTestRule.setContent {
            TVMirrorTheme {
                MirroredVideoSurface(
                    uiState = state,
                    onSurfaceCreated = {},
                    onSurfaceDestroyed = {},
                    onTouchTap = { _, _ -> },
                    onRetryConnect = {},
                    onStartDemo = {},
                    onOpenGuide = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hdr_fix_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("Auto · HDR Filter Off").assertIsDisplayed()
        composeTestRule.onNodeWithText("Experimental", substring = true).assertDoesNotExist()
    }

    @Test
    fun videoOverlayButtonShowsAutoFilterOnWhenDetected() {
        val state = TvMirrorUiState(
            connectionState = ConnectionState.CONNECTED_STREAMING,
            streamConfig = StreamConfig(hdrFixEnabled = true),
            hdrFixMode = HdrFixMode.AUTO,
            autoHdrDetected = true
        )

        composeTestRule.setContent {
            TVMirrorTheme {
                MirroredVideoSurface(
                    uiState = state,
                    onSurfaceCreated = {},
                    onSurfaceDestroyed = {},
                    onTouchTap = { _, _ -> },
                    onRetryConnect = {},
                    onStartDemo = {},
                    onOpenGuide = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Auto · HDR Filter On").assertIsDisplayed()
        composeTestRule.onNodeWithText("Experimental", substring = true).assertDoesNotExist()
    }

    @Test
    fun videoOverlayButtonHiddenWhenFeatureDisabledInSettings() {
        val state = TvMirrorUiState(
            connectionState = ConnectionState.CONNECTED_STREAMING,
            streamConfig = StreamConfig(hdrFixEnabled = false),
            hdrFixMode = HdrFixMode.ON
        )

        composeTestRule.setContent {
            TVMirrorTheme {
                MirroredVideoSurface(
                    uiState = state,
                    onSurfaceCreated = {},
                    onSurfaceDestroyed = {},
                    onTouchTap = { _, _ -> },
                    onRetryConnect = {},
                    onStartDemo = {},
                    onOpenGuide = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hdr_fix_button").assertDoesNotExist()
    }

    @Test
    fun settingsDialogTogglesHdrFixEnabledAndSaves() {
        var savedConfig: StreamConfig? = null

        composeTestRule.setContent {
            TVMirrorTheme {
                SettingsDialog(
                    config = StreamConfig(hdrFixEnabled = true),
                    onSaveConfig = { savedConfig = it },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("hdr_fix_enabled_switch"))
        composeTestRule.onNodeWithTag("hdr_fix_enabled_switch").assertIsOn().performClick()
        composeTestRule.onNodeWithTag("hdr_fix_enabled_switch").assertIsOff()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("save_settings_button"))
        composeTestRule.onNodeWithTag("save_settings_button").performClick()
        composeTestRule.waitForIdle()

        assertFalse(savedConfig?.hdrFixEnabled ?: true)
    }
}
