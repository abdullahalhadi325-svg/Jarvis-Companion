package com.hadi.jarvis.companion

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.hadi.jarvis.companion.audio.AndroidAudioFrameSource
import com.hadi.jarvis.companion.audio.AudioFrameSource
import com.hadi.jarvis.companion.audio.AudioPipeline
import com.hadi.jarvis.companion.audio.AudioStartResult
import com.hadi.jarvis.companion.controller.ConversationController
import com.hadi.jarvis.companion.controller.InMemoryJourneyLog
import com.hadi.jarvis.companion.controller.JarvisEventBus
import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.core.ActionReceipt
import com.hadi.jarvis.companion.core.ConfirmationMethod
import com.hadi.jarvis.companion.core.DenialReason
import com.hadi.jarvis.companion.core.EventBus
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.phone.AndroidPhoneServiceAdapter
import com.hadi.jarvis.companion.tools.ToolExecutor
import com.hadi.jarvis.companion.diagnostics.BatteryRunKind
import com.hadi.jarvis.companion.diagnostics.ColdWarm
import com.hadi.jarvis.companion.diagnostics.JourneyEventType
import com.hadi.jarvis.companion.diagnostics.JourneyLog
import com.hadi.jarvis.companion.diagnostics.JourneyRecord
import com.hadi.jarvis.companion.diagnostics.MeasurementLog
import com.hadi.jarvis.companion.diagnostics.WakeEnvironment
import com.hadi.jarvis.companion.diagnostics.WakeSessionMode
import com.hadi.jarvis.companion.diagnostics.WakeStats
import com.hadi.jarvis.companion.models.ModelManifestEntry
import com.hadi.jarvis.companion.models.ModelManifestLoader
import com.hadi.jarvis.companion.orb.OrbMeasurementSink
import com.hadi.jarvis.companion.orb.OrbOverlayController
import com.hadi.jarvis.companion.orb.OrbSurfaceView
import com.hadi.jarvis.companion.router.L0BusAdapter
import com.hadi.jarvis.companion.router.L0RuleEngine
import com.hadi.jarvis.companion.speech.KwsEngineEvent
import com.hadi.jarvis.companion.speech.ModelAcquisitionResult
import com.hadi.jarvis.companion.speech.ModelStorageManager
import com.hadi.jarvis.companion.speech.ModelStoragePhase
import com.hadi.jarvis.companion.speech.PersistedModelState
import com.hadi.jarvis.companion.speech.SherpaSpeechEngine
import com.hadi.jarvis.companion.speech.SpeechSpikeEngine
import com.hadi.jarvis.companion.speech.TtsEngineEvent
import com.hadi.jarvis.companion.speech.VadSttEngineEvent
import com.hadi.jarvis.companion.speech.WakeListeningController
import com.hadi.jarvis.companion.speech.WakeListeningControllerProvider
import com.hadi.jarvis.companion.speech.WakeListeningService
import com.hadi.jarvis.companion.speech.WakeServiceCallbacks
import com.hadi.jarvis.companion.ui.BatteryKindUi
import com.hadi.jarvis.companion.ui.BatterySnapshotUi
import com.hadi.jarvis.companion.ui.ConfirmationPromptUi
import com.hadi.jarvis.companion.ui.JarvisPhase1Host
import com.hadi.jarvis.companion.ui.JarvisPhase1HostProvider
import com.hadi.jarvis.companion.ui.JourneyEntryUi
import com.hadi.jarvis.companion.ui.OrbSpikeHost
import com.hadi.jarvis.companion.ui.OrbSpikeHostProvider
import com.hadi.jarvis.companion.ui.SpeechSpikeHost
import com.hadi.jarvis.companion.ui.SpeechSpikeHostProvider
import com.hadi.jarvis.companion.ui.SpeechSpikeUiState
import com.hadi.jarvis.companion.ui.SpikeModelEntryUi
import com.hadi.jarvis.companion.ui.SpikeModelStatus
import com.hadi.jarvis.companion.ui.ThresholdRowUi
import com.hadi.jarvis.companion.ui.WakeEnvCounterUi
import com.hadi.jarvis.companion.ui.WakeEnvUi
import com.hadi.jarvis.companion.ui.WakeMeasureHost
import com.hadi.jarvis.companion.ui.WakeMeasureHostProvider
import com.hadi.jarvis.companion.ui.WakeMeasureUiState
import com.hadi.jarvis.companion.ui.WakeModeUi
import com.hadi.jarvis.companion.ui.WakeReadinessUi
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class JarvisApplication :
    Application(),
    SpeechSpikeHostProvider,
    OrbSpikeHostProvider,
    WakeMeasureHostProvider,
    WakeListeningControllerProvider,
    JarvisPhase1HostProvider {

    override lateinit var speechSpikeHost: SpeechSpikeHost
        private set

    override lateinit var orbSpikeHost: OrbSpikeHost
        private set

    override lateinit var wakeMeasureHost: WakeMeasureHost
        private set

    override lateinit var wakeListeningController: WakeListeningController
        private set

    override lateinit var phase1Host: JarvisPhase1Host
        private set

    override fun onCreate() {
        super.onCreate()
        val measurementLog = MeasurementLog()
        val storageManager = ModelStorageManager(
            filesDir = filesDir,
            contentResolver = contentResolver,
        )
        val speechEngine: SpeechSpikeEngine = SherpaSpeechEngine()
        val orbController = OrbOverlayController(
            appContext = this,
            measurementSink = OrbMeasurementSink { tag, message ->
                measurementLog.log(tag, message)
            },
        )
        val journeyLog = JourneyLog(filesDir = filesDir)
        val micArbiter = AppMicArbiter()

        lateinit var speechCoordinator: AppSpeechSpikeCoordinator
        lateinit var wakeCoordinator: AppWakeMeasureCoordinator
        lateinit var listeningCtrl: AppWakeListeningController
        lateinit var phase1AudioPipeline: AudioPipeline

        val stopPhase1TalkInsideArbiter: (String) -> Unit = { takeoverReasonBn ->
            phase1AudioPipeline.stopForExternalTakeover(takeoverReasonBn)
            if (micArbiter.ownerKind == MicOwnerKind.PHASE1_TALK) {
                micArbiter.ownerKind = MicOwnerKind.NONE
                micArbiter.ownerToken = 0L
            }
        }

        listeningCtrl = AppWakeListeningController(
            appContext = this,
            micArbiter = micArbiter,
            storageManager = storageManager,
            speechEngine = speechEngine,
            measurementLog = measurementLog,
            onStopSpikeMicInsideQueue = {
                speechCoordinator.stopSpikeMicInsideArbiter("Stopped: Wake Measure acquired microphone")
            },
            onStopPhase1TalkInsideQueue = {
                stopPhase1TalkInsideArbiter("Wake Measure মাইক্রোফোন ব্যবহার করছে।")
            },
        )
        wakeListeningController = listeningCtrl

        speechCoordinator = AppSpeechSpikeCoordinator(
            micArbiter = micArbiter,
            loadManifest = { ModelManifestLoader.loadFromAssets(this) },
            storageManager = storageManager,
            speechEngine = speechEngine,
            measurementLog = measurementLog,
            stopWakeForTakeoverInsideQueue = {
                val activeGen = listeningCtrl.stopForExternalTakeoverInsideArbiter(
                    "Wake listening stopped because Speech Spike requested the microphone.",
                )
                if (activeGen > 0L) {
                    wakeCoordinator.onExternalTakeoverStoppedInsideArbiter(
                        reason = "Wake listening stopped because Speech Spike requested the microphone.",
                        targetGeneration = activeGen,
                    )
                }
            },
            stopPhase1TalkInsideQueue = {
                stopPhase1TalkInsideArbiter("Speech Spike মাইক্রোফোন ব্যবহার করছে।")
            },
        )
        speechSpikeHost = speechCoordinator

        orbSpikeHost = AppOrbSpikeHost(
            appContext = this,
            controller = orbController,
            measurementLog = measurementLog,
        )

        wakeCoordinator = AppWakeMeasureCoordinator(
            appContext = this,
            speechSpikeState = speechCoordinator.state,
            listeningController = listeningCtrl,
            orbController = orbController,
            journeyLog = journeyLog,
            measurementLog = measurementLog,
        )
        wakeMeasureHost = wakeCoordinator

        val phase1Scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val phase1JourneyLog = InMemoryJourneyLog(capacity = InMemoryJourneyLog.DEFAULT_CAPACITY)
        val phase1Bus = JarvisEventBus(
            scope = phase1Scope,
            dispatcher = Dispatchers.Default,
            monotonicClockMs = SystemClock::elapsedRealtime,
            journeyLog = phase1JourneyLog,
        )
        val phase1Controller = ConversationController(
            scope = phase1Scope,
            eventBus = phase1Bus,
            journeyLog = phase1JourneyLog,
            monotonicClockMs = SystemClock::elapsedRealtime,
        )
        val rawAudioSource = AndroidAudioFrameSource(this)
        val arbitratedAudioSource = ArbitratedAudioFrameSource(
            delegate = rawAudioSource,
            micArbiter = micArbiter,
            measurementLog = measurementLog,
            stopSpikeInsideArbiter = {
                speechCoordinator.stopSpikeMicInsideArbiter("Stopped: Talk acquired microphone")
            },
            stopWakeInsideArbiter = {
                val activeGen = listeningCtrl.stopForExternalTakeoverInsideArbiter(
                    "Wake listening stopped because Talk requested the microphone.",
                )
                if (activeGen > 0L) {
                    wakeCoordinator.onExternalTakeoverStoppedInsideArbiter(
                        reason = "Wake listening stopped because Talk requested the microphone.",
                        targetGeneration = activeGen,
                    )
                }
            },
        )
        phase1AudioPipeline = AudioPipeline(
            eventBus = phase1Bus,
            frameSource = arbitratedAudioSource,
            journeyLog = phase1JourneyLog,
            consumerScope = phase1Scope,
            consumerDispatcher = Dispatchers.Default,
            monotonicClockMs = SystemClock::elapsedRealtime,
        )
        val phase1L0Adapter = L0BusAdapter(
            engine = L0RuleEngine(
                journeyLog = phase1JourneyLog,
                monotonicClockMs = SystemClock::elapsedRealtime,
            ),
            eventBus = phase1Bus,
        )
        val phoneAdapter = AndroidPhoneServiceAdapter(this)
        val phase1ToolExecutor = ToolExecutor(
            eventBus = phase1Bus,
            phoneAdapter = phoneAdapter,
            journeyLog = phase1JourneyLog,
            scope = phase1Scope,
            workerDispatcher = Dispatchers.IO,
            monotonicClockMs = SystemClock::elapsedRealtime,
        )
        val appPhase1Host = AppPhase1Host(
            scope = phase1Scope,
            eventBus = phase1Bus,
            controller = phase1Controller,
            audioPipeline = phase1AudioPipeline,
            journeyLog = phase1JourneyLog,
            hasRecordPermission = rawAudioSource::hasRecordPermission,
            monotonicClockMs = SystemClock::elapsedRealtime,
        )
        phase1Controller.attachToBus()
        phase1AudioPipeline.attachToBus()
        phase1L0Adapter.attachToBus()
        phase1ToolExecutor.attachToBus()
        appPhase1Host.attachToBus()
        phase1Host = appPhase1Host
    }
}

