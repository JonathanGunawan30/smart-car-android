package com.jonathangunawan.smartcar.ui

import android.Manifest
import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jonathangunawan.smartcar.domain.model.AiEngineMode
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotMode
import com.jonathangunawan.smartcar.domain.model.SignalQuality
import com.jonathangunawan.smartcar.ui.components.CockpitHudSection
import com.jonathangunawan.smartcar.ui.components.ConnectionAlertStrip
import com.jonathangunawan.smartcar.ui.components.DriveControlDeck
import com.jonathangunawan.smartcar.ui.components.SettingsSheetContent
import com.jonathangunawan.smartcar.ui.components.TopStatusBar
import com.jonathangunawan.smartcar.ui.components.VoiceAiDock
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

    LaunchedEffect(uiState.rangeAlertTick) {
        if (uiState.rangeAlertTick > 0) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    SmartCarScreen(
        uiState = uiState,
        modifier = modifier,
        onOpenSettings = viewModel::onOpenSettings,
        onCloseSettings = viewModel::onCloseSettings,
        onRetryConnection = viewModel::onRetryConnection,
        onUpdateSettingsLive = viewModel::onUpdateSettingsLive,
        onSendTestWhatsApp = viewModel::onSendTestWhatsAppAlert,
        onRetryOutboxAlerts = viewModel::onRetryOutboxAlerts,
        onClearSentOutbox = viewModel::onClearSentOutboxAlerts,
        onClearAllOutbox = viewModel::onClearAllOutboxAlerts,
        onSendTestDatadog = viewModel::onSendTestDatadogLog,
        onFlushDatadog = viewModel::onFlushDatadogLogs,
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
        onSelectSpeedPreset = { pwm ->
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.onSpeedSliderChange(pwm.toFloat())
            viewModel.onSpeedSliderFinished()
        },
        onLampToggle = { on ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            viewModel.onToggleLamp(on)
        },
        onAutoDimToggle = { on ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            viewModel.onToggleAutoDim(on)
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
    onRetryConnection: () -> Unit = {},
    onUpdateSettingsLive: (AppSettings) -> Unit = {},
    onSendTestWhatsApp: (AppSettings) -> Unit = {},
    onRetryOutboxAlerts: () -> Unit = {},
    onClearSentOutbox: () -> Unit = {},
    onClearAllOutbox: () -> Unit = {},
    onSendTestDatadog: (AppSettings) -> Unit = {},
    onFlushDatadog: () -> Unit = {},
    onSaveSettings: (AppSettings) -> Unit = {},
    onSelectRobotMode: (RobotMode) -> Unit = {},
    onSelectAiMode: (AiEngineMode) -> Unit = {},
    onToggleListen: () -> Unit = {},
    onCommandTextChange: (String) -> Unit = {},
    onSendCommand: () -> Unit = {},
    onHoldStart: (MoveDirection) -> Unit = {},
    onHoldStop: () -> Unit = {},
    onEmergencyStop: () -> Unit = {},
    onSpeedChange: (Float) -> Unit = {},
    onSpeedChangeFinished: () -> Unit = {},
    onSelectSpeedPreset: (Int) -> Unit = {},
    onLampToggle: (Boolean) -> Unit = {},
    onAutoDimToggle: (Boolean) -> Unit = {}
) {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val containerSize = LocalWindowInfo.current.containerSize
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
        containerSize.width > containerSize.height
    val containerHeightDp = with(density) { containerSize.height.toDp() }

    if (isLandscape) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .background(BgCanvas)
                .padding(horizontal = 16.dp, vertical = 12.dp),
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
                    transportMode = uiState.telemetry.transportMode,
                    signal = uiState.telemetry.signal,
                    outboxActiveCount = uiState.outboxStats.activeQueueCount,
                    onOpenSettings = onOpenSettings
                )

                ConnectionAlertStrip(
                    isConnected = uiState.telemetry.isConnected,
                    hasConnectedOnce = uiState.hasConnectedOnce,
                    signal = uiState.telemetry.signal,
                    onRetryConnection = onRetryConnection
                )

                CockpitHudSection(
                    telemetry = uiState.telemetry,
                    onSelectMode = onSelectRobotMode,
                    onToggleLamp = onLampToggle,
                    onToggleAutoDim = onAutoDimToggle,
                    compact = true
                )

                VoiceAiDock(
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
                    onSend = onSendCommand,
                    compact = true
                )
            }

            Column(
                modifier = Modifier
                    .weight(0.95f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.Center
            ) {
                DriveControlDeck(
                    speed = uiState.speedSliderValue,
                    slowPwm = uiState.settings.slowPwm,
                    mediumPwm = uiState.settings.mediumPwm,
                    fastPwm = uiState.settings.fastPwm,
                    swapControlSides = uiState.settings.swapControlSides,
                    isConnected = uiState.telemetry.isConnected,
                    isWeakSignal = uiState.telemetry.signal.quality == SignalQuality.WEAK,
                    onSpeedChange = onSpeedChange,
                    onSpeedChangeFinished = onSpeedChangeFinished,
                    onSelectSpeedPreset = onSelectSpeedPreset,
                    activeDriveLabel = uiState.activeDriveLabel,
                    onHoldStart = onHoldStart,
                    onHoldStop = onHoldStop,
                    onEmergencyStop = onEmergencyStop,
                    compact = true
                )
            }
        }
    } else {
        val useSingleViewport = containerHeightDp >= 720.dp
        val columnModifier = if (useSingleViewport) {
            modifier
                .fillMaxSize()
                .background(BgCanvas)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        } else {
            modifier
                .fillMaxSize()
                .background(BgCanvas)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        }

        Column(
            modifier = columnModifier,
            verticalArrangement = if (useSingleViewport) {
                Arrangement.SpaceBetween
            } else {
                Arrangement.spacedBy(12.dp)
            }
        ) {
            TopStatusBar(
                isConnected = uiState.telemetry.isConnected,
                wemosUrl = uiState.settings.wemosUrl,
                wemosIp = uiState.telemetry.wemosIp,
                wifiMode = uiState.telemetry.wifiMode,
                transportMode = uiState.telemetry.transportMode,
                signal = uiState.telemetry.signal,
                outboxActiveCount = uiState.outboxStats.activeQueueCount,
                onOpenSettings = onOpenSettings
            )

            ConnectionAlertStrip(
                isConnected = uiState.telemetry.isConnected,
                hasConnectedOnce = uiState.hasConnectedOnce,
                signal = uiState.telemetry.signal,
                onRetryConnection = onRetryConnection
            )

            CockpitHudSection(
                telemetry = uiState.telemetry,
                onSelectMode = onSelectRobotMode,
                onToggleLamp = onLampToggle,
                onToggleAutoDim = onAutoDimToggle
            )

            DriveControlDeck(
                speed = uiState.speedSliderValue,
                slowPwm = uiState.settings.slowPwm,
                mediumPwm = uiState.settings.mediumPwm,
                fastPwm = uiState.settings.fastPwm,
                swapControlSides = uiState.settings.swapControlSides,
                isConnected = uiState.telemetry.isConnected,
                isWeakSignal = uiState.telemetry.signal.quality == SignalQuality.WEAK,
                onSpeedChange = onSpeedChange,
                onSpeedChangeFinished = onSpeedChangeFinished,
                onSelectSpeedPreset = onSelectSpeedPreset,
                activeDriveLabel = uiState.activeDriveLabel,
                onHoldStart = onHoldStart,
                onHoldStop = onHoldStop,
                onEmergencyStop = onEmergencyStop
            )

            VoiceAiDock(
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
                outboxStats = uiState.outboxStats,
                outboxRecords = uiState.outboxRecords,
                twilioTestStatus = uiState.twilioTestStatus,
                datadogStats = uiState.datadogStats,
                datadogTestStatus = uiState.datadogTestStatus,
                onLiveUpdate = onUpdateSettingsLive,
                onSendTestWhatsApp = onSendTestWhatsApp,
                onRetryOutboxAlerts = onRetryOutboxAlerts,
                onClearSentOutbox = onClearSentOutbox,
                onClearAllOutbox = onClearAllOutbox,
                onSendTestDatadog = onSendTestDatadog,
                onFlushDatadog = onFlushDatadog,
                onSaveAndClose = onSaveSettings
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
private fun SmartCarScreenPreview() {
    SmartCarTheme {
        SmartCarScreen(uiState = SmartCarUiState())
    }
}

@Preview(
    showBackground = true,
    backgroundColor = 0xFF0B0C0E,
    widthDp = 840,
    heightDp = 390
)
@Composable
private fun SmartCarLandscapePreview() {
    SmartCarTheme {
        SmartCarScreen(uiState = SmartCarUiState())
    }
}
