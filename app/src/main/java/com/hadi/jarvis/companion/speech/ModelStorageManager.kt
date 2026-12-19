package com.hadi.jarvis.companion.speech

import android.content.ContentResolver
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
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
    data object Extracting : ModelStoragePhase()
}

sealed class PersistedModelState {
    data object NotDownloaded : PersistedModelState()
    data class ReadyVerified(val sha256: String) : PersistedModelState()
    data class ReadyUnverified(val sha256: String) : PersistedModelState()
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
                partFile.delete()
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

    fun inspectState(id: String): PersistedModelState {
        val dir = entryDir(id)
        if (!dir.isDirectory) return PersistedModelState.NotDownloaded

        val verifiedMarker = File(dir, MARKER_VERIFIED)
        if (verifiedMarker.isFile && hasPayloadFiles(dir)) {
            return PersistedModelState.ReadyVerified(verifiedMarker.readText().trim())
        }

        val unverifiedMarker = File(dir, MARKER_UNVERIFIED)
        if (unverifiedMarker.isFile && hasPayloadFiles(dir)) {
            return PersistedModelState.ReadyUnverified(unverifiedMarker.readText().trim())
        }

        return PersistedModelState.NotDownloaded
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
        val storageCheck = checkAvailableSpace(expectedSizeBytes)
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
            if (partFile.exists()) partFile.delete()

            connection = openFollowingRedirects(url)
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext ModelAcquisitionResult.Failed(
                    "HTTP $code ${connection.responseMessage ?: ""}".trim(),
                )
            }

            val totalBytes = connection.contentLengthLong.takeIf { it > 0L } ?: expectedSizeBytes
            if (totalBytes != null) {
                val postConnectSpace = checkAvailableSpace(totalBytes)
                if (!postConnectSpace.allowed) {
                    return@withContext ModelAcquisitionResult.Failed(
                        postConnectSpace.reason ?: "Insufficient storage space",
                    )
                }
            }

            connection.inputStream.use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var bytesRead = 0L
                    var lastEmittedBytes = -1L
                    onPhase(ModelStoragePhase.Downloading(0L, totalBytes))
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
            partFile.delete()
            throw ce
        } catch (t: Throwable) {
            partFile.delete()
            ModelAcquisitionResult.Failed(t.message ?: t::class.java.simpleName)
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
                File(dir, MARKER_VERIFIED).writeText(outcome.sha256)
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
                File(dir, MARKER_UNVERIFIED).writeText(outcome.sha256)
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
            archiveFile.delete()
            clearMarkers(dir)
            ModelAcquisitionResult.Failed("Archive extraction failed: ${t.message ?: t::class.java.simpleName}")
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
        val ignored = setOf(MARKER_VERIFIED, MARKER_UNVERIFIED)
        return dir.listFiles()?.any { it.name !in ignored && !it.name.endsWith(".part") } == true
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

    private fun openFollowingRedirects(url: String): HttpURLConnection {
        var current = url
        repeat(6) {
            val conn = (URI(current).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "JarvisCompanion-Android")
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
    }
}
