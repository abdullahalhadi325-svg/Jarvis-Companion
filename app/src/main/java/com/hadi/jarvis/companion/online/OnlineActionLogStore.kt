package com.hadi.jarvis.companion.online

import android.content.Context
import android.content.SharedPreferences
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.OnlineActionLogEntry
import com.hadi.jarvis.companion.core.OnlineActionLogSink
import com.hadi.jarvis.companion.core.OnlineProvider
import com.hadi.jarvis.companion.core.ReceiptOutcome
import com.hadi.jarvis.companion.core.SimpleJson

data class OnlineLogSummary(
    val totalEntries: Int,
    val entriesPerProvider: Map<OnlineProvider, Int>,
    val entriesPerTool: Map<String, Int>,
    val entriesPerOutcome: Map<ReceiptOutcome, Int>,
    val totalRefusals: Int,
)

class OnlineActionLogStore(
    private val preferences: SharedPreferences,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
) : OnlineActionLogSink {

    constructor(context: Context, wallClockMs: () -> Long = { System.currentTimeMillis() }) :
        this(context.getSharedPreferences("jarvis_online_action_log", Context.MODE_PRIVATE), wallClockMs)

    private data class StoredEntry(
        val entry: OnlineActionLogEntry,
        val wallEpochMs: Long,
    )

    private val lock = Any()

    override fun record(entry: OnlineActionLogEntry) {
        synchronized(lock) {
            val nowWall = wallClockMs()
            val list = readStoredEntriesLocked()
            list += StoredEntry(entry = entry, wallEpochMs = nowWall)

            val cutoff = nowWall - RETENTION_MS
            val prunedTime = list.filter { it.wallEpochMs >= cutoff }
            val finalEntries = if (prunedTime.size > MAX_ENTRIES) {
                prunedTime.takeLast(MAX_ENTRIES)
            } else {
                prunedTime
            }

            writeEntriesLocked(finalEntries)
        }
    }

    fun getAllEntries(): List<OnlineActionLogEntry> {
        synchronized(lock) {
            return readStoredEntriesLocked().map { it.entry }
        }
    }

    fun pruneExpired() {
        synchronized(lock) {
            val cutoff = wallClockMs() - RETENTION_MS
            val list = readStoredEntriesLocked()
            val kept = list.filter { it.wallEpochMs >= cutoff }
            if (kept.size != list.size) {
                writeEntriesLocked(kept)
            }
        }
    }

    fun clear(confirmed: Boolean) {
        if (!confirmed) return
        synchronized(lock) {
            preferences.edit().remove(KEY_ENTRIES).apply()
        }
    }

    fun getSummaryCounts(): OnlineLogSummary {
        val entries = getAllEntries()
        val byProvider = mutableMapOf<OnlineProvider, Int>()
        val byTool = mutableMapOf<String, Int>()
        val byOutcome = mutableMapOf<ReceiptOutcome, Int>()
        var refusals = 0

        for (e in entries) {
            byProvider[e.provider] = (byProvider[e.provider] ?: 0) + 1
            byTool[e.tool] = (byTool[e.tool] ?: 0) + 1
            byOutcome[e.outcome] = (byOutcome[e.outcome] ?: 0) + 1
            if (e.outcome == ReceiptOutcome.REFUSED) {
                refusals++
            }
        }

        return OnlineLogSummary(
            totalEntries = entries.size,
            entriesPerProvider = byProvider,
            entriesPerTool = byTool,
            entriesPerOutcome = byOutcome,
            totalRefusals = refusals,
        )
    }

    private fun readStoredEntriesLocked(): MutableList<StoredEntry> {
        val raw = preferences.getString(KEY_ENTRIES, null) ?: return mutableListOf()
        val result = mutableListOf<StoredEntry>()
        val fallbackWall = wallClockMs()
        try {
            val array = SimpleJson.parseArray(raw) ?: return result
            for (item in array) {
                val obj = item as? Map<*, *> ?: continue
                val id = obj["id"] as? String ?: continue
                val prv = obj["prv"] as? String ?: continue
                val tool = obj["tool"] as? String ?: continue
                val fnc = obj["fnc"] as? String ?: continue
                val out = obj["out"] as? String ?: continue
                val time = (obj["time"] as? Number)?.toLong() ?: continue
                val wall = (obj["wall"] as? Number)?.toLong() ?: fallbackWall
                val entry = OnlineActionLogEntry(
                    proposalId = id,
                    provider = OnlineProvider.valueOf(prv),
                    tool = tool,
                    fence = FenceLevel.valueOf(fnc),
                    outcome = ReceiptOutcome.valueOf(out),
                    monotonicMs = time,
                )
                result += StoredEntry(entry = entry, wallEpochMs = wall)
            }
        } catch (_: Throwable) {
        }
        return result
    }

    private fun writeEntriesLocked(entries: List<StoredEntry>) {
        val list = entries.map { stored ->
            val e = stored.entry
            linkedMapOf(
                "id" to e.proposalId,
                "prv" to e.provider.name,
                "tool" to e.tool,
                "fnc" to e.fence.name,
                "out" to e.outcome.name,
                "time" to e.monotonicMs,
                "wall" to stored.wallEpochMs,
            )
        }
        preferences.edit().putString(KEY_ENTRIES, SimpleJson.stringify(list)).apply()
    }

    companion object {
        const val MAX_ENTRIES = 500
        const val RETENTION_MS = 30L * 24L * 60L * 60L * 1000L // 30 days
        private const val KEY_ENTRIES = "action_log_entries"
    }
}
