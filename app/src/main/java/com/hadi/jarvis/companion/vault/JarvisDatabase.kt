package com.hadi.jarvis.companion.vault

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.hadi.jarvis.companion.core.SimpleJson

data class PersistedRecord(
    val id: String,
    val title: String,
    val body: String = "",
    val meta: String = "",
    val amount: Double? = null,
    val dueEpochMs: Long? = null,
    val done: Boolean = false,
    val createdEpochMs: Long = System.currentTimeMillis(),
)

data class PersistedReceipt(
    val id: String,
    val tool: String,
    val fence: String,
    val source: String,
    val outcome: String,
    val summary: String,
    val timeEpochMs: Long = System.currentTimeMillis(),
)

data class PersistedStandingRule(
    val id: String,
    val packageName: String,
    val replyTemplate: String,
    val maxPerHour: Int = 3,
    val active: Boolean = true,
)

data class PersistedScreenRoutine(
    val id: String,
    val name: String,
    val packageName: String,
    val stepsJson: String,
    val createdEpochMs: Long = System.currentTimeMillis(),
)

data class PersistedConsoleMessage(
    val id: String,
    val sender: String,
    val text: String,
    val timestampLabel: String,
    val routerBadge: String? = null,
    val receiptSummary: String? = null,
    val receiptVerified: Boolean = false,
    val isError: Boolean = false,
    val createdEpochMs: Long = System.currentTimeMillis(),
)

data class PersistedHealthSample(
    val dateKey: String,
    val steps: Int,
    val screenMinutes: Int,
    val updatedEpochMs: Long = System.currentTimeMillis(),
)

/**
 * Pure JSON backup serializer/deserializer (unit-testable without Android framework).
 */
object JarvisBackupSerializer {
    fun encode(data: Map<String, List<Map<String, Any?>>>): String {
        val sb = StringBuilder()
        sb.append("{")
        sb.append("\"version\":1,")
        sb.append("\"exportedAt\":").append(System.currentTimeMillis()).append(",")
        sb.append("\"collections\":{")
        val entries = data.entries.toList()
        entries.forEachIndexed { idx, (collection, rows) ->
            if (idx > 0) sb.append(",")
            sb.append(jsonString(collection)).append(":[")
            rows.forEachIndexed { rIdx, row ->
                if (rIdx > 0) sb.append(",")
                sb.append("{")
                val fields = row.entries.toList()
                fields.forEachIndexed { fIdx, (k, v) ->
                    if (fIdx > 0) sb.append(",")
                    sb.append(jsonString(k)).append(":").append(jsonValue(v))
                }
                sb.append("}")
            }
            sb.append("]")
        }
        sb.append("}}")
        return sb.toString()
    }

    @Suppress("UNCHECKED_CAST")
    fun decode(json: String): Map<String, List<Map<String, Any?>>> {
        val root = SimpleJson.parseObject(json) ?: return emptyMap()
        val collections = root["collections"] as? Map<String, Any?> ?: return emptyMap()
        val out = linkedMapOf<String, List<Map<String, Any?>>>()
        for ((key, value) in collections) {
            val list = value as? List<Any?> ?: continue
            out[key] = list.mapNotNull { it as? Map<String, Any?> }
        }
        return out
    }

    private fun jsonValue(value: Any?): String = when (value) {
        null -> "null"
        is Boolean -> if (value) "true" else "false"
        is Number -> value.toString()
        else -> jsonString(value.toString())
    }

    private fun jsonString(s: String): String {
        val out = StringBuilder(s.length + 2)
        out.append('"')
        for (c in s) {
            when (c) {
                '\\' -> out.append("\\\\")
                '"' -> out.append("\\\"")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c.code < 0x20) out.append("\\u%04x".format(c.code)) else out.append(c)
            }
        }
        out.append('"')
        return out.toString()
    }
}

/**
 * Migration-safe local SQLite store backing all user records:
 * notes, tasks, habits, calendar events, reminders, routines, ledger, health,
 * memory items, standing rules, notification inbox, receipts log, screen routines,
 * console history, and key-value settings.
 */
