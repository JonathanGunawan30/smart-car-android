package com.jonathangunawan.smartcar.data.remote

import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotMode
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class WemosWebSocketClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3000, TimeUnit.MILLISECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(10, TimeUnit.SECONDS)
        .build(),
    private val wsPort: Int = 81
) {
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _telemetry = MutableSharedFlow<WemosTelemetryDto>(extraBufferCapacity = 8)
    val telemetry: SharedFlow<WemosTelemetryDto> = _telemetry.asSharedFlow()

    private val lock = Any()
    private var activeSocket: WebSocket? = null
    private var activeWsUrl: String? = null
    private var isConnecting: Boolean = false
    @Volatile
    private var lastPingSentNanos: Long = 0L
    @Volatile
    private var latestRttMs: Long = 15L
    @Volatile
    private var lastConnectAttemptMs: Long = 0L

    fun connectIfNeeded(baseHttpUrl: String, forceRetry: Boolean = false) {
        val targetWsUrl = buildWebSocketUrl(baseHttpUrl, wsPort) ?: return
        val now = System.currentTimeMillis()

        synchronized(lock) {
            // Jangan putus koneksi WS yang sedang sehat/connecting kecuali dipaksa (ganti URL di settings)
            if (!forceRetry && (_isConnected.value || isConnecting)) {
                return
            }
            if (!forceRetry && activeWsUrl == targetWsUrl && now - lastConnectAttemptMs < 2500L) {
                return
            }
            if (!forceRetry && now - lastConnectAttemptMs < 1500L) {
                return
            }
            lastConnectAttemptMs = now

            activeSocket?.close(1000, "reconnecting")
            activeSocket = null
            _isConnected.value = false
            activeWsUrl = targetWsUrl
            isConnecting = true

            val request = Request.Builder().url(targetWsUrl).build()
            activeSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    synchronized(lock) {
                        if (activeSocket !== webSocket) return
                        isConnecting = false
                        _isConnected.value = true
                    }
                    sendPing()
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (activeSocket !== webSocket) return
                    handleIncomingJson(text)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    markDisconnected(webSocket)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    markDisconnected(webSocket)
                }
            })
        }
    }

    fun disconnect() {
        synchronized(lock) {
            activeSocket?.close(1000, "client_disconnect")
            activeSocket = null
            activeWsUrl = null
            isConnecting = false
            _isConnected.value = false
        }
    }

    fun sendPing(): Boolean {
        lastPingSentNanos = System.nanoTime()
        return sendJson("""{"cmd":"ping"}""")
    }

    fun sendMove(
        direction: MoveDirection,
        durationMs: Int? = null,
        holdWatchdog: Boolean = false
    ): Boolean {
        val json = JSONObject().apply {
            put("cmd", direction.apiCmd)
            if (durationMs != null && durationMs > 0) {
                put("dur", durationMs)
            } else if (holdWatchdog) {
                put("hold", 1)
            }
        }
        return sendJson(json.toString())
    }

    fun sendStop(durationMs: Int? = null): Boolean {
        val json = JSONObject().apply {
            put("cmd", "stop")
            if (durationMs != null && durationMs > 0) {
                put("dur", durationMs)
            }
        }
        return sendJson(json.toString())
    }

    fun sendSpeed(pwm: Int): Boolean {
        val json = JSONObject().apply {
            put("cmd", "speed")
            put("val", pwm.coerceIn(100, 255))
        }
        return sendJson(json.toString())
    }

    fun setMode(mode: RobotMode): Boolean {
        val json = JSONObject().apply {
            put("cmd", "mode")
            put("val", mode.id)
        }
        return sendJson(json.toString())
    }

    fun setLight(on: Boolean): Boolean {
        val json = JSONObject().apply {
            put("cmd", "light")
            put("state", if (on) 1 else 0)
        }
        return sendJson(json.toString())
    }

    fun setAutoDim(on: Boolean): Boolean {
        val json = JSONObject().apply {
            put("cmd", "autodim")
            put("state", if (on) 1 else 0)
        }
        return sendJson(json.toString())
    }

    private fun sendJson(payload: String): Boolean {
        val socket = synchronized(lock) {
            if (_isConnected.value) activeSocket else null
        } ?: return false
        val sent = socket.send(payload)
        if (!sent) {
            markDisconnected(socket)
        }
        return sent
    }

    private fun markDisconnected(webSocket: WebSocket) {
        synchronized(lock) {
            if (activeSocket === webSocket) {
                activeSocket = null
                isConnecting = false
                _isConnected.value = false
            }
        }
    }

    private fun handleIncomingJson(text: String) {
        runCatching {
            val json = JSONObject(text)
            when (json.optString("type", "")) {
                "pong" -> {
                    if (lastPingSentNanos > 0L) {
                        latestRttMs = ((System.nanoTime() - lastPingSentNanos) / 1_000_000L).coerceAtLeast(1L)
                    }
                }
                "telemetry", "" -> {
                    if (!json.has("distance") && !json.has("mode")) return@runCatching
                    val rawRssi = json.optInt("rssi", 0)
                    val heap = if (json.has("freeHeap")) json.optLong("freeHeap", 0L).takeIf { it > 0L } else null
                    val dto = WemosTelemetryDto(
                        distanceCm = json.optInt("distance", 0),
                        lampOn = json.optBoolean("lamp", false),
                        speed = json.optInt("speed", 220),
                        mode = RobotMode.fromId(json.optInt("mode", 0)),
                        rssiDbm = rawRssi.takeIf { it < 0 },
                        wifiMode = json.optString("wifiMode", "--"),
                        ip = json.optString("ip", ""),
                        uptimeMs = json.optLong("uptimeMs", 0L),
                        latencyMs = latestRttMs,
                        freeHeapBytes = heap,
                        autoDimOn = json.optBoolean("autoDim", false)
                    )
                    _telemetry.tryEmit(dto)
                }
            }
        }
    }

    companion object {
        fun buildWebSocketUrl(baseHttpUrl: String, port: Int = 81): String? {
            val normalized = WemosApiClient.normalizeBaseUrl(baseHttpUrl)
            if (normalized.isEmpty()) return null
            val httpUrl = normalized.toHttpUrlOrNull() ?: return null
            val scheme = if (httpUrl.isHttps) "wss" else "ws"
            return "$scheme://${httpUrl.host}:$port/"
        }
    }
}
