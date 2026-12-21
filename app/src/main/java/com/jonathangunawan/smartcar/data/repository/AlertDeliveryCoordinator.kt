package com.jonathangunawan.smartcar.data.repository

import com.jonathangunawan.smartcar.data.local.AlertOutboxStore
import com.jonathangunawan.smartcar.data.remote.TwilioDeliveryException
import com.jonathangunawan.smartcar.data.remote.TwilioSendResult
import com.jonathangunawan.smartcar.data.remote.TwilioWhatsAppClient
import com.jonathangunawan.smartcar.domain.model.AlertChannel
import com.jonathangunawan.smartcar.domain.model.AlertDeliveryStatus
import com.jonathangunawan.smartcar.domain.model.AlertOutboxRecord
import com.jonathangunawan.smartcar.domain.model.AlertOutboxStats
import com.jonathangunawan.smartcar.domain.model.AlertSeverity
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.LogLevel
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
import java.util.UUID

enum class FlushOutcome {
    DONE,
    NEEDS_RETRY,
    SKIPPED
}

sealed interface AlertTestOutcome {
    data class Delivered(val sid: String) : AlertTestOutcome
    data class Verifying(val sid: String, val note: String) : AlertTestOutcome
    data class QueuedForRetry(val reason: String) : AlertTestOutcome
    data class ConfigError(val reason: String) : AlertTestOutcome
}

/**
 * Mengoordinasikan antrean persisten Outbox (Store-and-Forward) ke WhatsApp Twilio.
 * Memverifikasi status aktual pengiriman Message SID di Twilio (`queued` -> `delivered` vs `failed`/`63015`)
 * sehingga kegagalan asinkron tetap masuk antrean retry tetap tiap 30 detik.
 */
