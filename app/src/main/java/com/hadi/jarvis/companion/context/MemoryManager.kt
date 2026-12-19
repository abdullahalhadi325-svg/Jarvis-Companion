package com.hadi.jarvis.companion.context

import com.hadi.jarvis.companion.core.AuditEntry
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.AuditLog
import com.hadi.jarvis.companion.core.SensitivityScreen

data class ContextSlots(
    val activePerson: String? = null,
    val activePlace: String? = null,
    val activeTopic: String? = null,
    val lastAction: String? = null,
    val pendingQuestion: String? = null,
)

data class LongTermMemoryItem(
    val id: String,
    val key: String,
    val value: String,
    val createdEpochMs: Long,
    val expiresEpochMs: Long?,
)

sealed class ReferentCheckResult {
    data class Resolved(val referent: String) : ReferentCheckResult()
    data class ConfirmAloud(val candidates: List<String>, val promptBn: String) : ReferentCheckResult()
}

/**
 * L3.6 Context & Long-Term Memory manager.
 * - Maintains short-term slots by rule.
 * - Delegates conversation summary strictly to a local-LLM interface (never SLM).
 * - Redacts OTP/PIN/passwords before entering memory.
 * - Confirms ambiguous referents aloud before acting.
 * - Supports honest listing ("Ki mone rekhecho?") and verified deletion ("bhule jao").
 */
class MemoryManager(
    private val auditLog: AuditLog? = null,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    private val localSummaryComposer: ((List<String>) -> String?)? = null,
) {
    private var slots = ContextSlots()
    private val memory = linkedMapOf<String, LongTermMemoryItem>()
    private val recentPeople = mutableListOf<String>()

    fun currentSlots(): ContextSlots = slots

    fun updateSlots(
        person: String? = null,
        place: String? = null,
        topic: String? = null,
        lastAction: String? = null,
        pendingQuestion: String? = null,
    ) {
        val safePerson = person?.let { SensitivityScreen.redactSecrets(it.trim()) }?.takeIf { it.isNotEmpty() }
        if (safePerson != null) {
            recentPeople.remove(safePerson)
            recentPeople.add(0, safePerson)
            while (recentPeople.size > 5) recentPeople.removeAt(recentPeople.lastIndex)
        }
        slots = ContextSlots(
            activePerson = safePerson ?: slots.activePerson,
            activePlace = place?.let { SensitivityScreen.redactSecrets(it.trim()) }?.takeIf { it.isNotEmpty() } ?: slots.activePlace,
            activeTopic = topic?.let { SensitivityScreen.redactSecrets(it.trim()) }?.takeIf { it.isNotEmpty() } ?: slots.activeTopic,
            lastAction = lastAction?.let { SensitivityScreen.redactSecrets(it.trim()) }?.takeIf { it.isNotEmpty() } ?: slots.lastAction,
            pendingQuestion = pendingQuestion?.let { SensitivityScreen.redactSecrets(it.trim()) }?.takeIf { it.isNotEmpty() } ?: slots.pendingQuestion,
        )
    }

    fun checkPronounReferent(explicitName: String?): ReferentCheckResult {
        if (!explicitName.isNullOrBlank()) return ReferentCheckResult.Resolved(explicitName.trim())
        return when {
            recentPeople.size == 1 -> ReferentCheckResult.Resolved(recentPeople.first())
            recentPeople.size > 1 -> ReferentCheckResult.ConfirmAloud(
                candidates = recentPeople.take(2),
                promptBn = "${recentPeople[0]} নাকি ${recentPeople[1]} কে বলছেন?",
            )
            else -> ReferentCheckResult.ConfirmAloud(
                candidates = emptyList(),
                promptBn = "আপনি কার কথা বলছেন?",
            )
        }
    }

    fun rememberFact(id: String, key: String, value: String, ttlDays: Int? = 90): Boolean {
        val screening = SensitivityScreen.screen(value)
        if (screening.categories.any { it.name == "OTP_PIN_PASSWORD" }) {
            audit("MEMORY_OTP_BLOCKED", "REFUSED")
            return false
        }
        val safeVal = SensitivityScreen.redactSecrets(value.trim())
        val safeKey = SensitivityScreen.redactSecrets(key.trim())
        if (safeKey.isEmpty() || safeVal.isEmpty()) return false
        val now = wallClockMs()
        val expires = ttlDays?.let { now + it.coerceAtLeast(1) * 86_400_000L }
        memory[id] = LongTermMemoryItem(id, safeKey, safeVal, now, expires)
        audit("MEMORY_SAVED", "OK")
        return true
    }

    fun restoreMemory(items: List<LongTermMemoryItem>) {
        items.forEach { item ->
            if (SensitivityScreen.screen(item.value).categories.none { it.name == "OTP_PIN_PASSWORD" }) {
                memory[item.id] = item
            }
        }
    }

    fun clearAll() {
        memory.clear()
        recentPeople.clear()
        slots = ContextSlots()
    }

    fun listMemory(): List<LongTermMemoryItem> {
        val now = wallClockMs()
        memory.entries.removeAll { it.value.expiresEpochMs != null && it.value.expiresEpochMs!! <= now }
        return memory.values.toList()
    }

    fun searchMemory(query: String): List<LongTermMemoryItem> {
        val q = query.trim().lowercase()
        return listMemory().filter {
            it.key.lowercase().contains(q) || it.value.lowercase().contains(q)
        }
    }

    /** Deletes matching memory items and verifies absence via re-search. */
    fun forget(idOrQuery: String): Boolean {
        val q = idOrQuery.trim().lowercase()
        val before = memory.size
        memory.entries.removeAll { (id, item) ->
            id.lowercase() == q || item.key.lowercase().contains(q) || item.value.lowercase().contains(q)
        }
        val deleted = memory.size < before
        val stillPresent = searchMemory(idOrQuery).isNotEmpty()
        if (deleted && !stillPresent) {
            audit("MEMORY_FORGOTTEN", "VERIFIED")
            return true
        }
        return false
    }

    /** Summarizes conversation turns strictly via injected local LLM (never SLM). */
    fun summarizeWithLocalLlm(turns: List<String>): String? {
        val sanitized = turns.map { SensitivityScreen.redactSecrets(it) }.filter { it.isNotBlank() }
        if (sanitized.isEmpty()) return null
        return localSummaryComposer?.invoke(sanitized)
    }

    private fun audit(code: String, outcome: String) {
        auditLog?.record(
            AuditEntry(
                id = "mem-${wallClockMs()}-$code",
                timeEpochMs = wallClockMs(),
                kind = AuditKind.TOOL_ACTION,
                source = "memory",
                summaryCode = code,
                outcome = outcome,
            ),
        )
    }
}
