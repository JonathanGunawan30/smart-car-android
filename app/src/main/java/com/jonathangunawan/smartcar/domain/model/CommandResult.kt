package com.jonathangunawan.smartcar.domain.model

enum class IntentLabel {
    AUTODIM_OFF,
    AUTODIM_ON,
    BACKWARD,
    FORWARD,
    LEFT,
    LIGHT_OFF,
    LIGHT_ON,
    MODE_AVOID,
    MODE_FOLLOW,
    MODE_MANUAL,
    MODE_PATROL,
    MODE_SPIN,
    RIGHT,
    SPEED_SET,
    STOP,
    UNKNOWN;

    companion object {
        fun fromRaw(raw: String): IntentLabel =
            entries.firstOrNull { it.name == raw.trim().uppercase() } ?: UNKNOWN
    }
}

data class ClausePrediction(
    val clause: String,
    val intent: IntentLabel,
    val confidence: Float,
    val action: RobotAction?
)

sealed interface CommandResolution {
    data class Greeting(
        val reply: String,
        val source: ActiveAiSource
    ) : CommandResolution

    data class IgnoredNoWakeWord(
        val botName: String
    ) : CommandResolution

    data class Executed(
        val actions: List<RobotAction>,
        val narratedSteps: List<ActionStep> = emptyList(),
        val voiceReply: String,
        val source: ActiveAiSource,
        val fallbackReason: String? = null,
        val debugSteps: List<ClausePrediction> = emptyList()
    ) : CommandResolution

    data class Failed(
        val errorMessage: String,
        val voiceReply: String,
        val source: ActiveAiSource
    ) : CommandResolution
}