private enum class MicOwnerKind {
    NONE,
    SPIKE_KWS,
    SPIKE_VAD_STT,
    WAKE,
    PHASE1_TALK,
}

private class AppMicArbiter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val tokenGenerator = AtomicLong(0L)

    @Volatile
    private var arbiterThread: Thread? = null

    @Volatile
    var ownerKind: MicOwnerKind = MicOwnerKind.NONE

    @Volatile
    var ownerToken: Long = 0L

    init {
        scope.launch {
            for (task in queue) {
                arbiterThread = Thread.currentThread()
                try {
                    runCatching { task() }
                        .onFailure { err ->
                            Log.e("JarvisMicArbiter", "Serialized mic task failed", err)
                        }
                } finally {
                    arbiterThread = null
                }
            }
        }
    }

    fun nextToken(): Long = tokenGenerator.incrementAndGet()

    fun enqueue(task: suspend () -> Unit) {
        queue.trySend(task)
    }

    fun <T> runInArbiter(block: suspend () -> T): T {
        if (Thread.currentThread() === arbiterThread) {
            return runBlocking { block() }
        }
        val deferred = CompletableDeferred<T>()
        queue.trySend {
            try {
                deferred.complete(block())
            } catch (t: Throwable) {
                deferred.completeExceptionally(t)
            }
        }
        return runBlocking { deferred.await() }
    }
}

private class ArbitratedAudioFrameSource(
    private val delegate: AudioFrameSource,
    private val micArbiter: AppMicArbiter,
    private val measurementLog: MeasurementLog,
    private val stopSpikeInsideArbiter: suspend () -> Unit,
    private val stopWakeInsideArbiter: suspend () -> Unit,
) : AudioFrameSource {

    @Volatile
    private var activeToken: Long = 0L

    override fun hasRecordPermission(): Boolean = delegate.hasRecordPermission()

    override fun start(
        onFrame: (ShortArray) -> Unit,
        onFailure: (String) -> Unit,
    ): AudioStartResult {
        if (!delegate.hasRecordPermission()) {
            return AudioStartResult.Failed(
                reasonBn = AndroidAudioFrameSource.REASON_NO_PERMISSION_BN,
                detail = "permission_denied",
            )
        }
        return micArbiter.runInArbiter {
            when (micArbiter.ownerKind) {
                MicOwnerKind.WAKE -> {
                    measurementLog.log("MIC_EXCL", "Stopping Wake Measure service before starting Talk")
                    stopWakeInsideArbiter()
                }
                MicOwnerKind.SPIKE_KWS, MicOwnerKind.SPIKE_VAD_STT -> {
                    measurementLog.log("MIC_EXCL", "Stopping Speech Spike before starting Talk")
                    stopSpikeInsideArbiter()
                }
                MicOwnerKind.PHASE1_TALK -> {
                    delegate.stop()
                    micArbiter.ownerKind = MicOwnerKind.NONE
                    micArbiter.ownerToken = 0L
                    activeToken = 0L
                }
                MicOwnerKind.NONE -> Unit
            }

            val token = micArbiter.nextToken()
            micArbiter.ownerKind = MicOwnerKind.PHASE1_TALK
            micArbiter.ownerToken = token
            activeToken = token

            val result = delegate.start(onFrame, onFailure)
            if (result is AudioStartResult.Failed && micArbiter.ownerToken == token) {
                micArbiter.ownerKind = MicOwnerKind.NONE
                micArbiter.ownerToken = 0L
                activeToken = 0L
            }
            result
        }
    }

    override fun stop() {
        micArbiter.runInArbiter {
            delegate.stop()
            val token = activeToken
            if (micArbiter.ownerKind == MicOwnerKind.PHASE1_TALK && micArbiter.ownerToken == token) {
                micArbiter.ownerKind = MicOwnerKind.NONE
                micArbiter.ownerToken = 0L
                activeToken = 0L
            }
        }
    }
}

private class AppSpeechSpikeCoordinator(
    private val micArbiter: AppMicArbiter,
    private val loadManifest: () -> List<ModelManifestEntry>,
    private val storageManager: ModelStorageManager,
    private val speechEngine: SpeechSpikeEngine,
    private val measurementLog: MeasurementLog,
    private val stopWakeForTakeoverInsideQueue: suspend () -> Unit,
    private val stopPhase1TalkInsideQueue: (String) -> Unit,
) : SpeechSpikeHost {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val transferJobs = mutableMapOf<String, Job>()
    private var manifestEntries: List<ModelManifestEntry> = emptyList()

    @Volatile
    private var desiredSpikeMicToken: Long = 0L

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

    suspend fun stopSpikeMicInsideArbiter(reason: String = "Stopped: Wake Measure acquired microphone") {
        desiredSpikeMicToken = 0L
        val hadSpikeMic = micArbiter.ownerKind == MicOwnerKind.SPIKE_KWS ||
            micArbiter.ownerKind == MicOwnerKind.SPIKE_VAD_STT ||
            _state.value.kwsRunning ||
            _state.value.vadSttRunning
        if (micArbiter.ownerKind == MicOwnerKind.SPIKE_KWS) {
            runCatching { speechEngine.stopKws() }
            micArbiter.ownerKind = MicOwnerKind.NONE
            micArbiter.ownerToken = 0L
        } else if (micArbiter.ownerKind == MicOwnerKind.SPIKE_VAD_STT) {
            runCatching { speechEngine.stopVadStt() }
            micArbiter.ownerKind = MicOwnerKind.NONE
            micArbiter.ownerToken = 0L
        }
        if (hadSpikeMic) {
            measurementLog.log("MIC_EXCL", reason)
            _state.update {
                it.copy(
                    kwsRunning = false,
                    vadSttRunning = false,
                    kwsError = if (it.kwsRunning) reason else it.kwsError,
                    vadSttError = if (it.vadSttRunning) reason else it.vadSttError,
                )
            }
        }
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
                        sizeBytes = entry.sizeBytes,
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

        val myToken = micArbiter.nextToken()
        desiredSpikeMicToken = myToken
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

        micArbiter.enqueue {
            if (desiredSpikeMicToken != myToken) {
                return@enqueue
            }
            if (micArbiter.ownerKind == MicOwnerKind.WAKE) {
                measurementLog.log("MIC_EXCL", "Stopping Wake Measure service before starting Speech Spike KWS")
                stopWakeForTakeoverInsideQueue()
            } else if (micArbiter.ownerKind == MicOwnerKind.PHASE1_TALK) {
                measurementLog.log("MIC_EXCL", "Stopping Talk audio capture before starting Speech Spike KWS")
                stopPhase1TalkInsideQueue("Speech Spike KWS মাইক্রোফোন ব্যবহার করছে।")
            } else if (micArbiter.ownerKind == MicOwnerKind.SPIKE_VAD_STT) {
                runCatching { speechEngine.stopVadStt() }
            }
            if (desiredSpikeMicToken != myToken) {
                return@enqueue
            }

            micArbiter.ownerKind = MicOwnerKind.SPIKE_KWS
            micArbiter.ownerToken = myToken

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

                    is KwsEngineEvent.ListeningStarted -> {
                        measurementLog.log("KWS", "AudioRecord loop active for 'jarvis'")
                    }

                    is KwsEngineEvent.KeywordDetected -> {
                        if (micArbiter.ownerToken == myToken) {
                            val mono = formatMs(event.monotonicMs)
                            measurementLog.log("KWS", "Detected '${event.keyword}' at $mono")
                            _state.update { current ->
                                current.copy(
                                    kwsCount = current.kwsCount + 1,
                                    kwsLastDetection = "${event.keyword} @ $mono",
                                )
                            }
                        }
                    }

                    is KwsEngineEvent.Stopped -> {
                        if (micArbiter.ownerToken == myToken) {
                            micArbiter.ownerKind = MicOwnerKind.NONE
                            micArbiter.ownerToken = 0L
                            measurementLog.log("KWS", "Stopped")
                            _state.update { it.copy(kwsRunning = false) }
                        }
                    }

                    is KwsEngineEvent.Failed -> {
                        if (micArbiter.ownerToken == myToken) {
                            micArbiter.ownerKind = MicOwnerKind.NONE
                            micArbiter.ownerToken = 0L
                            measurementLog.log("KWS", "Error: ${event.reason}")
                            _state.update { it.copy(kwsRunning = false, kwsError = event.reason) }
                        }
                    }
                }
            }
        }
    }

    override fun stopKws() {
        desiredSpikeMicToken = 0L
        _state.update { it.copy(kwsRunning = false) }
        micArbiter.enqueue {
            if (micArbiter.ownerKind == MicOwnerKind.SPIKE_KWS) {
                micArbiter.ownerToken = 0L
                runCatching { speechEngine.stopKws() }
                micArbiter.ownerKind = MicOwnerKind.NONE
            }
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

        val myToken = micArbiter.nextToken()
        desiredSpikeMicToken = myToken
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

        micArbiter.enqueue {
            if (desiredSpikeMicToken != myToken) {
                return@enqueue
            }
            if (micArbiter.ownerKind == MicOwnerKind.WAKE) {
                measurementLog.log("MIC_EXCL", "Stopping Wake Measure service before starting Speech Spike VAD+STT")
                stopWakeForTakeoverInsideQueue()
            } else if (micArbiter.ownerKind == MicOwnerKind.PHASE1_TALK) {
                measurementLog.log("MIC_EXCL", "Stopping Talk audio capture before starting Speech Spike VAD+STT")
                stopPhase1TalkInsideQueue("Speech Spike VAD+STT মাইক্রোফোন ব্যবহার করছে।")
            } else if (micArbiter.ownerKind == MicOwnerKind.SPIKE_KWS) {
                runCatching { speechEngine.stopKws() }
            }
            if (desiredSpikeMicToken != myToken) {
                return@enqueue
            }

            micArbiter.ownerKind = MicOwnerKind.SPIKE_VAD_STT
            micArbiter.ownerToken = myToken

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
                        if (micArbiter.ownerToken == myToken) {
                            _state.update { it.copy(partialTranscript = event.text) }
                        }
                    }

                    is VadSttEngineEvent.VadEndOfSpeech -> {
                        measurementLog.log("VAD", "End-of-speech at ${formatMs(event.monotonicMs)}")
                    }

                    is VadSttEngineEvent.FinalTranscript -> {
                        if (micArbiter.ownerToken == myToken) {
                            measurementLog.log("STT", "Final (${formatMs(event.monotonicMs)}): ${event.text}")
                            _state.update { it.copy(finalTranscript = event.text, partialTranscript = "") }
                        }
                    }

                    is VadSttEngineEvent.Stopped -> {
                        if (micArbiter.ownerToken == myToken) {
                            micArbiter.ownerKind = MicOwnerKind.NONE
                            micArbiter.ownerToken = 0L
                            measurementLog.log("VAD_STT", "Stopped")
                            _state.update { it.copy(vadSttRunning = false) }
                        }
                    }

                    is VadSttEngineEvent.Failed -> {
                        if (micArbiter.ownerToken == myToken) {
                            micArbiter.ownerKind = MicOwnerKind.NONE
                            micArbiter.ownerToken = 0L
                            measurementLog.log("VAD_STT", "Error: ${event.reason}")
                            _state.update { it.copy(vadSttRunning = false, vadSttError = event.reason) }
                        }
                    }
                }
            }
        }
    }

    override fun stopVadStt() {
        desiredSpikeMicToken = 0L
        _state.update { it.copy(vadSttRunning = false) }
        micArbiter.enqueue {
            if (micArbiter.ownerKind == MicOwnerKind.SPIKE_VAD_STT) {
                micArbiter.ownerToken = 0L
                runCatching { speechEngine.stopVadStt() }
                micArbiter.ownerKind = MicOwnerKind.NONE
            }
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
        desiredSpikeMicToken = 0L
        micArbiter.enqueue {
            // Release Speech Spike resources only if Wake Measure is NOT the active mic owner
            if (micArbiter.ownerKind != MicOwnerKind.WAKE) {
                micArbiter.ownerKind = MicOwnerKind.NONE
                micArbiter.ownerToken = 0L
                speechEngine.releaseAll()
            } else {
                speechEngine.stopTts()
            }
        }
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

    private fun ModelStoragePhase.toUiStatus(): SpikeModelStatus = when (this) {
        is ModelStoragePhase.Downloading ->
            SpikeModelStatus.Downloading(bytesRead, totalBytes)
        ModelStoragePhase.Verifying ->
            SpikeModelStatus.Verifying
        ModelStoragePhase.Extracting ->
            SpikeModelStatus.Extracting
    }

    private fun SpikeModelStatus.isReady(): Boolean =
        this is SpikeModelStatus.ReadyVerified || this is SpikeModelStatus.ReadyUnverified

    private fun formatMs(ms: Double): String = String.format(Locale.US, "%.1f ms", ms)
}

private class AppOrbSpikeHost(
    private val appContext: Context,
    override val controller: OrbOverlayController,
    private val measurementLog: MeasurementLog,
) : OrbSpikeHost {

    private val _batterySnapshot = MutableStateFlow<BatterySnapshotUi?>(null)
    override val batterySnapshot: StateFlow<BatterySnapshotUi?> = _batterySnapshot.asStateFlow()

    override fun logSpikeEvent(message: String) {
        Log.i(OrbSurfaceView.TAG_LOG, message)
        measurementLog.log("ORB", message)
    }

    override fun captureBatterySnapshot() {
        val nowNs = System.nanoTime()
        val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100f / scale.toFloat()) else null
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val tempC = if (tempTenths != Int.MIN_VALUE) tempTenths / 10f else null
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged > 0

        val summary = String.format(
            Locale.US,
            "pct=%s | temp=%s | charging=%s | monotonicNs=%d",
            pct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "unavailable",
            tempC?.let { String.format(Locale.US, "%.1f C", it) } ?: "unavailable",
            charging,
            nowNs,
        )
        _batterySnapshot.value = BatterySnapshotUi(
            percent = pct,
            tempC = tempC,
            charging = charging,
            monotonicNs = nowNs,
            formattedSummary = summary,
        )
        logSpikeEvent("Battery snapshot: $summary")
    }
}

