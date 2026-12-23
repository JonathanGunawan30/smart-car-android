package com.jonathangunawan.smartcar.data.repository

import com.jonathangunawan.smartcar.data.remote.WemosApiClient
import com.jonathangunawan.smartcar.data.remote.WemosTelemetryDto
import com.jonathangunawan.smartcar.data.remote.WemosWebSocketClient
import com.jonathangunawan.smartcar.domain.model.ActionStep
import com.jonathangunawan.smartcar.domain.model.LogLevel
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotAction
import com.jonathangunawan.smartcar.domain.model.RobotMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

class SmartCarRepository(
    private val wemosApi: WemosApiClient,
    private val wemosWs: WemosWebSocketClient? = null,
    private val onLog: ((LogLevel, String, String, Map<String, Any?>) -> Unit)? = null
) {
    // Menjaga urutan eksekusi perintah agar 'forward' tidak pernah menyalip 'stop'
    private val controlMutex = Mutex()

    val isWebSocketConnected: StateFlow<Boolean>?
        get() = wemosWs?.isConnected

    val webSocketTelemetry: Flow<WemosTelemetryDto>?
        get() = wemosWs?.telemetry

    fun ensureWebSocketConnected(wemosUrl: String, forceRetry: Boolean = false) {
        wemosWs?.connectIfNeeded(wemosUrl, forceRetry)
    }

    fun pingWebSocket(): Boolean {
        return wemosWs?.sendPing() ?: false
    }

    suspend fun sendHeartbeat(wemosUrl: String): Result<Unit> {
        if (wemosWs?.sendPing() == true) {
            return Result.success(Unit)
        }
        return wemosApi.sendPing(wemosUrl)
    }

    fun disconnectWebSocket() {
        wemosWs?.disconnect()
    }

    suspend fun fetchTelemetry(wemosUrl: String): Result<WemosTelemetryDto> {
        return wemosApi.fetchTelemetry(wemosUrl)
    }

    private data class TransportOutcome<T>(
        val transport: String,
        val latencyMs: Long,
        val result: Result<T>
    )

    private suspend inline fun <T> runTrackedTransport(
        wsCall: () -> T?,
        httpCall: suspend () -> Result<T>
    ): TransportOutcome<T> {
        val startNs = System.nanoTime()
        val wsValue = wsCall()
        if (wsValue != null) {
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            return TransportOutcome("WS", elapsedMs, Result.success(wsValue))
        }
        val httpResult = httpCall()
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
        return TransportOutcome("HTTP", elapsedMs, httpResult)
    }

    suspend fun sendManualMoveHold(
        wemosUrl: String,
        direction: MoveDirection,
        invertSteering: Boolean = false,
        logSuccess: Boolean = false,
        traceId: String? = null,
        skipIfConditionFalse: (() -> Boolean)? = null
    ): Result<Unit> = controlMutex.withLock {
        if (skipIfConditionFalse != null && !skipIfConditionFalse()) {
            return@withLock Result.success(Unit)
        }
        val effectiveDir = resolveDirection(direction, invertSteering)
        val endpoint = "/api/control?cmd=${effectiveDir.apiCmd}&hold=1"
        val outcome = runTrackedTransport(
            wsCall = { if (wemosWs?.sendMove(effectiveDir, durationMs = null, holdWatchdog = true) == true) Unit else null },
            httpCall = { wemosApi.sendMove(wemosUrl, effectiveDir, durationMs = null, holdWatchdog = true) }
        )
        if ((outcome.result.isSuccess && logSuccess) || outcome.result.isFailure) {
            logWemosCall(
                transport = outcome.transport,
                action = "move_hold",
                endpoint = endpoint,
                success = outcome.result.isSuccess,
                latencyMs = outcome.latencyMs,
                traceId = traceId,
                extra = mapOf("dir" to effectiveDir.apiCmd, "hold" to true),
                error = outcome.result.exceptionOrNull()
            )
        }
        outcome.result
    }

    suspend fun emergencyStop(wemosUrl: String, traceId: String? = null): Result<Unit> = controlMutex.withLock {
        val endpoint = "/api/control?cmd=stop"
        val outcome = runTrackedTransport(
            wsCall = { if (wemosWs?.sendStop() == true) Unit else null },
            httpCall = {
                val first = wemosApi.sendStop(wemosUrl)
                if (first.isSuccess) {
                    first
                } else {
                    delay(40L)
                    wemosApi.sendStop(wemosUrl)
                }
            }
        )
        logWemosCall(
            transport = outcome.transport,
            action = "stop",
            endpoint = endpoint,
            success = outcome.result.isSuccess,
            latencyMs = outcome.latencyMs,
            traceId = traceId,
            error = outcome.result.exceptionOrNull()
        )
        outcome.result
    }

    suspend fun setSpeed(wemosUrl: String, pwm: Int, traceId: String? = null): Result<Unit> = controlMutex.withLock {
        val clamped = pwm.coerceIn(100, 255)
        val endpoint = "/api/control?cmd=speed&val=$clamped"
        val outcome = runTrackedTransport(
            wsCall = { if (wemosWs?.sendSpeed(clamped) == true) Unit else null },
            httpCall = { wemosApi.sendSpeed(wemosUrl, clamped) }
        )
        logWemosCall(
            transport = outcome.transport,
            action = "speed",
            endpoint = endpoint,
            success = outcome.result.isSuccess,
            latencyMs = outcome.latencyMs,
            traceId = traceId,
            extra = mapOf("pwm" to clamped),
            error = outcome.result.exceptionOrNull()
        )
        outcome.result
    }

    suspend fun setMode(wemosUrl: String, mode: RobotMode, traceId: String? = null): Result<Unit> = controlMutex.withLock {
        val endpoint = "/api/mode?m=${mode.id}"
        val outcome = runTrackedTransport(
            wsCall = { if (wemosWs?.setMode(mode) == true) Unit else null },
            httpCall = { wemosApi.setMode(wemosUrl, mode) }
        )
        logWemosCall(
            transport = outcome.transport,
            action = "mode",
            endpoint = endpoint,
            success = outcome.result.isSuccess,
            latencyMs = outcome.latencyMs,
            traceId = traceId,
            extra = mapOf("mode" to mode.label, "mode_id" to mode.id),
            error = outcome.result.exceptionOrNull()
        )
        outcome.result
    }

    suspend fun setLight(wemosUrl: String, on: Boolean, traceId: String? = null): Result<Boolean> = controlMutex.withLock {
        val stateVal = if (on) "1" else "0"
        val endpoint = "/api/light?state=$stateVal"
        val outcome = runTrackedTransport(
            wsCall = { if (wemosWs?.setLight(on) == true) on else null },
            httpCall = { wemosApi.setLight(wemosUrl, on) }
        )
        logWemosCall(
            transport = outcome.transport,
            action = "light",
            endpoint = endpoint,
            success = outcome.result.isSuccess,
            latencyMs = outcome.latencyMs,
            traceId = traceId,
            extra = mapOf("on" to on),
            error = outcome.result.exceptionOrNull()
        )
        outcome.result
    }

    suspend fun setAutoDim(wemosUrl: String, on: Boolean, traceId: String? = null): Result<Boolean> = controlMutex.withLock {
        val stateVal = if (on) "1" else "0"
        val endpoint = "/api/autodim?state=$stateVal"
        val outcome = runTrackedTransport(
            wsCall = { if (wemosWs?.setAutoDim(on) == true) on else null },
            httpCall = { wemosApi.setAutoDim(wemosUrl, on) }
        )
        logWemosCall(
            transport = outcome.transport,
            action = "autodim",
            endpoint = endpoint,
            success = outcome.result.isSuccess,
            latencyMs = outcome.latencyMs,
            traceId = traceId,
            extra = mapOf("on" to on),
            error = outcome.result.exceptionOrNull()
        )
        outcome.result
    }

    private fun logWemosCall(
        transport: String,
        action: String,
        endpoint: String,
        success: Boolean,
        latencyMs: Long,
        traceId: String? = null,
        extra: Map<String, Any?> = emptyMap(),
        error: Throwable? = null
    ) {
        val level = if (success) LogLevel.TRACE else LogLevel.ERROR
        val statusText = if (success) "OK" else "GAGAL"
        val traceSuffix = traceId?.takeIf { it.isNotBlank() }?.let { " trace=${it.take(8)}" }.orEmpty()
        val errSuffix = error?.message?.takeIf { it.isNotBlank() }?.let { " err=$it" }.orEmpty()
        val message = "[$transport] $endpoint $statusText (${latencyMs}ms)$traceSuffix$errSuffix"
        val attrs = buildMap<String, Any?> {
            put("transport", transport)
            put("action", action)
            put("endpoint", endpoint)
            put("success", success)
            put("latency_ms", latencyMs)
            if (!traceId.isNullOrBlank()) put("trace_id", traceId)
            if (error != null) {
                put("error", error.message ?: error.javaClass.simpleName)
                put("error_type", error.javaClass.simpleName)
            }
            putAll(extra)
        }
        onLog?.invoke(level, "WEMOS_API", message, attrs)
    }

    suspend fun executeActionQueue(
        wemosUrl: String,
        steps: List<ActionStep>,
        invertSteering: Boolean = false,
        traceId: String? = null,
        onStepExecuting: suspend (index: Int, total: Int, step: ActionStep, isLast: Boolean) -> Unit = { _, _, _, _ -> }
    ): Result<Unit> {
        for (i in steps.indices) {
            val step = steps[i]
            val isLast = i == steps.lastIndex
            val action = step.action

            val outcome: TransportOutcome<Unit> = when (action) {
                is RobotAction.Move -> controlMutex.withLock {
                    val effectiveDir = resolveDirection(action.direction, invertSteering)
                    runTrackedTransport(
                        wsCall = {
                            if (wemosWs?.sendMove(effectiveDir, action.durationMs, holdWatchdog = false) == true) Unit else null
                        },
                        httpCall = { wemosApi.sendMove(wemosUrl, effectiveDir, action.durationMs, holdWatchdog = false) }
                    )
                }
                is RobotAction.Stop -> controlMutex.withLock {
                    runTrackedTransport(
                        wsCall = { if (wemosWs?.sendStop(action.durationMs) == true) Unit else null },
                        httpCall = { wemosApi.sendStop(wemosUrl, action.durationMs) }
                    )
                }
                is RobotAction.SetSpeed -> {
                    val startNs = System.nanoTime()
                    val r = setSpeed(wemosUrl, action.pwm, traceId)
                    TransportOutcome("MIXED", ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L), r)
                }
                is RobotAction.SetLight -> {
                    val startNs = System.nanoTime()
                    val r = setLight(wemosUrl, action.on, traceId).map { }
                    TransportOutcome("MIXED", ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L), r)
                }
                is RobotAction.SetAutoDim -> {
                    val startNs = System.nanoTime()
                    val r = setAutoDim(wemosUrl, action.on, traceId).map { }
                    TransportOutcome("MIXED", ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L), r)
                }
                is RobotAction.SetMode -> {
                    val startNs = System.nanoTime()
                    val r = setMode(wemosUrl, action.mode, traceId)
                    TransportOutcome("MIXED", ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L), r)
                }
            }

            if (action is RobotAction.Move || action is RobotAction.Stop) {
                val endpoint = when (action) {
                    is RobotAction.Move -> "/api/control?cmd=${resolveDirection(action.direction, invertSteering).apiCmd}&dur=${action.durationMs}"
                    is RobotAction.Stop -> "/api/control?cmd=stop&dur=${action.durationMs}"
                    else -> "/api/control"
                }
                logWemosCall(
                    transport = outcome.transport,
                    action = "queue_step_${i + 1}",
                    endpoint = endpoint,
                    success = outcome.result.isSuccess,
                    latencyMs = outcome.latencyMs,
                    traceId = traceId,
                    extra = mapOf(
                        "step_index" to (i + 1),
                        "step_total" to steps.size,
                        "step_action" to action.javaClass.simpleName,
                        "cue" to step.spokenCue.take(60)
                    ),
                    error = outcome.result.exceptionOrNull()
                )
            }
            if (outcome.result.isFailure) {
                return outcome.result
            }

            val stepStartMs = System.currentTimeMillis()
            onStepExecuting(i, steps.size, step, isLast)
            val elapsedMs = (System.currentTimeMillis() - stepStartMs).coerceAtLeast(0L)

            val durMs = when (action) {
                is RobotAction.Move -> action.durationMs
                is RobotAction.Stop -> action.durationMs
                else -> null
            }
            if (durMs != null && durMs > 0) {
                val remaining = (durMs.toLong() + 80L) - elapsedMs
                if (remaining > 0L) {
                    val requireHeartbeat = action is RobotAction.Move && durMs > 1000
                    if (requireHeartbeat) {
                        val heartbeatResult = waitWithHeartbeat(wemosUrl, remaining, traceId)
                        if (heartbeatResult.isFailure) {
                            return heartbeatResult
                        }
                    } else {
                        delay(remaining)
                    }
                }
            }
        }
        return Result.success(Unit)
    }

    private suspend fun waitWithHeartbeat(
        wemosUrl: String,
        totalWaitMs: Long,
        traceId: String? = null
    ): Result<Unit> {
        var remaining = totalWaitMs
        var consecutiveFailures = 0
        while (remaining > 0L) {
            val chunk = minOf(remaining, HEARTBEAT_INTERVAL_MS)
            delay(chunk)
            remaining -= chunk
            if (remaining <= 0L) break

            val hbRes = sendHeartbeat(wemosUrl)
            if (hbRes.isSuccess) {
                consecutiveFailures = 0
            } else {
                consecutiveFailures++
                if (consecutiveFailures >= MAX_HEARTBEAT_FAILURES) {
                    val err = IOException("Koneksi terputus saat perintah berjalan")
                    logWemosCall(
                        transport = if (wemosWs?.isConnected?.value == true) "WS" else "HTTP",
                        action = "heartbeat_timeout",
                        endpoint = "/api/ping",
                        success = false,
                        latencyMs = 0L,
                        traceId = traceId,
                        extra = mapOf("failures" to consecutiveFailures),
                        error = err
                    )
                    return Result.failure(err)
                }
            }
        }
        return Result.success(Unit)
    }

    companion object {
        private const val HEARTBEAT_INTERVAL_MS = 750L
        private const val MAX_HEARTBEAT_FAILURES = 2
    }

    private fun resolveDirection(dir: MoveDirection, invertSteering: Boolean): MoveDirection {
        if (!invertSteering) return dir
        return when (dir) {
            MoveDirection.LEFT -> MoveDirection.RIGHT
            MoveDirection.RIGHT -> MoveDirection.LEFT
            else -> dir
        }
    }
}
