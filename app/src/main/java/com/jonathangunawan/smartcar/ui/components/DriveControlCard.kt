package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.ui.theme.AccentInk
import com.jonathangunawan.smartcar.ui.theme.AccentOnPrimary
import com.jonathangunawan.smartcar.ui.theme.AccentPrimary
import com.jonathangunawan.smartcar.ui.theme.AccentSubtle
import com.jonathangunawan.smartcar.ui.theme.BgRecessed
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.HairlineStrong
import com.jonathangunawan.smartcar.ui.theme.StatusWarning
import com.jonathangunawan.smartcar.ui.theme.StopRed
import com.jonathangunawan.smartcar.ui.theme.StopRedInk
import com.jonathangunawan.smartcar.ui.theme.StopRedPressed
import com.jonathangunawan.smartcar.ui.theme.SurfaceActive
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.SurfaceElevated
import com.jonathangunawan.smartcar.ui.theme.TelemetryLabelStyle
import com.jonathangunawan.smartcar.ui.theme.TelemetryValueStyle
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private data class CachedSector(
    val direction: MoveDirection,
    val sectorPath: Path,
    val chevronPath: Path,
    val pivot: Offset,
    val chevronRotation: Float
)

/**
 * Control Deck terisolasi untuk performa 60/120fps tanpa recomposition seluruh layar.
 */
@Composable
fun DriveControlDeck(
    speed: Float,
    slowPwm: Int,
    mediumPwm: Int,
    fastPwm: Int,
    swapControlSides: Boolean,
    isConnected: Boolean = true,
    isWeakSignal: Boolean = false,
    onSpeedChange: (Float) -> Unit,
    onSpeedChangeFinished: () -> Unit,
    onSelectSpeedPreset: (Int) -> Unit,
    activeDriveLabel: String,
    onHoldStart: (MoveDirection) -> Unit,
    onHoldStop: () -> Unit,
    onEmergencyStop: () -> Unit,
    compact: Boolean = false
) {
    val padSize = if (compact) 188.dp else 200.dp
    val isMoving = activeDriveLabel != "Idle" && activeDriveLabel != "Stopped"

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Kendali manual",
                    style = TelemetryLabelStyle,
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                Surface(
                    color = if (isMoving) AccentSubtle else BgRecessed,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isMoving) AccentInk.copy(alpha = 0.45f) else HairlineBorder
                    )
                ) {
                    Text(
                        text = activeDriveLabel,
                        style = TelemetryLabelStyle,
                        color = if (isMoving) AccentInk else TextMuted,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (swapControlSides) {
                    ThrottleControlRail(
                        speed = speed,
                        slowPwm = slowPwm,
                        mediumPwm = mediumPwm,
                        fastPwm = fastPwm,
                        padSize = padSize,
                        onSpeedChange = onSpeedChange,
                        onSpeedChangeFinished = onSpeedChangeFinished,
                        onSelectSpeedPreset = onSelectSpeedPreset
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        RadialDPadPad(
                            padSize = padSize,
                            isConnected = isConnected,
                            isWeakSignal = isWeakSignal,
                            onHoldStart = onHoldStart,
                            onHoldStop = onHoldStop,
                            onEmergencyStop = onEmergencyStop
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        RadialDPadPad(
                            padSize = padSize,
                            isConnected = isConnected,
                            isWeakSignal = isWeakSignal,
                            onHoldStart = onHoldStart,
                            onHoldStop = onHoldStop,
                            onEmergencyStop = onEmergencyStop
                        )
                    }
                    ThrottleControlRail(
                        speed = speed,
                        slowPwm = slowPwm,
                        mediumPwm = mediumPwm,
                        fastPwm = fastPwm,
                        padSize = padSize,
                        onSpeedChange = onSpeedChange,
                        onSpeedChangeFinished = onSpeedChangeFinished,
                        onSelectSpeedPreset = onSelectSpeedPreset
                    )
                }
            }
        }
    }
}

