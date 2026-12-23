package com.jonathangunawan.smartcar.domain.parser

import com.jonathangunawan.smartcar.domain.model.ActionStep
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.IntentLabel
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotAction
import com.jonathangunawan.smartcar.domain.model.RobotMode
import kotlin.math.roundToInt

object ActionParameterExtractor {
    private val cmRegex = Regex("""\b(?:cm|centimeters?|sentimeter|senti|centi)\b""")
    private val meterRegex = Regex("""\b(?:meters?|metres?|m)\b""")
    private val minuteRegex = Regex("""\b(?:menit|minutes?|mins?)\b""")
    private val secondRegex = Regex("""\b(?:detik|sekon|dtk|seconds?|secs?|s)\b""")
    private val degreeRegex = Regex("""\b(?:derajat|drajat|degrees?|deg)\b""")
    private val percentRegex = Regex("""\b(?:persen|percent|pct)\b""")

    private val uturnRegex = Regex(
        """\b(?:putar\s+balik|puter\s+balik|muter\s+balik|balik\s+arah|balik\s+kanan|balik\s+kiri|u\s+turn|uturn|turn\s+around|flip\s+around)\b"""
    )
    private val nudgePhrases = listOf(
        "a bit", "a little", "slightly", "dikit", "sedikit", "sebentar", "bentar"
    )

    private val slowKeywords = listOf(
        "pelan", "rendah", "kurangi", "kurangin", "turunin", "turunkan",
        "perlambat", "lebih pelan", "lambat", "santai", "slow", "slower", "low", "reduce"
    )
    private val mediumKeywords = listOf("sedang", "normal", "standar", "medium", "default", "half")

    fun extract(
        intent: IntentLabel,
        clause: String,
        settings: AppSettings = AppSettings()
    ): RobotAction? {
        val cal = settings.normalized()
        val text = TextNormalizer.normalizeRawForSequence(clause)
        val value = TextNormalizer.extractNumericValue(text)
        val hasNudge = nudgePhrases.any { it in text }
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
                    if (hasNudge) {
                        RobotAction.Move(
                            direction = direction,
                            durationMs = (cal.msPerCm * 25).coerceIn(250, maxDur)
                        )
                    } else {
                        RobotAction.Move(direction = direction, durationMs = null)
                    }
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
                    val dur = when {
                        uturnRegex.containsMatchIn(text) -> (cal.turn90DegMs * 2).coerceIn(100, maxDur)
                        hasNudge -> (cal.turn90DegMs * 0.45).roundToInt().coerceIn(150, maxDur)
                        else -> cal.turn90DegMs.coerceIn(100, maxDur)
                    }
                    RobotAction.Move(direction = direction, durationMs = dur)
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
                    if (hasNudge) {
                        RobotAction.Stop(durationMs = 1500.coerceIn(100, maxDur))
                    } else {
                        RobotAction.Stop(durationMs = null)
                    }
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
            IntentLabel.AUTODIM_ON -> RobotAction.SetAutoDim(on = true)
            IntentLabel.AUTODIM_OFF -> RobotAction.SetAutoDim(on = false)
            IntentLabel.MODE_MANUAL -> RobotAction.SetMode(RobotMode.MANUAL)
            IntentLabel.MODE_AVOID -> RobotAction.SetMode(RobotMode.AVOID)
            IntentLabel.MODE_FOLLOW -> RobotAction.SetMode(RobotMode.FOLLOW)
            IntentLabel.MODE_SPIN -> RobotAction.SetMode(RobotMode.SPIN)
            IntentLabel.MODE_PATROL -> RobotAction.SetMode(RobotMode.PATROL)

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
        val text = if (!clause.isNullOrBlank()) TextNormalizer.normalizeRawForSequence(clause) else ""
        val value = if (text.isNotEmpty()) TextNormalizer.extractNumericValue(text) else null
        val formattedVal = value?.let { formatReadableNumber(it) }
        val hasNudge = text.isNotEmpty() && nudgePhrases.any { it in text }

        val cue = when (action) {
            is RobotAction.Move -> {
                val verb = action.direction.displayLabel
                when {
                    formattedVal != null && cmRegex.containsMatchIn(text) -> "$verb $formattedVal sentimeter"
                    formattedVal != null && meterRegex.containsMatchIn(text) -> "$verb $formattedVal meter"
                    formattedVal != null && minuteRegex.containsMatchIn(text) -> "$verb $formattedVal menit"
                    formattedVal != null && secondRegex.containsMatchIn(text) -> "$verb $formattedVal detik"
                    formattedVal != null && degreeRegex.containsMatchIn(text) -> "$verb $formattedVal derajat"
                    formattedVal == null &&
                        (action.direction == MoveDirection.LEFT || action.direction == MoveDirection.RIGHT) &&
                        uturnRegex.containsMatchIn(text) -> "Putar balik 180 derajat"
                    formattedVal == null && hasNudge -> "$verb sedikit"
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
            is RobotAction.SetAutoDim -> if (action.on) "Aktifkan auto dim" else "Matikan auto dim"
            is RobotAction.SetMode -> when (action.mode) {
                RobotMode.MANUAL -> "Mode manual"
                RobotMode.AVOID -> "Mode hindari rintangan"
                RobotMode.FOLLOW -> "Mode ikuti objek"
                RobotMode.SPIN -> "Mode berputar"
                RobotMode.PATROL -> "Mode patroli"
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
