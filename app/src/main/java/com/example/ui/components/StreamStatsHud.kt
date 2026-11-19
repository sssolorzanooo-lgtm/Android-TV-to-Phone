package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.StreamStats
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.BrightGreen
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.DarkBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftRed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun StreamStatsHud(
    stats: StreamStats,
    onToggleHud: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fpsColor = when {
        stats.fps >= 45f -> BrightGreen
        stats.fps >= 25f -> AmberWarning
        else -> SoftRed
    }

    val mbps = stats.bitrateKbps / 1000f

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(DarkBackground.copy(alpha = 0.85f))
            .border(1.dp, DarkBorder.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            .clickable { onToggleHud() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("stream_stats_hud")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Live pulsing dot
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(BrightGreen, CircleShape)
            )

            // FPS
            Text(
                text = "${stats.fps} FPS",
                color = fpsColor,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )

            Text(text = "|", color = TextMuted, fontSize = 10.sp)

            // Bitrate
            Text(
                text = String.format(java.util.Locale.US, "%.1f Mbps", mbps),
                color = NeonCyan,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp
            )

            Text(text = "|", color = TextMuted, fontSize = 10.sp)

            // Resolution
            Text(
                text = "${stats.width}x${stats.height}",
                color = TextSecondary,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp
            )

            Text(text = "|", color = TextMuted, fontSize = 10.sp)

            // Latency
            Text(
                text = "${stats.latencyMs}ms",
                color = TextPrimary,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp
            )
        }
    }
}
