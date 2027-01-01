package com.example.ui.screens

import android.app.Activity
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import com.example.model.ConnectionState
import com.example.ui.components.DeviceConnectDialog
import com.example.ui.components.MirroredVideoSurface
import com.example.ui.components.SettingsDialog
import com.example.ui.components.StillWatchingPromptOverlay
import com.example.ui.components.StreamStatsHud
import com.example.ui.components.TvKeyboardInputDialog
import com.example.ui.components.TvRemoteOverlay
import com.example.ui.components.TvSetupGuideDialog
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.BrightGreen
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.DarkBorder
import com.example.ui.theme.DarkSurface
import com.example.ui.theme.DarkSurfaceVariant
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftRed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TvMirrorUiState
import com.example.ui.viewmodel.TvMirrorViewModel

@Composable
fun MainTvMirrorScreen(
    viewModel: TvMirrorViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var isFullscreenExitVisible by remember { mutableStateOf(false) }
    var fullscreenInteractionTick by remember { mutableIntStateOf(0) }
    val view = LocalView.current

    // Toggle immersive system bars in fullscreen
    LaunchedEffect(uiState.isFullscreen) {
        isFullscreenExitVisible = false
        val activity = view.context as? Activity ?: return@LaunchedEffect
        if (activity.isFinishing || activity.isDestroyed) return@LaunchedEffect
        val window = activity.window ?: return@LaunchedEffect
        val targetView = if (view.isAttachedToWindow) view else window.decorView
        if (!targetView.isAttachedToWindow) return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, targetView)
        if (uiState.isFullscreen) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Auto-hide fullscreen exit button after 5 seconds of inactivity
    LaunchedEffect(uiState.isFullscreen, isFullscreenExitVisible, fullscreenInteractionTick) {
        if (uiState.isFullscreen && isFullscreenExitVisible) {
            delay(5000L)
            isFullscreenExitVisible = false
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (uiState.isFullscreen) Color.Black else DarkBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(if (uiState.isFullscreen) Color.Black else DarkBackground)
                .pointerInput(uiState.isStillWatchingPromptVisible) {
                    if (!uiState.isStillWatchingPromptVisible) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.type == PointerEventType.Press) {
                                    viewModel.reportUserInteraction()
                                }
                            }
                        }
                    }
                }
        ) {
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
                // Top App Bar (Hidden in Fullscreen mode)
                if (!uiState.isFullscreen) {
                    TopMirrorBar(
                        uiState = uiState,
                        onOpenConnectDialog = { viewModel.setConnectDialogOpen(true) },
                        onToggleRemote = { viewModel.toggleRemote() },
                        onToggleFullscreen = { viewModel.toggleFullscreen() },
                        onOpenSettings = { viewModel.setSettingsOpen(true) },
                        onOpenGuide = { viewModel.setGuideOpen(true) }
                    )
                }

                // Main Workspace: side-by-side split in windowed landscape with remote enabled, stacked vertically in portrait/fullscreen
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val isLandscapeViewport = maxWidth > maxHeight && maxWidth >= 480.dp
                    val isLandscapeSplit = !uiState.isFullscreen &&
                        isLandscapeViewport &&
                        uiState.streamConfig.enableRemoteControl
                    val landscapeRailWidth = (maxWidth * 0.27f).coerceIn(192.dp, 236.dp)

                    val videoAreaContent: @Composable (Modifier) -> Unit = { videoContainerModifier ->
                        Box(
                            modifier = videoContainerModifier
                                .pointerInput(uiState.isFullscreen) {
                                    if (uiState.isFullscreen) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                if (event.type == PointerEventType.Release) {
                                                    isFullscreenExitVisible = true
                                                    fullscreenInteractionTick++
                                                }
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            MirroredVideoSurface(
                                uiState = uiState,
                                onSurfaceCreated = { surface -> viewModel.onSurfaceAvailable(surface) },
                                onSurfaceDestroyed = { viewModel.onSurfaceDestroyed() },
                                onTouchTap = { x, y -> viewModel.sendTouchTap(x, y) },
                                onRetryConnect = { viewModel.reconnectNow() },
                                onStartDemo = { viewModel.startDemoMode() },
                                onOpenGuide = { viewModel.setGuideOpen(true) },
                                onCycleHdrFixMode = { viewModel.cycleHdrFixMode() }
                            )

                            // Overlay Performance HUD
                            if (uiState.showStatsHud && uiState.connectionState == ConnectionState.CONNECTED_STREAMING) {
                                StreamStatsHud(
                                    stats = uiState.streamStats,
                                    onToggleHud = { viewModel.toggleStatsHud() },
                                    modifier = Modifier
                                        .align(if (uiState.isFullscreen) Alignment.TopStart else Alignment.TopEnd)
                                        .then(
                                            if (uiState.isFullscreen) {
                                                Modifier.windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .padding(12.dp)
                                )
                            }

                            // Floating Mini-Bar when remote is collapsed
                            if (!uiState.isRemoteVisible && !uiState.isFullscreen && uiState.streamConfig.enableRemoteControl) {
                                FloatingRemoteToggleBar(
                                    uiState = uiState,
                                    onExpandRemote = { viewModel.toggleRemote() },
                                    onToggleFullscreen = { viewModel.toggleFullscreen() },
                                    onOpenKeyboard = { viewModel.setKeyboardInputOpen(true) },
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .windowInsetsPadding(WindowInsets.navigationBars)
                                        .padding(bottom = 16.dp)
                                )
                            } else if (!uiState.isFullscreen && !uiState.streamConfig.enableRemoteControl) {
                                // Pure viewer mode: subtle fullscreen button
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .windowInsetsPadding(WindowInsets.navigationBars)
                                        .padding(16.dp)
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(DarkSurfaceVariant.copy(alpha = 0.85f))
                                        .border(1.dp, DarkBorder, CircleShape)
                                        .clickable { viewModel.toggleFullscreen() }
                                        .testTag("viewer_mode_fullscreen_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Fullscreen, contentDescription = "Fullscreen", tint = NeonCyan, modifier = Modifier.size(24.dp))
                                }
                            }

                            // Floating Fullscreen Exit Button (hidden until screen is tapped, auto-hides after 5s)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                                    .padding(16.dp)
                            ) {
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = uiState.isFullscreen && isFullscreenExitVisible,
                                    enter = fadeIn(),
                                    exit = fadeOut()
                                ) {
                                    IconButton(
                                        onClick = {
                                            isFullscreenExitVisible = false
                                            viewModel.toggleFullscreen()
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .background(DarkBackground.copy(alpha = 0.65f), CircleShape)
                                            .testTag("fullscreen_exit_button")
                                    ) {
                                        Icon(Icons.Default.FullscreenExit, contentDescription = "Exit Fullscreen", tint = NeonCyan)
                                    }
                                }
                            }
                        }
                    }

                    // Keep the live video viewport at a stable tree position (Row -> Column -> Box)
                    // across fullscreen/windowed transitions so SurfaceView is never recreated.
                    Row(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            videoAreaContent(
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )

                            // Bottom Remote Control Panel in Portrait (Slides up/down)
                            if (!isLandscapeViewport && !uiState.isFullscreen && uiState.streamConfig.enableRemoteControl) {
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = uiState.isRemoteVisible,
                                    enter = slideInVertically { it },
                                    exit = slideOutVertically { it }
                                ) {
                                    TvRemoteOverlay(
                                        onSendKey = { key -> viewModel.sendTvKey(key) },
                                        onLaunchApp = { pkg -> viewModel.launchAppOnTv(pkg) },
                                        onOpenKeyboard = { viewModel.setKeyboardInputOpen(true) },
                                        onToggleFullscreen = { viewModel.toggleFullscreen() },
                                        isFullscreen = uiState.isFullscreen,
                                        onCloseRemote = { viewModel.toggleRemote() },
                                        isLandscapeRail = false,
                                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                                    )
                                }
                            }
                        }

                        // Right-hand Remote Control Rail in Windowed Landscape
                        if (isLandscapeSplit) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = uiState.isRemoteVisible,
                                enter = slideInHorizontally { it },
                                exit = slideOutHorizontally { it }
                            ) {
                                TvRemoteOverlay(
                                    onSendKey = { key -> viewModel.sendTvKey(key) },
                                    onLaunchApp = { pkg -> viewModel.launchAppOnTv(pkg) },
                                    onOpenKeyboard = { viewModel.setKeyboardInputOpen(true) },
                                    onToggleFullscreen = { viewModel.toggleFullscreen() },
                                    isFullscreen = uiState.isFullscreen,
                                    onCloseRemote = { viewModel.toggleRemote() },
                                    isLandscapeRail = true,
                                    modifier = Modifier
                                        .width(landscapeRailWidth)
                                        .fillMaxHeight()
                                )
                            }
                        }
                    }
                }
            }

            // Dialogs
            if (uiState.isConnectDialogOpen) {
                DeviceConnectDialog(
                    activeDevice = uiState.activeDevice,
                    recentDevices = uiState.recentDevices,
                    discoveredDevices = uiState.discoveredDevices,
                    isScanning = uiState.isScanning,
                    localIp = uiState.localIp,
                    onConnect = { dev -> viewModel.connectToDevice(dev) },
                    onDeleteRecentDevice = { dev -> viewModel.deleteRecentDevice(dev) },
                    onScan = { viewModel.scanSubnet() },
                    onDismiss = { viewModel.setConnectDialogOpen(false) }
                )
            }

            if (uiState.isSettingsOpen) {
                SettingsDialog(
                    config = uiState.streamConfig,
                    onSaveConfig = { config -> viewModel.updateConfig(config) },
                    onDismiss = { viewModel.setSettingsOpen(false) }
                )
            }

            if (uiState.isGuideOpen) {
                TvSetupGuideDialog(onDismiss = { viewModel.setGuideOpen(false) })
            }

            if (uiState.isKeyboardInputOpen) {
                TvKeyboardInputDialog(
                    onSendText = { text -> viewModel.sendTextToTv(text) },
                    onDismiss = { viewModel.setKeyboardInputOpen(false) }
                )
            }

            if (uiState.isStillWatchingPromptVisible) {
                StillWatchingPromptOverlay(
                    remainingSeconds = uiState.stillWatchingRemainingSeconds,
                    onKeepWatching = { viewModel.confirmStillWatching() },
                    onPauseNow = { viewModel.pauseForInactivity() }
                )
            }
        }
    }
}

