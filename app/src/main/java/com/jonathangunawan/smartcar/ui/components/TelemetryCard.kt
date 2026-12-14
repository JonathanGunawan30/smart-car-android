package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.domain.model.RobotMode
import com.jonathangunawan.smartcar.domain.model.TelemetryState
import com.jonathangunawan.smartcar.ui.theme.AccentOnPrimary
import com.jonathangunawan.smartcar.ui.theme.AccentPrimary
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.StatusConnected
import com.jonathangunawan.smartcar.ui.theme.StatusWarning
import com.jonathangunawan.smartcar.ui.theme.StopRed
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.TelemetryLabelStyle
import com.jonathangunawan.smartcar.ui.theme.TelemetryValueStyle
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary
import kotlin.math.cos
import kotlin.math.sin

/**
 * Cockpit HUD: Radar Sonar semi-sirkular di kiri + Mode Selector & Quick Hardware Switches di kanan.
 */
@Composable
fun CockpitHudSection(
    telemetry: TelemetryState,
    onSelectMode: (RobotMode) -> Unit,
    onToggleLamp: (Boolean) -> Unit,
    compact: Boolean = false
) {
    val hasValidDistance = telemetry.isConnected && telemetry.distanceCm > 0
    val distanceColor = when {
        !hasValidDistance -> TextMuted
        telemetry.distanceCm < 25 -> StopRed
        telemetry.distanceCm < 50 -> StatusWarning
        else -> AccentPrimary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Kiri: Radar Sonar Scope
        Surface(
            modifier = Modifier
                .weight(0.95f)
                .fillMaxHeight(),
            color = SurfaceCard,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        SonarRadarIcon(color = distanceColor, size = 12.dp)
                        Text(
                            text = "SONAR",
                            style = TelemetryLabelStyle,
                            color = TextMuted
                        )
                    }
                    Text(
                        text = when {
                            !hasValidDistance -> "NO ECHO"
                            telemetry.distanceCm < 25 -> "DEKAT"
                            telemetry.distanceCm < 50 -> "AWAS"
                            else -> "AMAN"
                        },
                        style = TelemetryLabelStyle,
                        color = distanceColor,
                        fontSize = 9.sp
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compact) 68.dp else 78.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    SonarRadarScopeCanvas(
                        distanceCm = telemetry.distanceCm,
                        hasValidReading = hasValidDistance,
                        accentColor = distanceColor,
                        modifier = Modifier.fillMaxSize()
                    )
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(bottom = 2.dp)
                    ) {
                        Text(
                            text = if (hasValidDistance) "${telemetry.distanceCm}" else "--",
                            style = TelemetryValueStyle,
                            color = if (hasValidDistance) TextPrimary else TextMuted,
                            fontSize = if (compact) 20.sp else 22.sp
                        )
                        Text(
                            text = "cm",
                            style = TelemetryLabelStyle,
                            color = TextSecondary,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }
                }
            }
        }

        // Kanan: Mode Matrix + Hardware Status Tiles
        Column(
            modifier = Modifier
                .weight(1.25f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ModeSelector(
                selectedMode = telemetry.robotMode,
                onSelectMode = onSelectMode
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Tile Lampu Interaktif
                Surface(
                    onClick = { onToggleLamp(!telemetry.lampOn) },
                    color = if (telemetry.lampOn) AccentPrimary else SurfaceCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (telemetry.lampOn) AccentPrimary else HairlineBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "LAMPU",
                                style = TelemetryLabelStyle,
                                color = if (telemetry.lampOn) AccentOnPrimary else TextMuted,
                                fontSize = 9.sp
                            )
                            HeadlightIcon(
                                isOn = telemetry.lampOn,
                                color = if (telemetry.lampOn) AccentOnPrimary else TextSecondary,
                                size = 14.dp
                            )
                        }
                        Text(
                            text = if (telemetry.lampOn) "ON" else "OFF",
                            style = TelemetryValueStyle,
                            color = if (telemetry.lampOn) AccentOnPrimary else TextPrimary,
                            fontSize = 15.sp
                        )
                    }
                }

                // Tile Link / Diagnostics
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .weight(1.1f)
                        .fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (telemetry.isConnected) telemetry.signal.transportLabel.uppercase() else "LINK",
                                style = TelemetryLabelStyle,
                                color = TextMuted,
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (telemetry.freeHeapBytes != null) {
                                Text(
                                    text = "${telemetry.freeHeapBytes / 1024}KB",
                                    style = TelemetryLabelStyle,
                                    color = StatusConnected,
                                    fontSize = 9.sp
                                )
                            }
                        }

                        val linkReadout = when {
                            !telemetry.isConnected && !telemetry.lastError.isNullOrBlank() ->
                                telemetry.lastError
                            telemetry.signal.wemosRssiDbm != null ->
                                "Car ${telemetry.signal.wemosRssiDbm} dBm"
                            telemetry.signal.androidRssiDbm != null ->
                                "HP ${telemetry.signal.androidRssiDbm} dBm"
                            telemetry.isConnected ->
                                telemetry.signal.quality.label
                            else -> "Terputus"
                        }
                        Text(
                            text = linkReadout,
                            style = TelemetryValueStyle,
                            color = if (!telemetry.isConnected && !telemetry.lastError.isNullOrBlank()) {
                                StatusWarning
                            } else if (telemetry.isConnected) {
                                TextPrimary
                            } else {
                                TextMuted
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SonarRadarScopeCanvas(
    distanceCm: Int,
    hasValidReading: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val radius = minOf(w * 0.46f, h * 0.90f)
            val cx = w / 2f
            val cy = h * 0.94f

            val dashStroke = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
            )
            val outerStroke = Stroke(width = 1.5.dp.toPx())
            val activeStroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)

            val r1 = radius * 0.45f
            val r2 = radius * 0.72f
            val topLeft1 = Offset(cx - r1, cy - r1)
            val size1 = Size(r1 * 2f, r1 * 2f)
            val topLeft2 = Offset(cx - r2, cy - r2)
            val size2 = Size(r2 * 2f, r2 * 2f)
            val topLeftOuter = Offset(cx - radius, cy - radius)
            val sizeOuter = Size(radius * 2f, radius * 2f)
            val baseStart = Offset(cx - radius, cy)
            val baseEnd = Offset(cx + radius, cy)
            val baseStrokePx = 1.dp.toPx()
            val markerRadiusPx = 4.dp.toPx()

            onDrawBehind {
                drawArc(HairlineBorder, 180f, 180f, false, topLeft1, size1, style = dashStroke)
                drawArc(HairlineBorder, 180f, 180f, false, topLeft2, size2, style = dashStroke)
                drawArc(HairlineBorder, 180f, 180f, false, topLeftOuter, sizeOuter, style = outerStroke)
                drawLine(HairlineBorder, baseStart, baseEnd, baseStrokePx)

                if (hasValidReading) {
                    val normalized = distanceCm.coerceIn(5, 100) / 100f
                    val sweepAngle = (1f - normalized).coerceIn(0.08f, 1f) * 180f
                    val normR = radius * normalized
                    drawArc(
                        color = accentColor.copy(alpha = 0.22f),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = Offset(cx - normR, cy - normR),
                        size = Size(normR * 2f, normR * 2f)
                    )
                    drawArc(
                        color = accentColor,
                        startAngle = 180f,
                        sweepAngle = sweepAngle,
                        useCenter = false,
                        topLeft = topLeftOuter,
                        size = sizeOuter,
                        style = activeStroke
                    )
                    val markerAngleRad = Math.toRadians(270.0)
                    val px = cx + (normR * cos(markerAngleRad)).toFloat()
                    val py = cy + (normR * sin(markerAngleRad)).toFloat()
                    drawCircle(color = accentColor, radius = markerRadiusPx, center = Offset(px, py))
                }
            }
        }
    )
}
