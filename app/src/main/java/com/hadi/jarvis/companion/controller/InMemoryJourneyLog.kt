package com.hadi.jarvis.companion.controller

import com.hadi.jarvis.companion.core.JourneyEntry
import com.hadi.jarvis.companion.core.JourneyLogSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe, RAM-only ring buffer holding the most recent [capacity] journey entries.
 * Never persists to disk and never stores transcripts, audio, or secrets.
 */
class InMemoryJourneyLog(
    private val capacity: Int = DEFAULT_CAPACITY,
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
            if (ring.size >= capacity) {
                ring.removeFirst()
            }
            ring.addLast(entry)
            ring.toList()
        }
        _entries.value = snapshot
    }

    fun snapshot(): List<JourneyEntry> = synchronized(lock) { ring.toList() }

    fun clear() {
        synchronized(lock) {
            ring.clear()
        }
        _entries.value = emptyList()
    }

    companion object {
        const val DEFAULT_CAPACITY = 500
    }
}
