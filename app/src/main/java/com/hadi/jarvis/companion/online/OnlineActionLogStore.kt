package com.hadi.jarvis.companion.online

import android.content.Context
import android.content.SharedPreferences
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.OnlineActionLogEntry
import com.hadi.jarvis.companion.core.OnlineActionLogSink
import com.hadi.jarvis.companion.core.OnlineProvider
import com.hadi.jarvis.companion.core.ReceiptOutcome
import org.json.JSONArray
import org.json.JSONObject

data class OnlineLogSummary(
    val totalEntries: Int,
    val entriesPerProvider: Map<OnlineProvider, Int>,
    val entriesPerTool: Map<String, Int>,
    val entriesPerOutcome: Map<ReceiptOutcome, Int>,
    val totalRefusals: Int,
)

class OnlineActionLogStore(
    private val preferences: SharedPreferences,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : OnlineActionLogSink {

    constructor(context: Context, clock: () -> Long = { System.currentTimeMillis() }) :
        this(context.getSharedPreferences("jarvis_online_action_log", Context.MODE_PRIVATE), clock)

    private val lock = Any()

    override fun record(entry: OnlineActionLogEntry) {
        synchronized(lock) {
            val list = readEntriesLocked()
            list += entry

            // Prune entries older than 30 days
            val cutoff = clock() - RETENTION_MS
            val prunedTime = list.filter { it.monotonicMs >= cutoff || it.monotonicMs < 0 }

            // Cap at 500 entries (keep most recent)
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
            return readEntriesLocked()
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

    private fun readEntriesLocked(): MutableList<OnlineActionLogEntry> {
        val raw = preferences.getString(KEY_ENTRIES, null) ?: return mutableListOf()
        val result = mutableListOf<OnlineActionLogEntry>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                result += OnlineActionLogEntry(
                    proposalId = obj.getString("id"),
                    provider = OnlineProvider.valueOf(obj.getString("prv")),
                    tool = obj.getString("tool"),
                    fence = FenceLevel.valueOf(obj.getString("fnc")),
                    outcome = ReceiptOutcome.valueOf(obj.getString("out")),
                    monotonicMs = obj.getLong("time"),
                )
            }
        } catch (_: Throwable) {
        }
        return result
    }

    private fun writeEntriesLocked(entries: List<OnlineActionLogEntry>) {
        val array = JSONArray()
        for (e in entries) {
            val obj = JSONObject().apply {
                put("id", e.proposalId)
                put("prv", e.provider.name)
                put("tool", e.tool)
                put("fnc", e.fence.name)
                put("out", e.outcome.name)
                put("time", e.monotonicMs)
            }
            array.put(obj)
        }
        preferences.edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    companion object {
        const val MAX_ENTRIES = 500
        const val RETENTION_MS = 30L * 24L * 60L * 60L * 1000L // 30 days
        private const val KEY_ENTRIES = "action_log_entries"
    }
}
