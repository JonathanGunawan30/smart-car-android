package com.jonathangunawan.smartcar.data.repository

import com.jonathangunawan.smartcar.data.local.AlertOutboxStore
import com.jonathangunawan.smartcar.data.remote.TwilioWhatsAppClient
import com.jonathangunawan.smartcar.domain.model.AlertChannel
import com.jonathangunawan.smartcar.domain.model.AlertDeliveryStatus
import com.jonathangunawan.smartcar.domain.model.AlertOutboxRecord
import com.jonathangunawan.smartcar.domain.model.AlertOutboxStats
import com.jonathangunawan.smartcar.domain.model.AlertSeverity
import com.jonathangunawan.smartcar.domain.model.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class FlushOutcome {
    DONE,
    NEEDS_RETRY,
    SKIPPED
}

sealed interface AlertTestOutcome {
    data class Delivered(val sid: String) : AlertTestOutcome
    data class QueuedForRetry(val reason: String) : AlertTestOutcome
    data class ConfigError(val reason: String) : AlertTestOutcome
}

/**
 * Mengoordinasikan antrean persisten Outbox (Store-and-Forward) ke WhatsApp Twilio.
 * Saat gagal kirim / offline, backoff bertahap 10s -> 20s -> 40s lalu mentok di 60 detik
 * dan terus mencoba ulang setiap 60 detik tanpa pernah berstatus dead-letter.
 */
