package com.hadi.jarvis.companion.speech

import android.content.ContentResolver
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.hadi.jarvis.companion.core.CompletenessResult
import com.hadi.jarvis.companion.core.ModelFileCompleteness
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

data class StorageCheckResult(
    val allowed: Boolean,
    val availableBytes: Long,
    val requiredBytes: Long,
    val reason: String? = null,
)

sealed class VerificationOutcome {
    data class Verified(val sha256: String) : VerificationOutcome()
    data class Unverified(val sha256: String) : VerificationOutcome()
    data class Mismatch(val expected: String, val actual: String) : VerificationOutcome()
}

sealed class ModelStoragePhase {
    data class Downloading(val bytesRead: Long, val totalBytes: Long?) : ModelStoragePhase()
    data object Verifying : ModelStoragePhase()
    data class VerifyingProgress(val progress: Float) : ModelStoragePhase()
    data object Extracting : ModelStoragePhase()
}

sealed class PersistedModelState {
    data object NotDownloaded : PersistedModelState()
    data class ReadyVerified(val sha256: String, val signatureMatched: Boolean = true) : PersistedModelState()
    data class ReadyUnverified(val sha256: String, val signatureMatched: Boolean = true) : PersistedModelState()
}

object ModelVerificationMarker {
    fun format(sha256: String, sizeBytes: Long, lastModifiedMs: Long): String =
        "${sha256.trim().lowercase()}|$sizeBytes|$lastModifiedMs"

    data class Parsed(val sha256: String, val sizeBytes: Long?, val lastModifiedMs: Long?)

    fun parse(raw: String): Parsed? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split('|')
        val sha = parts[0].trim().lowercase()
        if (sha.isEmpty()) return null
        val size = parts.getOrNull(1)?.toLongOrNull()
        val mtime = parts.getOrNull(2)?.toLongOrNull()
        return Parsed(sha, size, mtime)
    }

    fun directorySignature(dir: File): Pair<Long, Long> {
        val ignored = setOf(".ready_verified", ".ready_unverified", ".source_url", ".archive_sha256", "jarvis_keywords.txt")
        val files = dir.walkTopDown()
            .filter { it.isFile && it.name !in ignored && !it.name.endsWith(".part") }
            .toList()
        val totalSize = files.sumOf { it.length() }
        val maxMtime = files.maxOfOrNull { it.lastModified() } ?: 0L
        return totalSize to maxMtime
    }

    fun matches(parsed: Parsed, sizeBytes: Long, lastModifiedMs: Long): Boolean {
        if (parsed.sizeBytes == null || parsed.lastModifiedMs == null) return true // legacy marker
        return parsed.sizeBytes == sizeBytes && parsed.lastModifiedMs == lastModifiedMs
    }
}

sealed class ModelAcquisitionResult {
    data class ReadyVerified(val sha256: String, val directory: File) : ModelAcquisitionResult()
    data class ReadyUnverified(val sha256: String, val directory: File) : ModelAcquisitionResult()
    data class Failed(val reason: String) : ModelAcquisitionResult()
}

object ModelVerificationPolicy {
    const val FREE_SPACE_MARGIN_BYTES: Long = 500L * 1024L * 1024L

    fun requiredBytes(expectedSizeBytes: Long?): Long {
        val modelBytes = (expectedSizeBytes ?: 0L).coerceAtLeast(0L)
        return modelBytes + FREE_SPACE_MARGIN_BYTES
    }

    fun checkFreeSpace(
        availableBytes: Long,
        expectedSizeBytes: Long?,
    ): StorageCheckResult {
        val required = requiredBytes(expectedSizeBytes)
        return if (availableBytes >= required) {
            StorageCheckResult(
                allowed = true,
                availableBytes = availableBytes,
                requiredBytes = required,
            )
        } else {
            val availMb = availableBytes / (1024L * 1024L)
            val reqMb = required / (1024L * 1024L)
            StorageCheckResult(
                allowed = false,
                availableBytes = availableBytes,
                requiredBytes = required,
                reason = "Insufficient storage: ${availMb} MB free, need at least ${reqMb} MB",
            )
        }
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString(separator = "") { "%02x".format(it) }
    }

    fun verifySha256(file: File, expectedSha256: String): Boolean {
        val actual = computeSha256(file)
        return actual.equals(expectedSha256.trim(), ignoreCase = true)
    }

