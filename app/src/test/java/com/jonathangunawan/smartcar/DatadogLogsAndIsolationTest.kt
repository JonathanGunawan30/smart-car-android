package com.jonathangunawan.smartcar

import com.jonathangunawan.smartcar.data.local.AlertOutboxStore
import com.jonathangunawan.smartcar.data.remote.DatadogIntakeException
import com.jonathangunawan.smartcar.data.remote.DatadogLogsClient
import com.jonathangunawan.smartcar.data.remote.TwilioWhatsAppClient
import com.jonathangunawan.smartcar.data.repository.AlertDeliveryCoordinator
import com.jonathangunawan.smartcar.data.repository.AlertTestOutcome
import com.jonathangunawan.smartcar.data.repository.DatadogLogPipeline
import com.jonathangunawan.smartcar.data.repository.DatadogTestOutcome
import com.jonathangunawan.smartcar.data.repository.FlushOutcome
import com.jonathangunawan.smartcar.domain.model.AlertChannel
import com.jonathangunawan.smartcar.domain.model.AlertDeliveryStatus
import com.jonathangunawan.smartcar.domain.model.AlertOutboxRecord
import com.jonathangunawan.smartcar.domain.model.AlertOutboxStats
import com.jonathangunawan.smartcar.domain.model.AppLogEntry
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.DatadogSite
import com.jonathangunawan.smartcar.domain.model.LogLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

class DatadogLogsAndIsolationTest {

    private lateinit var datadogServer: MockWebServer
    private lateinit var twilioServer: MockWebServer

    @Before
    fun setUp() {
        datadogServer = MockWebServer()
        datadogServer.start()
        twilioServer = MockWebServer()
        twilioServer.start()
    }

    @After
    fun tearDown() {
        datadogServer.shutdown()
        twilioServer.shutdown()
    }

    @Test
    fun datadogSite_buildsExpectedRegionalIntakeUrls() {
        assertEquals("https://http-intake.logs.datadoghq.com/api/v2/logs", DatadogSite.US1.logsIntakeUrl())
        assertEquals("https://http-intake.logs.us3.datadoghq.com/api/v2/logs", DatadogSite.US3.logsIntakeUrl())
        assertEquals("https://http-intake.logs.us5.datadoghq.com/api/v2/logs", DatadogSite.US5.logsIntakeUrl())
        assertEquals("https://http-intake.logs.datadoghq.eu/api/v2/logs", DatadogSite.EU1.logsIntakeUrl())
        assertEquals("https://http-intake.logs.ap1.datadoghq.com/api/v2/logs", DatadogSite.AP1.logsIntakeUrl())
    }

