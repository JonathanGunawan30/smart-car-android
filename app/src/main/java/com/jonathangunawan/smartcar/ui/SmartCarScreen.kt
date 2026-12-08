package com.jonathangunawan.smartcar.ui

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.ui.theme.AccentPrimary
import com.jonathangunawan.smartcar.ui.theme.BgCanvas
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.SmartCarTheme
import com.jonathangunawan.smartcar.ui.theme.StatusConnected
import com.jonathangunawan.smartcar.ui.theme.StopRed
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.SurfaceElevated
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary
import kotlin.math.roundToInt

enum class AiEngineMode(val label: String) {
    AUTO("Auto"),
    LLM("LLM"),
    ML("ML Offline")
}

enum class RobotMode(val id: Int, val label: String) {
    MANUAL(0, "Manual"),
    AVOID(1, "Avoid"),
    FOLLOW(2, "Follow")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartCarScreen(modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
        configuration.screenWidthDp > configuration.screenHeightDp

    // UI-only preview states (belum terhubung ke Wemos / Internet)
    var isConnectedPreview by remember { mutableStateOf(false) }
    var distanceCm by remember { mutableIntStateOf(34) }
    var robotMode by remember { mutableStateOf(RobotMode.MANUAL) }
    var lampOn by remember { mutableStateOf(false) }
    var carSpeed by remember { mutableFloatStateOf(220f) }

    var aiMode by remember { mutableStateOf(AiEngineMode.AUTO) }
    var isListening by remember { mutableStateOf(false) }
    var commandText by remember { mutableStateOf("") }
    var lastResponse by remember { mutableStateOf("Tap mic atau ketik perintah...") }
    var activeDriveLabel by remember { mutableStateOf("Idle") }

    // Settings Bottom Sheet states
    var showSettings by remember { mutableStateOf(false) }
    var wemosUrl by remember { mutableStateOf("http://192.168.4.1") }
    var botName by remember { mutableStateOf("smart car") }
    var routerUrl by remember { mutableStateOf("https://your-9router-tunnel.trycloudflare.com") }
    var routerModel by remember { mutableStateOf("auto-combo") }
    var routerKey by remember { mutableStateOf("") }

    fun submitCommand(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        lastResponse = "${aiMode.label}: \"$trimmed\""
        commandText = ""
    }

    if (isLandscape) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .background(BgCanvas)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Kolom Kiri: Status, Telemetry, Mode, Voice & AI
            Column(
                modifier = Modifier
                    .weight(1.05f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TopAppBarRow(
                    isConnected = isConnectedPreview,
                    wemosUrl = wemosUrl,
                    onToggleConnectionPreview = {
                        isConnectedPreview = !isConnectedPreview
                        distanceCm = if (isConnectedPreview) 28 else 34
                    },
                    onOpenSettings = { showSettings = true }
                )

                TelemetrySummaryBar(
                    distanceCm = distanceCm,
                    robotMode = robotMode,
                    lampOn = lampOn
                )

                SegmentedRobotMode(
                    selectedMode = robotMode,
                    onSelectMode = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        robotMode = it
                        activeDriveLabel = if (it == RobotMode.MANUAL) "Idle" else "${it.label} Active"
                    }
                )

                VoiceCommandSection(
                    aiMode = aiMode,
                    onSelectAiMode = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        aiMode = it
                    },
                    isListening = isListening,
                    onToggleListen = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        isListening = !isListening
                        lastResponse = if (isListening) {
                            "Mendengarkan \"$botName\"..."
                        } else {
                            "Mic dijeda"
                        }
                    },
                    commandText = commandText,
                    onCommandTextChange = { commandText = it },
                    onSend = { submitCommand(commandText) },
                    lastResponse = lastResponse
                )
            }

            // Kolom Kanan: Kontrol Manual (D-Pad, Speed, Headlight)
            Column(
                modifier = Modifier
                    .weight(0.95f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center
            ) {
                DriveControlSection(
                    speed = carSpeed,
                    onSpeedChange = { carSpeed = it },
                    lampOn = lampOn,
                    onLampToggle = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        lampOn = it
                    },
                    activeDriveLabel = activeDriveLabel,
                    onDriveStateChange = { activeDriveLabel = it },
                    compact = true
                )
            }
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(BgCanvas)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            TopAppBarRow(
                isConnected = isConnectedPreview,
                wemosUrl = wemosUrl,
                onToggleConnectionPreview = {
                    isConnectedPreview = !isConnectedPreview
                    distanceCm = if (isConnectedPreview) 28 else 34
                },
                onOpenSettings = { showSettings = true }
            )

            TelemetrySummaryBar(
                distanceCm = distanceCm,
                robotMode = robotMode,
                lampOn = lampOn
            )

            SegmentedRobotMode(
                selectedMode = robotMode,
                onSelectMode = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    robotMode = it
                    activeDriveLabel = if (it == RobotMode.MANUAL) "Idle" else "${it.label} Active"
                }
            )

            DriveControlSection(
                speed = carSpeed,
                onSpeedChange = { carSpeed = it },
                lampOn = lampOn,
                onLampToggle = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    lampOn = it
                },
                activeDriveLabel = activeDriveLabel,
                onDriveStateChange = { activeDriveLabel = it }
            )

            VoiceCommandSection(
                aiMode = aiMode,
                onSelectAiMode = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    aiMode = it
                },
                isListening = isListening,
                onToggleListen = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    isListening = !isListening
                    lastResponse = if (isListening) {
                        "Mendengarkan \"$botName\"..."
                    } else {
                        "Mic dijeda"
                    }
                },
                commandText = commandText,
                onCommandTextChange = { commandText = it },
                onSend = { submitCommand(commandText) },
                lastResponse = lastResponse
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showSettings) {
        ModalBottomSheet(
            onDismissRequest = { showSettings = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = SurfaceCard,
            contentColor = TextPrimary
        ) {
            SettingsSheetContent(
                wemosUrl = wemosUrl,
                onWemosUrlChange = { wemosUrl = it },
                botName = botName,
                onBotNameChange = { botName = it },
                routerUrl = routerUrl,
                onRouterUrlChange = { routerUrl = it },
                routerModel = routerModel,
                onRouterModelChange = { routerModel = it },
                routerKey = routerKey,
                onRouterKeyChange = { routerKey = it },
                onClose = { showSettings = false }
            )
        }
    }
}