private class AppWakeListeningController(
    private val appContext: Context,
    private val micArbiter: AppMicArbiter,
    private val storageManager: ModelStorageManager,
    private val speechEngine: SpeechSpikeEngine,
    private val measurementLog: MeasurementLog,
    private val onStopSpikeMicInsideQueue: suspend () -> Unit,
    private val onStopPhase1TalkInsideQueue: () -> Unit,
) : WakeListeningController {

    private val callbacks = LinkedHashSet<WakeServiceCallbacks>()
    private val generationGenerator = AtomicLong(0L)
    private val loopTokenGenerator = AtomicLong(0L)
    private val thresholdLock = Any()

    @Volatile
    private var _isListening = false
    override val isListening: Boolean get() = _isListening

    @Volatile
    private var _isStarting = false
    override val isStarting: Boolean get() = _isStarting

    @Volatile
    private var activeWakeGeneration: Long = 0L

    @Volatile
    private var activeLoopToken: Long = 0L

    @Volatile
    private var cancelledUpToGeneration: Long = 0L

    @Volatile
    private var currentThreshold: Float = KwsEngineEvent.DEFAULT_KEYWORDS_THRESHOLD

    @Volatile
    private var runtimeFailureHandler: ((String) -> Unit)? = null

    private var pendingThresholdTarget: Float? = null
    private val pendingThresholdCallbacks = mutableListOf<(Result<Unit>) -> Unit>()
    private var thresholdWorkerQueued = false

    override fun currentWakeGeneration(): Long = activeWakeGeneration

    override fun registerCallbacks(callbacks: WakeServiceCallbacks) {
        synchronized(this.callbacks) {
            this.callbacks.add(callbacks)
        }
    }

    override fun unregisterCallbacks(callbacks: WakeServiceCallbacks) {
        synchronized(this.callbacks) {
            this.callbacks.remove(callbacks)
        }
    }

    override fun startKwsListening(
        threshold: Float,
        onStarted: (Result<Unit>) -> Unit,
        onRuntimeFailure: (String) -> Unit,
    ) {
        val state = storageManager.inspectState(MODEL_ID_KWS)
        when (state) {
            PersistedModelState.NotDownloaded -> {
                val err = IllegalStateException("Missing KWS model ($MODEL_ID_KWS). Download/import on Speech Spike first.")
                onStarted(Result.failure(err))
                return
            }
            is PersistedModelState.ReadyUnverified -> {
                val err = IllegalStateException("Unverified KWS model ($MODEL_ID_KWS). SHA-256 verification required on Speech Spike.")
                onStarted(Result.failure(err))
                return
            }
            is PersistedModelState.ReadyVerified -> Unit
        }

        val myGen = generationGenerator.incrementAndGet()
        activeWakeGeneration = myGen
        _isStarting = true
        _isListening = false
        runtimeFailureHandler = onRuntimeFailure

        micArbiter.enqueue {
            if (cancelledUpToGeneration >= myGen || activeWakeGeneration != myGen) {
                _isStarting = false
                _isListening = false
                onStarted(Result.failure(CancellationException("Stopped by user before listening started")))
                return@enqueue
            }

            if (micArbiter.ownerKind == MicOwnerKind.SPIKE_KWS || micArbiter.ownerKind == MicOwnerKind.SPIKE_VAD_STT) {
                onStopSpikeMicInsideQueue()
            } else if (micArbiter.ownerKind == MicOwnerKind.PHASE1_TALK) {
                measurementLog.log("MIC_EXCL", "Stopping Talk audio capture before starting Wake Measure")
                onStopPhase1TalkInsideQueue()
            } else if (micArbiter.ownerKind == MicOwnerKind.WAKE) {
                activeLoopToken = 0L
                runCatching { speechEngine.stopKws() }
                micArbiter.ownerKind = MicOwnerKind.NONE
                micArbiter.ownerToken = 0L
            }

            if (cancelledUpToGeneration >= myGen || activeWakeGeneration != myGen) {
                _isStarting = false
                _isListening = false
                onStarted(Result.failure(CancellationException("Stopped by user before listening started")))
                return@enqueue
            }

            val myMicToken = micArbiter.nextToken()
            val myLoopToken = loopTokenGenerator.incrementAndGet()
            activeLoopToken = myLoopToken
            micArbiter.ownerKind = MicOwnerKind.WAKE
            micArbiter.ownerToken = myMicToken

            var startedSignaled = false
            var startFailed = false

            speechEngine.startKws(
                modelDir = storageManager.entryDir(MODEL_ID_KWS),
                keywordsThreshold = threshold,
            ) { event ->
                when (event) {
                    is KwsEngineEvent.ModelLoaded -> {
                        val coldDesc = if (event.coldLoad) {
                            "cold (${String.format(Locale.US, "%.1f", event.loadTimeMs)}ms)"
                        } else {
                            "warm"
                        }
                        measurementLog.log("WAKE", "KWS model load thr=$threshold: $coldDesc")
                    }

                    is KwsEngineEvent.ListeningStarted -> {
                        if (activeLoopToken == myLoopToken && !startedSignaled && !startFailed) {
                            startedSignaled = true
                            _isStarting = false
                            _isListening = true
                            currentThreshold = threshold
                            onStarted(Result.success(Unit))
                            val tReady = System.nanoTime()
                            snapshotCallbacks().forEach {
                                it.onServiceListeningReady(
                                    coldLoad = event.coldLoad,
                                    loadTimeMs = event.loadTimeMs,
                                    threshold = threshold,
                                    tNano = tReady,
                                )
                            }
                        }
                    }

                    is KwsEngineEvent.KeywordDetected -> {
                        if (activeLoopToken == myLoopToken) {
                            val tNano = if (event.rawNanoTime > 0L) event.rawNanoTime else System.nanoTime()
                            snapshotCallbacks().forEach { it.onWakeDetected(tNano, event.score) }
                        }
                    }

                    is KwsEngineEvent.Stopped -> {
                        if (activeLoopToken == myLoopToken) {
                            activeLoopToken = 0L
                            if (micArbiter.ownerToken == myMicToken) {
                                micArbiter.ownerKind = MicOwnerKind.NONE
                                micArbiter.ownerToken = 0L
                            }
                            if (!startedSignaled && !startFailed) {
                                startFailed = true
                                _isStarting = false
                                _isListening = false
                                activeWakeGeneration = 0L
                                runtimeFailureHandler = null
                                onStarted(Result.failure(IllegalStateException("KWS stopped before AudioRecord started")))
                            } else if (_isListening) {
                                _isListening = false
                                _isStarting = false
                                activeWakeGeneration = 0L
                                val handler = runtimeFailureHandler
                                runtimeFailureHandler = null
                                handler?.invoke("KWS listening loop stopped unexpectedly")
                            }
                        }
                    }

                    is KwsEngineEvent.Failed -> {
                        if (activeLoopToken == myLoopToken) {
                            activeLoopToken = 0L
                            if (micArbiter.ownerToken == myMicToken) {
                                micArbiter.ownerKind = MicOwnerKind.NONE
                                micArbiter.ownerToken = 0L
                            }
                            if (!startedSignaled) {
                                if (!startFailed) {
                                    startFailed = true
                                    _isStarting = false
                                    _isListening = false
                                    activeWakeGeneration = 0L
                                    runtimeFailureHandler = null
                                    onStarted(Result.failure(IllegalStateException(event.reason)))
                                }
                            } else if (_isListening) {
                                _isListening = false
                                _isStarting = false
                                activeWakeGeneration = 0L
                                val handler = runtimeFailureHandler
                                runtimeFailureHandler = null
                                handler?.invoke(event.reason)
                            }
                        }
                    }
                }
            }

            if (activeLoopToken == myLoopToken && !startedSignaled && !startFailed) {
                activeLoopToken = 0L
                if (micArbiter.ownerToken == myMicToken) {
                    micArbiter.ownerKind = MicOwnerKind.NONE
                    micArbiter.ownerToken = 0L
                }
                _isStarting = false
                _isListening = false
                activeWakeGeneration = 0L
                runtimeFailureHandler = null
                onStarted(Result.failure(IllegalStateException("KWS loop did not reach AudioRecord ready state")))
            }
        }
    }

    override fun updateThresholdWhileListening(newThreshold: Float, onResult: (Result<Unit>) -> Unit) {
        val shouldQueueWorker = synchronized(thresholdLock) {
            pendingThresholdTarget = newThreshold
            pendingThresholdCallbacks.add(onResult)
            if (thresholdWorkerQueued) {
                false
            } else {
                thresholdWorkerQueued = true
                true
            }
        }
        if (!shouldQueueWorker) return

        micArbiter.enqueue {
            while (true) {
                val (target, batchCallbacks) = synchronized(thresholdLock) {
                    val t = pendingThresholdTarget
                    pendingThresholdTarget = null
                    val cbs = pendingThresholdCallbacks.toList()
                    pendingThresholdCallbacks.clear()
                    if (t == null) {
                        thresholdWorkerQueued = false
                    }
                    t to cbs
                }
                if (target == null) {
                    batchCallbacks.forEach { it(Result.success(Unit)) }
                    break
                }

                if (!_isListening || micArbiter.ownerKind != MicOwnerKind.WAKE) {
                    synchronized(thresholdLock) {
                        thresholdWorkerQueued = false
                    }
                    batchCallbacks.forEach { it(Result.success(Unit)) }
                    break
                }

                val oldThreshold = currentThreshold
                snapshotCallbacks().forEach { it.onThresholdRecreating(target) }

                // Mark old loop intentionally superseded BEFORE startKws stops it.
                activeLoopToken = 0L
                val myMicToken = micArbiter.nextToken()
                val myLoopToken = loopTokenGenerator.incrementAndGet()
                activeLoopToken = myLoopToken
                micArbiter.ownerKind = MicOwnerKind.WAKE
                micArbiter.ownerToken = myMicToken

                var recreatedSignaled = false
                var recreateFailed = false

                speechEngine.startKws(
                    modelDir = storageManager.entryDir(MODEL_ID_KWS),
                    keywordsThreshold = target,
                ) { event ->
                    when (event) {
                        is KwsEngineEvent.ModelLoaded -> {
                            measurementLog.log("WAKE", "KWS spotter loaded for threshold=$target (cold=${event.coldLoad})")
                        }

                        is KwsEngineEvent.ListeningStarted -> {
                            if (activeLoopToken == myLoopToken && !recreatedSignaled && !recreateFailed) {
                                recreatedSignaled = true
                                currentThreshold = target
                                _isListening = true
                            }
                        }

                        is KwsEngineEvent.KeywordDetected -> {
                            if (activeLoopToken == myLoopToken) {
                                val tNano = if (event.rawNanoTime > 0L) event.rawNanoTime else System.nanoTime()
                                snapshotCallbacks().forEach { it.onWakeDetected(tNano, event.score) }
                            }
                        }

                        is KwsEngineEvent.Stopped -> {
                            if (activeLoopToken == myLoopToken) {
                                activeLoopToken = 0L
                                if (micArbiter.ownerToken == myMicToken) {
                                    micArbiter.ownerKind = MicOwnerKind.NONE
                                    micArbiter.ownerToken = 0L
                                }
                                if (!recreatedSignaled && !recreateFailed) {
                                    recreateFailed = true
                                    _isListening = false
                                    activeWakeGeneration = 0L
                                    val handler = runtimeFailureHandler
                                    runtimeFailureHandler = null
                                    val reason = "Spotter stopped while recreating threshold ($target)"
                                    batchCallbacks.forEach { it(Result.failure(IllegalStateException(reason))) }
                                    handler?.invoke(reason)
                                } else if (_isListening) {
                                    _isListening = false
                                    activeWakeGeneration = 0L
                                    val handler = runtimeFailureHandler
                                    runtimeFailureHandler = null
                                    handler?.invoke("KWS listening loop stopped unexpectedly")
                                }
                            }
                        }

                        is KwsEngineEvent.Failed -> {
                            if (activeLoopToken == myLoopToken) {
                                activeLoopToken = 0L
                                if (micArbiter.ownerToken == myMicToken) {
                                    micArbiter.ownerKind = MicOwnerKind.NONE
                                    micArbiter.ownerToken = 0L
                                }
                                if (!recreatedSignaled) {
                                    if (!recreateFailed) {
                                        recreateFailed = true
                                        _isListening = false
                                        activeWakeGeneration = 0L
                                        val handler = runtimeFailureHandler
                                        runtimeFailureHandler = null
                                        batchCallbacks.forEach { it(Result.failure(IllegalStateException(event.reason))) }
                                        handler?.invoke("Threshold recreation failed: ${event.reason}")
                                    }
                                } else if (_isListening) {
                                    _isListening = false
                                    activeWakeGeneration = 0L
                                    val handler = runtimeFailureHandler
                                    runtimeFailureHandler = null
                                    handler?.invoke(event.reason)
                                }
                            }
                        }
                    }
                }

                if (!recreatedSignaled && !recreateFailed) {
                    if (activeLoopToken == myLoopToken) {
                        activeLoopToken = 0L
                        if (micArbiter.ownerToken == myMicToken) {
                            micArbiter.ownerKind = MicOwnerKind.NONE
                            micArbiter.ownerToken = 0L
                        }
                    }
                    _isListening = false
                    activeWakeGeneration = 0L
                    val handler = runtimeFailureHandler
                    runtimeFailureHandler = null
                    val reason = "Spotter did not become ready after threshold change ($target)"
                    synchronized(thresholdLock) {
                        pendingThresholdTarget = null
                        val more = pendingThresholdCallbacks.toList()
                        pendingThresholdCallbacks.clear()
                        thresholdWorkerQueued = false
                        (batchCallbacks + more).forEach { it(Result.failure(IllegalStateException(reason))) }
                    }
                    handler?.invoke(reason)
                    break
                }

                if (recreateFailed) {
                    synchronized(thresholdLock) {
                        pendingThresholdTarget = null
                        val more = pendingThresholdCallbacks.toList()
                        pendingThresholdCallbacks.clear()
                        thresholdWorkerQueued = false
                        more.forEach { it(Result.failure(IllegalStateException("Threshold recreation aborted"))) }
                    }
                    break
                }

                val hasNewerTarget = synchronized(thresholdLock) {
                    pendingThresholdTarget != null
                }
                if (!hasNewerTarget) {
                    val tApplied = System.nanoTime()
                    snapshotCallbacks().forEach {
                        it.onThresholdUpdatedWhileListening(oldThreshold, target, tApplied)
                    }
                    batchCallbacks.forEach { it(Result.success(Unit)) }
                    val done = synchronized(thresholdLock) {
                        if (pendingThresholdTarget == null) {
                            thresholdWorkerQueued = false
                            true
                        } else {
                            false
                        }
                    }
                    if (done) break
                } else {
                    batchCallbacks.forEach { it(Result.success(Unit)) }
                }
            }
        }
    }

    override fun stopKwsListening(expectedGeneration: Long, onComplete: () -> Unit) {
        if (expectedGeneration <= 0L) {
            cancelledUpToGeneration = maxOf(cancelledUpToGeneration, generationGenerator.get())
        } else {
            cancelledUpToGeneration = maxOf(cancelledUpToGeneration, expectedGeneration)
        }
        micArbiter.enqueue {
            if (expectedGeneration > 0L && activeWakeGeneration != expectedGeneration) {
                onComplete()
                return@enqueue
            }
            stopWakeUnlocked()
            onComplete()
        }
    }

    suspend fun stopForExternalTakeoverInsideArbiter(reason: String): Long {
        val capturedGen = activeWakeGeneration
        cancelledUpToGeneration = maxOf(cancelledUpToGeneration, generationGenerator.get())
        stopWakeUnlocked()
        measurementLog.log("MIC_EXCL", reason)
        return capturedGen
    }

    private suspend fun stopWakeUnlocked() {
        activeLoopToken = 0L
        _isStarting = false
        _isListening = false
        activeWakeGeneration = 0L
        runtimeFailureHandler = null
        synchronized(thresholdLock) {
            pendingThresholdTarget = null
            val cbs = pendingThresholdCallbacks.toList()
            pendingThresholdCallbacks.clear()
            thresholdWorkerQueued = false
            cbs.forEach { it(Result.failure(CancellationException("Wake listening stopped"))) }
        }
        if (micArbiter.ownerKind == MicOwnerKind.WAKE) {
            micArbiter.ownerToken = 0L
            runCatching { speechEngine.stopKws() }
            micArbiter.ownerKind = MicOwnerKind.NONE
        }
    }

    override fun reportServiceStartingFromPlatform(tNano: Long) {
        _isStarting = true
        snapshotCallbacks().forEach { it.onServiceStarting(tNano) }
    }

    override fun reportServiceStoppedByUserFromPlatform(reason: String, tNano: Long) {
        _isStarting = false
        _isListening = false
        activeWakeGeneration = 0L
        runtimeFailureHandler = null
        snapshotCallbacks().forEach { it.onServiceStoppedByUser(reason, tNano) }
    }

    override fun reportServiceDiedFromPlatform(reason: String, tNano: Long) {
        _isStarting = false
        _isListening = false
        activeWakeGeneration = 0L
        runtimeFailureHandler = null
        snapshotCallbacks().forEach { it.onServiceDiedUnexpectedly(reason, tNano) }
    }

    override fun reportServiceStartError(reason: String) {
        _isStarting = false
        _isListening = false
        activeWakeGeneration = 0L
        runtimeFailureHandler = null
        snapshotCallbacks().forEach { it.onWakeError(reason) }
    }

    private fun snapshotCallbacks(): List<WakeServiceCallbacks> =
        synchronized(callbacks) { callbacks.toList() }

    companion object {
        private const val MODEL_ID_KWS = "kws-gigaspeech"
    }
}