    fun finalizePartFile(
        partFile: File,
        targetFile: File,
        expectedSha256: String?,
    ): VerificationOutcome {
        require(partFile.exists()) { "Part file does not exist: ${partFile.path}" }
        val actual = computeSha256(partFile)

        if (expectedSha256 != null) {
            val normalizedExpected = expectedSha256.trim().lowercase()
            if (actual != normalizedExpected) {
                // Keep .part for resume/inspection; Delete restarts clean.
                return VerificationOutcome.Mismatch(
                    expected = normalizedExpected,
                    actual = actual,
                )
            }
        }

        targetFile.parentFile?.mkdirs()
        if (targetFile.exists()) {
            targetFile.delete()
        }
        val renamed = partFile.renameTo(targetFile)
        if (!renamed) {
            partFile.copyTo(targetFile, overwrite = true)
            partFile.delete()
        }

        return if (expectedSha256 != null) {
            VerificationOutcome.Verified(actual)
        } else {
            VerificationOutcome.Unverified(actual)
        }
    }

    fun extractTarBz2Safely(archiveFile: File, destinationDir: File) {
        destinationDir.mkdirs()
        val destCanonical = destinationDir.canonicalFile
        val destPrefix = destCanonical.path + File.separator

        BufferedInputStream(archiveFile.inputStream()).use { fileIn ->
            BZip2CompressorInputStream(fileIn).use { bzIn ->
                TarArchiveInputStream(bzIn).use { tarIn ->
                    while (true) {
                        val entry = tarIn.nextEntry ?: break
                        val outFile = File(destCanonical, entry.name).canonicalFile
                        if (outFile.path != destCanonical.path && !outFile.path.startsWith(destPrefix)) {
                            throw SecurityException("Blocked archive path traversal entry: ${entry.name}")
                        }
                        if (entry.isSymbolicLink || entry.isLink) {
                            throw SecurityException("Blocked archive link entry: ${entry.name}")
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            outFile.outputStream().use { out ->
                                tarIn.copyTo(out)
                            }
                        }
                    }
                }
            }
        }
    }
}

