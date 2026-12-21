package com.jonathangunawan.smartcar.data.repository

import com.jonathangunawan.smartcar.data.remote.DatadogIntakeException
import com.jonathangunawan.smartcar.data.remote.DatadogLogsClient
import com.jonathangunawan.smartcar.domain.model.AppLogEntry
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.DatadogPipelineStats
import com.jonathangunawan.smartcar.domain.model.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface DatadogTestOutcome {
    data class Accepted(val httpCode: Int) : DatadogTestOutcome
    data class ConfigOrAuthError(val reason: String) : DatadogTestOutcome
    data class TransientError(val reason: String) : DatadogTestOutcome
}

data class DatadogFlushSummary(
    val sentInRun: Int,
    val remainingQueued: Int,
    val error: String? = null
)

/**
 * Pipeline log Datadog yang sepenuhnya terpisah dari Outbox Alert WhatsApp (Twilio).
 * Memakai bounded in-memory ring buffer dan batch uploader periodik sehingga gangguan
 * pada Twilio maupun Datadog tidak pernah saling memblokir.
 */
class DatadogLogPipeline(
    private val logsClient: DatadogLogsClient,
    private val settingsProvider: suspend () -> AppSettings,
    private val intakeUrlOverride: String? = null,
    private val timeProvider: () -> Long = { System.currentTimeMillis() },
    private val enableAutoFlush: Boolean = true
) {
    private val queueLock = Any()
    private val flushMutex = Mutex()
    private val buffer = ArrayDeque<AppLogEntry>()
    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val sessionId: String = UUID.randomUUID().toString()

    private var nextEntryId = 1L
    private var sentCount = 0L
    private var droppedCount = 0L
    private var lastStatusMessage: String? = null
    private var lastError: String? = null
    private var lastSentAtMs: Long? = null
    private var nextAllowedAttemptMs = 0L
    private var scheduledFlushJob: Job? = null
    private val scheduleLock = Any()

    @Volatile
    private var cachedSettings: AppSettings? = null

    private val _stats = MutableStateFlow(DatadogPipelineStats())
    val stats: StateFlow<DatadogPipelineStats> = _stats.asStateFlow()

    fun updateCachedSettings(settings: AppSettings) {
        cachedSettings = settings
        if (!settings.datadogEnabled) {
            synchronized(queueLock) {
                buffer.clear()
                publishStatsLocked()
            }
        }
    }

    fun trace(category: String, message: String, attributes: Map<String, Any?> = emptyMap()) =
        log(LogLevel.TRACE, category, message, attributes)

    fun debug(category: String, message: String, attributes: Map<String, Any?> = emptyMap()) =
        log(LogLevel.DEBUG, category, message, attributes)

    fun info(category: String, message: String, attributes: Map<String, Any?> = emptyMap()) =
        log(LogLevel.INFO, category, message, attributes)

    fun warn(category: String, message: String, attributes: Map<String, Any?> = emptyMap()) =
        log(LogLevel.WARN, category, message, attributes)

    fun error(category: String, message: String, attributes: Map<String, Any?> = emptyMap()) =
        log(LogLevel.ERROR, category, message, attributes)

    fun log(
        level: LogLevel,
        category: String,
        message: String,
        attributes: Map<String, Any?> = emptyMap()
    ) {
        val known = cachedSettings
        if (known != null) {
            if (!known.datadogEnabled || !known.isDatadogConfigured) return
            if (level.priority < known.datadogMinLevel.priority) return
        }

        val enrichedAttributes = buildMap<String, Any?> {
            put("session_id", sessionId)
            put("event_id", UUID.randomUUID().toString())
            putAll(attributes)
        }

        val shouldFlushImmediately: Boolean
        synchronized(queueLock) {
            if (buffer.size >= MAX_QUEUE_SIZE) {
                buffer.removeFirst()
                droppedCount++
            }
            buffer.addLast(
                AppLogEntry(
                    id = nextEntryId++,
                    timestampMs = timeProvider(),
                    level = level,
                    category = category,
                    message = message,
                    attributes = enrichedAttributes
                )
            )
            shouldFlushImmediately = buffer.size >= BATCH_TRIGGER_SIZE && timeProvider() >= nextAllowedAttemptMs
            publishStatsLocked()
        }

        if (enableAutoFlush) {
            if (shouldFlushImmediately) {
                synchronized(scheduleLock) {
                    scheduledFlushJob?.cancel()
                    scheduledFlushJob = null
                }
                workerScope.launch { flushPending(ignoreBackoff = false) }
            } else {
                scheduleDelayedFlushIfNeeded()
            }
        }
    }

    suspend fun flushPending(ignoreBackoff: Boolean = true): DatadogFlushSummary =
        withContext(Dispatchers.IO) {
            flushMutex.withLock {
                val settings = settingsProvider().also { cachedSettings = it }
                if (!settings.datadogEnabled) {
                    synchronized(queueLock) {
                        buffer.clear()
                        publishStatsLocked()
                    }
                    return@withLock DatadogFlushSummary(sentInRun = 0, remainingQueued = 0)
                }
                if (!settings.isDatadogConfigured) {
                    return@withLock DatadogFlushSummary(
                        sentInRun = 0,
                        remainingQueued = synchronized(queueLock) { buffer.size },
                        error = "Datadog API Key belum diisi"
                    )
                }

                val now = timeProvider()
                if (!ignoreBackoff && now < nextAllowedAttemptMs) {
                    val remaining = synchronized(queueLock) { buffer.size }
                    if (enableAutoFlush && remaining > 0) {
                        scheduleDelayedFlushIfNeeded(
                            delayMs = (nextAllowedAttemptMs - now).coerceAtLeast(1_000L)
                        )
                    }
                    return@withLock DatadogFlushSummary(
                        sentInRun = 0,
                        remainingQueued = remaining,
                        error = lastError
                    )
                }

                var sentTotal = 0
                while (true) {
                    val batch = synchronized(queueLock) {
                        val list = mutableListOf<AppLogEntry>()
                        while (buffer.isNotEmpty() && list.size < MAX_BATCH_SIZE) {
                            val item = buffer.removeFirst()
                            if (item.level.priority >= settings.datadogMinLevel.priority) {
                                list.add(item)
                            }
                        }
                        list
                    }
                    if (batch.isEmpty()) {
                        synchronized(queueLock) { publishStatsLocked() }
                        return@withLock DatadogFlushSummary(sentInRun = sentTotal, remainingQueued = 0)
                    }

                    val res = logsClient.sendBatch(settings, batch, intakeUrlOverride)
                    val attemptNow = timeProvider()
                    if (res.isSuccess) {
                        val accepted = res.getOrThrow().acceptedCount
                        sentTotal += accepted
                        synchronized(queueLock) {
                            sentCount += accepted
                            lastError = null
                            lastStatusMessage = "Terkirim ${res.getOrThrow().httpCode} Accepted"
                            lastSentAtMs = attemptNow
                            nextAllowedAttemptMs = 0L
                            publishStatsLocked()
                        }
                    } else {
                        val err = res.exceptionOrNull()
                        val isRetryable = (err as? DatadogIntakeException)?.isRetryable ?: false
                        val errMsg = err?.message ?: "Gagal mengirim batch log ke Datadog"
                        synchronized(queueLock) {
                            if (isRetryable) {
                                for (i in batch.indices.reversed()) {
                                    if (buffer.size < MAX_QUEUE_SIZE) {
                                        buffer.addFirst(batch[i])
                                    } else {
                                        droppedCount++
                                    }
                                }
                            } else {
                                droppedCount += batch.size
                            }
                            lastError = errMsg
                            lastStatusMessage = errMsg
                            nextAllowedAttemptMs = attemptNow + RETRY_BACKOFF_MS
                            publishStatsLocked()
                        }
                        if (enableAutoFlush) {
                            scheduleDelayedFlushIfNeeded(delayMs = RETRY_BACKOFF_MS)
                        }
                        return@withLock DatadogFlushSummary(
                            sentInRun = sentTotal,
                            remainingQueued = synchronized(queueLock) { buffer.size },
                            error = errMsg
                        )
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                DatadogFlushSummary(sentInRun = sentTotal, remainingQueued = 0)
            }
        }

    suspend fun sendTestLog(): DatadogTestOutcome = withContext(Dispatchers.IO) {
        val settings = settingsProvider().also { cachedSettings = it }
        if (!settings.isDatadogConfigured) {
            return@withContext DatadogTestOutcome.ConfigOrAuthError(
                "Lengkapi Datadog API Key terlebih dahulu"
            )
        }

        val now = timeProvider()
        val testTraceId = UUID.randomUUID().toString()
        val testEventId = UUID.randomUUID().toString()
        val testEntry = AppLogEntry(
            id = 0L,
            timestampMs = now,
            level = LogLevel.INFO,
            category = "DATADOG_TEST",
            message = "Tes kirim log dari Smart Car Android (trace=${testTraceId.take(8)})",
            attributes = mapOf(
                "session_id" to sessionId,
                "trace_id" to testTraceId,
                "event_id" to testEventId,
                "site" to settings.datadogSite.host,
                "min_level" to settings.datadogMinLevel.id
            )
        )

        val result = logsClient.sendBatch(settings, listOf(testEntry), intakeUrlOverride)
        val finishNow = timeProvider()
        if (result.isSuccess) {
            val code = result.getOrThrow().httpCode
            synchronized(queueLock) {
                sentCount++
                lastError = null
                lastStatusMessage = "Tes sukses (HTTP $code Accepted)"
                lastSentAtMs = finishNow
                nextAllowedAttemptMs = 0L
                publishStatsLocked()
            }
            DatadogTestOutcome.Accepted(code)
        } else {
            val err = result.exceptionOrNull()
            val retryable = (err as? DatadogIntakeException)?.isRetryable ?: false
            val msg = err?.message ?: "Gagal mengirim tes log ke Datadog"
            synchronized(queueLock) {
                lastError = msg
                lastStatusMessage = msg
                publishStatsLocked()
            }
            if (retryable) {
                DatadogTestOutcome.TransientError(msg)
            } else {
                DatadogTestOutcome.ConfigOrAuthError(msg)
            }
        }
    }

    private fun scheduleDelayedFlushIfNeeded(delayMs: Long = FLUSH_INTERVAL_MS) {
        if (!enableAutoFlush) return
        synchronized(scheduleLock) {
            if (scheduledFlushJob?.isActive == true) return
            scheduledFlushJob = workerScope.launch {
                delay(delayMs.coerceAtLeast(250L))
                synchronized(scheduleLock) {
                    scheduledFlushJob = null
                }
                flushPending(ignoreBackoff = false)
            }
        }
    }

    private fun publishStatsLocked() {
        _stats.value = DatadogPipelineStats(
            sentCount = sentCount,
            queuedCount = buffer.size,
            droppedCount = droppedCount,
            lastStatusMessage = lastStatusMessage,
            lastError = lastError,
            lastSentAtMs = lastSentAtMs
        )
    }

    companion object {
        const val MAX_QUEUE_SIZE = 300
        const val BATCH_TRIGGER_SIZE = 10
        const val MAX_BATCH_SIZE = 40
        const val FLUSH_INTERVAL_MS = 4_000L
        const val RETRY_BACKOFF_MS = 10_000L
    }
}
