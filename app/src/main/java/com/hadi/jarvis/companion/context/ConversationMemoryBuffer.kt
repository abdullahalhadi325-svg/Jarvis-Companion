package com.hadi.jarvis.companion.context

import com.hadi.jarvis.companion.core.SensitivityScreen

data class ConversationTurn(
    val turnId: String,
    val userInstruction: String,
    val assistantAnswer: String?,
    val timestampMonoMs: Long,
)

class ConversationMemoryBuffer(
    private val maxEntries: Int = 10,
) {
    private val entries = ArrayDeque<ConversationTurn>()

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    fun recordTurn(turnId: String, userInstruction: String, assistantAnswer: String?, monoMs: Long) {
        val safeUser = SensitivityScreen.redactSecrets(userInstruction.trim())
        val safeAnswer = assistantAnswer?.let { SensitivityScreen.redactSecrets(it.trim()) }
        if (safeUser.isEmpty()) return

        if (entries.size >= maxEntries) {
            entries.removeFirst()
        }
        entries.addLast(ConversationTurn(turnId, safeUser, safeAnswer, monoMs))
    }

    fun record(entry: String) {
        recordTurn(
            turnId = "legacy-${entries.size + 1}",
            userInstruction = entry,
            assistantAnswer = null,
            monoMs = System.currentTimeMillis(),
        )
    }

    fun snapshot(): List<ConversationTurn> = entries.toList()

    fun minimalSummary(): String {
        if (entries.isEmpty()) return ""
        return entries.takeLast(3).joinToString("; ") { turn ->
            "User: ${turn.userInstruction}" + (turn.assistantAnswer?.let { " -> Jarvis: $it" } ?: "")
        }
    }

    fun clear() {
        entries.clear()
    }
}
