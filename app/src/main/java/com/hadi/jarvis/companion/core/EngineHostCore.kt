package com.hadi.jarvis.companion.core

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

enum class EngineId(val displayName: String) {
    KWS("Wake Word (KWS)"),
    VAD("Voice Detection (VAD)"),
    STT("Bangla STT"),
    TTS("Bangla Voice (TTS)"),
    SLM("SLM Router"),
    LLM("Local LLM"),
    AUDIO_TEST("Audio Test Tone"),
}

enum class EngineRunState {
    IDLE,
    LOADING,
    LOADED,
    RUNNING,
    QUARANTINED,
    FAILED,
}

sealed class EngineOpResult<out T> {
    data class Success<out T>(val value: T) : EngineOpResult<T>()
    data class Failed(val reason: String) : EngineOpResult<Nothing>()
    data class Refused(val reason: String) : EngineOpResult<Nothing>()

    val isSuccess: Boolean get() = this is Success
    fun errorOrNull(): String? = when (this) {
        is Success -> null
        is Failed -> reason
        is Refused -> reason
    }
}

data class EngineErrorRecord(
    val engineId: EngineId,
    val action: String,
    val modelId: String?,
    val reason: String,
    val timestampMs: Long,
)

data class CrashBreadcrumb(
    val engineId: EngineId,
    val action: String,
    val modelId: String?,
    val startedAtEpochMs: Long,
) {
    fun serialize(): String = listOf(
        engineId.name,
        action.replace('\n', ' ').replace('|', '/'),
        (modelId ?: "").replace('\n', ' ').replace('|', '/'),
        startedAtEpochMs.toString(),
    ).joinToString("|")

    companion object {
        fun deserialize(raw: String?): CrashBreadcrumb? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split("|", limit = 4)
            if (parts.size < 4) return null
            val engine = runCatching { EngineId.valueOf(parts[0]) }.getOrNull() ?: return null
            val started = parts[3].toLongOrNull() ?: return null
            return CrashBreadcrumb(
                engineId = engine,
                action = parts[1],
                modelId = parts[2].ifBlank { null },
                startedAtEpochMs = started,
            )
        }
    }
}

data class QuarantineEntry(
    val engineId: EngineId,
    val modelId: String?,
    val reason: String,
    val crashedAtEpochMs: Long,
)

interface CrashBreadcrumbStore {
    fun persistBefore(breadcrumb: CrashBreadcrumb)
    fun clearAfter()
    fun peek(): CrashBreadcrumb?
    fun consumeStaleOnStartup(): CrashBreadcrumb?
    fun saveQuarantine(entries: List<QuarantineEntry>)
    fun loadQuarantine(): List<QuarantineEntry>
}

class InMemoryCrashBreadcrumbStore(
    initialStale: CrashBreadcrumb? = null,
) : CrashBreadcrumbStore {
    @Volatile private var current: CrashBreadcrumb? = initialStale
    @Volatile private var quarantined: List<QuarantineEntry> = emptyList()

    override fun persistBefore(breadcrumb: CrashBreadcrumb) {
        current = breadcrumb
    }

    override fun clearAfter() {
        current = null
    }

    override fun peek(): CrashBreadcrumb? = current

    override fun consumeStaleOnStartup(): CrashBreadcrumb? {
        val stale = current
        current = null
        return stale
    }

    override fun saveQuarantine(entries: List<QuarantineEntry>) {
        quarantined = entries.toList()
    }

    override fun loadQuarantine(): List<QuarantineEntry> = quarantined.toList()
}

