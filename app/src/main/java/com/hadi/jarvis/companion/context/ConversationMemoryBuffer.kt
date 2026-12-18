package com.hadi.jarvis.companion.context

// README: conversation memory
class ConversationMemoryBuffer(
    private val maxEntries: Int = 32,
) {
    private val entries = ArrayDeque<String>()

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    fun record(entry: String) {
        val trimmed = entry.trim()
        if (trimmed.isEmpty()) return
        if (entries.size == maxEntries) {
            entries.removeFirst()
        }
        entries.addLast(trimmed)
    }

    fun snapshot(): List<String> = entries.toList()

    fun clear() {
        entries.clear()
    }
}
