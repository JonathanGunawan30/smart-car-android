package com.jonathangunawan.smartcar.domain.model

import androidx.compose.runtime.Immutable

enum class RobotMode(val id: Int, val label: String) {
    MANUAL(0, "Manual"),
    AVOID(1, "Avoid"),
    FOLLOW(2, "Follow"),
    SPIN(3, "Spin"),
    PATROL(4, "Patrol");

    companion object {
        fun fromId(id: Int): RobotMode = entries.firstOrNull { it.id == id } ?: MANUAL
    }
}

enum class MoveDirection(val apiCmd: String, val displayLabel: String) {
    FORWARD("forward", "Maju"),
    BACKWARD("backward", "Mundur"),
    LEFT("left", "Belok kiri"),
    RIGHT("right", "Belok kanan")
}

@Immutable
sealed interface RobotAction {
    data class Move(
        val direction: MoveDirection,
        val durationMs: Int? = null
    ) : RobotAction

    data class Stop(
        val durationMs: Int? = null
    ) : RobotAction

    data class SetSpeed(
        val pwm: Int
    ) : RobotAction

    data class SetLight(
        val on: Boolean
    ) : RobotAction

    data class SetAutoDim(
        val on: Boolean
    ) : RobotAction

    data class SetMode(
        val mode: RobotMode
    ) : RobotAction
}

@Immutable
data class ActionStep(
    val action: RobotAction,
    val spokenCue: String
)
