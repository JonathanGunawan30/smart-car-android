package com.jonathangunawan.smartcar

import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.IntentLabel
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotAction
import com.jonathangunawan.smartcar.domain.model.RobotMode
import com.jonathangunawan.smartcar.domain.parser.ActionParameterExtractor
import com.jonathangunawan.smartcar.domain.parser.ClauseSplitter
import com.jonathangunawan.smartcar.domain.parser.TextNormalizer
import com.jonathangunawan.smartcar.domain.parser.WakeWordParser
import com.jonathangunawan.smartcar.domain.parser.WakeWordResult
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
}