private class AppWakeMeasureCoordinator(
    private val appContext: Context,
    speechSpikeState: StateFlow<SpeechSpikeUiState>,
    private val listeningController: WakeListeningController,
    private val orbController: OrbOverlayController,
    private val journeyLog: JourneyLog,
    private val measurementLog: MeasurementLog,
) : WakeMeasureHost, WakeServiceCallbacks {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateLock = Any()
    private val _state = MutableStateFlow(WakeMeasureUiState())
    override val state: StateFlow<WakeMeasureUiState> = _state.asStateFlow()

    private val records = mutableListOf<JourneyRecord>()
    private var selectedMode = WakeSessionMode.DETECTION_50
    private var selectedEnv = WakeEnvironment.QUIET_NEAR
    private var selectedBatteryKind = BatteryRunKind.LISTENING_ON
    private var nearMissIntentional = false
    private var activeThreshold = KwsEngineEvent.DEFAULT_KEYWORDS_THRESHOLD
    private var activeSessionId: String? = null
    private var isStarting = false
    private var isListening = false
    private var orbShowingNotReady = false
    private var recreatingSpotter = false
    private var coldPendingForStart = false
    private var lastColdModelLoadMs: Double? = null
    private var kwsModelReady = false
    private var kwsModelStatusText = "Not checked"
    private var lastErrorMessage: String? = null
    private var lastStatusNote: String? = null

    private val watchTicker = object : Runnable {
        override fun run() {
            val shouldTick = synchronized(stateLock) {
                isListening && selectedMode == WakeSessionMode.FALSE_WAKE_WATCH
            }
            if (shouldTick) {
                publishUiState()
                mainHandler.postDelayed(this, 1_000L)
            }
        }
    }

    init {
        listeningController.registerCallbacks(this)
        records.addAll(journeyLog.readAll())
        checkAndLogInterruptedRunOnStartup()
        publishUiState()

        scope.launch {
            speechSpikeState.collect { spikeUi ->
                val kwsEntry = spikeUi.models.firstOrNull { it.id == "kws-gigaspeech" }
                // Only ReadyVerified meets model verification policy.
                synchronized(stateLock) {
                    kwsModelReady = kwsEntry?.status is SpikeModelStatus.ReadyVerified
                    kwsModelStatusText = when (val st = kwsEntry?.status) {
                        null, SpikeModelStatus.NotDownloaded -> "Not downloaded (download on Speech Spike)"
                        is SpikeModelStatus.Downloading -> "Downloading..."
                        SpikeModelStatus.Verifying -> "Verifying SHA-256..."
                        SpikeModelStatus.Extracting -> "Extracting..."
                        is SpikeModelStatus.ReadyVerified -> "Ready (verified SHA-256)"
                        is SpikeModelStatus.ReadyUnverified -> "Unverified — verified SHA-256 required (use Speech Spike)"
                        is SpikeModelStatus.Failed -> "Failed: ${st.reason}"
                    }
                }
                publishUiState()
            }
        }
    }

    private fun checkAndLogInterruptedRunOnStartup() {
        val lastServiceEvent = records.lastOrNull {
            it.eventType == JourneyEventType.SERVICE_STARTED ||
                it.eventType == JourneyEventType.SERVICE_STOPPED ||
                it.eventType == JourneyEventType.SERVICE_DIED
        }
        if (lastServiceEvent?.eventType == JourneyEventType.SERVICE_STARTED) {
            val diedRec = buildDeviceRecord(
                eventType = JourneyEventType.SERVICE_DIED,
                monotonicNs = System.nanoTime(),
                sessionModeOverride = if (lastServiceEvent.sessionId != null) lastServiceEvent.sessionMode else null,
                sessionIdOverride = lastServiceEvent.sessionId,
                environmentOverride = lastServiceEvent.environment ?: selectedEnv,
                thresholdOverride = lastServiceEvent.threshold ?: activeThreshold,
                note = "process killed or restarted while service was listening",
            )
            appendRecord(diedRec)
            lastStatusNote = "Previous listening session ended unexpectedly (service_died logged)."
        }
    }

    override fun selectMode(mode: WakeModeUi) {
        synchronized(stateLock) {
            if (isListening || isStarting) return
            selectedMode = when (mode) {
                WakeModeUi.DETECTION_50 -> WakeSessionMode.DETECTION_50
                WakeModeUi.FALSE_WAKE_WATCH -> WakeSessionMode.FALSE_WAKE_WATCH
                WakeModeUi.BATTERY_RUN -> WakeSessionMode.BATTERY_RUN
                WakeModeUi.THRESHOLD_TUNING -> WakeSessionMode.THRESHOLD_TUNING
            }
            lastStatusNote = "Mode selected: ${selectedMode.label}"
        }
        publishUiState()
    }

    override fun selectEnvironment(env: WakeEnvUi) {
        val mapped = when (env) {
            WakeEnvUi.QUIET_NEAR -> WakeEnvironment.QUIET_NEAR
            WakeEnvUi.QUIET_1M -> WakeEnvironment.QUIET_1M
            WakeEnvUi.FAR -> WakeEnvironment.FAR
            WakeEnvUi.NOISY -> WakeEnvironment.NOISY
            WakeEnvUi.POCKET -> WakeEnvironment.POCKET
        }
        synchronized(stateLock) {
            val prev = selectedEnv
            if (prev != mapped) {
                selectedEnv = mapped
                lastStatusNote = "Environment set to ${mapped.label}"
                measurementLog.log("WAKE", "Environment changed: ${prev.wire} -> ${mapped.wire}")
                if ((isListening || isStarting) && activeSessionId != null) {
                    appendRecord(
                        buildDeviceRecord(
                            eventType = JourneyEventType.ENVIRONMENT_CHANGED,
                            monotonicNs = System.nanoTime(),
                            environmentOverride = mapped,
                            note = "${prev.wire} -> ${mapped.wire}",
                        ),
                    )
                }
            }
        }
        publishUiState()
    }

    override fun setNearMissIntentional(enabled: Boolean) {
        synchronized(stateLock) {
            nearMissIntentional = enabled
        }
        publishUiState()
    }

    override fun updateThreshold(threshold: Float) {
        val clamped = threshold.coerceIn(0.05f, 0.60f)
        val shouldRecreateWhileListening: Boolean
        synchronized(stateLock) {
            if ((isListening || isStarting) && selectedMode == WakeSessionMode.DETECTION_50) {
                return
            }
            if (isStarting) return
            val old = activeThreshold
            if (!isListening) {
                if (kotlin.math.abs(clamped - old) < 0.001f) return
                activeThreshold = clamped
                lastStatusNote = String.format(
                    Locale.US,
                    "Threshold %.2f saved for next start (not currently listening)",
                    clamped,
                )
                appendRecord(
                    buildDeviceRecord(
                        eventType = JourneyEventType.THRESHOLD_CHANGED,
                        monotonicNs = System.nanoTime(),
                        sessionModeOverride = null,
                        sessionIdOverride = null,
                        thresholdOverride = clamped,
                        note = String.format(
                            Locale.US,
                            "old=%.2f new=%.2f spotter_recreated=false saved_for_next_start=true",
                            old,
                            clamped,
                        ),
                    ),
                )
                measurementLog.log(
                    "WAKE",
                    String.format(Locale.US, "Threshold saved for next start: %.2f -> %.2f", old, clamped),
                )
                shouldRecreateWhileListening = false
            } else {
                activeThreshold = clamped
                recreatingSpotter = true
                lastStatusNote = String.format(Locale.US, "Recreating spotter for threshold %.2f...", clamped)
                shouldRecreateWhileListening = true
            }
        }
        publishUiState()
        if (shouldRecreateWhileListening) {
            listeningController.updateThresholdWhileListening(clamped) { result ->
                result.onFailure { err ->
                    if (err !is CancellationException) {
                        mainHandler.post {
                            synchronized(stateLock) {
                                recreatingSpotter = false
                                lastErrorMessage = "Failed to recreate spotter for thr=$clamped: ${err.message}"
                            }
                            publishUiState()
                        }
                    }
                }
            }
        }
    }

    override fun startListening() {
        synchronized(stateLock) {
            if (isListening || isStarting) return
            if (!kwsModelReady) {
                lastErrorMessage = "Verified KWS model required before starting."
                publishUiState()
                return
            }
            lastErrorMessage = null
            lastStatusNote = "Starting KWS spotter & AudioRecord..."
            isStarting = true
            orbShowingNotReady = false
            recreatingSpotter = false
        }
        publishUiState()
        runCatching {
            WakeListeningService.start(appContext, activeThreshold)
        }.onFailure { err ->
            val reason = "Failed to start wake service: ${err.message ?: err::class.java.simpleName}"
            listeningController.reportServiceStartError(reason)
        }
    }

    override fun stopListening() {
        orbController.dismissWakeOverlayImmediatelyIfShowing("listening_stopped")
        WakeListeningService.stop(appContext)
    }

    fun onExternalTakeoverStoppedInsideArbiter(reason: String, targetGeneration: Long) {
        mainHandler.post {
            val wasActive = synchronized(stateLock) {
                val had = isListening || isStarting
                if (had) {
                    val sid = activeSessionId
                    val modeSnap = if (sid != null) selectedMode else null
                    appendRecord(
                        buildDeviceRecord(
                            eventType = JourneyEventType.SERVICE_STOPPED,
                            monotonicNs = System.nanoTime(),
                            sessionModeOverride = modeSnap,
                            sessionIdOverride = sid,
                            note = reason,
                        ),
                    )
                    isStarting = false
                    isListening = false
                    orbShowingNotReady = false
                    recreatingSpotter = false
                    activeSessionId = null
                    lastStatusNote = reason
                }
                had
            }
            if (wasActive) {
                mainHandler.removeCallbacks(watchTicker)
                orbController.dismissWakeOverlayImmediatelyIfShowing("external_mic_takeover")
                measurementLog.log("WAKE", reason)
                publishUiState()
            }
            WakeListeningService.stop(appContext, targetGeneration = targetGeneration)
        }
    }

    override fun markMiss() {
        synchronized(stateLock) {
            if (!isListening || activeSessionId == null) return
            appendRecord(
                buildDeviceRecord(
                    eventType = JourneyEventType.MISSED,
                    monotonicNs = System.nanoTime(),
                    note = "manual mark miss",
                ),
            )
            measurementLog.log("WAKE", "Missed call logged (env=${selectedEnv.wire}, thr=$activeThreshold)")
        }
        publishUiState()
    }

    override fun markFalseWake() {
        synchronized(stateLock) {
            if (!isListening || activeSessionId == null) return
            appendRecord(
                buildDeviceRecord(
                    eventType = JourneyEventType.FALSE_WAKE,
                    monotonicNs = System.nanoTime(),
                    nearMissLabel = if (nearMissIntentional) true else null,
                    note = "manual mark false wake",
                ),
            )
            measurementLog.log("WAKE", "False wake logged manually (env=${selectedEnv.wire}, nearMiss=$nearMissIntentional)")
        }
        publishUiState()
    }

    override fun selectBatteryKind(kind: BatteryKindUi) {
        val snap = synchronized(records) { records.toList() }
        val activeBat = WakeStats.computeLatestBatterySummary(snap)
        if (activeBat != null && activeBat.endRecord == null) return
        selectedBatteryKind = when (kind) {
            BatteryKindUi.LISTENING_ON -> BatteryRunKind.LISTENING_ON
            BatteryKindUi.LISTENING_OFF -> BatteryRunKind.LISTENING_OFF
        }
        publishUiState()
    }

    override fun startBatterySession() {
        val snap = synchronized(records) { records.toList() }
        val existing = WakeStats.computeLatestBatterySummary(snap)
        if (existing != null && existing.endRecord == null) {
            return
        }
        val rec = buildDeviceRecord(
            eventType = JourneyEventType.BATTERY_START,
            monotonicNs = System.nanoTime(),
            sessionModeOverride = WakeSessionMode.BATTERY_RUN,
            sessionIdOverride = null,
            batteryRunKind = selectedBatteryKind,
            note = "battery measurement started (${selectedBatteryKind.wire})",
        )
        appendRecord(rec)
        measurementLog.log("WAKE_BAT", "Battery start (${selectedBatteryKind.wire}): pct=${rec.batteryPercent}, charging=${rec.charging}")
        publishUiState()
    }

    override fun endBatterySession() {
        val snap = synchronized(records) { records.toList() }
        val activeBat = WakeStats.computeLatestBatterySummary(snap)
        if (activeBat == null || activeBat.endRecord != null) {
            return
        }
        val runKind = activeBat.runKind
        val rec = buildDeviceRecord(
            eventType = JourneyEventType.BATTERY_END,
            monotonicNs = System.nanoTime(),
            sessionModeOverride = WakeSessionMode.BATTERY_RUN,
            sessionIdOverride = null,
            batteryRunKind = runKind,
            note = "battery measurement ended (${runKind.wire})",
        )
        appendRecord(rec)
        measurementLog.log("WAKE_BAT", "Battery end (${runKind.wire}): pct=${rec.batteryPercent}, charging=${rec.charging}")
        publishUiState()
    }

    override fun formattedExportSummary(): String = WakeStats.formatExportSummary(
        records = synchronized(records) { records.toList() },
        activeMode = selectedMode,
        activeSessionId = activeSessionId,
        activeThreshold = activeThreshold,
        nowMonotonicNs = System.nanoTime(),
        sessionActive = isListening,
    )

    override fun clearJourneyLog() {
        synchronized(stateLock) {
            if (isListening || isStarting) return
            journeyLog.clear()
            synchronized(records) {
                records.clear()
            }
            activeSessionId = null
            lastErrorMessage = null
            lastStatusNote = "Journey log cleared."
        }
        publishUiState()
    }

    // WakeServiceCallbacks (called from platform service / engine)

    override fun onServiceStarting(tNano: Long) {
        mainHandler.post {
            synchronized(stateLock) {
                if (!isListening) {
                    isStarting = true
                    lastStatusNote = "Starting KWS spotter & AudioRecord..."
                }
            }
            publishUiState()
        }
    }

    override fun onServiceListeningReady(
        coldLoad: Boolean,
        loadTimeMs: Double,
        threshold: Float,
        tNano: Long,
    ) {
        mainHandler.post {
            val newSessionId = "s_${tNano}"
            val modeSnap: WakeSessionMode
            synchronized(stateLock) {
                activeSessionId = newSessionId
                activeThreshold = threshold
                isStarting = false
                isListening = true
                orbShowingNotReady = false
                recreatingSpotter = false
                coldPendingForStart = true
                lastColdModelLoadMs = if (coldLoad) loadTimeMs else null
                lastStatusNote = null
                lastErrorMessage = null
                modeSnap = selectedMode

                appendRecord(
                    buildDeviceRecord(
                        eventType = JourneyEventType.SESSION_STARTED,
                        monotonicNs = tNano,
                        sessionModeOverride = modeSnap,
                        sessionIdOverride = newSessionId,
                        thresholdOverride = threshold,
                        modelLoadMs = if (coldLoad) loadTimeMs else null,
                        note = "mode=${modeSnap.wire}",
                    ),
                )
                appendRecord(
                    buildDeviceRecord(
                        eventType = JourneyEventType.SERVICE_STARTED,
                        monotonicNs = tNano,
                        sessionModeOverride = modeSnap,
                        sessionIdOverride = newSessionId,
                        thresholdOverride = threshold,
                        note = "kws + AudioRecord active",
                    ),
                )
            }
            measurementLog.log(
                "WAKE",
                String.format(
                    Locale.US,
                    "Listening READY (session=%s, thr=%.2f, mode=%s, load=%s)",
                    newSessionId,
                    threshold,
                    modeSnap.wire,
                    if (coldLoad) String.format(Locale.US, "cold %.1fms", loadTimeMs) else "warm",
                ),
            )
            mainHandler.removeCallbacks(watchTicker)
            if (modeSnap == WakeSessionMode.FALSE_WAKE_WATCH) {
                mainHandler.postDelayed(watchTicker, 1_000L)
            }
            publishUiState()
        }
    }

    override fun onThresholdRecreating(targetThreshold: Float) {
        mainHandler.post {
            synchronized(stateLock) {
                if (isListening) {
                    recreatingSpotter = true
                    lastStatusNote = String.format(Locale.US, "Recreating spotter for threshold %.2f...", targetThreshold)
                }
            }
            publishUiState()
        }
    }

    override fun onThresholdUpdatedWhileListening(
        oldThreshold: Float,
        newThreshold: Float,
        tNano: Long,
    ) {
        mainHandler.post {
            synchronized(stateLock) {
                activeThreshold = newThreshold
                recreatingSpotter = false
                lastStatusNote = String.format(Locale.US, "Threshold %.2f -> %.2f (spotter recreated & listening)", oldThreshold, newThreshold)
                appendRecord(
                    buildDeviceRecord(
                        eventType = JourneyEventType.THRESHOLD_CHANGED,
                        monotonicNs = tNano,
                        thresholdOverride = newThreshold,
                        note = String.format(Locale.US, "old=%.2f new=%.2f spotter_recreated=true listening=true", oldThreshold, newThreshold),
                    ),
                )
            }
            measurementLog.log(
                "WAKE",
                String.format(Locale.US, "Threshold committed: %.2f -> %.2f (spotter recreated & listening)", oldThreshold, newThreshold),
            )
            publishUiState()
        }
    }

    override fun onServiceStoppedByUser(reason: String, tNano: Long) {
        mainHandler.post {
            synchronized(stateLock) {
                val wasActive = isListening || isStarting
                val sid = activeSessionId
                isStarting = false
                isListening = false
                orbShowingNotReady = false
                recreatingSpotter = false
                if (wasActive) {
                    appendRecord(
                        buildDeviceRecord(
                            eventType = JourneyEventType.SERVICE_STOPPED,
                            monotonicNs = tNano,
                            sessionModeOverride = if (sid != null) selectedMode else null,
                            sessionIdOverride = sid,
                            note = reason,
                        ),
                    )
                }
                activeSessionId = null
            }
            mainHandler.removeCallbacks(watchTicker)
            orbController.dismissWakeOverlayImmediatelyIfShowing("service_stopped")
            measurementLog.log("WAKE", "Service stopped ($reason)")
            publishUiState()
        }
    }

    override fun onServiceDiedUnexpectedly(reason: String, tNano: Long) {
        mainHandler.post {
            synchronized(stateLock) {
                val wasActive = isListening || isStarting
                val sid = activeSessionId
                isStarting = false
                isListening = false
                orbShowingNotReady = false
                recreatingSpotter = false
                lastErrorMessage = "Wake service stopped unexpectedly: $reason"
                if (wasActive) {
                    appendRecord(
                        buildDeviceRecord(
                            eventType = JourneyEventType.SERVICE_DIED,
                            monotonicNs = tNano,
                            sessionModeOverride = if (sid != null) selectedMode else null,
                            sessionIdOverride = sid,
                            note = reason,
                        ),
                    )
                }
                activeSessionId = null
            }
            mainHandler.removeCallbacks(watchTicker)
            orbController.dismissWakeOverlayImmediatelyIfShowing("service_died")
            measurementLog.log("WAKE", "Service died unexpectedly: $reason")
            publishUiState()
        }
    }

    private data class PendingDetectionDispatch(
        val eventKind: JourneyEventType,
        val modeSnapshot: WakeSessionMode,
        val sessionSnapshot: String,
        val envSnapshot: WakeEnvironment,
        val thrSnapshot: Float,
        val cw: ColdWarm,
        val loadMsForRecord: Double?,
        val nearMissSnap: Boolean?,
    )

    override fun onWakeDetected(rawNanoTime: Long, score: Float?) {
        // Sample device state and persist initial detection IMMEDIATELY on callback thread so
        // a concurrent stop before mainHandler.post executes never drops the detection.
        val dispatch: PendingDetectionDispatch = synchronized(stateLock) {
            val sid = activeSessionId ?: return
            if (!isListening && !isStarting) return

            if (orbShowingNotReady || recreatingSpotter) {
                val reasonNote = if (recreatingSpotter) {
                    "suppressed while recreating spotter"
                } else {
                    "suppressed while orb showing"
                }
                appendRecord(
                    buildDeviceRecord(
                        eventType = JourneyEventType.SUPPRESSED_WHILE_NOT_READY,
                        monotonicNs = rawNanoTime,
                        sessionModeOverride = selectedMode,
                        sessionIdOverride = sid,
                        environmentOverride = selectedEnv,
                        thresholdOverride = activeThreshold,
                        score = score,
                        tKwsCallbackNs = rawNanoTime,
                        note = reasonNote,
                    ),
                )
                measurementLog.log("WAKE", "Detection $reasonNote (NOT READY)")
                mainHandler.post { publishUiState() }
                return
            }

            val cw = if (coldPendingForStart) {
                coldPendingForStart = false
                ColdWarm.COLD
            } else {
                ColdWarm.WARM
            }
            val loadMsForRecord = if (cw == ColdWarm.COLD) lastColdModelLoadMs.also { lastColdModelLoadMs = null } else null

            val eventKind = if (selectedMode == WakeSessionMode.FALSE_WAKE_WATCH) {
                JourneyEventType.FALSE_WAKE
            } else {
                JourneyEventType.DETECTED
            }
            val nearMissSnap = if (eventKind == JourneyEventType.FALSE_WAKE && nearMissIntentional) true else null

            val initialDetection = buildDeviceRecord(
                eventType = eventKind,
                monotonicNs = rawNanoTime,
                sessionModeOverride = selectedMode,
                sessionIdOverride = sid,
                environmentOverride = selectedEnv,
                thresholdOverride = activeThreshold,
                score = score,
                coldWarm = cw,
                tKwsCallbackNs = rawNanoTime,
                tOrbFirstFrameNs = null,
                tListeningReadyNs = null,
                orbShown = null,
                orbNotShownReason = null,
                modelLoadMs = loadMsForRecord,
                nearMissLabel = nearMissSnap,
                note = "initial_detection",
            )
            appendRecord(initialDetection)
            orbShowingNotReady = true

            PendingDetectionDispatch(
                eventKind = eventKind,
                modeSnapshot = selectedMode,
                sessionSnapshot = sid,
                envSnapshot = selectedEnv,
                thrSnapshot = activeThreshold,
                cw = cw,
                loadMsForRecord = loadMsForRecord,
                nearMissSnap = nearMissSnap,
            )
        }

        mainHandler.post {
            val stillListeningSameSession = synchronized(stateLock) {
                isListening && activeSessionId == dispatch.sessionSnapshot
            }
            if (!stillListeningSameSession) {
                val readyNs = System.nanoTime()
                val outcomeRec = buildDeviceRecord(
                    eventType = JourneyEventType.DETECTION_OUTCOME,
                    monotonicNs = readyNs,
                    sessionModeOverride = dispatch.modeSnapshot,
                    sessionIdOverride = dispatch.sessionSnapshot,
                    environmentOverride = dispatch.envSnapshot,
                    thresholdOverride = dispatch.thrSnapshot,
                    score = score,
                    coldWarm = dispatch.cw,
                    tKwsCallbackNs = rawNanoTime,
                    tOrbFirstFrameNs = null,
                    tListeningReadyNs = readyNs,
                    orbShown = false,
                    orbNotShownReason = "listening_stopped_before_overlay",
                    modelLoadMs = dispatch.loadMsForRecord,
                    nearMissLabel = dispatch.nearMissSnap,
                    note = "outcome:listening_stopped_before_overlay",
                )
                appendRecord(outcomeRec)
                synchronized(stateLock) {
                    orbShowingNotReady = false
                }
                measurementLog.log("WAKE", "${dispatch.eventKind.wire} (${dispatch.cw.wire}): orb_shown=false (listening stopped before overlay)")
                publishUiState()
                return@post
            }

            publishUiState()

            val recordedFirstFrameNs = AtomicReference<Long?>(null)
            val overlayResult = orbController.showWakeListeningOverlay(
                tKwsCallbackNanos = rawNanoTime,
                onFirstFrame = { firstFrameNs ->
                    recordedFirstFrameNs.compareAndSet(null, firstFrameNs)
                },
                onCompleted = { tListeningReadyNs, dismissReason ->
                    val firstFrameNs = recordedFirstFrameNs.get()
                    val outcomeRec = buildDeviceRecord(
                        eventType = JourneyEventType.DETECTION_OUTCOME,
                        monotonicNs = tListeningReadyNs,
                        sessionModeOverride = dispatch.modeSnapshot,
                        sessionIdOverride = dispatch.sessionSnapshot,
                        environmentOverride = dispatch.envSnapshot,
                        thresholdOverride = dispatch.thrSnapshot,
                        score = score,
                        coldWarm = dispatch.cw,
                        tKwsCallbackNs = rawNanoTime,
                        tOrbFirstFrameNs = firstFrameNs,
                        tListeningReadyNs = tListeningReadyNs,
                        orbShown = firstFrameNs != null,
                        orbNotShownReason = if (firstFrameNs == null) dismissReason else null,
                        modelLoadMs = dispatch.loadMsForRecord,
                        nearMissLabel = dispatch.nearMissSnap,
                        note = "outcome:$dismissReason",
                    )
                    appendRecord(outcomeRec)
                    synchronized(stateLock) {
                        orbShowingNotReady = false
                    }
                    val latMs = firstFrameNs?.let { (it - rawNanoTime) / 1_000_000.0 }
                    measurementLog.log(
                        "WAKE",
                        String.format(
                            Locale.US,
                            "${dispatch.eventKind.wire} (${dispatch.cw.wire}, env=${dispatch.envSnapshot.wire}, thr=%.2f): orb_shown=%s latency=%s",
                            dispatch.thrSnapshot,
                            outcomeRec.orbShown,
                            latMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "n/a",
                        ),
                    )
                    publishUiState()
                },
            )

            if (overlayResult.isFailure) {
                val reason = overlayResult.exceptionOrNull()?.message ?: "overlay not shown"
                val readyNs = System.nanoTime()
                val outcomeRec = buildDeviceRecord(
                    eventType = JourneyEventType.DETECTION_OUTCOME,
                    monotonicNs = readyNs,
                    sessionModeOverride = dispatch.modeSnapshot,
                    sessionIdOverride = dispatch.sessionSnapshot,
                    environmentOverride = dispatch.envSnapshot,
                    thresholdOverride = dispatch.thrSnapshot,
                    score = score,
                    coldWarm = dispatch.cw,
                    tKwsCallbackNs = rawNanoTime,
                    tOrbFirstFrameNs = null,
                    tListeningReadyNs = readyNs,
                    orbShown = false,
                    orbNotShownReason = reason,
                    modelLoadMs = dispatch.loadMsForRecord,
                    nearMissLabel = dispatch.nearMissSnap,
                    note = "overlay_denied_or_failed",
                )
                appendRecord(outcomeRec)
                synchronized(stateLock) {
                    orbShowingNotReady = false
                    lastStatusNote = "Detection logged with orb_shown=false ($reason)"
                }
                measurementLog.log("WAKE", "${dispatch.eventKind.wire} (${dispatch.cw.wire}): orb_shown=false ($reason)")
                publishUiState()
            }
        }
    }

    override fun onWakeError(reason: String) {
        mainHandler.post {
            synchronized(stateLock) {
                val sid = activeSessionId
                isStarting = false
                isListening = false
                orbShowingNotReady = false
                recreatingSpotter = false
                appendRecord(
                    buildDeviceRecord(
                        eventType = JourneyEventType.SERVICE_DIED,
                        monotonicNs = System.nanoTime(),
                        sessionModeOverride = if (sid != null) selectedMode else null,
                        sessionIdOverride = sid,
                        note = reason,
                    ),
                )
                activeSessionId = null
                lastStatusNote = null
                lastErrorMessage = reason
            }
            mainHandler.removeCallbacks(watchTicker)
            orbController.dismissWakeOverlayImmediatelyIfShowing("wake_error")
            measurementLog.log("WAKE", "Start/wake error (service_died): $reason")
            publishUiState()
        }
    }

    private fun appendRecord(record: JourneyRecord) {
        synchronized(records) {
            records.add(record)
        }
        journeyLog.append(record)
    }

    private fun buildDeviceRecord(
        eventType: JourneyEventType,
        monotonicNs: Long,
        sessionModeOverride: WakeSessionMode? = if (activeSessionId != null) selectedMode else null,
        sessionIdOverride: String? = activeSessionId,
        environmentOverride: WakeEnvironment = selectedEnv,
        thresholdOverride: Float = activeThreshold,
        score: Float? = null,
        coldWarm: ColdWarm? = null,
        tKwsCallbackNs: Long? = null,
        tOrbFirstFrameNs: Long? = null,
        tListeningReadyNs: Long? = null,
        orbShown: Boolean? = null,
        orbNotShownReason: String? = null,
        modelLoadMs: Double? = null,
        batteryRunKind: BatteryRunKind? = null,
        nearMissLabel: Boolean? = null,
        note: String? = null,
    ): JourneyRecord {
        val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100f / scale.toFloat()) else null
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val tempC = if (tempTenths != Int.MIN_VALUE) tempTenths / 10f else null
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val charging = if (intent != null) {
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL ||
                plugged > 0
        } else {
            null
        }

        val bm = appContext.getSystemService(BatteryManager::class.java)
        val rawCharge = bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val chargeCounterUah = rawCharge?.takeIf { it != Long.MIN_VALUE && it > 0L }

        val pm = appContext.getSystemService(PowerManager::class.java)
        val screenOn = pm?.isInteractive
        val thermalStatus = runCatching { pm?.currentThermalStatus?.let(::thermalName) }.getOrNull()

        return JourneyRecord(
            eventType = eventType,
            monotonicNs = monotonicNs,
            sessionMode = sessionModeOverride,
            sessionId = sessionIdOverride,
            environment = environmentOverride,
            threshold = thresholdOverride,
            score = score,
            coldWarm = coldWarm,
            tKwsCallbackNs = tKwsCallbackNs,
            tOrbFirstFrameNs = tOrbFirstFrameNs,
            tListeningReadyNs = tListeningReadyNs,
            orbShown = orbShown,
            orbNotShownReason = orbNotShownReason,
            screenOn = screenOn,
            charging = charging,
            batteryPercent = pct,
            batteryTempC = tempC,
            chargeCounterUah = chargeCounterUah,
            thermalStatus = thermalStatus,
            modelLoadMs = modelLoadMs,
            batteryRunKind = batteryRunKind,
            nearMissLabel = nearMissLabel,
            note = note,
        )
    }

    private fun thermalName(code: Int): String = when (code) {
        PowerManager.THERMAL_STATUS_NONE -> "NONE"
        PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT"
        PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE"
        PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"
        PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"
        PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"
        PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"
        else -> "UNKNOWN($code)"
    }

    private fun publishUiState() {
        val snapshotRecords = synchronized(records) { records.toList() }
        val nowNs = System.nanoTime()

        val readiness = when {
            !isListening -> WakeReadinessUi.OFF
            recreatingSpotter -> WakeReadinessUi.NOT_READY_RECREATING
            orbShowingNotReady -> WakeReadinessUi.NOT_READY
            else -> WakeReadinessUi.READY
        }

        val call50 = WakeStats.aggregate50CallCounters(snapshotRecords, activeSessionId)
        val envCounterUis = WakeEnvironment.gateEnvironments.map { env ->
            val c = call50.countersByEnvironment.getValue(env)
            WakeEnvCounterUi(
                env = env.toUi(),
                detected = c.detected,
                missed = c.missed,
                target = c.target,
                overTarget = c.exceedsTarget,
            )
        }

        val fwStats = WakeStats.computeFalseWakeWatchStats(
            records = snapshotRecords,
            sessionId = if (selectedMode == WakeSessionMode.FALSE_WAKE_WATCH) activeSessionId else null,
            nowMonotonicNs = nowNs,
            sessionActive = isListening && selectedMode == WakeSessionMode.FALSE_WAKE_WATCH,
        )
        val thrRows = WakeStats.aggregateThresholdComparisons(snapshotRecords).map { row ->
            ThresholdRowUi(
                threshold = row.threshold,
                detected = row.detectedCount,
                missed = row.missedCount,
                falseWakes = row.falseWakeCount,
            )
        }

        val primaryLatency = WakeStats.computePrimaryScopedLatency(
            records = snapshotRecords,
            activeSessionId = activeSessionId,
            activeThreshold = activeThreshold,
            sessionActive = isListening,
        )
        val batSummary = WakeStats.computeLatestBatterySummary(snapshotRecords)
        val batActive = batSummary != null && batSummary.endRecord == null
        val batText = if (batSummary == null) {
            "No battery session recorded yet."
        } else {
            val s = batSummary.startRecord
            val e = batSummary.endRecord
            buildString {
                appendLine("Kind: ${batSummary.runKind.label}")
                appendLine("Start: pct=${fmtPct(s.batteryPercent)}, temp=${fmtTemp(s.batteryTempC)}, chg=${s.charging}, cc=${s.chargeCounterUah ?: "unavail"}")
                if (e != null) {
                    appendLine("End:   pct=${fmtPct(e.batteryPercent)}, temp=${fmtTemp(e.batteryTempC)}, chg=${e.charging}, cc=${e.chargeCounterUah ?: "unavail"}")
                    appendLine("Elapsed: ${WakeStats.formatDurationHms(batSummary.elapsedNanos)} | Rate: ${batSummary.percentPerHour?.let { String.format(Locale.US, "%.2f %%/hr", it) } ?: "n/a"}")
                } else {
                    appendLine("End: session running (press End battery session after 2-3h screen-off run)")
                }
                append(batSummary.coarseStepNote)
            }
        }

        val recentLines = snapshotRecords.takeLast(25).reversed().map { r ->
            val lat = if (r.orbShown == true && r.tKwsCallbackNs != null && r.tOrbFirstFrameNs != null) {
                String.format(Locale.US, " lat=%.1fms", (r.tOrbFirstFrameNs - r.tKwsCallbackNs) / 1_000_000.0)
            } else if (r.orbShown == false) {
                " orb=false(${r.orbNotShownReason ?: "?"})"
            } else {
                ""
            }
            val cw = r.coldWarm?.let { " [${it.wire}]" } ?: ""
            val env = r.environment?.let { " env=${it.wire}" } ?: ""
            val thr = r.threshold?.let { String.format(Locale.US, " thr=%.2f", it) } ?: ""
            val note = r.note?.let { " ($it)" } ?: ""
            "${r.eventType.wire}$cw$env$thr$lat$note"
        }

        _state.value = WakeMeasureUiState(
            kwsModelReady = kwsModelReady,
            kwsModelStatusText = kwsModelStatusText,
            readiness = readiness,
            isStarting = isStarting,
            isListening = isListening,
            selectedMode = selectedMode.toUi(),
            selectedEnv = selectedEnv.toUi(),
            nearMissIntentional = nearMissIntentional,
            threshold = activeThreshold,
            isThresholdLocked = isListening && selectedMode == WakeSessionMode.DETECTION_50,
            errorMessage = lastErrorMessage,
            statusNote = lastStatusNote,
            envCounters = envCounterUis,
            gateDetectedTotal = call50.gateDetectedTotal,
            gateMissedTotal = call50.gateMissedTotal,
            gateCompletedTotal = call50.gateCompletedTotal,
            gateTargetTotal = call50.gateTargetTotal,
            pocketDetected = call50.pocketDetected,
            pocketMissed = call50.pocketMissed,
            falseWakeCount = fwStats.falseWakeCount,
            nearMissCount = fwStats.nearMissCount,
            watchElapsedText = WakeStats.formatDurationHms(fwStats.elapsedNanos),
            falseWakeRateText = fwStats.ratePerHour?.let { String.format(Locale.US, "%.2f / hr", it) } ?: "n/a (0s)",
            thresholdRows = thrRows,
            latencyScopeText = "Scope: ${primaryLatency.scopeLabel}",
            coldLatencyText = formatLatencyLine(
                primaryLatency.cold.sampleCount,
                primaryLatency.cold.p50Ms,
                primaryLatency.cold.p95Ms,
            ),
            warmLatencyText = formatLatencyLine(
                primaryLatency.warm.sampleCount,
                primaryLatency.warm.p50Ms,
                primaryLatency.warm.p95Ms,
            ),
            batteryKind = when (selectedBatteryKind) {
                BatteryRunKind.LISTENING_ON -> BatteryKindUi.LISTENING_ON
                BatteryRunKind.LISTENING_OFF -> BatteryKindUi.LISTENING_OFF
            },
            batteryActive = batActive,
            batterySummaryText = batText,
            batteryChargingWarning = batSummary?.chargingObserved == true,
            recentEventLines = recentLines,
            hasJourneyRecords = snapshotRecords.isNotEmpty(),
        )
    }

    private fun formatLatencyLine(n: Int, p50: Double?, p95: Double?): String {
        return if (n == 0 || p50 == null || p95 == null) {
            "n=0 (no samples yet)"
        } else {
            String.format(Locale.US, "n=%d | p50=%.1f ms | p95=%.1f ms", n, p50, p95)
        }
    }

    private fun fmtPct(v: Float?): String = v?.let { String.format(Locale.US, "%.1f%%", it) } ?: "unavail"
    private fun fmtTemp(v: Float?): String = v?.let { String.format(Locale.US, "%.1fC", it) } ?: "unavail"

    private fun WakeSessionMode.toUi(): WakeModeUi = when (this) {
        WakeSessionMode.DETECTION_50 -> WakeModeUi.DETECTION_50
        WakeSessionMode.FALSE_WAKE_WATCH -> WakeModeUi.FALSE_WAKE_WATCH
        WakeSessionMode.BATTERY_RUN -> WakeModeUi.BATTERY_RUN
        WakeSessionMode.THRESHOLD_TUNING -> WakeModeUi.THRESHOLD_TUNING
    }

    private fun WakeEnvironment.toUi(): WakeEnvUi = when (this) {
        WakeEnvironment.QUIET_NEAR -> WakeEnvUi.QUIET_NEAR
        WakeEnvironment.QUIET_1M -> WakeEnvUi.QUIET_1M
        WakeEnvironment.FAR -> WakeEnvUi.FAR
        WakeEnvironment.NOISY -> WakeEnvUi.NOISY
        WakeEnvironment.POCKET -> WakeEnvUi.POCKET
    }
}

