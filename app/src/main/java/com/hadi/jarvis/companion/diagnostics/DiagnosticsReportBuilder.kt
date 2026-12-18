package com.hadi.jarvis.companion.diagnostics

// README: phone doctor
class DiagnosticsReportBuilder {
    data class CheckItem(
        val key: String,
        val healthy: Boolean,
        val summary: String,
    )

    fun summarizeHealthyCount(items: List<CheckItem>): Int = items.count { it.healthy }
}
