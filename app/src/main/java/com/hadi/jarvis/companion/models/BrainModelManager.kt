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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

sealed class BrainModelState {
    data object NotDownloaded : BrainModelState()
    data class Downloading(val bytesRead: Long, val totalBytes: Long?, val progress: Float?) : BrainModelState()
    data object Verifying : BrainModelState()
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

            if (file.isFile && file.length() > 0L) {
                val markerVerified = File(dir, MARKER_VERIFIED)
                val isVerified = markerVerified.isFile || (entry.sha256 != null && verifySha256(file, entry.sha256))
                updated[entry.id] = BrainModelState.Ready(file, isVerified, resident)
            } else {
                updated[entry.id] = BrainModelState.NotDownloaded
            }
        }
        _modelStates.value = updated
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

        val spaceErr = checkFreeSpace(entry.sizeBytes)
        if (spaceErr != null) {
            updateState(modelId, BrainModelState.Failed(spaceErr))
            return@withContext false
        }

        val dir = File(modelsDir, entry.id).apply { mkdirs() }
        val fileName = fileNameFromUrl(entry.url)
        val partFile = File(dir, "$fileName.part")
        val targetFile = File(dir, fileName)

        var connection: HttpURLConnection? = null
        try {
            if (partFile.exists()) partFile.delete()

            connection = openConnectionFollowingRedirects(entry.url)
            val code = connection.responseCode
            if (code !in 200..299) {
                updateState(modelId, BrainModelState.Failed("HTTP $code ${connection.responseMessage.orEmpty()}".trim()))
                return@withContext false
            }

            val totalBytes = connection.contentLengthLong.takeIf { it > 0L } ?: entry.sizeBytes
            val postSpaceErr = checkFreeSpace(totalBytes)
            if (postSpaceErr != null) {
                updateState(modelId, BrainModelState.Failed(postSpaceErr))
                return@withContext false
            }

            updateState(modelId, BrainModelState.Downloading(0L, totalBytes, 0f))
            connection.inputStream.use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var bytesRead = 0L
                    var lastEmitted = 0L
                    while (true) {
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

            updateState(modelId, BrainModelState.Verifying)
            val computedHash = computeSha256(partFile)
            if (entry.sha256 != null) {
                val expected = entry.sha256.trim().lowercase()
                if (!computedHash.equals(expected, ignoreCase = true)) {
                    partFile.delete()
                    updateState(modelId, BrainModelState.Failed("SHA-256 mismatch: expected $expected, got $computedHash"))
                    return@withContext false
                }
            }

            if (targetFile.exists()) targetFile.delete()
            val renamed = partFile.renameTo(targetFile)
            if (!renamed) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            File(dir, MARKER_VERIFIED).writeText(computedHash)

            updateState(modelId, BrainModelState.Ready(targetFile, verified = true, isResident = false))
            true
        } catch (ce: CancellationException) {
            partFile.delete()
            updateState(modelId, BrainModelState.NotDownloaded)
            throw ce
        } catch (t: Throwable) {
            partFile.delete()
            updateState(modelId, BrainModelState.Failed(t.message ?: "Download failed"))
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
            File(dir, MARKER_VERIFIED).writeText(computedHash)

            updateState(modelId, BrainModelState.Ready(targetFile, verified = true, isResident = false))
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
        val entry = catalogMap[modelId] ?: return false
        val file = getModelFile(entry)
        if (!file.isFile) {
            updateState(modelId, BrainModelState.Failed("Model file not found"))
            return false
        }
        val loaded = engineBridge.loadModel(modelId, file)
        refreshStates()
        return loaded
    }

    fun unloadModel() {
        engineBridge.unloadModel()
        refreshStates()
    }

    suspend fun swapToModel(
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
            onCaption?.invoke("মডেল লোড ব্যর্থ হয়েছে।")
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
            val buf = ByteArray(8 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun verifySha256(file: File, expected: String): Boolean {
        return computeSha256(file).equals(expected.trim(), ignoreCase = true)
    }

    private fun fileNameFromUrl(url: String): String {
        val path = URI(url).path.orEmpty()
        return path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: "model.gguf"
    }

    private fun openConnectionFollowingRedirects(url: String): HttpURLConnection {
        var current = url
        repeat(6) {
            val conn = (URI(current).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "JarvisCompanion-Android")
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
