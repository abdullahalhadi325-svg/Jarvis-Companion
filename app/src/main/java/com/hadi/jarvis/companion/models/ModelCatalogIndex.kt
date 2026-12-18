package com.hadi.jarvis.companion.models

// README: model catalog/download
class ModelCatalogIndex {
    data class ModelDescriptor(
        val id: String,
        val displayName: String,
        val sizeBytes: Long,
        val minRamMb: Int,
    )

    private val entries = linkedMapOf<String, ModelDescriptor>()

    fun register(entry: ModelDescriptor) {
        require(entry.id.isNotBlank()) { "Model id must not be blank" }
        require(entry.sizeBytes >= 0L) { "Model sizeBytes must be non-negative" }
        entries[entry.id] = entry
    }

    fun all(): List<ModelDescriptor> = entries.values.toList()
}
