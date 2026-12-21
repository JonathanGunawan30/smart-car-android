package com.jonathangunawan.smartcar.domain.model

import androidx.compose.runtime.Immutable

enum class LogLevel(
    val id: String,
    val label: String,
    val ddStatus: String,
    val priority: Int
) {
    TRACE("trace", "Trace", "trace", 0),
    DEBUG("debug", "Debug", "debug", 1),
    INFO("info", "Info", "info", 2),
    WARN("warn", "Warn", "warn", 3),
    ERROR("error", "Error", "error", 4);

    companion object {
        fun fromId(id: String?): LogLevel =
            entries.firstOrNull { it.id == id?.lowercase() } ?: TRACE
    }
}

enum class DatadogSite(
    val id: String,
    val shortLabel: String,
    val host: String
) {
    US1("us1", "US1", "datadoghq.com"),
    US3("us3", "US3", "us3.datadoghq.com"),
    US5("us5", "US5", "us5.datadoghq.com"),
    EU1("eu1", "EU1", "datadoghq.eu"),
    AP1("ap1", "AP1", "ap1.datadoghq.com");

    fun logsIntakeUrl(): String = "https://http-intake.logs.$host/api/v2/logs"

    companion object {
        fun fromId(id: String?): DatadogSite =
            entries.firstOrNull { it.id == id?.lowercase() } ?: US1
    }
}

data class AppLogEntry(
    val id: Long = 0L,
    val timestampMs: Long,
    val level: LogLevel,
    val category: String,
    val message: String,
    val attributes: Map<String, Any?> = emptyMap()
)

@Immutable
data class DatadogPipelineStats(
    val sentCount: Long = 0L,
    val queuedCount: Int = 0,
    val droppedCount: Long = 0L,
    val lastStatusMessage: String? = null,
    val lastError: String? = null,
    val lastSentAtMs: Long? = null
)
