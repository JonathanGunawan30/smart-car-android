package com.jonathangunawan.smartcar

import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.IntentLabel
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotAction
import com.jonathangunawan.smartcar.domain.model.RobotMode
import com.jonathangunawan.smartcar.domain.model.SpeechLanguage
import com.jonathangunawan.smartcar.domain.parser.ActionParameterExtractor
import com.jonathangunawan.smartcar.domain.parser.ActionSpanPrediction
import com.jonathangunawan.smartcar.domain.parser.BioSpanDecoder
import com.jonathangunawan.smartcar.domain.parser.ClauseSplitter
import com.jonathangunawan.smartcar.domain.parser.TextNormalizer
import com.jonathangunawan.smartcar.domain.parser.WakeWordParser
import com.jonathangunawan.smartcar.domain.parser.WakeWordResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainParsersTest {

    @Test
    fun textNormalizer_matchesPythonPipeline() {
        assertEquals(
            "maju <NUM> meter",
            TextNormalizer.normalizeForModel("Maju 1,5 meter!")
        )
        assertEquals(
            "belok kiri <NUM> derajat",
            TextNormalizer.normalizeForModel("belok kiri 45°")
        )
        assertEquals(
            "kecepatan <NUM> persen",
            TextNormalizer.normalizeForModel("Kecepatan lima puluh%")
        )
        assertEquals(
            "atur kecepatan <NUM>",
            TextNormalizer.normalizeForModel("atur kecepatan dua ratus dua puluh")
        )
    }

    @Test
    fun clauseSplitter_splitsConjunctionsAndProtectsDecimalAndIdiom() {
        assertEquals(
            listOf("maju 1.5 meter", "diam 10 detik", "belok kanan"),
            ClauseSplitter.split("maju 1,5 meter kemudian diam 10 detik lalu belok kanan")
        )
        assertEquals(
            listOf("tolong nyalain lampu depan", "atur kecepatan 200", "maju 50 cm dong"),
            ClauseSplitter.split("tolong nyalain lampu depan terus atur kecepatan 200 dan maju 50 cm dong")
        )
        assertEquals(
            listOf("maju terus pantang mundur"),
            ClauseSplitter.split("maju terus pantang mundur")
        )
    }

    @Test
    fun actionParameterExtractor_extractsExpectedActions() {
        assertEquals(
            RobotAction.Move(MoveDirection.FORWARD, 2250),
            ActionParameterExtractor.extract(IntentLabel.FORWARD, "maju 1 meter")
        )
        assertEquals(
            RobotAction.Move(MoveDirection.BACKWARD, 3375),
            ActionParameterExtractor.extract(IntentLabel.BACKWARD, "mundur satu setengah meter")
        )
        assertEquals(
            RobotAction.Move(MoveDirection.LEFT, 350),
            ActionParameterExtractor.extract(IntentLabel.LEFT, "belok kiri 45 derajat")
        )
        assertEquals(
            RobotAction.Move(MoveDirection.RIGHT, 700),
            ActionParameterExtractor.extract(IntentLabel.RIGHT, "belok kanan")
        )
        assertEquals(
            RobotAction.Stop(10_000),
            ActionParameterExtractor.extract(IntentLabel.STOP, "diam 10 detik")
        )
        assertEquals(
            RobotAction.SetSpeed(178),
            ActionParameterExtractor.extract(IntentLabel.SPEED_SET, "kecepatan 50 persen")
        )
        assertEquals(
            RobotAction.SetSpeed(200),
            ActionParameterExtractor.extract(IntentLabel.SPEED_SET, "atur kecepatan 200")
        )
        assertEquals(
            RobotAction.SetMode(RobotMode.AVOID),
            ActionParameterExtractor.extract(IntentLabel.MODE_AVOID, "mode hindari rintangan")
        )
        assertEquals(
            RobotAction.SetLight(true),
            ActionParameterExtractor.extract(IntentLabel.LIGHT_ON, "nyalain lampu")
        )
        assertNull(ActionParameterExtractor.extract(IntentLabel.UNKNOWN, "halo apa kabar"))
    }

    @Test
    fun wakeWordParser_supportsOptionalAndStrictModes() {
        val withWake = WakeWordParser.parse("Hei smart car, maju 1 meter", "smart car", requireWakeWord = false)
        assertTrue(withWake is WakeWordResult.Command)
        assertEquals("maju 1 meter", (withWake as WakeWordResult.Command).commandText)
        assertTrue(withWake.wakeWordDetected)

        val withoutWakeOptional = WakeWordParser.parse("maju 1 meter", "smart car", requireWakeWord = false)
        assertTrue(withoutWakeOptional is WakeWordResult.Command)
        assertEquals("maju 1 meter", (withoutWakeOptional as WakeWordResult.Command).commandText)
        assertFalse(withoutWakeOptional.wakeWordDetected)

        val greetingOnly = WakeWordParser.parse("Hei smart car", "smart car", requireWakeWord = true)
        assertTrue(greetingOnly is WakeWordResult.GreetingOnly)

        val rejected = WakeWordParser.parse("maju 1 meter", "smart car", requireWakeWord = true)
        assertTrue(rejected is WakeWordResult.MissingWakeWord)
    }

    @Test
    fun actionParameterExtractor_respectsCustomAdvancedCalibrationAndNarration() {
        val custom = AppSettings(
            msPerMeter = 3500,
            msPerCm = 40,
            turn90DegMs = 1000,
            slowPwm = 135,
            mediumPwm = 195,
            fastPwm = 240,
            maxActionDurationMs = 15_000
        )

        assertEquals(
            RobotAction.Move(MoveDirection.FORWARD, 3500),
            ActionParameterExtractor.extract(IntentLabel.FORWARD, "maju 1 meter", custom)
        )
        assertEquals(
            RobotAction.Move(MoveDirection.FORWARD, 400),
            ActionParameterExtractor.extract(IntentLabel.FORWARD, "maju 10 cm", custom)
        )
        assertEquals(
            RobotAction.Move(MoveDirection.LEFT, 1000),
            ActionParameterExtractor.extract(IntentLabel.LEFT, "belok kiri 90 derajat", custom)
        )
        assertEquals(
            RobotAction.SetSpeed(135),
            ActionParameterExtractor.extract(IntentLabel.SPEED_SET, "jalan pelan", custom)
        )
        assertEquals(
            RobotAction.Stop(15_000),
            ActionParameterExtractor.extract(IntentLabel.STOP, "diam 20 detik", custom)
        )

        val step = ActionParameterExtractor.toNarratedStep(
            RobotAction.Move(MoveDirection.BACKWARD, 3500),
            "mundur 1 meter"
        )
        assertEquals("Mundur 1 meter", step.spokenCue)
    }

    @Test
    fun bilingualNumbersUnitsUturnAndNudge_extractExpectedActions() {
        assertEquals(45.0, TextNormalizer.extractNumericValue("turn forty five degrees")!!, 1e-6)
        assertEquals(1.5, TextNormalizer.extractNumericValue("go forward one and a half meters")!!, 1e-6)
        assertEquals(200.0, TextNormalizer.extractNumericValue("set speed to two hundred")!!, 1e-6)
        assertEquals(25.0, TextNormalizer.extractNumericValue("maju dua puluh lima cm")!!, 1e-6)

        assertEquals(
            RobotAction.Move(MoveDirection.FORWARD, 1250),
            ActionParameterExtractor.extract(IntentLabel.FORWARD, "go forward 50cm")
        )
        assertEquals(
            RobotAction.Move(MoveDirection.FORWARD, 4500),
            ActionParameterExtractor.extract(IntentLabel.FORWARD, "go forward 2m")
        )
        assertEquals(
            RobotAction.Move(MoveDirection.LEFT, 3000),
            ActionParameterExtractor.extract(IntentLabel.LEFT, "turn left 3s")
        )
        assertEquals(
            RobotAction.Move(MoveDirection.RIGHT, 700),
            ActionParameterExtractor.extract(IntentLabel.RIGHT, "turn right 90deg")
        )
        assertEquals(
            RobotAction.Move(MoveDirection.BACKWARD, 1250),
            ActionParameterExtractor.extract(IntentLabel.BACKWARD, "mundurin 50 senti")
        )
        assertEquals(
            RobotAction.Move(MoveDirection.RIGHT, 350),
            ActionParameterExtractor.extract(IntentLabel.RIGHT, "belo kanan 45 drajat")
        )

        // U-turn -> 180 degrees (2 * 700ms default)
        assertEquals(
            RobotAction.Move(MoveDirection.RIGHT, 1400),
            ActionParameterExtractor.extract(IntentLabel.RIGHT, "putar balik")
        )
        assertEquals(
            RobotAction.Move(MoveDirection.RIGHT, 1400),
            ActionParameterExtractor.extract(IntentLabel.RIGHT, "do a u-turn")
        )
        assertEquals(
            "Putar balik 180 derajat",
            ActionParameterExtractor.toNarratedStep(
                RobotAction.Move(MoveDirection.RIGHT, 1400),
                "putar balik"
            ).spokenCue
        )

        // Short-nudge slang
        assertEquals(
            RobotAction.Move(MoveDirection.FORWARD, 625),
            ActionParameterExtractor.extract(IntentLabel.FORWARD, "maju dikit")
        )
        assertEquals(
            RobotAction.Move(MoveDirection.LEFT, 315),
            ActionParameterExtractor.extract(IntentLabel.LEFT, "belok kiri sedikit")
        )
        assertEquals(
            RobotAction.Stop(1500),
            ActionParameterExtractor.extract(IntentLabel.STOP, "wait a bit")
        )

        // English & Indonesian slang speed presets
        assertEquals(
            RobotAction.SetSpeed(120),
            ActionParameterExtractor.extract(IntentLabel.SPEED_SET, "slow down")
        )
        assertEquals(
            RobotAction.SetSpeed(120),
            ActionParameterExtractor.extract(IntentLabel.SPEED_SET, "lebih pelan")
        )
        assertEquals(
            RobotAction.SetSpeed(120),
            ActionParameterExtractor.extract(IntentLabel.SPEED_SET, "santai")
        )
        assertEquals(
            RobotAction.SetSpeed(180),
            ActionParameterExtractor.extract(IntentLabel.SPEED_SET, "medium speed")
        )
        assertEquals(
            RobotAction.SetSpeed(255),
            ActionParameterExtractor.extract(IntentLabel.SPEED_SET, "full speed")
        )
    }

    @Test
    fun subwordHasherAndTokenizer_matchPythonParityBitForBit() {
        assertEquals(991, TextNormalizer.fnv1aBucket("<maj"))
        assertArrayEquals(intArrayOf(1713, 282, 468, 1296, 991, 1929, 1125, 0), TextNormalizer.extractSubwordIds("maju"))
        assertArrayEquals(intArrayOf(1747, 576, 1921, 710, 141, 170, 248, 65), TextNormalizer.extractSubwordIds("lampunya"))
        assertArrayEquals(intArrayOf(1540, 690, 483, 1564, 392, 1621, 715, 1927), TextNormalizer.extractSubwordIds("belok"))
        assertArrayEquals(intArrayOf(484, 1205, 2043, 1350, 62, 415, 1727, 1213), TextNormalizer.extractSubwordIds("forward"))
        assertArrayEquals(intArrayOf(86, 554, 1551, 1482, 1881, 1352, 1482, 1891), TextNormalizer.extractSubwordIds("headlights"))
        assertArrayEquals(intArrayOf(1665, 1695, 924, 1012, 100, 1734, 304, 50), TextNormalizer.extractSubwordIds("mundurin"))
        assertArrayEquals(IntArray(8), TextNormalizer.extractSubwordIds(TextNormalizer.NUM_TOKEN))
        assertArrayEquals(IntArray(8), TextNormalizer.extractSubwordIds(TextNormalizer.PAD_TOKEN))

        val tokens = TextNormalizer.tokenizeForSequence("Don't turn left, go forward 1,5m 45°!")
        assertEquals(
            listOf("dont", "turn", "left", "go", "forward", "1.5", "m", "45", "derajat"),
            tokens.map { it.raw }
        )
        assertEquals(
            listOf("dont", "turn", "left", "go", "forward", "<NUM>", "m", "<NUM>", "derajat"),
            tokens.map { it.modelToken }
        )
    }

    @Test
    fun bioSpanDecoder_handlesMultiActionStrayITagConsecutiveSameIntentAndThresholds() {
        val labels = listOf("O", "B-FORWARD", "I-FORWARD", "B-RIGHT", "I-RIGHT")
        fun row(idx: Int, prob: Float): FloatArray = FloatArray(labels.size) { if (it == idx) prob else 0.01f }

        // Multi-action with consecutive RIGHT spans + stray I-FORWARD recovery + low-confidence token
        val raw = listOf("maju", "1", "meter", "kanan", "putar", "balik", "jangan", "bisa")
        val probs = arrayOf(
            row(2, 0.90f), // stray I-FORWARD -> starts FORWARD span
            row(2, 0.92f), // I-FORWARD -> continues
            row(2, 0.88f), // I-FORWARD -> continues
            row(3, 0.95f), // B-RIGHT -> first RIGHT
            row(3, 0.93f), // B-RIGHT -> consecutive second RIGHT!
            row(4, 0.91f), // I-RIGHT -> continues second RIGHT
            row(0, 0.99f), // O
            row(1, 0.48f)  // below tokenThreshold 0.50 -> ignored
        )

        val decoded = BioSpanDecoder.decode(raw, probs, labels)
        assertEquals(3, decoded.size)
        assertEquals("maju 1 meter", decoded[0].spanText)
        assertEquals(IntentLabel.FORWARD, decoded[0].intent)
        assertEquals("kanan", decoded[1].spanText)
        assertEquals(IntentLabel.RIGHT, decoded[1].intent)
        assertEquals("putar balik", decoded[2].spanText)
        assertEquals(IntentLabel.RIGHT, decoded[2].intent)

        // Span below spanThreshold (0.60) is dropped
        val lowSpan = BioSpanDecoder.decode(
            listOf("maju"),
            arrayOf(row(1, 0.56f)),
            labels,
            tokenThreshold = 0.50f,
            spanThreshold = 0.60f
        )
        assertTrue(lowSpan.isEmpty())
    }

    @Test
    fun bioSpanDecoder_blocksParameterOnlySpansAndRecoversOrphanPauseFromSttSlip() {
        val labels = listOf(
            "O", "B-FORWARD", "I-FORWARD", "B-BACKWARD", "I-BACKWARD", "B-STOP", "I-STOP"
        )
        fun row(idx: Int, prob: Float): FloatArray = FloatArray(labels.size) { if (it == idx) prob else 0.01f }

        // Simulates exact real-device STT output: "maju 1 meter di yang 1 detik mundur 1 meter"
        val raw = listOf("maju", "1", "meter", "di", "yang", "1", "detik", "mundur", "1", "meter")
        val probs = arrayOf(
            row(1, 0.97f), // maju -> B-FORWARD
            row(2, 0.96f), // 1 -> I-FORWARD
            row(2, 0.96f), // meter -> I-FORWARD
            row(0, 0.21f), // di -> O (below threshold -> O)
            row(0, 0.96f), // yang -> O
            row(4, 0.36f), // 1 -> I-BACKWARD (below threshold -> O)
            row(4, 0.87f), // detik -> stray I-BACKWARD!
            row(3, 0.97f), // mundur -> B-BACKWARD
            row(4, 0.97f), // 1 -> I-BACKWARD
            row(4, 0.96f)  // meter -> I-BACKWARD
        )

        val rawOnly = BioSpanDecoder.decode(raw, probs, labels, recoverOrphanPause = false)
        assertEquals(2, rawOnly.size)
        assertEquals("maju 1 meter", rawOnly[0].spanText)
        assertEquals(IntentLabel.FORWARD, rawOnly[0].intent)
        assertEquals("mundur 1 meter", rawOnly[1].spanText)
        assertEquals(IntentLabel.BACKWARD, rawOnly[1].intent)

        val recovered = BioSpanDecoder.decode(raw, probs, labels, recoverOrphanPause = true)
        assertEquals(3, recovered.size)
        assertEquals("maju 1 meter", recovered[0].spanText)
        assertEquals(IntentLabel.FORWARD, recovered[0].intent)
        assertEquals("1 detik", recovered[1].spanText)
        assertEquals(IntentLabel.STOP, recovered[1].intent)
        assertEquals(BioSpanDecoder.DEFAULT_ORPHAN_PAUSE_CONFIDENCE, recovered[1].confidence, 1e-6f)
        assertEquals("mundur 1 meter", recovered[2].spanText)
        assertEquals(IntentLabel.BACKWARD, recovered[2].intent)

        val action = ActionParameterExtractor.extract(recovered[1].intent, recovered[1].spanText)
        assertEquals(RobotAction.Stop(1000), action)
        assertEquals("Diam 1 detik", ActionParameterExtractor.toNarratedStep(action!!, recovered[1].spanText).spokenCue)
    }

    @Test
    fun bioSpanDecoder_recoversDiamSlipAtChainBoundaryAndRespectsNegationAndStandaloneGuards() {
        val labels = listOf("O", "B-FORWARD", "I-FORWARD", "B-BACKWARD", "I-BACKWARD")
        fun row(idx: Int, prob: Float): FloatArray = FloatArray(labels.size) { if (it == idx) prob else 0.01f }

        // End-of-chain "di yang 1 detik" -> recovers STOP
        val endRaw = listOf("maju", "1", "meter", "di", "yang", "1", "detik")
        val endProbs = arrayOf(
            row(1, 0.97f), row(2, 0.96f), row(2, 0.96f),
            row(0, 0.95f), row(0, 0.95f), row(0, 0.95f), row(0, 0.95f)
        )
        val endSpans = BioSpanDecoder.decode(endRaw, endProbs, labels)
        assertEquals(2, endSpans.size)
        assertEquals(IntentLabel.FORWARD, endSpans[0].intent)
        assertEquals(IntentLabel.STOP, endSpans[1].intent)
        assertEquals("1 detik", endSpans[1].spanText)

        // Negation guard blocks STOP recovery
        val negRaw = listOf("maju", "1", "meter", "jangan", "1", "detik", "mundur", "1", "meter")
        val negProbs = arrayOf(
            row(1, 0.97f), row(2, 0.96f), row(2, 0.96f),
            row(0, 0.99f), row(0, 0.95f), row(0, 0.95f),
            row(3, 0.97f), row(4, 0.97f), row(4, 0.96f)
        )
        val negSpans = BioSpanDecoder.decode(negRaw, negProbs, labels)
        assertEquals(listOf(IntentLabel.FORWARD, IntentLabel.BACKWARD), negSpans.map { it.intent })

        // Standalone durations without any real action span stay empty
        assertTrue(
            BioSpanDecoder.decode(
                listOf("5", "detik", "lagi", "hujan"),
                Array(4) { row(0, 0.95f) },
                labels
            ).isEmpty()
        )
        assertTrue(
            BioSpanDecoder.decode(
                listOf("1", "detik"),
                Array(2) { row(0, 0.95f) },
                labels
            ).isEmpty()
        )

        // Parameter-only B- tags ("detik", "1", "50 cm") are rejected even at 0.95 confidence
        assertTrue(BioSpanDecoder.decode(listOf("detik"), arrayOf(row(3, 0.95f)), labels).isEmpty())
        assertTrue(BioSpanDecoder.decode(listOf("1"), arrayOf(row(3, 0.95f)), labels).isEmpty())
        assertTrue(
            BioSpanDecoder.decode(
                listOf("50", "cm"),
                arrayOf(row(3, 0.95f), row(4, 0.95f)),
                labels
            ).isEmpty()
        )
    }

    @Test
    fun bioSpanDecoder_rejectsPureNegationDurationSpansButAllowsValidNegatedStopVerbs() {
        val labels = listOf(
            "O", "B-FORWARD", "I-FORWARD", "B-BACKWARD", "I-BACKWARD", "B-STOP", "I-STOP"
        )
        fun row(idx: Int, prob: Float): FloatArray = FloatArray(labels.size) { if (it == idx) prob else 0.01f }

        // "jangan 1 detik" tagged directly as B-STOP I-STOP I-STOP (0.96) must be blocked
        val rawNegDur = listOf("maju", "1", "meter", "jangan", "1", "detik", "mundur", "1", "meter")
        val probsNegDur = arrayOf(
            row(1, 0.97f), row(2, 0.96f), row(2, 0.96f),
            row(5, 0.96f), row(6, 0.96f), row(6, 0.97f),
            row(3, 0.97f), row(4, 0.97f), row(4, 0.96f)
        )
        val decodedNegDur = BioSpanDecoder.decode(rawNegDur, probsNegDur, labels)
        assertEquals(listOf(IntentLabel.FORWARD, IntentLabel.BACKWARD), decodedNegDur.map { it.intent })

        // Legitimate negated stop verb ("jangan gerak") still emits STOP
        val rawStop = listOf("jangan", "gerak")
        val probsStop = arrayOf(row(5, 0.96f), row(6, 0.96f))
        val decodedStop = BioSpanDecoder.decode(rawStop, probsStop, labels)
        assertEquals(1, decodedStop.size)
        assertEquals(IntentLabel.STOP, decodedStop[0].intent)
        assertEquals("jangan gerak", decodedStop[0].spanText)
    }

    @Test
    fun bioSpanDecoder_stitchWindowedProbsPreservesSpansAcross48TokenBoundary() {
        val labels = listOf("O", "B-FORWARD", "I-FORWARD")
        fun row(idx: Int, prob: Float): FloatArray = FloatArray(labels.size) { if (it == idx) prob else 0.01f }

        val raw = MutableList(60) { "ok" }
        // Span 1 in overlap interior (41..43)
        raw[41] = "maju"; raw[42] = "1"; raw[43] = "meter"
        // Span 2 crossing the 48-token boundary (47..49)
        raw[47] = "maju"; raw[48] = "1"; raw[49] = "meter"

        val windows = mutableListOf<Pair<Int, Int>>()
        val stitched = BioSpanDecoder.stitchWindowedProbs(
            totalTokens = raw.size,
            maxLen = 48,
            overlap = 12
        ) { start, end ->
            windows.add(start to end)
            Array(48) { local ->
                val global = start + local
                when {
                    global >= end -> row(0, 0.99f)
                    // Simulate degraded context at the right edge of window 0 (>= 42)
                    start == 0 && global >= 42 -> row(0, 0.95f)
                    global == 41 || global == 47 -> row(1, 0.97f)
                    global == 42 || global == 43 || global == 48 || global == 49 -> row(2, 0.96f)
                    else -> row(0, 0.99f)
                }
            }
        }

        assertEquals(listOf(0 to 48, 36 to 60), windows)
        assertEquals(60, stitched.size)

        val decoded = BioSpanDecoder.decode(raw, stitched, labels)
        assertEquals(2, decoded.size)
        assertEquals("maju 1 meter", decoded[0].spanText)
        assertEquals(IntentLabel.FORWARD, decoded[0].intent)
        assertEquals("maju 1 meter", decoded[1].spanText)
        assertEquals(IntentLabel.FORWARD, decoded[1].intent)
        assertEquals(
            RobotAction.Move(MoveDirection.FORWARD, 2250),
            ActionParameterExtractor.extract(decoded[1].intent, decoded[1].spanText)
        )
    }

    @Test
    fun speechLanguage_resolvesTagsAndDefaultsToIndonesian() {
        assertEquals(SpeechLanguage.INDONESIAN, AppSettings().speechLanguage)
        assertEquals(SpeechLanguage.INDONESIAN, SpeechLanguage.fromTag("id-ID"))
        assertEquals(SpeechLanguage.ENGLISH, SpeechLanguage.fromTag("en-US"))
        assertEquals(SpeechLanguage.ENGLISH, SpeechLanguage.fromTag("EN-US"))
        assertEquals(SpeechLanguage.INDONESIAN, SpeechLanguage.fromTag(null))
        assertEquals(SpeechLanguage.INDONESIAN, SpeechLanguage.fromTag("unknown"))
    }

    @Test
    fun spinAndPatrolModes_extractNarrateAndResolveIds() {
        assertEquals(RobotMode.SPIN, RobotMode.fromId(3))
        assertEquals(RobotMode.PATROL, RobotMode.fromId(4))
        assertEquals(RobotMode.MANUAL, RobotMode.fromId(99))

        val spinAction = ActionParameterExtractor.extract(IntentLabel.MODE_SPIN, "mode spin")
        assertEquals(RobotAction.SetMode(RobotMode.SPIN), spinAction)
        assertEquals("Mode berputar", ActionParameterExtractor.toNarratedStep(spinAction!!).spokenCue)

        val patrolAction = ActionParameterExtractor.extract(IntentLabel.MODE_PATROL, "mode patroli")
        assertEquals(RobotAction.SetMode(RobotMode.PATROL), patrolAction)
        assertEquals("Mode patroli", ActionParameterExtractor.toNarratedStep(patrolAction!!).spokenCue)
    }

    @Test
    fun autoDimAndLightActions_stayIsolatedInExtractorAndNarration() {
        val dimOn = ActionParameterExtractor.extract(IntentLabel.AUTODIM_ON, "nyalakan auto dim")
        assertEquals(RobotAction.SetAutoDim(true), dimOn)
        assertEquals("Aktifkan auto dim", ActionParameterExtractor.toNarratedStep(dimOn!!).spokenCue)

        val dimOff = ActionParameterExtractor.extract(IntentLabel.AUTODIM_OFF, "matikan auto dim")
        assertEquals(RobotAction.SetAutoDim(false), dimOff)
        assertEquals("Matikan auto dim", ActionParameterExtractor.toNarratedStep(dimOff!!).spokenCue)

        assertEquals(
            RobotAction.SetLight(true),
            ActionParameterExtractor.extract(IntentLabel.LIGHT_ON, "nyalakan lampu")
        )
        assertEquals(
            RobotAction.SetLight(false),
            ActionParameterExtractor.extract(IntentLabel.LIGHT_OFF, "matikan lampu")
        )
    }
}