class AlertDeliveryCoordinator(
    private val outboxStore: AlertOutboxStore,
    private val twilioClient: TwilioWhatsAppClient,
    private val settingsProvider: suspend () -> AppSettings,
    private val scheduleBackgroundFlush: (delayMs: Long, forceReplace: Boolean) -> Unit,
    private val baseUrlOverride: String? = null,
    private val timeProvider: () -> Long = { System.currentTimeMillis() },
    private val dedupCooldownMs: Long = DEFAULT_DEDUP_COOLDOWN_MS,
    private val enableForegroundRetryLoop: Boolean = true
) {
    private val flushMutex = Mutex()
    private val retryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var foregroundRetryJob: Job? = null

    val outboxStats: StateFlow<AlertOutboxStats>
        get() = outboxStore.stats

    val outboxRecords: StateFlow<List<AlertOutboxRecord>>
        get() = outboxStore.records

    suspend fun reportError(
        dedupKey: String,
        title: String,
        detail: String,
        bypassCooldown: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        val settings = settingsProvider()
        if (!settings.whatsappAlertEnabled || !settings.isTwilioConfigured) {
            return@withContext false
        }

        val now = timeProvider()
        if (!bypassCooldown) {
            val lastCreated = outboxStore.getLastCreatedAtMs(dedupKey, AlertChannel.WHATSAPP_TWILIO)
            if (lastCreated != null && now - lastCreated < dedupCooldownMs) {
                return@withContext false
            }
        }

        val formattedTime = formatTimestamp(now)
        val formattedTitle = "[SMART CAR ERROR] $title"
        val formattedBody = "Waktu: $formattedTime\nDetail: $detail"

        outboxStore.enqueue(
            AlertOutboxRecord(
                dedupKey = dedupKey,
                channel = AlertChannel.WHATSAPP_TWILIO,
                severity = AlertSeverity.ERROR,
                title = formattedTitle,
                body = formattedBody,
                status = AlertDeliveryStatus.PENDING,
                createdAtMs = now,
                updatedAtMs = now
            )
        )

        flushPending(ignoreBackoffWindow = false)
        true
    }

    suspend fun sendTestAlert(): AlertTestOutcome = withContext(Dispatchers.IO) {
        val settings = settingsProvider()
        if (!settings.isTwilioConfigured) {
            return@withContext AlertTestOutcome.ConfigError(
                "Lengkapi Account SID, Auth Token, From, dan To terlebih dahulu"
            )
        }

        val now = timeProvider()
        val formattedTime = formatTimestamp(now)
        val rowId = outboxStore.enqueue(
            AlertOutboxRecord(
                dedupKey = "manual_test",
                channel = AlertChannel.WHATSAPP_TWILIO,
                severity = AlertSeverity.ERROR,
                title = "[SMART CAR TEST] Alert Error WhatsApp",
                body = "Waktu: $formattedTime\nStatus: Simulasi error berhasil masuk Outbox & terhubung ke Twilio.",
                status = AlertDeliveryStatus.PENDING,
                createdAtMs = now,
                updatedAtMs = now
            )
        )

        flushPendingInternal(
            settings = settings,
            ignoreBackoffWindow = true,
            forceSendWhenDisabled = true,
            scheduleWorkerOnRetry = true
        )

        val stats = outboxStore.stats.value
        val stillQueued = outboxStore.getDueRecords(Long.MAX_VALUE, limit = 50).any { it.id == rowId }
        if (!stillQueued) {
            AlertTestOutcome.Delivered(sid = "sent")
        } else {
            AlertTestOutcome.QueuedForRetry(
                stats.lastError ?: "Belum terkirim; terus dicoba ulang tiap maks 60 detik"
            )
        }
    }

    suspend fun retryAllNow(): FlushOutcome = withContext(Dispatchers.IO) {
        outboxStore.retryDeadLetters(timeProvider())
        flushPending(ignoreBackoffWindow = true, scheduleWorkerOnRetry = true)
    }

    suspend fun clearSentHistory(): Int = withContext(Dispatchers.IO) {
        outboxStore.clearSent()
    }

    suspend fun clearAllHistory() = withContext(Dispatchers.IO) {
        foregroundRetryJob?.cancel()
        foregroundRetryJob = null
        outboxStore.clearAll()
    }

    suspend fun flushPending(
        ignoreBackoffWindow: Boolean = false,
        scheduleWorkerOnRetry: Boolean = true
    ): FlushOutcome =
        withContext(Dispatchers.IO) {
            val settings = settingsProvider()
            flushPendingInternal(
                settings = settings,
                ignoreBackoffWindow = ignoreBackoffWindow,
                forceSendWhenDisabled = false,
                scheduleWorkerOnRetry = scheduleWorkerOnRetry
            )
        }

    fun computeNextDelayMs(): Long {
        val earliestAt = outboxStore.getEarliestNextRetryAtMs() ?: return BASE_RETRY_DELAY_MS
        val remaining = earliestAt - timeProvider()
        return remaining.coerceIn(MIN_SCHEDULE_DELAY_MS, MAX_RETRY_DELAY_MS)
    }

    private suspend fun flushPendingInternal(
        settings: AppSettings,
        ignoreBackoffWindow: Boolean,
        forceSendWhenDisabled: Boolean,
        scheduleWorkerOnRetry: Boolean
    ): FlushOutcome {
        val (outcome, nextDelayMs) = flushMutex.withLock {
            if ((!settings.whatsappAlertEnabled && !forceSendWhenDisabled) || !settings.isTwilioConfigured) {
                return@withLock FlushOutcome.SKIPPED to null
            }

            val now = timeProvider()
            val dueThreshold = if (ignoreBackoffWindow) Long.MAX_VALUE else now
            val records = outboxStore.getDueRecords(dueThreshold)

            for (record in records) {
                val sendResult = twilioClient.sendWhatsAppMessage(
                    settings = settings,
                    title = record.title,
                    bodyText = record.body,
                    baseUrlOverride = baseUrlOverride
                )
                val attemptNow = timeProvider()
                if (sendResult.isSuccess) {
                    outboxStore.markSent(record.id, attemptNow)
                } else {
                    val err = sendResult.exceptionOrNull()
                    val nextAttempt = record.attemptCount + 1
                    val backoffMs = computeBackoffMs(nextAttempt)
                    outboxStore.markFailedAttempt(
                        id = record.id,
                        attemptCount = nextAttempt,
                        nextRetryAtMs = attemptNow + backoffMs,
                        error = err?.message ?: "Pengiriman gagal",
                        deadLetter = false,
                        nowMs = attemptNow
                    )
                }
            }

            val hasRemaining = outboxStore.stats.value.activeQueueCount > 0 ||
                outboxStore.stats.value.deadLetterCount > 0
            if (hasRemaining) {
                FlushOutcome.NEEDS_RETRY to computeNextDelayMs()
            } else {
                FlushOutcome.DONE to null
            }
        }

        if (outcome == FlushOutcome.NEEDS_RETRY && nextDelayMs != null) {
            if (scheduleWorkerOnRetry) {
                scheduleBackgroundFlush(nextDelayMs, false)
            }
            scheduleForegroundRetry(nextDelayMs)
        } else if (outcome == FlushOutcome.DONE) {
            foregroundRetryJob?.cancel()
            foregroundRetryJob = null
        }

        return outcome
    }

    private fun scheduleForegroundRetry(delayMs: Long) {
        if (!enableForegroundRetryLoop) return
        foregroundRetryJob?.cancel()
        foregroundRetryJob = retryScope.launch {
            delay(delayMs.coerceIn(MIN_SCHEDULE_DELAY_MS, MAX_RETRY_DELAY_MS))
            flushPending(ignoreBackoffWindow = false)
        }
    }

    private fun computeBackoffMs(attemptCount: Int): Long {
        val shift = (attemptCount - 1).coerceIn(0, 3)
        return minOf(BASE_RETRY_DELAY_MS * (1L shl shift), MAX_RETRY_DELAY_MS)
    }

    private fun formatTimestamp(epochMs: Long): String {
        val formatter = SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault())
        return formatter.format(Date(epochMs))
    }

    companion object {
        const val DEFAULT_DEDUP_COOLDOWN_MS = 5_000L
        const val BASE_RETRY_DELAY_MS = 10_000L
        const val MAX_RETRY_DELAY_MS = 60_000L
        private const val MIN_SCHEDULE_DELAY_MS = 1_000L
    }
}