class FileCrashBreadcrumbStore(
    private val breadcrumbFile: File,
    private val quarantineFile: File,
) : CrashBreadcrumbStore {
    private val lock = Any()

    override fun persistBefore(breadcrumb: CrashBreadcrumb) = synchronized(lock) {
        runCatching {
            breadcrumbFile.parentFile?.mkdirs()
            breadcrumbFile.writeText(breadcrumb.serialize(), Charsets.UTF_8)
        }
        Unit
    }

    override fun clearAfter() = synchronized(lock) {
        runCatching {
            if (breadcrumbFile.exists()) breadcrumbFile.delete()
        }
        Unit
    }

    override fun peek(): CrashBreadcrumb? = synchronized(lock) {
        if (!breadcrumbFile.isFile) return null
        return runCatching { CrashBreadcrumb.deserialize(breadcrumbFile.readText(Charsets.UTF_8)) }.getOrNull()
    }

    override fun consumeStaleOnStartup(): CrashBreadcrumb? = synchronized(lock) {
        val stale = if (breadcrumbFile.isFile) {
            runCatching { CrashBreadcrumb.deserialize(breadcrumbFile.readText(Charsets.UTF_8)) }.getOrNull()
        } else {
            null
        }
        runCatching {
            if (breadcrumbFile.exists()) breadcrumbFile.delete()
        }
        stale
    }

    override fun saveQuarantine(entries: List<QuarantineEntry>) = synchronized(lock) {
        runCatching {
            quarantineFile.parentFile?.mkdirs()
            if (entries.isEmpty()) {
                if (quarantineFile.exists()) quarantineFile.delete()
            } else {
                val encoded = entries.joinToString("\n") { e ->
                    listOf(
                        e.engineId.name,
                        (e.modelId ?: "").replace('|', '/').replace('\n', ' '),
                        e.crashedAtEpochMs.toString(),
                        e.reason.replace('|', '/').replace('\n', ' '),
                    ).joinToString("|")
                }
                quarantineFile.writeText(encoded, Charsets.UTF_8)
            }
        }
        Unit
    }

    override fun loadQuarantine(): List<QuarantineEntry> = synchronized(lock) {
        if (!quarantineFile.isFile) return emptyList()
        runCatching {
            quarantineFile.readLines(Charsets.UTF_8).mapNotNull { line ->
                val parts = line.split("|", limit = 4)
                if (parts.size < 4) return@mapNotNull null
                val engine = runCatching { EngineId.valueOf(parts[0]) }.getOrNull() ?: return@mapNotNull null
                val ts = parts[2].toLongOrNull() ?: return@mapNotNull null
                QuarantineEntry(
                    engineId = engine,
                    modelId = parts[1].ifBlank { null },
                    crashedAtEpochMs = ts,
                    reason = parts[3],
                )
            }
        }.getOrDefault(emptyList())
    }
}

sealed class MemoryGuardDecision {
    data object Allow : MemoryGuardDecision()
    data class Refuse(
        val reasonEn: String,
        val reasonBn: String,
        val suggestedEvictions: List<EngineId>,
        val requiredBytes: Long,
        val availableBytes: Long,
    ) : MemoryGuardDecision()
}

data class ResidentEngineUsage(
    val engineId: EngineId,
    val estimatedBytes: Long,
    val lastUsedEpochMs: Long,
    val isBusy: Boolean,
)

object MemoryGuardPolicy {
    const val MB: Long = 1024L * 1024L
    const val SAFETY_RESERVE_BYTES: Long = 512L * MB
    const val LLAMA_KV_CACHE_2048_BYTES: Long = 512L * MB
    const val LLAMA_OVERHEAD_BYTES: Long = 256L * MB
    const val SHERPA_KWS_EST_BYTES: Long = 96L * MB
    const val SHERPA_VAD_EST_BYTES: Long = 48L * MB
    const val SHERPA_STT_EST_BYTES: Long = 220L * MB
    const val SHERPA_TTS_EST_BYTES: Long = 240L * MB

    fun estimateLlamaWorkingSetBytes(modelFileBytes: Long): Long {
        val modelWorking = (modelFileBytes.coerceAtLeast(0L) * 4L) / 5L
        return modelWorking + LLAMA_KV_CACHE_2048_BYTES + LLAMA_OVERHEAD_BYTES
    }

    fun evaluate(
        targetEngine: EngineId,
        targetRequiredBytes: Long,
        availableRamBytes: Long,
        resident: List<ResidentEngineUsage>,
    ): MemoryGuardDecision {
        val neededTotal = targetRequiredBytes + SAFETY_RESERVE_BYTES
        if (availableRamBytes >= neededTotal) {
            return MemoryGuardDecision.Allow
        }

        val candidates = resident
            .filter { it.engineId != targetEngine && !it.isBusy }
            .sortedBy { it.lastUsedEpochMs }

        var reclaimable = 0L
        val toEvict = mutableListOf<EngineId>()
        for (item in candidates) {
            toEvict += item.engineId
            reclaimable += item.estimatedBytes
            if (availableRamBytes + reclaimable >= neededTotal) break
        }

        val availMb = availableRamBytes / MB
        val reqMb = neededTotal / MB
        val reasonEn = "Low RAM for ${targetEngine.displayName} (${availMb} MB free, need ~${reqMb} MB incl. reserve). " +
            if (toEvict.isNotEmpty()) {
                "Close idle engines (${toEvict.joinToString { it.name }}) or other apps, or use a smaller model / online."
            } else {
                "Close other apps, use a smaller model, or add an online key."
            }
        val reasonBn = "পর্যাপ্ত ফাঁকা RAM নেই (${availMb} MB ফাঁকা, প্রয়োজন প্রায় ${reqMb} MB)। " +
            "অন্য অ্যাপ বন্ধ করুন, ছোট মডেল ব্যবহার করুন, অথবা অনলাইন কী যোগ করুন।"

        return MemoryGuardDecision.Refuse(
            reasonEn = reasonEn,
            reasonBn = reasonBn,
            suggestedEvictions = toEvict,
            requiredBytes = neededTotal,
            availableBytes = availableRamBytes,
        )
    }

