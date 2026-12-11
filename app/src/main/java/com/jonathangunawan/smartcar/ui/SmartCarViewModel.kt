package com.jonathangunawan.smartcar.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.jonathangunawan.smartcar.SmartCarApplication
import com.jonathangunawan.smartcar.data.local.SettingsRepository
import com.jonathangunawan.smartcar.data.remote.WemosTelemetryDto
import com.jonathangunawan.smartcar.data.repository.CommandInterpreter
import com.jonathangunawan.smartcar.data.repository.SmartCarRepository
import com.jonathangunawan.smartcar.domain.model.ActionStep
import com.jonathangunawan.smartcar.domain.model.ActiveAiSource
import com.jonathangunawan.smartcar.domain.model.AiEngineMode
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.CommandResolution
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotAction
import com.jonathangunawan.smartcar.domain.model.RobotMode
import com.jonathangunawan.smartcar.domain.model.SignalStatus
import com.jonathangunawan.smartcar.domain.model.TelemetryState
import com.jonathangunawan.smartcar.domain.model.WemosTransportMode
import com.jonathangunawan.smartcar.platform.NetworkSignalMonitor
import com.jonathangunawan.smartcar.platform.NetworkSnapshot
import com.jonathangunawan.smartcar.platform.VoiceFeedbackManager
import com.jonathangunawan.smartcar.platform.VoiceRecognizerManager
import com.jonathangunawan.smartcar.ui.state.SmartCarUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.math.roundToInt

