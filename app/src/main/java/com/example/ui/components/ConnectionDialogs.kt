package com.example.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.model.AspectRatioMode
import com.example.model.StreamConfig
import com.example.model.StreamProtocol
import com.example.model.StreamResolution
import com.example.model.TvDevice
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

@Composable
fun DeviceConnectDialog(
    activeDevice: TvDevice,
    recentDevices: List<TvDevice>,
    discoveredDevices: List<TvDevice>,
    isScanning: Boolean,
    localIp: String,
    onConnect: (TvDevice) -> Unit,
    onDeleteRecentDevice: (TvDevice) -> Unit = {},
    onScan: () -> Unit,
    onDismiss: () -> Unit
) {
    val isFirstTvSetup = activeDevice.ip.isBlank() && recentDevices.isEmpty()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var ipInput by remember { mutableStateOf(activeDevice.ip) }
    var portInput by remember { mutableStateOf(activeDevice.port.toString()) }
    var nameInput by remember { mutableStateOf(activeDevice.name) }
    var autoConnect by remember {
        mutableStateOf(if (isFirstTvSetup) true else activeDevice.isAutoConnect)
    }

    fun dismissSafely() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        onDismiss()
    }

    DisposableEffect(Unit) {
        onDispose {
            keyboardController?.hide()
        }
    }

    Dialog(onDismissRequest = { dismissSafely() }) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = DarkSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp)
        ) {
            LazyColumn(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Tv, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Connect Android TV", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = { dismissSafely() }) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                        }
                    }
                    Text(
                        text = "Phone local Wi-Fi: $localIp",
                        color = TextMuted,
                        fontSize = 12.sp,
                        fontFamily = JetBrainsMonoFontFamily
                    )
                }

                // IP and Port inputs
                item {
                    OutlinedTextField(
                        value = ipInput,
                        onValueChange = { ipInput = it },
                        label = { Text("Android TV IP Address") },
                        placeholder = { Text("e.g. 192.168.1.105") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth().testTag("input_tv_ip"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeonCyan,
                            unfocusedBorderColor = DarkBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                }

                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = { portInput = it },
                            label = { Text("Port (5555 ADB / 27183 Scrcpy)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                            modifier = Modifier.weight(1f).testTag("input_tv_port"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = NeonCyan,
                                unfocusedBorderColor = DarkBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )
                    }
                }

                item {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Device Name (optional)") },
                        placeholder = { Text("e.g. Living Room TV") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_tv_name"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeonCyan,
                            unfocusedBorderColor = DarkBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                }

                // Auto connect switch
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Auto-Connect on Launch", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Automatically mirror this TV when app starts", color = TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = autoConnect,
                            onCheckedChange = { autoConnect = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkBackground, checkedTrackColor = NeonCyan),
                            modifier = Modifier.testTag("auto_connect_switch")
                        )
                    }
                }

                // Connect button
                item {
                    val hasIp = ipInput.trim().isNotBlank()
                    Button(
                        onClick = {
                            if (hasIp) {
                                val port = portInput.toIntOrNull() ?: 5555
                                val dev = TvDevice(
                                    ip = ipInput.trim(),
                                    port = port,
                                    name = if (nameInput.isNotBlank()) nameInput.trim() else "Android TV",
                                    isAutoConnect = autoConnect
                                )
                                onConnect(dev)
                                dismissSafely()
                            }
                        },
                        enabled = hasIp,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DarkBackground),
                        modifier = Modifier.fillMaxWidth().testTag("dialog_connect_button")
                    ) {
                        Icon(Icons.Default.Cast, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Connect Now", fontWeight = FontWeight.Bold)
                    }
                }

                // Scan Subnet Button
                item {
                    OutlinedButton(
                        onClick = onScan,
                        enabled = !isScanning,
                        modifier = Modifier.fillMaxWidth().testTag("scan_network_button"),
                        border = androidx.compose.foundation.BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan)
                    ) {
                        if (isScanning) {
                            CircularProgressIndicator(color = NeonCyan, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scanning Wi-Fi...")
                        } else {
                            Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Auto-Detect Android TVs on Wi-Fi")
                        }
                    }
                }

                // Discovered Devices
                if (discoveredDevices.isNotEmpty()) {
                    item {
                        Text("Discovered on Wi-Fi", color = NeonCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    items(discoveredDevices) { dev ->
                        DeviceItemRow(
                            device = dev,
                            onClick = {
                                onConnect(dev.copy(isAutoConnect = autoConnect))
                                dismissSafely()
                            }
                        )
                    }
                }

                // Recent Devices (only shown when user has saved/connected devices)
                if (recentDevices.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Recent Android TVs", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text("${recentDevices.size} saved", color = TextMuted, fontSize = 11.sp, fontFamily = JetBrainsMonoFontFamily)
                        }
                    }
                    items(recentDevices, key = { it.ip }) { dev ->
                        DeviceItemRow(
                            device = dev,
                            onClick = {
                                onConnect(dev)
                                dismissSafely()
                            },
                            onDelete = {
                                onDeleteRecentDevice(dev)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceItemRow(
    device: TvDevice,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DarkSurfaceVariant)
            .border(1.dp, DarkBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(NeonCyan.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Tv, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(device.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("${device.ip}:${device.port}", color = TextSecondary, fontSize = 11.sp, fontFamily = JetBrainsMonoFontFamily)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (device.latencyMs > 0) {
                Text("${device.latencyMs}ms", color = BrightGreen, fontSize = 11.sp, fontFamily = JetBrainsMonoFontFamily)
                Spacer(modifier = Modifier.width(4.dp))
            }
            if (onDelete != null) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(40.dp).testTag("delete_recent_tv_${device.ip.replace('.', '_')}")
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Delete ${device.name}",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsDialog(
    config: StreamConfig,
    onSaveConfig: (StreamConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedRes by remember { mutableStateOf(config.resolution) }
    var bitrate by remember { mutableIntStateOf(config.bitrateMbps) }
    var protocol by remember { mutableStateOf(config.protocol) }
    var aspect by remember { mutableStateOf(config.aspectRatioMode) }
    var touchEnabled by remember { mutableStateOf(config.touchEnabled) }
    var autoConnect by remember { mutableStateOf(config.autoConnectOnLaunch) }
    var autoFullscreen by remember { mutableStateOf(config.autoFullscreenOnConnect) }
    var enableRemote by remember { mutableStateOf(config.enableRemoteControl) }
    var showStatsHud by remember { mutableStateOf(config.showStatsHud) }
    var autoReconnect by remember { mutableStateOf(config.autoReconnect) }
    var disconnectOnScreenOff by remember { mutableStateOf(config.disconnectOnScreenOff) }
    var inactivityPauseEnabled by remember { mutableStateOf(config.inactivityPauseEnabled) }
    var inactivityTimeoutMinutes by remember { mutableIntStateOf(config.inactivityTimeoutMinutes.coerceIn(1, 180)) }
    var hdrFixEnabled by remember { mutableStateOf(config.hdrFixEnabled) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = DarkSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
        ) {
            LazyColumn(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Settings, contentDescription = null, tint = NeonCyan)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Mirroring & Scrcpy Settings", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                        }
                    }
                }

                // Resolution
                item {
                    Text("Stream Resolution", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StreamResolution.values().forEach { res ->
                            val isSelected = res == selectedRes
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) NeonCyan else DarkSurfaceVariant)
                                    .clickable { selectedRes = res }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = res.label.substringBefore(" "),
                                    color = if (isSelected) DarkBackground else TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Bitrate Slider
                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Stream Bitrate", color = TextSecondary, fontSize = 13.sp)
                        Text("$bitrate Mbps", color = NeonCyan, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Slider(
                        value = bitrate.toFloat(),
                        onValueChange = { bitrate = it.toInt() },
                        valueRange = 1f..16f,
                        steps = 14,
                        colors = SliderDefaults.colors(thumbColor = NeonCyan, activeTrackColor = NeonCyan)
                    )
                }

                // Aspect Ratio
                item {
                    Text("Aspect Ratio", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AspectRatioMode.values().forEach { mode ->
                            val isSelected = mode == aspect
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) NeonCyan else DarkSurfaceVariant)
                                    .clickable { aspect = mode }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.label,
                                    color = if (isSelected) DarkBackground else TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Auto Fullscreen on Connect
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Auto Fullscreen on Connect", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Automatically switch to immersive full-screen when TV starts mirroring", color = TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = autoFullscreen,
                            onCheckedChange = { autoFullscreen = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkBackground, checkedTrackColor = NeonCyan),
                            modifier = Modifier.testTag("auto_fullscreen_switch")
                        )
                    }
                }

                // Auto-Pause When Idle (Still Watching prompt + 1-min stepper)
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Auto-Pause When Idle", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    "Ask \"Are you still watching?\" after inactivity and pause so device can sleep",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = inactivityPauseEnabled,
                                onCheckedChange = { inactivityPauseEnabled = it },
                                colors = SwitchDefaults.colors(checkedThumbColor = DarkBackground, checkedTrackColor = NeonCyan),
                                modifier = Modifier.testTag("inactivity_pause_switch")
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (inactivityPauseEnabled) 1f else 0.45f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(DarkSurface.copy(alpha = 0.7f))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Ask after idle time",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        if (inactivityTimeoutMinutes > 1) {
                                            inactivityTimeoutMinutes--
                                        }
                                    },
                                    enabled = inactivityPauseEnabled && inactivityTimeoutMinutes > 1,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(DarkSurfaceVariant)
                                        .testTag("inactivity_minus_button")
                                ) {
                                    Icon(
                                        Icons.Default.Remove,
                                        contentDescription = "Decrease idle minutes",
                                        tint = if (inactivityPauseEnabled && inactivityTimeoutMinutes > 1) NeonCyan else TextMuted
                                    )
                                }
                                Text(
                                    text = "$inactivityTimeoutMinutes min",
                                    color = if (inactivityPauseEnabled) NeonCyan else TextMuted,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .widthIn(min = 64.dp)
                                        .testTag("inactivity_minutes_value")
                                )
                                IconButton(
                                    onClick = {
                                        if (inactivityTimeoutMinutes < 180) {
                                            inactivityTimeoutMinutes++
                                        }
                                    },
                                    enabled = inactivityPauseEnabled && inactivityTimeoutMinutes < 180,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(DarkSurfaceVariant)
                                        .testTag("inactivity_plus_button")
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = "Increase idle minutes",
                                        tint = if (inactivityPauseEnabled && inactivityTimeoutMinutes < 180) NeonCyan else TextMuted
                                    )
                                }
                            }
                        }
                    }
                }

                // TV Remote Controls Enabled / Disabled (pure viewer mode)
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Enable TV Remote Controls", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Show D-pad and navigation buttons (turn off for pure video viewer mode)", color = TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = enableRemote,
                            onCheckedChange = { enableRemote = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkBackground, checkedTrackColor = NeonCyan),
                            modifier = Modifier.testTag("enable_remote_switch")
                        )
                    }
                }

                // Performance Stats HUD (FPS, Bitrate, Resolution overlay)
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Show Performance Stats (FPS & Bitrate)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Overlay current stream FPS, bitrate, and resolution on video", color = TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = showStatsHud,
                            onCheckedChange = { showStatsHud = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkBackground, checkedTrackColor = NeonCyan),
                            modifier = Modifier.testTag("show_stats_hud_switch")
                        )
                    }
                }

                // HDR Fix master toggle (completely disables polling, filter, and overlay button when off)
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("HDR Fix", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Show HDR Fix button on video and enable automatic HDR/Dolby Vision detection", color = TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = hdrFixEnabled,
                            onCheckedChange = { hdrFixEnabled = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkBackground, checkedTrackColor = NeonCyan),
                            modifier = Modifier.testTag("hdr_fix_enabled_switch")
                        )
                    }
                }

                // Auto-Connect on Launch
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Auto-Connect on Launch", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Automatically mirror your saved TV when the app starts", color = TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = autoConnect,
                            onCheckedChange = { autoConnect = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkBackground, checkedTrackColor = NeonCyan),
                            modifier = Modifier.testTag("settings_auto_connect_switch")
                        )
                    }
                }

                // Auto-Reconnect on Disconnect
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Auto-Reconnect on Disconnect", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Automatically retry connecting if the TV connection is dropped", color = TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = autoReconnect,
                            onCheckedChange = { autoReconnect = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkBackground, checkedTrackColor = NeonCyan),
                            modifier = Modifier.testTag("auto_reconnect_switch")
                        )
                    }
                }

                // Disconnect on Screen Off
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Disconnect on Screen Off", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Stop TV stream when device screen turns off to save battery and auto-reconnect on unlock", color = TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = disconnectOnScreenOff,
                            onCheckedChange = { disconnectOnScreenOff = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkBackground, checkedTrackColor = NeonCyan),
                            modifier = Modifier.testTag("disconnect_screen_off_switch")
                        )
                    }
                }

                // Save button
                item {
                    Button(
                        onClick = {
                            val newConfig = config.copy(
                                resolution = selectedRes,
                                bitrateMbps = bitrate,
                                protocol = protocol,
                                aspectRatioMode = aspect,
                                touchEnabled = touchEnabled,
                                autoConnectOnLaunch = autoConnect,
                                autoFullscreenOnConnect = autoFullscreen,
                                enableRemoteControl = enableRemote,
                                showStatsHud = showStatsHud,
                                autoReconnect = autoReconnect,
                                disconnectOnScreenOff = disconnectOnScreenOff,
                                inactivityPauseEnabled = inactivityPauseEnabled,
                                inactivityTimeoutMinutes = inactivityTimeoutMinutes,
                                hdrFixEnabled = hdrFixEnabled
                            )
                            onSaveConfig(newConfig)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DarkBackground),
                        modifier = Modifier.fillMaxWidth().testTag("save_settings_button")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Save & Apply", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun TvSetupGuideDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = DarkSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
        ) {
            LazyColumn(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = NeonCyan)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Android TV Setup Guide", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                        }
                    }
                    Text(
                        text = "Follow these 4 simple steps on your TV to enable wireless screen mirroring:",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }

                val steps = listOf(
                    "1. Connect to Same Wi-Fi" to "Ensure both your Phone and Android TV are connected to the exact same home Wi-Fi network.",
                    "2. Enable Developer Options" to "On your Android TV, open Settings > System (or Device Preferences) > About.\nScroll down to 'Android TV OS Build' and click it 7 times with the remote until it says 'You are now a developer!'.",
                    "3. Turn On Wireless Debugging" to "Go back to Settings > System > Developer options.\nEnable 'USB debugging' AND enable 'Wireless debugging' / 'Network debugging' (port 5555).",
                    "4. Find TV IP & Authorize" to "Check your TV IP under Settings > Network & Internet > Wi-Fi.\nEnter this IP in this app and click Connect. A prompt will appear on your TV: check 'Always allow' and click Allow!"
                )

                items(steps) { (title, desc) ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .border(1.dp, DarkBorder, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                    ) {
                        Column {
                            Text(title, color = NeonCyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(desc, color = TextPrimary, fontSize = 12.sp, lineHeight = 18.sp)
                        }
                    }
                }

                item {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DarkBackground),
                        modifier = Modifier.fillMaxWidth().testTag("close_guide_button")
                    ) {
                        Text("Got It!", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun TvKeyboardInputDialog(
    onSendText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var textInput by remember { mutableStateOf("") }
    var isListening by remember { mutableStateOf(false) }
    var voiceStatusMessage by remember { mutableStateOf<String?>(null) }
    var baseTextBeforeDictation by remember { mutableStateOf("") }
    var speechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }

    fun stopVoiceInput() {
        try {
            speechRecognizer?.stopListening()
        } catch (_: Exception) {
        }
        isListening = false
    }

    fun dismissSafely() {
        stopVoiceInput()
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        onDismiss()
    }

    fun startVoiceRecognitionInternal() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            voiceStatusMessage = "Speech recognition is unavailable on this device"
            isListening = false
            return
        }
        try {
            speechRecognizer?.destroy()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            speechRecognizer = recognizer
            baseTextBeforeDictation = textInput.trimEnd()
            voiceStatusMessage = "Listening... Speak now"
            isListening = true

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    voiceStatusMessage = "Listening... Speak now"
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    isListening = false
                }

                override fun onError(error: Int) {
                    isListening = false
                    voiceStatusMessage = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error during voice input"
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that. Tap mic to try again"
                        else -> "Voice input stopped (code $error)"
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                    if (!spoken.isNullOrEmpty()) {
                        textInput = if (baseTextBeforeDictation.isBlank()) {
                            spoken
                        } else {
                            "$baseTextBeforeDictation $spoken"
                        }
                        voiceStatusMessage = null
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                    if (!partial.isNullOrEmpty()) {
                        textInput = if (baseTextBeforeDictation.isBlank()) {
                            partial
                        } else {
                            "$baseTextBeforeDictation $partial"
                        }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer.startListening(intent)
        } catch (_: Exception) {
            isListening = false
            voiceStatusMessage = "Unable to start microphone voice input"
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            startVoiceRecognitionInternal()
        } else {
            isListening = false
            voiceStatusMessage = "Microphone permission is required for voice input"
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            keyboardController?.hide()
            try {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            } catch (_: Exception) {
            }
            speechRecognizer = null
        }
    }

    Dialog(onDismissRequest = { dismissSafely() }) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = DarkSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Type Text on Android TV", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { dismissSafely() }) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                    }
                }
                Text("Type or dictate text to enter it directly into any search bar, login field, or app on the TV:", color = TextSecondary, fontSize = 13.sp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        placeholder = { Text("Search movie, URL, username...") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            onSendText(textInput)
                            dismissSafely()
                        }),
                        modifier = Modifier.weight(1f).testTag("tv_keyboard_input_field"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeonCyan,
                            unfocusedBorderColor = DarkBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )

                    IconButton(
                        onClick = {
                            if (isListening) {
                                stopVoiceInput()
                                voiceStatusMessage = null
                            } else {
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                                val hasMicPermission = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasMicPermission) {
                                    startVoiceRecognitionInternal()
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (isListening) SoftRed.copy(alpha = 0.2f) else DarkSurfaceVariant)
                            .border(
                                width = 1.dp,
                                color = if (isListening) SoftRed else DarkBorder,
                                shape = CircleShape
                            )
                            .testTag("voice_input_mic_button")
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = if (isListening) "Stop voice input" else "Dictate text with microphone",
                            tint = if (isListening) SoftRed else NeonCyan
                        )
                    }
                }

                voiceStatusMessage?.let { status ->
                    Text(
                        text = status,
                        color = if (isListening) NeonCyan else AmberWarning,
                        fontSize = 12.sp,
                        modifier = Modifier.testTag("voice_input_status")
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { dismissSafely() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel", color = TextSecondary)
                    }
                    Button(
                        onClick = {
                            onSendText(textInput)
                            dismissSafely()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DarkBackground),
                        modifier = Modifier.weight(1f).testTag("send_tv_text_button")
                    ) {
                        Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Send to TV", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun StillWatchingPromptOverlay(
    remainingSeconds: Int,
    onKeepWatching: () -> Unit,
    onPauseNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeSeconds = remainingSeconds.coerceAtLeast(0)
    val mins = safeSeconds / 60
    val secs = safeSeconds % 60
    val formattedCountdown = String.format(java.util.Locale.US, "%02d:%02d", mins, secs)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    }
                }
            }
            .padding(16.dp)
            .testTag("still_watching_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = DarkSurface,
            border = androidx.compose.foundation.BorderStroke(1.5.dp, AmberWarning.copy(alpha = 0.85f)),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 380.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(AmberWarning.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Timer,
                        contentDescription = null,
                        tint = AmberWarning,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Are you still watching?",
                    color = TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "No interaction detected. Mirroring will pause automatically so your device can sleep.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 16.sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = DarkSurfaceVariant,
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder)
                ) {
                    Text(
                        text = formattedCountdown,
                        color = AmberWarning,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = JetBrainsMonoFontFamily,
                        modifier = Modifier
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                            .testTag("still_watching_countdown")
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onKeepWatching,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DarkBackground),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("still_watching_keep_button")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Yes, Keep Watching", fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onPauseNow,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("still_watching_pause_button")
                ) {
                    Icon(Icons.Default.PauseCircleOutline, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Pause Stream Now")
                }
            }
        }
    }
}