    fun selectEvictionsForHeadroom(
        targetEngine: EngineId,
        targetRequiredBytes: Long,
        availableRamBytes: Long,
        resident: List<ResidentEngineUsage>,
    ): List<EngineId> {
        val neededTotal = targetRequiredBytes + SAFETY_RESERVE_BYTES
        if (availableRamBytes >= neededTotal) return emptyList()
        val shortfall = neededTotal - availableRamBytes
        var freed = 0L
        val evict = mutableListOf<EngineId>()
        for (item in resident.filter { it.engineId != targetEngine && !it.isBusy }.sortedBy { it.lastUsedEpochMs }) {
            evict += item.engineId
            freed += item.estimatedBytes
            if (freed >= shortfall) break
        }
        return evict
    }
}

sealed class CompletenessResult {
    data class Complete(val files: List<File>) : CompletenessResult()
    data class Incomplete(val missing: List<String>, val reason: String) : CompletenessResult()

    val isComplete: Boolean get() = this is Complete
}

object ModelFileCompleteness {

    private val IGNORED_FILES = setOf(
        ".ready_verified",
        ".ready_unverified",
        ".source_url",
        ".archive_sha256",
        "jarvis_keywords.txt",
    )

    fun check(dir: File, kind: String, expectedMinBytes: Long? = null): CompletenessResult {
        if (!dir.isDirectory) {
            return CompletenessResult.Incomplete(
                missing = listOf("directory"),
                reason = "Model folder is missing — download again.",
            )
        }

        val allFiles = dir.walkTopDown()
            .maxDepth(4)
            .filter { it.isFile && it.name !in IGNORED_FILES && !it.name.endsWith(".part") }
            .toList()

        if (allFiles.isEmpty()) {
            return CompletenessResult.Incomplete(
                missing = listOf("payload"),
                reason = "Model folder is empty — download again.",
            )
        }

        // Check for leftover archive files without proper extracted payload
        val leftoverArchive = allFiles.firstOrNull {
            it.name.endsWith(".tar.bz2", ignoreCase = true) ||
                it.name.endsWith(".tbz2", ignoreCase = true)
        }

        val result = when (kind) {
            "stt" -> checkTransducer(allFiles, requireKeywords = false, label = "Bangla STT")
            "kws" -> checkTransducer(allFiles, requireKeywords = false, label = "Wake Word (KWS)")
            "vad" -> checkVad(allFiles)
            "tts" -> checkPiperTts(allFiles)
            "tts-data" -> checkEspeakData(dir, allFiles)
            "slm-router", "local-llm" -> checkGguf(allFiles, expectedMinBytes)
            else -> CompletenessResult.Complete(allFiles)
        }

        if (result is CompletenessResult.Incomplete && leftoverArchive != null) {
            return CompletenessResult.Incomplete(
                missing = result.missing,
                reason = "Archive (${leftoverArchive.name}) not extracted completely — free space and tap Verify or re-download.",
            )
        }
        return result
    }