    @Test
    fun datadogLogsClient_sendsValidJsonArrayWithApiKeyAndClassifiesHttpErrors() = runTest {
        val client = DatadogLogsClient()
        val settings = sampleSettings()
        val intakeUrl = datadogServer.url("/api/v2/logs").toString()

        datadogServer.enqueue(MockResponse().setResponseCode(202).setBody("{}"))
        val entries = listOf(
            AppLogEntry(
                id = 1L,
                timestampMs = 1_797_850_000_000L,
                level = LogLevel.TRACE,
                category = "WEMOS_API",
                message = "GET /api/telemetry OK",
                attributes = mapOf(
                    "latency_ms" to 18L,
                    "transport" to "HTTP",
                    "session_id" to "11111111-1111-4111-8111-111111111111",
                    "trace_id" to "22222222-2222-4222-8222-222222222222",
                    "alert_id" to "33333333-3333-4333-8333-333333333333",
                    "event_id" to "44444444-4444-4444-8444-444444444444",
                    "status" to "custom_status_should_not_clobber"
                )
            ),
            AppLogEntry(
                id = 2L,
                timestampMs = 1_797_850_001_000L,
                level = LogLevel.ERROR,
                category = "OPS_ERROR",
                message = "Wemos terputus",
                attributes = mapOf("rssi_dbm" to -89)
            )
        )

        val result = client.sendBatch(settings, entries, intakeUrlOverride = intakeUrl)
        assertTrue(result.isSuccess)
        assertEquals(202, result.getOrThrow().httpCode)
        assertEquals(2, result.getOrThrow().acceptedCount)

        val req = datadogServer.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("dd_api_key_secret_test", req.getHeader("DD-API-KEY"))
        assertTrue(req.getHeader("Content-Type")!!.contains("application/json"))

        val payload = JSONArray(req.body.readUtf8())
        assertEquals(2, payload.length())
        val first = payload.getJSONObject(0)
        assertEquals("android", first.getString("ddsource"))
        assertEquals("smart-car-android", first.getString("service"))
        assertEquals("trace", first.getString("status"))
        assertEquals("custom_status_should_not_clobber", first.getString("attr_status"))
        assertTrue(first.getString("ddtags").contains("env:mobile"))
        assertEquals("[WEMOS_API] GET /api/telemetry OK", first.getString("message"))
        assertEquals("WEMOS_API", first.getString("category"))
        assertEquals(18L, first.getLong("latency_ms"))
        assertEquals("11111111-1111-4111-8111-111111111111", first.getString("session_id"))
        assertEquals("22222222-2222-4222-8222-222222222222", first.getString("trace_id"))
        assertEquals("33333333-3333-4333-8333-333333333333", first.getString("alert_id"))
        assertEquals("44444444-4444-4444-8444-444444444444", first.getString("event_id"))

        // 403 should be non-retryable, 503 should be retryable
        datadogServer.enqueue(MockResponse().setResponseCode(403).setBody("""{"errors":["Forbidden"]}"""))
        val err403 = client.sendBatch(settings, entries, intakeUrl).exceptionOrNull() as DatadogIntakeException
        assertEquals(false, err403.isRetryable)

        datadogServer.enqueue(MockResponse().setResponseCode(503).setBody("Service Unavailable"))
        val err503 = client.sendBatch(settings, entries, intakeUrl).exceptionOrNull() as DatadogIntakeException
        assertTrue(err503.isRetryable)
    }

    @Test
    fun datadogLogPipeline_filtersByMinLevelAndRetriesOnTransientFailure() = runTest {
        var nowMs = 10_000_000L
        val settings = sampleSettings(minLevel = LogLevel.WARN)
        val pipeline = DatadogLogPipeline(
            logsClient = DatadogLogsClient(),
            settingsProvider = { settings },
            intakeUrlOverride = datadogServer.url("/api/v2/logs").toString(),
            timeProvider = { nowMs },
            enableAutoFlush = false
        )
        pipeline.updateCachedSettings(settings)

        // TRACE and INFO should be filtered out when minLevel is WARN
        pipeline.trace("WEMOS_TELEMETRY", "Snapshot skipped")
        pipeline.info("VOICE_AI", "Info skipped")
        assertEquals(0, pipeline.stats.value.queuedCount)

        // WARN and ERROR should enqueue cleanly
        pipeline.warn("WEMOS_LINK", "Sinyal lemah", mapOf("rssi" to -83))
        pipeline.error("OPS_ERROR", "Wemos putus")
        assertEquals(2, pipeline.stats.value.queuedCount)

        // First flush hits 503 -> preserves 2 logs in buffer with retry backoff
        datadogServer.enqueue(MockResponse().setResponseCode(503))
        val failSummary = pipeline.flushPending(ignoreBackoff = true)
        assertEquals(0, failSummary.sentInRun)
        assertEquals(2, failSummary.remainingQueued)
        assertNotNull(pipeline.stats.value.lastError)

        // Subsequent flush succeeds -> sends buffered 2 logs
        nowMs += DatadogLogPipeline.RETRY_BACKOFF_MS
        datadogServer.enqueue(MockResponse().setResponseCode(202).setBody("{}"))
        val okSummary = pipeline.flushPending(ignoreBackoff = false)
        assertEquals(2, okSummary.sentInRun)
        assertEquals(0, okSummary.remainingQueued)
        assertEquals(2L, pipeline.stats.value.sentCount)
        assertNull(pipeline.stats.value.lastError)
    }

