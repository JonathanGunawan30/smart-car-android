package com.jonathangunawan.smartcar.ui

import android.Manifest
import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotMode
import com.jonathangunawan.smartcar.ui.components.DriveControlCard
import com.jonathangunawan.smartcar.ui.components.ModeSelector
import com.jonathangunawan.smartcar.ui.components.SettingsSheetContent
import com.jonathangunawan.smartcar.ui.components.TelemetryCard
import com.jonathangunawan.smartcar.ui.components.TopStatusBar
import com.jonathangunawan.smartcar.ui.components.VoiceAiCard
import com.jonathangunawan.smartcar.ui.state.SmartCarUiState
import com.jonathangunawan.smartcar.ui.theme.BgCanvas
import com.jonathangunawan.smartcar.ui.theme.SmartCarTheme
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.TextPrimary

@Composable
fun SmartCarRoute(
    modifier: Modifier = Modifier,
    viewModel: SmartCarViewModel = viewModel(factory = SmartCarViewModel.Factory)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onAudioPermissionResult(granted)
    }

    LaunchedEffect(uiState.requestAudioPermission) {
        if (uiState.requestAudioPermission) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    SmartCarScreen(
        uiState = uiState,
        modifier = modifier,
        onOpenSettings = viewModel::onOpenSettings,
        onCloseSettings = viewModel::onCloseSettings,
        onSaveSettings = viewModel::onSaveSettings,
        onSelectRobotMode = { mode ->
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.onSelectRobotMode(mode)
        },
        onSelectAiMode = { mode ->
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.onSelectAiMode(mode)
        },
        onToggleListen = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            viewModel.onMicToggleClick()
        },
        onCommandTextChange = viewModel::onCommandTextChange,
        onSendCommand = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.onSubmitTypedCommand()
        },
        onHoldStart = viewModel::onManualHoldStart,
        onHoldStop = viewModel::onManualHoldStop,
        onEmergencyStop = viewModel::onEmergencyStop,
        onSpeedChange = viewModel::onSpeedSliderChange,
        onSpeedChangeFinished = viewModel::onSpeedSliderFinished,
        onLampToggle = { on ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            viewModel.onToggleLamp(on)
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartCarScreen(
    uiState: SmartCarUiState,
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit = {},
    onCloseSettings: () -> Unit = {},
    onSaveSettings: (com.jonathangunawan.smartcar.domain.model.AppSettings) -> Unit = {},
    onSelectRobotMode: (RobotMode) -> Unit = {},
    onSelectAiMode: (com.jonathangunawan.smartcar.domain.model.AiEngineMode) -> Unit = {},
    onToggleListen: () -> Unit = {},
    onCommandTextChange: (String) -> Unit = {},
    onSendCommand: () -> Unit = {},
    onHoldStart: (MoveDirection) -> Unit = {},
    onHoldStop: () -> Unit = {},
    onEmergencyStop: () -> Unit = {},
    onSpeedChange: (Float) -> Unit = {},
    onSpeedChangeFinished: () -> Unit = {},
    onLampToggle: (Boolean) -> Unit = {}
) {
    val configuration = LocalConfiguration.current
    val containerSize = LocalWindowInfo.current.containerSize
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
        containerSize.width > containerSize.height

    if (isLandscape) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .background(BgCanvas)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1.05f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TopStatusBar(
                    isConnected = uiState.telemetry.isConnected,
                    wemosUrl = uiState.settings.wemosUrl,
                    wemosIp = uiState.telemetry.wemosIp,
                    wifiMode = uiState.telemetry.wifiMode,
                    signal = uiState.telemetry.signal,
                    onOpenSettings = onOpenSettings
                )

                TelemetryCard(telemetry = uiState.telemetry)

                ModeSelector(
                    selectedMode = uiState.telemetry.robotMode,
                    onSelectMode = onSelectRobotMode
                )

                VoiceAiCard(
                    aiMode = uiState.aiMode,
                    activeAiSource = uiState.activeAiSource,
                    fallbackReason = uiState.fallbackReason,
                    botName = uiState.settings.botName,
                    requireWakeWord = uiState.settings.requireWakeWord,
                    isProcessing = uiState.isProcessingCommand,
                    isListening = uiState.isListening,
                    partialTranscript = uiState.partialTranscript,
                    commandText = uiState.commandText,
                    lastResponse = uiState.lastResponse,
                    onSelectAiMode = onSelectAiMode,
                    onToggleListen = onToggleListen,
                    onCommandTextChange = onCommandTextChange,
                    onSend = onSendCommand
                )
            }

            Column(
                modifier = Modifier
                    .weight(0.95f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center
            ) {
                DriveControlCard(
                    speed = uiState.speedSliderValue,
                    onSpeedChange = onSpeedChange,
                    onSpeedChangeFinished = onSpeedChangeFinished,
                    lampOn = uiState.telemetry.lampOn,
                    onLampToggle = onLampToggle,
                    activeDriveLabel = uiState.activeDriveLabel,
                    onHoldStart = onHoldStart,
                    onHoldStop = onHoldStop,
                    onEmergencyStop = onEmergencyStop,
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
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            TopStatusBar(
                isConnected = uiState.telemetry.isConnected,
                wemosUrl = uiState.settings.wemosUrl,
                wemosIp = uiState.telemetry.wemosIp,
                wifiMode = uiState.telemetry.wifiMode,
                signal = uiState.telemetry.signal,
                onOpenSettings = onOpenSettings
            )

            TelemetryCard(telemetry = uiState.telemetry)

            ModeSelector(
                selectedMode = uiState.telemetry.robotMode,
                onSelectMode = onSelectRobotMode
            )

            DriveControlCard(
                speed = uiState.speedSliderValue,
                onSpeedChange = onSpeedChange,
                onSpeedChangeFinished = onSpeedChangeFinished,
                lampOn = uiState.telemetry.lampOn,
                onLampToggle = onLampToggle,
                activeDriveLabel = uiState.activeDriveLabel,
                onHoldStart = onHoldStart,
                onHoldStop = onHoldStop,
                onEmergencyStop = onEmergencyStop
            )

            VoiceAiCard(
                aiMode = uiState.aiMode,
                activeAiSource = uiState.activeAiSource,
                fallbackReason = uiState.fallbackReason,
                botName = uiState.settings.botName,
                requireWakeWord = uiState.settings.requireWakeWord,
                isProcessing = uiState.isProcessingCommand,
                isListening = uiState.isListening,
                partialTranscript = uiState.partialTranscript,
                commandText = uiState.commandText,
                lastResponse = uiState.lastResponse,
                onSelectAiMode = onSelectAiMode,
                onToggleListen = onToggleListen,
                onCommandTextChange = onCommandTextChange,
                onSend = onSendCommand
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (uiState.showSettings) {
        ModalBottomSheet(
            onDismissRequest = onCloseSettings,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = SurfaceCard,
            contentColor = TextPrimary
        ) {
            SettingsSheetContent(
                currentSettings = uiState.settings,
                onSave = onSaveSettings
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0F0F11)
@Composable
private fun SmartCarScreenPreview() {
    SmartCarTheme {
        SmartCarScreen(uiState = SmartCarUiState())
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
        SmartCarScreen(uiState = SmartCarUiState())
    }
}
