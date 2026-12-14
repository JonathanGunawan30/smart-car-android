package com.jonathangunawan.smartcar.data.repository

import com.jonathangunawan.smartcar.data.remote.WemosApiClient
import com.jonathangunawan.smartcar.data.remote.WemosTelemetryDto
import com.jonathangunawan.smartcar.data.remote.WemosWebSocketClient
import com.jonathangunawan.smartcar.domain.model.ActionStep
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
    private val wemosWs: WemosWebSocketClient? = null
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

    suspend fun sendManualMoveHold(
        wemosUrl: String,
        direction: MoveDirection,
        invertSteering: Boolean = false,
        skipIfConditionFalse: (() -> Boolean)? = null
    ): Result<Unit> = controlMutex.withLock {
        if (skipIfConditionFalse != null && !skipIfConditionFalse()) {
            return@withLock Result.success(Unit)
        }
        val effectiveDir = resolveDirection(direction, invertSteering)
        if (wemosWs?.sendMove(effectiveDir, durationMs = null, holdWatchdog = true) == true) {
            return@withLock Result.success(Unit)
        }
        wemosApi.sendMove(wemosUrl, effectiveDir, durationMs = null, holdWatchdog = true)
    }

    suspend fun emergencyStop(wemosUrl: String): Result<Unit> = controlMutex.withLock {
        if (wemosWs?.sendStop() == true) {
            return@withLock Result.success(Unit)
        }
        val first = wemosApi.sendStop(wemosUrl)
        if (first.isSuccess) return@withLock first
        delay(40L)
        wemosApi.sendStop(wemosUrl)
    }

    suspend fun setSpeed(wemosUrl: String, pwm: Int): Result<Unit> = controlMutex.withLock {
        if (wemosWs?.sendSpeed(pwm) == true) {
            return@withLock Result.success(Unit)
        }
        wemosApi.sendSpeed(wemosUrl, pwm)
    }

    suspend fun setMode(wemosUrl: String, mode: RobotMode): Result<Unit> = controlMutex.withLock {
        if (wemosWs?.setMode(mode) == true) {
            return@withLock Result.success(Unit)
        }
        wemosApi.setMode(wemosUrl, mode)
    }

    suspend fun setLight(wemosUrl: String, on: Boolean): Result<Boolean> = controlMutex.withLock {
        if (wemosWs?.setLight(on) == true) {
            return@withLock Result.success(on)
        }
        wemosApi.setLight(wemosUrl, on)
    }

    suspend fun executeActionQueue(
        wemosUrl: String,
        steps: List<ActionStep>,
        invertSteering: Boolean = false,
        onStepExecuting: suspend (index: Int, total: Int, step: ActionStep, isLast: Boolean) -> Unit = { _, _, _, _ -> }
    ): Result<Unit> {
        for (i in steps.indices) {
            val step = steps[i]
            val isLast = i == steps.lastIndex
            val action = step.action

            val result = when (action) {
                is RobotAction.Move -> controlMutex.withLock {
                    val effectiveDir = resolveDirection(action.direction, invertSteering)
                    if (wemosWs?.sendMove(effectiveDir, action.durationMs, holdWatchdog = false) == true) {
                        Result.success(Unit)
                    } else {
                        wemosApi.sendMove(wemosUrl, effectiveDir, action.durationMs, holdWatchdog = false)
                    }
                }
                is RobotAction.Stop -> controlMutex.withLock {
                    if (wemosWs?.sendStop(action.durationMs) == true) {
                        Result.success(Unit)
                    } else {
                        wemosApi.sendStop(wemosUrl, action.durationMs)
                    }
                }
                is RobotAction.SetSpeed -> setSpeed(wemosUrl, action.pwm)
                is RobotAction.SetLight -> setLight(wemosUrl, action.on).map { }
                is RobotAction.SetMode -> setMode(wemosUrl, action.mode)
            }

            if (result.isFailure) {
                return result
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
                        val heartbeatResult = waitWithHeartbeat(wemosUrl, remaining)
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

    private suspend fun waitWithHeartbeat(wemosUrl: String, totalWaitMs: Long): Result<Unit> {
        var remaining = totalWaitMs
        var consecutiveFailures = 0
        while (remaining > 0L) {
            val chunk = minOf(remaining, HEARTBEAT_INTERVAL_MS)
            delay(chunk)
            remaining -= chunk
            if (remaining <= 0L) break

            if (sendHeartbeat(wemosUrl).isSuccess) {
                consecutiveFailures = 0
            } else {
                consecutiveFailures++
                if (consecutiveFailures >= MAX_HEARTBEAT_FAILURES) {
                    return Result.failure(IOException("Koneksi terputus saat perintah berjalan"))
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
