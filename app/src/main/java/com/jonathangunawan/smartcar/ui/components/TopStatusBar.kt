package com.jonathangunawan.smartcar.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import com.jonathangunawan.smartcar.domain.model.WemosTransportMode
import com.jonathangunawan.smartcar.ui.theme.AccentPrimary
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.StatusConnected
import com.jonathangunawan.smartcar.ui.theme.StatusWarning
import com.jonathangunawan.smartcar.ui.theme.StopRed
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.SurfaceElevated
import com.jonathangunawan.smartcar.ui.theme.TelemetryLabelStyle
import com.jonathangunawan.smartcar.ui.theme.TelemetryValueStyle
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary

@Composable
fun TopStatusBar(
    isConnected: Boolean,
    wemosUrl: String,
    wemosIp: String,
    wifiMode: String,
    transportMode: WemosTransportMode,
    signal: SignalStatus,
    outboxActiveCount: Int = 0,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isConnected) StatusConnected else TextMuted)
                )
                Text(
                    text = "SMART CAR",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.2.sp
                )
            }

            val targetText = wemosUrl.removePrefix("http://").removePrefix("https://")
            val cleanIp = wemosIp.trim().takeIf { it.isNotEmpty() && it != "0.0.0.0" }
            val modeBadge = if (isConnected && wifiMode != "--") " ($wifiMode)" else ""
            val hostLine = when {
                isConnected && cleanIp != null && !targetText.contains(cleanIp) ->
                    "$targetText · $cleanIp$modeBadge"
                isConnected -> "$targetText$modeBadge"
                else -> "WAIT · $targetText"
            }

            Text(
                text = hostLine,
                style = TelemetryLabelStyle,
                color = if (isConnected) TextSecondary else TextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LinkTelemetryPill(
                signal = signal,
                transportMode = transportMode
            )

            Surface(
                onClick = onOpenSettings,
                color = SurfaceElevated,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    MachinedGearIcon(color = TextPrimary, size = 19.dp)
                    if (outboxActiveCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 6.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(StatusWarning)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkTelemetryPill(
    signal: SignalStatus,
    transportMode: WemosTransportMode
) {
    val signalColor = when (signal.quality) {
        SignalQuality.EXCELLENT, SignalQuality.GOOD -> StatusConnected
        SignalQuality.FAIR -> StatusWarning
        SignalQuality.WEAK -> StopRed
        SignalQuality.NONE -> TextMuted
    }

    val metricText = when {
        signal.quality == SignalQuality.NONE -> "OFFLINE"
        signal.primaryDbm != null && signal.latencyMs != null ->
            "${signal.primaryDbm}dBm · ${signal.latencyMs}ms"
        signal.primaryDbm != null -> "${signal.primaryDbm}dBm"
        signal.latencyMs != null -> "${signal.latencyMs}ms"
        else -> signal.quality.label.uppercase()
    }

    val protoColor = when (transportMode) {
        WemosTransportMode.WEBSOCKET -> AccentPrimary
        WemosTransportMode.HTTP -> TextSecondary
        WemosTransportMode.DISCONNECTED -> TextMuted
    }

    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (transportMode != WemosTransportMode.DISCONNECTED) {
                Text(
                    text = transportMode.shortLabel,
                    style = TelemetryValueStyle,
                    color = protoColor,
                    fontSize = 10.sp
                )
            }
            SignalAntennaIcon(
                activeBars = signal.quality.bars,
                activeColor = signalColor,
                inactiveColor = HairlineBorder,
                size = 13.dp
            )
            Text(
                text = metricText,
                style = TelemetryValueStyle,
                color = if (signal.quality == SignalQuality.NONE) TextMuted else TextPrimary,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
    }
}

/**
 * Strip peringatan non-blocking agar operator sadar saat sinyal melemah/terputus tanpa menutup tombol STOP.
 */
@Composable
fun ConnectionAlertStrip(
    isConnected: Boolean,
    hasConnectedOnce: Boolean,
    signal: SignalStatus,
    onRetryConnection: () -> Unit
) {
    val isWeak = isConnected && signal.quality == SignalQuality.WEAK
    val visible = !isConnected || isWeak

    val borderColor = if (!isConnected && hasConnectedOnce) {
        StopRed.copy(alpha = 0.65f)
    } else {
        StatusWarning.copy(alpha = 0.60f)
    }
    val dotColor = if (!isConnected && hasConnectedOnce) StopRed else StatusWarning
    val headline = when {
        !isConnected && hasConnectedOnce -> "SINYAL TERPUTUS · AUTO-STOP AKTIF"
        !isConnected -> "MENUNGGU KONEKSI WEMOS..."
        else -> {
            val dbmSuffix = signal.primaryDbm?.let { " ($it dBm)" } ?: ""
            "SINYAL LEMAH$dbmSuffix · MENDEKATLAH"
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Top
        ) + fadeIn(animationSpec = tween(durationMillis = 300)),
        exit = shrinkVertically(
            animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Top
        ) + fadeOut(animationSpec = tween(durationMillis = 220))
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = SurfaceCard,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, borderColor)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = headline,
                        style = TelemetryLabelStyle,
                        color = TextPrimary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!isConnected) {
                    Surface(
                        onClick = onRetryConnection,
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, HairlineBorder)
                    ) {
                        Text(
                            text = if (hasConnectedOnce) "SAMBUNG" else "COBA",
                            style = TelemetryValueStyle,
                            color = AccentPrimary,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
