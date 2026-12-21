package com.jonathangunawan.smartcar.domain.model

import androidx.compose.runtime.Immutable

enum class AlertChannel(val id: String) {
    WHATSAPP_TWILIO("whatsapp_twilio");

    companion object {
        fun fromId(id: String?): AlertChannel =
            entries.firstOrNull { it.id == id } ?: WHATSAPP_TWILIO
    }
}

enum class AlertSeverity(val label: String) {
    ERROR("ERROR")
}

enum class AlertDeliveryStatus(val id: String) {
    PENDING("PENDING"),
    VERIFYING("VERIFYING"),
    RETRYING("RETRYING"),
    SENT("SENT"),
    DEAD_LETTER("DEAD_LETTER");

    companion object {
        fun fromId(id: String?): AlertDeliveryStatus =
            entries.firstOrNull { it.id == id } ?: PENDING
    }
}

data class AlertOutboxRecord(
    val id: Long = 0L,
    val dedupKey: String,
    val channel: AlertChannel = AlertChannel.WHATSAPP_TWILIO,
    val severity: AlertSeverity = AlertSeverity.ERROR,
    val title: String,
    val body: String,
    val status: AlertDeliveryStatus = AlertDeliveryStatus.PENDING,
    val attemptCount: Int = 0,
    val nextRetryAtMs: Long = 0L,
    val lastError: String? = null,
    val twilioSid: String? = null,
    val twilioSidCreatedAtMs: Long = 0L,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val alertId: String = "",
    val traceId: String = ""
) {
    companion object {
        const val TIMESTAMP_PATTERN = "dd MMM yyyy HH:mm:ss"
    }
}

@Immutable
data class AlertOutboxStats(
    val pendingCount: Int = 0,
    val verifyingCount: Int = 0,
    val retryingCount: Int = 0,
    val deadLetterCount: Int = 0,
    val sentCount: Int = 0,
    val lastError: String? = null,
    val lastSentAtMs: Long? = null
) {
    val activeQueueCount: Int
        get() = pendingCount + verifyingCount + retryingCount
}
