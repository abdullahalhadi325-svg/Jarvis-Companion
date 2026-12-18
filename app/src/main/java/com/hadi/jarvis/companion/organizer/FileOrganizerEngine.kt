package com.hadi.jarvis.companion.organizer

import java.io.File
import java.security.MessageDigest

data class FileInventoryItem(
    val id: String,
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sha256: String? = null,
)

data class StorageOverviewReport(
    val totalBytes: Long,
    val freeBytes: Long,
    val scannedFileCount: Int,
    val largeFileCount: Int,
    val duplicateGroupCount: Int,
    val scopedStorageNote: String,
)

data class RecycleBinEntry(
    val id: String,
    val originalPath: String,
    val recyclePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val movedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
)

sealed class RecycleOpResult {
    data class Success(val entry: RecycleBinEntry) : RecycleOpResult()
    data class Refused(val reason: String) : RecycleOpResult()
    data class Failed(val reason: String) : RecycleOpResult()
}

/**
 * Local file organizer with duplicate SHA-256 hashing, copy-verify-delete moves,
 * and quota-backed Recycle Bin (30-day expiry, byte-identical restore, RED tap-only permanent delete).
 */
class FileOrganizerEngine(
    private val recycleDir: File,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    val recycleQuotaBytes: Long = DEFAULT_QUOTA_BYTES,
    val retentionMs: Long = DEFAULT_RETENTION_MS,
) {
    private val entries = linkedMapOf<String, RecycleBinEntry>()

    init {
        recycleDir.mkdirs()
    }

    fun scanDirectory(root: File, largeThresholdBytes: Long = DEFAULT_LARGE_FILE_BYTES): List<FileInventoryItem> {
        if (!root.isDirectory) return emptyList()
        return root.walkTopDown()
            .filter { it.isFile && !it.absolutePath.startsWith(recycleDir.absolutePath) }
            .map { f ->
                FileInventoryItem(
                    id = f.absolutePath,
                    name = f.name,
                    path = f.absolutePath,
                    sizeBytes = f.length(),
                    lastModifiedMs = f.lastModified(),
                )
            }
            .sortedByDescending { it.sizeBytes }
            .toList()
    }

    fun findLargeFiles(items: List<FileInventoryItem>, minBytes: Long = DEFAULT_LARGE_FILE_BYTES): List<FileInventoryItem> =
        items.filter { it.sizeBytes >= minBytes }.sortedByDescending { it.sizeBytes }

    fun findDuplicates(files: List<File>): Map<String, List<File>> {
        val bySize = files.filter { it.isFile }.groupBy { it.length() }.filter { it.value.size > 1 }
        val result = linkedMapOf<String, MutableList<File>>()
        for ((_, group) in bySize) {
            for (f in group) {
                val hash = sha256(f) ?: continue
                result.getOrPut(hash) { mutableListOf() }.add(f)
            }
        }
        return result.filter { it.value.size > 1 }
    }

    /** Safe copy-verify-delete move into Recycle Bin; enforces quota and records original hash. */
    fun moveToRecycleBin(sourceFile: File, id: String): RecycleOpResult {
        if (!sourceFile.isFile) return RecycleOpResult.Failed("Source file not found")
        val size = sourceFile.length()
        val used = entries.values.sumOf { it.sizeBytes }
        if (used + size > recycleQuotaBytes) {
            return RecycleOpResult.Refused("Recycle bin quota full (${recycleQuotaBytes / (1024 * 1024)} MB)")
        }

        val origHash = sha256(sourceFile) ?: return RecycleOpResult.Failed("Could not hash source file")
        val destFile = File(recycleDir, "${id}_${sourceFile.name}")
        return try {
            sourceFile.copyTo(destFile, overwrite = true)
            val destHash = sha256(destFile)
            if (destHash != origHash || destFile.length() != size) {
                destFile.delete()
                return RecycleOpResult.Failed("Copy verification failed; original untouched")
            }
            if (!sourceFile.delete()) {
                destFile.delete()
                return RecycleOpResult.Failed("Could not remove original after verified copy")
            }
            val now = wallClockMs()
            val entry = RecycleBinEntry(
                id = id,
                originalPath = sourceFile.absolutePath,
                recyclePath = destFile.absolutePath,
                fileName = sourceFile.name,
                sizeBytes = size,
                sha256 = origHash,
                movedAtEpochMs = now,
                expiresAtEpochMs = now + retentionMs,
            )
            entries[id] = entry
            RecycleOpResult.Success(entry)
        } catch (t: Throwable) {
            destFile.delete()
            RecycleOpResult.Failed(t.message ?: "Recycle move failed")
        }
    }

    /** Byte-identical restore to original path using copy-verify-delete. */
    fun restoreFromRecycleBin(id: String): RecycleOpResult {
        val entry = entries[id] ?: return RecycleOpResult.Failed("Recycle entry not found")
        val recycleFile = File(entry.recyclePath)
        if (!recycleFile.isFile) return RecycleOpResult.Failed("Recycled file missing on disk")
        val target = File(entry.originalPath)
        target.parentFile?.mkdirs()
        return try {
            recycleFile.copyTo(target, overwrite = true)
            val restoredHash = sha256(target)
            if (restoredHash != entry.sha256 || target.length() != entry.sizeBytes) {
                target.delete()
                return RecycleOpResult.Failed("Restore hash mismatch")
            }
            recycleFile.delete()
            entries.remove(id)
            RecycleOpResult.Success(entry)
        } catch (t: Throwable) {
            RecycleOpResult.Failed(t.message ?: "Restore failed")
        }
    }

    /** Permanent delete is RED and requires confirmedTap=true. */
    fun permanentDelete(id: String, confirmedTap: Boolean): RecycleOpResult {
        if (!confirmedTap) return RecycleOpResult.Refused("Permanent delete requires explicit TAP confirmation")
        val entry = entries[id] ?: return RecycleOpResult.Failed("Recycle entry not found")
        val file = File(entry.recyclePath)
        if (file.exists() && !file.delete()) {
            return RecycleOpResult.Failed("Failed to delete file from disk")
        }
        entries.remove(id)
        return RecycleOpResult.Success(entry)
    }

    fun pruneExpired(): Int {
        val now = wallClockMs()
        val expired = entries.values.filter { it.expiresAtEpochMs <= now }.map { it.id }
        var removed = 0
        for (id in expired) {
            val e = entries.remove(id) ?: continue
            runCatching { File(e.recyclePath).delete() }
            removed++
        }
        return removed
    }

    fun listRecycleBin(): List<RecycleBinEntry> = entries.values.sortedByDescending { it.movedAtEpochMs }

    fun overview(totalBytes: Long, freeBytes: Long, items: List<FileInventoryItem>, dupGroups: Int): StorageOverviewReport {
        return StorageOverviewReport(
            totalBytes = totalBytes,
            freeBytes = freeBytes,
            scannedFileCount = items.size,
            largeFileCount = items.count { it.sizeBytes >= DEFAULT_LARGE_FILE_BYTES },
            duplicateGroupCount = dupGroups,
            scopedStorageNote = "Android scoped storage limits direct scanning to app storage and user-selected folders/media.",
        )
    }

    fun sha256(file: File): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    companion object {
        const val DEFAULT_LARGE_FILE_BYTES = 50L * 1024L * 1024L
        const val DEFAULT_QUOTA_BYTES = 500L * 1024L * 1024L
        const val DEFAULT_RETENTION_MS = 30L * 24L * 60L * 60L * 1000L
    }
}