class SmartCarViewModel(
    application: Application,
    private val settingsRepository: SettingsRepository,
    private val smartCarRepository: SmartCarRepository,
    private val commandInterpreter: CommandInterpreter,
    private val networkSignalMonitor: NetworkSignalMonitor,
    private val voiceFeedbackManager: VoiceFeedbackManager
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SmartCarUiState())
    val uiState: StateFlow<SmartCarUiState> = _uiState.asStateFlow()

    private val voiceRecognizer = VoiceRecognizerManager(
        context = application,
        onFinalTranscript = { transcript ->
            submitCommand(transcript)
        }
    )

    private var telemetryJob: Job? = null
    private var manualHoldJob: Job? = null
    private var actionQueueJob: Job? = null
    @Volatile
    private var activeHoldDirection: MoveDirection? = null
    @Volatile
    private var lastHoldReleaseAtMs: Long = 0L
    @Volatile
    private var resolvedIpUrl: String? = null
    private var latestWemosRssi: Int? = null
    private var latestLatencyMs: Long? = null
    private var latestWifiMode: String = "--"
    private var consecutiveTelemetryFailures = 0

    init {
        networkSignalMonitor.start()
        observeSettings()
        observeNetworkSnapshot()
        observeVoiceInput()
        observeWebSocketTelemetry()
        startTelemetryLoop()
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { saved ->
                val urlChanged = saved.wemosUrl != _uiState.value.settings.wemosUrl
                if (urlChanged) {
                    resolvedIpUrl = null
                    consecutiveTelemetryFailures = 0
                    smartCarRepository.disconnectWebSocket()
                }
                _uiState.update { it.copy(settings = saved) }
            }
        }
    }

    private fun observeNetworkSnapshot() {
        viewModelScope.launch {
            networkSignalMonitor.snapshot.collect { net ->
                _uiState.update { state ->
                    val updatedSignal = buildSignalStatus(state.telemetry.isConnected, net)
                    state.copy(telemetry = state.telemetry.copy(signal = updatedSignal))
                }
            }
        }
    }

    private fun observeVoiceInput() {
        viewModelScope.launch {
            voiceRecognizer.state.collect { voiceState ->
                _uiState.update { state ->
                    val updatedResponse = voiceState.errorMessage ?: state.lastResponse
                    state.copy(
                        isListening = voiceState.isListening,
                        partialTranscript = voiceState.partialTranscript,
                        lastResponse = updatedResponse
                    )
                }
            }
        }
    }

    private fun observeWebSocketTelemetry() {
        viewModelScope.launch {
            smartCarRepository.webSocketTelemetry?.collect { dto ->
                applyTelemetryDto(
                    dto = dto,
                    configuredUrl = _uiState.value.settings.wemosUrl,
                    transportMode = WemosTransportMode.WEBSOCKET
                )
            }
        }

        viewModelScope.launch {
            smartCarRepository.isWebSocketConnected?.collect { wsConnected ->
                _uiState.update { state ->
                    val nextTransport = when {
                        wsConnected -> WemosTransportMode.WEBSOCKET
                        state.telemetry.isConnected -> WemosTransportMode.HTTP
                        else -> WemosTransportMode.DISCONNECTED
                    }
                    state.copy(telemetry = state.telemetry.copy(transportMode = nextTransport))
                }
            }
        }
    }

    private fun effectiveWemosUrl(): String {
        return resolvedIpUrl ?: _uiState.value.settings.wemosUrl
    }

    private fun updateResolvedIpCache(configuredUrl: String, wemosIp: String) {
        val cleanIp = wemosIp.trim()
        if (cleanIp.isEmpty() || cleanIp == "0.0.0.0") return
        val parsed = configuredUrl.trim().let { raw ->
            val withScheme = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "http://$raw"
            withScheme.toHttpUrlOrNull()
        }
        val portSuffix = if (parsed != null && parsed.port != 80 && parsed.port != 443) ":${parsed.port}" else ""
        resolvedIpUrl = "http://$cleanIp$portSuffix"
    }

    private fun applyTelemetryDto(
        dto: WemosTelemetryDto,
        configuredUrl: String,
        transportMode: WemosTransportMode
    ) {
        consecutiveTelemetryFailures = 0
        latestWemosRssi = dto.rssiDbm
        latestLatencyMs = dto.latencyMs
        latestWifiMode = dto.wifiMode
        updateResolvedIpCache(configuredUrl, dto.ip)

        val net = networkSignalMonitor.snapshot.value
        val signal = buildSignalStatus(isConnected = true, net = net)

        _uiState.update { state ->
            val syncedSpeed = if (state.isDraggingSpeed) {
                state.speedSliderValue
            } else {
                dto.speed.toFloat()
            }
            val driveLabel = when {
                activeHoldDirection != null -> activeHoldDirection!!.displayLabel
                dto.mode != RobotMode.MANUAL -> "${dto.mode.label} Active"
                state.activeDriveLabel == "Stopped" -> "Stopped"
                else -> "Idle"
            }
            state.copy(
                telemetry = TelemetryState(
                    isConnected = true,
                    distanceCm = dto.distanceCm,
                    robotMode = dto.mode,
                    lampOn = dto.lampOn,
                    speed = dto.speed,
                    wemosIp = dto.ip,
                    wifiMode = dto.wifiMode,
                    freeHeapBytes = dto.freeHeapBytes,
                    transportMode = transportMode,
                    signal = signal,
                    lastError = null
                ),
                speedSliderValue = syncedSpeed,
                activeDriveLabel = driveLabel
            )
        }
    }

    private fun startTelemetryLoop() {
        telemetryJob?.cancel()
        telemetryJob = viewModelScope.launch {
            while (isActive) {
                val recentlyReleased = System.currentTimeMillis() - lastHoldReleaseAtMs < 350L
                if (activeHoldDirection != null || recentlyReleased) {
                    delay(250L)
                    continue
                }

                val configuredUrl = _uiState.value.settings.wemosUrl
                val targetUrl = resolvedIpUrl ?: configuredUrl
                val wsConnected = smartCarRepository.isWebSocketConnected?.value == true

                if (wsConnected) {
                    // Saat WebSocket aktif, Wemos push telemetri otomatis setiap 500 ms.
                    // Ping ringan hanya untuk update RTT latency tanpa beban HTTP.
                    smartCarRepository.pingWebSocket()
                    delay(1500L)
                    continue
                }

                // Fallback HTTP polling jika WebSocket belum terhubung
                val result = smartCarRepository.fetchTelemetry(targetUrl)
                val net = networkSignalMonitor.snapshot.value

                result.fold(
                    onSuccess = { dto ->
                        applyTelemetryDto(dto, configuredUrl, WemosTransportMode.HTTP)
                        smartCarRepository.ensureWebSocketConnected(effectiveWemosUrl())
                    },
                    onFailure = { err ->
                        consecutiveTelemetryFailures++
                        if (consecutiveTelemetryFailures >= 2) {
                            resolvedIpUrl = null
                            latestWemosRssi = null
                            latestLatencyMs = null
                            val signal = buildSignalStatus(isConnected = false, net = net)
                            _uiState.update { state ->
                                state.copy(
                                    telemetry = state.telemetry.copy(
                                        isConnected = false,
                                        transportMode = WemosTransportMode.DISCONNECTED,
                                        signal = signal,
                                        lastError = err.message
                                    )
                                )
                            }
                            smartCarRepository.ensureWebSocketConnected(configuredUrl)
                        }
                    }
                )
                delay(1000L)
            }
        }
    }

    private fun buildSignalStatus(isConnected: Boolean, net: NetworkSnapshot): SignalStatus {
        return SignalStatus.evaluate(
            isConnected = isConnected,
            androidRssiDbm = net.androidWifiRssiDbm,
            wemosRssiDbm = latestWemosRssi,
            latencyMs = latestLatencyMs,
            wifiMode = latestWifiMode,
            transportLabel = net.transportLabel
        )
    }

    fun onCommandTextChange(text: String) {
        _uiState.update { it.copy(commandText = text) }
    }

    fun onSelectAiMode(mode: AiEngineMode) {
        val defaultSource = when (mode) {
            AiEngineMode.AUTO -> ActiveAiSource.IDLE
            AiEngineMode.LLM -> ActiveAiSource.LLM_ONLY
            AiEngineMode.ML -> ActiveAiSource.ML_ONLY
        }
        _uiState.update {
            it.copy(
                aiMode = mode,
                activeAiSource = defaultSource,
                fallbackReason = null
            )
        }
    }

    fun onMicToggleClick() {
        if (_uiState.value.isListening) {
            voiceRecognizer.stopListening()
            return
        }
        if (!voiceRecognizer.hasRecordAudioPermission()) {
            _uiState.update { it.copy(requestAudioPermission = true) }
            return
        }
        voiceFeedbackManager.stop()
        voiceRecognizer.startListening()
    }

    fun onAudioPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(requestAudioPermission = false) }
        if (granted) {
            voiceFeedbackManager.stop()
            voiceRecognizer.startListening()
        } else {
            _uiState.update {
                it.copy(lastResponse = "Izin mikrofon ditolak. Anda tetap bisa mengetik perintah.")
            }
        }
    }

    fun onSubmitTypedCommand() {
        val raw = _uiState.value.commandText
        if (raw.isBlank()) return
        _uiState.update { it.copy(commandText = "") }
        submitCommand(raw)
    }

    private fun submitCommand(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return

        val snapshot = _uiState.value
        val net = networkSignalMonitor.snapshot.value

        actionQueueJob?.cancel()
        voiceFeedbackManager.stop()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessingCommand = true,
                    fallbackReason = null
                )
            }

            val resolution = commandInterpreter.interpret(
                rawInput = trimmed,
                engineMode = snapshot.aiMode,
                settings = snapshot.settings,
                isInternetAvailable = net.isInternetAvailable,
                onStatusProgress = { progressSource ->
                    _uiState.update { it.copy(activeAiSource = progressSource) }
                }
            )

            when (resolution) {
                is CommandResolution.IgnoredNoWakeWord -> {
                    _uiState.update {
                        it.copy(
                            isProcessingCommand = false,
                            lastResponse = "Abaikan: sebut \"Hei ${resolution.botName}\" dulu."
                        )
                    }
                }

                is CommandResolution.Greeting -> {
                    _uiState.update {
                        it.copy(
                            isProcessingCommand = false,
                            activeAiSource = resolution.source,
                            lastResponse = resolution.reply
                        )
                    }
                    voiceFeedbackManager.speak(resolution.reply, snapshot.settings.ttsEnabled)
                }

                is CommandResolution.Failed -> {
                    _uiState.update {
                        it.copy(
                            isProcessingCommand = false,
                            activeAiSource = resolution.source,
                            fallbackReason = resolution.errorMessage,
                            lastResponse = resolution.voiceReply
                        )
                    }
                    voiceFeedbackManager.speak(resolution.voiceReply, snapshot.settings.ttsEnabled)
                }

                is CommandResolution.Executed -> {
                    _uiState.update {
                        it.copy(
                            isProcessingCommand = false,
                            activeAiSource = resolution.source,
                            fallbackReason = resolution.fallbackReason,
                            lastResponse = resolution.voiceReply
                        )
                    }

                    val steps = resolution.narratedSteps.ifEmpty {
                        resolution.actions.map { ActionStep(it, "") }
                    }

                    if (steps.isEmpty()) {
                        voiceFeedbackManager.speak(resolution.voiceReply, snapshot.settings.ttsEnabled)
                    } else {
                        executeRobotSteps(
                            steps = steps,
                            wemosUrl = effectiveWemosUrl(),
                            ttsEnabled = snapshot.settings.ttsEnabled
                        )
                    }
                }
            }
        }
    }

    private fun executeRobotSteps(
        steps: List<ActionStep>,
        wemosUrl: String,
        ttsEnabled: Boolean
    ) {
        actionQueueJob?.cancel()
        actionQueueJob = viewModelScope.launch {
            val result = smartCarRepository.executeActionQueue(wemosUrl, steps) { index, total, step, isLast ->
                val stepLabel = when (val act = step.action) {
                    is RobotAction.Move -> act.direction.displayLabel
                    is RobotAction.Stop -> "Stopped"
                    is RobotAction.SetMode -> "${act.mode.label} Active"
                    else -> _uiState.value.activeDriveLabel
                }
                _uiState.update {
                    it.copy(
                        activeDriveLabel = stepLabel,
                        lastResponse = if (step.spokenCue.isNotBlank()) {
                            "Langkah ${index + 1}/$total: ${step.spokenCue}"
                        } else {
                            it.lastResponse
                        }
                    )
                }

                if (ttsEnabled && step.spokenCue.isNotBlank()) {
                    val durMs = when (val act = step.action) {
                        is RobotAction.Move -> act.durationMs
                        is RobotAction.Stop -> act.durationMs
                        else -> null
                    }
                    val isShortStepWithFollowing = !isLast && (durMs == null || durMs < 800)
                    if (isShortStepWithFollowing) {
                        voiceFeedbackManager.speakAndAwait(step.spokenCue, enabled = true, maxWaitMs = 1900L)
                    } else {
                        voiceFeedbackManager.speak(step.spokenCue, enabled = true)
                    }
                }
            }

            if (result.isFailure) {
                _uiState.update {
                    it.copy(
                        lastResponse = "Gagal kirim ke mobil: ${result.exceptionOrNull()?.message ?: "Wemos tidak terjangkau"}"
                    )
                }
            } else {
                _uiState.update { state ->
                    val mode = state.telemetry.robotMode
                    state.copy(
                        activeDriveLabel = if (mode == RobotMode.MANUAL) "Idle" else "${mode.label} Active"
                    )
                }
            }
        }
    }

    fun onManualHoldStart(direction: MoveDirection) {
        if (activeHoldDirection == direction) return
        activeHoldDirection = direction
        actionQueueJob?.cancel()
        manualHoldJob?.cancel()
        voiceFeedbackManager.stop()

        _uiState.update {
            it.copy(
                activeDriveLabel = direction.displayLabel,
                telemetry = it.telemetry.copy(robotMode = RobotMode.MANUAL)
            )
        }

        manualHoldJob = viewModelScope.launch {
            val url = effectiveWemosUrl()
            smartCarRepository.sendManualMoveHold(url, direction)
            while (isActive && activeHoldDirection == direction) {
                delay(450L)
                if (!isActive || activeHoldDirection != direction) break
                smartCarRepository.sendManualMoveHold(
                    wemosUrl = effectiveWemosUrl(),
                    direction = direction,
                    skipIfConditionFalse = { activeHoldDirection == direction }
                )
            }
        }
    }

    fun onManualHoldStop() {
        if (activeHoldDirection == null) return
        activeHoldDirection = null
        lastHoldReleaseAtMs = System.currentTimeMillis()
        manualHoldJob?.cancel()
        manualHoldJob = null

        _uiState.update { it.copy(activeDriveLabel = "Idle") }
        viewModelScope.launch {
            smartCarRepository.emergencyStop(effectiveWemosUrl())
        }
    }

    fun onEmergencyStop() {
        activeHoldDirection = null
        lastHoldReleaseAtMs = System.currentTimeMillis()
        manualHoldJob?.cancel()
        manualHoldJob = null
        actionQueueJob?.cancel()
        actionQueueJob = null
        voiceFeedbackManager.stop()

        _uiState.update {
            it.copy(
                activeDriveLabel = "Stopped",
                telemetry = it.telemetry.copy(robotMode = RobotMode.MANUAL)
            )
        }
        viewModelScope.launch {
            smartCarRepository.emergencyStop(effectiveWemosUrl())
        }
    }

    fun onSelectRobotMode(mode: RobotMode) {
        activeHoldDirection = null
        manualHoldJob?.cancel()
        actionQueueJob?.cancel()
        voiceFeedbackManager.stop()

        _uiState.update {
            it.copy(
                telemetry = it.telemetry.copy(robotMode = mode),
                activeDriveLabel = if (mode == RobotMode.MANUAL) "Idle" else "${mode.label} Active"
            )
        }
        viewModelScope.launch {
            smartCarRepository.setMode(effectiveWemosUrl(), mode)
        }
    }

    fun onSpeedSliderChange(value: Float) {
        _uiState.update { it.copy(speedSliderValue = value, isDraggingSpeed = true) }
    }

    fun onSpeedSliderFinished() {
        val pwm = _uiState.value.speedSliderValue.roundToInt().coerceIn(100, 255)
        _uiState.update {
            it.copy(
                isDraggingSpeed = false,
                telemetry = it.telemetry.copy(speed = pwm)
            )
        }
        viewModelScope.launch {
            smartCarRepository.setSpeed(effectiveWemosUrl(), pwm)
        }
    }

    fun onToggleLamp(on: Boolean) {
        _uiState.update { it.copy(telemetry = it.telemetry.copy(lampOn = on)) }
        viewModelScope.launch {
            smartCarRepository.setLight(effectiveWemosUrl(), on)
        }
    }

    fun onOpenSettings() {
        _uiState.update { it.copy(showSettings = true) }
    }

    fun onCloseSettings() {
        _uiState.update { it.copy(showSettings = false) }
    }

    fun onSaveSettings(updated: AppSettings) {
        val normalized = updated.normalized()
        resolvedIpUrl = null
        consecutiveTelemetryFailures = 0
        smartCarRepository.disconnectWebSocket()
        viewModelScope.launch {
            settingsRepository.updateSettings(normalized)
            _uiState.update { it.copy(settings = normalized, showSettings = false) }
        }
    }

    override fun onCleared() {
        telemetryJob?.cancel()
        manualHoldJob?.cancel()
        actionQueueJob?.cancel()
        smartCarRepository.disconnectWebSocket()
        voiceRecognizer.destroy()
        voiceFeedbackManager.stop()
        networkSignalMonitor.stop()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: androidx.lifecycle.viewmodel.CreationExtras): T {
                val app = checkNotNull(
                    extras[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                ) as SmartCarApplication
                val c = app.container
                return SmartCarViewModel(
                    application = app,
                    settingsRepository = c.settingsRepository,
                    smartCarRepository = c.smartCarRepository,
                    commandInterpreter = c.commandInterpreter,
                    networkSignalMonitor = c.networkSignalMonitor,
                    voiceFeedbackManager = c.voiceFeedbackManager
                ) as T
            }
        }
    }
}
