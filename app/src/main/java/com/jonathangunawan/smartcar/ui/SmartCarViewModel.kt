package com.jonathangunawan.smartcar.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.jonathangunawan.smartcar.SmartCarApplication
import com.jonathangunawan.smartcar.data.local.SettingsRepository
import com.jonathangunawan.smartcar.data.remote.WemosTelemetryDto
import com.jonathangunawan.smartcar.data.repository.AlertDeliveryCoordinator
import com.jonathangunawan.smartcar.data.repository.AlertTestOutcome
import com.jonathangunawan.smartcar.data.repository.CommandInterpreter
import com.jonathangunawan.smartcar.data.repository.DatadogLogPipeline
import com.jonathangunawan.smartcar.data.repository.DatadogTestOutcome
import com.jonathangunawan.smartcar.data.repository.FlushOutcome
import com.jonathangunawan.smartcar.data.repository.SmartCarRepository
import com.jonathangunawan.smartcar.domain.model.ActionStep
import com.jonathangunawan.smartcar.domain.model.ActiveAiSource
import com.jonathangunawan.smartcar.domain.model.AiEngineMode
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.CommandResolution
import com.jonathangunawan.smartcar.domain.model.LogLevel
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotAction
import com.jonathangunawan.smartcar.domain.model.RobotMode
import com.jonathangunawan.smartcar.domain.model.SignalQuality
import com.jonathangunawan.smartcar.domain.model.SignalStatus
import com.jonathangunawan.smartcar.domain.model.TelemetryState
import com.jonathangunawan.smartcar.domain.model.WemosTransportMode
import com.jonathangunawan.smartcar.platform.NetworkSignalMonitor
import com.jonathangunawan.smartcar.platform.NetworkSnapshot
import com.jonathangunawan.smartcar.platform.VoiceFeedbackManager
import com.jonathangunawan.smartcar.platform.VoiceRecognizerManager
import com.jonathangunawan.smartcar.ui.state.SmartCarUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

