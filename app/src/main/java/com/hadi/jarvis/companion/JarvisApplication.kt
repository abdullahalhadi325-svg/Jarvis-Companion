package com.hadi.jarvis.companion

import android.app.Application
import android.net.Uri
import com.hadi.jarvis.companion.diagnostics.MeasurementLog
import com.hadi.jarvis.companion.models.ModelManifestEntry
import com.hadi.jarvis.companion.models.ModelManifestLoader
import com.hadi.jarvis.companion.speech.KwsEngineEvent
import com.hadi.jarvis.companion.speech.ModelAcquisitionResult
import com.hadi.jarvis.companion.speech.ModelStorageManager
import com.hadi.jarvis.companion.speech.ModelStoragePhase
import com.hadi.jarvis.companion.speech.PersistedModelState
import com.hadi.jarvis.companion.speech.SherpaSpeechEngine
import com.hadi.jarvis.companion.speech.SpeechSpikeEngine
import com.hadi.jarvis.companion.speech.TtsEngineEvent
import com.hadi.jarvis.companion.speech.VadSttEngineEvent
import com.hadi.jarvis.companion.ui.SpeechSpikeHost
import com.hadi.jarvis.companion.ui.SpeechSpikeHostProvider
import com.hadi.jarvis.companion.ui.SpeechSpikeUiState
import com.hadi.jarvis.companion.ui.SpikeModelEntryUi
import com.hadi.jarvis.companion.ui.SpikeModelStatus
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class JarvisApplication : Application(), SpeechSpikeHostProvider {

    override lateinit var speechSpikeHost: SpeechSpikeHost
        private set

    override fun onCreate() {
        super.onCreate()
        val measurementLog = MeasurementLog()
        val storageManager = ModelStorageManager(
            filesDir = filesDir,
            contentResolver = contentResolver,
        )
        val speechEngine: SpeechSpikeEngine = SherpaSpeechEngine()
        speechSpikeHost = AppSpeechSpikeCoordinator(
            loadManifest = { ModelManifestLoader.loadFromAssets(this) },
            storageManager = storageManager,
            speechEngine = speechEngine,
            measurementLog = measurementLog,
        )
    }
}