private class AppPhase1Host(
    scope: CoroutineScope,
    private val eventBus: JarvisEventBus,
    controller: ConversationController,
    audioPipeline: AudioPipeline,
    journeyLog: InMemoryJourneyLog,
    private val hasRecordPermission: () -> Boolean,
    private val monotonicClockMs: () -> Long,
) : JarvisPhase1Host {

    override val controllerState: StateFlow<JarvisState> = controller.state
    override val audioRunning: StateFlow<Boolean> = audioPipeline.isRunning
    override val droppedFrameCount: StateFlow<Long> = audioPipeline.droppedFrameCount
    override val busDroppedCount: StateFlow<Long> = eventBus.droppedCountFlow

    private val _caption = MutableStateFlow("")
    override val caption: StateFlow<String> = _caption.asStateFlow()

    private val _voiceLevel = MutableStateFlow(0f)
    override val voiceLevel: StateFlow<Float> = _voiceLevel.asStateFlow()

    private val _echoNoiseStatus = MutableStateFlow("AEC: UNKNOWN | NS: UNKNOWN | AGC: UNKNOWN")
    override val echoNoiseStatus: StateFlow<String> = _echoNoiseStatus.asStateFlow()

    private val _lastL0Summary = MutableStateFlow("None yet")
    override val lastL0Summary: StateFlow<String> = _lastL0Summary.asStateFlow()

    private val _recentJourneyEntries = MutableStateFlow<List<JourneyEntryUi>>(emptyList())
    override val recentJourneyEntries: StateFlow<List<JourneyEntryUi>> = _recentJourneyEntries.asStateFlow()

    private val _latestReceipt = MutableStateFlow<ActionReceipt?>(null)
    override val latestReceipt: StateFlow<ActionReceipt?> = _latestReceipt.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<ConfirmationPromptUi?>(null)
    override val pendingConfirmation: StateFlow<ConfirmationPromptUi?> = _pendingConfirmation.asStateFlow()

    private val confirmationLock = Any()
    private val confirmationTurnIds = linkedMapOf<String, String?>()

    init {
        scope.launch {
            audioPipeline.effectsStatus.collect { status ->
                _echoNoiseStatus.value =
                    "AEC: ${status.aecStatus.name} | NS: ${status.nsStatus.name} | AGC: ${status.agcStatus.name}"
            }
        }
        scope.launch {
            journeyLog.entries.collect { entries ->
                _recentJourneyEntries.value = entries
                    .takeLast(30)
                    .reversed()
                    .map { JourneyEntryUi(monotonicMs = it.monotonicMs, kind = it.kind) }
            }
        }
    }

    fun attachToBus(): AutoCloseable = eventBus.subscribe { envelope ->
        when (val event = envelope.event) {
            is JarvisEvent.CaptionChanged -> {
                _caption.value = event.textBn
            }
            is JarvisEvent.VoiceLevelChanged -> {
                if (audioRunning.value || event.level == 0f) {
                    _voiceLevel.value = event.level.coerceIn(0f, 1f)
                }
            }
            is JarvisEvent.ToolProposed -> {
                val p = event.proposal
                val paramsText = if (p.params.isEmpty()) "{}" else p.params.toString()
                _lastL0Summary.value = "${p.tool} $paramsText [${p.source.name}]"
            }
            is JarvisEvent.ClarificationRequested -> {
                _lastL0Summary.value = "${event.kind.name}: ${event.textBn}"
            }
            is JarvisEvent.ConfirmationRequested -> {
                synchronized(confirmationLock) {
                    if (confirmationTurnIds.size >= 64) {
                        val eldest = confirmationTurnIds.keys.firstOrNull()
                        if (eldest != null) confirmationTurnIds.remove(eldest)
                    }
                    confirmationTurnIds[event.proposalId] = envelope.turnId
                }
                _pendingConfirmation.value = ConfirmationPromptUi(
                    proposalId = event.proposalId,
                    fence = event.fence,
                    summaryBn = event.summaryBn,
                    expiresAtMonoMs = event.expiresAtMonoMs,
                )
            }
            is JarvisEvent.ConfirmationGranted -> {
                if (_pendingConfirmation.value?.proposalId == event.proposalId) {
                    _pendingConfirmation.value = null
                }
            }
            is JarvisEvent.ConfirmationDenied -> {
                if (_pendingConfirmation.value?.proposalId == event.proposalId) {
                    _pendingConfirmation.value = null
                }
            }
            is JarvisEvent.ToolFinished -> {
                _latestReceipt.value = event.receipt
                if (_pendingConfirmation.value?.proposalId == event.receipt.proposalId) {
                    _pendingConfirmation.value = null
                }
            }
            is JarvisEvent.TurnCancelled -> {
                _pendingConfirmation.value = null
            }
            JarvisEvent.StopTriggered -> {
                _lastL0Summary.value = "StopTriggered"
                _pendingConfirmation.value = null
            }
            JarvisEvent.Reset -> {
                _pendingConfirmation.value = null
                _latestReceipt.value = null
                synchronized(confirmationLock) {
                    confirmationTurnIds.clear()
                }
            }
            else -> Unit
        }
    }

    override fun currentMonotonicMs(): Long = monotonicClockMs()

    override fun onTalkPressed() {
        if (!hasRecordPermission()) {
            onTalkPermissionDenied()
            return
        }
        eventBus.publish(JarvisEvent.TalkTriggered, turnId = UUID.randomUUID().toString())
    }

    override fun onTalkPermissionDenied() {
        eventBus.publish(
            JarvisEvent.AudioFailed(AndroidAudioFrameSource.REASON_NO_PERMISSION_BN),
            turnId = null,
        )
        eventBus.publish(
            JarvisEvent.FaultOccurred(AndroidAudioFrameSource.REASON_NO_PERMISSION_BN),
            turnId = null,
        )
    }

    override fun onStopPressed() {
        eventBus.publish(JarvisEvent.StopTriggered, turnId = null)
    }

    override fun onPresetTranscript(text: String) {
        eventBus.publish(JarvisEvent.TranscriptReady(text), turnId = UUID.randomUUID().toString())
    }

    override fun onTypedCommand(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        eventBus.publish(JarvisEvent.TranscriptReady(trimmed), turnId = UUID.randomUUID().toString())
    }

    override fun onConfirmationAllow(proposalId: String) {
        val active = _pendingConfirmation.value ?: return
        if (active.proposalId != proposalId) return
        val turnId = synchronized(confirmationLock) { confirmationTurnIds[proposalId] }
        eventBus.publish(
            JarvisEvent.ConfirmationGranted(
                proposalId = proposalId,
                method = ConfirmationMethod.TAP,
            ),
            turnId = turnId,
        )
    }

    override fun onConfirmationCancel(proposalId: String) {
        val active = _pendingConfirmation.value ?: return
        if (active.proposalId != proposalId) return
        val turnId = synchronized(confirmationLock) { confirmationTurnIds[proposalId] }
        eventBus.publish(
            JarvisEvent.ConfirmationDenied(
                proposalId = proposalId,
                reason = DenialReason.USER,
            ),
            turnId = turnId,
        )
    }
}
