package com.jonathangunawan.smartcar

import com.jonathangunawan.smartcar.data.local.IntentClassifier
import com.jonathangunawan.smartcar.data.local.IntentPrediction
import com.jonathangunawan.smartcar.data.local.OfflineCommandProcessor
import com.jonathangunawan.smartcar.data.remote.LlmRouterClient
import com.jonathangunawan.smartcar.data.repository.CommandInterpreter
import com.jonathangunawan.smartcar.domain.model.ActiveAiSource
import com.jonathangunawan.smartcar.domain.model.AiEngineMode
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.CommandResolution
import com.jonathangunawan.smartcar.domain.model.IntentLabel
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotAction
import com.jonathangunawan.smartcar.domain.model.SignalQuality
import com.jonathangunawan.smartcar.domain.model.SignalStatus
import com.jonathangunawan.smartcar.domain.parser.ActionSpanPrediction
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CommandInterpreterTest {

    private lateinit var server: MockWebServer

    private val fakeClassifier = object : IntentClassifier {
        override fun predict(clause: String): IntentPrediction {
            val lower = clause.lowercase()
            return when {
                "maju" in lower -> IntentPrediction(IntentLabel.FORWARD, 0.98f)
                "lampu" in lower -> IntentPrediction(IntentLabel.LIGHT_ON, 0.95f)
                else -> IntentPrediction(IntentLabel.UNKNOWN, 0.4f)
            }
        }
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun autoMode_prioritizesLlmAndMarksAutoLlmWhenSuccess() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"choices":[{"message":{"content":"{\"voice_reply\":\"Oke maju\",\"actions\":[{\"cmd\":\"forward\",\"dur\":1500}]}"}}]}"""
            )
        )

        val interpreter = CommandInterpreter(
            llmClient = LlmRouterClient(),
            offlineProcessor = OfflineCommandProcessor(fakeClassifier)
        )
        val settings = AppSettings(
            routerUrl = server.url("/v1").toString(),
            routerModel = "auto-combo"
        )

        val progress = mutableListOf<ActiveAiSource>()
        val result = interpreter.interpret(
            rawInput = "maju",
            engineMode = AiEngineMode.AUTO,
            settings = settings,
            isInternetAvailable = true,
            onStatusProgress = { progress.add(it) }
        )

        assertTrue(ActiveAiSource.AUTO_TRYING_LLM in progress)
        assertTrue(result is CommandResolution.Executed)
        val exec = result as CommandResolution.Executed
        assertEquals(ActiveAiSource.AUTO_LLM, exec.source)
        assertEquals("Oke maju", exec.voiceReply)
        assertEquals(listOf(RobotAction.Move(MoveDirection.FORWARD, 1500)), exec.actions)
    }

    @Test
    fun autoMode_fallsBackToMlOfflineWhenLlmFailsOrOffline() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"message":"Gateway down"}}"""))

        val interpreter = CommandInterpreter(
            llmClient = LlmRouterClient(),
            offlineProcessor = OfflineCommandProcessor(fakeClassifier)
        )
        val settings = AppSettings(
            routerUrl = server.url("/v1").toString(),
            routerModel = "auto-combo"
        )

        val result = interpreter.interpret(
            rawInput = "nyalakan lampu lalu maju 1 meter",
            engineMode = AiEngineMode.AUTO,
            settings = settings,
            isInternetAvailable = true
        )

        assertTrue(result is CommandResolution.Executed)
        val exec = result as CommandResolution.Executed
        assertEquals(ActiveAiSource.AUTO_ML_FALLBACK, exec.source)
        assertNotNull(exec.fallbackReason)
        assertEquals(
            listOf(
                RobotAction.SetLight(true),
                RobotAction.Move(MoveDirection.FORWARD, 2250)
            ),
            exec.actions
        )
    }

    @Test
    fun llmMode_doesNotFallbackWhenLlmFails() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"Invalid key"}}"""))

        val interpreter = CommandInterpreter(
            llmClient = LlmRouterClient(),
            offlineProcessor = OfflineCommandProcessor(fakeClassifier)
        )
        val settings = AppSettings(
            routerUrl = server.url("/v1").toString(),
            routerModel = "auto-combo"
        )

        val result = interpreter.interpret(
            rawInput = "maju",
            engineMode = AiEngineMode.LLM,
            settings = settings,
            isInternetAvailable = true
        )

        assertTrue(result is CommandResolution.Failed)
        assertEquals(ActiveAiSource.LLM_ONLY, (result as CommandResolution.Failed).source)
    }

    @Test
    fun signalStatus_evaluatesBottleneckAndLatency() {
        val status = SignalStatus.evaluate(
            isConnected = true,
            androidRssiDbm = -50,
            wemosRssiDbm = -72,
            latencyMs = 25,
            wifiMode = "STA",
            transportLabel = "Wi-Fi"
        )
        assertEquals(SignalQuality.FAIR, status.quality)
        assertEquals(-72, status.primaryDbm)

        val apStatus = SignalStatus.evaluate(
            isConnected = true,
            androidRssiDbm = null,
            wemosRssiDbm = 0,
            latencyMs = 30,
            wifiMode = "AP",
            transportLabel = "Wi-Fi (Lokal)"
        )
        assertEquals(SignalQuality.EXCELLENT, apStatus.quality)
    }

    @Test
    fun signalQuality_appliesHysteresisAroundBoundaries() {
        assertEquals(SignalQuality.GOOD, SignalQuality.fromRssiDbm(-68, previous = SignalQuality.GOOD))
        assertEquals(SignalQuality.FAIR, SignalQuality.fromRssiDbm(-68, previous = SignalQuality.FAIR))
        assertEquals(SignalQuality.FAIR, SignalQuality.fromRssiDbm(-80, previous = SignalQuality.FAIR))
        assertEquals(SignalQuality.WEAK, SignalQuality.fromRssiDbm(-82, previous = SignalQuality.FAIR))
        assertEquals(SignalQuality.FAIR, SignalQuality.fromRssiDbm(-78, previous = SignalQuality.WEAK))
    }

    @Test
    fun offlineCommandProcessor_usesPredictSequenceWithoutConjunctions() {
        val sequenceClassifier = object : IntentClassifier {
            override fun predict(clause: String): IntentPrediction =
                IntentPrediction(IntentLabel.UNKNOWN, 0f)

            override fun predictSequence(fullCommand: String): List<ActionSpanPrediction> {
                assertEquals("nyalain lampu maju 1 meter belok kanan", fullCommand)
                return listOf(
                    ActionSpanPrediction("nyalain lampu", IntentLabel.LIGHT_ON, 0.99f),
                    ActionSpanPrediction("maju 1 meter", IntentLabel.FORWARD, 0.97f),
                    ActionSpanPrediction("belok kanan", IntentLabel.RIGHT, 0.96f)
                )
            }
        }

        val processor = OfflineCommandProcessor(sequenceClassifier)
        val exec = processor.process(
            commandText = "nyalain lampu maju 1 meter belok kanan",
            source = ActiveAiSource.ML_ONLY
        )

        assertEquals(
            listOf(
                RobotAction.SetLight(true),
                RobotAction.Move(MoveDirection.FORWARD, 2250),
                RobotAction.Move(MoveDirection.RIGHT, 700)
            ),
            exec.actions
        )
        assertEquals("Nyalakan lampu, lalu Maju 1 meter, lalu Belok kanan", exec.voiceReply)
        assertEquals(3, exec.debugSteps.size)
        assertEquals("maju 1 meter", exec.debugSteps[1].clause)
    }
}