    private fun checkTransducer(
        files: List<File>,
        requireKeywords: Boolean,
        label: String,
    ): CompletenessResult {
        val missing = mutableListOf<String>()
        val encoder = findPreferredOnnx(files, "encoder")
        val decoder = findPreferredOnnx(files, "decoder")
        val joiner = findPreferredOnnx(files, "joiner")
        val tokens = files.firstOrNull { it.name == "tokens.txt" && it.length() > 0L }
        val keywords = files.firstOrNull { it.name == "keywords.txt" && it.length() > 0L }

        if (encoder == null) missing += "encoder*.onnx"
        if (decoder == null) missing += "decoder*.onnx"
        if (joiner == null) missing += "joiner*.onnx"
        if (tokens == null) missing += "tokens.txt"
        if (requireKeywords && keywords == null) missing += "keywords.txt"

        if (missing.isNotEmpty()) {
            return CompletenessResult.Incomplete(
                missing = missing,
                reason = "$label files incomplete (missing: ${missing.joinToString()}) — re-download.",
            )
        }
        return CompletenessResult.Complete(listOfNotNull(encoder, decoder, joiner, tokens, keywords))
    }

    private fun checkVad(files: List<File>): CompletenessResult {
        val onnx = files.firstOrNull { it.name.endsWith(".onnx", ignoreCase = true) && it.length() > 0L }
            ?: return CompletenessResult.Incomplete(
                missing = listOf("silero_vad.onnx"),
                reason = "VAD model file missing or empty — re-download.",
            )
        return CompletenessResult.Complete(listOf(onnx))
    }

    private fun checkPiperTts(files: List<File>): CompletenessResult {
        val missing = mutableListOf<String>()
        val onnx = files.firstOrNull { it.name.endsWith(".onnx", ignoreCase = true) && it.length() > 0L }
        val tokens = files.firstOrNull { it.name == "tokens.txt" && it.length() > 0L }
        val configJson = files.firstOrNull { it.name.endsWith(".onnx.json", ignoreCase = true) && it.length() > 0L }

        if (onnx == null) missing += "model.onnx"
        if (tokens == null && configJson == null) missing += "tokens.txt or .onnx.json"

        if (missing.isNotEmpty()) {
            return CompletenessResult.Incomplete(
                missing = missing,
                reason = "Piper TTS files incomplete (missing: ${missing.joinToString()}) — tap Verify while online or re-download.",
            )
        }
        return CompletenessResult.Complete(listOfNotNull(onnx, tokens, configJson))
    }

    private fun checkEspeakData(root: File, files: List<File>): CompletenessResult {
        val dataDir = if (File(root, "phontab").let { it.isFile && it.length() > 0L }) {
            root
        } else {
            root.walkTopDown().maxDepth(3).firstOrNull { dir ->
                dir.isDirectory && File(dir, "phontab").let { it.isFile && it.length() > 0L }
            }
        }
        if (dataDir == null) {
            return CompletenessResult.Incomplete(
                missing = listOf("phontab"),
                reason = "eSpeak data incomplete (missing non-empty phontab) — re-download.",
            )
        }
        val hasPhondata = File(dataDir, "phondata").let { it.isFile && it.length() > 0L }
        val hasLangOrVoices = File(dataDir, "lang").isDirectory || File(dataDir, "voices").isDirectory
        val missing = mutableListOf<String>()
        if (!hasPhondata) missing += "phondata"
        if (!hasLangOrVoices) missing += "lang/ or voices/"
        if (missing.isNotEmpty()) {
            return CompletenessResult.Incomplete(
                missing = missing,
                reason = "eSpeak data incomplete (missing: ${missing.joinToString()}) — re-download.",
            )
        }
        return CompletenessResult.Complete(files.filter { it.length() > 0L })
    }

    private fun checkGguf(files: List<File>, expectedMinBytes: Long?): CompletenessResult {
        val gguf = files.firstOrNull { it.name.endsWith(".gguf", ignoreCase = true) && it.length() > 0L }
            ?: return CompletenessResult.Incomplete(
                missing = listOf("*.gguf"),
                reason = "GGUF model file missing or empty — re-download.",
            )
        if (!hasGgufMagic(gguf)) {
            return CompletenessResult.Incomplete(
                missing = listOf("GGUF magic header"),
                reason = "Corrupt GGUF file (bad header magic) — re-download.",
            )
        }
        if (expectedMinBytes != null && gguf.length() < expectedMinBytes) {
            return CompletenessResult.Incomplete(
                missing = listOf("truncated file (${gguf.length()} < $expectedMinBytes B)"),
                reason = "GGUF file truncated (${gguf.length() / (1024 * 1024)} MB < ${expectedMinBytes / (1024 * 1024)} MB) — re-download.",
            )
        }
        return CompletenessResult.Complete(listOf(gguf))
    }

