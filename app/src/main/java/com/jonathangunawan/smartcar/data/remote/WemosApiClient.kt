package com.jonathangunawan.smartcar.data.remote

import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class WemosTelemetryDto(
    val distanceCm: Int,
    val lampOn: Boolean,
    val speed: Int,
    val mode: RobotMode,
    val rssiDbm: Int?,
    val wifiMode: String,
    val ip: String,
    val uptimeMs: Long,
    val latencyMs: Long,
    val freeHeapBytes: Long? = null,
    val autoDimOn: Boolean = false
)

class WemosApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(2500, TimeUnit.MILLISECONDS)
        .writeTimeout(2500, TimeUnit.MILLISECONDS)
        .build()
) {
    suspend fun sendPing(baseUrl: String): Result<Unit> = withContext(Dispatchers.IO) {
        val url = buildUrl(baseUrl, "/api/ping")
            ?: return@withContext Result.failure(IllegalArgumentException("Alamat Wemos tidak valid"))
        executeGet(url).map { }
    }

    suspend fun fetchTelemetry(baseUrl: String): Result<WemosTelemetryDto> = withContext(Dispatchers.IO) {
        val url = buildUrl(baseUrl, "/api/telemetry")
            ?: return@withContext Result.failure(IllegalArgumentException("Alamat Wemos tidak valid"))

        val startNanos = System.nanoTime()
        executeGet(url).mapCatching { body ->
            val latencyMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
            val json = JSONObject(body)
            val rawRssi = json.optInt("rssi", 0)
            val heap = if (json.has("freeHeap")) json.optLong("freeHeap", 0L).takeIf { it > 0L } else null
            WemosTelemetryDto(
                distanceCm = json.optInt("distance", 0),
                lampOn = json.optBoolean("lamp", false),
                speed = json.optInt("speed", 220),
                mode = RobotMode.fromId(json.optInt("mode", 0)),
                rssiDbm = rawRssi.takeIf { it < 0 },
                wifiMode = json.optString("wifiMode", "--"),
                ip = json.optString("ip", ""),
                uptimeMs = json.optLong("uptimeMs", 0L),
                latencyMs = latencyMs,
                freeHeapBytes = heap,
                autoDimOn = json.optBoolean("autoDim", false)
            )
        }
    }

    suspend fun sendMove(
        baseUrl: String,
        direction: MoveDirection,
        durationMs: Int? = null,
        holdWatchdog: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val url = buildUrl(baseUrl, "/api/control") { builder ->
            builder.addQueryParameter("cmd", direction.apiCmd)
            if (durationMs != null && durationMs > 0) {
                builder.addQueryParameter("dur", durationMs.toString())
            } else if (holdWatchdog) {
                builder.addQueryParameter("hold", "1")
            }
        } ?: return@withContext Result.failure(IllegalArgumentException("Alamat Wemos tidak valid"))

        executeGet(url).map { }
    }

    suspend fun sendStop(baseUrl: String, durationMs: Int? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val url = buildUrl(baseUrl, "/api/control") { builder ->
            builder.addQueryParameter("cmd", "stop")
            if (durationMs != null && durationMs > 0) {
                builder.addQueryParameter("dur", durationMs.toString())
            }
        } ?: return@withContext Result.failure(IllegalArgumentException("Alamat Wemos tidak valid"))

        executeGet(url).map { }
    }

    suspend fun sendSpeed(baseUrl: String, speedPwm: Int): Result<Unit> = withContext(Dispatchers.IO) {
        val clamped = speedPwm.coerceIn(100, 255)
        val url = buildUrl(baseUrl, "/api/control") { builder ->
            builder.addQueryParameter("cmd", "speed")
            builder.addQueryParameter("val", clamped.toString())
        } ?: return@withContext Result.failure(IllegalArgumentException("Alamat Wemos tidak valid"))

        executeGet(url).map { }
    }

    suspend fun setMode(baseUrl: String, mode: RobotMode): Result<Unit> = withContext(Dispatchers.IO) {
        val url = buildUrl(baseUrl, "/api/mode") { builder ->
            builder.addQueryParameter("m", mode.id.toString())
        } ?: return@withContext Result.failure(IllegalArgumentException("Alamat Wemos tidak valid"))

        executeGet(url).map { }
    }

    suspend fun setLight(baseUrl: String, on: Boolean): Result<Boolean> = withContext(Dispatchers.IO) {
        val url = buildUrl(baseUrl, "/api/light") { builder ->
            builder.addQueryParameter("state", if (on) "1" else "0")
        } ?: return@withContext Result.failure(IllegalArgumentException("Alamat Wemos tidak valid"))

        executeGet(url).mapCatching { body ->
            JSONObject(body).optBoolean("lamp", on)
        }
    }

    suspend fun setAutoDim(baseUrl: String, on: Boolean): Result<Boolean> = withContext(Dispatchers.IO) {
        val url = buildUrl(baseUrl, "/api/autodim") { builder ->
            builder.addQueryParameter("state", if (on) "1" else "0")
        } ?: return@withContext Result.failure(IllegalArgumentException("Alamat Wemos tidak valid"))

        executeGet(url).mapCatching { body ->
            JSONObject(body).optBoolean("autoDim", on)
        }
    }

    private fun executeGet(url: String): Result<String> {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("Connection", "close")
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Result.failure(IOException("HTTP ${response.code}: ${body.take(120)}"))
                } else {
                    Result.success(body)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "http://$trimmed"
            }
        }

        private fun buildUrl(
            baseUrl: String,
            path: String,
            configure: (okhttp3.HttpUrl.Builder) -> Unit = {}
        ): String? {
            val normalized = normalizeBaseUrl(baseUrl)
            if (normalized.isEmpty()) return null
            val parsed = "$normalized$path".toHttpUrlOrNull() ?: return null
            return parsed.newBuilder().apply(configure).build().toString()
        }
    }
}
