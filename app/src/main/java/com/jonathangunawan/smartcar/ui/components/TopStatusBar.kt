package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.domain.model.SignalQuality
import com.jonathangunawan.smartcar.domain.model.SignalStatus
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.StatusConnected
import com.jonathangunawan.smartcar.ui.theme.StatusWarning
import com.jonathangunawan.smartcar.ui.theme.StopRed
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.SurfaceElevated
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary

@Composable
fun TopStatusBar(
    isConnected: Boolean,
    wemosUrl: String,
    wemosIp: String,
    wifiMode: String,
    signal: SignalStatus,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Smart Car",
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.3).sp
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isConnected) StatusConnected else TextMuted)
                )
                val targetText = wemosUrl.removePrefix("http://").removePrefix("https://")
                val cleanIp = wemosIp.trim().takeIf { it.isNotEmpty() && it != "0.0.0.0" }
                val modeBadge = if (isConnected && wifiMode != "--") " ($wifiMode)" else ""
                val connectedHostText = if (cleanIp != null && !targetText.contains(cleanIp)) {
                    "$targetText • $cleanIp$modeBadge"
                } else {
                    "$targetText$modeBadge"
                }
                Text(
                    text = if (isConnected) connectedHostText else "Menunggu $targetText",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SignalPill(signal = signal)

            Surface(
                onClick = onOpenSettings,
                color = SurfaceCard,
                shape = CircleShape,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    GearIcon(color = TextPrimary, size = 18.dp)
                }
            }
        }
    }
}

@Composable
private fun SignalPill(signal: SignalStatus) {
    val signalColor = when (signal.quality) {
        SignalQuality.EXCELLENT, SignalQuality.GOOD -> StatusConnected
        SignalQuality.FAIR -> StatusWarning
        SignalQuality.WEAK -> StopRed
        SignalQuality.NONE -> TextMuted
    }

    val metricText = when {
        signal.quality == SignalQuality.NONE -> "Terputus"
        signal.primaryDbm != null && signal.latencyMs != null ->
            "${signal.primaryDbm} dBm • ${signal.latencyMs} ms"
        signal.primaryDbm != null -> "${signal.primaryDbm} dBm"
        signal.latencyMs != null -> "${signal.quality.label} • ${signal.latencyMs} ms"
        else -> signal.quality.label
    }

    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SignalBarsIcon(
                activeBars = signal.quality.bars,
                activeColor = signalColor,
                inactiveColor = SurfaceElevated.copy(alpha = 0.9f),
                size = 14.dp
            )
            Text(
                text = metricText,
                color = if (signal.quality == SignalQuality.NONE) TextMuted else TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
