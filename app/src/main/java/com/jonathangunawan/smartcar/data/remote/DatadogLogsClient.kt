package com.jonathangunawan.smartcar.data.remote

import android.os.Build
import com.jonathangunawan.smartcar.domain.model.AppLogEntry
import com.jonathangunawan.smartcar.domain.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class DatadogSendResult(
    val httpCode: Int,
    val acceptedCount: Int
)

class DatadogIntakeException(
    message: String,
    val isRetryable: Boolean,
    val httpCode: Int? = null
) : IOException(message)

/**
 * Klien HTTP ringan untuk Datadog Logs Intake v2 (`POST /api/v2/logs`).
 * Menggunakan OkHttpClient internet standar terpisah dari jalur lokal Wemos dan Twilio Outbox,
 * sehingga log tetap terkirim melalui data seluler meski HP sedang terhubung ke AP SmartCar-WiFi.
 */
class DatadogLogsClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5000, TimeUnit.MILLISECONDS)
        .readTimeout(7000, TimeUnit.MILLISECONDS)
        .writeTimeout(5000, TimeUnit.MILLISECONDS)
        .build()
) {
    suspend fun sendBatch(
        settings: AppSettings,
        entries: List<AppLogEntry>,
        intakeUrlOverride: String? = null
    ): Result<DatadogSendResult> = withContext(Dispatchers.IO) {
        if (entries.isEmpty()) {
            return@withContext Result.success(DatadogSendResult(httpCode = 202, acceptedCount = 0))
        }
        val apiKey = settings.datadogApiKey.trim()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(
                DatadogIntakeException("Datadog API Key belum diisi", isRetryable = false)
            )
        }

        val url = (intakeUrlOverride ?: settings.datadogSite.logsIntakeUrl()).trim()
        val payloadJson = buildPayloadJson(settings, entries)
        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("DD-API-KEY", apiKey)
            .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    return@withContext Result.success(
                        DatadogSendResult(httpCode = response.code, acceptedCount = entries.size)
                    )
                }

                val code = response.code
                val msg = when (code) {
                    401, 403 -> "Datadog ditolak ($code): periksa API Key atau Site (${settings.datadogSite.host})"
                    400, 413 -> "Payload log ditolak Datadog ($code): ${rawBody.take(120).ifBlank { "Bad Request" }}"
                    429 -> "Rate limit Datadog (429), antrean ditahan sebentar"
                    else -> "Datadog gagal ($code): ${rawBody.take(120).ifBlank { "HTTP $code" }}"
                }
                val retryable = (code == 429 || code in 500..599)
                Result.failure(DatadogIntakeException(msg, isRetryable = retryable, httpCode = code))
            }
        } catch (e: IOException) {
            Result.failure(
                DatadogIntakeException(
                    message = e.message ?: "Koneksi ke Datadog gagal",
                    isRetryable = true
                )
            )
        } catch (e: Exception) {
            Result.failure(
                DatadogIntakeException(
                    message = e.message ?: "Error tidak terduga saat kirim log ke Datadog",
                    isRetryable = false
                )
            )
        }
    }

    private fun JSONObject.putSafeAttribute(key: String, value: Any?) {
        if (value == null || key.isBlank()) return
        val targetKey = if (key in RESERVED_DATADOG_KEYS) "attr_$key" else key
        when (value) {
            is Boolean, is Int, is Long, is Double, is Float, is String -> put(targetKey, value)
            else -> put(targetKey, value.toString())
        }
    }

    internal fun buildPayloadJson(
        settings: AppSettings,
        entries: List<AppLogEntry>
    ): String {
        val deviceHost = resolveHostname()
        val tags = "env:${settings.datadogEnv},platform:android,app:smart-car"
        val isoFormatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        val array = JSONArray()
        for (entry in entries) {
            val obj = JSONObject().apply {
                put("ddsource", "android")
                put("ddtags", tags)
                put("hostname", deviceHost)
                put("service", settings.datadogServiceName)
                put("status", entry.level.ddStatus)
                put("level", entry.level.id)
                put("category", entry.category)
                put("logged_at", isoFormatter.format(Date(entry.timestampMs)))
                put("timestamp_ms", entry.timestampMs)
                put("message", "[${entry.category}] ${entry.message}")
                for ((k, v) in entry.attributes) {
                    putSafeAttribute(k, v)
                }
            }
            array.put(obj)
        }
        return array.toString()
    }

    private fun resolveHostname(): String {
        val model = runCatching { Build.MODEL }.getOrNull().orEmpty().trim()
        if (model.isEmpty() || model.equals("unknown", ignoreCase = true)) {
            return "smart-car-mobile"
        }
        return model.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9._-]+"), "-")
            .trim('-')
            .ifEmpty { "smart-car-mobile" }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val RESERVED_DATADOG_KEYS = setOf(
            "ddsource",
            "ddtags",
            "hostname",
            "service",
            "status",
            "message"
        )
    }
}
