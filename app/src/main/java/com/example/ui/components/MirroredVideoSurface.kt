package com.example.ui.components

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.AspectRatioMode
import com.example.model.ConnectionState
import com.example.model.HdrFixMode
import com.example.ui.theme.BrightGreen
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.DarkBorder
import com.example.ui.theme.DarkSurface
import com.example.ui.theme.DarkSurfaceVariant
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftRed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TvMirrorUiState

@Composable
fun MirroredVideoSurface(
    uiState: TvMirrorUiState,
    onSurfaceCreated: (android.view.Surface) -> Unit,
    onSurfaceDestroyed: () -> Unit,
    onTouchTap: (Float, Float) -> Unit,
    onRetryConnect: () -> Unit,
    onStartDemo: () -> Unit,
    onOpenGuide: () -> Unit,
    onCycleHdrFixMode: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var tapRipplePos by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    val coroutineScope = rememberCoroutineScope()

    // Immediately clear any residual touch indicator if touch is disabled
    LaunchedEffect(uiState.streamConfig.touchEnabled) {
        if (!uiState.streamConfig.touchEnabled) {
            tapRipplePos = null
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(if (uiState.isFullscreen) Color.Black else DarkBackground),
        contentAlignment = Alignment.Center
    ) {
        // Video surface container bounded by both width and height so landscape splits keep maximum size
        val videoModifier = when (uiState.streamConfig.aspectRatioMode) {
            AspectRatioMode.FIT_16_9 -> {
                val targetRatio = 16f / 9f
                val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else targetRatio
                if (containerRatio > targetRatio) {
                    Modifier
                        .fillMaxHeight()
                        .aspectRatio(targetRatio)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(targetRatio)
                }
            }
            AspectRatioMode.FILL -> Modifier.fillMaxSize()
            AspectRatioMode.ORIGINAL -> {
                val stats = uiState.streamStats
                val targetRatio = if (stats.height > 0) stats.width.toFloat() / stats.height else 16f / 9f
                val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else targetRatio
                if (containerRatio > targetRatio) {
                    Modifier
                        .fillMaxHeight()
                        .aspectRatio(targetRatio)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(targetRatio)
                }
            }
        }

        val frameModifier = if (uiState.isFullscreen) {
            videoModifier
        } else {
            videoModifier
                .clip(RoundedCornerShape(12.dp))
                .border(
                    width = 1.dp,
                    color = if (uiState.connectionState == ConnectionState.CONNECTED_STREAMING) NeonCyan.copy(alpha = 0.4f) else DarkBorder,
                    shape = RoundedCornerShape(12.dp)
                )
        }

        Box(
            modifier = frameModifier
                .pointerInput(uiState.streamConfig.touchEnabled) {
                    if (uiState.streamConfig.touchEnabled) {
                        detectTapGestures { offset ->
                            val normX = (offset.x / size.width).coerceIn(0f, 1f)
                            val normY = (offset.y / size.height).coerceIn(0f, 1f)
                            tapRipplePos = Pair(offset.x, offset.y)
                            onTouchTap(normX, normY)
                            coroutineScope.launch {
                                delay(350)
                                tapRipplePos = null
                            }
                        }
                    } else {
                        tapRipplePos = null
                    }
                }
                .testTag("mirrored_video_surface")
        ) {
            // TextureView (not SurfaceView) so the HDR color filter can be applied to the video
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            private var surface: android.view.Surface? = null

                            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                                surface = android.view.Surface(texture).also(onSurfaceCreated)
                            }

                            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {}

                            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                                onSurfaceDestroyed()
                                surface?.release()
                                surface = null
                                return true
                            }

                            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
                        }
                    }
                },
                update = { view ->
                    HdrFix.apply(view, uiState.isHdrFilterApplied)
                },
                modifier = Modifier.fillMaxSize()
            )

            // Touch ripple visual indicator (auto disappears after 350ms, never shown when touch is off)
            if (uiState.streamConfig.touchEnabled) {
                tapRipplePos?.let { pos ->
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(pos.first.toInt() - 24, pos.second.toInt() - 24) }
                            .size(48.dp)
                            .background(NeonCyan.copy(alpha = 0.35f), CircleShape)
                            .border(2.dp, NeonCyan, CircleShape)
                    )
                }
            }
        }

        // Overlay states (Connecting, Auth prompt, Error, Disconnected)
        AnimatedVisibility(
            visible = uiState.connectionState != ConnectionState.CONNECTED_STREAMING,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DarkBackground.copy(alpha = 0.92f))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                when (uiState.connectionState) {
                    ConnectionState.CONNECTING, ConnectionState.SCANNING -> {
                        ConnectingCard(uiState = uiState, onStartDemo = onStartDemo)
                    }
                    ConnectionState.AUTHENTICATING -> {
                        AuthPromptCard(uiState = uiState)
                    }
                    ConnectionState.ERROR -> {
                        ErrorCard(
                            uiState = uiState,
                            onRetry = onRetryConnect,
                            onStartDemo = onStartDemo,
                            onOpenGuide = onOpenGuide
                        )
                    }
                    ConnectionState.PAUSED -> {
                        PausedCard(
                            uiState = uiState,
                            onReconnect = onRetryConnect,
                            onStartDemo = onStartDemo
                        )
                    }
                    ConnectionState.DISCONNECTED -> {
                        DisconnectedCard(
                            uiState = uiState,
                            onConnect = onRetryConnect,
                            onStartDemo = onStartDemo,
                            onOpenGuide = onOpenGuide
                        )
                    }
                    else -> {}
                }
            }
        }

        // HDR color correction mode toggle (Off -> On -> Auto -> Off)
        if (uiState.streamConfig.hdrFixEnabled &&
            uiState.connectionState == ConnectionState.CONNECTED_STREAMING &&
            !uiState.isFullscreen
        ) {
            val filterApplied = uiState.isHdrFilterApplied
            val accentColor by animateColorAsState(
                targetValue = if (filterApplied) NeonCyan else TextSecondary,
                label = "hdr_fix_content_color"
            )
            val borderColor by animateColorAsState(
                targetValue = if (filterApplied) NeonCyan.copy(alpha = 0.7f) else DarkBorder,
                label = "hdr_fix_border_color"
            )
            val dotColor by animateColorAsState(
                targetValue = if (filterApplied) BrightGreen else SoftRed,
                label = "hdr_fix_dot_color"
            )
            val label = when (uiState.hdrFixMode) {
                HdrFixMode.OFF -> "HDR Fix: Off"
                HdrFixMode.ON -> "HDR Fix: On"
                HdrFixMode.AUTO -> if (uiState.autoHdrDetected) {
                    "Auto · HDR Filter On"
                } else {
                    "Auto · HDR Filter Off"
                }
            }
            OutlinedButton(
                onClick = onCycleHdrFixMode,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, borderColor),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = DarkSurface.copy(alpha = 0.85f),
                    contentColor = accentColor
                ),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .testTag("hdr_fix_button")
            ) {
                Text(
                    text = label,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(dotColor, CircleShape)
                        .testTag("hdr_fix_status_dot")
                )
            }
        }
    }
}

