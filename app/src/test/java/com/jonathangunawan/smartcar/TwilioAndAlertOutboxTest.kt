package com.jonathangunawan.smartcar

import com.jonathangunawan.smartcar.data.local.AlertOutboxStore
import com.jonathangunawan.smartcar.data.remote.TwilioDeliveryException
import com.jonathangunawan.smartcar.data.remote.TwilioWhatsAppClient
import com.jonathangunawan.smartcar.data.repository.AlertDeliveryCoordinator
import com.jonathangunawan.smartcar.data.repository.FlushOutcome
import com.jonathangunawan.smartcar.domain.model.AlertChannel
import com.jonathangunawan.smartcar.domain.model.AlertDeliveryStatus
import com.jonathangunawan.smartcar.domain.model.AlertOutboxRecord
import com.jonathangunawan.smartcar.domain.model.AlertOutboxStats
import com.jonathangunawan.smartcar.domain.model.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder

class TwilioAndAlertOutboxTest {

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
    fun normalizeWhatsAppAddress_formatsLocalAndPrefixedNumbers() {
        assertEquals("whatsapp:+6281234567890", TwilioWhatsAppClient.normalizeWhatsAppAddress("0812-3456-7890"))
        assertEquals("whatsapp:+6281234567890", TwilioWhatsAppClient.normalizeWhatsAppAddress("+62 812 3456 7890"))
        assertEquals("whatsapp:+14155238886", TwilioWhatsAppClient.normalizeWhatsAppAddress("whatsapp:+14155238886"))
        assertEquals("whatsapp:+6281234567890", TwilioWhatsAppClient.normalizeWhatsAppAddress("6281234567890"))
    }

