package com.hadi.jarvis.companion.diagnostics

import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class MeasurementLogEntry(
    val elapsedMs: Double,
    val tag: String,
    val message: String,
) {
    fun formatLine(): String {
        val ts = String.format(Locale.US, "%9.1f ms", elapsedMs)
        return "[+$ts] [$tag] $message"
    }
}

class MeasurementLog(
    private val nanoTimeSource: () -> Long = { System.nanoTime() },
) {
    private val lock = Any()
    private val startNanos: Long = nanoTimeSource()
    private val _entries = MutableStateFlow<List<MeasurementLogEntry>>(emptyList())
    val entries: StateFlow<List<MeasurementLogEntry>> = _entries.asStateFlow()

    fun monotonicMs(): Double = (nanoTimeSource() - startNanos) / 1_000_000.0

    fun log(tag: String, message: String) {
        synchronized(lock) {
            val entry = MeasurementLogEntry(
                elapsedMs = monotonicMs(),
                tag = tag,
                message = message,
            )
            _entries.value = _entries.value + entry
        }
    }

    fun formattedText(): String = entries.value.joinToString(separator = "\n") { it.formatLine() }

    fun clear() {
        synchronized(lock) {
            _entries.value = emptyList()
        }
    }
}