@Composable
private fun ThrottleControlRail(
    speed: Float,
    slowPwm: Int,
    mediumPwm: Int,
    fastPwm: Int,
    padSize: Dp,
    onSpeedChange: (Float) -> Unit,
    onSpeedChangeFinished: () -> Unit,
    onSelectSpeedPreset: (Int) -> Unit
) {
    var localSpeed by remember { mutableFloatStateOf(speed) }
    var isDragging by remember { mutableStateOf(false) }

    LaunchedEffect(speed) {
        if (!isDragging) {
            localSpeed = speed
        }
    }

    val currentPwm = localSpeed.roundToInt().coerceIn(100, 255)

    Column(
        modifier = Modifier
            .width(88.dp)
            .height(padSize),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SpeedGaugeIcon(color = TextMuted, size = 16.dp)
                Text(
                    text = "PWM",
                    style = TelemetryLabelStyle,
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
            Text(
                text = "$currentPwm",
                style = TelemetryValueStyle,
                color = TextPrimary,
                fontSize = 16.sp
            )
        }

        VerticalThrottleFader(
            localSpeed = localSpeed,
            onLocalDragStart = { isDragging = true },
            onLocalSpeedUpdate = { next -> localSpeed = next },
            onThrottledViewModelSync = onSpeedChange,
            onDragFinish = { finalVal ->
                isDragging = false
                localSpeed = finalVal
                onSpeedChange(finalVal)
                onSpeedChangeFinished()
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ThrottleChip(
                label = "Low",
                active = currentPwm == slowPwm,
                onClick = {
                    localSpeed = slowPwm.toFloat()
                    onSelectSpeedPreset(slowPwm)
                },
                modifier = Modifier.weight(1f)
            )
            ThrottleChip(
                label = "Med",
                active = currentPwm == mediumPwm,
                onClick = {
                    localSpeed = mediumPwm.toFloat()
                    onSelectSpeedPreset(mediumPwm)
                },
                modifier = Modifier.weight(1f)
            )
            ThrottleChip(
                label = "Max",
                active = currentPwm == fastPwm,
                onClick = {
                    localSpeed = fastPwm.toFloat()
                    onSelectSpeedPreset(fastPwm)
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ThrottleChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = if (active) SurfaceActive else BgRecessed,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (active) HairlineStrong else HairlineBorder),
        modifier = modifier
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(vertical = 4.dp)
        ) {
            Text(
                text = label,
                style = TelemetryLabelStyle,
                color = if (active) AccentInk else TextMuted,
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun RadialDPadPad(
    padSize: Dp,
    isConnected: Boolean,
    isWeakSignal: Boolean,
    onHoldStart: (MoveDirection) -> Unit,
    onHoldStop: () -> Unit,
    onEmergencyStop: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var pressedDirection by remember { mutableStateOf<MoveDirection?>(null) }
    var isStopPressed by remember { mutableStateOf(false) }

    val currentOnHoldStart by rememberUpdatedState(onHoldStart)
    val currentOnHoldStop by rememberUpdatedState(onHoldStop)
    val currentOnEmergencyStop by rememberUpdatedState(onEmergencyStop)

    val outerRingBorder = when {
        !isConnected -> StopRedInk.copy(alpha = 0.55f)
        isWeakSignal -> StatusWarning.copy(alpha = 0.60f)
        else -> HairlineBorder
    }

    DisposableEffect(Unit) {
        onDispose {
            if (pressedDirection != null) {
                pressedDirection = null
                currentOnHoldStop()
            }
        }
    }

    Box(
        modifier = Modifier
            .size(padSize)
            .clip(CircleShape)
            .background(BgRecessed)
            .border(1.dp, outerRingBorder, CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val outerR = size.width * 0.48f
                    val innerGapR = size.width * 0.205f

                    val dx = down.position.x - cx
                    val dy = down.position.y - cy
                    val r = hypot(dx, dy)

                    if (r <= innerGapR) {
                        down.consume()
                        isStopPressed = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnEmergencyStop()
                        try {
                            waitForUpOrCancellation()
                        } finally {
                            isStopPressed = false
                        }
                    } else if (r <= outerR * 1.08f) {
                        down.consume()
                        val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                        val dir = when {
                            angleDeg >= -135f && angleDeg < -45f -> MoveDirection.FORWARD
                            angleDeg >= -45f && angleDeg < 45f -> MoveDirection.RIGHT
                            angleDeg >= 45f && angleDeg < 135f -> MoveDirection.BACKWARD
                            else -> MoveDirection.LEFT
                        }
                        pressedDirection = dir
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnHoldStart(dir)
                        try {
                            waitForUpOrCancellation()
                        } finally {
                            if (pressedDirection != null) {
                                pressedDirection = null
                                currentOnHoldStop()
                            }
                        }
                    }
                }
            }
            .drawWithCache {
                val w = size.width
                val cx = w / 2f
                val cy = size.height / 2f
                val outerR = w * 0.475f
                val innerGapR = w * 0.225f
                val stopR = w * 0.19f
                val strokeStyle = Stroke(width = 1.dp.toPx(), join = StrokeJoin.Round)
                val chevStroke = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                val stopRingStroke = Stroke(width = 1.dp.toPx())
                val center = Offset(cx, cy)

                val outerRect = Rect(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
                val innerRect = Rect(cx - innerGapR, cy - innerGapR, cx + innerGapR, cy + innerGapR)

                val specs = listOf(
                    Triple(MoveDirection.FORWARD, -131f, 0f),
                    Triple(MoveDirection.RIGHT, -41f, 90f),
                    Triple(MoveDirection.BACKWARD, 49f, 180f),
                    Triple(MoveDirection.LEFT, 139f, -90f)
                )

                val cachedSectors = specs.map { (dir, startDeg, chevRot) ->
                    val sectorPath = Path().apply {
                        arcTo(outerRect, startDeg, 82f, true)
                        arcTo(innerRect, startDeg + 82f, -82f, false)
                        close()
                    }
                    val midDeg = startDeg + 41f
                    val midRad = midDeg * (PI / 180.0)
                    val midR = (outerR + innerGapR) * 0.50f
                    val iconCx = cx + (midR * cos(midRad)).toFloat()
                    val iconCy = cy + (midR * sin(midRad)).toFloat()
                    val chevSize = w * 0.068f
                    val chevPath = Path().apply {
                        moveTo(iconCx - chevSize, iconCy + chevSize * 0.45f)
                        lineTo(iconCx, iconCy - chevSize * 0.55f)
                        lineTo(iconCx + chevSize, iconCy + chevSize * 0.45f)
                    }
                    CachedSector(dir, sectorPath, chevPath, Offset(iconCx, iconCy), chevRot)
                }

                val stopBorderColor = Color.White.copy(alpha = 0.25f)

                onDrawBehind {
                    for (item in cachedSectors) {
                        val active = pressedDirection == item.direction
                        drawPath(
                            path = item.sectorPath,
                            color = if (active) AccentPrimary else SurfaceElevated
                        )
                        drawPath(
                            path = item.sectorPath,
                            color = if (active) AccentPrimary else HairlineBorder,
                            style = strokeStyle
                        )
                        rotate(degrees = item.chevronRotation, pivot = item.pivot) {
                            val chevronColor = when {
                                active -> AccentOnPrimary
                                !isConnected -> TextPrimary.copy(alpha = 0.45f)
                                else -> TextPrimary
                            }
                            drawPath(
                                path = item.chevronPath,
                                color = chevronColor,
                                style = chevStroke
                            )
                        }
                    }

                    drawCircle(
                        color = if (isStopPressed) StopRedPressed else StopRed,
                        radius = stopR,
                        center = center
                    )
                    drawCircle(
                        color = stopBorderColor,
                        radius = stopR,
                        center = center,
                        style = stopRingStroke
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            StopOctagonIcon(color = Color.White, size = 16.dp)
            Text(
                text = "Stop",
                style = TelemetryLabelStyle,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun VerticalThrottleFader(
    localSpeed: Float,
    onLocalDragStart: () -> Unit,
    onLocalSpeedUpdate: (Float) -> Unit,
    onThrottledViewModelSync: (Float) -> Unit,
    onDragFinish: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnDragStart by rememberUpdatedState(onLocalDragStart)
    val currentOnLocalUpdate by rememberUpdatedState(onLocalSpeedUpdate)
    val currentOnSync by rememberUpdatedState(onThrottledViewModelSync)
    val currentOnFinish by rememberUpdatedState(onDragFinish)

    val fraction = ((localSpeed - 100f) / 155f).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val pad = 12.dp.toPx()
                    val usableH = (size.height - pad * 2f).coerceAtLeast(1f)

                    fun computePwm(y: Float): Float {
                        val frac = (1f - ((y - pad) / usableH)).coerceIn(0f, 1f)
                        return 100f + frac * 155f
                    }

                    currentOnDragStart()
                    var latest = computePwm(down.position.y)
                    currentOnLocalUpdate(latest)
                    var lastSyncMs = System.currentTimeMillis()
                    currentOnSync(latest)

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                        if (change == null || !change.pressed) {
                            currentOnFinish(latest)
                            break
                        }
                        change.consume()
                        latest = computePwm(change.position.y)
                        currentOnLocalUpdate(latest)
                        val now = System.currentTimeMillis()
                        if (now - lastSyncMs >= 75L) {
                            lastSyncMs = now
                            currentOnSync(latest)
                        }
                    }
                }
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                val cx = w / 2f
                val pad = 12.dp.toPx()
                val trackH = (h - pad * 2f).coerceAtLeast(1f)
                val trackW = 8.dp.toPx()
                val trackRadius = CornerRadius(trackW / 2f, trackW / 2f)
                val trackStroke = Stroke(width = 1.dp.toPx())
                val tickStrokePx = 1.dp.toPx()
                val capW = 36.dp.toPx()
                val capH = 16.dp.toPx()
                val capRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                val capStroke = Stroke(width = 1.dp.toPx())
                val notchStrokePx = 1.5.dp.toPx()
                val trackTopLeft = Offset(cx - trackW / 2f, pad)
                val trackSize = Size(trackW, trackH)
                val tickLeftX1 = cx - 20.dp.toPx()
                val tickLeftX2 = cx - 10.dp.toPx()
                val tickRightX1 = cx + 10.dp.toPx()
                val tickRightX2 = cx + 20.dp.toPx()
                val minorLeftX1 = cx - 16.dp.toPx()
                val minorRightX2 = cx + 16.dp.toPx()

                onDrawBehind {
                    for (i in 0..8) {
                        val isMajor = i % 2 == 0
                        val ty = pad + (trackH / 8f) * i
                        val tickColor = if (isMajor) HairlineStrong else HairlineBorder
                        val lx1 = if (isMajor) tickLeftX1 else minorLeftX1
                        val rx2 = if (isMajor) tickRightX2 else minorRightX2
                        drawLine(tickColor, Offset(lx1, ty), Offset(tickLeftX2, ty), tickStrokePx)
                        drawLine(tickColor, Offset(tickRightX1, ty), Offset(rx2, ty), tickStrokePx)
                    }

                    drawRoundRect(BgRecessed, trackTopLeft, trackSize, trackRadius)
                    drawRoundRect(HairlineBorder, trackTopLeft, trackSize, trackRadius, style = trackStroke)

                    val thumbY = pad + trackH * (1f - fraction)
                    val fillH = (pad + trackH) - thumbY
                    if (fillH > 0f) {
                        drawRoundRect(
                            color = AccentInk,
                            topLeft = Offset(cx - trackW / 2f, thumbY),
                            size = Size(trackW, fillH),
                            cornerRadius = trackRadius
                        )
                    }

                    val capTopLeft = Offset(cx - capW / 2f, thumbY - capH / 2f)
                    val capSize = Size(capW, capH)
                    drawRoundRect(SurfaceElevated, capTopLeft, capSize, capRadius)
                    drawRoundRect(HairlineStrong, capTopLeft, capSize, capRadius, style = capStroke)
                    drawLine(
                        color = AccentInk,
                        start = Offset(cx - capW * 0.25f, thumbY),
                        end = Offset(cx + capW * 0.25f, thumbY),
                        strokeWidth = notchStrokePx,
                        cap = StrokeCap.Round
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) { }
}