@Composable
private fun TopMirrorBar(
    uiState: TvMirrorUiState,
    onOpenConnectDialog: () -> Unit,
    onToggleRemote: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGuide: () -> Unit
) {
    Surface(
        color = DarkSurface,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .border(1.dp, DarkBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // App Branding & TV Status Chip
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenConnectDialog() }
                    .padding(vertical = 4.dp, horizontal = 6.dp)
                    .testTag("tv_status_header_button")
            ) {
                val statusColor = when (uiState.connectionState) {
                    ConnectionState.CONNECTED_STREAMING -> BrightGreen
                    ConnectionState.CONNECTING, ConnectionState.AUTHENTICATING, ConnectionState.PAUSED -> AmberWarning
                    ConnectionState.ERROR -> SoftRed
                    else -> TextMuted
                }

                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(statusColor, CircleShape)
                )

                Spacer(modifier = Modifier.width(8.dp))

                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val headerTitle = when {
                            uiState.isDemoMode -> "Demo TV (Simulated)"
                            uiState.activeDevice.name.isNotBlank() -> uiState.activeDevice.name
                            uiState.activeDevice.ip.isNotBlank() -> uiState.activeDevice.ip
                            else -> "Add Android TV"
                        }
                        Text(
                            text = headerTitle,
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(Icons.Default.Cast, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                    }
                    val headerSubtitle = when {
                        uiState.isDemoMode -> "Local 60fps Demo"
                        uiState.activeDevice.ip.isNotBlank() -> "${uiState.activeDevice.ip}:${uiState.activeDevice.port}"
                        else -> "Tap to set up your TV"
                    }
                    Text(
                        text = headerSubtitle,
                        color = TextSecondary,
                        fontSize = 11.sp,
                        fontFamily = JetBrainsMonoFontFamily
                    )
                }
            }

            // Quick Action Buttons
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onOpenGuide,
                    modifier = Modifier.size(40.dp).testTag("top_bar_guide_button")
                ) {
                    Icon(Icons.Default.HelpOutline, contentDescription = "Setup Guide", tint = TextSecondary)
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(40.dp).testTag("top_bar_settings_button")
                ) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TextSecondary)
                }

                IconButton(
                    onClick = onToggleFullscreen,
                    modifier = Modifier.size(40.dp).testTag("top_bar_fullscreen_button")
                ) {
                    Icon(
                        Icons.Default.Fullscreen,
                        contentDescription = "Fullscreen",
                        tint = NeonCyan
                    )
                }

                if (uiState.streamConfig.enableRemoteControl) {
                    IconButton(
                        onClick = onToggleRemote,
                        modifier = Modifier.size(40.dp).testTag("top_bar_remote_button")
                    ) {
                        Icon(
                            Icons.Default.SettingsRemote,
                            contentDescription = "Toggle TV Remote",
                            tint = if (uiState.isRemoteVisible) NeonCyan else TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingRemoteToggleBar(
    uiState: TvMirrorUiState,
    onExpandRemote: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onOpenKeyboard: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = DarkSurface.copy(alpha = 0.92f),
        border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(NeonCyan)
                    .clickable(onClick = onExpandRemote)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("floating_show_remote_button")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.SettingsRemote, contentDescription = null, tint = DarkBackground, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Show TV Remote", color = DarkBackground, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(DarkSurfaceVariant)
                    .clickable(onClick = onToggleFullscreen),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Fullscreen, contentDescription = "Fullscreen", tint = TextPrimary, modifier = Modifier.size(20.dp))
            }
        }
    }
}