    @Test
    fun pipelinesRemainIsolated_whenTwilioFailsDatadogStillWorksAndViceVersa() = runTest {
        val settings = sampleSettings(minLevel = LogLevel.TRACE)
        val datadog = DatadogLogPipeline(
            logsClient = DatadogLogsClient(),
            settingsProvider = { settings },
            intakeUrlOverride = datadogServer.url("/api/v2/logs").toString(),
            enableAutoFlush = false
        )
        datadog.updateCachedSettings(settings)

        val outboxStore = MinimalInMemoryOutboxStore()
        val coordinator = AlertDeliveryCoordinator(
            outboxStore = outboxStore,
            twilioClient = TwilioWhatsAppClient(
                defaultBaseUrl = twilioServer.url("/").toString().trimEnd('/')
            ),
            settingsProvider = { settings },
            scheduleBackgroundFlush = { _, _ -> },
            enableForegroundRetryLoop = false,
            statusPollDelaysMs = listOf(0L),
            onEventLog = datadog::log
        )

        // 1. Twilio Sandbox disabled (63015), Datadog healthy (202):
        //    WA stays queued in Outbox, while Datadog still receives WARN & INFO/TRACE logs cleanly.
        twilioServer.enqueue(MockResponse().setResponseCode(201).setBody("""{"sid":"SM_FAIL","status":"queued"}"""))
        twilioServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"sid":"SM_FAIL","status":"failed","error_code":63015}"""))
        datadogServer.enqueue(MockResponse().setResponseCode(202).setBody("{}"))

        datadog.trace("WEMOS_API", "GET /api/control?cmd=forward")
        val waOutcome = coordinator.sendTestAlert()
        assertTrue(waOutcome is AlertTestOutcome.QueuedForRetry)
        assertEquals(1, outboxStore.stats.value.retryingCount)
        assertEquals(0, outboxStore.stats.value.sentCount)

        val ddSummary1 = datadog.flushPending(ignoreBackoff = true)
        assertEquals(2, ddSummary1.sentInRun) // 1 TRACE + 1 Twilio WARN log
        assertNull(datadog.stats.value.lastError)

        // 2. Datadog returns 403 error, Twilio recovers -> WA delivers cleanly without being blocked by Datadog!
        datadogServer.enqueue(MockResponse().setResponseCode(403).setBody("""{"errors":["Invalid key"]}"""))
        val ddTest = datadog.sendTestLog()
        assertTrue(ddTest is DatadogTestOutcome.ConfigOrAuthError)
        assertNotNull(datadog.stats.value.lastError)

        twilioServer.enqueue(MockResponse().setResponseCode(201).setBody("""{"sid":"SM_OK","status":"queued"}"""))
        twilioServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"sid":"SM_OK","status":"delivered"}"""))
        val flushOutcome = coordinator.retryAllNow()
        assertEquals(FlushOutcome.DONE, flushOutcome)
        assertEquals(1, outboxStore.stats.value.sentCount)
        assertEquals(0, outboxStore.stats.value.activeQueueCount)
    }

    @Test
    fun uuidCorrelation_linksWhatsappAlertAndDatadogEventsEndToEnd() = runTest {
        val settings = sampleSettings(minLevel = LogLevel.TRACE)
        val datadog = DatadogLogPipeline(
            logsClient = DatadogLogsClient(),
            settingsProvider = { settings },
            intakeUrlOverride = datadogServer.url("/api/v2/logs").toString(),
            enableAutoFlush = false
        )
        datadog.updateCachedSettings(settings)

        val outboxStore = MinimalInMemoryOutboxStore()
        val coordinator = AlertDeliveryCoordinator(
            outboxStore = outboxStore,
            twilioClient = TwilioWhatsAppClient(
                defaultBaseUrl = twilioServer.url("/").toString().trimEnd('/')
            ),
            settingsProvider = { settings },
            scheduleBackgroundFlush = { _, _ -> },
            enableForegroundRetryLoop = false,
            statusPollDelaysMs = listOf(0L),
            onEventLog = datadog::log
        )

        val expectedAlertId = UUID.randomUUID().toString()
        val expectedTraceId = UUID.randomUUID().toString()

        twilioServer.enqueue(MockResponse().setResponseCode(201).setBody("""{"sid":"SM_UUID","status":"queued"}"""))
        twilioServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"sid":"SM_UUID","status":"delivered"}"""))
        datadogServer.enqueue(MockResponse().setResponseCode(202).setBody("{}"))

        datadog.error(
            category = "OPS_ERROR",
            message = "Perintah gagal [alert=${expectedAlertId.take(8)}] [trace=${expectedTraceId.take(8)}]",
            attributes = mapOf("alert_id" to expectedAlertId, "trace_id" to expectedTraceId)
        )
        val reported = coordinator.reportError(
            dedupKey = "cmd_fail_uuid",
            title = "Perintah Gagal",
            detail = "Target: http://192.168.4.1",
            bypassCooldown = true,
            alertId = expectedAlertId,
            traceId = expectedTraceId
        )
        assertTrue(reported)

        val savedRecord = outboxStore.records.value.single()
        assertEquals(expectedAlertId, savedRecord.alertId)
        assertEquals(expectedTraceId, savedRecord.traceId)
        assertTrue(savedRecord.body.contains("ID: $expectedAlertId"))
        assertTrue(savedRecord.body.contains("Trace: $expectedTraceId"))

        val twilioReqBody = twilioServer.takeRequest().body.readUtf8()
        assertTrue(twilioReqBody.contains(expectedAlertId))
        assertTrue(twilioReqBody.contains(expectedTraceId))

        val ddSummary = datadog.flushPending(ignoreBackoff = true)
        assertEquals(2, ddSummary.sentInRun)
        val ddPayload = JSONArray(datadogServer.takeRequest().body.readUtf8())
        assertEquals(2, ddPayload.length())

        val opsJson = ddPayload.getJSONObject(0)
        val waJson = ddPayload.getJSONObject(1)
        assertEquals(datadog.sessionId, opsJson.getString("session_id"))
        assertEquals(datadog.sessionId, waJson.getString("session_id"))
        assertEquals(expectedAlertId, opsJson.getString("alert_id"))
        assertEquals(expectedAlertId, waJson.getString("alert_id"))
        assertEquals(expectedTraceId, opsJson.getString("trace_id"))
        assertEquals(expectedTraceId, waJson.getString("trace_id"))
        assertNotNull(UUID.fromString(opsJson.getString("event_id")))
        assertNotNull(UUID.fromString(waJson.getString("event_id")))
        assertNotEquals(opsJson.getString("event_id"), waJson.getString("event_id"))
        assertEquals("info", waJson.getString("status"))
        assertEquals("delivered", waJson.getString("twilio_status"))
    }

    private fun sampleSettings(minLevel: LogLevel = LogLevel.TRACE) = AppSettings(
        whatsappAlertEnabled = true,
        twilioAccountSid = "AC_TEST",
        twilioAuthToken = "twilio_token",
        twilioFromNumber = "whatsapp:+14155238886",
        twilioToNumber = "081234567890",
        datadogEnabled = true,
        datadogSite = DatadogSite.US1,
        datadogApiKey = "dd_api_key_secret_test",
        datadogServiceName = "smart-car-android",
        datadogEnv = "mobile",
        datadogMinLevel = minLevel
    )

    private class MinimalInMemoryOutboxStore : AlertOutboxStore {
        private var nextId = 1L
        private val rows = mutableListOf<AlertOutboxRecord>()
        private val _stats = MutableStateFlow(AlertOutboxStats())
        override val stats: StateFlow<AlertOutboxStats> = _stats.asStateFlow()
        private val _records = MutableStateFlow<List<AlertOutboxRecord>>(emptyList())
        override val records: StateFlow<List<AlertOutboxRecord>> = _records.asStateFlow()

        override fun enqueue(record: AlertOutboxRecord): Long {
            val id = nextId++
            rows.add(record.copy(id = id))
            refresh()
            return id
        }

        override fun getLastCreatedAtMs(dedupKey: String, channel: AlertChannel): Long? =
            rows.filter { it.dedupKey == dedupKey && it.channel == channel }.maxOfOrNull { it.createdAtMs }

        override fun getDueRecords(nowMs: Long, limit: Int): List<AlertOutboxRecord> =
            rows.filter { it.status != AlertDeliveryStatus.SENT && it.nextRetryAtMs <= nowMs }.take(limit)

        override fun getEarliestNextRetryAtMs(): Long? =
            rows.filter { it.status != AlertDeliveryStatus.SENT }.minOfOrNull { it.nextRetryAtMs }

        override fun markSent(id: Long, nowMs: Long) {
            val i = rows.indexOfFirst { it.id == id }
            if (i >= 0) rows[i] = rows[i].copy(status = AlertDeliveryStatus.SENT, lastError = null, updatedAtMs = nowMs)
            refresh()
        }

        override fun markAwaitingConfirmation(
            id: Long,
            twilioSid: String,
            sidCreatedAtMs: Long,
            nextCheckAtMs: Long,
            note: String,
            nowMs: Long
        ) {
            val i = rows.indexOfFirst { it.id == id }
            if (i >= 0) {
                rows[i] = rows[i].copy(
                    status = AlertDeliveryStatus.VERIFYING,
                    twilioSid = twilioSid,
                    twilioSidCreatedAtMs = sidCreatedAtMs,
                    nextRetryAtMs = nextCheckAtMs,
                    lastError = note,
                    updatedAtMs = nowMs
                )
            }
            refresh()
        }

        override fun markFailedAttempt(
            id: Long,
            attemptCount: Int,
            nextRetryAtMs: Long,
            error: String,
            deadLetter: Boolean,
            nowMs: Long
        ) {
            val i = rows.indexOfFirst { it.id == id }
            if (i >= 0) {
                rows[i] = rows[i].copy(
                    status = AlertDeliveryStatus.RETRYING,
                    attemptCount = attemptCount,
                    nextRetryAtMs = nextRetryAtMs,
                    lastError = error,
                    twilioSid = null,
                    twilioSidCreatedAtMs = 0L,
                    updatedAtMs = nowMs
                )
            }
            refresh()
        }

        override fun retryDeadLetters(nowMs: Long): Int {
            var c = 0
            for (i in rows.indices) {
                if (rows[i].status != AlertDeliveryStatus.SENT) {
                    rows[i] = rows[i].copy(status = AlertDeliveryStatus.PENDING, nextRetryAtMs = 0L, updatedAtMs = nowMs)
                    c++
                }
            }
            refresh()
            return c
        }

        override fun clearSent(): Int {
            val b = rows.size
            rows.removeAll { it.status == AlertDeliveryStatus.SENT }
            refresh()
            return b - rows.size
        }

        override fun clearAll() {
            rows.clear()
            refresh()
        }

        private fun refresh() {
            _records.value = rows.toList()
            _stats.value = AlertOutboxStats(
                pendingCount = rows.count { it.status == AlertDeliveryStatus.PENDING },
                verifyingCount = rows.count { it.status == AlertDeliveryStatus.VERIFYING },
                retryingCount = rows.count { it.status == AlertDeliveryStatus.RETRYING },
                sentCount = rows.count { it.status == AlertDeliveryStatus.SENT },
                lastError = rows.lastOrNull { it.status != AlertDeliveryStatus.SENT }?.lastError
            )
        }
    }
}