private class AppSpeechSpikeCoordinator(
    private val loadManifest: () -> List<ModelManifestEntry>,
    private val storageManager: ModelStorageManager,
    private val speechEngine: SpeechSpikeEngine,
    private val measurementLog: MeasurementLog,
) : SpeechSpikeHost {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val transferJobs = mutableMapOf<String, Job>()
    private var manifestEntries: List<ModelManifestEntry> = emptyList()

    private val _state = MutableStateFlow(SpeechSpikeUiState())
    override val state: StateFlow<SpeechSpikeUiState> = _state.asStateFlow()

    init {
        scope.launch {
            measurementLog.entries.collect { entries ->
                _state.update { it.copy(logLines = entries.map { entry -> entry.formatLine() }) }
            }
        }
        loadInitialManifest()
    }

    private fun loadInitialManifest() {
        runCatching { loadManifest() }
            .onSuccess { entries ->
                manifestEntries = entries
                val uiEntries = entries.map { entry ->
                    val status = when (val persisted = storageManager.inspectState(entry.id)) {
                        PersistedModelState.NotDownloaded -> SpikeModelStatus.NotDownloaded
                        is PersistedModelState.ReadyVerified -> SpikeModelStatus.ReadyVerified(persisted.sha256)
                        is PersistedModelState.ReadyUnverified -> SpikeModelStatus.ReadyUnverified(persisted.sha256)
                    }
                    SpikeModelEntryUi(
                        id = entry.id,
                        kind = entry.kind,
                        license = entry.license,
                        source = entry.source,
                        hasExpectedSha256 = entry.sha256 != null,
                        status = status,
                    )
                }
                _state.update { it.copy(models = uiEntries, manifestError = null) }
            }
            .onFailure { error ->
                val message = "Manifest load failed: ${error.message ?: error::class.java.simpleName}"
                measurementLog.log("MANIFEST", message)
                _state.update { it.copy(manifestError = message) }
            }
    }

    override fun downloadModel(id: String) {
        val entry = manifestEntries.firstOrNull { it.id == id } ?: return
        if (transferJobs[id]?.isActive == true) return

        transferJobs[id] = scope.launch {
            measurementLog.log("MODEL", "Starting download for ${entry.id}")
            updateModelStatus(id, SpikeModelStatus.Downloading(0L, entry.sizeBytes))
            val result = storageManager.downloadModel(
                id = entry.id,
                url = entry.url,
                expectedSizeBytes = entry.sizeBytes,
                expectedSha256 = entry.sha256,
                onPhase = { phase -> updateModelStatus(id, phase.toUiStatus()) },
            )
            handleAcquisitionResult(entry, "download", result)
        }
    }

    override fun importModel(id: String, uri: Uri) {
        val entry = manifestEntries.firstOrNull { it.id == id } ?: return
        if (transferJobs[id]?.isActive == true) return

        transferJobs[id] = scope.launch {
            measurementLog.log("MODEL", "Starting import for ${entry.id}")
            updateModelStatus(id, SpikeModelStatus.Downloading(0L, entry.sizeBytes))
            val result = storageManager.importModel(
                id = entry.id,
                uri = uri,
                expectedSizeBytes = entry.sizeBytes,
                expectedSha256 = entry.sha256,
                onPhase = { phase -> updateModelStatus(id, phase.toUiStatus()) },
            )
            handleAcquisitionResult(entry, "import", result)
        }
    }

    private fun handleAcquisitionResult(
        entry: ModelManifestEntry,
        action: String,
        result: ModelAcquisitionResult,
    ) {
        when (result) {
            is ModelAcquisitionResult.ReadyVerified -> {
                measurementLog.log("MODEL", "${entry.id} $action verified: sha256=${result.sha256}")
                updateModelStatus(entry.id, SpikeModelStatus.ReadyVerified(result.sha256))
            }

            is ModelAcquisitionResult.ReadyUnverified -> {
                measurementLog.log("HASH", "unverified hash to pin: ${entry.id} sha256=${result.sha256}")
                updateModelStatus(entry.id, SpikeModelStatus.ReadyUnverified(result.sha256))
            }

            is ModelAcquisitionResult.Failed -> {
                measurementLog.log("MODEL", "${entry.id} $action failed: ${result.reason}")
                updateModelStatus(entry.id, SpikeModelStatus.Failed(result.reason))
            }
        }
    }

    override fun startKws() {
        val kwsEntry = _state.value.models.firstOrNull { it.id == "kws-gigaspeech" }
        if (kwsEntry == null || !kwsEntry.status.isReady()) {
            val msg = "Missing model: download or import kws-gigaspeech first"
            measurementLog.log("KWS", msg)
            _state.update { it.copy(kwsError = msg, kwsRunning = false) }
            return
        }

        _state.update {
            it.copy(
                kwsRunning = true,
                vadSttRunning = false,
                kwsCount = 0,
                kwsLastDetection = null,
                kwsError = null,
            )
        }
        measurementLog.log("KWS", "Starting KWS for 'jarvis'")

        scope.launch {
            speechEngine.startKws(storageManager.entryDir("kws-gigaspeech")) { event ->
                when (event) {
                    is KwsEngineEvent.ModelLoaded -> {
                        val loadDesc = if (event.coldLoad) {
                            "cold (${formatMs(event.loadTimeMs)})"
                        } else {
                            "already loaded (warm)"
                        }
                        measurementLog.log("KWS", "Model load: $loadDesc")
                    }

                    is KwsEngineEvent.KeywordDetected -> {
                        val mono = formatMs(event.monotonicMs)
                        measurementLog.log("KWS", "Detected '${event.keyword}' at $mono")
                        _state.update { current ->
                            current.copy(
                                kwsCount = current.kwsCount + 1,
                                kwsLastDetection = "${event.keyword} @ $mono",
                            )
                        }
                    }

                    is KwsEngineEvent.Stopped -> {
                        measurementLog.log("KWS", "Stopped")
                        _state.update { it.copy(kwsRunning = false) }
                    }

                    is KwsEngineEvent.Failed -> {
                        measurementLog.log("KWS", "Error: ${event.reason}")
                        _state.update { it.copy(kwsRunning = false, kwsError = event.reason) }
                    }
                }
            }
        }
    }

    override fun stopKws() {
        scope.launch {
            speechEngine.stopKws()
            _state.update { it.copy(kwsRunning = false) }
        }
    }

    override fun selectVadSilence(seconds: Float) {
        _state.update { it.copy(vadSilenceSec = seconds) }
        measurementLog.log("VAD", "Silence threshold set to ${seconds}s")
    }

    override fun startVadStt() {
        val vadEntry = _state.value.models.firstOrNull { it.id == "vad-silero" }
        val sttEntry = _state.value.models.firstOrNull { it.id == "stt-bn-zipformer" }
        if (vadEntry == null || !vadEntry.status.isReady()) {
            val msg = "Missing model: download or import vad-silero first"
            measurementLog.log("VAD_STT", msg)
            _state.update { it.copy(vadSttError = msg, vadSttRunning = false) }
            return
        }
        if (sttEntry == null || !sttEntry.status.isReady()) {
            val msg = "Missing model: download or import stt-bn-zipformer first"
            measurementLog.log("VAD_STT", msg)
            _state.update { it.copy(vadSttError = msg, vadSttRunning = false) }
            return
        }

        val silenceSec = _state.value.vadSilenceSec
        _state.update {
            it.copy(
                vadSttRunning = true,
                kwsRunning = false,
                partialTranscript = "",
                finalTranscript = "",
                vadSttError = null,
            )
        }
        measurementLog.log("VAD_STT", "Starting VAD + streaming STT (silence=${silenceSec}s)")

        scope.launch {
            speechEngine.startVadStt(
                vadDir = storageManager.entryDir("vad-silero"),
                sttDir = storageManager.entryDir("stt-bn-zipformer"),
                minSilenceDurationSec = silenceSec,
            ) { event ->
                when (event) {
                    is VadSttEngineEvent.ModelsLoaded -> {
                        val vadDesc = if (event.vadCold) "cold (${formatMs(event.vadLoadMs)})" else "already loaded (warm)"
                        val sttDesc = if (event.sttCold) "cold (${formatMs(event.sttLoadMs)})" else "already loaded (warm)"
                        measurementLog.log("VAD_STT", "VAD load: $vadDesc; STT load: $sttDesc")
                    }

                    is VadSttEngineEvent.SpeechStarted -> {
                        measurementLog.log("VAD", "Speech start at ${formatMs(event.monotonicMs)}")
                    }

                    is VadSttEngineEvent.FirstPartial -> {
                        measurementLog.log("STT", "First partial at ${formatMs(event.monotonicMs)}")
                    }

                    is VadSttEngineEvent.PartialTranscript -> {
                        _state.update { it.copy(partialTranscript = event.text) }
                    }

                    is VadSttEngineEvent.VadEndOfSpeech -> {
                        measurementLog.log("VAD", "End-of-speech at ${formatMs(event.monotonicMs)}")
                    }

                    is VadSttEngineEvent.FinalTranscript -> {
                        measurementLog.log("STT", "Final (${formatMs(event.monotonicMs)}): ${event.text}")
                        _state.update { it.copy(finalTranscript = event.text, partialTranscript = "") }
                    }

                    is VadSttEngineEvent.Stopped -> {
                        measurementLog.log("VAD_STT", "Stopped")
                        _state.update { it.copy(vadSttRunning = false) }
                    }

                    is VadSttEngineEvent.Failed -> {
                        measurementLog.log("VAD_STT", "Error: ${event.reason}")
                        _state.update { it.copy(vadSttRunning = false, vadSttError = event.reason) }
                    }
                }
            }
        }
    }

    override fun stopVadStt() {
        scope.launch {
            speechEngine.stopVadStt()
            _state.update { it.copy(vadSttRunning = false) }
        }
    }

    override fun updateTtsText(text: String) {
        _state.update { it.copy(ttsInputText = text) }
    }

    override fun speakTts() {
        val ttsEntry = _state.value.models.firstOrNull { it.id == "tts-bn-piper" }
        val espeakEntry = _state.value.models.firstOrNull { it.id == "tts-espeak-data" }
        if (ttsEntry == null || !ttsEntry.status.isReady()) {
            val msg = "Missing model: download or import tts-bn-piper first"
            measurementLog.log("TTS", msg)
            _state.update { it.copy(ttsError = msg, ttsSpeaking = false) }
            return
        }
        if (espeakEntry == null || !espeakEntry.status.isReady()) {
            val msg = "Missing model: download or import tts-espeak-data first"
            measurementLog.log("TTS", msg)
            _state.update { it.copy(ttsError = msg, ttsSpeaking = false) }
            return
        }

        val input = _state.value.ttsInputText
        _state.update { it.copy(ttsSpeaking = true, ttsError = null, ttsLastLatencyMs = null) }
        measurementLog.log("TTS", "Synthesizing ${input.trim().length} chars")

        scope.launch {
            speechEngine.speakTts(
                ttsDir = storageManager.entryDir("tts-bn-piper"),
                espeakDataDir = storageManager.entryDir("tts-espeak-data"),
                text = input,
            ) { event ->
                when (event) {
                    is TtsEngineEvent.ModelLoaded -> {
                        val desc = if (event.coldLoad) "cold (${formatMs(event.loadTimeMs)})" else "already loaded (warm)"
                        measurementLog.log("TTS", "Model load: $desc")
                    }

                    is TtsEngineEvent.FirstAudioOutput -> {
                        measurementLog.log(
                            "TTS",
                            "Tap to first audio: ${formatMs(event.timeFromTapMs)} (rate=${event.sampleRateHz} Hz)",
                        )
                        _state.update { it.copy(ttsLastLatencyMs = event.timeFromTapMs) }
                    }

                    is TtsEngineEvent.Completed -> {
                        measurementLog.log("TTS", "Playback completed (${event.totalSamples} samples)")
                        _state.update { it.copy(ttsSpeaking = false) }
                    }

                    is TtsEngineEvent.Stopped -> {
                        measurementLog.log("TTS", "Playback stopped")
                        _state.update { it.copy(ttsSpeaking = false) }
                    }

                    is TtsEngineEvent.Failed -> {
                        measurementLog.log("TTS", "Error: ${event.reason}")
                        _state.update { it.copy(ttsSpeaking = false, ttsError = event.reason) }
                    }
                }
            }
        }
    }

    override fun stopTts() {
        scope.launch {
            speechEngine.stopTts()
            _state.update { it.copy(ttsSpeaking = false) }
        }
    }

    override fun logMessage(tag: String, message: String) {
        measurementLog.log(tag, message)
    }

    override fun clearLog() {
        measurementLog.clear()
    }

    override fun formattedLogText(): String = measurementLog.formattedText()

    override fun onScreenExited() {
        speechEngine.releaseAll()
        _state.update {
            it.copy(
                kwsRunning = false,
                vadSttRunning = false,
                ttsSpeaking = false,
            )
        }
    }

    private fun updateModelStatus(id: String, newStatus: SpikeModelStatus) {
        _state.update { current ->
            current.copy(
                models = current.models.map { entry ->
                    if (entry.id == id) entry.copy(status = newStatus) else entry
                },
            )
        }
    }

    private fun com.hadi.jarvis.companion.speech.ModelStoragePhase.toUiStatus(): SpikeModelStatus = when (this) {
        is com.hadi.jarvis.companion.speech.ModelStoragePhase.Downloading ->
            SpikeModelStatus.Downloading(bytesRead, totalBytes)
        com.hadi.jarvis.companion.speech.ModelStoragePhase.Verifying ->
            SpikeModelStatus.Verifying
        com.hadi.jarvis.companion.speech.ModelStoragePhase.Extracting ->
            SpikeModelStatus.Extracting
    }

    private fun SpikeModelStatus.isReady(): Boolean =
        this is SpikeModelStatus.ReadyVerified || this is SpikeModelStatus.ReadyUnverified

    private fun formatMs(ms: Double): String = String.format(Locale.US, "%.1f ms", ms)
}
