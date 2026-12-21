package com.jonathangunawan.smartcar.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.jonathangunawan.smartcar.domain.model.AlertChannel
import com.jonathangunawan.smartcar.domain.model.AlertDeliveryStatus
import com.jonathangunawan.smartcar.domain.model.AlertOutboxRecord
import com.jonathangunawan.smartcar.domain.model.AlertOutboxStats
import com.jonathangunawan.smartcar.domain.model.AlertSeverity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface AlertOutboxStore {
    val stats: StateFlow<AlertOutboxStats>
    val records: StateFlow<List<AlertOutboxRecord>>
    fun enqueue(record: AlertOutboxRecord): Long
    fun getLastCreatedAtMs(dedupKey: String, channel: AlertChannel): Long?
    fun getDueRecords(nowMs: Long, limit: Int = 20): List<AlertOutboxRecord>
    fun getEarliestNextRetryAtMs(): Long?
    fun markSent(id: Long, nowMs: Long)
    fun markAwaitingConfirmation(
        id: Long,
        twilioSid: String,
        sidCreatedAtMs: Long,
        nextCheckAtMs: Long,
        note: String,
        nowMs: Long
    )
    fun markFailedAttempt(
        id: Long,
        attemptCount: Int,
        nextRetryAtMs: Long,
        error: String,
        deadLetter: Boolean = false,
        nowMs: Long
    )
    fun retryDeadLetters(nowMs: Long): Int
    fun clearSent(): Int
    fun clearAll()
}

/**
 * Outbox persisten berbasis SQLite agar event error Smart Car tidak pernah hilang
 * saat HP offline, berpindah jaringan, maupun ketika API WhatsApp Twilio sedang down.
 */
class SqliteAlertOutboxStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION),
    AlertOutboxStore {

    private val dbLock = Any()
    private val _stats = MutableStateFlow(AlertOutboxStats())
    override val stats: StateFlow<AlertOutboxStats> = _stats.asStateFlow()
    private val _records = MutableStateFlow<List<AlertOutboxRecord>>(emptyList())
    override val records: StateFlow<List<AlertOutboxRecord>> = _records.asStateFlow()

    init {
        refreshSnapshots()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_OUTBOX (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_DEDUP_KEY TEXT NOT NULL,
                $COL_CHANNEL TEXT NOT NULL,
                $COL_SEVERITY TEXT NOT NULL,
                $COL_TITLE TEXT NOT NULL,
                $COL_BODY TEXT NOT NULL,
                $COL_STATUS TEXT NOT NULL,
                $COL_ATTEMPTS INTEGER NOT NULL DEFAULT 0,
                $COL_NEXT_RETRY INTEGER NOT NULL DEFAULT 0,
                $COL_LAST_ERROR TEXT,
                $COL_TWILIO_SID TEXT,
                $COL_SID_CREATED_AT INTEGER NOT NULL DEFAULT 0,
                $COL_CREATED_AT INTEGER NOT NULL,
                $COL_UPDATED_AT INTEGER NOT NULL,
                $COL_ALERT_ID TEXT NOT NULL DEFAULT '',
                $COL_TRACE_ID TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_outbox_due ON $TABLE_OUTBOX($COL_STATUS, $COL_NEXT_RETRY)")
        db.execSQL("CREATE INDEX idx_outbox_dedup ON $TABLE_OUTBOX($COL_DEDUP_KEY, $COL_CHANNEL, $COL_CREATED_AT)")
        db.execSQL("CREATE INDEX idx_outbox_alert_id ON $TABLE_OUTBOX($COL_ALERT_ID)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $TABLE_OUTBOX ADD COLUMN $COL_TWILIO_SID TEXT")
            db.execSQL("ALTER TABLE $TABLE_OUTBOX ADD COLUMN $COL_SID_CREATED_AT INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE $TABLE_OUTBOX ADD COLUMN $COL_ALERT_ID TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $TABLE_OUTBOX ADD COLUMN $COL_TRACE_ID TEXT NOT NULL DEFAULT ''")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_outbox_alert_id ON $TABLE_OUTBOX($COL_ALERT_ID)")
        }
    }

    override fun enqueue(record: AlertOutboxRecord): Long = synchronized(dbLock) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_DEDUP_KEY, record.dedupKey)
            put(COL_CHANNEL, record.channel.id)
            put(COL_SEVERITY, record.severity.label)
            put(COL_TITLE, record.title)
            put(COL_BODY, record.body)
            put(COL_STATUS, record.status.id)
            put(COL_ATTEMPTS, record.attemptCount)
            put(COL_NEXT_RETRY, record.nextRetryAtMs)
            put(COL_LAST_ERROR, record.lastError)
            put(COL_TWILIO_SID, record.twilioSid)
            put(COL_SID_CREATED_AT, record.twilioSidCreatedAtMs)
            put(COL_CREATED_AT, record.createdAtMs)
            put(COL_UPDATED_AT, record.updatedAtMs)
            put(COL_ALERT_ID, record.alertId)
            put(COL_TRACE_ID, record.traceId)
        }
        val rowId = db.insert(TABLE_OUTBOX, null, values)
        pruneSentHistoryLocked(db)
        publishSnapshotsLocked(db)
        rowId
    }

    override fun getLastCreatedAtMs(dedupKey: String, channel: AlertChannel): Long? = synchronized(dbLock) {
        val db = readableDatabase
        db.rawQuery(
            "SELECT MAX($COL_CREATED_AT) FROM $TABLE_OUTBOX WHERE $COL_DEDUP_KEY = ? AND $COL_CHANNEL = ?",
            arrayOf(dedupKey, channel.id)
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    }

    override fun getDueRecords(nowMs: Long, limit: Int): List<AlertOutboxRecord> = synchronized(dbLock) {
        val db = readableDatabase
        val result = mutableListOf<AlertOutboxRecord>()
        db.rawQuery(
            """
            SELECT $SELECT_COLUMNS
            FROM $TABLE_OUTBOX
            WHERE $COL_STATUS != ? AND $COL_NEXT_RETRY <= ?
            ORDER BY $COL_CREATED_AT ASC
            LIMIT ?
            """.trimIndent(),
            arrayOf(
                AlertDeliveryStatus.SENT.id,
                nowMs.toString(),
                limit.toString()
            )
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(cursorToRecord(cursor))
            }
        }
        result
    }

    override fun getEarliestNextRetryAtMs(): Long? = synchronized(dbLock) {
        val db = readableDatabase
        db.rawQuery(
            "SELECT MIN($COL_NEXT_RETRY) FROM $TABLE_OUTBOX WHERE $COL_STATUS != ?",
            arrayOf(AlertDeliveryStatus.SENT.id)
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    }

    override fun markSent(id: Long, nowMs: Long) = synchronized(dbLock) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_STATUS, AlertDeliveryStatus.SENT.id)
            putNull(COL_LAST_ERROR)
            put(COL_UPDATED_AT, nowMs)
        }
        db.update(TABLE_OUTBOX, values, "$COL_ID = ?", arrayOf(id.toString()))
        pruneSentHistoryLocked(db)
        publishSnapshotsLocked(db)
    }

    override fun markAwaitingConfirmation(
        id: Long,
        twilioSid: String,
        sidCreatedAtMs: Long,
        nextCheckAtMs: Long,
        note: String,
        nowMs: Long
    ) = synchronized(dbLock) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_STATUS, AlertDeliveryStatus.VERIFYING.id)
            put(COL_TWILIO_SID, twilioSid)
            put(COL_SID_CREATED_AT, sidCreatedAtMs)
            put(COL_NEXT_RETRY, nextCheckAtMs)
            put(COL_LAST_ERROR, note.take(240))
            put(COL_UPDATED_AT, nowMs)
        }
        db.update(TABLE_OUTBOX, values, "$COL_ID = ?", arrayOf(id.toString()))
        publishSnapshotsLocked(db)
    }

    override fun markFailedAttempt(
        id: Long,
        attemptCount: Int,
        nextRetryAtMs: Long,
        error: String,
        deadLetter: Boolean,
        nowMs: Long
    ) = synchronized(dbLock) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(
                COL_STATUS,
                if (deadLetter) AlertDeliveryStatus.DEAD_LETTER.id else AlertDeliveryStatus.RETRYING.id
            )
            put(COL_ATTEMPTS, attemptCount)
            put(COL_NEXT_RETRY, nextRetryAtMs)
            put(COL_LAST_ERROR, error.take(240))
            putNull(COL_TWILIO_SID)
            put(COL_SID_CREATED_AT, 0L)
            put(COL_UPDATED_AT, nowMs)
        }
        db.update(TABLE_OUTBOX, values, "$COL_ID = ?", arrayOf(id.toString()))
        publishSnapshotsLocked(db)
    }

    override fun retryDeadLetters(nowMs: Long): Int = synchronized(dbLock) {
        val db = writableDatabase
        val resetSendValues = ContentValues().apply {
            put(COL_STATUS, AlertDeliveryStatus.PENDING.id)
            put(COL_ATTEMPTS, 0)
            put(COL_NEXT_RETRY, 0L)
            put(COL_UPDATED_AT, nowMs)
        }
        val countSend = db.update(
            TABLE_OUTBOX,
            resetSendValues,
            "$COL_STATUS != ? AND $COL_TWILIO_SID IS NULL",
            arrayOf(AlertDeliveryStatus.SENT.id)
        )
        val resetVerifyValues = ContentValues().apply {
            put(COL_STATUS, AlertDeliveryStatus.VERIFYING.id)
            put(COL_NEXT_RETRY, 0L)
            put(COL_UPDATED_AT, nowMs)
        }
        val countVerify = db.update(
            TABLE_OUTBOX,
            resetVerifyValues,
            "$COL_STATUS != ? AND $COL_TWILIO_SID IS NOT NULL",
            arrayOf(AlertDeliveryStatus.SENT.id)
        )
        publishSnapshotsLocked(db)
        countSend + countVerify
    }

    override fun clearSent(): Int = synchronized(dbLock) {
        val db = writableDatabase
        val count = db.delete(
            TABLE_OUTBOX,
            "$COL_STATUS = ?",
            arrayOf(AlertDeliveryStatus.SENT.id)
        )
        publishSnapshotsLocked(db)
        count
    }

    override fun clearAll() = synchronized(dbLock) {
        val db = writableDatabase
        db.delete(TABLE_OUTBOX, null, null)
        _stats.value = AlertOutboxStats()
        _records.value = emptyList()
    }

    private fun refreshSnapshots() = synchronized(dbLock) {
        publishSnapshotsLocked(readableDatabase)
    }

    private fun publishSnapshotsLocked(db: SQLiteDatabase) {
        _stats.value = readStatsLocked(db)
        _records.value = readRecordsLocked(db)
    }

    private fun readRecordsLocked(db: SQLiteDatabase): List<AlertOutboxRecord> {
        val list = mutableListOf<AlertOutboxRecord>()
        db.rawQuery(
            """
            SELECT $SELECT_COLUMNS
            FROM $TABLE_OUTBOX
            ORDER BY CASE WHEN $COL_STATUS != '${AlertDeliveryStatus.SENT.id}' THEN 0 ELSE 1 END ASC,
                     $COL_UPDATED_AT DESC
            LIMIT $MAX_VISIBLE_RECORDS
            """.trimIndent(),
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(cursorToRecord(cursor))
            }
        }
        return list
    }

    private fun cursorToRecord(cursor: android.database.Cursor): AlertOutboxRecord {
        return AlertOutboxRecord(
            id = cursor.getLong(0),
            dedupKey = cursor.getString(1),
            channel = AlertChannel.fromId(cursor.getString(2)),
            severity = AlertSeverity.ERROR,
            title = cursor.getString(4),
            body = cursor.getString(5),
            status = AlertDeliveryStatus.fromId(cursor.getString(6)),
            attemptCount = cursor.getInt(7),
            nextRetryAtMs = cursor.getLong(8),
            lastError = if (cursor.isNull(9)) null else cursor.getString(9),
            twilioSid = if (cursor.isNull(10)) null else cursor.getString(10),
            twilioSidCreatedAtMs = cursor.getLong(11),
            createdAtMs = cursor.getLong(12),
            updatedAtMs = cursor.getLong(13),
            alertId = if (cursor.isNull(14)) "" else cursor.getString(14),
            traceId = if (cursor.isNull(15)) "" else cursor.getString(15)
        )
    }

    private fun pruneSentHistoryLocked(db: SQLiteDatabase) {
        db.execSQL(
            """
            DELETE FROM $TABLE_OUTBOX
            WHERE $COL_STATUS = '${AlertDeliveryStatus.SENT.id}'
              AND $COL_ID NOT IN (
                SELECT $COL_ID FROM $TABLE_OUTBOX
                WHERE $COL_STATUS = '${AlertDeliveryStatus.SENT.id}'
                ORDER BY $COL_UPDATED_AT DESC
                LIMIT $MAX_SENT_HISTORY
              )
            """.trimIndent()
        )
    }

    private fun readStatsLocked(db: SQLiteDatabase): AlertOutboxStats {
        var pending = 0
        var verifying = 0
        var retrying = 0
        var deadLetter = 0
        var sent = 0
        var lastSentAt: Long? = null

        db.rawQuery(
            "SELECT $COL_STATUS, COUNT(*), MAX($COL_UPDATED_AT) FROM $TABLE_OUTBOX GROUP BY $COL_STATUS",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val status = AlertDeliveryStatus.fromId(cursor.getString(0))
                val count = cursor.getInt(1)
                val maxUpdated = if (cursor.isNull(2)) null else cursor.getLong(2)
                when (status) {
                    AlertDeliveryStatus.PENDING -> pending = count
                    AlertDeliveryStatus.VERIFYING -> verifying = count
                    AlertDeliveryStatus.RETRYING -> retrying = count
                    AlertDeliveryStatus.DEAD_LETTER -> deadLetter = count
                    AlertDeliveryStatus.SENT -> {
                        sent = count
                        lastSentAt = maxUpdated
                    }
                }
            }
        }

        val lastError = db.rawQuery(
            """
            SELECT $COL_LAST_ERROR FROM $TABLE_OUTBOX
            WHERE $COL_STATUS IN (?, ?, ?) AND $COL_LAST_ERROR IS NOT NULL
            ORDER BY $COL_UPDATED_AT DESC LIMIT 1
            """.trimIndent(),
            arrayOf(
                AlertDeliveryStatus.DEAD_LETTER.id,
                AlertDeliveryStatus.RETRYING.id,
                AlertDeliveryStatus.VERIFYING.id
            )
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }

        return AlertOutboxStats(
            pendingCount = pending,
            verifyingCount = verifying,
            retryingCount = retrying,
            deadLetterCount = deadLetter,
            sentCount = sent,
            lastError = lastError,
            lastSentAtMs = lastSentAt
        )
    }

    companion object {
        private const val DB_NAME = "smart_car_alerts.db"
        private const val DB_VERSION = 3
        private const val MAX_SENT_HISTORY = 40
        private const val MAX_VISIBLE_RECORDS = 80

        private const val TABLE_OUTBOX = "alert_outbox"
        private const val COL_ID = "id"
        private const val COL_DEDUP_KEY = "dedup_key"
        private const val COL_CHANNEL = "channel"
        private const val COL_SEVERITY = "severity"
        private const val COL_TITLE = "title"
        private const val COL_BODY = "body"
        private const val COL_STATUS = "status"
        private const val COL_ATTEMPTS = "attempt_count"
        private const val COL_NEXT_RETRY = "next_retry_at_ms"
        private const val COL_LAST_ERROR = "last_error"
        private const val COL_TWILIO_SID = "twilio_sid"
        private const val COL_SID_CREATED_AT = "twilio_sid_created_at_ms"
        private const val COL_CREATED_AT = "created_at_ms"
        private const val COL_UPDATED_AT = "updated_at_ms"
        private const val COL_ALERT_ID = "alert_id"
        private const val COL_TRACE_ID = "trace_id"

        private val SELECT_COLUMNS = """
            $COL_ID, $COL_DEDUP_KEY, $COL_CHANNEL, $COL_SEVERITY, $COL_TITLE, $COL_BODY,
            $COL_STATUS, $COL_ATTEMPTS, $COL_NEXT_RETRY, $COL_LAST_ERROR, $COL_TWILIO_SID,
            $COL_SID_CREATED_AT, $COL_CREATED_AT, $COL_UPDATED_AT, $COL_ALERT_ID, $COL_TRACE_ID
        """.trimIndent()
    }
}