class JarvisDatabase(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE records (
                id TEXT PRIMARY KEY,
                collection TEXT NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL DEFAULT '',
                meta TEXT NOT NULL DEFAULT '',
                amount REAL,
                due_ms INTEGER,
                done INTEGER NOT NULL DEFAULT 0,
                created_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_records_collection ON records(collection, created_ms DESC)")

        db.execSQL(
            """
            CREATE TABLE receipts (
                id TEXT PRIMARY KEY,
                tool TEXT NOT NULL,
                fence TEXT NOT NULL,
                source TEXT NOT NULL,
                outcome TEXT NOT NULL,
                summary TEXT NOT NULL,
                time_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE standing_rules (
                id TEXT PRIMARY KEY,
                package_name TEXT NOT NULL,
                reply_template TEXT NOT NULL,
                max_per_hour INTEGER NOT NULL DEFAULT 3,
                active INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE screen_routines (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                package_name TEXT NOT NULL,
                steps_json TEXT NOT NULL,
                created_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE console_messages (
                id TEXT PRIMARY KEY,
                sender TEXT NOT NULL,
                text TEXT NOT NULL,
                timestamp_label TEXT NOT NULL,
                router_badge TEXT,
                receipt_summary TEXT,
                receipt_verified INTEGER NOT NULL DEFAULT 0,
                is_error INTEGER NOT NULL DEFAULT 0,
                created_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE health_samples (
                date_key TEXT PRIMARY KEY,
                steps INTEGER NOT NULL DEFAULT 0,
                screen_minutes INTEGER NOT NULL DEFAULT 0,
                updated_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE settings_kv (
                k TEXT PRIMARY KEY,
                v TEXT NOT NULL
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations go here without dropping user data.
    }

    fun upsertRecord(collection: String, rec: PersistedRecord) {
        val cv = ContentValues().apply {
            put("id", rec.id)
            put("collection", collection)
            put("title", rec.title)
            put("body", rec.body)
            put("meta", rec.meta)
            if (rec.amount != null) put("amount", rec.amount) else putNull("amount")
            if (rec.dueEpochMs != null) put("due_ms", rec.dueEpochMs) else putNull("due_ms")
            put("done", if (rec.done) 1 else 0)
            put("created_ms", rec.createdEpochMs)
        }
        writableDatabase.insertWithOnConflict("records", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listRecords(collection: String, limit: Int = 200): List<PersistedRecord> {
        val out = mutableListOf<PersistedRecord>()
        readableDatabase.rawQuery(
            "SELECT id, title, body, meta, amount, due_ms, done, created_ms FROM records WHERE collection = ? ORDER BY created_ms DESC LIMIT ?",
            arrayOf(collection, limit.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out += PersistedRecord(
                    id = c.getString(0),
                    title = c.getString(1),
                    body = c.getString(2),
                    meta = c.getString(3),
                    amount = if (c.isNull(4)) null else c.getDouble(4),
                    dueEpochMs = if (c.isNull(5)) null else c.getLong(5),
                    done = c.getInt(6) != 0,
                    createdEpochMs = c.getLong(7),
                )
            }
        }
        return out
    }

    fun deleteRecord(id: String) {
        writableDatabase.delete("records", "id = ?", arrayOf(id))
    }

    fun clearCollection(collection: String): Int {
        return writableDatabase.delete("records", "collection = ?", arrayOf(collection))
    }

    fun toggleRecordDone(id: String, done: Boolean) {
        val cv = ContentValues().apply { put("done", if (done) 1 else 0) }
        writableDatabase.update("records", cv, "id = ?", arrayOf(id))
    }

    fun addReceipt(r: PersistedReceipt) {
        val cv = ContentValues().apply {
            put("id", r.id)
            put("tool", r.tool)
            put("fence", r.fence)
            put("source", r.source)
            put("outcome", r.outcome)
            put("summary", r.summary)
            put("time_ms", r.timeEpochMs)
        }
        writableDatabase.insertWithOnConflict("receipts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listReceipts(limit: Int = 100): List<PersistedReceipt> {
        val out = mutableListOf<PersistedReceipt>()
        readableDatabase.rawQuery(
            "SELECT id, tool, fence, source, outcome, summary, time_ms FROM receipts ORDER BY time_ms DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out += PersistedReceipt(
                    id = c.getString(0),
                    tool = c.getString(1),
                    fence = c.getString(2),
                    source = c.getString(3),
                    outcome = c.getString(4),
                    summary = c.getString(5),
                    timeEpochMs = c.getLong(6),
                )
            }
        }
        return out
    }

    fun upsertStandingRule(rule: PersistedStandingRule) {
        val cv = ContentValues().apply {
            put("id", rule.id)
            put("package_name", rule.packageName)
            put("reply_template", rule.replyTemplate)
            put("max_per_hour", rule.maxPerHour)
            put("active", if (rule.active) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("standing_rules", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listStandingRules(): List<PersistedStandingRule> {
        val out = mutableListOf<PersistedStandingRule>()
        readableDatabase.rawQuery(
            "SELECT id, package_name, reply_template, max_per_hour, active FROM standing_rules ORDER BY rowid DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                out += PersistedStandingRule(
                    id = c.getString(0),
                    packageName = c.getString(1),
                    replyTemplate = c.getString(2),
                    maxPerHour = c.getInt(3),
                    active = c.getInt(4) != 0,
                )
            }
        }
        return out
    }

    fun deleteStandingRule(id: String) {
        writableDatabase.delete("standing_rules", "id = ?", arrayOf(id))
    }

    fun upsertScreenRoutine(routine: PersistedScreenRoutine) {
        val cv = ContentValues().apply {
            put("id", routine.id)
            put("name", routine.name)
            put("package_name", routine.packageName)
            put("steps_json", routine.stepsJson)
            put("created_ms", routine.createdEpochMs)
        }
        writableDatabase.insertWithOnConflict("screen_routines", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listScreenRoutines(): List<PersistedScreenRoutine> {
        val out = mutableListOf<PersistedScreenRoutine>()
        readableDatabase.rawQuery(
            "SELECT id, name, package_name, steps_json, created_ms FROM screen_routines ORDER BY created_ms DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                out += PersistedScreenRoutine(
                    id = c.getString(0),
                    name = c.getString(1),
                    packageName = c.getString(2),
                    stepsJson = c.getString(3),
                    createdEpochMs = c.getLong(4),
                )
            }
        }
        return out
    }

    fun deleteScreenRoutine(id: String) {
        writableDatabase.delete("screen_routines", "id = ?", arrayOf(id))
    }

    fun addConsoleMessage(msg: PersistedConsoleMessage) {
        val cv = ContentValues().apply {
            put("id", msg.id)
            put("sender", msg.sender)
            put("text", msg.text)
            put("timestamp_label", msg.timestampLabel)
            if (msg.routerBadge != null) put("router_badge", msg.routerBadge) else putNull("router_badge")
            if (msg.receiptSummary != null) put("receipt_summary", msg.receiptSummary) else putNull("receipt_summary")
            put("receipt_verified", if (msg.receiptVerified) 1 else 0)
            put("is_error", if (msg.isError) 1 else 0)
            put("created_ms", msg.createdEpochMs)
        }
        writableDatabase.insertWithOnConflict("console_messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listConsoleMessages(limit: Int = 120): List<PersistedConsoleMessage> {
        val out = mutableListOf<PersistedConsoleMessage>()
        readableDatabase.rawQuery(
            "SELECT id, sender, text, timestamp_label, router_badge, receipt_summary, receipt_verified, is_error, created_ms FROM console_messages ORDER BY created_ms DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out += PersistedConsoleMessage(
                    id = c.getString(0),
                    sender = c.getString(1),
                    text = c.getString(2),
                    timestampLabel = c.getString(3),
                    routerBadge = if (c.isNull(4)) null else c.getString(4),
                    receiptSummary = if (c.isNull(5)) null else c.getString(5),
                    receiptVerified = c.getInt(6) != 0,
                    isError = c.getInt(7) != 0,
                    createdEpochMs = c.getLong(8),
                )
            }
        }
        return out
    }

    fun clearConsoleMessages() {
        writableDatabase.delete("console_messages", null, null)
    }

    fun upsertHealthSample(sample: PersistedHealthSample) {
        val cv = ContentValues().apply {
            put("date_key", sample.dateKey)
            put("steps", sample.steps)
            put("screen_minutes", sample.screenMinutes)
            put("updated_ms", sample.updatedEpochMs)
        }
        writableDatabase.insertWithOnConflict("health_samples", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getHealthSample(dateKey: String): PersistedHealthSample? {
        readableDatabase.rawQuery(
            "SELECT date_key, steps, screen_minutes, updated_ms FROM health_samples WHERE date_key = ?",
            arrayOf(dateKey),
        ).use { c ->
            if (c.moveToFirst()) {
                return PersistedHealthSample(
                    dateKey = c.getString(0),
                    steps = c.getInt(1),
                    screenMinutes = c.getInt(2),
                    updatedEpochMs = c.getLong(3),
                )
            }
        }
        return null
    }

    fun putSetting(key: String, value: String) {
        val cv = ContentValues().apply {
            put("k", key)
            put("v", value)
        }
        writableDatabase.insertWithOnConflict("settings_kv", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getSetting(key: String, default: String = ""): String {
        readableDatabase.rawQuery("SELECT v FROM settings_kv WHERE k = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return default
    }

    fun countAllUserItems(): Int {
        var total = 0
        readableDatabase.rawQuery("SELECT COUNT(*) FROM records", null).use { c ->
            if (c.moveToFirst()) total += c.getInt(0)
        }
        readableDatabase.rawQuery("SELECT COUNT(*) FROM standing_rules", null).use { c ->
            if (c.moveToFirst()) total += c.getInt(0)
        }
        readableDatabase.rawQuery("SELECT COUNT(*) FROM screen_routines", null).use { c ->
            if (c.moveToFirst()) total += c.getInt(0)
        }
        return total
    }

    fun exportSnapshotJson(): String {
        val collections = linkedMapOf<String, List<Map<String, Any?>>>()
        val recordRows = mutableListOf<Map<String, Any?>>()
        readableDatabase.rawQuery(
            "SELECT id, collection, title, body, meta, amount, due_ms, done, created_ms FROM records",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                recordRows += linkedMapOf(
                    "id" to c.getString(0),
                    "collection" to c.getString(1),
                    "title" to c.getString(2),
                    "body" to c.getString(3),
                    "meta" to c.getString(4),
                    "amount" to (if (c.isNull(5)) null else c.getDouble(5)),
                    "due_ms" to (if (c.isNull(6)) null else c.getLong(6)),
                    "done" to (c.getInt(7) != 0),
                    "created_ms" to c.getLong(8),
                )
            }
        }
        collections["records"] = recordRows
        collections["rules"] = listStandingRules().map {
            linkedMapOf(
                "id" to it.id,
                "package_name" to it.packageName,
                "reply_template" to it.replyTemplate,
                "max_per_hour" to it.maxPerHour,
                "active" to it.active,
            )
        }
        collections["screen_routines"] = listScreenRoutines().map {
            linkedMapOf(
                "id" to it.id,
                "name" to it.name,
                "package_name" to it.packageName,
                "steps_json" to it.stepsJson,
                "created_ms" to it.createdEpochMs,
            )
        }
        collections["settings"] = buildList {
            readableDatabase.rawQuery("SELECT k, v FROM settings_kv", null).use { c ->
                while (c.moveToNext()) {
                    add(linkedMapOf("k" to c.getString(0), "v" to c.getString(1)))
                }
            }
        }
        return JarvisBackupSerializer.encode(collections)
    }

    fun importSnapshotJson(json: String): Int {
        val collections = JarvisBackupSerializer.decode(json)
        if (collections.isEmpty()) return 0
        var imported = 0
        val db = writableDatabase
        db.beginTransaction()
        try {
            collections["records"]?.forEach { row ->
                val id = row["id"]?.toString()?.takeIf { it.isNotBlank() } ?: return@forEach
                val col = row["collection"]?.toString()?.takeIf { it.isNotBlank() } ?: return@forEach
                val title = row["title"]?.toString() ?: return@forEach
                upsertRecord(
                    col,
                    PersistedRecord(
                        id = id,
                        title = title,
                        body = row["body"]?.toString().orEmpty(),
                        meta = row["meta"]?.toString().orEmpty(),
                        amount = (row["amount"] as? Number)?.toDouble(),
                        dueEpochMs = (row["due_ms"] as? Number)?.toLong(),
                        done = row["done"] as? Boolean ?: false,
                        createdEpochMs = (row["created_ms"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    ),
                )
                imported++
            }
            collections["rules"]?.forEach { row ->
                val id = row["id"]?.toString()?.takeIf { it.isNotBlank() } ?: return@forEach
                upsertStandingRule(
                    PersistedStandingRule(
                        id = id,
                        packageName = row["package_name"]?.toString().orEmpty(),
                        replyTemplate = row["reply_template"]?.toString().orEmpty(),
                        maxPerHour = (row["max_per_hour"] as? Number)?.toInt() ?: 3,
                        active = row["active"] as? Boolean ?: true,
                    ),
                )
                imported++
            }
            collections["screen_routines"]?.forEach { row ->
                val id = row["id"]?.toString()?.takeIf { it.isNotBlank() } ?: return@forEach
                upsertScreenRoutine(
                    PersistedScreenRoutine(
                        id = id,
                        name = row["name"]?.toString().orEmpty(),
                        packageName = row["package_name"]?.toString().orEmpty(),
                        stepsJson = row["steps_json"]?.toString().orEmpty(),
                        createdEpochMs = (row["created_ms"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    ),
                )
                imported++
            }
            collections["settings"]?.forEach { row ->
                val k = row["k"]?.toString()?.takeIf { it.isNotBlank() } ?: return@forEach
                val v = row["v"]?.toString().orEmpty()
                putSetting(k, v)
                imported++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return imported
    }

    fun wipeAllConfirmed() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            listOf("records", "receipts", "standing_rules", "screen_routines", "console_messages", "health_samples", "settings_kv").forEach { tbl ->
                db.delete(tbl, null, null)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        const val DB_NAME = "jarvis_companion.db"
        const val DB_VERSION = 1

        const val COL_REMINDERS = "reminders"
        const val COL_NOTES = "notes"
        const val COL_TASKS = "tasks"
        const val COL_HABITS = "habits"
        const val COL_EVENTS = "calendar_events"
        const val COL_ROUTINES = "routines"
        const val COL_LEDGER = "ledger"
        const val COL_PROMISES = "promises"
        const val COL_MEMORY = "memory"
        const val COL_NOTIF_INBOX = "notif_inbox"
        const val COL_FOCUS_HISTORY = "focus_history"
        const val COL_PAPER_SAVED = "paper_saved"
    }
}
