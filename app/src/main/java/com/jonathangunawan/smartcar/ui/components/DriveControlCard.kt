package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.ui.theme.AccentPrimary
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.StopRed
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.SurfaceElevated
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun DriveControlCard(
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    onSpeedChangeFinished: () -> Unit,
    lampOn: Boolean,
    onLampToggle: (Boolean) -> Unit,
    activeDriveLabel: String,
    onHoldStart: (MoveDirection) -> Unit,
    onHoldStop: () -> Unit,
    onEmergencyStop: () -> Unit,
    compact: Boolean = false
) {
    val dpadButtonSize = if (compact) 62.dp else 72.dp
    val dpadSpacing = if (compact) 8.dp else 10.dp

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(if (compact) 14.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Kontrol Manual",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = activeDriveLabel,
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(dpadSpacing)
            ) {
                DPadButton(
                    arrowAngle = 0f,
                    buttonSize = dpadButtonSize,
                    onHoldStart = { onHoldStart(MoveDirection.FORWARD) },
                    onHoldStop = onHoldStop
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(dpadSpacing),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DPadButton(
                        arrowAngle = -90f,
                        buttonSize = dpadButtonSize,
                        onHoldStart = { onHoldStart(MoveDirection.LEFT) },
                        onHoldStop = onHoldStop
                    )

                    StopButton(
                        buttonSize = dpadButtonSize,
                        onClick = onEmergencyStop
                    )

                    DPadButton(
                        arrowAngle = 90f,
                        buttonSize = dpadButtonSize,
                        onHoldStart = { onHoldStart(MoveDirection.RIGHT) },
                        onHoldStop = onHoldStop
                    )
                }

                DPadButton(
                    arrowAngle = 180f,
                    buttonSize = dpadButtonSize,
                    onHoldStart = { onHoldStart(MoveDirection.BACKWARD) },
                    onHoldStop = onHoldStop
                )
            }

            HorizontalDivider(thickness = 1.dp, color = HairlineBorder)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Kecepatan",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "${speed.roundToInt()} / 255",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Slider(
                    value = speed.coerceIn(100f, 255f),
                    onValueChange = onSpeedChange,
                    onValueChangeFinished = onSpeedChangeFinished,
                    valueRange = 100f..255f,
                    colors = SliderDefaults.colors(
                        thumbColor = AccentPrimary,
                        activeTrackColor = AccentPrimary,
                        inactiveTrackColor = SurfaceElevated
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Lampu Depan",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    Switch(
                        checked = lampOn,
                        onCheckedChange = onLampToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextPrimary,
                            checkedTrackColor = AccentPrimary,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = SurfaceElevated,
                            uncheckedBorderColor = HairlineBorder
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun DPadButton(
    arrowAngle: Float,
    buttonSize: Dp = 72.dp,
    onHoldStart: () -> Unit,
    onHoldStop: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var isPressed by remember { mutableStateOf(false) }
    val currentOnHoldStart by rememberUpdatedState(onHoldStart)
    val currentOnHoldStop by rememberUpdatedState(onHoldStop)

    DisposableEffect(Unit) {
        onDispose {
            if (isPressed) {
                isPressed = false
                currentOnHoldStop()
            }
        }
    }

    // Menggunakan pointerInput langsung (tanpa Surface onClick) agar bebas tap-timeout 100ms dari verticalScroll
    Surface(
        color = if (isPressed) AccentPrimary else SurfaceElevated,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (isPressed) AccentPrimary else HairlineBorder),
        modifier = Modifier
            .size(buttonSize)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    isPressed = true
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentOnHoldStart()
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        if (isPressed) {
                            isPressed = false
                            currentOnHoldStop()
                        }
                    }
                }
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            ArrowTriangleIcon(
                color = TextPrimary,
                angleDegrees = arrowAngle,
                size = 20.dp
            )
        }
    }
}

@Composable
private fun StopButton(
    buttonSize: Dp = 72.dp,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        },
        interactionSource = interactionSource,
        color = if (isPressed) Color(0xFFB91C1C) else StopRed,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.size(buttonSize)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = "STOP",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )
        }
    }
}