class SmartCarViewModel(
    application: Application,
    private val settingsRepository: SettingsRepository,
    private val smartCarRepository: SmartCarRepository,
    private val commandInterpreter: CommandInterpreter,
    private val networkSignalMonitor: NetworkSignalMonitor,
    private val voiceFeedbackManager: VoiceFeedbackManager,
    private val alertDeliveryCoordinator: AlertDeliveryCoordinator? = null,
    private val datadogLogPipeline: DatadogLogPipeline? = null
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
    private var smoothedWemosRssi: Int? = null
    private var smoothedAndroidRssi: Int? = null
    private var latestLatencyMs: Long? = null
    private var latestWifiMode: String = "--"
    private var consecutiveTelemetryFailures = 0
    private val recentDistances = ArrayDeque<Int>(3)
    private var consecutiveZeroDistances = 0
    private val initialSettingsReady = CompletableDeferred<Unit>()
    private var hasConnectedOnce = false
    private var connectionSessionId = 0
    private var consecutiveWeakSignals = 0
    private var wasWeakAlertActive = false
    private var lastRangeAlertTtsAtMs = 0L
    private var lastReportedVoiceError: String? = null
    @Volatile
    private var reportNextReconnectFailure = false
    @Volatile
    private var lastTelemetryTraceLogAtMs = 0L
    @Volatile
    private var activeConnectionUuid: String = UUID.randomUUID().toString()
    @Volatile
    private var pendingVoiceTraceId: String? = null
    @Volatile
    private var activeManualHoldTraceId: String? = null

    init {
        networkSignalMonitor.start()
        observeSettings()
        observeNetworkSnapshot()
        observeVoiceInput()
        observeWebSocketTelemetry()
        observeAlertOutbox()
        observeDatadogStats()
        resumeOutboxIfPending()
        startTelemetryLoop()
    }

    private fun observeDatadogStats() {
        val pipeline = datadogLogPipeline ?: return
        viewModelScope.launch {
            pipeline.stats.collect { stats ->
                _uiState.update { state ->
                    if (state.datadogStats == stats) state else state.copy(datadogStats = stats)
                }
            }
        }
    }

    private fun resumeOutboxIfPending() {
        val coordinator = alertDeliveryCoordinator ?: return
        viewModelScope.launch {
            val stats = coordinator.outboxStats.value
            if (stats.activeQueueCount > 0 || stats.deadLetterCount > 0) {
                coordinator.flushPending(ignoreBackoffWindow = false)
            }
        }
    }

    private fun observeAlertOutbox() {
        val coordinator = alertDeliveryCoordinator ?: return
        viewModelScope.launch {
            coordinator.outboxStats.collect { stats ->
                _uiState.update { state ->
                    if (state.outboxStats == stats) state else state.copy(outboxStats = stats)
                }
            }
        }
        viewModelScope.launch {
            coordinator.outboxRecords.collect { records ->
                _uiState.update { state ->
                    if (state.outboxRecords == records) state else state.copy(outboxRecords = records)
                }
            }
        }
    }

    private fun reportOperationalError(
        dedupKey: String,
        title: String,
        detail: String,
        traceId: String? = null,
        extraAttributes: Map<String, Any?> = emptyMap()
    ) {
        val alertId = UUID.randomUUID().toString()
        val effectiveTraceId = traceId?.takeIf { it.isNotBlank() }.orEmpty()
        val msgWithIds = buildString {
            append(title)
            append(" [alert=").append(alertId.take(8)).append(']')
            if (effectiveTraceId.isNotEmpty()) {
                append(" [trace=").append(effectiveTraceId.take(8)).append(']')
            }
            append(": ").append(detail)
        }
        val attrs = buildMap<String, Any?> {
            put("dedup_key", dedupKey)
            put("alert_id", alertId)
            if (effectiveTraceId.isNotEmpty()) put("trace_id", effectiveTraceId)
            put("detail", detail)
            put("connection_id", activeConnectionUuid)
            put("connection_seq", connectionSessionId)
            putAll(extraAttributes)
        }
        datadogLogPipeline?.error(
            category = "OPS_ERROR",
            message = msgWithIds,
            attributes = attrs
        )
        val coordinator = alertDeliveryCoordinator ?: return
        viewModelScope.launch {
            coordinator.reportError(
                dedupKey = dedupKey,
                title = title,
                detail = detail,
                alertId = alertId,
                traceId = effectiveTraceId
            )
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { saved ->
                datadogLogPipeline?.updateCachedSettings(saved)
                val urlChanged = saved.wemosUrl != _uiState.value.settings.wemosUrl
                if (urlChanged) {
                    resolvedIpUrl = null
                    consecutiveTelemetryFailures = 0
                    smoothedWemosRssi = null
                    recentDistances.clear()
                    consecutiveZeroDistances = 0
                    smartCarRepository.disconnectWebSocket()
                }
                _uiState.update { it.copy(settings = saved) }
                initialSettingsReady.complete(Unit)
            }
        }
    }

    private fun observeNetworkSnapshot() {
        viewModelScope.launch {
            networkSignalMonitor.snapshot.collect { net ->
                smoothedAndroidRssi = smoothRssi(smoothedAndroidRssi, net.androidWifiRssiDbm)
                _uiState.update { state ->
                    val updatedSignal = buildSignalStatus(
                        isConnected = state.telemetry.isConnected,
                        net = net,
                        previousQuality = state.telemetry.signal.quality
                    )
                    if (updatedSignal == state.telemetry.signal) state
                    else state.copy(telemetry = state.telemetry.copy(signal = updatedSignal))
                }
            }
        }
    }

    private fun observeVoiceInput() {
        viewModelScope.launch {
            voiceRecognizer.state.collect { voiceState ->
                val voiceErr = voiceState.errorMessage
                if (voiceErr.isNullOrBlank()) {
                    lastReportedVoiceError = null
                } else if (voiceErr != lastReportedVoiceError && voiceErr != "Sesi suara dibatalkan.") {
                    lastReportedVoiceError = voiceErr
                    val errTraceId = pendingVoiceTraceId
                    pendingVoiceTraceId = null
                    reportOperationalError(
                        dedupKey = "voice_error:${voiceErr.hashCode()}",
                        title = "Voice Recognition Gagal",
                        detail = voiceErr,
                        traceId = errTraceId
                    )
                }
                _uiState.update { state ->
                    val updatedResponse = voiceErr ?: state.lastResponse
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
                if (activeHoldDirection != null || _uiState.value.showSettings) return@collect
                applyTelemetryDto(
                    dto = dto,
                    configuredUrl = _uiState.value.settings.wemosUrl,
                    transportMode = WemosTransportMode.WEBSOCKET
                )
            }
        }

        viewModelScope.launch {
            smartCarRepository.isWebSocketConnected?.collect { wsConnected ->
                datadogLogPipeline?.debug(
                    category = "WEMOS_LINK",
                    message = if (wsConnected) "WebSocket Wemos terhubung" else "WebSocket Wemos terputus",
                    attributes = mapOf("ws_connected" to wsConnected)
                )
                _uiState.update { state ->
                    val nextTransport = when {
                        wsConnected -> WemosTransportMode.WEBSOCKET
                        state.telemetry.isConnected -> WemosTransportMode.HTTP
                        else -> WemosTransportMode.DISCONNECTED
                    }
                    if (nextTransport == state.telemetry.transportMode) state
                    else state.copy(telemetry = state.telemetry.copy(transportMode = nextTransport))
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

    private fun smoothRssi(previous: Int?, raw: Int?): Int? {
        val valid = raw?.takeIf { it in -120..-1 } ?: return null
        return if (previous == null) valid
        else ((previous * 0.75) + (valid * 0.25)).roundToInt()
    }

    private fun stabilizeDistanceCm(rawDistanceCm: Int): Int {
        if (rawDistanceCm > 0) {
            consecutiveZeroDistances = 0
            if (recentDistances.size >= 3) {
                recentDistances.removeFirst()
            }
            recentDistances.addLast(rawDistanceCm)
            val sorted = recentDistances.sorted()
            return sorted[sorted.size / 2]
        }
        consecutiveZeroDistances++
        if (consecutiveZeroDistances < 2 && recentDistances.isNotEmpty()) {
            val sorted = recentDistances.sorted()
            return sorted[sorted.size / 2]
        }
        recentDistances.clear()
        return 0
    }

    private fun applyTelemetryDto(
        dto: WemosTelemetryDto,
        configuredUrl: String,
        transportMode: WemosTransportMode
    ) {
        consecutiveTelemetryFailures = 0
        smoothedWemosRssi = smoothRssi(smoothedWemosRssi, dto.rssiDbm)
        latestLatencyMs = dto.latencyMs
        latestWifiMode = dto.wifiMode
        updateResolvedIpCache(configuredUrl, dto.ip)

        val net = networkSignalMonitor.snapshot.value
        smoothedAndroidRssi = smoothRssi(smoothedAndroidRssi, net.androidWifiRssiDbm)
        val stableDistanceCm = stabilizeDistanceCm(dto.distanceCm)
        val previousQuality = _uiState.value.telemetry.signal.quality
        val signal = buildSignalStatus(isConnected = true, net = net, previousQuality = previousQuality)

        val wasPreviouslyConnected = _uiState.value.telemetry.isConnected
        val nowMs = System.currentTimeMillis()
        if (!wasPreviouslyConnected) {
            datadogLogPipeline?.info(
                category = "WEMOS_LINK",
                message = "Tersambung ke Wemos (${transportMode.shortLabel}) ip=${dto.ip} rssi=${signal.primaryDbm ?: "--"}dBm lat=${dto.latencyMs}ms",
                attributes = mapOf(
                    "connection_id" to activeConnectionUuid,
                    "transport" to transportMode.shortLabel,
                    "ip" to dto.ip,
                    "wifi_mode" to dto.wifiMode,
                    "rssi_dbm" to signal.primaryDbm,
                    "latency_ms" to dto.latencyMs,
                    "free_heap" to dto.freeHeapBytes
                )
            )
        } else if (nowMs - lastTelemetryTraceLogAtMs >= TELEMETRY_TRACE_INTERVAL_MS) {
            lastTelemetryTraceLogAtMs = nowMs
            datadogLogPipeline?.trace(
                category = "WEMOS_TELEMETRY",
                message = "Telemetri dist=${stableDistanceCm}cm speed=${dto.speed} mode=${dto.mode.label} rssi=${signal.primaryDbm ?: "--"}dBm lat=${dto.latencyMs}ms",
                attributes = mapOf(
                    "connection_id" to activeConnectionUuid,
                    "transport" to transportMode.shortLabel,
                    "distance_cm" to stableDistanceCm,
                    "lamp_on" to dto.lampOn,
                    "auto_dim_on" to dto.autoDimOn,
                    "speed_pwm" to dto.speed,
                    "mode" to dto.mode.label,
                    "rssi_dbm" to signal.primaryDbm,
                    "latency_ms" to dto.latencyMs,
                    "free_heap" to dto.freeHeapBytes
                )
            )
        }
        val shouldBumpRangeAlert = evaluateConnectionTransitions(
            nowConnected = true,
            wasConnected = wasPreviouslyConnected,
            quality = signal.quality,
            ttsEnabled = _uiState.value.settings.ttsEnabled
        )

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

            val prev = state.telemetry
            val latencyChangedSignificantly = abs((prev.signal.latencyMs ?: 0L) - (signal.latencyMs ?: 0L)) >= 5L
            val normalizedLatency = if (latencyChangedSignificantly || prev.signal.latencyMs == null) {
                signal.latencyMs
            } else {
                prev.signal.latencyMs
            }
            val nextSignal = signal.copy(latencyMs = normalizedLatency)

            val nextTelemetry = TelemetryState(
                isConnected = true,
                distanceCm = stableDistanceCm,
                robotMode = dto.mode,
                lampOn = dto.lampOn,
                autoDimOn = dto.autoDimOn,
                speed = dto.speed,
                wemosIp = dto.ip,
                wifiMode = dto.wifiMode,
                freeHeapBytes = dto.freeHeapBytes,
                transportMode = transportMode,
                signal = nextSignal,
                lastError = null
            )

            val nextTick = if (shouldBumpRangeAlert) state.rangeAlertTick + 1 else state.rangeAlertTick
            if (prev == nextTelemetry &&
                state.speedSliderValue == syncedSpeed &&
                state.activeDriveLabel == driveLabel &&
                state.hasConnectedOnce == hasConnectedOnce &&
                state.rangeAlertTick == nextTick
            ) {
                state
            } else {
                state.copy(
                    telemetry = nextTelemetry,
                    speedSliderValue = syncedSpeed,
                    activeDriveLabel = driveLabel,
                    hasConnectedOnce = hasConnectedOnce,
                    rangeAlertTick = nextTick
                )
            }
        }
    }

    private fun startTelemetryLoop() {
        telemetryJob?.cancel()
        telemetryJob = viewModelScope.launch {
            initialSettingsReady.await()
            while (isActive) {
                val recentlyReleased = System.currentTimeMillis() - lastHoldReleaseAtMs < 350L
                val wsConnected = smartCarRepository.isWebSocketConnected?.value == true

                if (wsConnected) {
                    // Tetap kirim ping ringan agar idle timeout Wemos tidak pernah habis (meski Settings dibuka)
                    if (activeHoldDirection == null && !recentlyReleased) {
                        smartCarRepository.pingWebSocket()
                    }
                    // Segera bangun jika WebSocket putus agar fallback & rekoneksi berjalan tanpa jeda 2.5 detik
                    withTimeoutOrNull(2500L) {
                        smartCarRepository.isWebSocketConnected?.first { !it }
                    }
                    continue
                }

                if (activeHoldDirection != null || recentlyReleased || _uiState.value.showSettings) {
                    delay(250L)
                    continue
                }

                // Refresh aktif RSSI Wi-Fi Android agar selalu akurat
                networkSignalMonitor.refresh()

                val configuredUrl = _uiState.value.settings.wemosUrl
                val targetUrl = resolvedIpUrl ?: configuredUrl

                val result = smartCarRepository.fetchTelemetry(targetUrl)
                val net = networkSignalMonitor.snapshot.value

                result.fold(
                    onSuccess = { dto ->
                        reportNextReconnectFailure = false
                        if (smartCarRepository.isWebSocketConnected?.value != true) {
                            applyTelemetryDto(dto, configuredUrl, WemosTransportMode.HTTP)
                        }
                        smartCarRepository.ensureWebSocketConnected(effectiveWemosUrl())
                    },
                    onFailure = { err ->
                        consecutiveTelemetryFailures++
                        if (consecutiveTelemetryFailures >= 3) {
                            resolvedIpUrl = null
                            smoothedWemosRssi = null
                            latestLatencyMs = null
                            recentDistances.clear()
                            consecutiveZeroDistances = 0

                            val wasPreviouslyConnected = _uiState.value.telemetry.isConnected
                            val shouldBumpAlert = evaluateConnectionTransitions(
                                nowConnected = false,
                                wasConnected = wasPreviouslyConnected,
                                quality = SignalQuality.NONE,
                                ttsEnabled = _uiState.value.settings.ttsEnabled
                            )
                            val shouldReportFailure = wasPreviouslyConnected || reportNextReconnectFailure
                            if (wasPreviouslyConnected) {
                                cancelActiveMotionLoopsOnDisconnect()
                            }
                            if (shouldReportFailure) {
                                reportNextReconnectFailure = false
                                val lastDbm = _uiState.value.telemetry.signal.primaryDbm?.let { "$it dBm" } ?: "--"
                                val title = if (wasPreviouslyConnected) {
                                    "Wemos Terputus (Auto-Stop Aktif)"
                                } else {
                                    "Gagal Sambung ke Wemos"
                                }
                                reportOperationalError(
                                    dedupKey = "wemos_disconnect_s${connectionSessionId}_${targetUrl.hashCode()}",
                                    title = title,
                                    detail = "Target: $targetUrl · Sinyal terakhir: $lastDbm · Error: ${err.message ?: "Timeout"}",
                                    traceId = activeConnectionUuid,
                                    extraAttributes = mapOf(
                                        "target_url" to targetUrl,
                                        "last_rssi_dbm" to _uiState.value.telemetry.signal.primaryDbm,
                                        "was_connected" to wasPreviouslyConnected
                                    )
                                )
                            }

                            val signal = buildSignalStatus(isConnected = false, net = net)
                            _uiState.update { state ->
                                state.copy(
                                    telemetry = state.telemetry.copy(
                                        isConnected = false,
                                        transportMode = WemosTransportMode.DISCONNECTED,
                                        signal = signal,
                                        lastError = err.message
                                    ),
                                    activeDriveLabel = if (wasPreviouslyConnected) "Idle" else state.activeDriveLabel,
                                    rangeAlertTick = if (shouldBumpAlert) state.rangeAlertTick + 1 else state.rangeAlertTick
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

    private fun evaluateConnectionTransitions(
        nowConnected: Boolean,
        wasConnected: Boolean,
        quality: SignalQuality,
        ttsEnabled: Boolean
    ): Boolean {
        val now = System.currentTimeMillis()
        if (nowConnected) {
            val reconnectedAfterDrop = hasConnectedOnce && !wasConnected
            if (!wasConnected) {
                connectionSessionId++
                activeConnectionUuid = UUID.randomUUID().toString()
            }
            hasConnectedOnce = true
            if (reconnectedAfterDrop) {
                consecutiveWeakSignals = 0
                wasWeakAlertActive = false
                if (ttsEnabled) {
                    lastRangeAlertTtsAtMs = now
                    voiceFeedbackManager.speak("Tersambung kembali", enabled = true, flushQueue = true)
                }
            }

            if (quality == SignalQuality.WEAK) {
                consecutiveWeakSignals++
                if (consecutiveWeakSignals >= 2 && !wasWeakAlertActive) {
                    wasWeakAlertActive = true
                    datadogLogPipeline?.warn(
                        category = "WEMOS_LINK",
                        message = "Sinyal Wemos lemah (${_uiState.value.telemetry.signal.primaryDbm ?: "--"} dBm, transport=${_uiState.value.telemetry.transportMode.shortLabel})",
                        attributes = mapOf(
                            "connection_id" to activeConnectionUuid,
                            "rssi_dbm" to _uiState.value.telemetry.signal.primaryDbm,
                            "transport" to _uiState.value.telemetry.transportMode.shortLabel
                        )
                    )
                    if (ttsEnabled && now - lastRangeAlertTtsAtMs >= RANGE_ALERT_COOLDOWN_MS) {
                        lastRangeAlertTtsAtMs = now
                        voiceFeedbackManager.speak(
                            "Sinyal lemah, mobil terlalu jauh",
                            enabled = true,
                            flushQueue = false
                        )
                    }
                    return true
                }
            } else {
                consecutiveWeakSignals = 0
                wasWeakAlertActive = false
            }
            return false
        }

        consecutiveWeakSignals = 0
        wasWeakAlertActive = false
        if (hasConnectedOnce && wasConnected) {
            if (ttsEnabled) {
                lastRangeAlertTtsAtMs = now
                voiceFeedbackManager.speak("Koneksi terputus", enabled = true, flushQueue = true)
            }
            return true
        }
        return false
    }

    private fun cancelActiveMotionLoopsOnDisconnect() {
        activeHoldDirection = null
        manualHoldJob?.cancel()
        manualHoldJob = null
        actionQueueJob?.cancel()
        actionQueueJob = null
    }

    fun onRetryConnection() {
        consecutiveTelemetryFailures = 0
        reportNextReconnectFailure = true
        val reconnectTraceId = UUID.randomUUID().toString()
        activeConnectionUuid = reconnectTraceId
        val target = effectiveWemosUrl()
        datadogLogPipeline?.debug(
            category = "WEMOS_LINK",
            message = "Reconnect manual ke Wemos target=$target trace=${reconnectTraceId.take(8)}",
            attributes = mapOf(
                "trace_id" to reconnectTraceId,
                "connection_id" to reconnectTraceId,
                "target_url" to target
            )
        )
        startTelemetryLoop()
        smartCarRepository.ensureWebSocketConnected(target, forceRetry = true)
    }

    private fun buildSignalStatus(
        isConnected: Boolean,
        net: NetworkSnapshot,
        previousQuality: SignalQuality = SignalQuality.NONE
    ): SignalStatus {
        return SignalStatus.evaluate(
            isConnected = isConnected,
            androidRssiDbm = smoothedAndroidRssi,
            wemosRssiDbm = smoothedWemosRssi,
            latencyMs = latestLatencyMs,
            wifiMode = latestWifiMode,
            transportLabel = net.transportLabel,
            previousQuality = previousQuality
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
        val speechLang = _uiState.value.settings.speechLanguage
        val voiceTraceId = UUID.randomUUID().toString()
        pendingVoiceTraceId = voiceTraceId
        datadogLogPipeline?.trace(
            category = "VOICE_AI",
            message = "Mikrofon mulai mendengarkan (mode=${_uiState.value.aiMode.name}, lang=${speechLang.localeTag}) trace=${voiceTraceId.take(8)}",
            attributes = mapOf(
                "trace_id" to voiceTraceId,
                "ai_mode" to _uiState.value.aiMode.name,
                "speech_lang" to speechLang.localeTag
            )
        )
        voiceRecognizer.startListening(speechLang.localeTag)
    }

    fun onAudioPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(requestAudioPermission = false) }
        if (granted) {
            voiceFeedbackManager.stop()
            voiceRecognizer.startListening(_uiState.value.settings.speechLanguage.localeTag)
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

        val traceId = pendingVoiceTraceId?.also { pendingVoiceTraceId = null } ?: UUID.randomUUID().toString()
        val snapshot = _uiState.value
        val net = networkSignalMonitor.snapshot.value
        datadogLogPipeline?.debug(
            category = "VOICE_AI",
            message = "Perintah diterima: \"${trimmed.take(120)}\" (mode=${snapshot.aiMode.name}, inet=${net.isInternetAvailable}) trace=${traceId.take(8)}",
            attributes = mapOf(
                "trace_id" to traceId,
                "ai_mode" to snapshot.aiMode.name,
                "internet" to net.isInternetAvailable,
                "input" to trimmed.take(300),
                "input_length" to trimmed.length,
                "wemos_url" to effectiveWemosUrl(),
                "wemos_connected" to snapshot.telemetry.isConnected
            )
        )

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
                    datadogLogPipeline?.debug(
                        category = "VOICE_AI",
                        message = "Perintah diabaikan (wake word tidak cocok) trace=${traceId.take(8)}",
                        attributes = mapOf(
                            "trace_id" to traceId,
                            "bot_name" to resolution.botName,
                            "input" to trimmed.take(80)
                        )
                    )
                    _uiState.update {
                        it.copy(
                            isProcessingCommand = false,
                            lastResponse = "Abaikan: sebut \"Hei ${resolution.botName}\" dulu."
                        )
                    }
                }

                is CommandResolution.Greeting -> {
                    datadogLogPipeline?.info(
                        category = "VOICE_AI",
                        message = "Respon sapaan (${resolution.source.name}) trace=${traceId.take(8)}",
                        attributes = mapOf(
                            "trace_id" to traceId,
                            "source" to resolution.source.name,
                            "input" to trimmed.take(80)
                        )
                    )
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
                    val aiKeyHash = "${trimmed.lowercase()}|${resolution.errorMessage}".hashCode()
                    reportOperationalError(
                        dedupKey = "ai_failed:$aiKeyHash",
                        title = "AI Command Gagal",
                        detail = "Input: \"${trimmed.take(120)}\" · Penyebab: ${resolution.errorMessage}",
                        traceId = traceId,
                        extraAttributes = mapOf(
                            "ai_mode" to snapshot.aiMode.name,
                            "source" to resolution.source.name,
                            "input" to trimmed.take(300)
                        )
                    )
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
                    val actionsSummary = resolution.actions.joinToString(",") { it.javaClass.simpleName }
                    val spansSummary = resolution.debugSteps.joinToString(" | ") {
                        "${it.intent}(${String.format(java.util.Locale.US, "%.2f", it.confidence)}):${it.clause}"
                    }
                    if (!resolution.fallbackReason.isNullOrBlank()) {
                        val fbHash = "${trimmed.lowercase()}|${resolution.fallbackReason}".hashCode()
                        reportOperationalError(
                            dedupKey = "ai_fallback:$fbHash",
                            title = "LLM Gagal (Fallback ke ML Offline)",
                            detail = "Input: \"${trimmed.take(120)}\" · Penyebab: ${resolution.fallbackReason}",
                            traceId = traceId,
                            extraAttributes = buildMap {
                                put("ai_mode", snapshot.aiMode.name)
                                put("source", resolution.source.name)
                                put("actions", actionsSummary)
                                put("step_count", resolution.actions.size)
                                put("input", trimmed.take(300))
                                if (spansSummary.isNotEmpty()) put("spans", spansSummary)
                            }
                        )
                    } else {
                        datadogLogPipeline?.info(
                            category = "VOICE_AI",
                            message = "Perintah diproses ${resolution.source.name}: \"${trimmed.take(120)}\" (${resolution.actions.size} aksi) trace=${traceId.take(8)}",
                            attributes = buildMap {
                                put("trace_id", traceId)
                                put("ai_mode", snapshot.aiMode.name)
                                put("source", resolution.source.name)
                                put("step_count", resolution.actions.size)
                                put("actions", actionsSummary)
                                put("input", trimmed.take(300))
                                put("reply", resolution.voiceReply.take(160))
                                if (spansSummary.isNotEmpty()) put("spans", spansSummary)
                            }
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
                            invertSteering = snapshot.settings.invertSteering,
                            ttsEnabled = snapshot.settings.ttsEnabled,
                            traceId = traceId
                        )
                    }
                }
            }
        }
    }

    private fun executeRobotSteps(
        steps: List<ActionStep>,
        wemosUrl: String,
        invertSteering: Boolean,
        ttsEnabled: Boolean,
        traceId: String
    ) {
        actionQueueJob?.cancel()
        actionQueueJob = viewModelScope.launch {
            val result = smartCarRepository.executeActionQueue(
                wemosUrl = wemosUrl,
                steps = steps,
                invertSteering = invertSteering,
                traceId = traceId
            ) { index, total, step, isLast ->
                val stepLabel = when (val act = step.action) {
                    is RobotAction.Move -> act.direction.displayLabel
                    is RobotAction.Stop -> "Stopped"
                    is RobotAction.SetMode -> "${act.mode.label} Active"
                    else -> _uiState.value.activeDriveLabel
                }
                _uiState.update {
                    it.copy(
                        activeDriveLabel = stepLabel,
                        telemetry = when (val act = step.action) {
                            is RobotAction.SetLight -> it.telemetry.copy(lampOn = act.on, autoDimOn = false)
                            is RobotAction.SetAutoDim -> it.telemetry.copy(
                                autoDimOn = act.on,
                                lampOn = if (act.on) false else it.telemetry.lampOn
                            )
                            else -> it.telemetry
                        },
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
                    // Langkah pertama flush agar langsung bicara; langkah berikutnya QUEUE_ADD agar tidak memotong suara sebelumnya
                    val flush = (index == 0)
                    val isShortStepWithFollowing = !isLast && (durMs == null || durMs < 1400)
                    if (isShortStepWithFollowing) {
                        voiceFeedbackManager.speakAndAwait(
                            text = step.spokenCue,
                            enabled = true,
                            flushQueue = flush,
                            maxWaitMs = 3200L
                        )
                    } else {
                        voiceFeedbackManager.speak(
                            text = step.spokenCue,
                            enabled = true,
                            flushQueue = flush
                        )
                    }
                }
            }

            if (result.isFailure) {
                val reason = result.exceptionOrNull()?.message ?: "Wemos tidak terjangkau"
                _uiState.update { state ->
                    state.copy(
                        activeDriveLabel = "Idle",
                        lastResponse = "Perintah dihentikan: $reason",
                        rangeAlertTick = state.rangeAlertTick + 1
                    )
                }
                if (ttsEnabled) {
                    voiceFeedbackManager.speak("Koneksi terputus, mobil berhenti", enabled = true, flushQueue = true)
                }
                val actionLabel = steps.firstOrNull()?.spokenCue?.ifBlank { null }
                    ?: steps.firstOrNull()?.action?.toString()
                    ?: "perintah"
                val failKeyHash = "$actionLabel|$reason".lowercase().hashCode()
                reportOperationalError(
                    dedupKey = "cmd_failed_s${connectionSessionId}:$failKeyHash",
                    title = "Perintah Gagal / Dihentikan",
                    detail = "Aksi: ${actionLabel.take(60)} · Target: $wemosUrl · Alasan: $reason",
                    traceId = traceId,
                    extraAttributes = mapOf(
                        "step_count" to steps.size,
                        "target_url" to wemosUrl,
                        "action" to actionLabel.take(80)
                    )
                )
            } else {
                datadogLogPipeline?.info(
                    category = "WEMOS_API",
                    message = "Eksekusi ${steps.size} langkah selesai trace=${traceId.take(8)}",
                    attributes = mapOf(
                        "trace_id" to traceId,
                        "step_count" to steps.size,
                        "target_url" to wemosUrl
                    )
                )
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
        val holdTraceId = UUID.randomUUID().toString()
        activeManualHoldTraceId = holdTraceId

        _uiState.update {
            it.copy(
                activeDriveLabel = direction.displayLabel,
                telemetry = it.telemetry.copy(robotMode = RobotMode.MANUAL)
            )
        }

        manualHoldJob = viewModelScope.launch {
            val url = effectiveWemosUrl()
            val invert = _uiState.value.settings.invertSteering
            val initialRes = smartCarRepository.sendManualMoveHold(
                url,
                direction,
                invertSteering = invert,
                logSuccess = true,
                traceId = holdTraceId
            )
            if (initialRes.isFailure) {
                reportOperationalError(
                    dedupKey = "manual_move_${direction.name.lowercase()}",
                    title = "Kontrol Manual Gagal",
                    detail = "Arah: ${direction.displayLabel} · Target: $url · Error: ${initialRes.exceptionOrNull()?.message ?: "Wemos tidak terjangkau"}",
                    traceId = holdTraceId,
                    extraAttributes = mapOf("dir" to direction.apiCmd, "target_url" to url)
                )
            }
            while (isActive && activeHoldDirection == direction) {
                delay(450L)
                if (!isActive || activeHoldDirection != direction) break
                smartCarRepository.sendManualMoveHold(
                    wemosUrl = effectiveWemosUrl(),
                    direction = direction,
                    invertSteering = _uiState.value.settings.invertSteering,
                    traceId = holdTraceId,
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
        val stopTraceId = activeManualHoldTraceId ?: UUID.randomUUID().toString()
        activeManualHoldTraceId = null

        _uiState.update { it.copy(activeDriveLabel = "Idle") }
        viewModelScope.launch {
            smartCarRepository.emergencyStop(effectiveWemosUrl(), traceId = stopTraceId)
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
        val stopTraceId = activeManualHoldTraceId ?: UUID.randomUUID().toString()
        activeManualHoldTraceId = null

        _uiState.update {
            it.copy(
                activeDriveLabel = "Stopped",
                telemetry = it.telemetry.copy(robotMode = RobotMode.MANUAL)
            )
        }
        viewModelScope.launch {
            val url = effectiveWemosUrl()
            val res = smartCarRepository.emergencyStop(url, traceId = stopTraceId)
            if (res.isFailure) {
                reportOperationalError(
                    dedupKey = "manual_stop",
                    title = "Perintah Stop Gagal",
                    detail = "Target: $url · Error: ${res.exceptionOrNull()?.message ?: "Wemos tidak terjangkau"}",
                    traceId = stopTraceId,
                    extraAttributes = mapOf("target_url" to url)
                )
            }
        }
    }

    fun onSelectRobotMode(mode: RobotMode) {
        activeHoldDirection = null
        manualHoldJob?.cancel()
        actionQueueJob?.cancel()
        voiceFeedbackManager.stop()
        val traceId = UUID.randomUUID().toString()

        _uiState.update {
            it.copy(
                telemetry = it.telemetry.copy(robotMode = mode),
                activeDriveLabel = if (mode == RobotMode.MANUAL) "Idle" else "${mode.label} Active"
            )
        }
        viewModelScope.launch {
            val url = effectiveWemosUrl()
            val res = smartCarRepository.setMode(url, mode, traceId = traceId)
            if (res.isFailure) {
                reportOperationalError(
                    dedupKey = "manual_mode_${mode.name.lowercase()}",
                    title = "Ubah Mode Gagal",
                    detail = "Mode: ${mode.label} · Target: $url · Error: ${res.exceptionOrNull()?.message ?: "Wemos tidak terjangkau"}",
                    traceId = traceId,
                    extraAttributes = mapOf("mode" to mode.label, "target_url" to url)
                )
            }
        }
    }

    fun onSpeedSliderChange(value: Float) {
        _uiState.update { it.copy(speedSliderValue = value, isDraggingSpeed = true) }
    }

    fun onSpeedSliderFinished() {
        val pwm = _uiState.value.speedSliderValue.roundToInt().coerceIn(100, 255)
        val traceId = UUID.randomUUID().toString()
        _uiState.update {
            it.copy(
                isDraggingSpeed = false,
                telemetry = it.telemetry.copy(speed = pwm)
            )
        }
        viewModelScope.launch {
            val url = effectiveWemosUrl()
            val res = smartCarRepository.setSpeed(url, pwm, traceId = traceId)
            if (res.isFailure) {
                reportOperationalError(
                    dedupKey = "manual_speed",
                    title = "Ubah Kecepatan Gagal",
                    detail = "PWM: $pwm · Target: $url · Error: ${res.exceptionOrNull()?.message ?: "Wemos tidak terjangkau"}",
                    traceId = traceId,
                    extraAttributes = mapOf("pwm" to pwm, "target_url" to url)
                )
            }
        }
    }

    fun onToggleLamp(on: Boolean) {
        val traceId = UUID.randomUUID().toString()
        _uiState.update { it.copy(telemetry = it.telemetry.copy(lampOn = on, autoDimOn = false)) }
        viewModelScope.launch {
            val url = effectiveWemosUrl()
            val res = smartCarRepository.setLight(url, on, traceId = traceId)
            if (res.isFailure) {
                reportOperationalError(
                    dedupKey = "manual_lamp",
                    title = "Kontrol Lampu Gagal",
                    detail = "Status: ${if (on) "Nyala" else "Mati"} · Target: $url · Error: ${res.exceptionOrNull()?.message ?: "Wemos tidak terjangkau"}",
                    traceId = traceId,
                    extraAttributes = mapOf("on" to on, "target_url" to url)
                )
            }
        }
    }

    fun onToggleAutoDim(on: Boolean) {
        val traceId = UUID.randomUUID().toString()
        _uiState.update {
            it.copy(
                telemetry = it.telemetry.copy(
                    autoDimOn = on,
                    lampOn = if (on) false else it.telemetry.lampOn
                )
            )
        }
        viewModelScope.launch {
            val url = effectiveWemosUrl()
            val res = smartCarRepository.setAutoDim(url, on, traceId = traceId)
            if (res.isFailure) {
                reportOperationalError(
                    dedupKey = "manual_autodim",
                    title = "Kontrol Auto Dim Gagal",
                    detail = "Status: ${if (on) "Aktif" else "Mati"} · Target: $url · Error: ${res.exceptionOrNull()?.message ?: "Wemos tidak terjangkau"}",
                    traceId = traceId,
                    extraAttributes = mapOf("on" to on, "target_url" to url)
                )
            }
        }
    }

    fun onOpenSettings() {
        _uiState.update { it.copy(showSettings = true, twilioTestStatus = null, datadogTestStatus = null) }
    }

    fun onCloseSettings() {
        _uiState.update { it.copy(showSettings = false) }
    }

    fun onSendTestWhatsAppAlert(draftSettings: AppSettings) {
        val coordinator = alertDeliveryCoordinator ?: return
        val normalized = draftSettings.normalized()
        viewModelScope.launch {
            settingsRepository.updateSettings(normalized)
            _uiState.update { it.copy(settings = normalized, twilioTestStatus = "Mengirim & memverifikasi ke Twilio...") }
            val outcomeMsg = when (val outcome = coordinator.sendTestAlert()) {
                is AlertTestOutcome.Delivered -> "Terkirim dan dikonfirmasi WhatsApp Twilio"
                is AlertTestOutcome.Verifying ->
                    "Diterima antrean Twilio (${outcome.sid.take(10)}), sedang cek delivery di Outbox..."
                is AlertTestOutcome.QueuedForRetry ->
                    "Gagal kirim (${outcome.reason}) · Masuk Outbox retry otomatis tiap 30 dtk"
                is AlertTestOutcome.ConfigError -> outcome.reason
            }
            _uiState.update { it.copy(twilioTestStatus = outcomeMsg) }
        }
    }

    fun onRetryOutboxAlerts() {
        val coordinator = alertDeliveryCoordinator ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(twilioTestStatus = "Mengirim ulang antrean...") }
            val msg = when (coordinator.retryAllNow()) {
                FlushOutcome.DONE -> "Antrean Outbox diproses selesai"
                FlushOutcome.NEEDS_RETRY -> "Masih gagal, terus dicoba ulang tiap 30 detik"
                FlushOutcome.SKIPPED -> "Aktifkan alert & lengkapi konfigurasi Twilio dulu"
            }
            _uiState.update { it.copy(twilioTestStatus = msg) }
        }
    }

    fun onClearSentOutboxAlerts() {
        val coordinator = alertDeliveryCoordinator ?: return
        viewModelScope.launch {
            val removed = coordinator.clearSentHistory()
            _uiState.update {
                it.copy(
                    twilioTestStatus = if (removed > 0) "$removed riwayat terkirim dibersihkan" else null
                )
            }
        }
    }

    fun onClearAllOutboxAlerts() {
        val coordinator = alertDeliveryCoordinator ?: return
        viewModelScope.launch {
            coordinator.clearAllHistory()
            _uiState.update { it.copy(twilioTestStatus = "Semua data Outbox dibersihkan") }
        }
    }

    fun onSendTestDatadogLog(draftSettings: AppSettings) {
        val pipeline = datadogLogPipeline ?: return
        val normalized = draftSettings.normalized()
        viewModelScope.launch {
            settingsRepository.updateSettings(normalized)
            pipeline.updateCachedSettings(normalized)
            _uiState.update {
                it.copy(settings = normalized, datadogTestStatus = "Mengirim tes log ke Datadog...")
            }
            val msg = when (val outcome = pipeline.sendTestLog()) {
                is DatadogTestOutcome.Accepted ->
                    "Log tes diterima Datadog (HTTP ${outcome.httpCode})"
                is DatadogTestOutcome.ConfigOrAuthError -> outcome.reason
                is DatadogTestOutcome.TransientError ->
                    "Gagal sementara (${outcome.reason})"
            }
            _uiState.update { it.copy(datadogTestStatus = msg) }
        }
    }

    fun onFlushDatadogLogs() {
        val pipeline = datadogLogPipeline ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(datadogTestStatus = "Mengirim batch log Datadog...") }
            val summary = pipeline.flushPending(ignoreBackoff = true)
            val msg = when {
                summary.error != null -> summary.error
                summary.sentInRun > 0 -> "Terkirim ${summary.sentInRun} log ke Datadog"
                else -> "Antrean Datadog kosong"
            }
            _uiState.update { it.copy(datadogTestStatus = msg) }
        }
    }

    fun onUpdateSettingsLive(updated: AppSettings) {
        val normalized = updated.normalized()
        datadogLogPipeline?.updateCachedSettings(normalized)
        val urlChanged = normalized.wemosUrl != _uiState.value.settings.wemosUrl
        if (urlChanged) {
            resolvedIpUrl = null
            consecutiveTelemetryFailures = 0
            smoothedWemosRssi = null
            smartCarRepository.disconnectWebSocket()
        }
        viewModelScope.launch {
            settingsRepository.updateSettings(normalized)
            _uiState.update { it.copy(settings = normalized) }
        }
    }

    fun onSaveSettings(updated: AppSettings) {
        val normalized = updated.normalized()
        datadogLogPipeline?.updateCachedSettings(normalized)
        val urlChanged = normalized.wemosUrl != _uiState.value.settings.wemosUrl
        if (urlChanged) {
            resolvedIpUrl = null
            consecutiveTelemetryFailures = 0
            smoothedWemosRssi = null
            smartCarRepository.disconnectWebSocket()
        }
        viewModelScope.launch {
            settingsRepository.updateSettings(normalized)
            _uiState.update { it.copy(settings = normalized, showSettings = false) }
            datadogLogPipeline?.info(
                category = "SETTINGS",
                message = "Pengaturan aplikasi disimpan",
                attributes = mapOf(
                    "ai_mode" to _uiState.value.aiMode.name,
                    "whatsapp_enabled" to normalized.whatsappAlertEnabled,
                    "datadog_enabled" to normalized.datadogEnabled,
                    "datadog_site" to normalized.datadogSite.id,
                    "datadog_min_level" to normalized.datadogMinLevel.id
                )
            )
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
        private const val RANGE_ALERT_COOLDOWN_MS = 15_000L
        private const val TELEMETRY_TRACE_INTERVAL_MS = 10_000L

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
                    voiceFeedbackManager = c.voiceFeedbackManager,
                    alertDeliveryCoordinator = c.alertDeliveryCoordinator,
                    datadogLogPipeline = c.datadogLogPipeline
                ) as T
            }
        }
    }
}