    fun hasGgufMagic(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(4)
                if (raf.read(header) < 4) return false
                header[0] == 'G'.code.toByte() &&
                    header[1] == 'G'.code.toByte() &&
                    header[2] == 'U'.code.toByte() &&
                    header[3] == 'F'.code.toByte()
            }
        }.getOrDefault(false)
    }

    private fun findPreferredOnnx(files: List<File>, prefix: String): File? {
        val candidates = files.filter {
            it.isFile &&
                it.length() > 0L &&
                it.name.startsWith(prefix, ignoreCase = true) &&
                it.name.endsWith(".onnx", ignoreCase = true)
        }
        return candidates.firstOrNull { it.name.contains("int8", ignoreCase = true) }
            ?: candidates.firstOrNull()
    }
}

data class PcmAudioStats(
    val sampleCount: Int,
    val sampleRateHz: Int,
    val peak: Float,
    val rms: Float,
    val clippedCount: Int,
) {
    val isNearSilence: Boolean get() = sampleCount == 0 || peak < PcmPlaybackMath.SILENCE_PEAK_THRESHOLD
    val durationMs: Long get() = if (sampleRateHz > 0) (sampleCount * 1000L) / sampleRateHz else 0L
}

object PcmPlaybackMath {
    const val SILENCE_PEAK_THRESHOLD: Float = 0.001f
    const val ORB_ATTACK_ALPHA: Float = 0.55f
    const val ORB_RELEASE_ALPHA: Float = 0.14f

    fun computeStats(samples: FloatArray, sampleRateHz: Int): PcmAudioStats {
        if (samples.isEmpty()) {
            return PcmAudioStats(0, sampleRateHz, 0f, 0f, 0)
        }
        var peak = 0f
        var sumSq = 0.0
        var clipped = 0
        for (raw in samples) {
            val s = if (raw.isFinite()) raw else 0f
            val a = abs(s)
            if (a > peak) peak = a
            if (a >= 1.0f) clipped++
            val clamped = s.coerceIn(-1.0f, 1.0f)
            sumSq += clamped.toDouble() * clamped.toDouble()
        }
        val rms = sqrt(sumSq / samples.size.toDouble()).toFloat()
        return PcmAudioStats(
            sampleCount = samples.size,
            sampleRateHz = sampleRateHz,
            peak = peak.coerceAtMost(10f),
            rms = rms,
            clippedCount = clipped,
        )
    }

