package com.hadi.jarvis.companion.speech

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.hadi.jarvis.companion.core.CompletenessResult
import com.hadi.jarvis.companion.core.EngineId
import com.hadi.jarvis.companion.core.EngineOpResult
import com.hadi.jarvis.companion.core.ModelFileCompleteness
import com.hadi.jarvis.companion.core.PcmAudioStats
import com.hadi.jarvis.companion.core.PcmPlaybackMath
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class SherpaSpeechEngine(
    private val nanoTimeSource: () -> Long = { System.nanoTime() },
    private val onTtsLevel: (Float) -> Unit = {},
    private val onMicLevel: (Float) -> Unit = {},
) : SpeechSpikeEngine {

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nativeLock = Any()
    private val jobLock = Any()
    private val micMutex = Mutex()
    private val ttsSpeakMutex = Mutex()
    private var releaseJob: Job? = null
    private var releaseEpoch: Long = 0L

    private var kwsSpotter: KeywordSpotter? = null
    private var kwsLoadedKey: String? = null
    private var kwsJob: Job? = null
    private val kwsRunning = AtomicBoolean(false)

    private var vadDetector: Vad? = null
    private var vadLoadedKey: String? = null
    private var sttRecognizer: OnlineRecognizer? = null
    private var sttLoadedKey: String? = null
    private var vadSttJob: Job? = null
    private val vadSttRunning = AtomicBoolean(false)

    private var offlineTts: OfflineTts? = null
    private var ttsLoadedKey: String? = null
    private var ttsJob: Job? = null
    private val ttsCancelled = AtomicBoolean(false)
    @Volatile
    private var activeAudioTrack: AudioTrack? = null

    /** TTS speed multiplier from settings (1.0 = normal). Pitch has no Piper
     *  equivalent and is honestly not applied. */
    @Volatile
    var ttsSpeed: Float = 1.0f

    override suspend fun startKws(
        modelDir: File,
        keywordsThreshold: Float,
        onEvent: (KwsEngineEvent) -> Unit,
    ) {
        val startEpoch = snapshotAndAwaitPendingRelease()
        micMutex.withLock {
            stopKwsUnlocked()
            stopVadSttUnlocked()

            when (val check = ModelFileCompleteness.check(modelDir, "kws")) {
                is CompletenessResult.Incomplete -> {
                    onEvent(KwsEngineEvent.Failed(check.reason))
                    return
                }
                is CompletenessResult.Complete -> Unit
            }

            val files = resolveTransducerFiles(modelDir)
            if (files == null) {
                onEvent(KwsEngineEvent.Failed("Missing KWS transducer files (encoder/decoder/joiner/tokens.txt) in ${modelDir.name}"))
                return
            }

            val keywordsFile = resolveOrBuildJarvisKeywordsFile(modelDir, files.tokens)
            if (keywordsFile == null) {
                onEvent(KwsEngineEvent.Failed("Unable to resolve or build keywords file for 'jarvis' from ${files.tokens.name}"))
                return
            }

            val spotterLoad = withContext(Dispatchers.IO) {
                runCatching {
                    synchronized(nativeLock) {
                        val key = "${modelDir.absolutePath}|${keywordsFile.absolutePath}|$keywordsThreshold"
                        val existing = kwsSpotter
                        if (existing != null && kwsLoadedKey == key) {
                            LoadedNative(existing, cold = false, loadMs = 0.0)
                        } else {
                            existing?.release()
                            kwsSpotter = null
                            kwsLoadedKey = null
                            val startNanos = nanoTimeSource()
                            val config = KeywordSpotterConfig(
                                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE_HZ, featureDim = 80),
                                modelConfig = OnlineModelConfig(
                                    transducer = OnlineTransducerModelConfig(
                                        encoder = files.encoder.absolutePath,
                                        decoder = files.decoder.absolutePath,
                                        joiner = files.joiner.absolutePath,
                                    ),
                                    tokens = files.tokens.absolutePath,
                                    numThreads = 1,
                                    debug = false,
                                    provider = "cpu",
                                ),
                                maxActivePaths = 4,
                                keywordsFile = keywordsFile.absolutePath,
                                keywordsScore = 1.0f,
                                keywordsThreshold = keywordsThreshold,
                                numTrailingBlanks = 1,
                            )
                            val created = KeywordSpotter(assetManager = null, config = config)
                            val elapsedMs = (nanoTimeSource() - startNanos) / 1_000_000.0
                            kwsSpotter = created
                            kwsLoadedKey = key
                            LoadedNative(created, cold = true, loadMs = elapsedMs)
                        }
                    }
                }
            }

            val loaded = spotterLoad.getOrElse { error ->
                onEvent(KwsEngineEvent.Failed("Native KWS load failed: ${error.message ?: error::class.java.simpleName}"))
                return
            }
            onEvent(KwsEngineEvent.ModelLoaded(loaded.cold, loaded.loadMs))

            val readySignal = CompletableDeferred<Unit>()
            val abortedByRelease = synchronized(jobLock) {
                if (releaseEpoch != startEpoch) {
                    true
                } else {
                    kwsRunning.set(true)
                    kwsJob = engineScope.launch {
                        runKwsLoop(
                            spotter = loaded.instance,
                            coldLoad = loaded.cold,
                            loadTimeMs = loaded.loadMs,
                            readySignal = readySignal,
                            onEvent = onEvent,
                        )
                    }
                    false
                }
            }
            if (abortedByRelease) {
                readySignal.complete(Unit)
                onEvent(KwsEngineEvent.Stopped())
            } else {
                readySignal.await()
            }
        }
    }

    override suspend fun stopKws() {
        micMutex.withLock {
            stopKwsUnlocked()
        }
    }

    private suspend fun stopKwsUnlocked() {
        kwsRunning.set(false)
        val job = synchronized(jobLock) {
            kwsJob.also { kwsJob = null }
        }
        job?.cancelAndJoin()
    }

    override suspend fun startVadStt(
        vadDir: File,
        sttDir: File,
        minSilenceDurationSec: Float,
        onEvent: (VadSttEngineEvent) -> Unit,
    ) {
        val startEpoch = snapshotAndAwaitPendingRelease()
        micMutex.withLock {
            stopVadSttUnlocked()
            stopKwsUnlocked()

            when (val vadCheck = ModelFileCompleteness.check(vadDir, "vad")) {
                is CompletenessResult.Incomplete -> {
                    onEvent(VadSttEngineEvent.Failed(vadCheck.reason))
                    return
                }
                is CompletenessResult.Complete -> Unit
            }
            when (val sttCheck = ModelFileCompleteness.check(sttDir, "stt")) {
                is CompletenessResult.Incomplete -> {
                    onEvent(VadSttEngineEvent.Failed(sttCheck.reason))
                    return
                }
                is CompletenessResult.Complete -> Unit
            }

            val vadModel = findFile(vadDir) { it.name.endsWith(".onnx", ignoreCase = true) && it.length() > 0L }
            if (vadModel == null) {
                onEvent(VadSttEngineEvent.Failed("Missing Silero VAD .onnx model in ${vadDir.name}"))
                return
            }

            val sttFiles = resolveTransducerFiles(sttDir)
            if (sttFiles == null) {
                onEvent(VadSttEngineEvent.Failed("Missing STT transducer files (encoder/decoder/joiner/tokens.txt) in ${sttDir.name}"))
                return
            }

            val loadAttempt = withContext(Dispatchers.IO) {
                runCatching {
                    synchronized(nativeLock) {
                        val vadKey = "${vadModel.absolutePath}|$minSilenceDurationSec"
                        val loadedVad = if (vadDetector != null && vadLoadedKey == vadKey) {
                            LoadedNative(vadDetector!!, cold = false, loadMs = 0.0)
                        } else {
                            vadDetector?.release()
                            vadDetector = null
                            vadLoadedKey = null
                            val start = nanoTimeSource()
                            val config = VadModelConfig(
                                sileroVadModelConfig = SileroVadModelConfig(
                                    model = vadModel.absolutePath,
                                    threshold = 0.5f,
                                    minSilenceDuration = minSilenceDurationSec,
                                    minSpeechDuration = 0.25f,
                                    windowSize = VAD_WINDOW_SAMPLES,
                                    maxSpeechDuration = 30.0f,
                                ),
                                sampleRate = SAMPLE_RATE_HZ,
                                numThreads = 1,
                                provider = "cpu",
                                debug = false,
                            )
                            val created = Vad(assetManager = null, config = config)
                            val elapsedMs = (nanoTimeSource() - start) / 1_000_000.0
                            vadDetector = created
                            vadLoadedKey = vadKey
                            LoadedNative(created, cold = true, loadMs = elapsedMs)
                        }

                        val sttKey = sttDir.absolutePath
                        val loadedStt = if (sttRecognizer != null && sttLoadedKey == sttKey) {
                            LoadedNative(sttRecognizer!!, cold = false, loadMs = 0.0)
                        } else {
                            sttRecognizer?.release()
                            sttRecognizer = null
                            sttLoadedKey = null
                            val start = nanoTimeSource()
                            val config = OnlineRecognizerConfig(
                                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE_HZ, featureDim = 80),
                                modelConfig = OnlineModelConfig(
                                    transducer = OnlineTransducerModelConfig(
                                        encoder = sttFiles.encoder.absolutePath,
                                        decoder = sttFiles.decoder.absolutePath,
                                        joiner = sttFiles.joiner.absolutePath,
                                    ),
                                    tokens = sttFiles.tokens.absolutePath,
                                    numThreads = 1,
                                    debug = false,
                                    provider = "cpu",
                                ),
                                endpointConfig = EndpointConfig(
                                    rule1 = EndpointRule(false, 2.4f, 0.0f),
                                    rule2 = EndpointRule(true, minSilenceDurationSec, 0.0f),
                                    rule3 = EndpointRule(false, 0.0f, 20.0f),
                                ),
                                enableEndpoint = true,
                                decodingMethod = "greedy_search",
                                maxActivePaths = 4,
                            )
                            val created = OnlineRecognizer(assetManager = null, config = config)
                            val elapsedMs = (nanoTimeSource() - start) / 1_000_000.0
                            sttRecognizer = created
                            sttLoadedKey = sttKey
                            LoadedNative(created, cold = true, loadMs = elapsedMs)
                        }

                        Pair(loadedVad, loadedStt)
                    }
                }
            }

            val (loadedVad, loadedStt) = loadAttempt.getOrElse { error ->
                onEvent(VadSttEngineEvent.Failed("Native VAD/STT load failed: ${error.message ?: error::class.java.simpleName}"))
                return
            }

            onEvent(
                VadSttEngineEvent.ModelsLoaded(
                    vadCold = loadedVad.cold,
                    vadLoadMs = loadedVad.loadMs,
                    sttCold = loadedStt.cold,
                    sttLoadMs = loadedStt.loadMs,
                ),
            )

            val readySignal = CompletableDeferred<Unit>()
            val abortedByRelease = synchronized(jobLock) {
                if (releaseEpoch != startEpoch) {
                    true
                } else {
                    vadSttRunning.set(true)
                    vadSttJob = engineScope.launch {
                        runVadSttLoop(loadedVad.instance, loadedStt.instance, readySignal, onEvent)
                    }
                    false
                }
            }
            if (abortedByRelease) {
                readySignal.complete(Unit)
                onEvent(VadSttEngineEvent.Stopped())
            } else {
                readySignal.await()
            }
        }
    }

    override suspend fun stopVadStt() {
        micMutex.withLock {
            stopVadSttUnlocked()
        }
    }

    private suspend fun stopVadSttUnlocked() {
        vadSttRunning.set(false)
        val job = synchronized(jobLock) {
            vadSttJob.also { vadSttJob = null }
        }
        job?.cancelAndJoin()
    }

    override suspend fun speakTts(
        ttsDir: File,
        espeakDataDir: File,
        text: String,
        onEvent: (TtsEngineEvent) -> Unit,
    ) = ttsSpeakMutex.withLock {
        speakTtsLocked(ttsDir, espeakDataDir, text, onEvent)
    }

    private suspend fun speakTtsLocked(
        ttsDir: File,
        espeakDataDir: File,
        text: String,
        onEvent: (TtsEngineEvent) -> Unit,
    ) {
        val startEpoch = snapshotAndAwaitPendingRelease()
        stopTts()

        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            onEvent(TtsEngineEvent.Failed("TTS input text is empty"))
            return
        }

        when (val ttsCheck = ModelFileCompleteness.check(ttsDir, "tts")) {
            is CompletenessResult.Incomplete -> {
                onEvent(TtsEngineEvent.Failed(ttsCheck.reason))
                return
            }
            is CompletenessResult.Complete -> Unit
        }
        when (val espeakCheck = ModelFileCompleteness.check(espeakDataDir, "tts-data")) {
            is CompletenessResult.Incomplete -> {
                onEvent(TtsEngineEvent.Failed(espeakCheck.reason))
                return
            }
            is CompletenessResult.Complete -> Unit
        }

        val ttsModelFile = findFile(ttsDir) { it.name.endsWith(".onnx", ignoreCase = true) && it.length() > 0L }
        if (ttsModelFile == null) {
            onEvent(TtsEngineEvent.Failed("Missing Piper TTS .onnx model in ${ttsDir.name}"))
            return
        }

        val dataDir = resolveEspeakDataDir(espeakDataDir)
        if (dataDir == null) {
            onEvent(TtsEngineEvent.Failed("Missing espeak-ng-data directory in ${espeakDataDir.name}"))
            return
        }

        val tapStartNanos = nanoTimeSource()

        val loadAttempt = withContext(Dispatchers.IO) {
            runCatching {
                val tokensFile = PiperTokensHelper.ensureLocalTokensFileOnly(ttsDir, ttsModelFile)
                synchronized(nativeLock) {
                    val key = "${ttsModelFile.absolutePath}|${tokensFile.absolutePath}|${dataDir.absolutePath}"
                    val existing = offlineTts
                    if (existing != null && ttsLoadedKey == key) {
                        LoadedNative(existing, cold = false, loadMs = 0.0)
                    } else {
                        existing?.release()
                        offlineTts = null
                        ttsLoadedKey = null
                        val start = nanoTimeSource()
                        val config = OfflineTtsConfig(
                            model = OfflineTtsModelConfig(
                                vits = OfflineTtsVitsModelConfig(
                                    model = ttsModelFile.absolutePath,
                                    tokens = tokensFile.absolutePath,
                                    dataDir = dataDir.absolutePath,
                                    noiseScale = 0.667f,
                                    noiseScaleW = 0.8f,
                                    lengthScale = 1.0f,
                                ),
                                numThreads = 1,
                                debug = false,
                                provider = "cpu",
                            ),
                        )
                        val created = OfflineTts(assetManager = null, config = config)
                        val sr = created.sampleRate()
                        if (sr <= 0) {
                            created.release()
                            throw IllegalStateException("OfflineTts returned invalid sample rate: $sr")
                        }
                        val elapsedMs = (nanoTimeSource() - start) / 1_000_000.0
                        offlineTts = created
                        ttsLoadedKey = key
                        LoadedNative(created, cold = true, loadMs = elapsedMs)
                    }
                }
            }
        }

        val loaded = loadAttempt.getOrElse { error ->
            onEvent(TtsEngineEvent.Failed("Native TTS load failed: ${error.message ?: error::class.java.simpleName}"))
            return
        }

        onEvent(TtsEngineEvent.ModelLoaded(loaded.cold, loaded.loadMs))

        val abortedByRelease = synchronized(jobLock) {
            if (releaseEpoch != startEpoch) {
                true
            } else {
                ttsCancelled.set(false)
                ttsJob = engineScope.launch {
                    runTtsPlayback(loaded.instance, trimmed, tapStartNanos, onEvent)
                }
                false
            }
        }
        if (abortedByRelease) {
            onEvent(TtsEngineEvent.Stopped())
        }
    }

    override suspend fun stopTts() {
        ttsCancelled.set(true)
        activeAudioTrack?.let { track ->
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                }
            }
        }
        val job = synchronized(jobLock) {
            ttsJob.also { ttsJob = null }
        }
        job?.cancelAndJoin()
    }

    override fun isMicInUse(): Boolean = kwsRunning.get() || vadSttRunning.get()

    override fun residentEngines(): Set<EngineId> = synchronized(nativeLock) {
        buildSet {
            if (kwsSpotter != null) add(EngineId.KWS)
            if (vadDetector != null) add(EngineId.VAD)
            if (sttRecognizer != null) add(EngineId.STT)
            if (offlineTts != null) add(EngineId.TTS)
        }
    }

    override fun releaseEngine(engineId: EngineId) {
        synchronized(nativeLock) {
            when (engineId) {
                EngineId.KWS -> {
                    kwsSpotter?.release()
                    kwsSpotter = null
                    kwsLoadedKey = null
                }
                EngineId.VAD -> {
                    vadDetector?.release()
                    vadDetector = null
                    vadLoadedKey = null
                }
                EngineId.STT -> {
                    sttRecognizer?.release()
                    sttRecognizer = null
                    sttLoadedKey = null
                }
                EngineId.TTS -> {
                    offlineTts?.release()
                    offlineTts = null
                    ttsLoadedKey = null
                }
                else -> Unit
            }
        }
    }

    override suspend fun playTestTone(
        freqHz: Float,
        durationMs: Int,
    ): EngineOpResult<PcmAudioStats> = ttsSpeakMutex.withLock {
        withContext(Dispatchers.IO) {
            val sampleRate = 22_050
            val pcm16 = PcmPlaybackMath.generateSineTone(
                freqHz = freqHz,
                durationMs = durationMs,
                sampleRateHz = sampleRate,
                amplitude = 0.42f,
            )
            val stats = PcmPlaybackMath.computeStatsPcm16(pcm16, sampleRate)
            var track: AudioTrack? = null
            try {
                ttsCancelled.set(false)
                val minBufBytes = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                if (minBufBytes <= 0) {
                    return@withContext EngineOpResult.Failed("AudioTrack min buffer failed ($minBufBytes)")
                }
                val bufferBytes = maxOf(minBufBytes * 2, pcm16.size * 2)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                activeAudioTrack = track
                if (track.state != AudioTrack.STATE_INITIALIZED) {
                    return@withContext EngineOpResult.Failed("AudioTrack not initialized for test tone")
                }
                track.setVolume(1.0f)
                track.play()
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    return@withContext EngineOpResult.Failed("AudioTrack did not enter PLAYING state")
                }
                var offset = 0
                val chunkSize = 1024
                while (offset < pcm16.size && !ttsCancelled.get()) {
                    val count = minOf(chunkSize, pcm16.size - offset)
                    val written = track.write(pcm16, offset, count, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) {
                        return@withContext EngineOpResult.Failed("AudioTrack write failed ($written)")
                    }
                    offset += written
                    onTtsLevel(PcmPlaybackMath.computeChunkLevel(pcm16, offset - written, written))
                }
                val deadline = System.currentTimeMillis() + stats.durationMs + 2500L
                while (!ttsCancelled.get() && track.playbackHeadPosition < offset && System.currentTimeMillis() < deadline) {
                    Thread.sleep(15)
                }
                EngineOpResult.Success(stats)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                EngineOpResult.Failed("Test tone failed: ${t.message ?: t::class.java.simpleName}")
            } finally {
                onTtsLevel(0f)
                activeAudioTrack = null
                runCatching { track?.stop() }
                runCatching { track?.release() }
            }
        }
    }

    override suspend fun testSttLoadAndDecode(
        sttDir: File,
        vadDir: File?,
    ): EngineOpResult<String> = withContext(Dispatchers.IO) {
        when (val sttCheck = ModelFileCompleteness.check(sttDir, "stt")) {
            is CompletenessResult.Incomplete -> return@withContext EngineOpResult.Failed(sttCheck.reason)
            is CompletenessResult.Complete -> Unit
        }
        val sttFiles = resolveTransducerFiles(sttDir)
            ?: return@withContext EngineOpResult.Failed("Missing STT transducer files (encoder/decoder/joiner/tokens.txt)")

        // If VAD dir provided, verify it exists cleanly as well (never fatal if owner only tests STT).
        val vadNote = if (vadDir != null) {
            when (val vc = ModelFileCompleteness.check(vadDir, "vad")) {
                is CompletenessResult.Complete -> "VAD OK"
                is CompletenessResult.Incomplete -> "VAD missing"
            }
        } else {
            "VAD skipped"
        }

        val startNanos = nanoTimeSource()
        var tempRecognizer: OnlineRecognizer? = null
        var createdTemp = false
        try {
            val recognizer = synchronized(nativeLock) {
                val existing = sttRecognizer
                if (existing != null && sttLoadedKey == sttDir.absolutePath) {
                    existing
                } else {
                    val config = OnlineRecognizerConfig(
                        featConfig = FeatureConfig(sampleRate = SAMPLE_RATE_HZ, featureDim = 80),
                        modelConfig = OnlineModelConfig(
                            transducer = OnlineTransducerModelConfig(
                                encoder = sttFiles.encoder.absolutePath,
                                decoder = sttFiles.decoder.absolutePath,
                                joiner = sttFiles.joiner.absolutePath,
                            ),
                            tokens = sttFiles.tokens.absolutePath,
                            numThreads = 1,
                            debug = false,
                            provider = "cpu",
                        ),
                        endpointConfig = EndpointConfig(
                            rule1 = EndpointRule(false, 2.4f, 0.0f),
                            rule2 = EndpointRule(true, 0.8f, 0.0f),
                            rule3 = EndpointRule(false, 0.0f, 20.0f),
                        ),
                        enableEndpoint = true,
                        decodingMethod = "greedy_search",
                        maxActivePaths = 4,
                    )
                    createdTemp = true
                    OnlineRecognizer(assetManager = null, config = config).also { tempRecognizer = it }
                }
            }
            val loadMs = (nanoTimeSource() - startNanos) / 1_000_000.0
            val stream = recognizer.createStream()
            try {
                val testClip = PcmPlaybackMath.generateTestSpeechPulse(durationMs = 800, sampleRateHz = SAMPLE_RATE_HZ)
                stream.acceptWaveform(testClip, SAMPLE_RATE_HZ)
                stream.inputFinished()
                while (recognizer.isReady(stream)) {
                    recognizer.decode(stream)
                }
                val decoded = recognizer.getResult(stream).text.trim()
                val decodedSummary = if (decoded.isEmpty()) "(no speech words in synthetic pulse — decode OK)" else "\"$decoded\""
                EngineOpResult.Success(
                    "STT loaded & decoded in ${String.format(java.util.Locale.US, "%.0f", loadMs)} ms · $vadNote · out: $decodedSummary",
                )
            } finally {
                runCatching { stream.release() }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            EngineOpResult.Failed("STT load/decode failed: ${t.message ?: t::class.java.simpleName}")
        } finally {
            // Never leave a second recognizer resident after Test.
            if (createdTemp) {
                runCatching { tempRecognizer?.release() }
            }
        }
    }

    override suspend fun testKwsLoad(
        kwsDir: File,
        threshold: Float,
    ): EngineOpResult<String> = withContext(Dispatchers.IO) {
        when (val check = ModelFileCompleteness.check(kwsDir, "kws")) {
            is CompletenessResult.Incomplete -> return@withContext EngineOpResult.Failed(check.reason)
            is CompletenessResult.Complete -> Unit
        }
        val files = resolveTransducerFiles(kwsDir)
            ?: return@withContext EngineOpResult.Failed("Missing KWS transducer files")
        val keywordsFile = resolveOrBuildJarvisKeywordsFile(kwsDir, files.tokens)
            ?: return@withContext EngineOpResult.Failed("Could not build 'jarvis' keywords from tokens.txt")

        var tempSpotter: KeywordSpotter? = null
        var createdTemp = false
        val startNanos = nanoTimeSource()
        try {
            val spotter = synchronized(nativeLock) {
                val existing = kwsSpotter
                if (existing != null && kwsLoadedKey?.startsWith(kwsDir.absolutePath) == true) {
                    existing
                } else {
                    val config = KeywordSpotterConfig(
                        featConfig = FeatureConfig(sampleRate = SAMPLE_RATE_HZ, featureDim = 80),
                        modelConfig = OnlineModelConfig(
                            transducer = OnlineTransducerModelConfig(
                                encoder = files.encoder.absolutePath,
                                decoder = files.decoder.absolutePath,
                                joiner = files.joiner.absolutePath,
                            ),
                            tokens = files.tokens.absolutePath,
                            numThreads = 1,
                            debug = false,
                            provider = "cpu",
                        ),
                        maxActivePaths = 4,
                        keywordsFile = keywordsFile.absolutePath,
                        keywordsScore = 1.0f,
                        keywordsThreshold = threshold,
                        numTrailingBlanks = 1,
                    )
                    createdTemp = true
                    KeywordSpotter(assetManager = null, config = config).also { tempSpotter = it }
                }
            }
            val loadMs = (nanoTimeSource() - startNanos) / 1_000_000.0
            val stream = spotter.createStream()
            try {
                val pulse = PcmPlaybackMath.generateTestSpeechPulse(durationMs = 400, sampleRateHz = SAMPLE_RATE_HZ)
                stream.acceptWaveform(pulse, SAMPLE_RATE_HZ)
                stream.inputFinished()
                while (spotter.isReady(stream)) {
                    spotter.decode(stream)
                }
                EngineOpResult.Success(
                    "KWS loaded in ${String.format(java.util.Locale.US, "%.0f", loadMs)} ms · keywords: ${keywordsFile.name}",
                )
            } finally {
                runCatching { stream.release() }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            EngineOpResult.Failed("KWS load failed: ${t.message ?: t::class.java.simpleName}")
        } finally {
            if (createdTemp) {
                runCatching { tempSpotter?.release() }
            }
        }
    }

    override fun releaseAll() {
        kwsRunning.set(false)
        vadSttRunning.set(false)
        ttsCancelled.set(true)

        activeAudioTrack?.let { track ->
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                }
            }
        }

        synchronized(jobLock) {
            releaseEpoch++
            val previousRelease = releaseJob
            val jobsToJoin = listOfNotNull(kwsJob, vadSttJob, ttsJob)
            kwsJob = null
            vadSttJob = null
            ttsJob = null
            jobsToJoin.forEach { it.cancel() }

            releaseJob = engineScope.launch {
                previousRelease?.join()
                for (job in jobsToJoin) {
                    job.cancelAndJoin()
                }
                releaseNativeAndAudio()
            }
        }
    }

    private suspend fun snapshotAndAwaitPendingRelease(): Long {
        val (startEpoch, pending) = synchronized(jobLock) {
            releaseEpoch to releaseJob
        }
        pending?.join()
        return startEpoch
    }

    private fun releaseNativeAndAudio() {
        activeAudioTrack?.let { track ->
            runCatching {
                track.pause()
                track.flush()
                track.release()
            }
        }
        activeAudioTrack = null

        synchronized(nativeLock) {
            kwsSpotter?.release()
            kwsSpotter = null
            kwsLoadedKey = null

            vadDetector?.release()
            vadDetector = null
            vadLoadedKey = null

            sttRecognizer?.release()
            sttRecognizer = null
            sttLoadedKey = null

            offlineTts?.release()
            offlineTts = null
            ttsLoadedKey = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(frameSamples: Int): AudioRecord {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            throw IllegalStateException("AudioRecord.getMinBufferSize failed ($minBuf)")
        }
        val bufferSize = maxOf(minBuf, frameSamples * 4 * 2)
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize,
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("AudioRecord failed to initialize")
        }
        return record
    }

    private fun runKwsLoop(
        spotter: KeywordSpotter,
        coldLoad: Boolean,
        loadTimeMs: Double,
        readySignal: CompletableDeferred<Unit>,
        onEvent: (KwsEngineEvent) -> Unit,
    ) {
        var record: AudioRecord? = null
        val stream = try {
            spotter.createStream()
        } catch (error: Throwable) {
            readySignal.complete(Unit)
            onEvent(KwsEngineEvent.Failed("KWS stream creation failed: ${error.message ?: error::class.java.simpleName}"))
            return
        }

        try {
            record = createAudioRecord(VAD_WINDOW_SAMPLES)
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("AudioRecord did not enter RECORDSTATE_RECORDING")
            }

            onEvent(KwsEngineEvent.ListeningStarted(coldLoad = coldLoad, loadTimeMs = loadTimeMs))
            readySignal.complete(Unit)

            val pcm = ShortArray(VAD_WINDOW_SAMPLES)
            val floats = FloatArray(VAD_WINDOW_SAMPLES)

            while (kwsRunning.get() && engineScope.isActive) {
                val read = record.read(pcm, 0, pcm.size)
                if (read < 0) {
                    onEvent(KwsEngineEvent.Failed("AudioRecord read error: $read"))
                    break
                }
                if (read == 0) continue

                for (i in 0 until read) {
                    floats[i] = pcm[i] / 32768.0f
                }
                val slice = if (read == floats.size) floats else floats.copyOf(read)
                stream.acceptWaveform(slice, SAMPLE_RATE_HZ)

                while (spotter.isReady(stream)) {
                    spotter.decode(stream)
                }

                val detected = spotter.getResult(stream).keyword.trim()
                if (detected.isNotEmpty()) {
                    val rawNano = nanoTimeSource()
                    onEvent(
                        KwsEngineEvent.KeywordDetected(
                            keyword = detected,
                            monotonicMs = rawNano / 1_000_000.0,
                            rawNanoTime = rawNano,
                            score = null,
                            scoreNote = KwsEngineEvent.SCORE_UNAVAILABLE_V1_13_8,
                        ),
                    )
                    spotter.reset(stream)
                }
            }
            onEvent(KwsEngineEvent.Stopped())
        } catch (ce: CancellationException) {
            readySignal.complete(Unit)
            onEvent(KwsEngineEvent.Stopped())
            throw ce
        } catch (t: Throwable) {
            readySignal.complete(Unit)
            onEvent(KwsEngineEvent.Failed(t.message ?: t::class.java.simpleName))
        } finally {
            readySignal.complete(Unit)
            kwsRunning.set(false)
            runCatching { record?.stop() }
            runCatching { record?.release() }
            runCatching { stream.release() }
        }
    }

    private fun runVadSttLoop(
        vad: Vad,
        recognizer: OnlineRecognizer,
        readySignal: CompletableDeferred<Unit>,
        onEvent: (VadSttEngineEvent) -> Unit,
    ) {
        var record: AudioRecord? = null
        val stream = runCatching { recognizer.createStream() }.getOrElse { error ->
            readySignal.complete(Unit)
            onEvent(VadSttEngineEvent.Failed("STT stream creation failed: ${error.message ?: error::class.java.simpleName}"))
            return
        }

        try {
            vad.reset()
            record = createAudioRecord(VAD_WINDOW_SAMPLES)
            record.startRecording()
            readySignal.complete(Unit)

            val pcm = ShortArray(VAD_WINDOW_SAMPLES)
            val floats = FloatArray(VAD_WINDOW_SAMPLES)
            var wasSpeaking = false
            var loggedFirstPartial = false
            var lastPartial = ""

            while (vadSttRunning.get() && engineScope.isActive) {
                val read = record.read(pcm, 0, pcm.size)
                if (read < 0) {
                    onEvent(VadSttEngineEvent.Failed("AudioRecord read error: $read"))
                    break
                }
                if (read == 0) continue

                for (i in 0 until read) {
                    floats[i] = pcm[i] / 32768.0f
                }
                val slice = if (read == floats.size) floats else floats.copyOf(read)

                vad.acceptWaveform(slice)
                stream.acceptWaveform(slice, SAMPLE_RATE_HZ)
                run {
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val v = slice[i].toDouble()
                        sumSq += v * v
                    }
                    val rms = kotlin.math.sqrt(sumSq / read.coerceAtLeast(1)).toFloat()
                    onMicLevel(((rms - 0.008f).coerceAtLeast(0f) * 7.0f).coerceIn(0f, 1f))
                }

                val isSpeakingNow = vad.isSpeechDetected()
                if (!wasSpeaking && isSpeakingNow) {
                    loggedFirstPartial = false
                    lastPartial = ""
                    onEvent(VadSttEngineEvent.SpeechStarted(monotonicMsNow()))
                }

                while (recognizer.isReady(stream)) {
                    recognizer.decode(stream)
                }

                val currentText = recognizer.getResult(stream).text.trim()
                if (currentText.isNotEmpty() && currentText != lastPartial) {
                    if (!loggedFirstPartial) {
                        loggedFirstPartial = true
                        onEvent(VadSttEngineEvent.FirstPartial(monotonicMsNow()))
                    }
                    lastPartial = currentText
                    onEvent(VadSttEngineEvent.PartialTranscript(currentText))
                }

                val vadEnded = wasSpeaking && !isSpeakingNow
                if (vadEnded) {
                    onEvent(VadSttEngineEvent.VadEndOfSpeech(monotonicMsNow()))
                }
                while (!vad.empty()) {
                    vad.pop()
                }

                if (vadEnded || recognizer.isEndpoint(stream)) {
                    val finalText = recognizer.getResult(stream).text.trim()
                    if (finalText.isNotEmpty()) {
                        onEvent(VadSttEngineEvent.FinalTranscript(finalText, monotonicMsNow()))
                    }
                    recognizer.reset(stream)
                    lastPartial = ""
                    loggedFirstPartial = false
                }

                wasSpeaking = isSpeakingNow
            }

            stream.inputFinished()
            while (recognizer.isReady(stream)) {
                recognizer.decode(stream)
            }
            val trailing = recognizer.getResult(stream).text.trim()
            if (trailing.isNotEmpty()) {
                onEvent(VadSttEngineEvent.FinalTranscript(trailing, monotonicMsNow()))
            }
            onMicLevel(0f)
            onEvent(VadSttEngineEvent.Stopped())
        } catch (ce: CancellationException) {
            onMicLevel(0f)
            readySignal.complete(Unit)
            onEvent(VadSttEngineEvent.Stopped())
            throw ce
        } catch (t: Throwable) {
            readySignal.complete(Unit)
            onEvent(VadSttEngineEvent.Failed(t.message ?: t::class.java.simpleName))
        } finally {
            readySignal.complete(Unit)
            vadSttRunning.set(false)
            runCatching { record?.stop() }
            runCatching { record?.release() }
            runCatching { stream.release() }
        }
    }

    private fun runTtsPlayback(
        tts: OfflineTts,
        text: String,
        tapStartNanos: Long,
        onEvent: (TtsEngineEvent) -> Unit,
    ) {
        var audioTrack: AudioTrack? = null
        val sampleRate = tts.sampleRate()
        try {
            if (sampleRate <= 0) {
                onEvent(TtsEngineEvent.Failed("TTS model returned invalid sample rate ($sampleRate Hz)"))
                return
            }
            // Generate fully first: callback only copies chunks, no Android API inside JNI callback.
            val chunks = mutableListOf<FloatArray>()
            val effectiveSpeed = ttsSpeed.coerceIn(0.6f, 1.6f)
            tts.generateWithCallback(text, 0, effectiveSpeed) { chunk ->
                if (ttsCancelled.get()) return@generateWithCallback 0
                if (chunk.isNotEmpty()) chunks.add(chunk.copyOf())
                if (ttsCancelled.get()) 0 else 1
            }
            val totalSamples = chunks.sumOf { it.size }
            if (ttsCancelled.get()) {
                onEvent(TtsEngineEvent.Stopped())
                return
            }
            if (totalSamples == 0) {
                onEvent(TtsEngineEvent.Failed("TTS generated 0 audio samples"))
                return
            }

            // Combine into single float array -> sanitize NaN/Inf -> compute stats -> convert to 16-bit PCM.
            // 16-bit PCM is universally supported across EMUI / Android 10 AudioFlinger HALs.
            val combinedFloat = FloatArray(totalSamples)
            var cursor = 0
            for (c in chunks) {
                System.arraycopy(c, 0, combinedFloat, cursor, c.size)
                cursor += c.size
            }
            val floatStats = PcmPlaybackMath.computeStats(combinedFloat, sampleRate)
            if (floatStats.isNearSilence) {
                onEvent(
                    TtsEngineEvent.Failed(
                        "voice model produced silence (samples=$totalSamples, peak=${String.format(java.util.Locale.US, "%.4f", floatStats.peak)}, rate=$sampleRate Hz)",
                    ),
                )
                return
            }
            val pcm16 = PcmPlaybackMath.floatToPcm16(combinedFloat, gain = 1.0f)
            val pcmStats = PcmPlaybackMath.computeStatsPcm16(pcm16, sampleRate)

            val minBufBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBufBytes <= 0) {
                onEvent(TtsEngineEvent.Failed("AudioTrack min buffer failed ($minBufBytes)"))
                return
            }
            val bufferSizeBytes = maxOf(minBufBytes * 2, minOf(pcm16.size * 2, sampleRate * 2 * 2))
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(bufferSizeBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            audioTrack = track
            activeAudioTrack = track
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                onEvent(TtsEngineEvent.Failed("AudioTrack not initialized (state=${track.state})"))
                return
            }
            track.setVolume(1.0f)
            track.play()
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                onEvent(TtsEngineEvent.Failed("AudioTrack did not start playing (playState=${track.playState})"))
                return
            }

            var writtenSamples = 0
            var first = true
            val chunkSize = 1024
            while (writtenSamples < pcm16.size && !ttsCancelled.get()) {
                val count = minOf(chunkSize, pcm16.size - writtenSamples)
                val n = track.write(pcm16, writtenSamples, count, AudioTrack.WRITE_BLOCKING)
                if (n <= 0) {
                    throw IllegalStateException("AudioTrack write failed ($n)")
                }
                val prevOffset = writtenSamples
                writtenSamples += n
                if (first) {
                    first = false
                    onEvent(
                        TtsEngineEvent.FirstAudioOutput(
                            timeFromTapMs = (nanoTimeSource() - tapStartNanos) / 1_000_000.0,
                            sampleRateHz = sampleRate,
                        ),
                    )
                }
                onTtsLevel(PcmPlaybackMath.computeChunkLevel(pcm16, prevOffset, n))
            }

            // Drain: wait until playbackHeadPosition reaches written frames before stop/release.
            val estPlaybackMs = (writtenSamples.toLong() * 1000L) / sampleRate.toLong()
            val deadline = System.currentTimeMillis() + estPlaybackMs + 3000L
            while (!ttsCancelled.get() && track.playbackHeadPosition < writtenSamples && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            if (ttsCancelled.get()) {
                onEvent(TtsEngineEvent.Stopped())
            } else {
                onEvent(
                    TtsEngineEvent.Completed(
                        totalSamples = writtenSamples,
                        sampleRateHz = sampleRate,
                        peak = pcmStats.peak,
                        rms = pcmStats.rms,
                    ),
                )
            }
        } catch (ce: CancellationException) {
            onEvent(TtsEngineEvent.Stopped())
            throw ce
        } catch (t: Throwable) {
            onEvent(TtsEngineEvent.Failed(t.message ?: t::class.java.simpleName))
        } finally {
            onTtsLevel(0f)
            activeAudioTrack = null
            runCatching { audioTrack?.stop() }
            runCatching { audioTrack?.release() }
        }
    }

    private fun resolveTransducerFiles(dir: File): TransducerFiles? {
        if (!dir.isDirectory) return null
        val encoder = findPreferredOnnx(dir, "encoder") ?: return null
        val decoder = findPreferredOnnx(dir, "decoder") ?: return null
        val joiner = findPreferredOnnx(dir, "joiner") ?: return null
        val tokens = findFile(dir) { it.name == "tokens.txt" } ?: return null
        return TransducerFiles(encoder, decoder, joiner, tokens)
    }

    private fun findPreferredOnnx(dir: File, prefix: String): File? {
        val candidates = dir.walkTopDown()
            .maxDepth(4)
            .filter {
                it.isFile &&
                    it.name.startsWith(prefix, ignoreCase = true) &&
                    it.name.endsWith(".onnx", ignoreCase = true)
            }
            .toList()
        return candidates.firstOrNull { it.name.contains("int8", ignoreCase = true) }
            ?: candidates.firstOrNull()
    }

    private fun resolveOrBuildJarvisKeywordsFile(modelDir: File, tokensFile: File): File? {
        val existingKeywords = findFile(modelDir) { it.name == "keywords.txt" }
        if (existingKeywords != null &&
            existingKeywords.readLines().any { it.contains("jarvis", ignoreCase = true) }
        ) {
            return existingKeywords
        }

        val tokenSet = tokensFile.readLines()
            .mapNotNull { line -> line.trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotEmpty() } }
            .toSet()

        val tokenized = tokenizeKeywordGreedy("▁JARVIS", tokenSet)
            ?: tokenizeKeywordGreedy("▁jarvis", tokenSet)
            ?: tokenizeKeywordGreedy("JARVIS", tokenSet)
            ?: tokenizeKeywordGreedy("jarvis", tokenSet)

        if (tokenized != null) {
            val generated = File(modelDir, "jarvis_keywords.txt")
            generated.writeText("${tokenized.joinToString(" ")} @jarvis\n")
            return generated
        }

        return existingKeywords
    }

    private fun tokenizeKeywordGreedy(target: String, vocab: Set<String>): List<String>? {
        val result = mutableListOf<String>()
        var idx = 0
        while (idx < target.length) {
            var matched: String? = null
            for (end in target.length downTo (idx + 1)) {
                val sub = target.substring(idx, end)
                if (sub in vocab) {
                    matched = sub
                    break
                }
            }
            if (matched == null) return null
            result += matched
            idx += matched.length
        }
        return result
    }

    private fun resolveEspeakDataDir(root: File): File? {
        if (!root.isDirectory) return null
        fun isValidDataDir(dir: File): Boolean {
            val phontab = File(dir, "phontab")
            val phondata = File(dir, "phondata")
            val hasLangOrVoices = File(dir, "lang").isDirectory || File(dir, "voices").isDirectory
            return phontab.isFile && phontab.length() > 0L &&
                phondata.isFile && phondata.length() > 0L &&
                hasLangOrVoices
        }
        if (isValidDataDir(root)) return root
        return root.walkTopDown()
            .maxDepth(3)
            .firstOrNull { it.isDirectory && isValidDataDir(it) }
    }

    private fun findFile(root: File, predicate: (File) -> Boolean): File? {
        if (!root.isDirectory) return null
        return root.walkTopDown().maxDepth(4).firstOrNull { it.isFile && predicate(it) }
    }

    private fun monotonicMsNow(): Double = nanoTimeSource() / 1_000_000.0

    private data class LoadedNative<T>(
        val instance: T,
        val cold: Boolean,
        val loadMs: Double,
    )

    private data class TransducerFiles(
        val encoder: File,
        val decoder: File,
        val joiner: File,
        val tokens: File,
    )

    companion object {
        private const val SAMPLE_RATE_HZ = 16_000
        private const val VAD_WINDOW_SAMPLES = 512
    }
}