class ModelStorageManager(
    private val filesDir: File,
    private val contentResolver: ContentResolver,
) {
    private val modelsRoot: File = File(filesDir, "models").apply { mkdirs() }

    fun entryDir(id: String): File = File(modelsRoot, id)

    fun inspectCompleteness(id: String, kind: String, expectedMinBytes: Long? = null): CompletenessResult {
        return ModelFileCompleteness.check(entryDir(id), kind, expectedMinBytes)
    }

    fun inspectState(id: String, kind: String? = null): PersistedModelState {
        val dir = entryDir(id)
        if (!dir.isDirectory || !hasPayloadFiles(dir)) return PersistedModelState.NotDownloaded
        if (kind != null && !ModelFileCompleteness.check(dir, kind).isComplete) {
            return PersistedModelState.NotDownloaded
        }

        val (sigSize, sigMtime) = ModelVerificationMarker.directorySignature(dir)

        val verifiedMarker = File(dir, MARKER_VERIFIED)
        if (verifiedMarker.isFile) {
            val parsed = ModelVerificationMarker.parse(runCatching { verifiedMarker.readText() }.getOrDefault(""))
            if (parsed != null) {
                val matched = ModelVerificationMarker.matches(parsed, sigSize, sigMtime)
                return if (matched) {
                    PersistedModelState.ReadyVerified(parsed.sha256, true)
                } else {
                    PersistedModelState.ReadyUnverified(parsed.sha256, false)
                }
            }
        }

        val unverifiedMarker = File(dir, MARKER_UNVERIFIED)
        if (unverifiedMarker.isFile) {
            val parsed = ModelVerificationMarker.parse(runCatching { unverifiedMarker.readText() }.getOrDefault(""))
            if (parsed != null) {
                val matched = ModelVerificationMarker.matches(parsed, sigSize, sigMtime)
                return PersistedModelState.ReadyUnverified(parsed.sha256, matched)
            }
        }

        return PersistedModelState.ReadyUnverified("", false)
    }

    /**
     * Off-main, cancellable SHA-256 verification across payload files in [entryDir].
     * Reuses cached marker when total size + mtime match unless [forceRehash] is true.
     */
    suspend fun verifyModel(
        id: String,
        expectedSha256: String?,
        forceRehash: Boolean = false,
        onPhase: (ModelStoragePhase) -> Unit = {},
    ): ModelAcquisitionResult = withContext(Dispatchers.IO) {
        val dir = entryDir(id)
        if (!dir.isDirectory || !hasPayloadFiles(dir)) {
            return@withContext ModelAcquisitionResult.Failed("Model files not found on disk")
        }

        val ignored = setOf(MARKER_VERIFIED, MARKER_UNVERIFIED, ".source_url", MARKER_ARCHIVE_SHA, "jarvis_keywords.txt")
        val payloadFiles = dir.walkTopDown()
            .filter { it.isFile && it.name !in ignored && !it.name.endsWith(".part") }
            .sortedBy { it.relativeTo(dir).path }
            .toList()
        if (payloadFiles.isEmpty()) {
            return@withContext ModelAcquisitionResult.Failed("Model directory is empty")
        }
        val totalBytes = payloadFiles.sumOf { it.length() }
        if (totalBytes <= 0L) {
            return@withContext ModelAcquisitionResult.Failed("Model file is empty (0 bytes)")
        }
        val maxMtime = payloadFiles.maxOfOrNull { it.lastModified() } ?: 0L

        if (!forceRehash) {
            val existing = inspectState(id)
            if (existing is PersistedModelState.ReadyVerified && existing.signatureMatched) {
                if (expectedSha256 == null || existing.sha256.equals(expectedSha256.trim(), ignoreCase = true)) {
                    return@withContext ModelAcquisitionResult.ReadyVerified(existing.sha256, dir)
                }
            } else if (existing is PersistedModelState.ReadyUnverified && existing.signatureMatched && existing.sha256.isNotEmpty() && expectedSha256 == null) {
                return@withContext ModelAcquisitionResult.ReadyUnverified(existing.sha256, dir)
            }
        }

        onPhase(ModelStoragePhase.VerifyingProgress(0f))
        return@withContext try {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(32 * 1024)
            var hashedBytes = 0L
            var lastPct = -1
            for (file in payloadFiles) {
                file.inputStream().use { input ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                        hashedBytes += read
                        val pct = ((hashedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            onPhase(ModelStoragePhase.VerifyingProgress(pct / 100f))
                        }
                    }
                }
            }
            val actualSha = digest.digest().joinToString(separator = "") { "%02x".format(it) }
            val markerContent = ModelVerificationMarker.format(actualSha, totalBytes, maxMtime)
            // Archives are deleted after extraction, so the payload hash can never
            // equal the pinned archive hash. The archive hash recorded at download
            // time (or in a legacy marker) is the pin; the payload hash just hashed
            // proves the extracted files are unchanged since.
            val recordedArchiveSha = runCatching { File(dir, MARKER_ARCHIVE_SHA).readText().trim().lowercase() }
                .getOrDefault("")
            val legacyMarkerSha = listOf(MARKER_VERIFIED, MARKER_UNVERIFIED)
                .mapNotNull { name ->
                    runCatching { ModelVerificationMarker.parse(File(dir, name).readText())?.sha256 }.getOrNull()
                }.firstOrNull().orEmpty()
            clearMarkers(dir)
            if (expectedSha256 != null) {
                val expected = expectedSha256.trim().lowercase()
                val pinMatched = actualSha == expected ||
                    recordedArchiveSha == expected ||
                    legacyMarkerSha == expected
                if (!pinMatched) {
                    ModelAcquisitionResult.Failed("SHA-256 mismatch: expected ${expected.take(12)}…, got ${actualSha.take(12)}…")
                } else {
                    File(dir, MARKER_ARCHIVE_SHA).writeText(expected)
                    File(dir, MARKER_VERIFIED).writeText(markerContent)
                    ModelAcquisitionResult.ReadyVerified(expected, dir)
                }
            } else {
                File(dir, MARKER_UNVERIFIED).writeText(markerContent)
                ModelAcquisitionResult.ReadyUnverified(actualSha, dir)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ModelAcquisitionResult.Failed("Verify failed: ${t.message ?: t::class.java.simpleName}")
        }
    }

    fun deleteModel(id: String): Boolean {
        val dir = entryDir(id)
        if (!dir.exists()) return false
        return dir.deleteRecursively()
    }

    suspend fun downloadModel(
        id: String,
        url: String,
        expectedSizeBytes: Long?,
        expectedSha256: String?,
        onPhase: (ModelStoragePhase) -> Unit,
    ): ModelAcquisitionResult = withContext(Dispatchers.IO) {
        val existingPartBytes = partBytes(id)
        val storageCheck = checkAvailableSpace(
            expectedSizeBytes?.minus(existingPartBytes)?.coerceAtLeast(0L),
        )
        if (!storageCheck.allowed) {
            return@withContext ModelAcquisitionResult.Failed(
                storageCheck.reason ?: "Insufficient storage space",
            )
        }

        val dir = entryDir(id).apply { mkdirs() }
        val fileName = fileNameFromUrl(url)
        val partFile = File(dir, "$fileName.part")
        val targetFile = File(dir, fileName)
        var connection: HttpURLConnection? = null

        try {
            // Resume: a kept .part from an interrupted download continues via Range.
            val resumeFrom = if (partFile.isFile) partFile.length() else 0L
            connection = openFollowingRedirects(url, resumeFrom)
            val code = connection.responseCode
            if (code == 416 && resumeFrom > 0L) {
                // Server says the part already covers the whole file: finalize it.
                return@withContext finalizeAndExtract(
                    id = id, sourceUrl = url, dir = dir, partFile = partFile,
                    targetFile = targetFile, expectedSha256 = expectedSha256,
                    isArchiveHint = fileName.endsWith(".tar.bz2", ignoreCase = true),
                    onPhase = onPhase,
                )
            }
            if (code !in 200..299) {
                return@withContext ModelAcquisitionResult.Failed(
                    "HTTP $code ${connection.responseMessage ?: ""} — progress kept, tap Download to resume".trim(),
                )
            }
            if (code == 206 && resumeFrom > 0L) {
                val rangeStart = parseContentRangeStart(connection.getHeaderField("Content-Range"))
                if (rangeStart != null && rangeStart != resumeFrom) {
                    return@withContext ModelAcquisitionResult.Failed(
                        "Server resumed at wrong offset ($rangeStart != $resumeFrom) — progress kept, tap Download to retry",
                    )
                }
            }
            val append = code == 206 && resumeFrom > 0L
            val startBytes = if (append) resumeFrom else 0L
            // 200 = server ignored Range and sends the whole file: total is
            // contentLength alone, NOT contentLength + already-downloaded.
            val totalBytes = parseContentRangeTotal(connection.getHeaderField("Content-Range"))
                ?: connection.contentLengthLong.takeIf { it > 0L }?.plus(if (append) startBytes else 0L)
                ?: expectedSizeBytes
            if (totalBytes != null) {
                val postConnectSpace = checkAvailableSpace((totalBytes - startBytes).coerceAtLeast(0L))
                if (!postConnectSpace.allowed) {
                    return@withContext ModelAcquisitionResult.Failed(
                        postConnectSpace.reason ?: "Insufficient storage space",
                    )
                }
            }

            connection.inputStream.use { input ->
                java.io.FileOutputStream(partFile, append).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var bytesRead = startBytes
                    var lastEmittedBytes = -1L
                    onPhase(ModelStoragePhase.Downloading(startBytes, totalBytes))
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        bytesRead += count
                        if (bytesRead - lastEmittedBytes >= 65_536L || bytesRead == totalBytes) {
                            lastEmittedBytes = bytesRead
                            onPhase(ModelStoragePhase.Downloading(bytesRead, totalBytes))
                        }
                    }
                    onPhase(ModelStoragePhase.Downloading(bytesRead, totalBytes))
                    if (totalBytes != null && bytesRead < totalBytes) {
                        return@withContext ModelAcquisitionResult.Failed(
                            "Download cut short at ${bytesRead / (1024L * 1024L)} MB — progress kept, tap Download to resume",
                        )
                    }
                }
            }

            finalizeAndExtract(
                id = id,
                sourceUrl = url,
                dir = dir,
                partFile = partFile,
                targetFile = targetFile,
                expectedSha256 = expectedSha256,
                isArchiveHint = fileName.endsWith(".tar.bz2", ignoreCase = true),
                onPhase = onPhase,
            )
        } catch (ce: CancellationException) {
            // Keep the .part file so the next Download resumes instead of restarting.
            throw ce
        } catch (t: Throwable) {
            val keptMb = if (partFile.isFile) partFile.length() / (1024L * 1024L) else 0L
            ModelAcquisitionResult.Failed(
                "${t.message ?: t::class.java.simpleName} — progress kept (${keptMb} MB), tap Download to resume",
            )
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun importModel(
        id: String,
        uri: Uri,
        expectedSizeBytes: Long?,
        expectedSha256: String?,
        onPhase: (ModelStoragePhase) -> Unit,
    ): ModelAcquisitionResult = withContext(Dispatchers.IO) {
        val storageCheck = checkAvailableSpace(expectedSizeBytes)
        if (!storageCheck.allowed) {
            return@withContext ModelAcquisitionResult.Failed(
                storageCheck.reason ?: "Insufficient storage space",
            )
        }

        val dir = entryDir(id).apply { mkdirs() }
        val displayName = resolveDisplayName(uri) ?: "imported_model.bin"
        val partFile = File(dir, "$displayName.part")
        val targetFile = File(dir, displayName)

        try {
            if (partFile.exists()) partFile.delete()

            val inputStream: InputStream = contentResolver.openInputStream(uri)
                ?: return@withContext ModelAcquisitionResult.Failed("Unable to open selected file")

            inputStream.use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var bytesRead = 0L
                    onPhase(ModelStoragePhase.Downloading(0L, expectedSizeBytes))
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        bytesRead += count
                    }
                    onPhase(ModelStoragePhase.Downloading(bytesRead, bytesRead))
                }
            }

            finalizeAndExtract(
                id = id,
                sourceUrl = null,
                dir = dir,
                partFile = partFile,
                targetFile = targetFile,
                expectedSha256 = expectedSha256,
                isArchiveHint = displayName.endsWith(".tar.bz2", ignoreCase = true),
                onPhase = onPhase,
            )
        } catch (ce: CancellationException) {
            partFile.delete()
            throw ce
        } catch (t: Throwable) {
            partFile.delete()
            ModelAcquisitionResult.Failed(t.message ?: t::class.java.simpleName)
        }
    }

    private fun finalizeAndExtract(
        id: String,
        sourceUrl: String?,
        dir: File,
        partFile: File,
        targetFile: File,
        expectedSha256: String?,
        isArchiveHint: Boolean,
        onPhase: (ModelStoragePhase) -> Unit,
    ): ModelAcquisitionResult {
        onPhase(ModelStoragePhase.Verifying)
        clearMarkers(dir)

        return when (val outcome = ModelVerificationPolicy.finalizePartFile(partFile, targetFile, expectedSha256)) {
            is VerificationOutcome.Mismatch -> ModelAcquisitionResult.Failed(
                "SHA-256 mismatch: expected ${outcome.expected}, got ${outcome.actual}",
            )

            is VerificationOutcome.Verified -> {
                if (isArchiveHint || isBzip2Magic(targetFile)) {
                    onPhase(ModelStoragePhase.Extracting)
                    extractOrFail(targetFile, dir)?.let { return it }
                }
                if (sourceUrl != null) {
                    File(dir, ".source_url").writeText(sourceUrl)
                    if (id == "tts-bn-piper" && targetFile.name.endsWith(".onnx", ignoreCase = true)) {
                        runCatching { PiperTokensHelper.fetchAndCacheTokens(dir, targetFile, "$sourceUrl.json") }
                    }
                }
                File(dir, MARKER_ARCHIVE_SHA).writeText(outcome.sha256)
                val (sigSize, sigMtime) = ModelVerificationMarker.directorySignature(dir)
                File(dir, MARKER_VERIFIED).writeText(
                    ModelVerificationMarker.format(payloadSha256(dir), sigSize, sigMtime),
                )
                ModelAcquisitionResult.ReadyVerified(outcome.sha256, dir)
            }

            is VerificationOutcome.Unverified -> {
                if (isArchiveHint || isBzip2Magic(targetFile)) {
                    onPhase(ModelStoragePhase.Extracting)
                    extractOrFail(targetFile, dir)?.let { return it }
                }
                if (sourceUrl != null) {
                    File(dir, ".source_url").writeText(sourceUrl)
                    if (id == "tts-bn-piper" && targetFile.name.endsWith(".onnx", ignoreCase = true)) {
                        runCatching { PiperTokensHelper.fetchAndCacheTokens(dir, targetFile, "$sourceUrl.json") }
                    }
                }
                File(dir, MARKER_ARCHIVE_SHA).writeText(outcome.sha256)
                val (sigSize, sigMtime) = ModelVerificationMarker.directorySignature(dir)
                File(dir, MARKER_UNVERIFIED).writeText(
                    ModelVerificationMarker.format(payloadSha256(dir), sigSize, sigMtime),
                )
                ModelAcquisitionResult.ReadyUnverified(outcome.sha256, dir)
            }
        }
    }

    private fun extractOrFail(archiveFile: File, dir: File): ModelAcquisitionResult.Failed? {
        return try {
            ModelVerificationPolicy.extractTarBz2Safely(archiveFile, dir)
            archiveFile.delete()
            null
        } catch (t: Throwable) {
            // Keep the archive: extraction may have failed on space; deleting
            // would force a full re-download.
            clearMarkers(dir)
            ModelAcquisitionResult.Failed("Archive extraction failed (archive kept, free space and tap Verify/Download): ${t.message ?: t::class.java.simpleName}")
        }
    }

    private fun checkAvailableSpace(expectedSizeBytes: Long?): StorageCheckResult {
        modelsRoot.mkdirs()
        val statFs = StatFs(modelsRoot.absolutePath)
        return ModelVerificationPolicy.checkFreeSpace(
            availableBytes = statFs.availableBytes,
            expectedSizeBytes = expectedSizeBytes,
        )
    }

    private fun clearMarkers(dir: File) {
        File(dir, MARKER_VERIFIED).delete()
        File(dir, MARKER_UNVERIFIED).delete()
    }

    private fun hasPayloadFiles(dir: File): Boolean {
        // A lone generated keywords/tokens file or unextracted archive is NOT a ready model.
        val ignored = setOf(MARKER_VERIFIED, MARKER_UNVERIFIED, ".source_url", MARKER_ARCHIVE_SHA, "jarvis_keywords.txt", "tokens.txt")
        return dir.walkTopDown().maxDepth(3).any { f ->
            f.isFile &&
                f.length() > 0L &&
                f.name !in ignored &&
                !f.name.endsWith(".part") &&
                !f.name.endsWith(".tar.bz2", ignoreCase = true) &&
                !f.name.endsWith(".tbz2", ignoreCase = true)
        }
    }

    private fun isBzip2Magic(file: File): Boolean {
        if (!file.isFile || file.length() < 3L) return false
        val header = ByteArray(3)
        file.inputStream().use { input ->
            if (input.read(header) < 3) return false
        }
        return header[0] == 'B'.code.toByte() &&
            header[1] == 'Z'.code.toByte() &&
            header[2] == 'h'.code.toByte()
    }

    private fun fileNameFromUrl(url: String): String {
        val path = URI(url).path.orEmpty()
        val candidate = path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: "model.bin"
        return candidate.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    }

    private fun resolveDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    return cursor.getString(idx)?.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    }

    private fun payloadSha256(dir: File): String {
        val ignored = setOf(MARKER_VERIFIED, MARKER_UNVERIFIED, ".source_url", MARKER_ARCHIVE_SHA, "jarvis_keywords.txt")
        val files = dir.walkTopDown()
            .filter { it.isFile && it.name !in ignored && !it.name.endsWith(".part") }
            .sortedBy { it.relativeTo(dir).path }
            .toList()
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        for (file in files) {
            file.inputStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
        }
        return digest.digest().joinToString(separator = "") { "%02x".format(it) }
    }

    private fun parseContentRangeStart(header: String?): Long? {
        val range = header?.substringAfter("bytes", "")?.trim()?.substringBefore('-')?.trim()
        return range?.toLongOrNull()
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        // "bytes 100-199/1234"
        val total = header?.substringAfterLast('/')?.trim() ?: return null
        return total.toLongOrNull()?.takeIf { it > 0L }
    }

    fun partBytes(id: String): Long {
        val dir = entryDir(id)
        return dir.listFiles()?.filter { it.name.endsWith(".part") }?.sumOf { it.length() } ?: 0L
    }

    private fun openFollowingRedirects(url: String, resumeFrom: Long = 0L): HttpURLConnection {
        var current = url
        repeat(6) {
            val conn = (URI(current).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "JarvisCompanion-Android")
                if (resumeFrom > 0L) setRequestProperty("Range", "bytes=$resumeFrom-")
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("HTTP $code redirect missing Location header")
                }
                current = URI(current).resolve(location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects while downloading $url")
    }

    companion object {
        private const val MARKER_VERIFIED = ".ready_verified"
        private const val MARKER_UNVERIFIED = ".ready_unverified"
        private const val MARKER_ARCHIVE_SHA = ".archive_sha256"
    }
}
