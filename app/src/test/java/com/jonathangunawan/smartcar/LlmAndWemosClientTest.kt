package com.jonathangunawan.smartcar

import com.jonathangunawan.smartcar.data.remote.LlmRouterClient
import com.jonathangunawan.smartcar.data.remote.WemosApiClient
import com.jonathangunawan.smartcar.data.remote.WemosWebSocketClient
import com.jonathangunawan.smartcar.data.repository.SmartCarRepository
import com.jonathangunawan.smartcar.domain.model.ActionStep
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotAction
import com.jonathangunawan.smartcar.domain.model.RobotMode
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LlmAndWemosClientTest {

    private lateinit var server: MockWebServer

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
    fun normalizeChatCompletionsUrl_handlesAllRouterFormats() {
        assertEquals(
            "http://192.168.0.7:20128/v1/chat/completions",
            LlmRouterClient.normalizeChatCompletionsUrl("http://192.168.0.7:20128")
        )
        assertEquals(
            "https://openrouter.ai/api/v1/chat/completions",
            LlmRouterClient.normalizeChatCompletionsUrl("https://openrouter.ai/api/v1/")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            LlmRouterClient.normalizeChatCompletionsUrl("https://api.openai.com/v1/chat/completions")
        )
    }

    @Test
    fun llmRouterClient_parsesStandardAndSseResponses() = runTest {
        val jsonBody = """
            {
              "choices": [
                {
                  "message": {
                    "content": "```json\n{\"voice_reply\":\"Siap maju\",\"actions\":[{\"cmd\":\"speed\",\"val\":200},{\"cmd\":\"forward\",\"dur\":2200}]}\n```"
                  }
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(jsonBody))

        val client = LlmRouterClient()
        val settings = AppSettings(
            routerUrl = server.url("/v1").toString(),
            routerModel = "auto-combo",
            routerApiKey = "secret-key"
        )

        val result = client.query("maju satu meter", settings)
        assertTrue(result.isSuccess)
        val plan = result.getOrThrow()
        assertEquals("Siap maju", plan.voiceReply)
        assertEquals(
            listOf(
                RobotAction.SetSpeed(200),
                RobotAction.Move(MoveDirection.FORWARD, 2200)
            ),
            plan.actions
        )

        val recorded = server.takeRequest()
        assertEquals("Bearer secret-key", recorded.getHeader("Authorization"))
        assertEquals("/v1/chat/completions", recorded.path)

        val sseBody = """
            data: {"choices":[{"delta":{"content":"{\"voice_reply\":\"Lampu nyala\","}}]}
            data: {"choices":[{"delta":{"content":"\"actions\":[{\"cmd\":\"light\",\"state\":1}]}"}}]}
            data: [DONE]
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(sseBody))

        val sseResult = client.query("nyalakan lampu", settings)
        assertTrue(sseResult.isSuccess)
        val ssePlan = sseResult.getOrThrow()
        assertEquals("Lampu nyala", ssePlan.voiceReply)
        assertEquals(listOf(RobotAction.SetLight(true)), ssePlan.actions)
    }

    @Test
    fun wemosApiClient_fetchesTelemetryAndSendsControlCommands() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"distance":28,"lamp":true,"speed":190,"mode":1,"rssi":-59,"wifiMode":"STA","ip":"192.168.0.15","uptimeMs":5000}"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))

        val baseUrl = server.url("/").toString().trimEnd('/')
        val wemos = WemosApiClient()

        val telemetry = wemos.fetchTelemetry(baseUrl).getOrThrow()
        assertEquals(28, telemetry.distanceCm)
        assertTrue(telemetry.lampOn)
        assertEquals(190, telemetry.speed)
        assertEquals(RobotMode.AVOID, telemetry.mode)
        assertEquals(-59, telemetry.rssiDbm)
        assertEquals("STA", telemetry.wifiMode)

        val moveResult = wemos.sendMove(baseUrl, MoveDirection.FORWARD, holdWatchdog = true)
        assertTrue(moveResult.isSuccess)

        server.takeRequest()
        val moveReq = server.takeRequest()
        assertEquals("/api/control?cmd=forward&hold=1", moveReq.path)
    }

    @Test
    fun smartCarRepository_serializesHoldSkipsStaleAndRetriesStop() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"status":"error"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))

        val baseUrl = server.url("/").toString().trimEnd('/')
        val repo = SmartCarRepository(WemosApiClient())

        assertTrue(repo.sendManualMoveHold(baseUrl, MoveDirection.LEFT).isSuccess)
        // Keepalive yang dilepas sebelum dieksekusi tidak boleh mengirim request
        assertTrue(
            repo.sendManualMoveHold(baseUrl, MoveDirection.LEFT) { false }.isSuccess
        )
        // Stop gagal pertama akan otomatis retry sekali lagi
        assertTrue(repo.emergencyStop(baseUrl).isSuccess)

        assertEquals(3, server.requestCount)
        assertEquals("/api/control?cmd=left&hold=1", server.takeRequest().path)
        assertEquals("/api/control?cmd=stop", server.takeRequest().path)
        assertEquals("/api/control?cmd=stop", server.takeRequest().path)
    }

    @Test
    fun llmPrompt_injectsCustomCalibrationAndParsesPerStepSpeech() {
        val custom = AppSettings(msPerMeter = 3000, msPerCm = 30, turn90DegMs = 850)
        val prompt = LlmRouterClient.buildSystemPrompt("smart car", custom)
        assertTrue(prompt.contains("1 meter = 3000 ms"))
        assertTrue(prompt.contains("Belok 90 derajat = 850 ms"))

        val plan = LlmRouterClient.parsePlanJson(
            """{"voice_reply":"Siap","actions":[{"cmd":"forward","dur":3000,"say":"Maju satu meter"},{"cmd":"light","state":1,"say":"Nyalakan lampu"}]}""",
            custom
        )
        assertEquals(2, plan.steps.size)
        assertEquals("Maju satu meter", plan.steps[0].spokenCue)
        assertEquals("Nyalakan lampu", plan.steps[1].spokenCue)
    }

    @Test
    fun smartCarRepository_executeActionQueueNotifiesPerStepInOrder() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok","lamp":true}"""))

        val baseUrl = server.url("/").toString().trimEnd('/')
        val repo = SmartCarRepository(WemosApiClient())
        val steps = listOf(
            ActionStep(RobotAction.Move(MoveDirection.FORWARD, 100), "Maju"),
            ActionStep(RobotAction.SetLight(true), "Nyalakan lampu")
        )

        val observed = mutableListOf<String>()
        val result = repo.executeActionQueue(baseUrl, steps) { idx, total, step, isLast ->
            observed.add("${idx + 1}/$total:${step.spokenCue}:$isLast")
        }

        assertTrue(result.isSuccess)
        assertEquals(listOf("1/2:Maju:false", "2/2:Nyalakan lampu:true"), observed)
    }

    @Test
    fun wemosWebSocketClient_connectsReceivesTelemetryAndSendsCommands() = runBlocking {
        val receivedOnServer = mutableListOf<String>()
        val commandLatch = CountDownLatch(1)
        val serverClosedLatch = CountDownLatch(1)

        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"type":"telemetry","distance":42,"lamp":true,"speed":210,"mode":1,"rssi":-54,"wifiMode":"STA","ip":"192.168.1.50","uptimeMs":9000,"freeHeap":41000}""")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    receivedOnServer.add(text)
                    if (text.contains(""""cmd":"forward"""")) {
                        commandLatch.countDown()
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    serverClosedLatch.countDown()
                }
            })
        )

        val wsClient = WemosWebSocketClient(wsPort = server.port)
        val firstTelemetry = async(start = CoroutineStart.UNDISPATCHED) {
            wsClient.telemetry.first()
        }
        wsClient.connectIfNeeded(server.url("/").toString())

        val dto = withTimeout(3000) {
            firstTelemetry.await()
        }
        assertEquals(42, dto.distanceCm)
        assertTrue(dto.lampOn)
        assertEquals(41000L, dto.freeHeapBytes)
        assertTrue(wsClient.isConnected.value)

        assertTrue(wsClient.sendMove(MoveDirection.FORWARD, holdWatchdog = true))
        assertTrue(commandLatch.await(2, TimeUnit.SECONDS))
        assertTrue(receivedOnServer.any { it.contains(""""cmd":"forward"""") && it.contains(""""hold":1""") })

        wsClient.disconnect()
        assertTrue(serverClosedLatch.await(2, TimeUnit.SECONDS))
    }

    @Test
    fun smartCarRepository_invertsLeftAndRightWhenConfigured() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))

        val baseUrl = server.url("/").toString().trimEnd('/')
        val repo = SmartCarRepository(WemosApiClient())

        assertTrue(repo.sendManualMoveHold(baseUrl, MoveDirection.LEFT, invertSteering = true).isSuccess)
        assertTrue(repo.sendManualMoveHold(baseUrl, MoveDirection.RIGHT, invertSteering = true).isSuccess)

        assertEquals("/api/control?cmd=right&hold=1", server.takeRequest().path)
        assertEquals("/api/control?cmd=left&hold=1", server.takeRequest().path)
    }

    @Test
    fun smartCarRepository_sendsHeartbeatDuringLongMoveAndAbortsOnFailure() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"status":"error"}"""))
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"status":"error"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok","lamp":true}"""))

        val baseUrl = server.url("/").toString().trimEnd('/')
        val repo = SmartCarRepository(WemosApiClient())
        val steps = listOf(
            ActionStep(RobotAction.Move(MoveDirection.FORWARD, 2400), "Maju"),
            ActionStep(RobotAction.SetLight(true), "Nyalakan lampu")
        )

        val observed = mutableListOf<Int>()
        val result = repo.executeActionQueue(baseUrl, steps) { idx, _, _, _ ->
            observed.add(idx)
        }

        assertTrue(result.isFailure)
        assertEquals(listOf(0), observed)
        assertEquals(4, server.requestCount)
        assertEquals("/api/control?cmd=forward&dur=2400", server.takeRequest().path)
        assertEquals("/api/ping", server.takeRequest().path)
        assertEquals("/api/ping", server.takeRequest().path)
        assertEquals("/api/ping", server.takeRequest().path)
    }

    @Test
    fun llmRouterClient_setsMaxTokensParses8StepsAndRejectsLengthTruncation() = runTest {
        val compact8Actions = """{"voice_reply":"Siap menjalankan perintah.","actions":[{"cmd":"forward","dur":2300,"say":"Maju"},{"cmd":"stop","dur":1000,"say":"Diam"},{"cmd":"left","dur":850,"say":"Kiri"},{"cmd":"forward","dur":2300,"say":"Maju"},{"cmd":"stop","dur":1000,"say":"Diam"},{"cmd":"backward","dur":2300,"say":"Mundur"},{"cmd":"right","dur":850,"say":"Kanan"},{"cmd":"backward","dur":2300,"say":"Mundur"}]}"""
        val okPayload = JSONObject().apply {
            put(
                "choices",
                org.json.JSONArray().put(
                    JSONObject().apply {
                        put("finish_reason", "stop")
                        put("message", JSONObject().put("content", compact8Actions))
                    }
                )
            )
        }
        server.enqueue(MockResponse().setResponseCode(200).setBody(okPayload.toString()))

        val client = LlmRouterClient()
        val settings = AppSettings(
            routerUrl = server.url("/v1").toString(),
            routerModel = "auto-combo",
            routerApiKey = "secret-key"
        )

        val okResult = client.query("perintah 8 langkah", settings)
        assertTrue(okResult.isSuccess)
        val plan = okResult.getOrThrow()
        assertEquals(8, plan.steps.size)
        assertEquals(RobotAction.Move(MoveDirection.BACKWARD, 2300), plan.actions.last())

        val reqJson = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(LlmRouterClient.DEFAULT_MAX_TOKENS, reqJson.getInt("max_tokens"))
        assertEquals(1024, reqJson.getInt("max_tokens"))

        val truncatedPayload = JSONObject().apply {
            put(
                "choices",
                org.json.JSONArray().put(
                    JSONObject().apply {
                        put("finish_reason", "length")
                        put(
                            "message",
                            JSONObject().put(
                                "content",
                                """{"voice_reply":"Siap","actions":[{"cmd":"forward","dur":2300,"say":"Maju"}"""
                            )
                        )
                    }
                )
            )
        }
        server.enqueue(MockResponse().setResponseCode(200).setBody(truncatedPayload.toString()))

        val truncResult = client.query("perintah panjang terpotong", settings)
        assertTrue(truncResult.isFailure)
        val errMsg = truncResult.exceptionOrNull()?.message.orEmpty()
        assertTrue(errMsg.contains("finish_reason=length"))
    }

    @Test
    fun spinPatrolAndAutoDim_parseInLlmHttpWebSocketAndRepository() = runBlocking {
        // LLM supports mode 3 (Spin), mode 4 (Patrol), autodim, and anti-hallucination guard
        val prompt = LlmRouterClient.buildSystemPrompt("smart car")
        assertTrue(prompt.contains("0|1|2|3|4"))
        assertTrue(prompt.contains("3: Spinning"))
        assertTrue(prompt.contains("4: Patroli"))
        assertTrue(prompt.contains(""""cmd": "autodim""""))
        assertTrue(prompt.contains(""""actions":[]"""))

        val plan = LlmRouterClient.parsePlanJson(
            """{"voice_reply":"Siap","actions":[{"cmd":"mode","val":3,"say":"Mode berputar"},{"cmd":"mode","val":4,"say":"Mode patroli"},{"cmd":"autodim","state":1,"say":"Aktifkan auto dim"},{"cmd":"autodim","state":0,"say":"Matikan auto dim"}]}"""
        )
        assertEquals(
            listOf(
                RobotAction.SetMode(RobotMode.SPIN),
                RobotAction.SetMode(RobotMode.PATROL),
                RobotAction.SetAutoDim(true),
                RobotAction.SetAutoDim(false)
            ),
            plan.actions
        )

        // HTTP telemetry autoDim + setAutoDim + executeActionQueue ordering
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"distance":30,"lamp":false,"autoDim":true,"speed":200,"mode":4,"rssi":-58,"wifiMode":"STA","ip":"192.168.0.20","uptimeMs":7000}"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok","lamp":false,"autoDim":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok","lamp":false,"autoDim":false}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok","lamp":false,"autoDim":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok","lamp":false,"autoDim":false}"""))

        val baseUrl = server.url("/").toString().trimEnd('/')
        val api = WemosApiClient()
        val dto = api.fetchTelemetry(baseUrl).getOrThrow()
        assertTrue(dto.autoDimOn)
        assertEquals(RobotMode.PATROL, dto.mode)

        val repo = SmartCarRepository(api)
        assertEquals(true, repo.setAutoDim(baseUrl, true).getOrThrow())
        assertEquals(false, repo.setAutoDim(baseUrl, false).getOrThrow())
        assertTrue(
            repo.executeActionQueue(
                baseUrl,
                listOf(
                    ActionStep(RobotAction.SetAutoDim(true), "Aktifkan auto dim"),
                    ActionStep(RobotAction.SetLight(false), "Matikan lampu")
                )
            ).isSuccess
        )

        server.takeRequest()
        assertEquals("/api/autodim?state=1", server.takeRequest().path)
        assertEquals("/api/autodim?state=0", server.takeRequest().path)
        assertEquals("/api/autodim?state=1", server.takeRequest().path)
        assertEquals("/api/light?state=0", server.takeRequest().path)

        // WebSocket autoDim telemetry + command
        val autoDimLatch = CountDownLatch(1)
        val serverClosedLatch = CountDownLatch(1)
        val received = mutableListOf<String>()
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"type":"telemetry","distance":20,"lamp":true,"autoDim":true,"speed":210,"mode":3,"rssi":-55,"wifiMode":"STA","ip":"192.168.0.20","uptimeMs":8000}""")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    received.add(text)
                    if (text.contains(""""cmd":"autodim"""")) {
                        autoDimLatch.countDown()
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    serverClosedLatch.countDown()
                }
            })
        )
        val wsClient = WemosWebSocketClient(wsPort = server.port)
        val firstDto = async(start = CoroutineStart.UNDISPATCHED) { wsClient.telemetry.first() }
        wsClient.connectIfNeeded(server.url("/").toString())
        val wsDto = withTimeout(3000) { firstDto.await() }
        assertTrue(wsDto.autoDimOn)
        assertEquals(RobotMode.SPIN, wsDto.mode)
        assertTrue(wsClient.setAutoDim(false))
        assertTrue(autoDimLatch.await(2, TimeUnit.SECONDS))
        assertTrue(received.any { it.contains(""""cmd":"autodim"""") && it.contains(""""state":0""") })
        wsClient.disconnect()
        assertTrue(serverClosedLatch.await(2, TimeUnit.SECONDS))
    }
}