    @Test
    fun twilioWhatsAppClient_sendsTextAndTemplatePayloadsAndClassifiesErrors() = runTest {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val client = TwilioWhatsAppClient(defaultBaseUrl = baseUrl)
        val settings = sampleTwilioSettings()

        // 1. Free-form Body message inside 24h window
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"sid":"SM123","status":"queued"}"""))
        val res1 = client.sendWhatsAppMessage(settings, "[SMART CAR ERROR] Putus", "Out of range")
        assertTrue(res1.isSuccess)
        assertEquals("SM123", res1.getOrThrow().sid)

        val req1 = server.takeRequest()
        assertEquals("/2010-04-01/Accounts/AC_TEST_123/Messages.json", req1.path)
        assertEquals(Credentials.basic("AC_TEST_123", "token_secret"), req1.getHeader("Authorization"))
        val form1 = URLDecoder.decode(req1.body.readUtf8(), "UTF-8")
        assertTrue(form1.contains("From=whatsapp:+14155238886"))
        assertTrue(form1.contains("To=whatsapp:+6281234567890"))
        assertTrue(form1.contains("Body=[SMART CAR ERROR] Putus"))

        // 2. ContentSid template mode
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"sid":"SM456","status":"queued"}"""))
        val templateSettings = settings.copy(twilioContentSid = "HX_TEMPLATE_01")
        val res2 = client.sendWhatsAppMessage(templateSettings, "Putus", "Detail error")
        assertTrue(res2.isSuccess)
        val form2 = URLDecoder.decode(server.takeRequest().body.readUtf8(), "UTF-8")
        assertTrue(form2.contains("ContentSid=HX_TEMPLATE_01"))
        assertTrue(form2.contains("ContentVariables="))
        assertFalse(form2.contains("Body="))

        // 3. 5xx should be retryable; 401 should be non-retryable
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"message":"Service Unavailable"}"""))
        val err503 = client.sendWhatsAppMessage(settings, "T", "B").exceptionOrNull() as TwilioDeliveryException
        assertTrue(err503.isRetryable)

        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":20003,"message":"Authenticate"}"""))
        val err401 = client.sendWhatsAppMessage(settings, "T", "B").exceptionOrNull() as TwilioDeliveryException
        assertFalse(err401.isRetryable)
    }

    @Test
    fun alertDeliveryCoordinator_capsBackoffAt60SecondsNeverDiesAndRecovers() = runTest {
        var nowMs = 1_000_000L
        val scheduledDelays = mutableListOf<Long>()
        val store = InMemoryAlertOutboxStore()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val coordinator = AlertDeliveryCoordinator(
            outboxStore = store,
            twilioClient = TwilioWhatsAppClient(defaultBaseUrl = baseUrl),
            settingsProvider = { sampleTwilioSettings() },
            scheduleBackgroundFlush = { delayMs, _ -> scheduledDelays.add(delayMs) },
            timeProvider = { nowMs },
            dedupCooldownMs = 60_000L,
            enableForegroundRetryLoop = false
        )

        // Attempt 1 fails -> delay 10s
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"message":"Twilio down"}"""))
        val enqueued = coordinator.reportError("wemos_disconnect", "Wemos Terputus", "RSSI -85 dBm")
        assertTrue(enqueued)
        assertEquals(listOf(10_000L), scheduledDelays)
        assertEquals(1, store.stats.value.retryingCount)
        assertEquals(0, store.stats.value.deadLetterCount)

        // Duplicate error inside 60s cooldown is suppressed
        nowMs += 5_000L
        assertFalse(coordinator.reportError("wemos_disconnect", "Wemos Terputus", "RSSI -86 dBm"))

        // Attempt 2 (at +10s) fails -> delay 20s
        nowMs += 10_000L
        server.enqueue(MockResponse().setResponseCode(502).setBody("""{"message":"Bad gateway"}"""))
        assertEquals(FlushOutcome.NEEDS_RETRY, coordinator.flushPending())
        assertEquals(20_000L, scheduledDelays.last())

        // Attempt 3 (at +20s) fails -> delay 40s
        nowMs += 20_000L
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"message":"Unavailable"}"""))
        assertEquals(FlushOutcome.NEEDS_RETRY, coordinator.flushPending())
        assertEquals(40_000L, scheduledDelays.last())

        // Attempt 4 (at +40s) fails -> capped at 60s
        nowMs += 40_000L
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"message":"Still down"}"""))
        assertEquals(FlushOutcome.NEEDS_RETRY, coordinator.flushPending())
        assertEquals(60_000L, scheduledDelays.last())

        // Attempt 5 & 6 (including 401/500) -> STILL capped at 60s & NEVER enters DEAD_LETTER
        nowMs += 60_000L
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Auth temporarily bad"}"""))
        assertEquals(FlushOutcome.NEEDS_RETRY, coordinator.flushPending())
        assertEquals(60_000L, scheduledDelays.last())

        nowMs += 60_000L
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"message":"Still down"}"""))
        assertEquals(FlushOutcome.NEEDS_RETRY, coordinator.flushPending())
        assertEquals(60_000L, scheduledDelays.last())
        assertEquals(1, store.stats.value.retryingCount)
        assertEquals(0, store.stats.value.deadLetterCount)

        // Finally Twilio recovers (at +60s) -> delivers cleanly
        nowMs += 60_000L
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"sid":"SM789","status":"queued"}"""))
        assertEquals(FlushOutcome.DONE, coordinator.flushPending())
        assertEquals(0, store.stats.value.activeQueueCount)
        assertEquals(0, store.stats.value.deadLetterCount)
        assertEquals(1, store.stats.value.sentCount)
    }

    @Test
    fun alertDeliveryCoordinator_allowsDifferentErrorCasesWithinCooldown() = runTest {
        var nowMs = 2_000_000L
        val store = InMemoryAlertOutboxStore()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val coordinator = AlertDeliveryCoordinator(
            outboxStore = store,
            twilioClient = TwilioWhatsAppClient(defaultBaseUrl = baseUrl),
            settingsProvider = { sampleTwilioSettings() },
            scheduleBackgroundFlush = { _, _ -> },
            timeProvider = { nowMs },
            dedupCooldownMs = 5_000L,
            enableForegroundRetryLoop = false
        )

        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"sid":"SM1","status":"queued"}"""))
        assertTrue(coordinator.reportError("ai_failed:case1", "AI Command Gagal", "Input: tes 1"))

        nowMs += 3_000L
        assertFalse(coordinator.reportError("ai_failed:case1", "AI Command Gagal", "Input: tes 1"))

        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"sid":"SM2","status":"queued"}"""))
        assertTrue(coordinator.reportError("ai_failed:case2", "AI Command Gagal", "Input: tes 2"))
        assertEquals(2, store.stats.value.sentCount)
        assertEquals(2, coordinator.outboxRecords.value.size)

        nowMs += 3_000L
        // After > 5s from case1 (6s total), same dedupKey is allowed again
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"sid":"SM3","status":"queued"}"""))
        assertTrue(coordinator.reportError("ai_failed:case1", "AI Command Gagal", "Input: tes 1"))
        assertEquals(3, coordinator.clearSentHistory())
        assertEquals(0, coordinator.outboxRecords.value.size)
    }

    private fun sampleTwilioSettings(): AppSettings = AppSettings(
        whatsappAlertEnabled = true,
        twilioAccountSid = "AC_TEST_123",
        twilioAuthToken = "token_secret",
        twilioFromNumber = "whatsapp:+14155238886",
        twilioToNumber = "081234567890"
    )

    private class InMemoryAlertOutboxStore : AlertOutboxStore {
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

        override fun getLastCreatedAtMs(dedupKey: String, channel: AlertChannel): Long? {
            return rows.filter { it.dedupKey == dedupKey && it.channel == channel }
                .maxOfOrNull { it.createdAtMs }
        }

        override fun getDueRecords(nowMs: Long, limit: Int): List<AlertOutboxRecord> {
            return rows.filter {
                it.status != AlertDeliveryStatus.SENT && it.nextRetryAtMs <= nowMs
            }.sortedBy { it.createdAtMs }.take(limit)
        }

        override fun getEarliestNextRetryAtMs(): Long? {
            return rows.filter { it.status != AlertDeliveryStatus.SENT }
                .minOfOrNull { it.nextRetryAtMs }
        }

        override fun markSent(id: Long, nowMs: Long) {
            val idx = rows.indexOfFirst { it.id == id }
            if (idx >= 0) {
                rows[idx] = rows[idx].copy(
                    status = AlertDeliveryStatus.SENT,
                    lastError = null,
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
            val idx = rows.indexOfFirst { it.id == id }
            if (idx >= 0) {
                rows[idx] = rows[idx].copy(
                    status = if (deadLetter) AlertDeliveryStatus.DEAD_LETTER else AlertDeliveryStatus.RETRYING,
                    attemptCount = attemptCount,
                    nextRetryAtMs = nextRetryAtMs,
                    lastError = error,
                    updatedAtMs = nowMs
                )
            }
            refresh()
        }

        override fun retryDeadLetters(nowMs: Long): Int {
            var count = 0
            for (i in rows.indices) {
                if (rows[i].status != AlertDeliveryStatus.SENT) {
                    rows[i] = rows[i].copy(
                        status = AlertDeliveryStatus.PENDING,
                        attemptCount = 0,
                        nextRetryAtMs = 0L,
                        updatedAtMs = nowMs
                    )
                    count++
                }
            }
            refresh()
            return count
        }

        override fun clearSent(): Int {
            val before = rows.size
            rows.removeAll { it.status == AlertDeliveryStatus.SENT }
            val removed = before - rows.size
            refresh()
            return removed
        }

        override fun clearAll() {
            rows.clear()
            refresh()
        }

        private fun refresh() {
            _records.value = rows.sortedWith(
                compareBy<AlertOutboxRecord> { it.status == AlertDeliveryStatus.SENT }
                    .thenByDescending { it.updatedAtMs }
            )
            _stats.value = AlertOutboxStats(
                pendingCount = rows.count { it.status == AlertDeliveryStatus.PENDING },
                retryingCount = rows.count { it.status == AlertDeliveryStatus.RETRYING },
                deadLetterCount = rows.count { it.status == AlertDeliveryStatus.DEAD_LETTER },
                sentCount = rows.count { it.status == AlertDeliveryStatus.SENT },
                lastError = rows.lastOrNull { it.status != AlertDeliveryStatus.SENT }?.lastError,
                lastSentAtMs = rows.filter { it.status == AlertDeliveryStatus.SENT }
                    .maxOfOrNull { it.updatedAtMs }
            )
        }
    }
}