@Composable
private fun TopAppBarRow(
    isConnected: Boolean,
    wemosUrl: String,
    onToggleConnectionPreview: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text(
                text = "Smart Car",
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.3).sp
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onToggleConnectionPreview() }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isConnected) StatusConnected else TextMuted)
                )
                Text(
                    text = if (isConnected) wemosUrl.removePrefix("http://") else "Offline preview",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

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

@Composable
private fun TelemetrySummaryBar(
    distanceCm: Int,
    robotMode: RobotMode,
    lampOn: Boolean
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TelemetryItem(
                label = "Jarak",
                value = "$distanceCm cm",
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(
                modifier = Modifier.height(28.dp),
                thickness = 1.dp,
                color = HairlineBorder
            )
            TelemetryItem(
                label = "Mode",
                value = robotMode.label,
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(
                modifier = Modifier.height(28.dp),
                thickness = 1.dp,
                color = HairlineBorder
            )
            TelemetryItem(
                label = "Lampu",
                value = if (lampOn) "On" else "Off",
                modifier = Modifier.weight(1f)
            )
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

@Composable
private fun SegmentedRobotMode(
    selectedMode: RobotMode,
    onSelectMode: (RobotMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceCard)
            .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        RobotMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            Surface(
                onClick = { onSelectMode(mode) },
                color = if (selected) AccentPrimary else Color.Transparent,
                shape = RoundedCornerShape(9.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = mode.label,
                    color = if (selected) TextPrimary else TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun DriveControlSection(
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    lampOn: Boolean,
    onLampToggle: (Boolean) -> Unit,
    activeDriveLabel: String,
    onDriveStateChange: (String) -> Unit,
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

            // D-Pad 3x3
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(dpadSpacing)
            ) {
                DPadButton(
                    arrowAngle = 0f,
                    buttonSize = dpadButtonSize,
                    onHoldChange = { held -> onDriveStateChange(if (held) "Maju" else "Idle") }
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(dpadSpacing),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DPadButton(
                        arrowAngle = -90f,
                        buttonSize = dpadButtonSize,
                        onHoldChange = { held -> onDriveStateChange(if (held) "Kiri" else "Idle") }
                    )

                    StopButton(
                        buttonSize = dpadButtonSize,
                        onClick = { onDriveStateChange("Stopped") }
                    )

                    DPadButton(
                        arrowAngle = 90f,
                        buttonSize = dpadButtonSize,
                        onHoldChange = { held -> onDriveStateChange(if (held) "Kanan" else "Idle") }
                    )
                }

                DPadButton(
                    arrowAngle = 180f,
                    buttonSize = dpadButtonSize,
                    onHoldChange = { held -> onDriveStateChange(if (held) "Mundur" else "Idle") }
                )
            }

            HorizontalDivider(thickness = 1.dp, color = HairlineBorder)

            // Speed & Headlight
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
                    value = speed,
                    onValueChange = onSpeedChange,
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
    onHoldChange: (Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    LaunchedEffect(isPressed) {
        if (isPressed) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onHoldChange(isPressed)
    }

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        label = "dpadScale"
    )
    val bgColor by animateColorAsState(
        targetValue = if (isPressed) AccentPrimary else SurfaceElevated,
        label = "dpadBg"
    )

    Surface(
        onClick = {},
        interactionSource = interactionSource,
        color = bgColor,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (isPressed) AccentPrimary else HairlineBorder),
        modifier = Modifier
            .size(buttonSize)
            .scale(scale)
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
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        label = "stopScale"
    )

    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        },
        interactionSource = interactionSource,
        color = StopRed,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .size(buttonSize)
            .scale(scale)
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

@Composable
private fun VoiceCommandSection(
    aiMode: AiEngineMode,
    onSelectAiMode: (AiEngineMode) -> Unit,
    isListening: Boolean,
    onToggleListen: () -> Unit,
    commandText: String,
    onCommandTextChange: (String) -> Unit,
    onSend: () -> Unit,
    lastResponse: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Voice & AI",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )

                // Compact AI Engine Pills
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AiEngineMode.entries.forEach { mode ->
                        val selected = mode == aiMode
                        Surface(
                            onClick = { onSelectAiMode(mode) },
                            color = if (selected) AccentPrimary else SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) AccentPrimary else HairlineBorder
                            )
                        ) {
                            Text(
                                text = mode.label,
                                color = if (selected) TextPrimary else TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onToggleListen,
                    color = if (isListening) StopRed else AccentPrimary,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(50.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        MicIcon(color = Color.White, size = 20.dp)
                    }
                }

                OutlinedTextField(
                    value = commandText,
                    onValueChange = onCommandTextChange,
                    placeholder = {
                        Text(
                            text = "Perintah suara atau teks...",
                            color = TextMuted,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentPrimary,
                        unfocusedBorderColor = HairlineBorder,
                        focusedContainerColor = BgCanvas,
                        unfocusedContainerColor = BgCanvas,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    onClick = onSend,
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.size(50.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        SendIcon(color = TextPrimary, size = 18.dp)
                    }
                }
            }

            Text(
                text = lastResponse,
                color = TextSecondary,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingsSheetContent(
    wemosUrl: String,
    onWemosUrlChange: (String) -> Unit,
    botName: String,
    onBotNameChange: (String) -> Unit,
    routerUrl: String,
    onRouterUrlChange: (String) -> Unit,
    routerModel: String,
    onRouterModelChange: (String) -> Unit,
    routerKey: String,
    onRouterKeyChange: (String) -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Pengaturan",
            color = TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "Konfigurasi alamat Wemos dan 9Router LLM.",
            color = TextSecondary,
            fontSize = 12.sp
        )

        ConfigTextField(label = "Alamat Wemos", value = wemosUrl, onValueChange = onWemosUrlChange)
        ConfigTextField(label = "Wake Word / Nama Bot", value = botName, onValueChange = onBotNameChange)
        ConfigTextField(label = "9Router URL", value = routerUrl, onValueChange = onRouterUrlChange)
        ConfigTextField(label = "Model / Combo", value = routerModel, onValueChange = onRouterModelChange)
        ConfigTextField(
            label = "API Key",
            value = routerKey,
            onValueChange = onRouterKeyChange,
            isPassword = true
        )

        Spacer(modifier = Modifier.height(4.dp))
        Button(
            onClick = onClose,
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentPrimary,
                contentColor = TextPrimary
            ),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = "Selesai", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ConfigTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    isPassword: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 12.sp) },
        singleLine = true,
        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AccentPrimary,
            unfocusedBorderColor = HairlineBorder,
            focusedLabelColor = AccentPrimary,
            unfocusedLabelColor = TextSecondary,
            focusedContainerColor = BgCanvas,
            unfocusedContainerColor = BgCanvas,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

// ================= MINIMAL VECTOR ICONS =================

@Composable
private fun ArrowTriangleIcon(color: Color, angleDegrees: Float, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            when (angleDegrees) {
                0f -> {
                    moveTo(w * 0.5f, h * 0.18f)
                    lineTo(w * 0.84f, h * 0.78f)
                    lineTo(w * 0.16f, h * 0.78f)
                }
                180f -> {
                    moveTo(w * 0.5f, h * 0.82f)
                    lineTo(w * 0.84f, h * 0.22f)
                    lineTo(w * 0.16f, h * 0.22f)
                }
                -90f -> {
                    moveTo(w * 0.18f, h * 0.5f)
                    lineTo(w * 0.78f, h * 0.16f)
                    lineTo(w * 0.78f, h * 0.84f)
                }
                else -> {
                    moveTo(w * 0.82f, h * 0.5f)
                    lineTo(w * 0.22f, h * 0.16f)
                    lineTo(w * 0.22f, h * 0.84f)
                }
            }
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
private fun MicIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.1f

        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.34f, h * 0.08f),
            size = Size(w * 0.32f, h * 0.5f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f)
        )
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.2f, h * 0.26f),
            size = Size(w * 0.6f, h * 0.46f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawLine(
            color = color,
            start = Offset(w * 0.5f, h * 0.72f),
            end = Offset(w * 0.5f, h * 0.9f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(w * 0.32f, h * 0.9f),
            end = Offset(w * 0.68f, h * 0.9f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun SendIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.14f, h * 0.16f)
            lineTo(w * 0.88f, h * 0.5f)
            lineTo(w * 0.14f, h * 0.84f)
            lineTo(w * 0.28f, h * 0.5f)
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
private fun GearIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val center = Offset(w / 2f, h / 2f)
        val stroke = w * 0.12f

        drawCircle(
            color = color,
            radius = w * 0.22f,
            center = center,
            style = Stroke(width = stroke)
        )
        drawCircle(
            color = color,
            radius = w * 0.38f,
            center = center,
            style = Stroke(
                width = stroke * 0.9f,
                join = StrokeJoin.Round,
                pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(w * 0.16f, w * 0.14f),
                    0f
                )
            )
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0F0F11)
@Composable
private fun SmartCarScreenPreview() {
    SmartCarTheme {
        SmartCarScreen()
    }
}

@Preview(
    showBackground = true,
    backgroundColor = 0xFF0F0F11,
    widthDp = 840,
    heightDp = 390
)
@Composable
private fun SmartCarLandscapePreview() {
    SmartCarTheme {
        SmartCarScreen()
    }
}
