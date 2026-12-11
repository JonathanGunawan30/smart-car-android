package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.domain.model.TelemetryState
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary

@Composable
fun TelemetryCard(telemetry: TelemetryState) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TelemetryItem(
                    label = "Jarak",
                    value = if (telemetry.isConnected && telemetry.distanceCm > 0) {
                        "${telemetry.distanceCm} cm"
                    } else {
                        "-- cm"
                    },
                    modifier = Modifier.weight(1f)
                )
                VerticalDivider(
                    modifier = Modifier.height(28.dp),
                    thickness = 1.dp,
                    color = HairlineBorder
                )
                TelemetryItem(
                    label = "Mode",
                    value = telemetry.robotMode.label,
                    modifier = Modifier.weight(1f)
                )
                VerticalDivider(
                    modifier = Modifier.height(28.dp),
                    thickness = 1.dp,
                    color = HairlineBorder
                )
                TelemetryItem(
                    label = "Lampu",
                    value = if (telemetry.lampOn) "On" else "Off",
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(thickness = 1.dp, color = HairlineBorder)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val signal = telemetry.signal
                val hpRssi = signal.androidRssiDbm?.let { "HP ${it} dBm" }
                val wemosRssi = signal.wemosRssiDbm?.let { "Wemos ${it} dBm" }
                val protoBadge = telemetry.transportMode.shortLabel
                val heapBadge = telemetry.freeHeapBytes?.let { "RAM ${it / 1024}KB" }
                val bottomInfo = when {
                    !telemetry.isConnected && !telemetry.lastError.isNullOrBlank() ->
                        "${signal.transportLabel} • ${telemetry.lastError}"
                    else -> {
                        val rssiDetail = listOfNotNull(wemosRssi, hpRssi).joinToString(" • ")
                            .ifEmpty { "Sinyal: ${signal.quality.label}" }
                        listOfNotNull(protoBadge, signal.transportLabel, rssiDetail, heapBadge)
                            .joinToString(" • ")
                    }
                }

                Text(
                    text = bottomInfo,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = signal.latencyMs?.let { "Ping $it ms" } ?: "Offline",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun TelemetryItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            color = TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
