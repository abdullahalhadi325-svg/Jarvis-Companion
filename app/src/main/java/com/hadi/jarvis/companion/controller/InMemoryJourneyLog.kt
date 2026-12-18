package com.hadi.jarvis.companion.controller

import com.hadi.jarvis.companion.core.JourneyEntry
import com.hadi.jarvis.companion.core.JourneyLogSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe in-memory ring holding the most recent 500 journey entries.
 * Never persists to disk and never stores audio or transcript payloads.
 */
class InMemoryJourneyLog(
    private val capacity: Int = MAX_ENTRIES,
) : JourneyLogSink {

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val lock = Any()
    private val ring = ArrayDeque<JourneyEntry>(capacity)
    private val _entries = MutableStateFlow<List<JourneyEntry>>(emptyList())
    val entries: StateFlow<List<JourneyEntry>> = _entries.asStateFlow()

    override fun record(entry: JourneyEntry) {
        val snapshot = synchronized(lock) {
            while (ring.size >= capacity) {
                ring.removeFirst()
            }
            ring.addLast(entry)
            ring.toList()
        }
        _entries.value = snapshot
    }

    fun snapshot(): List<JourneyEntry> = synchronized(lock) {
        ring.toList()
    }

    companion object {
        const val MAX_ENTRIES = 500
    }
}
