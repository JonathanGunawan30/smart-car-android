package com.jonathangunawan.smartcar.domain.parser

import com.jonathangunawan.smartcar.domain.model.ActionStep
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.IntentLabel
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotAction
import com.jonathangunawan.smartcar.domain.model.RobotMode
import kotlin.math.roundToInt

object ActionParameterExtractor {
    private val cmRegex = Regex("""\b(?:cm|centimeter|sentimeter)\b""")
    private val meterRegex = Regex("""\b(?:meter|m)\b""")
    private val minuteRegex = Regex("""\bmenit\b""")
    private val secondRegex = Regex("""\b(?:detik|sekon)\b""")
    private val degreeRegex = Regex("""\bderajat\b""")
    private val percentRegex = Regex("""\bpersen\b""")

    private val slowKeywords = listOf("pelan", "rendah", "kurangi")
    private val mediumKeywords = listOf("sedang", "normal", "standar")

    fun extract(
        intent: IntentLabel,
        clause: String,
        settings: AppSettings = AppSettings()
    ): RobotAction? {
        val cal = settings.normalized()
        val text = clause.lowercase()
            .replace("°", " derajat ")
            .replace("%", " persen ")
        val value = TextNormalizer.extractNumericValue(text)
        val msPerDegree = cal.turn90DegMs / 90.0
        val maxDur = cal.maxActionDurationMs

        return when (intent) {
            IntentLabel.FORWARD, IntentLabel.BACKWARD -> {
                val direction = if (intent == IntentLabel.FORWARD) {
                    MoveDirection.FORWARD
                } else {
                    MoveDirection.BACKWARD
                }
                if (value == null) {
                    RobotAction.Move(direction = direction, durationMs = null)
                } else {
                    val rawDuration = when {
                        cmRegex.containsMatchIn(text) -> value * cal.msPerCm
                        meterRegex.containsMatchIn(text) -> value * cal.msPerMeter
                        minuteRegex.containsMatchIn(text) -> value * 60_000.0
                        else -> value * 1_000.0
                    }
                    RobotAction.Move(
                        direction = direction,
                        durationMs = rawDuration.roundToInt().coerceIn(100, maxDur)
                    )
                }
            }

            IntentLabel.LEFT, IntentLabel.RIGHT -> {
                val direction = if (intent == IntentLabel.LEFT) {
                    MoveDirection.LEFT
                } else {
                    MoveDirection.RIGHT
                }
                if (value == null) {
                    RobotAction.Move(
                        direction = direction,
                        durationMs = cal.turn90DegMs.coerceIn(100, maxDur)
                    )
                } else {
                    val rawDuration = when {
                        secondRegex.containsMatchIn(text) -> value * 1_000.0
                        minuteRegex.containsMatchIn(text) -> value * 60_000.0
                        else -> value * msPerDegree
                    }
                    RobotAction.Move(
                        direction = direction,
                        durationMs = rawDuration.roundToInt().coerceIn(100, maxDur)
                    )
                }
            }

            IntentLabel.STOP -> {
                if (value == null) {
                    RobotAction.Stop(durationMs = null)
                } else {
                    val rawDuration = if (minuteRegex.containsMatchIn(text)) {
                        value * 60_000.0
                    } else {
                        value * 1_000.0
                    }
                    RobotAction.Stop(durationMs = rawDuration.roundToInt().coerceIn(100, maxDur))
                }
            }

            IntentLabel.LIGHT_ON -> RobotAction.SetLight(on = true)
            IntentLabel.LIGHT_OFF -> RobotAction.SetLight(on = false)
            IntentLabel.MODE_MANUAL -> RobotAction.SetMode(RobotMode.MANUAL)
            IntentLabel.MODE_AVOID -> RobotAction.SetMode(RobotMode.AVOID)
            IntentLabel.MODE_FOLLOW -> RobotAction.SetMode(RobotMode.FOLLOW)

            IntentLabel.SPEED_SET -> {
                val pwm = when {
                    value != null && percentRegex.containsMatchIn(text) -> {
                        val pct = value.coerceIn(0.0, 100.0)
                        (100.0 + (pct / 100.0) * 155.0).roundToInt()
                    }
                    value != null -> value.coerceIn(100.0, 255.0).roundToInt()
                    slowKeywords.any { it in text } -> cal.slowPwm
                    mediumKeywords.any { it in text } -> cal.mediumPwm
                    else -> cal.fastPwm
                }
                RobotAction.SetSpeed(pwm = pwm.coerceIn(100, 255))
            }

            IntentLabel.UNKNOWN -> null
        }
    }

    fun toNarratedStep(action: RobotAction, clause: String? = null): ActionStep {
        val text = clause?.lowercase()
            ?.replace("°", " derajat ")
            ?.replace("%", " persen ")
            .orEmpty()
        val value = if (text.isNotEmpty()) TextNormalizer.extractNumericValue(text) else null
        val formattedVal = value?.let { formatReadableNumber(it) }

        val cue = when (action) {
            is RobotAction.Move -> {
                val verb = action.direction.displayLabel
                when {
                    formattedVal != null && cmRegex.containsMatchIn(text) -> "$verb $formattedVal sentimeter"
                    formattedVal != null && meterRegex.containsMatchIn(text) -> "$verb $formattedVal meter"
                    formattedVal != null && minuteRegex.containsMatchIn(text) -> "$verb $formattedVal menit"
                    formattedVal != null && secondRegex.containsMatchIn(text) -> "$verb $formattedVal detik"
                    formattedVal != null && degreeRegex.containsMatchIn(text) -> "$verb $formattedVal derajat"
                    else -> verb
                }
            }
            is RobotAction.Stop -> when {
                formattedVal != null && minuteRegex.containsMatchIn(text) -> "Diam $formattedVal menit"
                formattedVal != null && secondRegex.containsMatchIn(text) -> "Diam $formattedVal detik"
                action.durationMs != null -> "Diam sebentar"
                else -> "Berhenti"
            }
            is RobotAction.SetSpeed -> "Atur kecepatan ${action.pwm}"
            is RobotAction.SetLight -> if (action.on) "Nyalakan lampu" else "Matikan lampu"
            is RobotAction.SetMode -> when (action.mode) {
                RobotMode.MANUAL -> "Mode manual"
                RobotMode.AVOID -> "Mode hindari rintangan"
                RobotMode.FOLLOW -> "Mode ikuti objek"
            }
        }
        return ActionStep(action = action, spokenCue = cue)
    }

    fun buildVoiceSummary(actions: List<RobotAction>): String {
        if (actions.isEmpty()) return "Perintah tidak dikenali untuk mobil."
        val parts = actions.map { toNarratedStep(it).spokenCue.lowercase() }
        return "Siap, " + parts.joinToString(", lalu ") + "."
    }

    private fun formatReadableNumber(v: Double): String {
        val asInt = v.toInt()
        return if (v == asInt.toDouble()) asInt.toString() else v.toString().replace('.', ',')
    }
}
