package com.hadi.jarvis.companion.ledger

// README: life ledger
class LedgerRecordValidator {
    data class LedgerEntry(
        val id: String,
        val category: String,
        val summary: String,
        val timestampMillis: Long,
    )

    fun isValid(entry: LedgerEntry): Boolean =
        entry.id.isNotBlank() &&
            entry.category.isNotBlank() &&
            entry.summary.isNotBlank() &&
            entry.timestampMillis >= 0L
}
