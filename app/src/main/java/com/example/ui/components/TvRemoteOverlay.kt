package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeMute
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.TvKey
import com.example.ui.theme.DarkBorder
import com.example.ui.theme.DarkSurface
import com.example.ui.theme.DarkSurfaceContainerHigh
import com.example.ui.theme.DarkSurfaceVariant
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftRed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val quickTvApps = listOf(
    Triple("YouTube", "com.google.android.youtube.tv", Color(0xFFEF4444)),
    Triple("Netflix", "com.netflix.ninja", Color(0xFFDC2626)),
    Triple("Prime Video", "com.amazon.amazonvideo.livingroom", Color(0xFF0284C7)),
    Triple("Disney+", "com.disney.disneyplus", Color(0xFF2563EB)),
    Triple("Spotify", "com.spotify.tv.android", Color(0xFF10B981)),
    Triple("Plex", "com.plexapp.android", Color(0xFFF59E0B)),
    Triple("TV Settings", "com.android.tv.settings", Color(0xFF64748B))
)

@Composable
fun TvRemoteOverlay(
    onSendKey: (TvKey) -> Unit,
    onLaunchApp: (String) -> Unit,
    onOpenKeyboard: () -> Unit,
    onToggleFullscreen: () -> Unit,
    isFullscreen: Boolean,
    onCloseRemote: () -> Unit,
    modifier: Modifier = Modifier,
    isLandscapeRail: Boolean = false
) {
    if (isLandscapeRail) {
        LandscapeRemoteRail(
            onSendKey = onSendKey,
            onLaunchApp = onLaunchApp,
            onOpenKeyboard = onOpenKeyboard,
            onToggleFullscreen = onToggleFullscreen,
            isFullscreen = isFullscreen,
            onCloseRemote = onCloseRemote,
            modifier = modifier
        )
        return
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .border(1.dp, DarkBorder, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .testTag("tv_remote_panel"),
        color = DarkSurface.copy(alpha = 0.96f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header bar of remote
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(NeonCyan, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Android TV Remote",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenKeyboard,
                        modifier = Modifier.size(40.dp).testTag("remote_keyboard_button")
                    ) {
                        Icon(Icons.Default.Keyboard, contentDescription = "Type text to TV", tint = NeonCyan)
                    }

                    IconButton(
                        onClick = onToggleFullscreen,
                        modifier = Modifier.size(40.dp).testTag("remote_fullscreen_button")
                    ) {
                        Icon(
                            if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = "Toggle Fullscreen",
                            tint = TextSecondary
                        )
                    }

                    IconButton(
                        onClick = onCloseRemote,
                        modifier = Modifier.size(40.dp).testTag("close_remote_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Hide Remote", tint = TextMuted)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Quick App Launchers Carousel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickTvApps.forEach { (name, pkg, color) ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .clickable { onLaunchApp(pkg) }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                            .testTag("app_launch_${name.lowercase().replace(" ", "_")}")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(8.dp).background(color, CircleShape))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = name, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // D-Pad and Navigation Controls Section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left Column: TV Navigation (Back, Home, Menu, Power)
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    RemoteButton(
                        icon = Icons.Default.PowerSettingsNew,
                        label = "Power",
                        tint = SoftRed,
                        onClick = { onSendKey(TvKey.POWER) },
                        testTag = "remote_power_button"
                    )
                    RemoteButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        label = "Back",
                        onClick = { onSendKey(TvKey.BACK) },
                        testTag = "remote_back_button"
                    )
                    RemoteButton(
                        icon = Icons.Default.Home,
                        label = "Home",
                        tint = NeonCyan,
                        onClick = { onSendKey(TvKey.HOME) },
                        testTag = "remote_home_button"
                    )
                    RemoteButton(
                        icon = Icons.Default.Menu,
                        label = "Menu",
                        onClick = { onSendKey(TvKey.MENU) },
                        testTag = "remote_menu_button"
                    )
                }

                // Center: Tactile D-Pad Controller (Circular Layout)
                Box(
                    modifier = Modifier
                        .size(190.dp)
                        .clip(CircleShape)
                        .background(DarkSurfaceContainerHigh)
                        .border(1.5.dp, DarkBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    // Up Button
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp)
                            .size(54.dp, 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSendKey(TvKey.DPAD_UP) }
                            .testTag("remote_dpad_up"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "D-Pad Up", tint = TextPrimary, modifier = Modifier.size(32.dp))
                    }

                    // Down Button
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 8.dp)
                            .size(54.dp, 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSendKey(TvKey.DPAD_DOWN) }
                            .testTag("remote_dpad_down"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "D-Pad Down", tint = TextPrimary, modifier = Modifier.size(32.dp))
                    }

                    // Left Button
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 8.dp)
                            .size(48.dp, 54.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSendKey(TvKey.DPAD_LEFT) }
                            .testTag("remote_dpad_left"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "D-Pad Left", tint = TextPrimary, modifier = Modifier.size(32.dp))
                    }

                    // Right Button
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 8.dp)
                            .size(48.dp, 54.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSendKey(TvKey.DPAD_RIGHT) }
                            .testTag("remote_dpad_right"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.KeyboardArrowRight, contentDescription = "D-Pad Right", tint = TextPrimary, modifier = Modifier.size(32.dp))
                    }

                    // Center OK Button
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(DarkSurfaceVariant)
                            .border(2.dp, NeonCyan, CircleShape)
                            .clickable { onSendKey(TvKey.DPAD_CENTER) }
                            .testTag("remote_dpad_ok"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = "OK", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }

                // Right Column: Volume & Play/Pause
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    RemoteButton(
                        icon = Icons.Default.VolumeUp,
                        label = "Vol +",
                        onClick = { onSendKey(TvKey.VOLUME_UP) },
                        testTag = "remote_vol_up"
                    )
                    RemoteButton(
                        icon = Icons.Default.VolumeDown,
                        label = "Vol -",
                        onClick = { onSendKey(TvKey.VOLUME_DOWN) },
                        testTag = "remote_vol_down"
                    )
                    RemoteButton(
                        icon = Icons.Default.VolumeMute,
                        label = "Mute",
                        onClick = { onSendKey(TvKey.VOLUME_MUTE) },
                        testTag = "remote_mute"
                    )
                    RemoteButton(
                        icon = Icons.Default.PlayArrow,
                        label = "Play/Pause",
                        tint = NeonCyan,
                        onClick = { onSendKey(TvKey.MEDIA_PLAY_PAUSE) },
                        testTag = "remote_play_pause"
                    )
                }
            }
        }
    }
}

