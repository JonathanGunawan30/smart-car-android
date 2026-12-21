package com.jonathangunawan.smartcar.ui.state

import androidx.compose.runtime.Immutable
import com.jonathangunawan.smartcar.domain.model.ActiveAiSource
import com.jonathangunawan.smartcar.domain.model.AiEngineMode
import com.jonathangunawan.smartcar.domain.model.AlertOutboxRecord
import com.jonathangunawan.smartcar.domain.model.AlertOutboxStats
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.DatadogPipelineStats
import com.jonathangunawan.smartcar.domain.model.TelemetryState

@Immutable
data class SmartCarUiState(
    val telemetry: TelemetryState = TelemetryState(),
    val settings: AppSettings = AppSettings(),
    val aiMode: AiEngineMode = AiEngineMode.AUTO,
    val activeAiSource: ActiveAiSource = ActiveAiSource.IDLE,
    val fallbackReason: String? = null,
    val isProcessingCommand: Boolean = false,
    val isListening: Boolean = false,
    val partialTranscript: String = "",
    val commandText: String = "",
    val lastResponse: String = "Tap mikrofon atau ketik perintah",
    val activeDriveLabel: String = "Idle",
    val speedSliderValue: Float = 220f,
    val isDraggingSpeed: Boolean = false,
    val showSettings: Boolean = false,
    val requestAudioPermission: Boolean = false,
    val hasConnectedOnce: Boolean = false,
    val rangeAlertTick: Int = 0,
    val outboxStats: AlertOutboxStats = AlertOutboxStats(),
    val outboxRecords: List<AlertOutboxRecord> = emptyList(),
    val twilioTestStatus: String? = null,
    val datadogStats: DatadogPipelineStats = DatadogPipelineStats(),
    val datadogTestStatus: String? = null
)