class AlertDeliveryCoordinator(
    private val outboxStore: AlertOutboxStore,
    private val twilioClient: TwilioWhatsAppClient,
    private val settingsProvider: suspend () -> AppSettings,
    private val scheduleBackgroundFlush: (delayMs: Long, forceReplace: Boolean) -> Unit,
    private val baseUrlOverride: String? = null,
    private val timeProvider: () -> Long = { System.currentTimeMillis() },
    private val dedupCooldownMs: Long = DEFAULT_DEDUP_COOLDOWN_MS,
    private val enableForegroundRetryLoop: Boolean = true,
    private val statusPollDelaysMs: List<Long> = DEFAULT_STATUS_POLL_DELAYS_MS,
    private val onEventLog: ((LogLevel, String, String, Map<String, Any?>) -> Unit)? = null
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
        bypassCooldown: Boolean = false,
        alertId: String = UUID.randomUUID().toString(),
        traceId: String = ""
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
        val formattedBody = buildAlertBody(
            alertId = alertId,
            traceId = traceId,
            formattedTime = formattedTime,
            detailLabel = "Detail",
            detailText = detail
        )

        outboxStore.enqueue(
            AlertOutboxRecord(
                dedupKey = dedupKey,
                channel = AlertChannel.WHATSAPP_TWILIO,
                severity = AlertSeverity.ERROR,
                title = formattedTitle,
                body = formattedBody,
                status = AlertDeliveryStatus.PENDING,
                createdAtMs = now,
                updatedAtMs = now,
                alertId = alertId,
                traceId = traceId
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
        val alertId = UUID.randomUUID().toString()
        val traceId = UUID.randomUUID().toString()
        val rowId = outboxStore.enqueue(
            AlertOutboxRecord(
                dedupKey = "manual_test",
                channel = AlertChannel.WHATSAPP_TWILIO,
                severity = AlertSeverity.ERROR,
                title = "[SMART CAR TEST] Alert Error WhatsApp",
                body = buildAlertBody(
                    alertId = alertId,
                    traceId = traceId,
                    formattedTime = formattedTime,
                    detailLabel = "Status",
                    detailText = "Tes pengiriman alert WhatsApp melalui antrean Outbox Smart Car."
                ),
                status = AlertDeliveryStatus.PENDING,
                createdAtMs = now,
                updatedAtMs = now,
                alertId = alertId,
                traceId = traceId
            )
        )

        flushPendingInternal(
            settings = settings,
            ignoreBackoffWindow = true,
            forceSendWhenDisabled = true,
            scheduleWorkerOnRetry = true
        )

        val recordAfterFlush = outboxStore.records.value.firstOrNull { it.id == rowId }
            ?: outboxStore.getDueRecords(Long.MAX_VALUE, limit = 50).firstOrNull { it.id == rowId }
        val stats = outboxStore.stats.value

        when {
            recordAfterFlush == null || recordAfterFlush.status == AlertDeliveryStatus.SENT -> {
                AlertTestOutcome.Delivered(sid = recordAfterFlush?.twilioSid ?: "sent")
            }
            recordAfterFlush.status == AlertDeliveryStatus.VERIFYING -> {
                val sid = recordAfterFlush.twilioSid.orEmpty()
                AlertTestOutcome.Verifying(
                    sid = sid,
                    note = recordAfterFlush.lastError ?: "Menunggu konfirmasi delivery dari Twilio"
                )
            }
            else -> {
                val rawReason = recordAfterFlush.lastError
                    ?: stats.lastError
                    ?: "Belum terkirim; terus dicoba ulang tiap 30 detik"
                val reason = if (!settings.whatsappAlertEnabled) {
                    "$rawReason · Aktifkan toggle Kirim error ke WhatsApp agar scheduler retry berjalan"
                } else {
                    rawReason
                }
                AlertTestOutcome.QueuedForRetry(reason)
            }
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
        val earliestAt = outboxStore.getEarliestNextRetryAtMs() ?: return FIXED_RETRY_INTERVAL_MS
        val remaining = earliestAt - timeProvider()
        return remaining.coerceIn(MIN_SCHEDULE_DELAY_MS, FIXED_RETRY_INTERVAL_MS)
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
                if (!record.twilioSid.isNullOrBlank()) {
                    verifyExistingMessage(record, settings)
                } else {
                    sendAndVerifyRecord(record, settings)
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

    private suspend fun sendAndVerifyRecord(
        record: AlertOutboxRecord,
        settings: AppSettings
    ) {
        val sendResult = twilioClient.sendWhatsAppMessage(
            settings = settings,
            title = record.title,
            bodyText = record.body,
            baseUrlOverride = baseUrlOverride
        )
        val postNow = timeProvider()

        if (sendResult.isFailure) {
            markFailedWithBackoff(
                record = record,
                errorMsg = sendResult.exceptionOrNull()?.message ?: "Pengiriman gagal",
                nowMs = postNow
            )
            return
        }

        val postResult = sendResult.getOrThrow()
        if (postResult.isConfirmedDelivered) {
            outboxStore.markSent(record.id, postNow)
            logOutboxEvent(
                level = LogLevel.INFO,
                record = record,
                message = "Alert WhatsApp terkirim langsung",
                extra = mapOf("sid" to postResult.sid, "attempt" to (record.attemptCount + 1))
            )
            return
        }

        if (postResult.sid.isBlank()) {
            outboxStore.markSent(record.id, postNow)
            logOutboxEvent(
                level = LogLevel.INFO,
                record = record,
                message = "Alert WhatsApp diterima Twilio",
                extra = mapOf("attempt" to (record.attemptCount + 1))
            )
            return
        }

        var latestStatus = postResult
        for (pollDelayMs in statusPollDelaysMs) {
            if (pollDelayMs > 0L) {
                delay(pollDelayMs)
            }
            val fetchResult = twilioClient.fetchMessageStatus(
                settings = settings,
                messageSid = postResult.sid,
                baseUrlOverride = baseUrlOverride
            )
            val checkNow = timeProvider()
            if (fetchResult.isSuccess) {
                latestStatus = fetchResult.getOrThrow()
                if (latestStatus.isConfirmedDelivered) {
                    outboxStore.markSent(record.id, checkNow)
                    logOutboxEvent(
                        level = LogLevel.INFO,
                        record = record,
                        message = "Alert WhatsApp terkonfirmasi terkirim",
                        extra = mapOf(
                            "sid" to postResult.sid,
                            "twilio_status" to latestStatus.status,
                            "attempt" to (record.attemptCount + 1)
                        )
                    )
                    return
                }
                if (latestStatus.isTerminalFailure) {
                    markFailedWithBackoff(
                        record = record,
                        errorMsg = TwilioWhatsAppClient.formatDeliveryFailureReason(latestStatus),
                        nowMs = checkNow
                    )
                    return
                }
            } else {
                val err = fetchResult.exceptionOrNull() as? TwilioDeliveryException
                if (err != null && !err.isRetryable) {
                    markFailedWithBackoff(
                        record = record,
                        errorMsg = err.message ?: "Verifikasi Twilio gagal",
                        nowMs = checkNow
                    )
                    return
                }
                break
            }
        }

        val checkNow = timeProvider()
        outboxStore.markAwaitingConfirmation(
            id = record.id,
            twilioSid = postResult.sid,
            sidCreatedAtMs = postNow,
            nextCheckAtMs = checkNow + VERIFY_POLL_DELAY_MS,
            note = formatAwaitingNote(latestStatus),
            nowMs = checkNow
        )
        logOutboxEvent(
            level = LogLevel.DEBUG,
            record = record,
            message = "Menunggu konfirmasi delivery Twilio (sid=${postResult.sid})",
            extra = mapOf("sid" to postResult.sid, "twilio_status" to latestStatus.status)
        )
    }

    private suspend fun verifyExistingMessage(
        record: AlertOutboxRecord,
        settings: AppSettings
    ) {
        val sid = record.twilioSid ?: return
        val fetchResult = twilioClient.fetchMessageStatus(
            settings = settings,
            messageSid = sid,
            baseUrlOverride = baseUrlOverride
        )
        val checkNow = timeProvider()

        if (fetchResult.isSuccess) {
            val statusRes = fetchResult.getOrThrow()
            val sidAgeMs = (checkNow - record.twilioSidCreatedAtMs).coerceAtLeast(0L)
            when {
                statusRes.isConfirmedDelivered -> {
                    outboxStore.markSent(record.id, checkNow)
                    logOutboxEvent(
                        level = LogLevel.INFO,
                        record = record,
                        message = "Verifikasi Twilio sukses terkirim (sid=$sid)",
                        extra = mapOf("sid" to sid, "twilio_status" to statusRes.status)
                    )
                }
                statusRes.isTerminalFailure -> {
                    markFailedWithBackoff(
                        record = record,
                        errorMsg = TwilioWhatsAppClient.formatDeliveryFailureReason(statusRes),
                        nowMs = checkNow
                    )
                }
                statusRes.isSentToChannel && sidAgeMs >= SENT_HANDOFF_GRACE_MS -> {
                    // Sudah diteruskan ke server Meta WhatsApp tanpa ditolak (>25 dtk) -> tandai terkirim
                    outboxStore.markSent(record.id, checkNow)
                    logOutboxEvent(
                        level = LogLevel.INFO,
                        record = record,
                        message = "Alert diterima WhatsApp Meta tanpa penolakan (sid=$sid)",
                        extra = mapOf("sid" to sid, "twilio_status" to statusRes.status)
                    )
                }
                sidAgeMs >= QUEUED_STUCK_TIMEOUT_MS -> {
                    markFailedWithBackoff(
                        record = record,
                        errorMsg = "Konfirmasi status Twilio melebihi batas waktu (${statusRes.status})",
                        nowMs = checkNow
                    )
                }
                else -> {
                    outboxStore.markAwaitingConfirmation(
                        id = record.id,
                        twilioSid = sid,
                        sidCreatedAtMs = record.twilioSidCreatedAtMs,
                        nextCheckAtMs = checkNow + VERIFY_POLL_DELAY_MS,
                        note = formatAwaitingNote(statusRes),
                        nowMs = checkNow
                    )
                }
            }
        } else {
            val err = fetchResult.exceptionOrNull() as? TwilioDeliveryException
            val sidAgeMs = (checkNow - record.twilioSidCreatedAtMs).coerceAtLeast(0L)
            if ((err != null && !err.isRetryable) || sidAgeMs >= QUEUED_STUCK_TIMEOUT_MS) {
                markFailedWithBackoff(
                    record = record,
                    errorMsg = err?.message ?: "Verifikasi status Twilio gagal",
                    nowMs = checkNow
                )
            } else {
                outboxStore.markAwaitingConfirmation(
                    id = record.id,
                    twilioSid = sid,
                    sidCreatedAtMs = record.twilioSidCreatedAtMs,
                    nextCheckAtMs = checkNow + VERIFY_POLL_DELAY_MS,
                    note = err?.message ?: "Menunggu konfirmasi Twilio...",
                    nowMs = checkNow
                )
            }
        }
    }

    private fun markFailedWithBackoff(
        record: AlertOutboxRecord,
        errorMsg: String,
        nowMs: Long
    ) {
        val nextAttempt = record.attemptCount + 1
        val backoffMs = computeBackoffMs(nextAttempt)
        outboxStore.markFailedAttempt(
            id = record.id,
            attemptCount = nextAttempt,
            nextRetryAtMs = nowMs + backoffMs,
            error = errorMsg,
            deadLetter = false,
            nowMs = nowMs
        )
        logOutboxEvent(
            level = LogLevel.WARN,
            record = record,
            message = "Kirim alert WA gagal (attempt=$nextAttempt), retry 30 detik: $errorMsg",
            extra = mapOf(
                "attempt" to nextAttempt,
                "retry_in_ms" to backoffMs,
                "reason" to errorMsg
            )
        )
    }

    private fun logOutboxEvent(
        level: LogLevel,
        record: AlertOutboxRecord,
        message: String,
        extra: Map<String, Any?> = emptyMap()
    ) {
        val attrs = buildMap<String, Any?> {
            put("dedup_key", record.dedupKey)
            put("outbox_row_id", record.id)
            if (record.alertId.isNotBlank()) put("alert_id", record.alertId)
            if (record.traceId.isNotBlank()) put("trace_id", record.traceId)
            putAll(extra)
        }
        onEventLog?.invoke(level, "TWILIO_OUTBOX", message, attrs)
    }

    private fun buildAlertBody(
        alertId: String,
        traceId: String,
        formattedTime: String,
        detailLabel: String,
        detailText: String
    ): String = buildString {
        if (alertId.isNotBlank()) {
            appendLine("ID: $alertId")
        }
        if (traceId.isNotBlank()) {
            appendLine("Trace: $traceId")
        }
        appendLine("Waktu: $formattedTime")
        append("$detailLabel: $detailText")
    }

    private fun formatAwaitingNote(result: TwilioSendResult): String {
        return "Status Twilio: ${result.status} · Mengecek delivery WhatsApp"
    }

    private fun scheduleForegroundRetry(delayMs: Long) {
        if (!enableForegroundRetryLoop) return
        foregroundRetryJob?.cancel()
        foregroundRetryJob = retryScope.launch {
            delay(delayMs.coerceIn(MIN_SCHEDULE_DELAY_MS, FIXED_RETRY_INTERVAL_MS))
            flushPending(ignoreBackoffWindow = false)
        }
    }

    private fun computeBackoffMs(@Suppress("UNUSED_PARAMETER") attemptCount: Int): Long {
        return FIXED_RETRY_INTERVAL_MS
    }

    private fun formatTimestamp(epochMs: Long): String {
        val formatter = SimpleDateFormat(AlertOutboxRecord.TIMESTAMP_PATTERN, Locale.getDefault())
        return formatter.format(Date(epochMs))
    }

    companion object {
        const val DEFAULT_DEDUP_COOLDOWN_MS = 1_500L
        const val FIXED_RETRY_INTERVAL_MS = 30_000L
        const val VERIFY_POLL_DELAY_MS = 5_000L
        const val SENT_HANDOFF_GRACE_MS = 25_000L
        const val QUEUED_STUCK_TIMEOUT_MS = 90_000L
        private const val MIN_SCHEDULE_DELAY_MS = 1_000L
        val DEFAULT_STATUS_POLL_DELAYS_MS = listOf(800L, 1_500L)
    }
}