@Composable
private fun LandscapeRemoteRail(
    onSendKey: (TvKey) -> Unit,
    onLaunchApp: (String) -> Unit,
    onOpenKeyboard: () -> Unit,
    onToggleFullscreen: () -> Unit,
    isFullscreen: Boolean,
    onCloseRemote: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
            .border(1.dp, DarkBorder, RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
            .testTag("tv_remote_panel"),
        color = DarkSurface.copy(alpha = 0.96f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.navigationBars
                        .only(WindowInsetsSides.Bottom + WindowInsetsSides.End)
                        .union(WindowInsets.displayCutout.only(WindowInsetsSides.End))
                )
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Compact rail header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(NeonCyan, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Remote",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenKeyboard,
                        modifier = Modifier.size(34.dp).testTag("remote_keyboard_button")
                    ) {
                        Icon(
                            Icons.Default.Keyboard,
                            contentDescription = "Type text to TV",
                            tint = NeonCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onToggleFullscreen,
                        modifier = Modifier.size(34.dp).testTag("remote_fullscreen_button")
                    ) {
                        Icon(
                            if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = "Toggle Fullscreen",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onCloseRemote,
                        modifier = Modifier.size(34.dp).testTag("close_remote_button")
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Hide Remote",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Horizontal quick app launchers
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                quickTvApps.forEach { (name, pkg, color) ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(DarkSurfaceVariant)
                            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .clickable { onLaunchApp(pkg) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("app_launch_${name.lowercase().replace(" ", "_")}")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(6.dp).background(color, CircleShape))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(text = name, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            // Compact circular D-Pad
            Box(
                modifier = Modifier
                    .size(144.dp)
                    .clip(CircleShape)
                    .background(DarkSurfaceContainerHigh)
                    .border(1.5.dp, DarkBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 4.dp)
                        .size(44.dp, 38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSendKey(TvKey.DPAD_UP) }
                        .testTag("remote_dpad_up"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = "D-Pad Up", tint = TextPrimary, modifier = Modifier.size(26.dp))
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp)
                        .size(44.dp, 38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSendKey(TvKey.DPAD_DOWN) }
                        .testTag("remote_dpad_down"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "D-Pad Down", tint = TextPrimary, modifier = Modifier.size(26.dp))
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 4.dp)
                        .size(38.dp, 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSendKey(TvKey.DPAD_LEFT) }
                        .testTag("remote_dpad_left"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "D-Pad Left", tint = TextPrimary, modifier = Modifier.size(26.dp))
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 4.dp)
                        .size(38.dp, 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSendKey(TvKey.DPAD_RIGHT) }
                        .testTag("remote_dpad_right"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.KeyboardArrowRight, contentDescription = "D-Pad Right", tint = TextPrimary, modifier = Modifier.size(26.dp))
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(DarkSurfaceVariant)
                        .border(2.dp, NeonCyan, CircleShape)
                        .clickable { onSendKey(TvKey.DPAD_CENTER) }
                        .testTag("remote_dpad_ok"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "OK", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            // Compact Navigation Row (Power, Back, Home, Menu)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompactRailButton(
                    icon = Icons.Default.PowerSettingsNew,
                    label = "Power",
                    tint = SoftRed,
                    onClick = { onSendKey(TvKey.POWER) },
                    testTag = "remote_power_button",
                    modifier = Modifier.weight(1f)
                )
                CompactRailButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    label = "Back",
                    onClick = { onSendKey(TvKey.BACK) },
                    testTag = "remote_back_button",
                    modifier = Modifier.weight(1f)
                )
                CompactRailButton(
                    icon = Icons.Default.Home,
                    label = "Home",
                    tint = NeonCyan,
                    onClick = { onSendKey(TvKey.HOME) },
                    testTag = "remote_home_button",
                    modifier = Modifier.weight(1f)
                )
                CompactRailButton(
                    icon = Icons.Default.Menu,
                    label = "Menu",
                    onClick = { onSendKey(TvKey.MENU) },
                    testTag = "remote_menu_button",
                    modifier = Modifier.weight(1f)
                )
            }

            // Compact Volume & Media Row (Vol+, Vol-, Mute, Play/Pause)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompactRailButton(
                    icon = Icons.Default.VolumeUp,
                    label = "Vol +",
                    onClick = { onSendKey(TvKey.VOLUME_UP) },
                    testTag = "remote_vol_up",
                    modifier = Modifier.weight(1f)
                )
                CompactRailButton(
                    icon = Icons.Default.VolumeDown,
                    label = "Vol -",
                    onClick = { onSendKey(TvKey.VOLUME_DOWN) },
                    testTag = "remote_vol_down",
                    modifier = Modifier.weight(1f)
                )
                CompactRailButton(
                    icon = Icons.Default.VolumeMute,
                    label = "Mute",
                    onClick = { onSendKey(TvKey.VOLUME_MUTE) },
                    testTag = "remote_mute",
                    modifier = Modifier.weight(1f)
                )
                CompactRailButton(
                    icon = Icons.Default.PlayArrow,
                    label = "Play/Pause",
                    tint = NeonCyan,
                    onClick = { onSendKey(TvKey.MEDIA_PLAY_PAUSE) },
                    testTag = "remote_play_pause",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CompactRailButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    tint: Color = TextPrimary
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(DarkSurfaceVariant)
            .border(1.dp, DarkBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun RemoteButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String,
    tint: Color = TextPrimary
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(DarkSurfaceVariant)
            .border(1.dp, DarkBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
    }
}