@Composable
private fun PausedCard(
    uiState: TvMirrorUiState,
    onReconnect: () -> Unit,
    onStartDemo: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = DarkSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
        modifier = Modifier.width(360.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .background(NeonCyan.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PauseCircleOutline, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(34.dp))
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Mirroring Disconnected",
                color = TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = uiState.statusMessage,
                color = TextSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onReconnect,
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DarkBackground),
                modifier = Modifier.fillMaxWidth().testTag("resume_connect_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Reconnect Now", fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onStartDemo,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                modifier = Modifier.fillMaxWidth().testTag("paused_demo_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Launch Interactive Demo Stream")
            }
        }
    }
}

@Composable
private fun ConnectingCard(uiState: TvMirrorUiState, onStartDemo: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = DarkSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
        modifier = Modifier.width(360.dp)
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator(
                color = NeonCyan,
                strokeWidth = 3.dp,
                modifier = Modifier.size(54.dp)
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "Connecting to TV",
                color = TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = uiState.statusMessage,
                color = TextSecondary,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(20.dp))
            OutlinedButton(
                onClick = onStartDemo,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan),
                border = androidx.compose.foundation.BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth().testTag("try_demo_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Try Interactive Demo Stream")
            }
        }
    }
}

@Composable
private fun AuthPromptCard(uiState: TvMirrorUiState) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = DarkSurface,
        border = androidx.compose.foundation.BorderStroke(1.5.dp, NeonCyan),
        modifier = Modifier.width(360.dp)
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .background(NeonCyan.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Tv, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(36.dp))
            }
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "Authorization Required",
                color = TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Please look at your Android TV screen now!\n\nA prompt has appeared saying:\n'Allow USB debugging from this computer?'\n\nCheck 'Always allow' and click OK/Allow with your TV remote.",
                color = TextSecondary,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )
            Spacer(modifier = Modifier.height(20.dp))
            CircularProgressIndicator(
                color = NeonCyan,
                strokeWidth = 2.dp,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Awaiting TV authorization...",
                color = NeonCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ErrorCard(
    uiState: TvMirrorUiState,
    onRetry: () -> Unit,
    onStartDemo: () -> Unit,
    onOpenGuide: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = DarkSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, SoftRed.copy(alpha = 0.6f)),
        modifier = Modifier.width(360.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = SoftRed, modifier = Modifier.size(48.dp))
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Connection Failed",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = uiState.statusMessage,
                color = TextSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onStartDemo,
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DarkBackground),
                modifier = Modifier.fillMaxWidth().testTag("demo_mode_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Launch Interactive Demo Stream", fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onRetry,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.fillMaxWidth().testTag("retry_connect_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Retry TV Connection")
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenGuide,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                modifier = Modifier.fillMaxWidth().testTag("view_guide_button")
            ) {
                Text("TV Setup Guide & Troubleshooting")
            }
        }
    }
}

@Composable
private fun DisconnectedCard(
    uiState: TvMirrorUiState,
    onConnect: () -> Unit,
    onStartDemo: () -> Unit,
    onOpenGuide: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = DarkSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
        modifier = Modifier.width(360.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .background(NeonCyan.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.CastConnected, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(32.dp))
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Android TV to Phone",
                color = TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            val hasConfiguredTv = uiState.activeDevice.ip.isNotBlank()
            Text(
                text = if (hasConfiguredTv) {
                    "Target TV: ${uiState.activeDevice.ip}:${uiState.activeDevice.port}"
                } else {
                    "No Android TV configured yet"
                },
                color = TextSecondary,
                fontSize = 13.sp
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onConnect,
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DarkBackground),
                modifier = Modifier.fillMaxWidth().testTag("connect_now_button")
            ) {
                Text(
                    if (hasConfiguredTv) "Connect & Start Mirroring" else "Add Android TV",
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onStartDemo,
                colors = ButtonDefaults.buttonColors(containerColor = DarkSurfaceVariant, contentColor = TextPrimary),
                modifier = Modifier.fillMaxWidth().testTag("test_demo_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Test with Interactive Demo TV")
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenGuide,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                modifier = Modifier.fillMaxWidth().testTag("help_guide_button")
            ) {
                Text("How to Enable TV Debugging")
            }
        }
    }
}
