package com.hadi.jarvis.companion.models

import android.content.Context
import android.net.Uri
import android.os.StatFs
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed class BrainModelState {
    data object NotDownloaded : BrainModelState()
    data class Downloading(val bytesRead: Long, val totalBytes: Long?, val progress: Float?) : BrainModelState()
    data object Verifying : BrainModelState()
    data class VerifyingProgress(val progress: Float) : BrainModelState()
    data class Ready(val file: File, val verified: Boolean, val isResident: Boolean = false) : BrainModelState()
    data class Failed(val reason: String) : BrainModelState()
}

class BrainModelManager(
    private val filesDir: File,
    private val engineBridge: LlamaEngineBridge,
    private val manifestEntries: List<ModelManifestEntry> = emptyList(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val freeSpaceBytesProvider: (() -> Long)? = null,
) {
    constructor(
        context: Context,
        engineBridge: LlamaEngineBridge,
        manifestEntries: List<ModelManifestEntry> = emptyList(),
        clock: () -> Long = { System.currentTimeMillis() },
    ) : this(context.filesDir, engineBridge, manifestEntries, clock, null)

    private val modelsDir = File(filesDir, "models").apply { mkdirs() }
    private val _modelStates = MutableStateFlow<Map<String, BrainModelState>>(emptyMap())
    private val swapMutex = Mutex()
    val modelStates: StateFlow<Map<String, BrainModelState>> = _modelStates.asStateFlow()

    private val catalogMap: Map<String, ModelManifestEntry> = manifestEntries.associateBy { it.id }

    init {
        refreshStates()
    }

    fun refreshStates() {
        val updated = mutableMapOf<String, BrainModelState>()
        for (entry in manifestEntries) {
            val dir = File(modelsDir, entry.id)
            val file = getModelFile(entry)
            val resident = engineBridge.loadedModelId == entry.id && engineBridge.isLoaded()

            val part = File(dir, "${fileNameFromUrl(entry.url)}.part")
            if (file.isFile && file.length() > 0L &&
                (entry.sizeBytes == null || file.length() >= entry.sizeBytes)
            ) {
                val markerVerified = File(dir, MARKER_VERIFIED)
                val isVerified = readMarkerMatches(markerVerified, file, entry.sha256)
                updated[entry.id] = BrainModelState.Ready(file, isVerified, resident)
            } else if (part.isFile && part.length() > 0L) {
                val total = entry.sizeBytes
                updated[entry.id] = BrainModelState.Failed(
                    "Paused download: ${part.length() / (1024L * 1024L)} MB" +
                        (total?.let { " / ${it / (1024L * 1024L)} MB" } ?: "") +
                        " kept — tap Download to resume",
                )
            } else {
                updated[entry.id] = BrainModelState.NotDownloaded
            }
        }
        _modelStates.value = updated
    }

    /**
     * Off-main, cancellable SHA-256 + GGUF magic header check with progress reporting.
     * Reuses cached sha|size|mtime marker when unchanged unless [forceRehash] is true.
     */
    suspend fun verifyModel(
        modelId: String,
        forceRehash: Boolean = false,
        onProgress: ((Float) -> Unit)? = null,
    ): BrainModelState = withContext(Dispatchers.IO) {
        val entry = catalogMap[modelId] ?: run {
            val failed = BrainModelState.Failed("Model not found in catalog: $modelId")
            updateState(modelId, failed)
            return@withContext failed
        }
        val dir = File(modelsDir, entry.id)
        val file = getModelFile(entry)
        if (!file.isFile || file.length() <= 0L) {
            val failed = BrainModelState.Failed("Model file missing on disk")
            updateState(modelId, failed)
            return@withContext failed
        }
        if (!hasValidGgufHeader(file)) {
            File(dir, MARKER_VERIFIED).delete()
            val failed = BrainModelState.Failed("Corrupt model: invalid GGUF magic header")
            updateState(modelId, failed)
            return@withContext failed
        }
        val markerFile = File(dir, MARKER_VERIFIED)
        if (!forceRehash && readMarkerMatches(markerFile, file, entry.sha256)) {
            val resident = engineBridge.loadedModelId == modelId && engineBridge.isLoaded()
            val ready = BrainModelState.Ready(file, verified = true, isResident = resident)
            updateState(modelId, ready)
            return@withContext ready
        }

        updateState(modelId, BrainModelState.VerifyingProgress(0f))
        onProgress?.invoke(0f)
        try {
            val computed = computeSha256WithProgress(file) { frac ->
                updateState(modelId, BrainModelState.VerifyingProgress(frac))
                onProgress?.invoke(frac)
            }
            if (entry.sha256 != null) {
                val expected = entry.sha256.trim().lowercase()
                if (!computed.equals(expected, ignoreCase = true)) {
                    markerFile.delete()
                    val failed = BrainModelState.Failed("SHA-256 mismatch: expected ${expected.take(12)}…, got ${computed.take(12)}…")
                    updateState(modelId, failed)
                    return@withContext failed
                }
            }
            markerFile.writeText(formatMarker(computed, file))
            val resident = engineBridge.loadedModelId == modelId && engineBridge.isLoaded()
            val ready = BrainModelState.Ready(file, verified = entry.sha256 != null, isResident = resident)
            updateState(modelId, ready)
            ready
        } catch (ce: CancellationException) {
            refreshStates()
            throw ce
        } catch (t: Throwable) {
            val failed = BrainModelState.Failed("Verify failed: ${t.message ?: t::class.java.simpleName}")
            updateState(modelId, failed)
            failed
        }
    }

    fun getLastLoadFailureReason(modelId: String): String? {
        val bridgeState = engineBridge.state.value
        if (bridgeState is LlamaBridgeState.Error && bridgeState.modelId == modelId) {
            return bridgeState.message
        }
        val state = _modelStates.value[modelId]
        return (state as? BrainModelState.Failed)?.reason
    }

    fun getModelFile(entry: ModelManifestEntry): File {
        val dir = File(modelsDir, entry.id).apply { mkdirs() }
        val fileName = fileNameFromUrl(entry.url)
        return File(dir, fileName)
    }

    fun checkFreeSpace(requiredSizeBytes: Long?): String? {
        val safetyMargin = 500L * 1024L * 1024L // 500 MB
        val needed = (requiredSizeBytes ?: 0L) + safetyMargin
        val available = freeSpaceBytesProvider?.invoke()
            ?: runCatching { StatFs(modelsDir.absolutePath).availableBytes }.getOrDefault(10L * 1024L * 1024L * 1024L)
        return if (available < needed) {
            val shortBytes = needed - available
            val shortMb = (shortBytes / (1024L * 1024L)).coerceAtLeast(1L)
            "Insufficient storage: need at least ${shortMb} MB more space"
        } else {
            null
        }
    }

    suspend fun downloadModel(
        modelId: String,
        onProgress: ((bytesRead: Long, totalBytes: Long?) -> Unit)? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val entry = catalogMap[modelId] ?: run {
            updateState(modelId, BrainModelState.Failed("Model not found in catalog: $modelId"))
            return@withContext false
        }

        val dir0 = File(modelsDir, entry.id).apply { mkdirs() }
        val existingPart = File(dir0, "${fileNameFromUrl(entry.url)}.part")
        val alreadyBytes = if (existingPart.isFile) existingPart.length() else 0L
        val spaceErr = checkFreeSpace(
            entry.sizeBytes?.minus(alreadyBytes)?.coerceAtLeast(0L),
        )
        if (spaceErr != null) {
            updateState(modelId, BrainModelState.Failed(spaceErr))
            return@withContext false
        }

        val dir = dir0
        val fileName = fileNameFromUrl(entry.url)
        val partFile = File(dir, "$fileName.part")
        val targetFile = File(dir, fileName)

        var connection: HttpURLConnection? = null
        try {
            // Resume: a kept .part from an interrupted download continues via Range.
            val resumeFrom = if (partFile.isFile) partFile.length() else 0L
            connection = openConnectionFollowingRedirects(entry.url, resumeFrom)
            val code = connection.responseCode
            if (code !in 200..299 && code != 416) {
                updateState(modelId, BrainModelState.Failed("HTTP $code ${connection.responseMessage.orEmpty()} — progress kept, tap Download to resume".trim()))
                return@withContext false
            }
            if (code == 206 && resumeFrom > 0L) {
                val rangeStart = parseContentRangeStart(connection.getHeaderField("Content-Range"))
                if (rangeStart != null && rangeStart != resumeFrom) {
                    updateState(modelId, BrainModelState.Failed("Server resumed at wrong offset ($rangeStart != $resumeFrom) — progress kept, tap Download to retry"))
                    return@withContext false
                }
            }
            val append = code == 206 && resumeFrom > 0L
            val startBytes = if (append || code == 416) resumeFrom else 0L
            val totalBytes = parseContentRangeTotal(connection.getHeaderField("Content-Range"))
                ?: connection.contentLengthLong.takeIf { it > 0L }?.plus(if (append) startBytes else 0L)
                ?: entry.sizeBytes
            val postSpaceErr = checkFreeSpace(totalBytes?.minus(startBytes)?.coerceAtLeast(0L))
            if (postSpaceErr != null) {
                updateState(modelId, BrainModelState.Failed(postSpaceErr))
                return@withContext false
            }

            if (code != 416) {
                updateState(modelId, BrainModelState.Downloading(startBytes, totalBytes, null))
                connection.inputStream.use { input ->
                java.io.FileOutputStream(partFile, append).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var bytesRead = startBytes
                    var lastEmitted = startBytes
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        bytesRead += read
                        if (bytesRead - lastEmitted >= 65_536L || bytesRead == totalBytes) {
                            lastEmitted = bytesRead
                            val prog = totalBytes?.let { if (it > 0) bytesRead.toFloat() / it else null }
                            updateState(modelId, BrainModelState.Downloading(bytesRead, totalBytes, prog))
                            onProgress?.invoke(bytesRead, totalBytes)
                        }
                    }
                }
                }
            }

            // Truncated stream: keep .part for resume, never hash-delete progress.
            val expectedTotal = totalBytes ?: entry.sizeBytes
            if (expectedTotal != null && partFile.length() < expectedTotal) {
                updateState(modelId, BrainModelState.Failed("Download cut short at ${partFile.length() / (1024L * 1024L)} MB — progress kept, tap Download to resume"))
                return@withContext false
            }
            updateState(modelId, BrainModelState.Verifying)
            val computedHash = computeSha256(partFile)
            if (entry.sha256 != null) {
                val expected = entry.sha256.trim().lowercase()
                if (!computedHash.equals(expected, ignoreCase = true)) {
                    // Keep .part: a corrupt tail can be re-fetched; deleting
                    // would throw away gigabytes of progress. User can Delete.
                    updateState(modelId, BrainModelState.Failed("SHA-256 mismatch — file kept for inspection/resume; Delete the model to restart clean. Expected ${expected.take(12)}…, got ${computedHash.take(12)}…"))
                    return@withContext false
                }
            }

            if (targetFile.exists()) targetFile.delete()
            val renamed = partFile.renameTo(targetFile)
            if (!renamed) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            File(dir, MARKER_VERIFIED).writeText(formatMarker(computedHash, targetFile))

            updateState(modelId, BrainModelState.Ready(targetFile, verified = entry.sha256 != null, isResident = false))
            true
        } catch (ce: CancellationException) {
            // Keep the .part file so the next Download resumes instead of restarting.
            updateState(modelId, BrainModelState.Failed("Paused — progress kept, tap Download to resume"))
            throw ce
        } catch (t: Throwable) {
            val keptMb = if (partFile.isFile) partFile.length() / (1024L * 1024L) else 0L
            updateState(modelId, BrainModelState.Failed("${t.message ?: "Download failed"} — progress kept (${keptMb} MB), tap Download to resume"))
            false
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun importModelFromStream(
        modelId: String,
        inputStream: InputStream,
        displayName: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val entry = catalogMap[modelId] ?: run {
            updateState(modelId, BrainModelState.Failed("Model not found in catalog: $modelId"))
            return@withContext false
        }

        val spaceErr = checkFreeSpace(entry.sizeBytes)
        if (spaceErr != null) {
            updateState(modelId, BrainModelState.Failed(spaceErr))
            return@withContext false
        }

        val dir = File(modelsDir, entry.id).apply { mkdirs() }
        val targetName = fileNameFromUrl(entry.url)
        val partFile = File(dir, "$targetName.part")
        val targetFile = File(dir, targetName)

        try {
            if (partFile.exists()) partFile.delete()

            updateState(modelId, BrainModelState.Downloading(0L, entry.sizeBytes, null))
            inputStream.use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var bytesRead = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        bytesRead += read
                    }
                }
            }

            updateState(modelId, BrainModelState.Verifying)
            val computedHash = computeSha256(partFile)
            if (entry.sha256 != null) {
                val expected = entry.sha256.trim().lowercase()
                if (!computedHash.equals(expected, ignoreCase = true)) {
                    partFile.delete()
                    updateState(modelId, BrainModelState.Failed("Import failed: SHA-256 mismatch with catalog"))
                    return@withContext false
                }
            }

            if (targetFile.exists()) targetFile.delete()
            val renamed = partFile.renameTo(targetFile)
            if (!renamed) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            File(dir, MARKER_VERIFIED).writeText(formatMarker(computedHash, targetFile))

            updateState(modelId, BrainModelState.Ready(targetFile, verified = entry.sha256 != null, isResident = false))
            true
        } catch (ce: CancellationException) {
            partFile.delete()
            updateState(modelId, BrainModelState.NotDownloaded)
            throw ce
        } catch (t: Throwable) {
            partFile.delete()
            updateState(modelId, BrainModelState.Failed(t.message ?: "Import failed"))
            false
        }
    }

    fun deleteModel(modelId: String, confirmed: Boolean): Boolean {
        if (!confirmed) return false
        val entry = catalogMap[modelId] ?: return false
        val dir = File(modelsDir, entry.id)
        if (engineBridge.loadedModelId == modelId) {
            engineBridge.unloadModel()
        }
        dir.deleteRecursively()
        updateState(modelId, BrainModelState.NotDownloaded)
        return true
    }

    suspend fun loadModel(modelId: String): Boolean {
        val entry = catalogMap[modelId] ?: run {
            updateState(modelId, BrainModelState.Failed("Model not found in catalog: $modelId"))
            return false
        }
        val file = getModelFile(entry)
        if (!file.isFile || file.length() <= 0L) {
            updateState(modelId, BrainModelState.Failed("Model file not found on disk"))
            return false
        }
        if (entry.sizeBytes != null && file.length() < entry.sizeBytes) {
            updateState(
                modelId,
                BrainModelState.Failed("Model file truncated (${file.length() / (1024 * 1024)} MB < ${entry.sizeBytes / (1024 * 1024)} MB) — re-download"),
            )
            return false
        }
        val loaded = engineBridge.loadModel(modelId, file)
        if (loaded) {
            refreshStates()
        } else {
            val err = (engineBridge.state.value as? LlamaBridgeState.Error)?.message
                ?: "Native model engine failed to load $modelId"
            updateState(modelId, BrainModelState.Failed(err))
        }
        return loaded
    }

    fun unloadModel() {
        engineBridge.unloadModel()
        refreshStates()
    }

    suspend fun swapToModel(
        targetModelId: String,
        onCaption: ((String) -> Unit)? = null,
    ): Boolean = swapMutex.withLock { swapToModelLocked(targetModelId, onCaption) }

    private suspend fun swapToModelLocked(
        targetModelId: String,
        onCaption: ((String) -> Unit)? = null,
    ): Boolean {
        if (engineBridge.loadedModelId == targetModelId && engineBridge.isLoaded()) {
            return true
        }
        onCaption?.invoke("মডেল পরিবর্তন করা হচ্ছে...")
        engineBridge.unloadModel()
        refreshStates()
        val success = loadModel(targetModelId)
        if (success) {
            onCaption?.invoke("মডেল প্রস্তুত।")
        } else {
            val err = getLastLoadFailureReason(targetModelId) ?: "Unknown load error"
            onCaption?.invoke("মডেল লোড ব্যর্থ: $err")
        }
        return success
    }

    private fun updateState(modelId: String, state: BrainModelState) {
        val current = _modelStates.value.toMutableMap()
        current[modelId] = state
        _modelStates.value = current
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun computeSha256WithProgress(file: File, onProgress: (Float) -> Unit): String {
        val total = file.length().coerceAtLeast(1L)
        val digest = MessageDigest.getInstance("SHA-256")
        var readTotal = 0L
        var lastPct = -1
        file.inputStream().use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
                readTotal += read
                val pct = ((readTotal * 100L) / total).toInt().coerceIn(0, 100)
                if (pct != lastPct) {
                    lastPct = pct
                    onProgress(pct / 100f)
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun hasValidGgufHeader(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        val header = ByteArray(4)
        val read = runCatching { file.inputStream().use { it.read(header) } }.getOrDefault(0)
        return read == 4 &&
            header[0] == 'G'.code.toByte() &&
            header[1] == 'G'.code.toByte() &&
            header[2] == 'U'.code.toByte() &&
            header[3] == 'F'.code.toByte()
    }

    private fun formatMarker(sha256: String, file: File): String =
        "${sha256.trim().lowercase()}|${file.length()}|${file.lastModified()}"

    private fun readMarkerMatches(markerFile: File, file: File, expectedSha256: String?): Boolean {
        if (!markerFile.isFile) return false
        val raw = runCatching { markerFile.readText().trim() }.getOrDefault("")
        if (raw.isEmpty()) return false
        val parts = raw.split('|')
        val sha = parts[0].trim().lowercase()
        if (sha.isEmpty()) return false
        if (expectedSha256 != null && !sha.equals(expectedSha256.trim(), ignoreCase = true)) {
            return false
        }
        val size = parts.getOrNull(1)?.toLongOrNull()
        val mtime = parts.getOrNull(2)?.toLongOrNull()
        if (size != null && mtime != null) {
            return size == file.length() && mtime == file.lastModified()
        }
        return true // legacy plain-sha marker
    }

    private fun fileNameFromUrl(url: String): String {
        val path = URI(url).path.orEmpty()
        return path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: "model.gguf"
    }

    fun partBytes(modelId: String): Long {
        val entry = catalogMap[modelId] ?: return 0L
        val part = File(File(modelsDir, entry.id), "${fileNameFromUrl(entry.url)}.part")
        return if (part.isFile) part.length() else 0L
    }

    private fun parseContentRangeStart(header: String?): Long? {
        // "bytes 100-199/1234"
        val range = header?.substringAfter("bytes", "")?.trim()?.substringBefore('-')?.trim()
        return range?.toLongOrNull()
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        val total = header?.substringAfterLast('/')?.trim() ?: return null
        return total.toLongOrNull()?.takeIf { it > 0L }
    }

    private fun openConnectionFollowingRedirects(url: String, resumeFrom: Long = 0L): HttpURLConnection {
        var current = url
        repeat(6) {
            val conn = (URI(current).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "JarvisCompanion-Android")
                if (resumeFrom > 0L) setRequestProperty("Range", "bytes=$resumeFrom-")
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) error("Redirect missing location")
                current = URI(current).resolve(loc).toString()
            } else {
                return conn
            }
        }
        error("Too many redirects")
    }

    companion object {
        const val MARKER_VERIFIED = ".ready_verified"
    }
}