    fun floatToPcm16(samples: FloatArray, gain: Float = 1.0f): ShortArray {
        val out = ShortArray(samples.size)
        val safeGain = if (gain.isFinite() && gain > 0f) gain else 1.0f
        for (i in samples.indices) {
            val raw = samples[i]
            val clean = if (raw.isFinite()) (raw * safeGain).coerceIn(-1.0f, 1.0f) else 0f
            out[i] = (clean * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    fun computeStatsPcm16(samples: ShortArray, sampleRateHz: Int): PcmAudioStats {
        if (samples.isEmpty()) {
            return PcmAudioStats(0, sampleRateHz, 0f, 0f, 0)
        }
        var peak = 0f
        var sumSq = 0.0
        var clipped = 0
        for (s in samples) {
            val norm = s.toFloat() / Short.MAX_VALUE.toFloat()
            val a = abs(norm)
            if (a > peak) peak = a
            if (s == Short.MAX_VALUE || s == Short.MIN_VALUE) clipped++
            sumSq += norm.toDouble() * norm.toDouble()
        }
        return PcmAudioStats(
            sampleCount = samples.size,
            sampleRateHz = sampleRateHz,
            peak = peak,
            rms = sqrt(sumSq / samples.size.toDouble()).toFloat(),
            clippedCount = clipped,
        )
    }

    fun generateSineTone(
        freqHz: Float = 440f,
        durationMs: Int = 600,
        sampleRateHz: Int = 22_050,
        amplitude: Float = 0.35f,
    ): ShortArray {
        val safeSamples = ((sampleRateHz.toLong() * durationMs.coerceIn(50, 3000)) / 1000L).toInt()
        val fadeSamples = (sampleRateHz / 50).coerceAtMost(safeSamples / 4).coerceAtLeast(1)
        val out = ShortArray(safeSamples)
        val amp = amplitude.coerceIn(0.05f, 0.9f)
        for (i in 0 until safeSamples) {
            val env = when {
                i < fadeSamples -> i.toFloat() / fadeSamples.toFloat()
                i >= safeSamples - fadeSamples -> (safeSamples - 1 - i).toFloat() / fadeSamples.toFloat()
                else -> 1.0f
            }
            val wave = sin(2.0 * PI * freqHz * i / sampleRateHz.toDouble()).toFloat()
            out[i] = (wave * amp * env * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    fun generateTestSpeechPulse(
        durationMs: Int = 800,
        sampleRateHz: Int = 16_000,
    ): FloatArray {
        val count = ((sampleRateHz.toLong() * durationMs.coerceIn(200, 3000)) / 1000L).toInt()
        val out = FloatArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRateHz.toDouble()
            val env = if (i < count / 10) i / (count / 10f) else if (i > count * 9 / 10) (count - i) / (count / 10f) else 1f
            out[i] = (0.18 * sin(2.0 * PI * 220.0 * t) + 0.08 * sin(2.0 * PI * 440.0 * t)).toFloat() * env
        }
        return out
    }

    fun attackReleaseEnvelope(current: Float, target: Float): Float {
        val t = target.coerceIn(0f, 1f)
        val c = current.coerceIn(0f, 1f)
        val alpha = if (t > c) ORB_ATTACK_ALPHA else ORB_RELEASE_ALPHA
        return (c + (t - c) * alpha).coerceIn(0f, 1f)
    }

    fun computeChunkLevel(samples: ShortArray, offset: Int, length: Int): Float {
        if (length <= 0 || offset >= samples.size) return 0f
        val end = (offset + length).coerceAtMost(samples.size)
        var sumSq = 0.0
        val count = end - offset
        for (i in offset until end) {
            val n = samples[i].toDouble() / Short.MAX_VALUE.toDouble()
            sumSq += n * n
        }
        val rms = sqrt(sumSq / count.toDouble()).toFloat()
        return (rms * 3.2f).coerceIn(0f, 1f)
    }
}

data class AudioRouteInfo(
    val mediaVolume: Int = -1,
    val mediaMaxVolume: Int = -1,
    val ringerMode: String = "Unknown",
    val outputDeviceSummary: String = "Unknown",
) {
    val isMuted: Boolean get() = mediaVolume == 0
    fun formatLine(): String {
        val vol = if (mediaVolume >= 0 && mediaMaxVolume > 0) "$mediaVolume/$mediaMaxVolume" else "n/a"
        val muteNote = if (isMuted) " (MUTED)" else ""
        return "Route: $outputDeviceSummary · Media vol: $vol$muteNote · Ringer: $ringerMode"
    }
}

data class EngineRowDiagnosticUi(
    val engineId: EngineId,
    val stateLabel: String,
    val activeModelId: String?,
    val isResident: Boolean,
    val isQuarantined: Boolean,
    val detail: String,
)

data class EngineDiagnosticSnapshot(
    val engineRows: List<EngineRowDiagnosticUi> = emptyList(),
    val micOwner: String = "NONE",
    val residentSummary: String = "None loaded",
    val freeRamMb: Long = 0L,
    val totalRamMb: Long = 0L,
    val processPssMb: Long = 0L,
    val lastBreadcrumb: String = "None (clean)",
    val lastError: EngineErrorRecord? = null,
    val quarantined: List<QuarantineEntry> = emptyList(),
    val audioRoute: AudioRouteInfo = AudioRouteInfo(),
    val safeModeNoticeDismissed: Boolean = false,
)

class GlobalEngineLock(
    private val defaultTimeoutMs: Long = 15_000L,
) {
    private val mutex = Mutex()

    @Volatile
    var currentOwner: String? = null
        private set

    fun isLocked(): Boolean = mutex.isLocked

    suspend fun <T> withLockTimeout(
        owner: String,
        timeoutMs: Long = defaultTimeoutMs,
        block: suspend () -> EngineOpResult<T>,
    ): EngineOpResult<T> {
        val acquired = withTimeoutOrNull(timeoutMs) {
            mutex.lock()
            true
        } ?: false
        if (!acquired) {
            val holder = currentOwner ?: "another engine task"
            return EngineOpResult.Refused(
                "Engine busy ($holder) — timed out after ${timeoutMs / 1000L}s. Wait a moment and retry.",
            )
        }
        currentOwner = owner
        return try {
            block()
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            EngineOpResult.Failed(t.message ?: t::class.java.simpleName)
        } finally {
            currentOwner = null
            mutex.unlock()
        }
    }
}
