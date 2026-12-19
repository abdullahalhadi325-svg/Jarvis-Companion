package com.hadi.jarvis.companion

import android.app.ActivityManager
import android.app.Application
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.hadi.jarvis.companion.emergency.BackupContact
import com.hadi.jarvis.companion.emergency.JarvisDeviceAdminReceiver
import com.hadi.jarvis.companion.document.PaperReadResult
import com.hadi.jarvis.companion.ledger.LedgerCategory
import com.hadi.jarvis.companion.ledger.LedgerItem
import com.hadi.jarvis.companion.notify.JarvisNotificationListenerService
import com.hadi.jarvis.companion.notify.StandingReplyRule
import com.hadi.jarvis.companion.prayer.PrayerName
import com.hadi.jarvis.companion.prayer.RoutineRule
import com.hadi.jarvis.companion.screen.JarvisAccessibilityService
import com.hadi.jarvis.companion.sync.MuseOversightContract
import com.hadi.jarvis.companion.ui.BrainsUiState
import com.hadi.jarvis.companion.ui.CompanionUiState
import com.hadi.jarvis.companion.ui.ConsoleMessageUi
import com.hadi.jarvis.companion.ui.ConsoleSender
import com.hadi.jarvis.companion.ui.DoctorUiState
import com.hadi.jarvis.companion.ui.EmergencyUiState
import com.hadi.jarvis.companion.ui.FeatureId
import com.hadi.jarvis.companion.ui.FocusUiState
import com.hadi.jarvis.companion.ui.HomeDashboardUi
import com.hadi.jarvis.companion.ui.JarvisHubHost
import com.hadi.jarvis.companion.ui.JarvisHubHostProvider
import com.hadi.jarvis.companion.ui.JarvisHubState
import com.hadi.jarvis.companion.ui.LedgerEntryUi
import com.hadi.jarvis.companion.ui.LedgerUiState
import com.hadi.jarvis.companion.ui.NotificationsUiState
import com.hadi.jarvis.companion.ui.OrganizerItemUi
import com.hadi.jarvis.companion.ui.OrganizerUiState
import com.hadi.jarvis.companion.ui.PaperUiState
import com.hadi.jarvis.companion.ui.PrayerSlotUi
import com.hadi.jarvis.companion.ui.PrayerUiState
import com.hadi.jarvis.companion.ui.RouterBadge
import com.hadi.jarvis.companion.ui.RouterBadgeFormatter
import com.hadi.jarvis.companion.ui.ScreenControlUiState
import com.hadi.jarvis.companion.ui.SettingsStateUi
import com.hadi.jarvis.companion.ui.StandingRuleUi
import com.hadi.jarvis.companion.ui.VoiceUiState
import java.time.format.DateTimeFormatter
import java.time.Duration
import com.hadi.jarvis.companion.audio.AndroidAudioFrameSource
import com.hadi.jarvis.companion.audio.AudioFrameSource
import com.hadi.jarvis.companion.audio.AudioPipeline
import com.hadi.jarvis.companion.audio.AudioStartResult
import com.hadi.jarvis.companion.controller.ConversationController
import com.hadi.jarvis.companion.controller.InMemoryJourneyLog
import com.hadi.jarvis.companion.controller.JarvisEventBus
import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.core.ActionReceipt
import com.hadi.jarvis.companion.core.AudioRouteInfo
import com.hadi.jarvis.companion.core.CompletenessResult
import com.hadi.jarvis.companion.core.ConfirmationMethod
import com.hadi.jarvis.companion.core.CrashBreadcrumb
import com.hadi.jarvis.companion.core.DenialReason
import com.hadi.jarvis.companion.core.EngineDiagnosticSnapshot
import com.hadi.jarvis.companion.core.EngineErrorRecord
import com.hadi.jarvis.companion.core.EngineId
import com.hadi.jarvis.companion.core.EngineOpResult
import com.hadi.jarvis.companion.core.EngineRowDiagnosticUi
import com.hadi.jarvis.companion.core.EventBus
import com.hadi.jarvis.companion.core.FileCrashBreadcrumbStore
import com.hadi.jarvis.companion.core.GlobalEngineLock
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.MemoryGuardDecision
import com.hadi.jarvis.companion.core.MemoryGuardPolicy
import com.hadi.jarvis.companion.core.ModelFileCompleteness
import com.hadi.jarvis.companion.core.QuarantineEntry
import com.hadi.jarvis.companion.core.ResidentEngineUsage
import com.hadi.jarvis.companion.phone.AndroidPhoneServiceAdapter
import com.hadi.jarvis.companion.tools.ToolExecutor
import com.hadi.jarvis.companion.core.ReceiptOutcome
import com.hadi.jarvis.companion.core.SensitivityScreen
import com.hadi.jarvis.companion.router.RouterPath
import com.hadi.jarvis.companion.router.SlmTokenSource
import com.hadi.jarvis.companion.screen.ScreenActionKind
import com.hadi.jarvis.companion.screen.ScreenActionOutcome
import com.hadi.jarvis.companion.screen.ScreenActionRequest
import com.hadi.jarvis.companion.tools.ExpandedToolSpec
import com.hadi.jarvis.companion.tools.ParamSpec
import com.hadi.jarvis.companion.tools.ToolDefinition
import com.hadi.jarvis.companion.tools.ToolExecutionOutcome
import com.hadi.jarvis.companion.tools.ToolHandler
import kotlinx.coroutines.flow.collect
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
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.ClarificationKind
import com.hadi.jarvis.companion.core.OnlineProvider
import com.hadi.jarvis.companion.core.OnlineTurnRequest
import com.hadi.jarvis.companion.core.OnlineTurnResult
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.SegmentTag
import com.hadi.jarvis.companion.core.TaggedSegment
import com.hadi.jarvis.companion.models.BrainModelManager
import com.hadi.jarvis.companion.models.ModelDownloadService
import com.hadi.jarvis.companion.models.BrainModelState
import com.hadi.jarvis.companion.models.LlamaBridgeState
import com.hadi.jarvis.companion.models.RealLlamaEngineBridge
import com.hadi.jarvis.companion.online.KeyTestResult
import com.hadi.jarvis.companion.online.OnlineActionLogStore
import com.hadi.jarvis.companion.online.OnlineBrainDriverImpl
import com.hadi.jarvis.companion.online.OnlineCircuitBreaker
import com.hadi.jarvis.companion.online.OnlineKeyVault
import com.hadi.jarvis.companion.online.OnlineModelAllowlist
import com.hadi.jarvis.companion.online.OnlinePreferencesStore
import com.hadi.jarvis.companion.profiler.DeviceHardwareTier
import com.hadi.jarvis.companion.profiler.DeviceProfiler
import com.hadi.jarvis.companion.profiler.WarmSleepAndThermalPolicy
import com.hadi.jarvis.companion.router.LocalLlmBudgetPolicy
import com.hadi.jarvis.companion.router.LocalLlmEngine
import com.hadi.jarvis.companion.router.LocalLlmResult
import com.hadi.jarvis.companion.router.LocalTokenStreamSource
import com.hadi.jarvis.companion.router.RouterInputs
import com.hadi.jarvis.companion.router.SlmRouter
import com.hadi.jarvis.companion.router.TaskComplexity
import com.hadi.jarvis.companion.ui.BrainModelEntryUi
import com.hadi.jarvis.companion.ui.BrainModelsHost
import com.hadi.jarvis.companion.ui.BrainModelsHostProvider
import com.hadi.jarvis.companion.ui.DeviceProfileBannerUi
import com.hadi.jarvis.companion.ui.OfflineBrainDiagnosticHost
import com.hadi.jarvis.companion.ui.OfflineBrainDiagnosticHostProvider
import com.hadi.jarvis.companion.ui.OfflineBrainDiagnosticUiState
import com.hadi.jarvis.companion.ui.OnlineActionLogEntryUi
import com.hadi.jarvis.companion.ui.OnlineBrainHost
import com.hadi.jarvis.companion.ui.OnlineBrainHostProvider
import com.hadi.jarvis.companion.ui.OnlineBrainUiState
import com.hadi.jarvis.companion.ui.OnlineModelOptionUi
import com.hadi.jarvis.companion.ui.OnlineProviderCardUi
import com.hadi.jarvis.companion.ui.OnlineToolSwitchUi
import com.hadi.jarvis.companion.ui.RouterDecisionUi
import com.hadi.jarvis.companion.tools.FrozenToolSpec
import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.hadi.jarvis.companion.context.MemoryManager
import com.hadi.jarvis.companion.core.AuditEntry
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.LayerId
import com.hadi.jarvis.companion.core.LayerState
import com.hadi.jarvis.companion.doctor.PhoneDoctor
import com.hadi.jarvis.companion.doctor.PhoneDoctorMetrics
import com.hadi.jarvis.companion.document.NotInstalledPaperOcrEngine
import com.hadi.jarvis.companion.document.PaperIntakeItem
import com.hadi.jarvis.companion.document.PaperReaderEngine
import com.hadi.jarvis.companion.emergency.AbsentRemoteAuthBackend
import com.hadi.jarvis.companion.emergency.EmergencySafetyEngine
import com.hadi.jarvis.companion.emergency.RemoteControlGate
import com.hadi.jarvis.companion.ledger.LedgerHealthLocationEngine
import com.hadi.jarvis.companion.notify.NotificationHub
import com.hadi.jarvis.companion.organizer.FileOrganizerEngine
import com.hadi.jarvis.companion.prayer.PrayerRoutineManager
import com.hadi.jarvis.companion.prayer.PrayerTimeCalculator
import com.hadi.jarvis.companion.proactive.CompanionBehavior
import com.hadi.jarvis.companion.proactive.ProactiveEngine
import com.hadi.jarvis.companion.screen.ScreenControlGuard
import com.hadi.jarvis.companion.ui.ActivityLogHost
import com.hadi.jarvis.companion.ui.ActivityLogHostProvider
import com.hadi.jarvis.companion.ui.LayerConsoleCardUi
import com.hadi.jarvis.companion.ui.LayersHost
import com.hadi.jarvis.companion.ui.LayersHostProvider
import com.hadi.jarvis.companion.ui.Mp3ConsoleHost
import com.hadi.jarvis.companion.ui.Mp3ConsoleHostProvider
import com.hadi.jarvis.companion.ui.PermissionWizardHost
import com.hadi.jarvis.companion.ui.PermissionWizardHostProvider
import com.hadi.jarvis.companion.ui.WizardStepUi
import com.hadi.jarvis.companion.vault.PersistentAuditLog
import com.hadi.jarvis.companion.vault.SharedPrefsLayerGate
import com.hadi.jarvis.companion.vault.VaultStore
import com.hadi.jarvis.companion.wizard.PermissionWizardCatalog
import com.hadi.jarvis.companion.wizard.WizardStepId
import com.hadi.jarvis.companion.wizard.WizardStepStatus
import com.hadi.jarvis.companion.wizard.WizardSystemStateReader
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import com.hadi.jarvis.companion.ui.EngineHealthHost
import com.hadi.jarvis.companion.ui.EngineHealthHostProvider

class JarvisApplication :
    Application(),
    SpeechSpikeHostProvider,
    OrbSpikeHostProvider,
    WakeMeasureHostProvider,
    WakeListeningControllerProvider,
    JarvisPhase1HostProvider,
    BrainModelsHostProvider,
    OnlineBrainHostProvider,
    OfflineBrainDiagnosticHostProvider,
    LayersHostProvider,
    PermissionWizardHostProvider,
    ActivityLogHostProvider,
    Mp3ConsoleHostProvider,
    JarvisHubHostProvider,
    EngineHealthHostProvider {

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

    override lateinit var brainModelsHost: BrainModelsHost
        private set

    override lateinit var onlineBrainHost: OnlineBrainHost
        private set

    override lateinit var offlineBrainDiagnosticHost: OfflineBrainDiagnosticHost
        private set

    override lateinit var layersHost: LayersHost
        private set

    override lateinit var permissionWizardHost: PermissionWizardHost
        private set

    override lateinit var activityLogHost: ActivityLogHost
        private set

    override lateinit var mp3ConsoleHost: Mp3ConsoleHost
        private set

    override lateinit var jarvisHubHost: JarvisHubHost
        private set

    override lateinit var engineHealthHost: EngineHealthHost
        private set

    override fun onCreate() {
        super.onCreate()
        com.hadi.jarvis.companion.core.AlarmRescheduleHook.handler = { ctx ->
            com.hadi.jarvis.companion.prayer.AlarmScheduler.rescheduleAllPersisted(ctx)
        }
        val measurementLog = MeasurementLog()
        val storageManager = ModelStorageManager(
            filesDir = filesDir,
            contentResolver = contentResolver,
        )
        // Live mic/TTS level sink, wired to bus + orb once they exist (audit P0:
        // onTtsLevel was an empty lambda, orb never beat with speech).
        val voiceLevelSink = AtomicReference<(Float) -> Unit> { }
        val sherpaEngine = SherpaSpeechEngine(
            onTtsLevel = { level -> voiceLevelSink.get().invoke(level) },
            onMicLevel = { level -> voiceLevelSink.get().invoke(level) },
        )
        val speechEngine: SpeechSpikeEngine = sherpaEngine
        sherpaEngine.ttsSpeed = getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
            .getFloat("tts_speed", 1.0f)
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
        lateinit var voiceLoop: AppVoiceLoopCoordinator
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

        val breadcrumbStore = FileCrashBreadcrumbStore(
            breadcrumbFile = File(filesDir, "engine_breadcrumb.txt"),
            quarantineFile = File(filesDir, "engine_quarantine.txt"),
        )
        val engineHost = JarvisEngineHost(
            appContext = this,
            storageManager = storageManager,
            speechEngine = speechEngine,
            breadcrumbStore = breadcrumbStore,
            micOwnerProvider = { micArbiter.ownerKind.name },
            measurementLog = measurementLog,
        )
        engineHealthHost = engineHost

        speechCoordinator = AppSpeechSpikeCoordinator(
            appContext = this,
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
            activeModelPrefs = getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE),
            engineHost = engineHost,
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
            onProductionWake = { voiceLoop.onWakeDetected() },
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
            expectSpeechAfterReply = true,
            listeningTimeoutMs = 30_000L,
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
        val phoneAdapter = AndroidPhoneServiceAdapter(this)
        val onlineKeyVault = OnlineKeyVault(this)
        val onlinePrefsStore = OnlinePreferencesStore(this)
        val onlineActionLogStore = OnlineActionLogStore(this)
        onlineActionLogStore.pruneExpired()
        val onlineCircuitBreaker = OnlineCircuitBreaker(
            keyVault = onlineKeyVault,
            preferencesStore = onlinePrefsStore,
            monotonicClockMs = SystemClock::elapsedRealtime,
        )
        val screenGuardRef = AtomicReference<ScreenControlGuard?>(null)
        val screenToolDefinition = ToolDefinition(
            name = ExpandedToolSpec.TOOL_CONTROL_SCREEN,
            fence = FenceLevel.CONFIRM,
            paramSpec = ParamSpec.SAFE_TEXT_PARAMS,
            confirmationSummaryProvider = { params ->
                "স্ক্রিনে '${params["action"] ?: "action"}' ${params["label"] ?: ""} চালানোর অনুমতি দিন।"
            },
            handler = ToolHandler { params, _ ->
                val guard = screenGuardRef.get()
                    ?: return@ToolHandler ToolExecutionOutcome.Refused("Screen control is not ready yet.")
                val kind = when ((params["action"] ?: "").lowercase(Locale.US)) {
                    "tap", "click" -> ScreenActionKind.TAP
                    "scroll" -> ScreenActionKind.SCROLL
                    "type" -> ScreenActionKind.TYPE
                    "back" -> ScreenActionKind.BACK
                    "home" -> ScreenActionKind.HOME
                    "read" -> ScreenActionKind.READ
                    else -> return@ToolHandler ToolExecutionOutcome.Refused(
                        "Unknown screen action '${params["action"]}'. Use tap/scroll/type/back/home/read.",
                    )
                }
                val snapshot = JarvisAccessibilityService.snapshot()
                if (snapshot.packageName.isBlank()) {
                    return@ToolHandler ToolExecutionOutcome.Refused(
                        "Accessibility Service is off or no window is available. Enable it in Permissions.",
                    )
                }
                guard.startTask()
                val outcome = guard.executeAction(
                    request = ScreenActionRequest(
                        packageName = snapshot.packageName,
                        kind = kind,
                        targetLabel = params["label"] ?: "",
                        typedText = params["text"],
                        // ToolExecutor already collected owner confirmation (CONFIRM fence).
                        voiceConfirmed = true,
                        confirmedTap = false,
                    ),
                    beforeSnapshotProvider = { JarvisAccessibilityService.snapshot() },
                    performer = { req -> JarvisAccessibilityService.perform(req) },
                    afterSnapshotProvider = { JarvisAccessibilityService.snapshot() },
                )
                when (outcome) {
                    is ScreenActionOutcome.Verified -> ToolExecutionOutcome.Verified(outcome.captionBn)
                    is ScreenActionOutcome.HeldForTap -> ToolExecutionOutcome.Refused(outcome.captionBn)
                    is ScreenActionOutcome.Refused -> ToolExecutionOutcome.Refused(outcome.captionBn)
                    is ScreenActionOutcome.Stopped -> ToolExecutionOutcome.Failed(outcome.captionBn)
                }
            },
        )
        val phase1ToolExecutor = ToolExecutor(
            eventBus = phase1Bus,
            phoneAdapter = phoneAdapter,
            journeyLog = phase1JourneyLog,
            scope = phase1Scope,
            workerDispatcher = Dispatchers.IO,
            monotonicClockMs = SystemClock::elapsedRealtime,
            onlineToolPolicy = onlinePrefsStore,
            onlineActionLogSink = onlineActionLogStore,
            extraDefinitions = listOf(screenToolDefinition),
        )
        val llamaBridge = RealLlamaEngineBridge(
            context = this,
            clock = SystemClock::elapsedRealtime,
        )
        val brainEntries = runCatching { ModelManifestLoader.loadFromAssets(this) }
            .getOrDefault(emptyList())
            .filter { it.kind == "slm-router" || it.kind == "local-llm" }
        val brainModelManager = BrainModelManager(
            filesDir = filesDir,
            engineBridge = llamaBridge,
            manifestEntries = brainEntries,
        )
        val deviceProfiler = DeviceProfiler(this)
        val warmSleepPolicy = WarmSleepAndThermalPolicy(clock = SystemClock::elapsedRealtime)
        val slmRouter = SlmRouter(
            onlineAvailability = onlineCircuitBreaker,
            journeyLog = phase1JourneyLog,
            clock = SystemClock::elapsedRealtime,
            slmSource = object : SlmTokenSource {
                override suspend fun classifyToJson(
                    systemPrompt: String,
                    userText: String,
                    maxTokens: Int,
                ): String? {
                    // SLM classifies only when it is the resident model; it
                    // never writes prose replies (plan §1).
                    val residentId = llamaBridge.loadedModelId ?: return null
                    val residentKind = brainEntries.firstOrNull { it.id == residentId }?.kind
                    if (residentKind != "slm-router" || !llamaBridge.isLoaded()) return null
                    val sb = StringBuilder()
                    runCatching {
                        llamaBridge.generate("$systemPrompt\n$userText", maxTokens).collect { sb.append(it) }
                    }.getOrNull() ?: return null
                    return sb.toString().takeIf { it.isNotBlank() }
                }
            },
        )
        val localLlmEngine = LocalLlmEngine(
            tokenSource = object : LocalTokenStreamSource {
                override fun isModelLoaded(): Boolean = llamaBridge.isLoaded()
                override fun generateTokens(formattedPrompt: String, maxTokens: Int): Flow<String> =
                    llamaBridge.generate(formattedPrompt, maxTokens)
                override fun cancelGeneration() = llamaBridge.cancelGeneration()
            },
            journeyLog = phase1JourneyLog,
            clock = SystemClock::elapsedRealtime,
        )
        val onlineTurnRef = AtomicReference<String?>(null)
        val onlineDriver = OnlineBrainDriverImpl(
            keyVault = onlineKeyVault,
            preferencesStore = onlinePrefsStore,
            circuitBreaker = onlineCircuitBreaker,
            clock = SystemClock::elapsedRealtime,
            toolDispatcher = { proposal, hasExternal, intentTool ->
                phase1ToolExecutor.executeProposalAndAwait(
                    proposal = proposal,
                    hasExternalSegments = hasExternal,
                    userDerivedIntentTool = intentTool,
                    turnId = onlineTurnRef.get(),
                )
            },
        )

        engineHost.attachBrain(brainModelManager, llamaBridge, brainEntries)

        // Serialized, preflighted, breadcrumb-guarded L0 no-match escalation.
        // Path: L0 (already checked) -> SLM router -> local LLM (auto-load with
        // memory guard & quarantine check) -> online failover -> honest Bangla bubble.
        val phase1L0Adapter = L0BusAdapter(
            engine = L0RuleEngine(
                journeyLog = phase1JourneyLog,
                monotonicClockMs = SystemClock::elapsedRealtime,
            ),
            eventBus = phase1Bus,
            escalateNoMatch = { turnId, text ->
                phase1Scope.launch(Dispatchers.Default) {
                    val tid = turnId ?: "turn-${SystemClock.elapsedRealtime()}"
                    fun replyBn(msg: String, source: ProposalSource = ProposalSource.LOCAL_LLM) {
                        phase1Bus.publish(
                            JarvisEvent.DirectReplyReady(textBn = msg, source = source),
                            turnId = turnId,
                        )
                    }
                    try {
                        // Sensitive fence first: OTP/PIN/password turns never leave the phone.
                        val sensitive = SensitivityScreen.screen(text).isSensitive
                        brainModelManager.refreshStates()
                        fun readyEntry(kind: String): ModelManifestEntry? = brainEntries.firstOrNull { entry ->
                            entry.kind == kind &&
                                brainModelManager.modelStates.value[entry.id] is BrainModelState.Ready
                        }
                        val llmEntry = readyEntry("local-llm")
                        val residentKind = llamaBridge.loadedModelId?.let { id ->
                            brainEntries.firstOrNull { it.id == id }?.kind
                        }
                        val toolLike = listOf(
                            "খোল", "চালু", "বন্ধ", "টর্চ", "ভলিউম", "স্ক্রল", "ট্যাপ",
                            "open", "torch", "volume", "scroll", "tap",
                        ).any { text.lowercase(Locale.US).contains(it) }
                        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                        val batteryPct = battery?.let { b ->
                            val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                            val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                            if (level >= 0 && scale > 0) level * 100 / scale else null
                        }
                        val profile = runCatching { deviceProfiler.profile() }.getOrNull()
                        val decision = slmRouter.decide(
                            RouterInputs(
                                turnId = tid,
                                transcript = text,
                                complexity = if (toolLike) TaskComplexity.UNKNOWN else TaskComplexity.CONVERSATION,
                                internetKnown = null,
                                batteryPercent = batteryPct ?: 50,
                                isCharging = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ==
                                    BatteryManager.BATTERY_STATUS_CHARGING,
                                speedNeeded = false,
                                deviceTierLabel = profile?.tier?.displayName ?: "8GB",
                                is4GbTier = profile?.tier == DeviceHardwareTier.TIER_4GB,
                                slmReady = residentKind == "slm-router" && llamaBridge.isLoaded() && !engineHost.isQuarantined(EngineId.SLM),
                                localLlmReady = llmEntry != null && !engineHost.isQuarantined(EngineId.LLM),
                            ),
                        )
                        when (decision.path) {
                            RouterPath.ASK_USER, RouterPath.CLAUDE_OVERSIGHT -> {
                                replyBn(
                                    decision.captionBn?.ifBlank { null }
                                        ?: "এটা আমি এখন নিজে করতে পারছি না। আরেকটু স্পষ্ট করে বলুন।",
                                )
                                return@launch
                            }
                            RouterPath.SLM_LIGHT -> {
                                val proposal = decision.proposal
                                if (proposal != null) {
                                    phase1Bus.publish(JarvisEvent.ToolProposed(proposal, FenceLevel.SAFE), turnId = turnId)
                                    return@launch
                                }
                            }
                            else -> Unit
                        }

                        var localFailureReason: String? = null
                        if (decision.path != RouterPath.ONLINE && llmEntry != null) {
                            if (engineHost.isQuarantined(EngineId.LLM, llmEntry.id)) {
                                localFailureReason = "অফলাইন মডেল (${llmEntry.id}) গতবার ক্র্যাশ করেছিল — নিরাপদ মোডে বন্ধ রাখা হয়েছে। Models পাতায় Retry চাপুন।"
                            } else {
                                val op = engineHost.loadAndGenerateBrain(
                                    modelId = llmEntry.id,
                                    engineId = EngineId.LLM,
                                    promptLabel = "question",
                                    timeoutMs = 45_000L,
                                    onLoadingNotice = {
                                        engineHost.setStatusNotice("Model loading…")
                                    },
                                ) {
                                    val tierLabel = runCatching { deviceProfiler.profile().tier.displayName }
                                        .getOrDefault("8GB")
                                    val result = localLlmEngine.generate(
                                        turnId = tid,
                                        segments = listOf(TaggedSegment(SegmentTag.USER, text)),
                                        budget = LocalLlmBudgetPolicy.forTier(tierLabel),
                                    )
                                    when (result) {
                                        is LocalLlmResult.Answered -> {
                                            if (result.fullText.isNotBlank()) EngineOpResult.Success(result.fullText.trim())
                                            else EngineOpResult.Failed("মডেল খালি উত্তর দিয়েছে।")
                                        }
                                        is LocalLlmResult.Failed -> EngineOpResult.Failed(result.reasonBn.ifBlank { "উত্তর তৈরি ব্যর্থ হয়েছে।" })
                                        is LocalLlmResult.Cancelled -> EngineOpResult.Refused("উত্তর বাতিল করা হয়েছে।")
                                        else -> EngineOpResult.Failed("স্থানীয় মডেল এখন প্রস্তুত নয়।")
                                    }
                                }
                                engineHost.setStatusNotice(null)
                                when (op) {
                                    is EngineOpResult.Success -> {
                                        replyBn(op.value)
                                        return@launch
                                    }
                                    is EngineOpResult.Failed -> localFailureReason = op.reason
                                    is EngineOpResult.Refused -> localFailureReason = op.reason
                                }
                            }
                        }

                        if (sensitive) {
                            replyBn(
                                (localFailureReason?.let { "$it " } ?: "") +
                                    "এটা সংবেদনশীল তথ্য — অনলাইনে পাঠাব না। অফলাইন মডেল (Qwen3 1.7B) " +
                                    "Models পাতা থেকে ডাউনলোড করে Use চাপুন, তারপর আবার বলুন।",
                            )
                            return@launch
                        }

                        // Online failover (Gemini -> OpenRouter -> Groq inside driver).
                        onlineTurnRef.set(turnId)
                        val online = try {
                            onlineDriver.executeTurn(
                                request = OnlineTurnRequest(
                                    turnId = tid,
                                    userInstruction = text,
                                    taggedContextSegments = listOf(TaggedSegment(SegmentTag.USER, text)),
                                    isSensitive = sensitive,
                                ),
                                onProviderTrying = { _, _, _ -> },
                                onProviderChanged = { },
                                onTextDelta = { _, _, _ -> },
                                onSentenceReady = { _, _ -> },
                                onFinalStatusCaption = { },
                            )
                        } finally {
                            onlineTurnRef.set(null)
                        }
                        if (online is OnlineTurnResult.Answered && online.fullText.isNotBlank()) {
                            replyBn(online.fullText.trim(), ProposalSource.ONLINE)
                            return@launch
                        }
                        val onlineReason = (online as? OnlineTurnResult.Failed)?.reasonBn
                        val combinedReason = listOfNotNull(localFailureReason, onlineReason).joinToString(" ").trim()
                        replyBn(
                            "দুঃখিত, এখন উত্তর দিতে পারছি না। " +
                                (if (combinedReason.isNotEmpty()) "$combinedReason " else "") +
                                "Models পাতা থেকে অফলাইন মডেল ডাউনলোড করে Use চাপুন, অথবা অনলাইন চাবি যোগ করুন — তারপর আবার জিজ্ঞেস করুন।",
                        )
                    } catch (ce: CancellationException) {
                        engineHost.setStatusNotice(null)
                        throw ce
                    } catch (t: Throwable) {
                        engineHost.setStatusNotice(null)
                        replyBn("দুঃখিত, উত্তর তৈরি করতে গিয়ে সমস্যা হয়েছে: ${t.message ?: t::class.java.simpleName}। আবার চেষ্টা করুন।")
                    }
                }
            },
        )

        brainModelsHost = AppBrainModelsHost(
            appContext = this,
            scope = phase1Scope,
            entries = brainEntries,
            manager = brainModelManager,
            deviceProfiler = deviceProfiler,
            engineHost = engineHost,
            llamaBridge = llamaBridge,
        )
        onlineBrainHost = AppOnlineBrainHost(
            scope = phase1Scope,
            keyVault = onlineKeyVault,
            preferencesStore = onlinePrefsStore,
            circuitBreaker = onlineCircuitBreaker,
            actionLogStore = onlineActionLogStore,
            driver = onlineDriver,
            toolExecutor = phase1ToolExecutor,
            monotonicClockMs = SystemClock::elapsedRealtime,
        )
        offlineBrainDiagnosticHost = AppOfflineBrainDiagnosticHost(
            scope = phase1Scope,
            entries = brainEntries,
            manager = brainModelManager,
            llamaBridge = llamaBridge,
            deviceProfiler = deviceProfiler,
            warmSleepPolicy = warmSleepPolicy,
            slmRouter = slmRouter,
            localLlmEngine = localLlmEngine,
            onlineDriver = onlineDriver,
            journeyLog = phase1JourneyLog,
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

        // Production voice loop (audit P0): Talk/wake -> Sherpa VAD+STT ->
        // conversation bus -> Piper TTS, with live orb level. AudioPipeline
        // must not also open the mic.
        phase1AudioPipeline.externalVoiceLoopOwnsMic = true
        voiceLoop = AppVoiceLoopCoordinator(
            appContext = this,
            scope = phase1Scope,
            eventBus = phase1Bus,
            micArbiter = micArbiter,
            storageManager = storageManager,
            speechEngine = speechEngine,
            listeningController = listeningCtrl,
            stopSpikeMic = { speechCoordinator.stopSpikeMicInsideArbiter("Voice loop Talk") },
            orbController = orbController,
            engineHost = engineHost,
        )
        voiceLoop.attachToBus()
        voiceLevelSink.set { level ->
            phase1Bus.publish(JarvisEvent.VoiceLevelChanged(level), turnId = voiceLoop.activeTurnId())
            orbController.setLiveVoiceLevel(level)
        }

        // --- Mega Packet 3 Foundations & Layer Wiring (all sensitive layers default OFF) ---
        val auditPrefs = getSharedPreferences("jarvis_mp3_audit", Context.MODE_PRIVATE)
        val layerPrefs = getSharedPreferences("jarvis_mp3_layers", Context.MODE_PRIVATE)
        val vaultPrefs = getSharedPreferences("jarvis_mp3_vault", Context.MODE_PRIVATE)
        val auditLog = PersistentAuditLog(auditPrefs)
        val vaultStore = VaultStore(vaultPrefs)
        vaultStore.cleanupExpired()

        val prayerManager = PrayerRoutineManager()
        val organizerEngine = FileOrganizerEngine(recycleDir = File(filesDir, "recycle_bin"))
        val notificationHub = NotificationHub()
        val screenGuard = ScreenControlGuard(auditLog = auditLog)
        screenGuardRef.set(screenGuard)
        val ledgerEngine = LedgerHealthLocationEngine(auditLog = auditLog)
        val memoryManager = MemoryManager(auditLog = auditLog)
        val proactiveEngine = ProactiveEngine(auditLog = auditLog)
        val phoneDoctor = PhoneDoctor()
        val paperEngine = PaperReaderEngine(NotInstalledPaperOcrEngine())
        val companionBehavior = CompanionBehavior(auditLog = auditLog)
        val emergencyEngine = EmergencySafetyEngine(auditLog = auditLog)
        val remoteGate = RemoteControlGate(AbsentRemoteAuthBackend(), auditLog = auditLog)

        val layerGate = SharedPrefsLayerGate(
            preferences = layerPrefs,
            availabilityProvider = { id ->
                when (id) {
                    LayerId.REMOTE_CONTROL -> remoteGate.availability()
                    LayerId.EMERGENCY_DANGER -> emergencyEngine.dangerGateStatus()
                    LayerId.PAPER_READER -> false to NotInstalledPaperOcrEngine.STATUS_NOT_INSTALLED
                    else -> true to null
                }
            },
            auditLog = auditLog,
        )
        layersHost = AppLayersHost(layerGate)
        permissionWizardHost = AppPermissionWizardHost(this)
        activityLogHost = AppActivityLogHost(auditLog)
        mp3ConsoleHost = AppMp3ConsoleHost(
            appContext = this,
            layerGate = layerGate,
            prayerManager = prayerManager,
            organizerEngine = organizerEngine,
            notificationHub = notificationHub,
            screenGuard = screenGuard,
            ledgerEngine = ledgerEngine,
            memoryManager = memoryManager,
            proactiveEngine = proactiveEngine,
            phoneDoctor = phoneDoctor,
            paperEngine = paperEngine,
            companionBehavior = companionBehavior,
            emergencyEngine = emergencyEngine,
            remoteGate = remoteGate,
            deviceProfiler = deviceProfiler,
            auditLog = auditLog,
        )

        // Bind live Android services to real safety-gated engines.
        val focusBlockedSet = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val companionPrefsForListener = getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
        JarvisNotificationListenerService.bind(
            hub = notificationHub,
            layerEnabled = {
                layerGate.state(LayerId.NOTIFICATIONS).enabled
            },
            isQuietHours = {
                val start = companionPrefsForListener.getInt("quiet_start_hour", 23)
                val end = companionPrefsForListener.getInt("quiet_end_hour", 7)
                val hour = java.time.LocalTime.now().hour
                if (start == end) false else if (start < end) hour in start until end
                else hour >= start || hour < end
            },
            onReplySent = { rule, rec, success ->
                auditLog.record(
                    AuditEntry(
                        id = "standing-reply-${System.currentTimeMillis()}",
                        timeEpochMs = System.currentTimeMillis(),
                        kind = AuditKind.TOOL_ACTION,
                        source = "service:notification_listener",
                        summaryCode = "STANDING_REPLY_SENT",
                        outcome = "OK",
                    ),
                )
                Log.i("JarvisStandingReply", "Standing reply ${if (success) "sent" else "failed"} for ${rule.packageName}/${rec.senderLabel}")
            },
            onIngested = {
                auditLog.record(
                    AuditEntry(
                        id = "notif-${System.currentTimeMillis()}",
                        timeEpochMs = System.currentTimeMillis(),
                        kind = AuditKind.TOOL_ACTION,
                        source = "service:notification_listener",
                        summaryCode = "NOTIFICATION_INGESTED",
                        outcome = "OK",
                    ),
                )
            },
        )
        JarvisAccessibilityService.bind(
            guard = screenGuard,
            shouldBlockPackageInFocus = { pkg ->
                prayerManager.currentFocusState().active &&
                    pkg in focusBlockedSet &&
                    prayerManager.isPackageBlockedByFocus(pkg)
            },
        )

        jarvisHubHost = AppJarvisHubHost(
            appContext = this,
            layerGate = layerGate,
            prayerManager = prayerManager,
            organizerEngine = organizerEngine,
            notificationHub = notificationHub,
            screenGuard = screenGuard,
            ledgerEngine = ledgerEngine,
            memoryManager = memoryManager,
            proactiveEngine = proactiveEngine,
            phoneDoctor = phoneDoctor,
            paperEngine = paperEngine,
            companionBehavior = companionBehavior,
            emergencyEngine = emergencyEngine,
            remoteGate = remoteGate,
            vaultStore = vaultStore,
            deviceProfiler = deviceProfiler,
            auditLog = auditLog,
            orbController = orbController,
            phase1Host = appPhase1Host,
            onlineBrainHost = onlineBrainHost,
            permissionWizardHost = permissionWizardHost,
            focusBlockedSet = focusBlockedSet,
        )
    }
}

private enum class MicOwnerKind {
    NONE,
    SPIKE_KWS,
    SPIKE_VAD_STT,
    WAKE,
    PHASE1_TALK,
    VOICE_LOOP,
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

}

/**
 * Single serialized owner of all native engines (Sherpa KWS/VAD/STT/TTS and
 * llama SLM/LLM). Enforces:
 * - one GlobalEngineLock with bounded waits (no concurrent native calls)
 * - crash breadcrumb persistence before every native call + safe-mode quarantine
 * - ActivityManager memory guard with LRU idle-engine eviction
 * - honest typed EngineOpResult<T> returns and diagnostic snapshot updates
 */
private class JarvisEngineHost(
    private val appContext: Context,
    private val storageManager: ModelStorageManager,
    private val speechEngine: SpeechSpikeEngine,
    private val breadcrumbStore: FileCrashBreadcrumbStore,
    private val micOwnerProvider: () -> String,
    private val measurementLog: MeasurementLog,
) : EngineHealthHost {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engineLock = GlobalEngineLock(defaultTimeoutMs = 20_000L)
    private val lastUsedMap = java.util.concurrent.ConcurrentHashMap<EngineId, Long>()
    private val runStateMap = java.util.concurrent.ConcurrentHashMap<EngineId, String>()
    private val prefs = appContext.getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)

    @Volatile private var brainManager: BrainModelManager? = null
    @Volatile private var llamaBridge: RealLlamaEngineBridge? = null
    @Volatile private var brainEntries: List<ModelManifestEntry> = emptyList()

    private val _quarantined = MutableStateFlow<List<QuarantineEntry>>(emptyList())
    private val _lastError = MutableStateFlow<EngineErrorRecord?>(null)
    private val _lastStaleBreadcrumb = MutableStateFlow<CrashBreadcrumb?>(null)
    private val _noticeDismissed = MutableStateFlow(false)

    private val _diagnostics = MutableStateFlow(EngineDiagnosticSnapshot())
    override val diagnostics: StateFlow<EngineDiagnosticSnapshot> = _diagnostics.asStateFlow()

    private val _statusNotice = MutableStateFlow<String?>(null)
    override val statusNotice: StateFlow<String?> = _statusNotice.asStateFlow()

    private val _testToneStatus = MutableStateFlow<String?>(null)
    override val testToneStatus: StateFlow<String?> = _testToneStatus.asStateFlow()

    private val _testToneRunning = MutableStateFlow(false)
    override val testToneRunning: StateFlow<Boolean> = _testToneRunning.asStateFlow()

    private val _engineActionStatus = MutableStateFlow<String?>(null)
    override val engineActionStatus: StateFlow<String?> = _engineActionStatus.asStateFlow()

    init {
        val persisted = breadcrumbStore.loadQuarantine().toMutableList()
        val stale = breadcrumbStore.consumeStaleOnStartup()
        if (stale != null) {
            _lastStaleBreadcrumb.value = stale
            val entry = QuarantineEntry(
                engineId = stale.engineId,
                modelId = stale.modelId,
                reason = "Last time, ${stale.engineId.displayName} (${stale.action}) crashed the app — paused until you tap Retry.",
                crashedAtEpochMs = stale.startedAtEpochMs,
            )
            persisted.removeAll { it.engineId == stale.engineId && it.modelId == stale.modelId }
            persisted.add(0, entry)
            breadcrumbStore.saveQuarantine(persisted)
            measurementLog.log("SAFE_MODE", "Quarantined ${stale.engineId.name}/${stale.modelId ?: "-"} from stale breadcrumb (${stale.action})")
        }
        _quarantined.value = persisted
        refreshDiagnostics()
    }

    fun attachBrain(
        manager: BrainModelManager,
        bridge: RealLlamaEngineBridge,
        entries: List<ModelManifestEntry>,
    ) {
        brainManager = manager
        llamaBridge = bridge
        brainEntries = entries
        refreshDiagnostics()
    }

    fun setStatusNotice(notice: String?) {
        _statusNotice.value = notice
    }

    fun isQuarantined(engineId: EngineId, modelId: String? = null): Boolean {
        return _quarantined.value.any { entry ->
            entry.engineId == engineId && (modelId == null || entry.modelId == null || entry.modelId == modelId)
        }
    }

    fun quarantineReason(engineId: EngineId, modelId: String? = null): String? {
        return _quarantined.value.firstOrNull { entry ->
            entry.engineId == engineId && (modelId == null || entry.modelId == null || entry.modelId == modelId)
        }?.reason
    }

    fun recordError(engineId: EngineId, action: String, modelId: String?, reason: String) {
        val rec = EngineErrorRecord(
            engineId = engineId,
            action = action,
            modelId = modelId,
            reason = reason,
            timestampMs = System.currentTimeMillis(),
        )
        _lastError.value = rec
        runStateMap[engineId] = "Failed: ${reason.take(48)}"
        measurementLog.log("ENGINE_ERR", "${engineId.name}/$action: $reason")
        refreshDiagnostics()
    }

    private fun availableRamBytes(): Long = runCatching {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        info.availMem
    }.getOrDefault(4L * MemoryGuardPolicy.MB * 1024L)

    private fun totalRamBytes(): Long = runCatching {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        info.totalMem
    }.getOrDefault(0L)

    private fun queryAudioRouteInfo(): AudioRouteInfo = runCatching {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return AudioRouteInfo()
        val vol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val ringer = when (am.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "Silent"
            AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
            AudioManager.RINGER_MODE_NORMAL -> "Normal"
            else -> "Unknown"
        }
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val deviceNames = outputs.mapNotNull { dev ->
            when (dev.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth (${dev.productName})"
                AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired Headset"
                AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> "USB Audio"
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
                AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
                else -> null
            }
        }.distinct()
        AudioRouteInfo(
            mediaVolume = vol,
            mediaMaxVolume = maxVol,
            ringerMode = ringer,
            outputDeviceSummary = deviceNames.firstOrNull() ?: "Default",
        )
    }.getOrDefault(AudioRouteInfo())

    private fun currentResidentUsages(): List<ResidentEngineUsage> {
        val list = mutableListOf<ResidentEngineUsage>()
        val sherpaSet = speechEngine.residentEngines()
        if (EngineId.KWS in sherpaSet) {
            list += ResidentEngineUsage(EngineId.KWS, MemoryGuardPolicy.SHERPA_KWS_EST_BYTES, lastUsedMap[EngineId.KWS] ?: 0L, speechEngine.isMicInUse())
        }
        if (EngineId.VAD in sherpaSet) {
            list += ResidentEngineUsage(EngineId.VAD, MemoryGuardPolicy.SHERPA_VAD_EST_BYTES, lastUsedMap[EngineId.VAD] ?: 0L, speechEngine.isMicInUse())
        }
        if (EngineId.STT in sherpaSet) {
            list += ResidentEngineUsage(EngineId.STT, MemoryGuardPolicy.SHERPA_STT_EST_BYTES, lastUsedMap[EngineId.STT] ?: 0L, speechEngine.isMicInUse())
        }
        if (EngineId.TTS in sherpaSet) {
            list += ResidentEngineUsage(EngineId.TTS, MemoryGuardPolicy.SHERPA_TTS_EST_BYTES, lastUsedMap[EngineId.TTS] ?: 0L, false)
        }
        val bridge = llamaBridge
        val loadedId = bridge?.loadedModelId
        if (loadedId != null && bridge.isLoaded()) {
            val entry = brainEntries.firstOrNull { it.id == loadedId }
            val eid = if (entry?.kind == "slm-router") EngineId.SLM else EngineId.LLM
            val est = MemoryGuardPolicy.estimateLlamaWorkingSetBytes(entry?.sizeBytes ?: (430L * MemoryGuardPolicy.MB))
            list += ResidentEngineUsage(eid, est, lastUsedMap[eid] ?: 0L, bridge.state.value is LlamaBridgeState.Generating)
        }
        return list
    }

    private fun ensureMemoryHeadroom(targetEngine: EngineId, requiredBytes: Long): MemoryGuardDecision {
        val avail = availableRamBytes()
        val resident = currentResidentUsages()
        val evictions = MemoryGuardPolicy.selectEvictionsForHeadroom(targetEngine, requiredBytes, avail, resident)
        for (evictId in evictions) {
            measurementLog.log("MEM_GUARD", "Evicting idle ${evictId.name} to make room for ${targetEngine.name}")
            if (evictId == EngineId.SLM || evictId == EngineId.LLM) {
                brainManager?.unloadModel()
            } else {
                speechEngine.releaseEngine(evictId)
            }
        }
        return MemoryGuardPolicy.evaluate(
            targetEngine = targetEngine,
            targetRequiredBytes = requiredBytes,
            availableRamBytes = availableRamBytes(),
            resident = currentResidentUsages(),
        )
    }

    suspend fun <T> runSerialized(
        engineId: EngineId,
        action: String,
        modelId: String? = null,
        requiredBytes: Long = 0L,
        checkQuarantine: Boolean = true,
        timeoutMs: Long = 25_000L,
        block: suspend () -> EngineOpResult<T>,
    ): EngineOpResult<T> {
        if (checkQuarantine && isQuarantined(engineId, modelId)) {
            val msg = quarantineReason(engineId, modelId)
                ?: "${engineId.displayName} is paused after a previous crash. Tap Retry to re-enable."
            return EngineOpResult.Refused(msg)
        }
        return engineLock.withLockTimeout(owner = "${engineId.name}:$action", timeoutMs = timeoutMs) {
            if (requiredBytes > 0L) {
                val mem = ensureMemoryHeadroom(engineId, requiredBytes)
                if (mem is MemoryGuardDecision.Refuse) {
                    recordError(engineId, action, modelId, mem.reasonEn)
                    return@withLockTimeout EngineOpResult.Refused(mem.reasonEn)
                }
            }
            val crumb = CrashBreadcrumb(engineId, action, modelId, System.currentTimeMillis())
            breadcrumbStore.persistBefore(crumb)
            runStateMap[engineId] = "Running ($action)"
            refreshDiagnostics()
            try {
                val result = block()
                lastUsedMap[engineId] = System.currentTimeMillis()
                when (result) {
                    is EngineOpResult.Success -> runStateMap[engineId] = "OK"
                    is EngineOpResult.Failed -> recordError(engineId, action, modelId, result.reason)
                    is EngineOpResult.Refused -> runStateMap[engineId] = "Paused: ${result.reason.take(40)}"
                }
                result
            } catch (ce: CancellationException) {
                runStateMap[engineId] = "Cancelled"
                throw ce
            } catch (t: Throwable) {
                val reason = t.message ?: t::class.java.simpleName
                recordError(engineId, action, modelId, reason)
                EngineOpResult.Failed(reason)
            } finally {
                breadcrumbStore.clearAfter()
                refreshDiagnostics()
            }
        }
    }

    suspend fun <T> loadAndGenerateBrain(
        modelId: String,
        engineId: EngineId,
        promptLabel: String,
        timeoutMs: Long = 45_000L,
        onLoadingNotice: (() -> Unit)? = null,
        generateBlock: suspend () -> EngineOpResult<T>,
    ): EngineOpResult<T> {
        val manager = brainManager ?: return EngineOpResult.Failed("Brain manager not initialized")
        val bridge = llamaBridge ?: return EngineOpResult.Failed("Llama bridge not initialized")
        val entry = brainEntries.firstOrNull { it.id == modelId }
            ?: return EngineOpResult.Failed("Brain model not found in catalog: $modelId")
        val reqBytes = MemoryGuardPolicy.estimateLlamaWorkingSetBytes(entry.sizeBytes ?: (450L * MemoryGuardPolicy.MB))

        return runSerialized(
            engineId = engineId,
            action = "load+$promptLabel",
            modelId = modelId,
            requiredBytes = reqBytes,
            timeoutMs = timeoutMs + 15_000L,
        ) {
            if (bridge.loadedModelId != modelId || !bridge.isLoaded()) {
                onLoadingNotice?.invoke()
                val ok = manager.swapToModel(modelId)
                if (!ok) {
                    val err = manager.getLastLoadFailureReason(modelId) ?: "Native load failed"
                    return@runSerialized EngineOpResult.Failed(err)
                }
            }
            val timed = withTimeoutOrNull(timeoutMs) {
                generateBlock()
            }
            if (timed == null) {
                runCatching { bridge.cancelGeneration() }
                EngineOpResult.Failed("Generation timed out after ${timeoutMs / 1000L}s — try a shorter question or smaller model.")
            } else {
                timed
            }
        }
    }

    suspend fun unloadBrainSafely(): EngineOpResult<Unit> = runSerialized(
        engineId = EngineId.LLM,
        action = "unload",
        checkQuarantine = false,
        timeoutMs = 10_000L,
    ) {
        brainManager?.unloadModel()
        EngineOpResult.Success(Unit)
    }

    suspend fun loadBrainSafely(modelId: String): EngineOpResult<Boolean> {
        val manager = brainManager ?: return EngineOpResult.Failed("Brain manager not initialized")
        val entry = brainEntries.firstOrNull { it.id == modelId }
            ?: return EngineOpResult.Failed("Model not found: $modelId")
        val eid = if (entry.kind == "slm-router") EngineId.SLM else EngineId.LLM
        val reqBytes = MemoryGuardPolicy.estimateLlamaWorkingSetBytes(entry.sizeBytes ?: (450L * MemoryGuardPolicy.MB))
        return runSerialized(
            engineId = eid,
            action = "load",
            modelId = modelId,
            requiredBytes = reqBytes,
            timeoutMs = 40_000L,
        ) {
            val loaded = manager.swapToModel(modelId)
            if (loaded) EngineOpResult.Success(true)
            else EngineOpResult.Failed(manager.getLastLoadFailureReason(modelId) ?: "Native load failed")
        }
    }

    suspend fun testBrainSafely(modelId: String): EngineOpResult<String> {
        val manager = brainManager ?: return EngineOpResult.Failed("Brain manager not initialized")
        val bridge = llamaBridge ?: return EngineOpResult.Failed("Llama bridge not initialized")
        val entry = brainEntries.firstOrNull { it.id == modelId }
            ?: return EngineOpResult.Failed("Model not found: $modelId")
        val eid = if (entry.kind == "slm-router") EngineId.SLM else EngineId.LLM
        val verified = manager.verifyModel(modelId, forceRehash = true) is BrainModelState.Ready
        if (!verified) {
            return EngineOpResult.Failed(manager.getLastLoadFailureReason(modelId) ?: "Verify failed — see row error")
        }
        val t0 = SystemClock.elapsedRealtime()
        return loadAndGenerateBrain(
            modelId = modelId,
            engineId = eid,
            promptLabel = "self_test",
            timeoutMs = 20_000L,
        ) {
            val loadMs = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(0L)
            val tGen = SystemClock.elapsedRealtime()
            val sb = StringBuilder()
            runCatching {
                bridge.generate("Say OK in one short word.", predictLength = 16).collect { tok ->
                    if (sb.length < 120) sb.append(tok)
                }
            }.onFailure { err ->
                return@loadAndGenerateBrain EngineOpResult.Failed(
                    "Loaded in ${loadMs} ms, generate failed: ${err.message ?: err::class.java.simpleName}",
                )
            }
            val genMs = (SystemClock.elapsedRealtime() - tGen).coerceAtLeast(0L)
            val sample = sb.toString().trim().replace('\n', ' ').take(48).ifBlank { "(empty output)" }
            EngineOpResult.Success("Passed · load ${loadMs}ms · gen ${genMs}ms · \"$sample\"")
        }
    }

    override fun refreshDiagnostics() {
        val residentSherpa = speechEngine.residentEngines()
        val loadedBrainId = llamaBridge?.loadedModelId?.takeIf { llamaBridge?.isLoaded() == true }
        val loadedBrainKind = loadedBrainId?.let { id -> brainEntries.firstOrNull { it.id == id }?.kind }

        fun rowFor(eid: EngineId, activeKey: String, fallbackModel: String?): EngineRowDiagnosticUi {
            val q = _quarantined.value.firstOrNull { it.engineId == eid }
            val isRes = when (eid) {
                EngineId.SLM -> loadedBrainKind == "slm-router"
                EngineId.LLM -> loadedBrainKind == "local-llm"
                else -> eid in residentSherpa
            }
            val activeModel = prefs.getString(activeKey, fallbackModel)
            val stateLabel = when {
                q != null -> "Quarantined"
                isRes -> "Loaded now"
                runStateMap[eid] != null -> runStateMap[eid]!!
                else -> "Active (lazy load)"
            }
            val detail = q?.reason ?: run {
                when (eid) {
                    EngineId.AUDIO_TEST -> queryAudioRouteInfo().formatLine()
                    EngineId.SLM -> loadedBrainId?.takeIf { loadedBrainKind == "slm-router" }?.let { "Resident: $it" } ?: "Not loaded"
                    EngineId.LLM -> loadedBrainId?.takeIf { loadedBrainKind == "local-llm" }?.let { "Resident: $it" } ?: "Not loaded"
                    else -> if (isRes) "Resident in RAM" else "Not loaded in RAM"
                }
            }
            return EngineRowDiagnosticUi(
                engineId = eid,
                stateLabel = stateLabel,
                activeModelId = activeModel,
                isResident = isRes,
                isQuarantined = q != null,
                detail = detail,
            )
        }

        val rows = listOf(
            rowFor(EngineId.KWS, "active_model_kws", "kws-gigaspeech"),
            rowFor(EngineId.VAD, "active_model_vad", "vad-silero"),
            rowFor(EngineId.STT, "active_model_stt", "stt-bn-zipformer"),
            rowFor(EngineId.TTS, "active_model_tts", "tts-bn-piper"),
            rowFor(EngineId.SLM, "active_model_slm-router", "qwen3-0.6b-q4_0"),
            rowFor(EngineId.LLM, "active_model_local-llm", "qwen3-1.7b-q4_k_m"),
        )
        val residentNames = rows.filter { it.isResident }.map { it.engineId.name }
        val availMb = availableRamBytes() / MemoryGuardPolicy.MB
        val totalMb = totalRamBytes() / MemoryGuardPolicy.MB
        val pssMb = android.os.Debug.getPss() / 1024L
        val crumbText = _lastStaleBreadcrumb.value?.let {
            "${it.engineId.name} · ${it.action} (${it.modelId ?: "n/a"})"
        } ?: breadcrumbStore.peek()?.let {
            "In-flight: ${it.engineId.name} · ${it.action}"
        } ?: "None (clean)"

        _diagnostics.value = EngineDiagnosticSnapshot(
            engineRows = rows,
            micOwner = micOwnerProvider(),
            residentSummary = if (residentNames.isEmpty()) "None loaded" else residentNames.joinToString(", "),
            freeRamMb = availMb,
            totalRamMb = totalMb,
            processPssMb = pssMb,
            lastBreadcrumb = crumbText,
            lastError = _lastError.value,
            quarantined = _quarantined.value,
            audioRoute = queryAudioRouteInfo(),
            safeModeNoticeDismissed = _noticeDismissed.value,
        )
    }

    override fun dismissSafeModeNotice() {
        _noticeDismissed.value = true
        refreshDiagnostics()
    }

    override fun retryQuarantinedEngine(engineId: EngineId) {
        val next = _quarantined.value.filterNot { it.engineId == engineId }
        _quarantined.value = next
        breadcrumbStore.saveQuarantine(next)
        _noticeDismissed.value = false
        runStateMap[engineId] = "Ready (retry enabled)"
        measurementLog.log("SAFE_MODE", "Cleared quarantine for ${engineId.name} by owner Retry tap")
        refreshDiagnostics()
    }

    override fun playTestTone() {
        if (_testToneRunning.value) return
        _testToneRunning.value = true
        _testToneStatus.value = "Playing 440 Hz test tone…"
        scope.launch {
            try {
                val res = runSerialized(
                    engineId = EngineId.AUDIO_TEST,
                    action = "sine_tone",
                    checkQuarantine = false,
                    timeoutMs = 10_000L,
                ) {
                    speechEngine.playTestTone(freqHz = 440f, durationMs = 600)
                }
                _testToneStatus.value = when (res) {
                    is EngineOpResult.Success -> {
                        val s = res.value
                        "Played ${s.sampleCount} samples @ ${s.sampleRateHz} Hz (peak=${String.format(Locale.US, "%.2f", s.peak)}, rms=${String.format(Locale.US, "%.2f", s.rms)})"
                    }
                    is EngineOpResult.Failed -> "Failed: ${res.reason}"
                    is EngineOpResult.Refused -> "Refused: ${res.reason}"
                }
            } finally {
                _testToneRunning.value = false
                refreshDiagnostics()
            }
        }
    }

    override fun runEngineSelfTest(engineId: EngineId) {
        _engineActionStatus.value = "Testing ${engineId.displayName}…"
        scope.launch {
            val res: EngineOpResult<String> = when (engineId) {
                EngineId.KWS -> runSerialized(EngineId.KWS, "diag_test", "kws-gigaspeech", MemoryGuardPolicy.SHERPA_KWS_EST_BYTES) {
                    val dir = storageManager.entryDir(prefs.getString("active_model_kws", "kws-gigaspeech") ?: "kws-gigaspeech")
                    speechEngine.testKwsLoad(dir, prefs.getFloat("kws_threshold", 0.25f))
                }
                EngineId.VAD -> {
                    val id = prefs.getString("active_model_vad", "vad-silero") ?: "vad-silero"
                    when (val c = storageManager.inspectCompleteness(id, "vad")) {
                        is CompletenessResult.Complete -> EngineOpResult.Success("VAD files complete (${c.files.size} file(s))")
                        is CompletenessResult.Incomplete -> EngineOpResult.Failed(c.reason)
                    }
                }
                EngineId.STT -> runSerialized(EngineId.STT, "diag_test", "stt-bn-zipformer", MemoryGuardPolicy.SHERPA_STT_EST_BYTES) {
                    val sttDir = storageManager.entryDir(prefs.getString("active_model_stt", "stt-bn-zipformer") ?: "stt-bn-zipformer")
                    val vadDir = storageManager.entryDir(prefs.getString("active_model_vad", "vad-silero") ?: "vad-silero")
                    speechEngine.testSttLoadAndDecode(sttDir, vadDir)
                }
                EngineId.TTS -> runSerialized(EngineId.TTS, "diag_test", "tts-bn-piper", MemoryGuardPolicy.SHERPA_TTS_EST_BYTES, timeoutMs = 25_000L) {
                    val ttsDir = storageManager.entryDir(prefs.getString("active_model_tts", "tts-bn-piper") ?: "tts-bn-piper")
                    val espDir = storageManager.entryDir(prefs.getString("active_model_tts-data", "tts-espeak-data") ?: "tts-espeak-data")
                    val done = CompletableDeferred<EngineOpResult<String>>()
                    speechEngine.speakTts(ttsDir, espDir, "আসসালামু আলাইকুম, আমি জার্ভিস।") { ev ->
                        when (ev) {
                            is TtsEngineEvent.Completed -> done.complete(
                                EngineOpResult.Success(
                                    "Audible OK: ${ev.totalSamples} samples @ ${ev.sampleRateHz} Hz (peak=${String.format(Locale.US, "%.2f", ev.peak)}, rms=${String.format(Locale.US, "%.2f", ev.rms)})",
                                ),
                            )
                            is TtsEngineEvent.Failed -> done.complete(EngineOpResult.Failed(ev.reason))
                            is TtsEngineEvent.Stopped -> done.complete(EngineOpResult.Refused("Stopped"))
                            else -> Unit
                        }
                    }
                    withTimeoutOrNull(20_000L) { done.await() } ?: EngineOpResult.Failed("TTS self-test timed out")
                }
                EngineId.SLM -> testBrainSafely(prefs.getString("active_model_slm-router", "qwen3-0.6b-q4_0") ?: "qwen3-0.6b-q4_0")
                EngineId.LLM -> testBrainSafely(prefs.getString("active_model_local-llm", "qwen3-1.7b-q4_k_m") ?: "qwen3-1.7b-q4_k_m")
                EngineId.AUDIO_TEST -> {
                    playTestTone()
                    return@launch
                }
            }
            _engineActionStatus.value = when (res) {
                is EngineOpResult.Success -> "${engineId.displayName}: ${res.value}"
                is EngineOpResult.Failed -> "${engineId.displayName} FAILED: ${res.reason}"
                is EngineOpResult.Refused -> "${engineId.displayName} paused: ${res.reason}"
            }
            refreshDiagnostics()
        }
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
        // Enqueue-only (audit P0): blocking on the arbiter queue from
        // inside AudioPipeline's stateLock deadlocked against takeover
        // tasks that need that same lock. Failure arrives via onFailure.
        micArbiter.enqueue {
            when (micArbiter.ownerKind) {
                MicOwnerKind.WAKE -> {
                    measurementLog.log("MIC_EXCL", "Stopping Wake Measure service before starting Talk")
                    stopWakeInsideArbiter()
                }
                MicOwnerKind.SPIKE_KWS, MicOwnerKind.SPIKE_VAD_STT, MicOwnerKind.VOICE_LOOP -> {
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
            if (result is AudioStartResult.Failed) {
                if (micArbiter.ownerToken == token) {
                    micArbiter.ownerKind = MicOwnerKind.NONE
                    micArbiter.ownerToken = 0L
                    activeToken = 0L
                }
                onFailure(result.reasonBn)
            }
        }
        return AudioStartResult.Started(com.hadi.jarvis.companion.audio.AudioEffectsStatus())
    }

    override fun stop() {
        // Stop the delegate immediately; arbiter bookkeeping is queued so a
        // takeover task calling stop() never waits on itself.
        delegate.stop()
        micArbiter.enqueue {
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
    private val appContext: Context,
    private val micArbiter: AppMicArbiter,
    private val loadManifest: () -> List<ModelManifestEntry>,
    private val storageManager: ModelStorageManager,
    private val speechEngine: SpeechSpikeEngine,
    private val measurementLog: MeasurementLog,
    private val stopWakeForTakeoverInsideQueue: suspend () -> Unit,
    private val stopPhase1TalkInsideQueue: (String) -> Unit,
    private val activeModelPrefs: android.content.SharedPreferences? = null,
    private val engineHost: JarvisEngineHost? = null,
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

    private fun activeKeyForKind(kind: String): String = "active_model_$kind"

    private fun isModelActive(entry: ModelManifestEntry): Boolean {
        return activeModelPrefs?.getString(activeKeyForKind(entry.kind), null) == entry.id
    }

    private fun refreshActiveFlags() {
        val byId = manifestEntries.associateBy { it.id }
        _state.update { current ->
            current.copy(
                models = current.models.map { ui ->
                    val entry = byId[ui.id]
                    val active = entry != null && ui.status.isReady() && isModelActive(entry)
                    ui.copy(isActive = active)
                },
            )
        }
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
                // One model, one row: brain models live only in the brain section.
                val uiEntries = entries
                    .filter { it.kind !in setOf("slm-router", "local-llm") }
                    .map { entry ->
                    val status = when (val persisted = storageManager.inspectState(entry.id)) {
                        PersistedModelState.NotDownloaded -> SpikeModelStatus.NotDownloaded
                        is PersistedModelState.ReadyVerified -> SpikeModelStatus.ReadyVerified(persisted.sha256)
                        is PersistedModelState.ReadyUnverified -> SpikeModelStatus.ReadyUnverified(persisted.sha256)
                    }
                    // Auto-select ready models if no active model is recorded yet for this kind
                    if (status.isReady() && activeModelPrefs?.getString(activeKeyForKind(entry.kind), null) == null) {
                        activeModelPrefs?.edit()?.putString(activeKeyForKind(entry.kind), entry.id)?.apply()
                    }
                    SpikeModelEntryUi(
                        id = entry.id,
                        kind = entry.kind,
                        license = entry.license,
                        source = entry.source,
                        sizeBytes = entry.sizeBytes,
                        hasExpectedSha256 = entry.sha256 != null,
                        status = status,
                        isActive = status.isReady() && isModelActive(entry),
                    )
                }
                _state.update { it.copy(models = uiEntries, manifestError = null) }
                // Interrupted downloads resume by themselves on app start,
                // unless the owner explicitly cancelled them (audit P0).
                val cancelled = appContext
                    .getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
                    .getStringSet("cancelled_downloads", emptySet()) ?: emptySet()
                uiEntries.filter {
                    storageManager.partBytes(it.id) > 0L && !it.status.isReady() && it.id !in cancelled
                }.forEach { downloadModel(it.id) }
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
        // A manual Download tap clears any remembered cancellation.
        val dlPrefs = appContext.getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
        val cancelled = (dlPrefs.getStringSet("cancelled_downloads", emptySet()) ?: emptySet()) - id
        dlPrefs.edit().putStringSet("cancelled_downloads", cancelled).apply()

        transferJobs[id] = scope.launch {
            measurementLog.log("MODEL", "Starting download for ${entry.id}")
            updateModelStatus(id, SpikeModelStatus.Downloading(storageManager.partBytes(id), entry.sizeBytes))
            ModelDownloadService.acquire(appContext)
            try {
                val result = storageManager.downloadModel(
                    id = entry.id,
                    url = entry.url,
                    expectedSizeBytes = entry.sizeBytes,
                    expectedSha256 = entry.sha256,
                    onPhase = { phase -> updateModelStatus(id, phase.toUiStatus()) },
                )
                handleAcquisitionResult(entry, "download", result)
            } finally {
                ModelDownloadService.release(appContext)
            }
        }
    }

    override fun downloadCustomModel(targetId: String, url: String, expectedSha256: String?) {
        val trimmedUrl = url.trim()
        if (!trimmedUrl.startsWith("https://", ignoreCase = true)) {
            measurementLog.log("MODEL", "Rejected custom URL (must start with https://)")
            updateModelStatus(targetId, SpikeModelStatus.Failed("URL must start with https://"))
            return
        }
        val entry = manifestEntries.firstOrNull { it.id == targetId } ?: return
        if (transferJobs[targetId]?.isActive == true) return

        transferJobs[targetId] = scope.launch {
            measurementLog.log("MODEL", "Starting custom URL download for ${entry.id}")
            updateModelStatus(targetId, SpikeModelStatus.Downloading(0L, null))
            ModelDownloadService.acquire(appContext)
            val result = try {
                storageManager.downloadModel(
                id = entry.id,
                url = trimmedUrl,
                expectedSizeBytes = null,
                expectedSha256 = expectedSha256?.trim()?.takeIf { it.isNotEmpty() },
                    onPhase = { phase -> updateModelStatus(targetId, phase.toUiStatus()) },
                )
            } finally {
                ModelDownloadService.release(appContext)
            }
            handleAcquisitionResult(entry, "custom download", result)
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

    override fun activateModel(id: String) {
        val entry = manifestEntries.firstOrNull { it.id == id } ?: return
        val ui = _state.value.models.firstOrNull { it.id == id } ?: return
        if (!ui.status.isReady()) return
        activeModelPrefs?.edit()?.putString(activeKeyForKind(entry.kind), entry.id)?.apply()
        measurementLog.log("MODEL", "Activated ${entry.id} for role=${entry.kind}")
        refreshActiveFlags()
    }

    override fun deleteModel(id: String) {
        val entry = manifestEntries.firstOrNull { it.id == id } ?: return
        val job = transferJobs.remove(id)
        job?.cancel()
        scope.launch {
            // Wait for the transfer to actually stop before deleting files,
            // otherwise the writer recreates them (audit P0 race).
            runCatching { job?.join() }
            val deleted = storageManager.deleteModel(id)
            measurementLog.log("MODEL", "Deleted ${entry.id} (removed=$deleted)")
            updateModelStatus(id, SpikeModelStatus.NotDownloaded)
            refreshActiveFlags()
        }
        if (isModelActive(entry)) {
            activeModelPrefs?.edit()?.remove(activeKeyForKind(entry.kind))?.apply()
        }
    }

    override fun cancelModelTask(id: String) {
        transferJobs[id]?.cancel()
        transferJobs.remove(id)
        // Remember the cancellation so auto-resume does not resurrect it.
        val dlPrefs = appContext.getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
        val cancelled = (dlPrefs.getStringSet("cancelled_downloads", emptySet()) ?: emptySet()) + id
        dlPrefs.edit().putStringSet("cancelled_downloads", cancelled).apply()
        measurementLog.log("MODEL", "Cancelled task for $id (kept partial file; tap Download to resume)")
        updateModelStatus(
            id,
            SpikeModelStatus.Failed("Cancelled — partial file kept, tap Download to resume"),
        )
    }

    // Final3: Verify really hashes the payload and updates the row state.
    override fun verifyModel(id: String) {
        val entry = manifestEntries.firstOrNull { it.id == id } ?: return
        if (transferJobs[id]?.isActive == true) return
        transferJobs[id] = scope.launch {
            updateModelStatus(id, SpikeModelStatus.Verifying)
            val result = storageManager.verifyModel(
                id = entry.id,
                expectedSha256 = entry.sha256,
                forceRehash = true,
                onPhase = { phase -> updateModelStatus(id, phase.toUiStatus()) },
            )
            handleAcquisitionResult(entry, "verify", result)
        }
    }

    // Serialized real self-test per model kind (completeness + hash + native load/decode/speak).
    override fun testModel(id: String) {
        val entry = manifestEntries.firstOrNull { it.id == id } ?: return
        if (transferJobs[id]?.isActive == true) return
        val engineId = when (entry.kind) {
            "kws" -> EngineId.KWS
            "vad" -> EngineId.VAD
            "stt" -> EngineId.STT
            "tts", "tts-data" -> EngineId.TTS
            else -> EngineId.TTS
        }
        transferJobs[id] = scope.launch {
            updateModelStatus(id, SpikeModelStatus.Verifying)
            val result = storageManager.verifyModel(
                id = entry.id,
                expectedSha256 = entry.sha256,
                forceRehash = true,
                onPhase = { phase -> updateModelStatus(id, phase.toUiStatus()) },
            )
            handleAcquisitionResult(entry, "test", result)
            val verifyOk = result is ModelAcquisitionResult.ReadyVerified ||
                result is ModelAcquisitionResult.ReadyUnverified
            if (!verifyOk) {
                val reason = (result as? ModelAcquisitionResult.Failed)?.reason ?: "Verification failed"
                setModelTestNote(id, passed = false, note = reason)
                return@launch
            }

            // Completeness preflight BEFORE touching any native code.
            when (val complete = storageManager.inspectCompleteness(entry.id, entry.kind)) {
                is CompletenessResult.Incomplete -> {
                    measurementLog.log("MODEL_TEST", "${entry.id}: incomplete — ${complete.reason}")
                    setModelTestNote(id, passed = false, note = complete.reason)
                    return@launch
                }
                is CompletenessResult.Complete -> Unit
            }

            val host = engineHost
            if (host == null) {
                setModelTestNote(id, passed = true, note = "Verified & complete on disk")
                return@launch
            }

            when (entry.kind) {
                "stt" -> {
                    val vadId = activeModelPrefs?.getString("active_model_vad", "vad-silero") ?: "vad-silero"
                    val res = host.runSerialized(
                        engineId = EngineId.STT,
                        action = "test_stt",
                        modelId = entry.id,
                        requiredBytes = MemoryGuardPolicy.SHERPA_STT_EST_BYTES,
                        timeoutMs = 30_000L,
                    ) {
                        speechEngine.testSttLoadAndDecode(
                            sttDir = storageManager.entryDir(entry.id),
                            vadDir = storageManager.entryDir(vadId),
                        )
                    }
                    when (res) {
                        is EngineOpResult.Success -> setModelTestNote(id, true, res.value)
                        is EngineOpResult.Failed -> setModelTestNote(id, false, res.reason)
                        is EngineOpResult.Refused -> setModelTestNote(id, false, res.reason)
                    }
                }
                "kws" -> {
                    val thr = activeModelPrefs?.getFloat("kws_threshold", KwsEngineEvent.DEFAULT_KEYWORDS_THRESHOLD)
                        ?: KwsEngineEvent.DEFAULT_KEYWORDS_THRESHOLD
                    val res = host.runSerialized(
                        engineId = EngineId.KWS,
                        action = "test_kws",
                        modelId = entry.id,
                        requiredBytes = MemoryGuardPolicy.SHERPA_KWS_EST_BYTES,
                        timeoutMs = 25_000L,
                    ) {
                        speechEngine.testKwsLoad(storageManager.entryDir(entry.id), thr)
                    }
                    when (res) {
                        is EngineOpResult.Success -> setModelTestNote(id, true, res.value)
                        is EngineOpResult.Failed -> setModelTestNote(id, false, res.reason)
                        is EngineOpResult.Refused -> setModelTestNote(id, false, res.reason)
                    }
                }
                "tts" -> {
                    val espeakId = activeModelPrefs?.getString("active_model_tts-data", "tts-espeak-data") ?: "tts-espeak-data"
                    val res = host.runSerialized(
                        engineId = EngineId.TTS,
                        action = "test_tts",
                        modelId = entry.id,
                        requiredBytes = MemoryGuardPolicy.SHERPA_TTS_EST_BYTES,
                        timeoutMs = 30_000L,
                    ) {
                        val done = CompletableDeferred<EngineOpResult<String>>()
                        speechEngine.speakTts(
                            ttsDir = storageManager.entryDir(entry.id),
                            espeakDataDir = storageManager.entryDir(espeakId),
                            text = "আসসালামু আলাইকুম, আমি জার্ভিস।",
                        ) { ev ->
                            when (ev) {
                                is TtsEngineEvent.Completed -> done.complete(
                                    EngineOpResult.Success(
                                        "Audible test OK: ${ev.totalSamples} samples @ ${ev.sampleRateHz} Hz (peak=${String.format(Locale.US, "%.2f", ev.peak)}, rms=${String.format(Locale.US, "%.2f", ev.rms)})",
                                    ),
                                )
                                is TtsEngineEvent.Failed -> done.complete(EngineOpResult.Failed(ev.reason))
                                is TtsEngineEvent.Stopped -> done.complete(EngineOpResult.Refused("Playback stopped"))
                                else -> Unit
                            }
                        }
                        withTimeoutOrNull(25_000L) { done.await() }
                            ?: EngineOpResult.Failed("TTS self-test timed out")
                    }
                    when (res) {
                        is EngineOpResult.Success -> setModelTestNote(id, true, res.value)
                        is EngineOpResult.Failed -> setModelTestNote(id, false, res.reason)
                        is EngineOpResult.Refused -> setModelTestNote(id, false, res.reason)
                    }
                }
                else -> {
                    measurementLog.log("MODEL_TEST", "${entry.id}: verified & complete on disk")
                    setModelTestNote(id, true, "Verified & complete on disk (${engineId.displayName})")
                }
            }
        }
    }

    private fun setModelTestNote(id: String, passed: Boolean, note: String) {
        measurementLog.log("MODEL_TEST", "$id: ${if (passed) "PASS" else "FAIL"} — $note")
        _state.update { current ->
            current.copy(
                models = current.models.map { m ->
                    if (m.id == id) m.copy(testNote = note, testFailed = !passed) else m
                },
            )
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
                activeModelPrefs?.edit()?.putString(activeKeyForKind(entry.kind), entry.id)?.apply()
                refreshActiveFlags()
            }

            is ModelAcquisitionResult.ReadyUnverified -> {
                measurementLog.log("HASH", "unverified hash to pin: ${entry.id} sha256=${result.sha256}")
                updateModelStatus(entry.id, SpikeModelStatus.ReadyUnverified(result.sha256))
                activeModelPrefs?.edit()?.putString(activeKeyForKind(entry.kind), entry.id)?.apply()
                refreshActiveFlags()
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
            // Only stop Speech Spike's own mic session — NEVER globally releaseAll()
            // engines owned by the host while other screens/voice loop may use them.
            if (micArbiter.ownerKind == MicOwnerKind.SPIKE_KWS || micArbiter.ownerKind == MicOwnerKind.SPIKE_VAD_STT) {
                stopSpikeMicInsideArbiter("Stopped: exited Speech Spike screen")
            }
        }
        _state.update {
            it.copy(
                kwsRunning = false,
                vadSttRunning = false,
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
        is ModelStoragePhase.VerifyingProgress ->
            SpikeModelStatus.VerifyingProgress(progress)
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
    private val onProductionWake: () -> Unit = {},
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
                        is SpikeModelStatus.VerifyingProgress -> "Verifying SHA-256 (${(st.progress * 100).toInt()}%)..."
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
        if (activeSessionId == null) {
            // Production wake (audit P0): no measurement session means the
            // owner actually called Jarvis — start a conversation.
            onProductionWake()
            return
        }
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


/**
 * Production voice loop (audit P0 #1/#2): Talk or wake word -> Sherpa
 * VAD+STT -> conversation bus -> Piper TTS, publishing SpeechStarted /
 * SpeechFinished so the controller's Speaking state is real, and feeding
 * live mic/TTS level to the orb. Missing models produce an honest Bangla
 * caption, never a fake "listening".
 */
private class AppVoiceLoopCoordinator(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val eventBus: JarvisEventBus,
    private val micArbiter: AppMicArbiter,
    private val storageManager: ModelStorageManager,
    private val speechEngine: SpeechSpikeEngine,
    private val listeningController: WakeListeningController,
    private val stopSpikeMic: suspend () -> Unit,
    private val orbController: OrbOverlayController,
    private val engineHost: JarvisEngineHost? = null,
) {
    private val prefs = appContext.getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
    @Volatile private var listeningTurnId: String? = null
    @Volatile private var speakingTurnId: String? = null
    @Volatile private var lastSpokenKey: String? = null
    @Volatile private var finalDelivered: Boolean = false

    fun activeTurnId(): String? = listeningTurnId ?: speakingTurnId

    private fun activeModelId(kind: String, defaultId: String): String =
        prefs.getString("active_model_$kind", null)?.takeIf { it.isNotBlank() } ?: defaultId

    fun attachToBus() {
        eventBus.subscribe { envelope ->
            val event = envelope.event
            val turnId = envelope.turnId
            when (event) {
                JarvisEvent.TalkTriggered -> startListening(turnId ?: newTurnId())
                is JarvisEvent.DirectReplyReady -> speak(event.textBn, turnId)
                is JarvisEvent.ClarificationRequested -> speak(event.textBn, turnId)
                is JarvisEvent.ToolFinished -> {
                    val text = event.receipt.proofBn?.ifBlank { null }
                        ?: event.receipt.failureReasonBn ?: ""
                    if (text.isNotBlank()) speak(text, turnId)
                }
                JarvisEvent.StopTriggered -> stopAll()
                is JarvisEvent.TurnCancelled -> {
                    if (turnId == listeningTurnId) stopListening()
                    if (turnId == speakingTurnId) stopSpeaking()
                }
                else -> Unit
            }
        }
    }

    /** Wake word heard outside a measurement session: start a conversation. */
    fun onWakeDetected() {
        if (listeningTurnId != null || speakingTurnId != null) return
        val turnId = newTurnId()
        eventBus.publish(JarvisEvent.TalkTriggered, turnId = turnId)
    }

    private fun newTurnId(): String = "voice-${SystemClock.elapsedRealtime()}"

    private fun modelReady(id: String, kind: String): Boolean =
        storageManager.inspectState(id, kind) != PersistedModelState.NotDownloaded &&
            storageManager.inspectCompleteness(id, kind).isComplete

    private fun startListening(turnId: String) {
        if (listeningTurnId == turnId) return
        stopSpeaking()
        val vadId = activeModelId("vad", "vad-silero")
        val sttId = activeModelId("stt", "stt-bn-zipformer")
        if (engineHost?.isQuarantined(EngineId.STT, sttId) == true) {
            eventBus.publish(
                JarvisEvent.AudioFailed("Bangla STT গতবার ক্র্যাশ করেছিল — নিরাপদ মোডে বন্ধ আছে। Models পাতায় Retry চাপুন।"),
                turnId = turnId,
            )
            return
        }
        if (!modelReady(vadId, "vad") || !modelReady(sttId, "stt")) {
            eventBus.publish(
                JarvisEvent.AudioFailed(
                    "শোনার মডেল (VAD + Bangla STT) সম্পূর্ণ নয় বা ডাউনলোড হয়নি। Models পাতা থেকে " +
                        "Silero VAD ও Bangla STT ডাউনলোড করুন, তারপর আবার Talk চাপুন।",
                ),
                turnId = turnId,
            )
            return
        }
        listeningTurnId = turnId
        finalDelivered = false
        micArbiter.enqueue {
            runCatching { WakeListeningService.stop(appContext) }
            runCatching {
                (listeningController as? AppWakeListeningController)
                    ?.stopForExternalTakeoverInsideArbiter("Voice loop Talk")
            }
            runCatching { stopSpikeMic() }
            micArbiter.ownerKind = MicOwnerKind.VOICE_LOOP
            runCatching {
                speechEngine.startVadStt(
                    vadDir = storageManager.entryDir(vadId),
                    sttDir = storageManager.entryDir(sttId),
                    minSilenceDurationSec = 0.8f,
                ) { event -> onVadSttEvent(turnId, event) }
            }.onFailure { error ->
                if (listeningTurnId == turnId) {
                    listeningTurnId = null
                    eventBus.publish(
                        JarvisEvent.AudioFailed(
                            "মাইক চালু করা যায়নি: ${error.message ?: error::class.java.simpleName}",
                        ),
                        turnId = turnId,
                    )
                    restartWakeIfEnabled()
                }
            }
        }
    }

    private fun onVadSttEvent(turnId: String, event: VadSttEngineEvent) {
        if (listeningTurnId != turnId) return
        when (event) {
            is VadSttEngineEvent.PartialTranscript -> {
                if (event.text.isNotBlank()) {
                    eventBus.publish(JarvisEvent.PartialTranscript(event.text), turnId = turnId)
                }
            }
            is VadSttEngineEvent.FinalTranscript -> {
                val text = event.text.trim()
                if (text.isBlank()) return
                finalDelivered = true
                listeningTurnId = null
                micArbiter.enqueue {
                    runCatching { speechEngine.stopVadStt() }
                    if (micArbiter.ownerKind == MicOwnerKind.VOICE_LOOP) {
                        micArbiter.ownerKind = MicOwnerKind.NONE
                    }
                }
                eventBus.publish(JarvisEvent.TranscriptReady(text), turnId = turnId)
            }
            is VadSttEngineEvent.Failed -> {
                listeningTurnId = null
                engineHost?.recordError(EngineId.STT, "voice_loop", activeModelId("stt", "stt-bn-zipformer"), event.reason)
                eventBus.publish(JarvisEvent.AudioFailed(event.reason), turnId = turnId)
                restartWakeIfEnabled()
            }
            is VadSttEngineEvent.Stopped -> {
                if (!finalDelivered && listeningTurnId == turnId) {
                    listeningTurnId = null
                    eventBus.publish(
                        JarvisEvent.AudioFailed("কিছু শোনা যায়নি। আবার Talk চেপে বলুন।"),
                        turnId = turnId,
                    )
                    restartWakeIfEnabled()
                }
            }
            else -> Unit
        }
    }

    private fun speak(text: String, turnId: String?) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val key = "${turnId ?: ""}|$clean"
        if (lastSpokenKey == key) return
        lastSpokenKey = key

        val ttsEnabled = prefs.getBoolean("tts_enabled", true)
        val ttsId = activeModelId("tts", "tts-bn-piper")
        val espeakId = activeModelId("tts-data", "tts-espeak-data")
        if (!ttsEnabled || !modelReady(ttsId, "tts") || !modelReady(espeakId, "tts-data")) {
            // Caption-only, honestly: never fake Speaking state.
            eventBus.publish(JarvisEvent.SpeechFinished, turnId = turnId)
            restartWakeIfEnabled()
            return
        }
        if (engineHost?.isQuarantined(EngineId.TTS, ttsId) == true) {
            eventBus.publish(JarvisEvent.SpeechFinished, turnId = turnId)
            restartWakeIfEnabled()
            return
        }

        speakingTurnId = turnId
        var speechStartedPublished = false
        val sentences = clean.split(Regex("(?<=[।.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        scope.launch(Dispatchers.Default) {
            val host = engineHost
            for (sentence in sentences) {
                if (speakingTurnId != turnId) break
                val done = CompletableDeferred<Boolean>()
                val work: suspend () -> EngineOpResult<Unit> = {
                    runCatching {
                        speechEngine.speakTts(
                            ttsDir = storageManager.entryDir(ttsId),
                            espeakDataDir = storageManager.entryDir(espeakId),
                            text = sentence,
                        ) { event ->
                            when (event) {
                                is TtsEngineEvent.FirstAudioOutput -> {
                                    // Emit SpeechStarted ONLY once real audio playback starts.
                                    if (!speechStartedPublished && speakingTurnId == turnId) {
                                        speechStartedPublished = true
                                        eventBus.publish(JarvisEvent.SpeechStarted(clean), turnId = turnId)
                                    }
                                }
                                is TtsEngineEvent.Completed -> done.complete(true)
                                is TtsEngineEvent.Stopped -> done.complete(false)
                                is TtsEngineEvent.Failed -> {
                                    engineHost?.recordError(EngineId.TTS, "speak", ttsId, event.reason)
                                    done.complete(false)
                                }
                                else -> Unit
                            }
                        }
                    }.onFailure { err ->
                        engineHost?.recordError(EngineId.TTS, "speak", ttsId, err.message ?: err::class.java.simpleName)
                        done.complete(false)
                    }
                    val ok = withTimeoutOrNull(25_000L) { done.await() } ?: false
                    if (ok) EngineOpResult.Success(Unit) else EngineOpResult.Failed("TTS failed or stopped")
                }
                val opRes = if (host != null) {
                    host.runSerialized(EngineId.TTS, "speak", ttsId, MemoryGuardPolicy.SHERPA_TTS_EST_BYTES, timeoutMs = 30_000L) {
                        work()
                    }
                } else {
                    work()
                }
                if (!opRes.isSuccess) break
            }
            if (speakingTurnId == turnId) {
                speakingTurnId = null
                orbController.setLiveVoiceLevel(0f)
                eventBus.publish(JarvisEvent.SpeechFinished, turnId = turnId)
                restartWakeIfEnabled()
            }
        }
    }

    private fun stopListening() {
        listeningTurnId = null
        micArbiter.enqueue {
            runCatching { speechEngine.stopVadStt() }
            if (micArbiter.ownerKind == MicOwnerKind.VOICE_LOOP) {
                micArbiter.ownerKind = MicOwnerKind.NONE
            }
        }
    }

    private fun stopSpeaking() {
        if (speakingTurnId == null) return
        speakingTurnId = null
        scope.launch(Dispatchers.Default) { runCatching { speechEngine.stopTts() } }
        orbController.setLiveVoiceLevel(0f)
    }

    private fun stopAll() {
        stopListening()
        stopSpeaking()
        restartWakeIfEnabled()
    }

    private fun restartWakeIfEnabled() {
        if (listeningTurnId != null || speakingTurnId != null) return
        val prefs = appContext.getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("wake_listening_enabled", false)) return
        if (prefs.getBoolean("ptt_only", false)) return
        runCatching {
            WakeListeningService.start(appContext, prefs.getFloat("kws_threshold", 0.45f))
        }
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
                // Voice loop (Sherpa mic/TTS) feeds level too, not only the
                // AudioPipeline capture path.
                _voiceLevel.value = event.level.coerceIn(0f, 1f)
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

private fun mapBrainModelEntries(
    entries: List<ModelManifestEntry>,
    states: Map<String, BrainModelState>,
): List<BrainModelEntryUi> {
    return entries.map { entry ->
        val state = states[entry.id] ?: BrainModelState.NotDownloaded
        val displayName = when (entry.id) {
            "qwen3-0.6b-q4_0" -> "SLM Router (Qwen3-0.6B Q4_0)"
            "qwen3-1.7b-q4_k_m" -> "Local LLM (Qwen3-1.7B Q4_K_M)"
            else -> entry.id
        }
        val role = when (entry.kind) {
            "slm-router" -> "Routing only"
            "local-llm" -> "Offline conversation & summaries"
            else -> entry.kind
        }
        when (state) {
            BrainModelState.NotDownloaded -> BrainModelEntryUi(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeBytes = entry.sizeBytes ?: 0L,
                license = entry.license,
                source = entry.source,
                phaseLabel = "Not downloaded",
                isReady = false,
                isVerified = false,
                isResident = false,
                isBusy = false,
                progress = null,
                failureReason = null,
            )
            is BrainModelState.Downloading -> BrainModelEntryUi(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeBytes = entry.sizeBytes ?: 0L,
                license = entry.license,
                source = entry.source,
                phaseLabel = "Downloading...",
                isReady = false,
                isVerified = false,
                isResident = false,
                isBusy = true,
                progress = state.progress,
                failureReason = null,
            )
            is BrainModelState.VerifyingProgress -> BrainModelEntryUi(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeBytes = entry.sizeBytes ?: 0L,
                license = entry.license,
                source = entry.source,
                phaseLabel = "Verifying SHA-256... ${(state.progress * 100).toInt()}%",
                isReady = false,
                isVerified = false,
                isResident = false,
                isBusy = true,
                progress = state.progress,
                failureReason = null,
            )
            BrainModelState.Verifying -> BrainModelEntryUi(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeBytes = entry.sizeBytes ?: 0L,
                license = entry.license,
                source = entry.source,
                phaseLabel = "Verifying SHA-256...",
                isReady = false,
                isVerified = false,
                isResident = false,
                isBusy = true,
                progress = null,
                failureReason = null,
            )
            is BrainModelState.Ready -> BrainModelEntryUi(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeBytes = entry.sizeBytes ?: 0L,
                license = entry.license,
                source = entry.source,
                phaseLabel = when {
                    state.isResident -> "Loaded in RAM"
                    state.verified -> "Ready (SHA-256 verified)"
                    else -> "Ready (unverified)"
                },
                isReady = true,
                isVerified = state.verified,
                isResident = state.isResident,
                isActive = state.isResident,
                isBusy = false,
                progress = 1f,
                failureReason = null,
            )
            is BrainModelState.Failed -> BrainModelEntryUi(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeBytes = entry.sizeBytes ?: 0L,
                license = entry.license,
                source = entry.source,
                phaseLabel = "Failed",
                isReady = false,
                isVerified = false,
                isResident = false,
                isBusy = false,
                progress = null,
                failureReason = state.reason,
            )
        }
    }
}

private class AppBrainModelsHost(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val entries: List<ModelManifestEntry>,
    private val manager: BrainModelManager,
    private val deviceProfiler: DeviceProfiler,
    private val engineHost: JarvisEngineHost? = null,
    private val llamaBridge: RealLlamaEngineBridge? = null,
) : BrainModelsHost {

    private val testNotes = MutableStateFlow<Map<String, Pair<Boolean, String>>>(emptyMap())
    private val testingIds = MutableStateFlow<Set<String>>(emptySet())
    private val activatingIds = MutableStateFlow<Set<String>>(emptySet())
    private val taskJobs = mutableMapOf<String, Job>()

    private val _brainModels = MutableStateFlow(mapBrainModelEntries(entries, manager.modelStates.value))
    override val brainModels: StateFlow<List<BrainModelEntryUi>> = _brainModels.asStateFlow()

    private val _profileBanner = MutableStateFlow<DeviceProfileBannerUi?>(null)
    override val profileBanner: StateFlow<DeviceProfileBannerUi?> = _profileBanner.asStateFlow()

    init {
        val snap = runCatching { deviceProfiler.profile() }.getOrNull()
        if (snap != null) {
            _profileBanner.value = DeviceProfileBannerUi(
                tierLabel = snap.tier.displayName,
                suggestionText = snap.suggestionDescription,
                show4GbLagWarning = snap.tier == DeviceHardwareTier.TIER_4GB,
                storageConstrained = snap.storageConstrained,
            )
        }
        scope.launch {
            manager.modelStates.collect { refreshUi() }
        }
        // Interrupted brain downloads resume by themselves on app start,
        // unless explicitly cancelled (audit P0).
        val cancelled = appContext
            .getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
            .getStringSet("cancelled_downloads", emptySet()) ?: emptySet()
        entries.filter { manager.partBytes(it.id) > 0L && it.id !in cancelled }
            .forEach { downloadBrainModel(it.id) }
    }

    override fun downloadBrainModel(id: String) {
        if (taskJobs[id]?.isActive == true) return
        val dlPrefs = appContext.getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
        dlPrefs.edit().putStringSet(
            "cancelled_downloads",
            (dlPrefs.getStringSet("cancelled_downloads", emptySet()) ?: emptySet()) - id,
        ).apply()
        taskJobs[id] = scope.launch(Dispatchers.IO) {
            ModelDownloadService.acquire(appContext)
            try {
                manager.downloadModel(id)
            } finally {
                ModelDownloadService.release(appContext)
            }
        }
    }

    override fun importBrainModel(id: String, uri: Uri) {
        scope.launch(Dispatchers.IO) {
            val stream = runCatching { appContext.contentResolver.openInputStream(uri) }.getOrNull()
            if (stream != null) {
                manager.importModelFromStream(id, stream, uri.lastPathSegment ?: "model.gguf")
            }
        }
    }

    override fun deleteBrainModel(id: String) {
        val job = taskJobs.remove(id)
        job?.cancel()
        scope.launch(Dispatchers.IO) {
            runCatching { job?.join() }
            if (llamaBridge?.loadedModelId == id) {
                engineHost?.unloadBrainSafely() ?: manager.unloadModel()
            }
            manager.deleteModel(id, confirmed = true)
            refreshUi()
        }
    }

    override fun loadBrainModel(id: String) {
        scope.launch(Dispatchers.IO) {
            engineHost?.loadBrainSafely(id) ?: manager.swapToModel(id)
            refreshUi()
        }
    }

    private fun refreshUi() {
        val states = manager.modelStates.value
        _brainModels.value = mapBrainModelEntries(entries, states).map { ui ->
            val note = testNotes.value[ui.id]
            val quarantinedReason = engineHost?.quarantineReason(
                if (ui.roleLabel.contains("SLM", ignoreCase = true)) EngineId.SLM else EngineId.LLM,
                ui.id,
            )
            ui.copy(
                phaseLabel = if (quarantinedReason != null) "Paused (quarantined)" else ui.phaseLabel,
                isTesting = ui.id in testingIds.value,
                isActivating = ui.id in activatingIds.value,
                testNote = quarantinedReason ?: note?.second,
                testFailed = quarantinedReason != null || note?.first == false,
            )
        }
    }

    override fun verifyBrainModel(id: String) {
        if (taskJobs[id]?.isActive == true) return
        taskJobs[id] = scope.launch(Dispatchers.IO) {
            val ok = manager.verifyModel(id, forceRehash = true) is BrainModelState.Ready
            testNotes.value = testNotes.value + (id to (ok to
                if (ok) "Verified: SHA-256 matches catalog." else "Verify failed — see reason above."))
            refreshUi()
        }
    }

    override fun testBrainModel(id: String) {
        if (taskJobs[id]?.isActive == true) return
        testingIds.value = testingIds.value + id
        refreshUi()
        taskJobs[id] = scope.launch(Dispatchers.IO) {
            try {
                val res = engineHost?.testBrainSafely(id) ?: run {
                    val verified = manager.verifyModel(id, forceRehash = true) is BrainModelState.Ready
                    if (!verified) EngineOpResult.Failed("Test failed at verify step — see reason above.")
                    else if (manager.swapToModel(id)) EngineOpResult.Success("Verified and loaded in RAM.")
                    else EngineOpResult.Failed(manager.getLastLoadFailureReason(id) ?: "unknown error")
                }
                when (res) {
                    is EngineOpResult.Success -> testNotes.value = testNotes.value + (id to (true to res.value))
                    is EngineOpResult.Failed -> testNotes.value = testNotes.value + (id to (false to "Test failed: ${res.reason}"))
                    is EngineOpResult.Refused -> testNotes.value = testNotes.value + (id to (false to res.reason))
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Throwable) {
                testNotes.value = testNotes.value + (id to (false to "Test failed: ${e.message ?: e::class.java.simpleName}"))
            } finally {
                testingIds.value = testingIds.value - id
                refreshUi()
            }
        }
    }

    override fun activateBrainModel(id: String) {
        if (taskJobs[id]?.isActive == true) return
        activatingIds.value = activatingIds.value + id
        refreshUi()
        taskJobs[id] = scope.launch(Dispatchers.IO) {
            try {
                val state = manager.modelStates.value[id]
                val needsVerify = state is BrainModelState.Ready && !state.verified
                if (needsVerify && manager.verifyModel(id, forceRehash = true) !is BrainModelState.Ready) {
                    testNotes.value = testNotes.value + (id to (false to "Use failed at verify step — see reason above."))
                    return@launch
                }
                val entry = entries.firstOrNull { it.id == id }
                if (entry != null) {
                    appContext.getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
                        .edit()
                        .putString("active_model_${entry.kind}", entry.id)
                        .apply()
                }
                val res = engineHost?.loadBrainSafely(id) ?: run {
                    if (manager.swapToModel(id)) EngineOpResult.Success(true)
                    else EngineOpResult.Failed(manager.getLastLoadFailureReason(id) ?: "unknown error")
                }
                when (res) {
                    is EngineOpResult.Success -> testNotes.value = testNotes.value + (id to (true to "Active & loaded in RAM, ready to answer."))
                    is EngineOpResult.Failed -> testNotes.value = testNotes.value + (id to (false to "Use failed: ${res.reason}"))
                    is EngineOpResult.Refused -> testNotes.value = testNotes.value + (id to (false to res.reason))
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Throwable) {
                testNotes.value = testNotes.value + (id to (false to "Use failed: ${e.message ?: e::class.java.simpleName}"))
            } finally {
                activatingIds.value = activatingIds.value - id
                refreshUi()
            }
        }
    }

    override fun cancelBrainModelTask(id: String) {
        taskJobs[id]?.cancel()
        val dlPrefs = appContext.getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
        dlPrefs.edit().putStringSet(
            "cancelled_downloads",
            (dlPrefs.getStringSet("cancelled_downloads", emptySet()) ?: emptySet()) + id,
        ).apply()
        testingIds.value = testingIds.value - id
        activatingIds.value = activatingIds.value - id
        refreshUi()
    }

    override fun unloadBrainModels() {
        scope.launch(Dispatchers.IO) {
            engineHost?.unloadBrainSafely() ?: manager.unloadModel()
            refreshUi()
        }
    }
}

private class AppOnlineBrainHost(
    private val scope: CoroutineScope,
    private val keyVault: OnlineKeyVault,
    private val preferencesStore: OnlinePreferencesStore,
    private val circuitBreaker: OnlineCircuitBreaker,
    private val actionLogStore: OnlineActionLogStore,
    private val driver: OnlineBrainDriverImpl,
    private val toolExecutor: ToolExecutor,
    private val monotonicClockMs: () -> Long,
) : OnlineBrainHost {

    private val lastTestStatuses = mutableMapOf<OnlineProvider, String>()
    private var clipboardOfferProvider: OnlineProvider? = null
    private val _uiState = MutableStateFlow(OnlineBrainUiState())
    override val uiState: StateFlow<OnlineBrainUiState> = _uiState.asStateFlow()

    init {
        refresh()
        scope.launch {
            driver.metrics.collect { refresh() }
        }
    }

    private fun refresh() {
        val snap = circuitBreaker.snapshot()
        val caps = toolExecutor.capabilities().associate { it.tool to it.fence }
        val toolNames = FrozenToolSpec.FROZEN_TOOL_NAMES.toList()
        val providerCards = OnlineProvider.entries.map { provider ->
            val avail = snap.providers[provider]
            val selectedModel = preferencesStore.getSelectedModelId(provider)
            val allowed = OnlineModelAllowlist.modelsForProvider(provider).map { opt ->
                OnlineModelOptionUi(
                    id = opt.id,
                    displayName = opt.displayName,
                    supportsStreaming = opt.supportsStreaming,
                    supportsTools = opt.supportsTools,
                )
            }
            val toolSwitches = toolNames.map { tool ->
                OnlineToolSwitchUi(
                    toolName = tool,
                    fence = caps[tool] ?: FenceLevel.SAFE,
                    enabled = preferencesStore.isToolSwitchEnabled(provider, tool),
                )
            }
            OnlineProviderCardUi(
                provider = provider,
                displayName = when (provider) {
                    OnlineProvider.GEMINI -> "Google Gemini"
                    OnlineProvider.OPENROUTER -> "OpenRouter"
                    OnlineProvider.GROQ -> "Groq"
                },
                hasKey = keyVault.hasKey(provider),
                last4 = keyVault.getLast4(provider),
                keyRejected = avail?.keyRejected == true,
                cooldownRemainingSeconds = ((avail?.cooldownRemainingMs ?: 0L) + 999L) / 1000L,
                selectedModelId = selectedModel,
                allowedModels = allowed,
                toolSwitches = toolSwitches,
                simulateLimitActive = circuitBreaker.isSimulateLimitActive(provider),
                privacyNote = when (provider) {
                    OnlineProvider.GEMINI -> "Free tier may train on prompts; never send secrets."
                    OnlineProvider.OPENROUTER -> "Routes to selected upstream model host; free tier limits apply."
                    OnlineProvider.GROQ -> "Third-party cloud inference; no sensitive data leaves phone."
                },
                lastTestStatus = lastTestStatuses[provider],
            )
        }
        val entries = actionLogStore.getAllEntries().takeLast(50).reversed().map { e ->
            OnlineActionLogEntryUi(
                proposalId = e.proposalId,
                provider = e.provider,
                tool = e.tool,
                fence = e.fence,
                outcome = e.outcome,
                timestampMs = e.monotonicMs,
            )
        }
        val summary = actionLogStore.getSummaryCounts()
        val m = driver.metrics.value
        _uiState.value = OnlineBrainUiState(
            masterEnabled = preferencesStore.masterEnabled,
            providers = providerCards,
            actionLog = entries,
            totalRefusals = summary.totalRefusals,
            lastStatusCaptionBn = m.lastStatusCaptionBn,
            lastAnsweringProvider = m.lastAnsweringProvider,
            lastFirstTokenMs = m.lastFirstTokenLatencyMs,
            clipboardClearOfferProvider = clipboardOfferProvider,
        )
    }

    override fun setMasterEnabled(enabled: Boolean) {
        preferencesStore.masterEnabled = enabled
        refresh()
    }

    override fun saveKey(provider: OnlineProvider, keyChars: CharArray): Boolean {
        val ok = keyVault.saveKey(provider, keyChars)
        keyChars.fill('\u0000')
        if (ok) {
            circuitBreaker.clearKeyRejected(provider)
            lastTestStatuses[provider] = "Saved (untested)"
            clipboardOfferProvider = provider
        }
        refresh()
        return ok
    }

    override fun dismissClipboardOffer() {
        clipboardOfferProvider = null
        refresh()
    }

    override fun deleteKey(provider: OnlineProvider) {
        keyVault.deleteKey(provider)
        circuitBreaker.clearKeyRejected(provider)
        lastTestStatuses.remove(provider)
        refresh()
    }

    override fun testKey(provider: OnlineProvider) {
        lastTestStatuses[provider] = "Testing..."
        refresh()
        scope.launch(Dispatchers.IO) {
            val res = driver.testKey(provider)
            lastTestStatuses[provider] = when (res) {
                is KeyTestResult.Works -> "Works (${res.latencyMs} ms)"
                is KeyTestResult.Rejected -> "Rejected (HTTP ${res.httpStatus})"
                is KeyTestResult.RateLimited -> "Rate limited (retry ${res.retryAfterSeconds ?: 60}s)"
                is KeyTestResult.NoNetwork -> "No network: ${res.detail}"
                is KeyTestResult.NoKey -> "No key saved"
            }
            refresh()
        }
    }

    override fun selectModel(provider: OnlineProvider, modelId: String) {
        preferencesStore.setSelectedModelId(provider, modelId)
        refresh()
    }

    override fun setToolSwitch(provider: OnlineProvider, toolName: String, enabled: Boolean) {
        preferencesStore.setToolSwitchEnabled(provider, toolName, enabled)
        refresh()
    }

    override fun setSimulateLimit(provider: OnlineProvider, active: Boolean) {
        circuitBreaker.setSimulateLimit(provider, active)
        refresh()
    }

    override fun clearActionLog() {
        actionLogStore.clear(confirmed = true)
        refresh()
    }
}

private class AppOfflineBrainDiagnosticHost(
    private val scope: CoroutineScope,
    private val entries: List<ModelManifestEntry>,
    private val manager: BrainModelManager,
    private val llamaBridge: RealLlamaEngineBridge,
    private val deviceProfiler: DeviceProfiler,
    private val warmSleepPolicy: WarmSleepAndThermalPolicy,
    private val slmRouter: SlmRouter,
    private val localLlmEngine: LocalLlmEngine,
    private val onlineDriver: OnlineBrainDriverImpl,
    private val journeyLog: InMemoryJourneyLog,
) : OfflineBrainDiagnosticHost {

    private val _uiState = MutableStateFlow(OfflineBrainDiagnosticUiState())
    override val uiState: StateFlow<OfflineBrainDiagnosticUiState> = _uiState.asStateFlow()

    private var sampleLog = ""
    private var benchmarkLog = ""
    private var nativeExerciseLog = ""
    private var running = false

    init {
        refresh()
        scope.launch { manager.modelStates.collect { refresh() } }
        scope.launch { localLlmEngine.metrics.collect { refresh() } }
        scope.launch { slmRouter.recentDecisions.collect { refresh() } }
        scope.launch { onlineDriver.metrics.collect { refresh() } }
    }

    override fun refresh() {
        val snap = runCatching { deviceProfiler.profile() }.getOrNull()
        val pssMb = llamaBridge.getPssBytes() / (1024L * 1024L)
        val thermalStep = snap?.let { warmSleepPolicy.updateThermalStatus(it.thermalStatus) }
        val warmSleep = warmSleepPolicy.evaluateWarmSleepState(isCharging = false, batteryPercent = 80)
        val llmMetrics = localLlmEngine.metrics.value
        val onMetrics = onlineDriver.metrics.value
        val decisions = slmRouter.recentDecisions.value.takeLast(12).reversed().map { d ->
            RouterDecisionUi(
                monotonicMs = d.monotonicMs,
                path = d.path.name,
                reasonCode = d.reasonCode,
                inputsSummary = d.inputsSummary,
            )
        }
        val journeyLines = journeyLog.entries.value.takeLast(20).reversed()
            .map { "${it.monotonicMs}ms · ${it.kind}" }

        _uiState.value = OfflineBrainDiagnosticUiState(
            tierLabel = snap?.tier?.displayName ?: "Unknown",
            totalRamMb = (snap?.totalRamBytes ?: 0L) / (1024L * 1024L),
            availableRamMb = (snap?.availableRamBytes ?: 0L) / (1024L * 1024L),
            cpuCores = snap?.cpuCores ?: 0,
            recommendedThreads = snap?.recommendedThreads ?: 0,
            freeStorageMb = (snap?.freeStorageBytes ?: 0L) / (1024L * 1024L),
            thermalLabel = "${snap?.thermalStatusLabel ?: "Unknown"} (step ${thermalStep?.step ?: 0})",
            isThermalProxy = snap?.isThermalProxy ?: false,
            processPssMb = pssMb,
            warmSleepState = warmSleep.name,
            policyConstantsSummary = "idle=${WarmSleepAndThermalPolicy.DEFAULT_IDLE_TIMEOUT_MS / 60000}m · lowBatt=${WarmSleepAndThermalPolicy.DEFAULT_LOW_BATTERY_PERCENT}% · cooldown=${WarmSleepAndThermalPolicy.DEFAULT_RECOVERY_COOLDOWN_MS / 1000}s",
            models = mapBrainModelEntries(entries, manager.modelStates.value),
            lastColdLoadMs = llamaBridge.coldLoadTimeMs,
            recentDecisions = decisions,
            llmIsGenerating = llmMetrics.isGenerating,
            llmLastFirstTokenMs = llmMetrics.lastFirstTokenMs,
            llmLastTps = llmMetrics.lastTokensPerSecond,
            onlineLastProvider = onMetrics.lastAnsweringProvider?.name ?: "None",
            onlineLastFirstTokenMs = onMetrics.lastFirstTokenLatencyMs,
            onlineTotalAnswered = onMetrics.totalTurnsAnswered,
            onlineTotalFailovers = onMetrics.totalFailovers,
            sampleOutputLog = sampleLog,
            benchmarkSummary = benchmarkLog,
            nativeExerciseResult = nativeExerciseLog,
            journeySnapshotLines = journeyLines,
            isRunningTask = running,
        )
    }

    override fun loadModel(modelId: String) {
        scope.launch(Dispatchers.IO) {
            running = true
            refresh()
            manager.swapToModel(modelId)
            running = false
            refresh()
        }
    }

    override fun unloadModels() {
        scope.launch(Dispatchers.IO) {
            manager.unloadModel()
            refresh()
        }
    }

    override fun runSamplePromptSet() {
        scope.launch(Dispatchers.IO) {
            running = true
            refresh()
            val sb = StringBuilder()
            val prompts = listOf(
                "আজকের কাজ গুছিয়ে দাও",
                "আমি খুব ক্লান্ত লাগছে",
                "ব্যাটারি কত?",
            )
            for ((i, p) in prompts.withIndex()) {
                val decision = slmRouter.decide(
                    RouterInputs(
                        turnId = "diag-sample-$i",
                        transcript = p,
                        complexity = if (i == 0) TaskComplexity.SUMMARY else TaskComplexity.CONVERSATION,
                        internetKnown = null,
                        batteryPercent = 80,
                        isCharging = false,
                        speedNeeded = false,
                        deviceTierLabel = _uiState.value.tierLabel,
                        is4GbTier = _uiState.value.tierLabel.startsWith("4"),
                        slmReady = false,
                        localLlmReady = llamaBridge.isLoaded(),
                    ),
                )
                sb.append("[$i] route=${decision.path} (${decision.reasonCode})\n")
            }
            if (llamaBridge.isLoaded()) {
                val budget = LocalLlmBudgetPolicy.forTier(
                    tierLabel = _uiState.value.tierLabel,
                    thermalStep = warmSleepPolicy.currentStep().step,
                )
                val res = localLlmEngine.generate(
                    turnId = "diag-llm-sample",
                    segments = listOf(TaggedSegment(SegmentTag.USER, prompts.first())),
                    budget = budget,
                    systemPrompt = "Answer briefly in Bengali.",
                )
                sb.append("LLM: ").append(
                    when (res) {
                        is LocalLlmResult.Answered -> "ok (${res.tokenCount} tok, ${res.firstTokenMs ?: -1}ms)"
                        is LocalLlmResult.Unavailable -> res.reasonBn
                        is LocalLlmResult.Failed -> res.reasonBn
                        is LocalLlmResult.Cancelled -> "cancelled"
                    },
                )
            } else {
                sb.append("LLM: No local model loaded (native C++ library unavailable if stripped).")
            }
            sampleLog = sb.toString().trim()
            running = false
            refresh()
        }
    }

    override fun runBenchmark() {
        scope.launch(Dispatchers.IO) {
            running = true
            refresh()
            benchmarkLog = if (!llamaBridge.isLoaded()) {
                "Unavailable: load a verified GGUF model first (requires native libai-chat.so)."
            } else {
                runCatching {
                    val out = llamaBridge.benchmark(pp = 16, tg = 16, pl = 16, nr = 5)
                    "5x bench: $out"
                }.getOrElse { "Benchmark failed: ${it.message}" }
            }
            running = false
            refresh()
        }
    }

    override fun exerciseNativeEntry() {
        scope.launch(Dispatchers.IO) {
            val st = llamaBridge.state.value
            val loaded = llamaBridge.isLoaded()
            nativeExerciseLog = when (st) {
                is LlamaBridgeState.Error -> "Native bridge error (safe fallback, no crash): ${st.message}"
                else -> "Native bridge state=${st::class.simpleName}, loaded=$loaded, PSS=${llamaBridge.getPssBytes() / (1024L * 1024L)}MB"
            }
            refresh()
        }
    }

    override fun formattedDiagnosticLog(): String {
        val s = _uiState.value
        return buildString {
            appendLine("=== Jarvis Offline Brain Diagnostic ===")
            appendLine("Tier: ${s.tierLabel} | RAM: ${s.availableRamMb}/${s.totalRamMb} MB | Cores: ${s.cpuCores} (threads ${s.recommendedThreads})")
            appendLine("Free storage: ${s.freeStorageMb} MB | Thermal: ${s.thermalLabel} | PSS: ${s.processPssMb} MB")
            appendLine("Warm-sleep: ${s.warmSleepState} (${s.policyConstantsSummary})")
            appendLine("Cold load: ${s.lastColdLoadMs ?: -1} ms")
            appendLine("Online: provider=${s.onlineLastProvider} firstToken=${s.onlineLastFirstTokenMs ?: -1}ms answered=${s.onlineTotalAnswered} failovers=${s.onlineTotalFailovers}")
            if (s.benchmarkSummary.isNotBlank()) appendLine("Benchmark: ${s.benchmarkSummary}")
            if (s.sampleOutputLog.isNotBlank()) appendLine("Sample:\n${s.sampleOutputLog}")
            if (s.nativeExerciseResult.isNotBlank()) appendLine("Native: ${s.nativeExerciseResult}")
            appendLine("Recent decisions (${s.recentDecisions.size}):")
            s.recentDecisions.forEach { appendLine("  ${it.monotonicMs}ms ${it.path} ${it.reasonCode}") }
        }
    }
}

private class AppLayersHost(
    private val layerGate: SharedPrefsLayerGate,
) : LayersHost {
    private val _layers = MutableStateFlow(layerGate.all())
    override val layers: StateFlow<List<LayerState>> = _layers.asStateFlow()

    override fun setLayerEnabled(id: LayerId, enabled: Boolean) {
        layerGate.setEnabled(id, enabled)
        refresh()
    }

    override fun refresh() {
        _layers.value = layerGate.all()
    }
}

private class AppPermissionWizardHost(
    private val appContext: Context,
) : PermissionWizardHost {
    private val reader = object : WizardSystemStateReader {
        override fun sdkInt(): Int = Build.VERSION.SDK_INT

        override fun isHuaweiOrHonorDevice(): Boolean {
            val m = Build.MANUFACTURER.lowercase(Locale.US)
            val b = Build.BRAND.lowercase(Locale.US)
            return m.contains("huawei") || m.contains("honor") || b.contains("huawei") || b.contains("honor")
        }

        override fun readStatus(stepId: WizardStepId): WizardStepStatus = when (stepId) {
            WizardStepId.MICROPHONE ->
                if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    WizardStepStatus.GRANTED
                } else WizardStepStatus.DENIED
            WizardStepId.NOTIFICATIONS -> {
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                val osEnabled = nm?.areNotificationsEnabled() == true
                val runtimeOk = Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                if (osEnabled && runtimeOk) WizardStepStatus.GRANTED else WizardStepStatus.DENIED
            }
            WizardStepId.OVERLAY ->
                if (isOverlayAllowed(appContext)) WizardStepStatus.GRANTED else WizardStepStatus.DENIED
            WizardStepId.EXACT_ALARMS ->
                if (Build.VERSION.SDK_INT >= 31) {
                    val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                    if (am?.canScheduleExactAlarms() == true) WizardStepStatus.GRANTED else WizardStepStatus.DENIED
                } else WizardStepStatus.NOT_NEEDED
            WizardStepId.DND_ACCESS -> {
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (nm?.isNotificationPolicyAccessGranted == true) WizardStepStatus.GRANTED else WizardStepStatus.DENIED
            }
            WizardStepId.BATTERY_EXEMPTION -> {
                val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                if (pm?.isIgnoringBatteryOptimizations(appContext.packageName) == true) WizardStepStatus.GRANTED else WizardStepStatus.DENIED
            }
            // EMUI exposes no API to verify App Launch state; never claim
            // GRANTED for this step. The guide stays available to re-check.
            WizardStepId.HUAWEI_APP_LAUNCH -> WizardStepStatus.MANUAL_CHECK
            WizardStepId.USAGE_ACCESS ->
                if (isUsageAccessGranted(appContext)) WizardStepStatus.GRANTED else WizardStepStatus.DENIED
            WizardStepId.NOTIFICATION_LISTENER ->
                if (isNotificationListenerEnabled(appContext)) WizardStepStatus.GRANTED else WizardStepStatus.DENIED
            WizardStepId.ACCESSIBILITY_SERVICE ->
                if (isAccessibilityServiceEnabled(appContext)) WizardStepStatus.GRANTED else WizardStepStatus.DENIED
            WizardStepId.STORAGE_ACCESS -> WizardStepStatus.NOT_NEEDED
            WizardStepId.ACTIVITY_RECOGNITION ->
                if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED) {
                    WizardStepStatus.GRANTED
                } else WizardStepStatus.DENIED
            WizardStepId.LOCATION_OPTIONAL ->
                if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                ) {
                    WizardStepStatus.GRANTED
                } else WizardStepStatus.DENIED
            WizardStepId.ANDROID_13_RESTRICTED -> WizardStepStatus.NEEDS_RESTRICTED_SETTINGS
        }
    }

    private val _steps = MutableStateFlow(buildUi())
    override val steps: StateFlow<List<WizardStepUi>> = _steps.asStateFlow()

    override fun refresh() {
        _steps.value = buildUi()
    }

    private val _feedback = MutableStateFlow<String?>(null)
    override val feedbackMessage: StateFlow<String?> = _feedback.asStateFlow()

    override fun dismissFeedback() {
        _feedback.value = null
    }

    override fun openAppDetails() {
        val pkgUri = Uri.fromParts("package", appContext.packageName, null)
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
            .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        val ok = runCatching { appContext.startActivity(intent) }.isSuccess
        _feedback.value = if (ok) null else "Could not open App info on this phone."
    }

    override fun openStepSettings(stepId: String) {
        val id = runCatching { WizardStepId.valueOf(stepId) }.getOrNull() ?: return
        val pkgUri = Uri.fromParts("package", appContext.packageName, null)
        val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
            .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

        if (id == WizardStepId.HUAWEI_APP_LAUNCH) {
            val huaweiIntents = listOf(
                Intent().setClassName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                ),
                Intent().setClassName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.optimize.process.ProtectActivity",
                ),
                Intent().setClassName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
                ),
                Intent().setClassName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.optimize.bootstart.BootStartActivity",
                ),
            )
            val launched = huaweiIntents.any { candidate ->
                candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { appContext.startActivity(candidate) }.isSuccess
            }
            if (!launched) {
                runCatching { appContext.startActivity(appDetailsIntent) }
            }
            refresh()
            return
        }

        val candidates: List<Intent> = when (id) {
            WizardStepId.OVERLAY -> listOf(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri),
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
                appDetailsIntent,
            )
            WizardStepId.DND_ACCESS -> listOf(
                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
                appDetailsIntent,
            )
            WizardStepId.BATTERY_EXEMPTION -> listOf(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                appDetailsIntent,
            )
            WizardStepId.USAGE_ACCESS -> listOf(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, pkgUri),
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                appDetailsIntent,
            )
            WizardStepId.NOTIFICATION_LISTENER -> listOf(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                appDetailsIntent,
            )
            WizardStepId.ACCESSIBILITY_SERVICE -> listOf(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                appDetailsIntent,
            )
            WizardStepId.EXACT_ALARMS -> if (Build.VERSION.SDK_INT >= 31) {
                listOf(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkgUri), appDetailsIntent)
            } else {
                listOf(appDetailsIntent)
            }
            WizardStepId.NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                listOf(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, appContext.packageName),
                    appDetailsIntent,
                )
            } else {
                listOf(appDetailsIntent)
            }
            else -> listOf(appDetailsIntent)
        }

        candidates.any { candidate ->
            candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { appContext.startActivity(candidate) }.isSuccess
        }
    }

    private fun isOverlayAllowed(context: Context): Boolean {
        if (runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)) return true
        return checkAppOpAllowed(context, android.app.AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW)
    }

    private fun isUsageAccessGranted(context: Context): Boolean {
        return checkAppOpAllowed(context, android.app.AppOpsManager.OPSTR_GET_USAGE_STATS)
    }

    @Suppress("DEPRECATION")
    private fun checkAppOpAllowed(context: Context, op: String): Boolean {
        return runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? android.app.AppOpsManager ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(op, android.os.Process.myUid(), context.packageName)
            } else {
                appOps.checkOpNoThrow(op, android.os.Process.myUid(), context.packageName)
            }
            mode == android.app.AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }

    private fun isNotificationListenerEnabled(context: Context): Boolean {
        if (com.hadi.jarvis.companion.notify.JarvisNotificationListenerService.isConnected) return true
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        if (flat.isBlank()) return false
        return flat.split(':').any { token ->
            val cn = android.content.ComponentName.unflattenFromString(token)
            cn != null && cn.packageName == context.packageName
        }
    }

    private fun isAccessibilityServiceEnabled(context: Context): Boolean {
        if (com.hadi.jarvis.companion.screen.JarvisAccessibilityService.isConnected) return true
        val amEnabled = runCatching {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager
            am?.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.any { info ->
                    val svc = info.resolveInfo?.serviceInfo
                    svc != null && svc.packageName == context.packageName
                } == true
        }.getOrDefault(false)
        if (amEnabled) return true
        val flat = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        if (flat.isBlank()) return false
        return flat.split(':').any { token ->
            val cn = android.content.ComponentName.unflattenFromString(token)
            cn != null && cn.packageName == context.packageName
        }
    }

    private fun buildUi(): List<WizardStepUi> = PermissionWizardCatalog.evaluate(reader).map { snap ->
        WizardStepUi(
            id = snap.definition.id.name,
            title = snap.definition.title,
            plainReason = snap.definition.plainReason,
            settingsHint = snap.definition.settingsHint,
            statusLabel = snap.status.name.replace('_', ' '),
            isGranted = snap.status == WizardStepStatus.GRANTED,
            actionLabel = snap.actionLabel,
            optional = snap.definition.optional,
            isManualCheck = snap.status == WizardStepStatus.MANUAL_CHECK,
        )
    }
}

private class AppActivityLogHost(
    private val auditLog: PersistentAuditLog,
) : ActivityLogHost {
    private val _entries = MutableStateFlow(auditLog.recent(100))
    override val entries: StateFlow<List<AuditEntry>> = _entries.asStateFlow()

    override fun refresh(filterKind: AuditKind?) {
        _entries.value = auditLog.recent(100, filterKind)
    }

    override fun deleteAllConfirmed() {
        auditLog.deleteAll(confirmedTap = true)
        refresh(null)
    }
}

private class AppMp3ConsoleHost(
    private val appContext: Context,
    private val layerGate: SharedPrefsLayerGate,
    private val prayerManager: PrayerRoutineManager,
    private val organizerEngine: FileOrganizerEngine,
    private val notificationHub: NotificationHub,
    private val screenGuard: ScreenControlGuard,
    private val ledgerEngine: LedgerHealthLocationEngine,
    private val memoryManager: MemoryManager,
    private val proactiveEngine: ProactiveEngine,
    private val phoneDoctor: PhoneDoctor,
    private val paperEngine: PaperReaderEngine,
    private val companionBehavior: CompanionBehavior,
    private val emergencyEngine: EmergencySafetyEngine,
    private val remoteGate: RemoteControlGate,
    private val deviceProfiler: DeviceProfiler,
    private val auditLog: PersistentAuditLog,
) : Mp3ConsoleHost {
    private val _cards = MutableStateFlow<List<LayerConsoleCardUi>>(emptyList())
    override val cards: StateFlow<List<LayerConsoleCardUi>> = _cards.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    override val feedbackBanner: StateFlow<String?> = _feedback.asStateFlow()

    init {
        refresh()
    }

    override fun refresh() {
        val prayerToday = PrayerTimeCalculator.calculateDay(
            date = LocalDate.now(),
            latitude = 23.8103,
            longitude = 90.4125,
            timezoneOffsetHours = 6.0,
        )
        val (nextP, nextT) = PrayerTimeCalculator.nextPrayer(prayerToday, LocalTime.now())
        val canExact = Build.VERSION.SDK_INT < 31 ||
            ((appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.canScheduleExactAlarms() == true)
        val freeMb = appContext.filesDir.freeSpace / (1024L * 1024L)
        val totalMb = appContext.filesDir.totalSpace / (1024L * 1024L)
        val profile = deviceProfiler.profile()
        val pssMb = android.os.Debug.getPss() / 1024L
        val doctorReport = phoneDoctor.diagnose(
            PhoneDoctorMetrics(
                freeStorageBytes = profile.freeStorageBytes,
                totalStorageBytes = appContext.filesDir.totalSpace,
                jarvisRamMb = pssMb,
                jarvisBatteryPctEstimate = 0.0,
                jarvisDataKb = runCatching {
                    val uid = android.os.Process.myUid()
                    val rx = android.net.TrafficStats.getUidRxBytes(uid)
                    val tx = android.net.TrafficStats.getUidTxBytes(uid)
                    if (rx < 0 || tx < 0) 0L else (rx + tx) / 1024L
                }.getOrDefault(0L),
                duplicateBytes = 0L,
                unusedAppCount = 0,
                sensitivePermissionApps = 0,
                backgroundKillCount = 0,
            ),
        )

        fun card(
            id: LayerId,
            title: String,
            subtitle: String,
            statusSummary: String,
            detailLines: List<String>,
            primary: String? = null,
            secondary: String? = null,
            danger: String? = null,
        ): LayerConsoleCardUi {
            val st = layerGate.state(id)
            return LayerConsoleCardUi(
                id = id,
                title = title,
                subtitle = subtitle,
                enabled = st.enabled,
                available = st.available,
                unavailableReason = st.unavailableReason,
                statusSummary = statusSummary,
                detailLines = detailLines,
                primaryActionLabel = primary,
                secondaryActionLabel = secondary,
                dangerActionLabel = danger,
            )
        }

        _cards.value = listOf(
            card(
                LayerId.PRAYER,
                "Prayer & Focus",
                "Offline Karachi/Hanafi calculation, qaza, and failsafe focus lock",
                "Next: ${nextP.name} at $nextT · ${prayerToday.hijriDate.day} ${prayerToday.hijriDate.monthName} (approx.)",
                listOf(
                    prayerManager.reminderScheduleNote(canExact),
                    "Check times against your local mosque; use minute offsets as needed.",
                    "Focus active: ${prayerManager.currentFocusState().active}",
                ),
                primary = "Start 25m Focus",
                secondary = "End Focus",
            ),
            card(
                LayerId.ORGANIZER,
                "Organizer & Recycle Bin",
                "Copy-verify-delete moves, SHA-256 duplicates, 30-day recycle bin",
                "Free: $freeMb MB / $totalMb MB · Bin items: ${organizerEngine.listRecycleBin().size}",
                listOf("Scoped storage restricts direct scans to app storage and user-picked folders."),
                primary = "Prune Expired",
            ),
            card(
                LayerId.NOTIFICATIONS,
                "Notifications & Scam Shield",
                "Empty default allowlist, OTP redaction, fenced standing reply rules",
                "Allowed apps: ${notificationHub.getAllowedPackages().size} · Rules: ${notificationHub.listRules().size}",
                listOf("Scam warnings: ${notificationHub.scamMetrics().first} (false: ${notificationHub.scamMetrics().second})"),
            ),
            card(
                LayerId.SCREEN_CONTROL,
                "Guarded Screen Control",
                "Hard blocklist (banking/passwords), OTP stop, 12-step budget",
                "Allowed apps: ${screenGuard.allowedList().size} · Stopped: ${screenGuard.emergencyStopped}",
                listOf("Banking, payment, authenticator, and Settings apps are permanently blocked."),
                danger = "Emergency Stop",
            ),
            card(
                LayerId.LEDGER,
                "Life Ledger & Promises",
                "On-phone verified totals and owner-confirmed promise keeper",
                ledgerEngine.expenseSummaryBn(),
                listOf("Pending promises: ${ledgerEngine.pendingPromiseList().size} · Confirmed: ${ledgerEngine.confirmedPromises().size}"),
                danger = "Delete All",
            ),
            card(
                LayerId.HEALTH,
                "Offline Health",
                "Step/cadence classification; distance and sleep labeled estimates",
                "Hardware step sensors active only when enabled.",
                listOf("No vendor health app dependency. No medical claims."),
            ),
            card(
                LayerId.LOCATION,
                "Private Places",
                "Separate switch (default OFF), private-place zero-recording",
                "Enabled: ${ledgerEngine.isLocationEnabled()} · Visits stored: ${ledgerEngine.storedVisitCount()}",
                listOf("Raw coordinates never leave this phone."),
                primary = "Pause",
                danger = "Delete All",
            ),
            card(
                LayerId.MEMORY,
                "Context & Memory",
                "Short-term slots, OTP refusal, verified forget",
                "Saved items: ${memoryManager.listMemory().size}",
                listOf("Memory never widens a tool safety fence."),
            ),
            card(
                LayerId.PROACTIVE,
                "Routines & Travel Alerts",
                "Learned proposals after >= 7 days, max 1/week",
                "Data span: ${proactiveEngine.dataSpanDays()} days · Proposals: ${proactiveEngine.proposals().size}",
                listOf("Offline travel alerts use historical average ('usually'), never live traffic."),
            ),
            card(
                LayerId.PHONE_DOCTOR,
                "Phone Doctor",
                "Rule-based diagnostics with Android 10 honest limits",
                doctorReport.jarvisCostLine,
                doctorReport.honestLimits,
                primary = "Run Check",
            ),
            card(
                LayerId.PAPER_READER,
                "Paper Reader (OCR)",
                "No OCR dependency installed in Mega Packet 3",
                paperEngine.statusLine(),
                listOf(paperEngine.languageStatusLine(), "Supplied/shared text summarization remains available offline."),
                primary = "Test Image Read",
            ),
            card(
                LayerId.COMPANION_CHECKIN,
                "Companion Check-ins",
                "Offline local-LLM phrasing only; zero templates or online calls",
                "Nudges sent today: ${companionBehavior.weeklyNudgeCount()} · LLM calls: ${companionBehavior.llmInvocations}",
                listOf("Annoyance gate runs before invoking any model."),
            ),
            card(
                LayerId.EMERGENCY_THEFT,
                "Emergency & Theft Guard",
                "Masked backup contact, test-first arming, multi-signal scoring",
                "Backup: ${emergencyEngine.maskedBackupDisplay()} · Armed: ${emergencyEngine.isRealContactArmed()}",
                listOf(EmergencySafetyEngine.LIMITS_NOTE, "Offline queue: ${emergencyEngine.pendingOfflineCount()}"),
            ),
            card(
                LayerId.EMERGENCY_DANGER,
                "Danger Detection",
                "Locked until 10-session phone jogging test passes",
                emergencyEngine.dangerGateStatus().second ?: "Jogging test passed",
                listOf("Single signal never contacts outside."),
            ),
            card(
                LayerId.REMOTE_CONTROL,
                "Remote Control",
                "Requires 2FA authenticated backend",
                remoteGate.availability().second ?: "Available",
                listOf("Default OFF. Allowlist-only with nonce, expiry, replay guard, and kill switch."),
                danger = "Kill Switch",
            ),
        )
    }

    override fun runAction(layerId: LayerId, actionSlot: String) {
        when (layerId to actionSlot) {
            LayerId.PRAYER to "primary" -> {
                prayerManager.startFocus("Study Focus", 25)
                _feedback.value = "Focus lock started for 25 minutes (Settings & emergency stay unblocked)."
            }
            LayerId.PRAYER to "secondary" -> {
                prayerManager.endFocus("manual_console")
                _feedback.value = "Focus lock released."
            }
            LayerId.ORGANIZER to "primary" -> {
                val pruned = organizerEngine.pruneExpired()
                _feedback.value = "Pruned $pruned expired recycle bin items."
            }
            LayerId.SCREEN_CONTROL to "danger" -> {
                screenGuard.triggerEmergencyStop("console_red_tap")
                _feedback.value = "Screen control emergency stop engaged."
            }
            LayerId.LEDGER to "danger" -> {
                val removed = ledgerEngine.deleteAllLedger(confirmedTap = true)
                _feedback.value = "Deleted $removed ledger items after RED tap confirmation."
            }
            LayerId.LOCATION to "primary" -> {
                ledgerEngine.pauseLocation()
                _feedback.value = "Location history paused."
            }
            LayerId.LOCATION to "danger" -> {
                val removed = ledgerEngine.deleteAllLocation(confirmedTap = true)
                _feedback.value = "Deleted $removed location visits after RED tap confirmation."
            }
            LayerId.PHONE_DOCTOR to "primary" -> {
                _feedback.value = "Phone Doctor check refreshed with current storage and process stats."
            }
            LayerId.PAPER_READER to "primary" -> {
                val res = paperEngine.read(PaperIntakeItem("probe", isImage = true))
                _feedback.value = "Result: $res"
            }
            LayerId.REMOTE_CONTROL to "danger" -> {
                remoteGate.engageKillSwitch()
                _feedback.value = "Remote control kill switch engaged."
            }
        }
        auditLog.record(
            AuditEntry(
                id = "con-${System.currentTimeMillis()}-${layerId.name}",
                timeEpochMs = System.currentTimeMillis(),
                kind = AuditKind.TOOL_ACTION,
                source = "console:${layerId.name}",
                summaryCode = actionSlot.uppercase(),
                outcome = "OK",
            ),
        )
        refresh()
    }

    override fun dismissFeedback() {
        _feedback.value = null
    }
}

private class AppJarvisHubHost(
    private val appContext: Context,
    private val layerGate: SharedPrefsLayerGate,
    private val prayerManager: PrayerRoutineManager,
    private val organizerEngine: FileOrganizerEngine,
    private val notificationHub: NotificationHub,
    private val screenGuard: ScreenControlGuard,
    private val ledgerEngine: LedgerHealthLocationEngine,
    private val memoryManager: MemoryManager,
    private val proactiveEngine: ProactiveEngine,
    private val phoneDoctor: PhoneDoctor,
    private val paperEngine: PaperReaderEngine,
    private val companionBehavior: CompanionBehavior,
    private val emergencyEngine: EmergencySafetyEngine,
    private val remoteGate: RemoteControlGate,
    private val vaultStore: VaultStore,
    private val deviceProfiler: DeviceProfiler,
    private val auditLog: PersistentAuditLog,
    private val orbController: OrbOverlayController,
    private val phase1Host: JarvisPhase1Host,
    private val onlineBrainHost: OnlineBrainHost,
    private val permissionWizardHost: PermissionWizardHost,
    private val focusBlockedSet: MutableSet<String>,
) : JarvisHubHost {

    private val prefs = appContext.getSharedPreferences("jarvis_companion_prefs", Context.MODE_PRIVATE)
    private val db = com.hadi.jarvis.companion.vault.JarvisDatabase(appContext)

    private fun persistStandingRules() {
        val encoded = notificationHub.listRules().joinToString("\n") { r ->
            listOf(r.id, r.packageName, r.senderAllowlist.joinToString(","), r.replyTemplateBn)
                .joinToString("\t")
        }
        prefs.edit().putString("standing_rules_v1", encoded).apply()
    }

    private fun persistMemory() {
        val encoded = memoryManager.listMemory().joinToString("\n") { item ->
            listOf(item.id, item.key, item.value).joinToString("\t")
        }
        prefs.edit().putString("memory_items_v1", encoded).apply()
    }

    private fun persistQaza() {
        val editor = prefs.edit()
        prayerManager.qazaSnapshot().forEach { (name, count) ->
            editor.putInt("qaza_${name.name}", count)
        }
        editor.apply()
    }

    private fun persistEmergency() {
        prefs.edit()
            .putString("emergency_backup_number", emergencyEngine.backupContactOrNull()?.dialNumber())
            .putBoolean("emergency_test_passed", emergencyEngine.testPassedFlag())
            .putBoolean("emergency_person_informed", emergencyEngine.personInformedFlag())
            .putBoolean("emergency_armed", emergencyEngine.isRealContactArmed())
            .apply()
    }

    private fun persistScreen() {
        prefs.edit()
            .putStringSet("screen_allowed_packages", screenGuard.allowedList())
            .putBoolean("screen_emergency_stopped", screenGuard.emergencyStopped)
            .apply()
    }

    private fun persistFocus() {
        prefs.edit()
            .putStringSet("focus_blocked_packages", focusBlockedSet.toSet())
            .putString("focus_history_v1", focusHistory.take(20).joinToString("\n"))
            .apply()
    }

    private val museContract = MuseOversightContract()
    private val reminders = mutableListOf<OrganizerItemUi>()
    private val notes = mutableListOf<OrganizerItemUi>()
    private val ledgerEntries = mutableListOf<LedgerEntryUi>()
    private val focusHistory = mutableListOf<String>()
    private val consoleHistory = mutableListOf<ConsoleMessageUi>()
    private val recentNotifications = mutableListOf<String>()
    private val savedSkills = mutableListOf<String>()
    private val prayerOffsets = mutableMapOf<String, Int>()
    private var lastSummary: String? = null
    private var extractedFacts: List<String> = emptyList()
    private var lastActionSummary: String? = null
    private var recordingSkill = false
    private var totalFocusSeconds = 1500
    private var toastMessage: String? = null

    private val _state = MutableStateFlow(JarvisHubState())
    override val state: StateFlow<JarvisHubState> = _state.asStateFlow()

    @Volatile
    private var awaitingConsoleReply: Boolean = false

    init {
        loadPersistedState()
        refresh()
        // Console replies come back here when the controller answers
        // (audit P0: dispatched commands never returned to the console).
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            var lastCaption = phase1Host.caption.value
            phase1Host.caption.collect { caption ->
                if (awaitingConsoleReply && caption.isNotBlank() && caption != lastCaption) {
                    awaitingConsoleReply = false
                    val stamp = LocalTime.now()
                        .format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
                    val msg = ConsoleMessageUi(
                        id = "j-${System.nanoTime()}",
                        sender = ConsoleSender.JARVIS,
                        text = caption,
                        timestampLabel = stamp,
                        routerBadge = RouterBadge.LOCAL_LLM,
                        receiptSummary = "Reply from controller",
                        receiptVerified = false,
                    )
                    synchronized(consoleHistory) { consoleHistory.add(msg) }
                    runCatching {
                        db.addConsoleMessage(
                            com.hadi.jarvis.companion.vault.PersistedConsoleMessage(
                                id = msg.id,
                                sender = msg.sender.name,
                                text = msg.text,
                                timestampLabel = stamp,
                                routerBadge = msg.routerBadge?.name,
                                receiptSummary = msg.receiptSummary,
                                receiptVerified = false,
                                createdEpochMs = System.currentTimeMillis(),
                            ),
                        )
                    }
                    refresh()
                }
                lastCaption = caption
            }
        }
    }

    private fun loadPersistedState() {
        runCatching {
            // Prayer offsets
            PrayerName.entries.forEach { name ->
                val stored = prefs.getInt("prayer_offset_${name.name}", 0)
                if (stored != 0) prayerOffsets[name.name] = stored
            }
            // Reminders
            reminders.clear()
            db.listRecords("reminder").forEach { rec ->
                reminders.add(
                    OrganizerItemUi(
                        id = rec.id,
                        kind = "Reminder",
                        text = rec.title,
                        meta = rec.dueEpochMs?.let {
                            java.text.SimpleDateFormat("HH:mm", Locale.US).format(java.util.Date(it))
                        } ?: "Saved",
                    ),
                )
            }
            // Notes
            notes.clear()
            db.listRecords("note").forEach { rec ->
                notes.add(
                    OrganizerItemUi(
                        id = rec.id,
                        kind = "Note",
                        text = rec.title,
                        meta = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date(rec.createdEpochMs)),
                    ),
                )
            }
            // Ledger
            ledgerEntries.clear()
            db.listRecords("ledger").forEach { rec ->
                ledgerEntries.add(
                    LedgerEntryUi(
                        id = rec.id,
                        title = rec.title,
                        amountText = rec.amount?.let { "৳${it.toInt()}" } ?: rec.body.ifBlank { "EXPENSE" },
                        meta = rec.body.ifBlank { "EXPENSE" },
                    ),
                )
            }
            // Screen routines
            savedSkills.clear()
            db.listScreenRoutines().forEach { rt ->
                savedSkills.add("${rt.name} (${rt.packageName})")
            }
            // Console history
            consoleHistory.clear()
            db.listConsoleMessages(60).reversed().forEach { msg ->
                val sender = runCatching { ConsoleSender.valueOf(msg.sender) }.getOrDefault(ConsoleSender.JARVIS)
                val badge = msg.routerBadge?.let { runCatching { RouterBadge.valueOf(it) }.getOrNull() }
                consoleHistory.add(
                    ConsoleMessageUi(
                        id = msg.id,
                        sender = sender,
                        text = msg.text,
                        timestampLabel = msg.timestampLabel.ifBlank {
                            java.text.SimpleDateFormat("HH:mm", Locale.US).format(java.util.Date(msg.createdEpochMs))
                        },
                        routerBadge = badge,
                        receiptSummary = msg.receiptSummary,
                        receiptVerified = msg.receiptVerified,
                    ),
                )
            }
            // --- Persistence restore (audit P0): state that used to vanish
            // on process death.
            notificationHub.setAllowedPackages(
                prefs.getStringSet("notif_allowed_packages", emptySet()) ?: emptySet(),
            )
            prefs.getString("standing_rules_v1", null)?.lineSequence()
                ?.filter { it.isNotBlank() }?.forEach { line ->
                    val parts = line.split("\t")
                    if (parts.size >= 4) {
                        notificationHub.addOrUpdateRule(
                            StandingReplyRule(
                                id = parts[0],
                                packageName = parts[1],
                                senderAllowlist = parts[2].split(",")
                                    .map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
                                replyTemplateBn = parts.drop(3).joinToString("\t"),
                                maxPerHour = 3,
                                enabled = true,
                            ),
                        )
                    }
                }
            screenGuard.restoreAllowed(
                prefs.getStringSet("screen_allowed_packages", emptySet()) ?: emptySet(),
                prefs.getBoolean("screen_emergency_stopped", false),
            )
            memoryManager.restoreMemory(
                (prefs.getString("memory_items_v1", null)?.lineSequence()
                    ?.filter { it.isNotBlank() }?.mapNotNull { line ->
                        val parts = line.split("\t")
                        if (parts.size >= 3) {
                            com.hadi.jarvis.companion.context.LongTermMemoryItem(
                                id = parts[0],
                                key = parts[1],
                                value = parts.drop(2).joinToString("\t"),
                                createdEpochMs = System.currentTimeMillis(),
                                expiresEpochMs = null,
                            )
                        } else {
                            null
                        }
                    }?.toList()) ?: emptyList(),
            )
            prayerManager.restoreQaza(
                PrayerName.entries.associateWith { prefs.getInt("qaza_${it.name}", 0) },
            )
            prefs.getString("routines_v1", null)?.lineSequence()
                ?.filter { it.isNotBlank() }?.forEach { line ->
                    val parts = line.split("\t")
                    if (parts.size >= 2) {
                        prayerManager.registerRoutine(
                            RoutineRule(
                                id = parts[0],
                                name = parts[1],
                                triggerLabel = "Manual / Scheduled",
                                steps = listOf("reminder" to FenceLevel.SAFE),
                            ),
                        )
                    }
                }
            focusBlockedSet.addAll(prefs.getStringSet("focus_blocked_packages", emptySet()) ?: emptySet())
            focusHistory.addAll(
                prefs.getString("focus_history_v1", null)?.lines()?.filter { it.isNotBlank() }
                    ?: emptyList(),
            )
            val backupNumber = prefs.getString("emergency_backup_number", null)
            emergencyEngine.restoreContact(
                contact = backupNumber?.let {
                    BackupContact(id = "primary_backup", label = "Backup", fullNumber = it)
                },
                testPassed = prefs.getBoolean("emergency_test_passed", false),
                personInformed = prefs.getBoolean("emergency_person_informed", false),
                armed = prefs.getBoolean("emergency_armed", false),
            )
            ledgerEngine.restoreEntries(
                db.listRecords("ledger").map { rec ->
                    LedgerItem(
                        id = rec.id,
                        category = runCatching { LedgerCategory.valueOf(rec.body) }
                            .getOrDefault(LedgerCategory.EXPENSE),
                        summary = rec.title,
                        amountBdt = rec.amount,
                        createdEpochMs = rec.createdEpochMs,
                        confirmed = rec.done,
                    )
                },
            )
            // Ensure prayer alarms reflect current persisted config
            if (layerGate.state(LayerId.PRAYER).enabled) {
                com.hadi.jarvis.companion.prayer.AlarmScheduler.savePrayerConfig(
                    context = appContext,
                    enabled = true,
                    locationLabel = prefs.getString("prayer_location_label", "Dhaka, BD") ?: "Dhaka, BD",
                    cityId = prefs.getString("prayer_city_id", "dhaka") ?: "dhaka",
                    latitude = prefs.getFloat("prayer_lat", 23.8103f).toDouble(),
                    longitude = prefs.getFloat("prayer_lon", 90.4125f).toDouble(),
                    timezoneOffsetHours = prefs.getFloat("prayer_tz", 6.0f).toDouble(),
                    method = com.hadi.jarvis.companion.prayer.CalculationMethod.KARACHI,
                    asrJuristic = com.hadi.jarvis.companion.prayer.AsrJuristic.HANAFI,
                    offsets = PrayerName.entries.associateWith { prayerOffsets[it.name] ?: 0 },
                )
                com.hadi.jarvis.companion.prayer.AlarmScheduler.scheduleDailyPrayers(appContext)
            }
        }
    }

    override fun refresh() {
        val nowDate = LocalDate.now()
        val nowTime = LocalTime.now()
        val dayPrayers = PrayerTimeCalculator.calculateDay(
            date = nowDate,
            latitude = prefs.getFloat("prayer_lat", 23.8103f).toDouble(),
            longitude = prefs.getFloat("prayer_lon", 90.4125f).toDouble(),
            timezoneOffsetHours = prefs.getFloat("prayer_tz", 6.0f).toDouble(),
        )
        val (nextPrayerName, rawNextTime) = PrayerTimeCalculator.nextPrayer(dayPrayers, nowTime)
        val nextOffset = prayerOffsets[nextPrayerName.name] ?: 0
        val adjustedNextTime = rawNextTime.plusMinutes(nextOffset.toLong())
        val minsUntil = Duration.between(nowTime, adjustedNextTime).let { d ->
            if (d.isNegative) d.plusHours(24).toMinutes() else d.toMinutes()
        }
        val countdown = if (minsUntil >= 60) "${minsUntil / 60}h ${minsUntil % 60}m" else "${minsUntil}m"
        val hijriLabel = "${dayPrayers.hijriDate.day} ${dayPrayers.hijriDate.monthName} ${dayPrayers.hijriDate.year} (approx.)"
        val dateLabel = nowDate.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.US))
        val hour = nowTime.hour
        val greeting = when {
            hour < 5 -> "Peaceful night"
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            hour < 21 -> "Good evening"
            else -> "Good night"
        }

        val batteryIntent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val bLevel = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val bScale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (bLevel >= 0 && bScale > 0) (bLevel * 100) / bScale else -1
        val batteryTempRaw = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val batteryTempC = if (batteryTempRaw > 0) batteryTempRaw / 10f else -1f

        val wakeEnabled = prefs.getBoolean("wake_listening_enabled", false)
        val kwsThreshold = prefs.getFloat("kws_threshold", 0.45f)
        val ttsSpeed = prefs.getFloat("tts_speed", 1.0f)
        val ttsPitch = prefs.getFloat("tts_pitch", 1.0f)
        val pttOnly = prefs.getBoolean("ptt_only", false)
        val captionsEnabled = prefs.getBoolean("captions_enabled", true)
        val falseWakeReports = prefs.getInt("false_wake_reports", 0)
        val protectedWindow = prefs.getBoolean("prayer_protected_window", false)
        val nudgesEnabled = prefs.getBoolean("companion_nudges_enabled", true)
        val quietStart = prefs.getInt("quiet_start_hour", 22)
        val quietEnd = prefs.getInt("quiet_end_hour", 6)
        val annoyance = prefs.getFloat("annoyance_sensitivity", 0.65f)
        val theftSensitivity = prefs.getFloat("theft_sensitivity", 0.7f)
        val travelAlerts = prefs.getBoolean("travel_alerts_enabled", false)
        val routerPolicy = prefs.getString("router_policy", "Privacy-first") ?: "Privacy-first"
        val accentIntensity = prefs.getFloat("accent_intensity", 1.0f)
        val glassOpacity = prefs.getFloat("glass_opacity", 0.58f)
        val motionEnabled = prefs.getBoolean("motion_enabled", true)
        val lastBackup = prefs.getString("last_backup_summary", "No backup exported yet") ?: "No backup exported yet"
        val wizardDismissed = prefs.getBoolean("wizard_banner_dismissed", false)

        val onlineUi = onlineBrainHost.uiState.value
        val activeBrain = if (onlineUi.masterEnabled && onlineUi.providers.any { it.hasKey }) {
            "Online failover on · local model in Models"
        } else {
            "L0 rules only — load a model in Models"
        }
        val wakeRunning = WakeListeningService.isRunning

        val wizardSteps = permissionWizardHost.steps.value
        val missingPerms = wizardSteps.count { !it.isGranted && !it.optional && !it.isManualCheck && it.statusLabel != "NOT NEEDED" }

        val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        val qazaMap = prayerManager.qazaSnapshot()
        val slots = PrayerName.entries.mapNotNull { name ->
            val baseTime = dayPrayers.times[name] ?: return@mapNotNull null
            val off = prayerOffsets[name.name] ?: 0
            PrayerSlotUi(
                name = name.name.lowercase(Locale.US).replaceFirstChar { it.uppercaseChar() },
                timeText = baseTime.plusMinutes(off.toLong()).format(timeFmt),
                offsetMinutes = off,
                isNext = name == nextPrayerName,
                markedQaza = (qazaMap[name] ?: 0) > 0,
            )
        }
        val canExact = Build.VERSION.SDK_INT < 31 ||
            ((appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.canScheduleExactAlarms() == true)

        val focusNow = prayerManager.currentFocusState()
        val focusRemainingSec = if (focusNow.active) {
            ((focusNow.expiresEpochMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L).toInt()
        } else 0

        val freeMb = appContext.filesDir.freeSpace / (1024L * 1024L)
        val totalMb = appContext.filesDir.totalSpace / (1024L * 1024L)
        val binItems = organizerEngine.listRecycleBin()
        val binLabels = binItems.map { "${it.originalPath.substringAfterLast('/')} (${it.sizeBytes / 1024} KB)" }

        val listenerFlat = Settings.Secure.getString(appContext.contentResolver, "enabled_notification_listeners").orEmpty()
        val listenerConnected = com.hadi.jarvis.companion.notify.JarvisNotificationListenerService.isConnected ||
            listenerFlat.split(':').any { token ->
                ComponentName.unflattenFromString(token)?.packageName == appContext.packageName
            }
        val accFlat = Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val accConnected = com.hadi.jarvis.companion.screen.JarvisAccessibilityService.isConnected ||
            accFlat.split(':').any { token ->
                ComponentName.unflattenFromString(token)?.packageName == appContext.packageName
            }
        val dpm = appContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val adminComponent = ComponentName(appContext, JarvisDeviceAdminReceiver::class.java)
        val deviceAdminEnabled = dpm?.isAdminActive(adminComponent) == true

        val scamStats = notificationHub.scamMetrics()
        val standingRules = notificationHub.listRules().map { r ->
            StandingRuleUi(
                id = r.id,
                label = "${r.packageName} · max ${r.maxPerHour}/hr",
                replyTemplate = r.replyTemplateBn,
                active = r.enabled && !r.paused,
            )
        }

        val profile = deviceProfiler.profile()
        val pssMb = android.os.Debug.getPss() / 1024L
        val doctorReport = phoneDoctor.diagnose(
            PhoneDoctorMetrics(
                freeStorageBytes = profile.freeStorageBytes,
                totalStorageBytes = appContext.filesDir.totalSpace,
                jarvisRamMb = pssMb,
                jarvisBatteryPctEstimate = 0.0,
                jarvisDataKb = 0L,
                duplicateBytes = 0L,
                unusedAppCount = 0,
                sensitivePermissionApps = 0,
                backgroundKillCount = 0,
            ),
        )
        val micGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        val powerSave = (appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
        val animOff = Settings.Global.getFloat(appContext.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val memList = memoryManager.listMemory().map { "${it.key}: ${it.value}" }
        val routineNames = prayerManager.listRoutines().map { "${it.name} (${it.triggerLabel})" }
        val dangerGate = emergencyEngine.dangerGateStatus()
        val remoteAvail = remoteGate.availability()
        val overlayActive = orbController.state.value.overlayVisible
        val auditRecent = auditLog.recent(15).map { "${it.source} · ${it.summaryCode} (${it.outcome})" }

        val enabledMap = mapOf(
            FeatureId.PRAYER to layerGate.state(LayerId.PRAYER).enabled,
            FeatureId.FOCUS to focusNow.active,
            FeatureId.ORGANIZER to layerGate.state(LayerId.ORGANIZER).enabled,
            FeatureId.NOTIFICATIONS to layerGate.state(LayerId.NOTIFICATIONS).enabled,
            FeatureId.SCREEN_CONTROL to layerGate.state(LayerId.SCREEN_CONTROL).enabled,
            FeatureId.LEDGER to layerGate.state(LayerId.LEDGER).enabled,
            FeatureId.COMPANION to (layerGate.state(LayerId.COMPANION_CHECKIN).enabled && nudgesEnabled),
            FeatureId.EMERGENCY to emergencyEngine.isRealContactArmed(),
            FeatureId.DOCTOR to layerGate.state(LayerId.PHONE_DOCTOR).enabled,
            FeatureId.PAPER to layerGate.state(LayerId.PAPER_READER).enabled,
            FeatureId.VOICE to wakeEnabled,
            FeatureId.BRAINS to true,
        )
        val statusMap = mapOf(
            FeatureId.PRAYER to "Next ${nextPrayerName.name.lowercase(Locale.US).replaceFirstChar { it.uppercaseChar() }} · $countdown",
            FeatureId.FOCUS to if (focusNow.active) "Active · ${focusRemainingSec / 60}m left" else "Idle · ${focusBlockedSet.size} apps",
            FeatureId.ORGANIZER to "${reminders.size} reminders · ${binItems.size} bin",
            FeatureId.NOTIFICATIONS to if (listenerConnected) "${notificationHub.getAllowedPackages().size} allowed" else "Permission off",
            FeatureId.SCREEN_CONTROL to if (screenGuard.emergencyStopped) "STOPPED" else if (accConnected) "Ready" else "Service off",
            FeatureId.LEDGER to ledgerEngine.expenseSummaryBn(),
            FeatureId.COMPANION to "${memList.size} memories · ${if (nudgesEnabled) "On" else "Muted"}",
            FeatureId.EMERGENCY to if (emergencyEngine.isRealContactArmed()) "Armed" else "Disarmed",
            FeatureId.DOCTOR to "${freeMb / 1024} GB free · $pssMb MB RAM",
            FeatureId.PAPER to "OCR not installed",
            FeatureId.VOICE to when {
                wakeEnabled && wakeRunning -> "Wake listening"
                wakeEnabled -> "Wake on · not running (mic/model?)"
                else -> "Tap to talk"
            },
            FeatureId.BRAINS to activeBrain,
        )

        val todayItems = buildList {
            add("Next prayer: ${nextPrayerName.name.lowercase(Locale.US).replaceFirstChar { it.uppercaseChar() }} at ${adjustedNextTime.format(timeFmt)}")
            if (focusNow.active) add("Focus lock: ${focusNow.label} (${focusRemainingSec / 60}m remaining)")
            reminders.take(3).forEach { add("Reminder: ${it.text}") }
            if (reminders.isEmpty() && !focusNow.active) add("No pending reminders today. Add one in Organizer.")
        }

        _state.value = JarvisHubState(
            home = HomeDashboardUi(
                greeting = greeting,
                gregorianDate = dateLabel,
                hijriDate = hijriLabel,
                nextPrayerLabel = "${nextPrayerName.name.lowercase(Locale.US).replaceFirstChar { it.uppercaseChar() }} ${adjustedNextTime.format(timeFmt)}",
                nextPrayerCountdown = countdown,
                batteryPct = batteryPct,
                batteryTempC = batteryTempC,
                activeBrainLabel = activeBrain,
                wakeStatusLabel = when {
                    wakeEnabled && wakeRunning -> "Wake listening"
                    wakeEnabled -> "Wake on · not running"
                    else -> "Wake off"
                },
                wakeEnabled = wakeEnabled,
                overlayActive = overlayActive,
                pendingRemindersCount = reminders.size,
                todayRoutineItems = todayItems,
                lastActionSummary = lastActionSummary,
                companionNudge = if (nudgesEnabled && !powerSave) "Quiet hours $quietStart:00–$quietEnd:00 · Local privacy active" else null,
                permissionsMissingCount = missingPerms,
                showWizardBanner = !wizardDismissed && missingPerms > 0,
            ),
            featureStatuses = statusMap,
            featureEnabled = enabledMap,
            consoleMessages = consoleHistory.toList(),
            prayer = PrayerUiState(
                enabled = layerGate.state(LayerId.PRAYER).enabled,
                hijriApprox = hijriLabel,
                exactAlarmNote = prayerManager.reminderScheduleNote(canExact),
                slots = slots,
                qazaCount = qazaMap.values.sum(),
                protectedWindowEnabled = protectedWindow,
                routines = routineNames,
            ),
            focus = FocusUiState(
                active = focusNow.active,
                label = focusNow.label.ifBlank { "Deep Focus" },
                remainingSeconds = focusRemainingSec,
                totalSeconds = totalFocusSeconds,
                blockedApps = focusBlockedSet.toList().sorted(),
                sessionHistory = focusHistory.toList(),
            ),
            organizer = OrganizerUiState(
                enabled = layerGate.state(LayerId.ORGANIZER).enabled,
                freeMb = freeMb,
                totalMb = totalMb,
                reminders = reminders.toList(),
                notes = notes.toList(),
                recycleBinCount = binItems.size,
                recycleBinItems = binLabels,
                pendingProposals = emptyList(),
            ),
            notifications = NotificationsUiState(
                enabled = layerGate.state(LayerId.NOTIFICATIONS).enabled,
                listenerConnected = listenerConnected,
                allowedPackages = notificationHub.getAllowedPackages().toList().sorted(),
                scamWarningCount = scamStats.first,
                falseScamCount = scamStats.second,
                standingRules = standingRules,
                recentAlerts = recentNotifications.toList(),
            ),
            screenControl = ScreenControlUiState(
                enabled = layerGate.state(LayerId.SCREEN_CONTROL).enabled,
                accessibilityConnected = accConnected,
                emergencyStopped = screenGuard.emergencyStopped,
                recordingSkill = recordingSkill,
                allowedApps = screenGuard.allowedList().toList().sorted(),
                savedSkills = savedSkills.toList(),
            ),
            ledger = LedgerUiState(
                enabled = layerGate.state(LayerId.LEDGER).enabled,
                totalSummaryBn = ledgerEngine.expenseSummaryBn(),
                expenses = ledgerEntries.toList(),
                pendingPromises = ledgerEngine.pendingPromiseList().map { it.summary },
                confirmedPromises = ledgerEngine.confirmedPromises().map { it.summary },
                locationEnabled = ledgerEngine.isLocationEnabled(),
                storedVisitsCount = ledgerEngine.storedVisitCount(),
            ),
            companion = CompanionUiState(
                enabled = layerGate.state(LayerId.COMPANION_CHECKIN).enabled,
                nudgesEnabled = nudgesEnabled,
                quietStartHour = quietStart,
                quietEndHour = quietEnd,
                annoyanceSensitivity = annoyance,
                weeklyNudgeCount = companionBehavior.weeklyNudgeCount(),
                llmCallsCount = companionBehavior.llmInvocations,
                memoryItems = memList,
                learnedProposals = proactiveEngine.proposals().map { it.toString() },
                dataSpanDays = proactiveEngine.dataSpanDays(),
            ),
            emergency = EmergencyUiState(
                enabled = layerGate.state(LayerId.EMERGENCY_THEFT).enabled,
                armed = emergencyEngine.isRealContactArmed(),
                deviceAdminEnabled = deviceAdminEnabled,
                maskedBackupContact = emergencyEngine.maskedBackupDisplay(),
                offlineQueueCount = emergencyEngine.pendingOfflineCount(),
                dangerLockedReason = dangerGate.second,
                remoteControlAvailable = remoteAvail.first,
                remoteControlStatus = remoteAvail.second ?: "Ready",
                theftSensitivity = theftSensitivity,
            ),
            doctor = DoctorUiState(
                enabled = layerGate.state(LayerId.PHONE_DOCTOR).enabled,
                freeMb = freeMb,
                totalMb = totalMb,
                appRamMb = pssMb,
                batteryPct = batteryPct,
                batteryTempC = batteryTempC,
                jarvisCostLine = doctorReport.jarvisCostLine,
                findings = doctorReport.findings.map { it.toString() },
                honestLimits = doctorReport.honestLimits,
                travelAlertsEnabled = travelAlerts,
            ),
            paper = PaperUiState(
                enabled = layerGate.state(LayerId.PAPER_READER).enabled,
                ocrInstalled = false,
                ocrStatusLine = paperEngine.statusLine(),
                languageLine = paperEngine.languageStatusLine(),
                lastSummary = lastSummary,
                extractedFacts = extractedFacts,
            ),
            voice = VoiceUiState(
                wakeEnabled = wakeEnabled,
                kwsThreshold = kwsThreshold,
                ttsSpeed = ttsSpeed,
                ttsPitch = ttsPitch,
                pushToTalkOnly = pttOnly,
                captionsEnabled = captionsEnabled,
                overlayEnabled = overlayActive,
                falseWakeReports = falseWakeReports,
                micPermissionGranted = micGranted,
            ),
            brains = BrainsUiState(
                routerPolicy = routerPolicy,
                onlineMasterEnabled = onlineUi.masterEnabled,
                providerSummary = onlineUi.providers.map { p ->
                    val status = if (p.hasKey) "Key saved (${p.last4 ?: "••••"})" else "No key"
                    "${p.displayName} · $status · ${p.selectedModelId}"
                },
                museOversightStatus = "Not paired — Muse oversight sync is not connected yet",
                museAuditEntries = auditRecent,
            ),
            settings = SettingsStateUi(
                accentIntensity = accentIntensity,
                glassOpacity = glassOpacity,
                motionEnabled = motionEnabled,
                reducedMotionBySystem = powerSave || animOff,
                routerPolicy = routerPolicy,
                lastBackupSummary = lastBackup,
                dataItemCount = reminders.size + notes.size + ledgerEntries.size + memList.size,
                deviceSummary = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            ),
            toastMessage = toastMessage,
        )
    }

    override fun dismissToast() {
        toastMessage = null
        refresh()
    }

    override fun setFeatureEnabled(id: FeatureId, enabled: Boolean) {
        when (id) {
            FeatureId.FOCUS -> if (enabled) startFocus("Deep Focus", 25) else stopFocus()
            FeatureId.VOICE -> setWakeEnabled(enabled)
            FeatureId.EMERGENCY -> setAntiTheftArmed(enabled)
            FeatureId.PRAYER -> {
                layerGate.setEnabled(LayerId.PRAYER, enabled)
                com.hadi.jarvis.companion.prayer.AlarmScheduler.savePrayerConfig(
                    context = appContext,
                    enabled = enabled,
                    locationLabel = prefs.getString("prayer_location_label", "Dhaka, BD") ?: "Dhaka, BD",
                    cityId = prefs.getString("prayer_city_id", "dhaka") ?: "dhaka",
                    latitude = prefs.getFloat("prayer_lat", 23.8103f).toDouble(),
                    longitude = prefs.getFloat("prayer_lon", 90.4125f).toDouble(),
                    timezoneOffsetHours = prefs.getFloat("prayer_tz", 6.0f).toDouble(),
                    method = com.hadi.jarvis.companion.prayer.CalculationMethod.KARACHI,
                    asrJuristic = com.hadi.jarvis.companion.prayer.AsrJuristic.HANAFI,
                    offsets = PrayerName.entries.associateWith { prayerOffsets[it.name] ?: 0 },
                )
                val sched = com.hadi.jarvis.companion.prayer.AlarmScheduler
                    .scheduleDailyPrayers(appContext)
                toastMessage = if (enabled) {
                    "Prayer alarms on · ${sched.lastScheduledSummary}"
                } else {
                    "Prayer alarms off"
                }
            }
            else -> {
                id.layerId?.let { layerGate.setEnabled(it, enabled) }
                toastMessage = if (enabled) "${id.name} enabled" else "${id.name} paused"
            }
        }
        refresh()
    }

    override fun sendConsoleCommand(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val nowMs = System.currentTimeMillis()
        val stamp = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
        val userMsg = ConsoleMessageUi(
            id = "u-${System.nanoTime()}",
            sender = ConsoleSender.USER,
            text = clean,
            timestampLabel = stamp,
        )
        consoleHistory.add(userMsg)
        runCatching {
            db.addConsoleMessage(
                com.hadi.jarvis.companion.vault.PersistedConsoleMessage(
                    id = userMsg.id,
                    sender = userMsg.sender.name,
                    text = userMsg.text,
                    timestampLabel = stamp,
                    routerBadge = null,
                    receiptSummary = null,
                    receiptVerified = false,
                    createdEpochMs = nowMs,
                ),
            )
        }
        val lower = clean.lowercase(Locale.US)
        val (replyText, badge, receiptSummary, verified) = when {
            lower.contains("prayer") || lower.contains("নামাজ") -> {
                val p = _state.value.home
                ConsoleReply(
                    "পরবর্তী নামাজ ${p.nextPrayerLabel} (${p.nextPrayerCountdown} বাকি) · ${p.hijriDate}",
                    RouterBadge.L0,
                    "L0 offline prayer calculation",
                    false,
                )
            }
            lower.contains("focus") -> {
                startFocus("Console Focus", 25)
                ConsoleReply(
                    "২৫ মিনিটের Focus mode চালু করা হয়েছে। Settings ও জরুরি কল সবসময় খোলা থাকবে।",
                    RouterBadge.L0,
                    "Focus alarm scheduled locally",
                    true,
                )
            }
            lower.contains("emergency stop") || lower.contains("থাম") -> {
                triggerScreenEmergencyStop()
                ConsoleReply(
                    "Screen control জরুরিভাবে থামানো হয়েছে।",
                    RouterBadge.L0,
                    "Emergency stop engaged",
                    true,
                )
            }
            lower.contains("খরচ") || lower.contains("expense") || lower.contains("ledger") -> {
                ConsoleReply(
                    "আজকের মোট খরচ: ${ledgerEngine.expenseSummaryBn()}",
                    RouterBadge.L0,
                    "Local ledger read",
                    false,
                )
            }
            lower.contains("health") || lower.contains("doctor") -> {
                ConsoleReply(
                    "ফোনের ফ্রি স্টোরেজ: ${appContext.filesDir.freeSpace / (1024L * 1024L)} MB · RAM: ${android.os.Debug.getPss() / 1024L} MB।",
                    RouterBadge.L0,
                    "Device stats read",
                    false,
                )
            }
            lower.contains("reminder") -> {
                val body = if (reminders.isEmpty()) "কোনো পেন্ডিং রিমাইন্ডার নেই।" else reminders.joinToString("\n") { "• ${it.text}" }
                ConsoleReply(
                    body,
                    RouterBadge.L0,
                    "Local reminders read (${reminders.size})",
                    true,
                )
            }
            else -> {
                awaitingConsoleReply = true
                phase1Host.onTypedCommand(clean)
                val targetBadge = if (onlineBrainHost.uiState.value.masterEnabled) RouterBadge.ONLINE else RouterBadge.LOCAL_LLM
                ConsoleReply(
                    "কমান্ড লোকাল কন্ট্রোলারে পাঠানো হয়েছে: \"$clean\"",
                    targetBadge,
                    "Dispatched · awaiting real tool receipt",
                    false,
                )
            }
        }
        lastActionSummary = replyText.take(72)
        val jarvisMsg = ConsoleMessageUi(
            id = "j-${System.nanoTime()}",
            sender = ConsoleSender.JARVIS,
            text = replyText,
            timestampLabel = stamp,
            routerBadge = badge,
            receiptSummary = receiptSummary,
            receiptVerified = verified,
        )
        consoleHistory.add(jarvisMsg)
        runCatching {
            db.addConsoleMessage(
                com.hadi.jarvis.companion.vault.PersistedConsoleMessage(
                    id = jarvisMsg.id,
                    sender = jarvisMsg.sender.name,
                    text = jarvisMsg.text,
                    timestampLabel = stamp,
                    routerBadge = badge.name,
                    receiptSummary = receiptSummary,
                    receiptVerified = verified,
                    createdEpochMs = System.currentTimeMillis(),
                ),
            )
        }
        refresh()
    }

    private data class ConsoleReply(
        val text: String,
        val badge: RouterBadge,
        val receiptSummary: String,
        val verified: Boolean,
    )

    override fun clearConsoleHistory() {
        consoleHistory.clear()
        runCatching { db.clearConsoleMessages() }
        refresh()
    }

    override fun dismissWizardBanner() {
        prefs.edit().putBoolean("wizard_banner_dismissed", true).apply()
        refresh()
    }

    override fun setOverlayOrbEnabled(enabled: Boolean) {
        if (enabled) {
            val res = orbController.showManualOverlay()
            toastMessage = if (res.isSuccess) "Floating orb active" else "Grant Overlay permission first"
        } else {
            orbController.hideManualOverlayIfOwnedByActivity("hub_toggle")
            toastMessage = "Floating orb hidden"
        }
        refresh()
    }

    override fun adjustPrayerOffset(prayerName: String, deltaMinutes: Int) {
        val key = prayerName.uppercase(Locale.US)
        val updated = ((prayerOffsets[key] ?: 0) + deltaMinutes).coerceIn(-30, 30)
        prayerOffsets[key] = updated
        prefs.edit().putInt("prayer_offset_$key", updated).apply()
        com.hadi.jarvis.companion.prayer.AlarmScheduler.savePrayerConfig(
            context = appContext,
            enabled = layerGate.state(LayerId.PRAYER).enabled,
            locationLabel = prefs.getString("prayer_location_label", "Dhaka, BD") ?: "Dhaka, BD",
            cityId = prefs.getString("prayer_city_id", "dhaka") ?: "dhaka",
            latitude = prefs.getFloat("prayer_lat", 23.8103f).toDouble(),
            longitude = prefs.getFloat("prayer_lon", 90.4125f).toDouble(),
            timezoneOffsetHours = prefs.getFloat("prayer_tz", 6.0f).toDouble(),
            method = com.hadi.jarvis.companion.prayer.CalculationMethod.KARACHI,
            asrJuristic = com.hadi.jarvis.companion.prayer.AsrJuristic.HANAFI,
            offsets = PrayerName.entries.associateWith { prayerOffsets[it.name] ?: 0 },
        )
        val sched = com.hadi.jarvis.companion.prayer.AlarmScheduler.scheduleDailyPrayers(appContext)
        toastMessage = "$prayerName offset: $updated min · ${sched.lastScheduledSummary}"
        refresh()
    }

    override fun togglePrayerProtectedWindow(enabled: Boolean) {
        prefs.edit().putBoolean("prayer_protected_window", enabled).apply()
        refresh()
    }

    override fun incrementQaza(prayerName: String) {
        val target = runCatching { PrayerName.valueOf(prayerName.uppercase(Locale.US)) }.getOrNull() ?: return
        prayerManager.logQaza(target, 1)
        persistQaza()
        toastMessage = "Logged qaza for $prayerName"
        refresh()
    }

    override fun addSafeRoutine(title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        val ok = prayerManager.registerRoutine(
            RoutineRule(
                id = "rt-${System.currentTimeMillis()}",
                name = clean,
                triggerLabel = "Manual / Scheduled",
                steps = listOf("reminder" to FenceLevel.SAFE),
            ),
        )
        if (ok) {
            val encoded = prayerManager.listRoutines().joinToString("\n") { "${it.id}\t${it.name}" }
            prefs.edit().putString("routines_v1", encoded).apply()
        }
        toastMessage = if (ok) "Safe routine added" else "Routine rejected by safety fence"
        refresh()
    }

    override fun startFocus(label: String, minutes: Int) {
        val safeMin = minutes.coerceIn(5, 180)
        totalFocusSeconds = safeMin * 60
        prayerManager.startFocus(label, safeMin)
        val endMs = System.currentTimeMillis() + safeMin * 60_000L
        val alarmScheduled = com.hadi.jarvis.companion.prayer.AlarmScheduler.scheduleFocusEndAlarm(appContext, label, endMs)
        focusHistory.add(0, "$label · ${safeMin}m started at ${LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))}")
        persistFocus()
        lastActionSummary = "Focus started ($safeMin min)"
        toastMessage = if (alarmScheduled) "Focus active ($safeMin min · alarm set)" else "Focus active ($safeMin min · alarm unavailable)"
        refresh()
    }

    override fun stopFocus() {
        prayerManager.endFocus("owner_stop")
        com.hadi.jarvis.companion.prayer.AlarmScheduler.cancelFocusEndAlarm(appContext)
        lastActionSummary = "Focus ended"
        toastMessage = "Focus ended"
        refresh()
    }

    override fun addFocusBlockedApp(pkg: String) {
        val clean = pkg.trim()
        if (clean.isEmpty()) return
        focusBlockedSet.add(clean)
        persistFocus()
        toastMessage = "Added $clean to focus block list"
        refresh()
    }

    override fun removeFocusBlockedApp(pkg: String) {
        focusBlockedSet.remove(pkg)
        persistFocus()
        refresh()
    }

    override fun addReminder(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val id = "rem-${System.nanoTime()}"
        val nowMs = System.currentTimeMillis()
        val dueMs = parseReminderDueMs(clean, nowMs)
        runCatching {
            db.upsertRecord(
                "reminder",
                com.hadi.jarvis.companion.vault.PersistedRecord(
                    id = id,
                    title = clean,
                    body = "",
                    meta = "",
                    amount = null,
                    dueEpochMs = dueMs,
                    done = false,
                    createdEpochMs = nowMs,
                ),
            )
        }
        val alarmScheduled = com.hadi.jarvis.companion.prayer.AlarmScheduler.scheduleReminderAlarm(appContext, id, clean, dueMs)
        reminders.add(
            0,
            OrganizerItemUi(
                id = id,
                kind = "Reminder",
                text = clean,
                meta = java.text.SimpleDateFormat("HH:mm", Locale.US).format(java.util.Date(dueMs)) +
                    if (alarmScheduled) " · alarm set" else "",
            ),
        )
        lastActionSummary = "Reminder saved"
        toastMessage = if (alarmScheduled) "Reminder saved & alarm scheduled" else "Reminder saved (alarm unavailable)"
        refresh()
    }

    override fun addNote(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val id = "note-${System.nanoTime()}"
        val nowMs = System.currentTimeMillis()
        runCatching {
            db.upsertRecord(
                "note",
                com.hadi.jarvis.companion.vault.PersistedRecord(
                    id = id,
                    title = clean,
                    body = "",
                    meta = "",
                    amount = null,
                    dueEpochMs = null,
                    done = false,
                    createdEpochMs = nowMs,
                ),
            )
        }
        notes.add(
            0,
            OrganizerItemUi(
                id = id,
                kind = "Note",
                text = clean,
                meta = LocalDate.now().toString(),
            ),
        )
        toastMessage = "Note saved locally"
        refresh()
    }

    override fun deleteReminder(id: String) {
        reminders.removeAll { it.id == id }
        com.hadi.jarvis.companion.prayer.AlarmScheduler.cancelReminderAlarm(appContext, id)
        runCatching { db.deleteRecord(id) }
        refresh()
    }

    override fun pruneRecycleBin() {
        val count = organizerEngine.pruneExpired()
        toastMessage = "Pruned $count expired items"
        refresh()
    }

    override fun runOrganizerScan() {
        val root = appContext.filesDir
        var fileCount = 0
        var totalBytes = 0L
        root.walkTopDown().maxDepth(4).forEach { f ->
            if (f.isFile) {
                fileCount++
                totalBytes += f.length()
            }
        }
        val binCount = organizerEngine.listRecycleBin().size
        toastMessage = "App storage: $fileCount files · ${totalBytes / (1024 * 1024)} MB · recycle bin $binCount items"
        refresh()
    }

    override fun addAllowedNotificationApp(pkg: String) {
        val clean = pkg.trim()
        if (clean.isEmpty()) return
        notificationHub.setAllowedPackages(notificationHub.getAllowedPackages() + clean)
        prefs.edit().putStringSet("notif_allowed_packages", notificationHub.getAllowedPackages()).apply()
        toastMessage = "Allowed $clean notifications"
        refresh()
    }

    override fun removeAllowedNotificationApp(pkg: String) {
        notificationHub.setAllowedPackages(notificationHub.getAllowedPackages() - pkg)
        prefs.edit().putStringSet("notif_allowed_packages", notificationHub.getAllowedPackages()).apply()
        refresh()
    }

    override fun addStandingRule(label: String, template: String) {
        // label encodes "package|sender1,sender2" (sender part optional in
        // the UI field, required for the rule to ever fire).
        val parts = label.split("|", limit = 2)
        val cleanPkg = parts[0].trim()
        val senders = parts.getOrNull(1)?.split(",")
            ?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
        val cleanTpl = template.trim()
        if (cleanPkg.isEmpty() || !cleanPkg.contains(".")) {
            toastMessage = "Enter the app package (e.g. com.whatsapp) — rule not saved"
            refresh()
            return
        }
        if (cleanTpl.isEmpty()) return
        notificationHub.addOrUpdateRule(
            StandingReplyRule(
                id = "sr-${System.currentTimeMillis()}",
                packageName = cleanPkg,
                senderAllowlist = senders,
                replyTemplateBn = cleanTpl,
                maxPerHour = 3,
                enabled = true,
            ),
        )
        notificationHub.setAllowedPackages(notificationHub.getAllowedPackages() + cleanPkg)
        prefs.edit().putStringSet(
            "notif_allowed_packages",
            notificationHub.getAllowedPackages(),
        ).apply()
        persistStandingRules()
        toastMessage = if (senders.isEmpty()) {
            "Rule saved, but add allowed sender names or it will never reply"
        } else {
            "Standing reply rule saved for ${senders.size} sender(s)"
        }
        refresh()
    }

    override fun deleteStandingRule(id: String) {
        notificationHub.revokeRule(id)
        persistStandingRules()
        refresh()
    }

    override fun addScreenAllowedApp(pkg: String) {
        val clean = pkg.trim()
        if (clean.isEmpty()) return
        val ok = screenGuard.setPackageAllowed(clean, true)
        if (ok) persistScreen()
        toastMessage = if (ok) "Allowed $clean for guarded routines" else "Blocked by safety fence (financial/system app)"
        refresh()
    }

    override fun toggleSkillRecording() {
        if (!recordingSkill) {
            val started = com.hadi.jarvis.companion.screen.JarvisAccessibilityService.startRecording()
            if (!started) {
                recordingSkill = false
                toastMessage = "Enable Accessibility Service in Permissions first"
            } else {
                recordingSkill = true
                toastMessage = "Recording real taps (stops automatically on banking/OTP/Settings apps)"
            }
        } else {
            recordingSkill = false
            val steps = com.hadi.jarvis.companion.screen.JarvisAccessibilityService.stopRecording()
            if (steps.isEmpty()) {
                toastMessage = "No steps recorded — nothing saved"
            } else {
                val pkg = steps.first().packageName
                val name = "Routine ${savedSkills.size + 1} (${steps.size} steps)"
                val jsonSteps = com.hadi.jarvis.companion.core.SimpleJson.stringify(
                    steps.map { s -> mapOf("pkg" to s.packageName, "action" to s.action, "label" to s.targetLabel) },
                )
                runCatching {
                    db.upsertScreenRoutine(
                        com.hadi.jarvis.companion.vault.PersistedScreenRoutine(
                            id = "rt-${System.nanoTime()}",
                            name = name,
                            packageName = pkg,
                            stepsJson = jsonSteps,
                            createdEpochMs = System.currentTimeMillis(),
                        ),
                    )
                }
                savedSkills.add(0, "$name ($pkg)")
                toastMessage = "Saved $name"
            }
        }
        refresh()
    }

    override fun triggerScreenEmergencyStop() {
        screenGuard.triggerEmergencyStop("owner_ui_stop")
        persistScreen()
        lastActionSummary = "Screen control stopped"
        toastMessage = "Emergency stop engaged"
        refresh()
    }

    override fun resetScreenEmergencyStop() {
        screenGuard.startTask()
        persistScreen()
        toastMessage = "Emergency stop reset"
        refresh()
    }

    override fun addExpenseFromText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val draft = ledgerEngine.parseVoiceEntry(clean)
        val nowMs = System.currentTimeMillis()
        val item = LedgerItem(
            id = "led-${System.nanoTime()}",
            category = draft.category,
            summary = draft.summary.ifBlank { clean },
            amountBdt = draft.amountBdt,
            createdEpochMs = nowMs,
        )
        ledgerEngine.addEntry(item)
        runCatching {
            db.upsertRecord(
                "ledger",
                com.hadi.jarvis.companion.vault.PersistedRecord(
                    id = item.id,
                    title = item.summary,
                    body = item.category.name,
                    meta = "",
                    amount = item.amountBdt,
                    dueEpochMs = null,
                    done = false,
                    createdEpochMs = nowMs,
                ),
            )
        }
        ledgerEntries.add(
            0,
            LedgerEntryUi(
                id = item.id,
                title = item.summary,
                amountText = item.amountBdt?.let { "৳${it.toInt()}" } ?: item.category.name,
                meta = item.category.name,
            ),
        )
        lastActionSummary = "Ledger saved"
        toastMessage = "Saved to ledger"
        refresh()
    }

    override fun confirmPromise(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val id = "pr-${System.nanoTime()}"
        ledgerEngine.addEntry(
            LedgerItem(
                id = id,
                category = LedgerCategory.PROMISE,
                summary = clean,
                createdEpochMs = System.currentTimeMillis(),
            ),
        )
        ledgerEngine.confirmPromise(id, true)
        runCatching {
            db.upsertRecord(
                "ledger",
                com.hadi.jarvis.companion.vault.PersistedRecord(
                    id = id,
                    title = clean,
                    body = LedgerCategory.PROMISE.name,
                    meta = "",
                    amount = null,
                    dueEpochMs = null,
                    done = true,
                    createdEpochMs = System.currentTimeMillis(),
                ),
            )
        }
        toastMessage = "Promise confirmed"
        refresh()
    }

    override fun toggleLocationEnabled(enabled: Boolean) {
        ledgerEngine.setLocationEnabled(enabled)
        toastMessage = if (enabled) "Private Places enabled" else "Location recording paused"
        refresh()
    }

    override fun deleteAllLedgerConfirmed() {
        val n = ledgerEngine.deleteAllLedger(confirmedTap = true)
        db.listRecords("ledger").forEach { runCatching { db.deleteRecord(it.id) } }
        ledgerEntries.clear()
        toastMessage = "Deleted $n ledger records"
        refresh()
    }

    override fun deleteAllLocationConfirmed() {
        val n = ledgerEngine.deleteAllLocation(confirmedTap = true)
        toastMessage = "Deleted $n location visits"
        refresh()
    }

    override fun setCompanionNudges(enabled: Boolean) {
        prefs.edit().putBoolean("companion_nudges_enabled", enabled).apply()
        refresh()
    }

    override fun setQuietHours(startHour: Int, endHour: Int) {
        prefs.edit()
            .putInt("quiet_start_hour", startHour.coerceIn(0, 23))
            .putInt("quiet_end_hour", endHour.coerceIn(0, 23))
            .apply()
        refresh()
    }

    override fun setAnnoyanceSensitivity(value: Float) {
        prefs.edit().putFloat("annoyance_sensitivity", value.coerceIn(0f, 1f)).apply()
        refresh()
    }

    override fun addMemoryItem(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val ok = memoryManager.rememberFact(
            id = "mem-${System.nanoTime()}",
            key = "Note",
            value = clean,
        )
        if (ok) persistMemory()
        toastMessage = if (ok) "Saved to local memory" else "Refused (OTP/secret detected)"
        refresh()
    }

    override fun deleteMemoryItem(text: String) {
        memoryManager.forget(text.substringAfter(": ").ifBlank { text })
        persistMemory()
        toastMessage = "Memory item removed"
        refresh()
    }

    override fun setBackupContact(phone: String) {
        val clean = phone.trim()
        if (clean.length < 7) {
            toastMessage = "Enter a valid phone number"
            refresh()
            return
        }
        emergencyEngine.configureRealContact(
            BackupContact(
                id = "primary_backup",
                label = "Backup",
                fullNumber = clean,
            ),
        )
        persistEmergency()
        toastMessage = "Backup contact saved (masked). Test send + inform the person before arming."
        refresh()
    }

    override fun setAntiTheftArmed(armed: Boolean) {
        emergencyEngine.setTheftDetectionArmed(armed)
        persistEmergency()
        toastMessage = when {
            armed && emergencyEngine.isRealContactArmed() -> "Anti-theft guard armed"
            armed -> "Cannot arm yet: save backup contact, pass a test send, and confirm the person is informed"
            else -> "Anti-theft guard disarmed"
        }
        refresh()
    }

    override fun setTheftSensitivity(value: Float) {
        prefs.edit().putFloat("theft_sensitivity", value.coerceIn(0.2f, 1f)).apply()
        refresh()
    }

    override fun engageRemoteKillSwitch() {
        remoteGate.engageKillSwitch()
        toastMessage = "Remote control kill switch engaged"
        refresh()
    }

    override fun openDeviceAdminPrompt() {
        val admin = ComponentName(appContext, JarvisDeviceAdminReceiver::class.java)
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Allows instant screen lock when anti-theft protection triggers.",
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
            .onFailure { toastMessage = "Could not open Device Admin prompt" }
    }

    override fun runPhoneDoctorCheck() {
        lastActionSummary = "Phone Doctor checked"
        toastMessage = "Diagnostics refreshed"
        refresh()
    }

    override fun setTravelAlertsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("travel_alerts_enabled", enabled).apply()
        refresh()
    }

    override fun summarizeSuppliedText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        when (val res = paperEngine.summarizeSuppliedText(clean)) {
            is PaperReadResult.TextReady -> {
                lastSummary = res.summary
                extractedFacts = res.candidates.map { "${it.kind}: ${it.value}" }
                toastMessage = "Text summarized offline"
            }
            is PaperReadResult.NotInstalled -> {
                lastSummary = res.statusUi
                toastMessage = res.statusUi
            }
        }
        refresh()
    }

    override fun probeOcrEngine() {
        toastMessage = paperEngine.statusLine()
        refresh()
    }

    override fun setWakeEnabled(enabled: Boolean) {
        if (enabled) {
            val micOk = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (!micOk) {
                toastMessage = "Grant Microphone permission before enabling wake"
                refresh()
                return
            }
            if (prefs.getBoolean("ptt_only", false)) {
                toastMessage = "Push-to-talk only is on — turn it off to use wake word"
                refresh()
                return
            }
            prefs.edit().putBoolean("wake_listening_enabled", true).apply()
            runCatching {
                WakeListeningService.start(appContext, prefs.getFloat("kws_threshold", 0.45f))
                toastMessage = "Wake listening starting (needs verified KWS model)"
            }.onFailure {
                prefs.edit().putBoolean("wake_listening_enabled", false).apply()
                toastMessage = "Wake service could not start: ${it.message}"
            }
        } else {
            prefs.edit().putBoolean("wake_listening_enabled", false).apply()
            runCatching { WakeListeningService.stop(appContext) }
            toastMessage = "Wake listening stopped"
        }
        refresh()
    }

    override fun setKwsThreshold(value: Float) {
        val clean = value.coerceIn(0.15f, 0.9f)
        prefs.edit().putFloat("kws_threshold", clean).apply()
        if (prefs.getBoolean("wake_listening_enabled", false)) {
            runCatching { WakeListeningService.start(appContext, clean) }
            toastMessage = "Wake threshold $clean — applies on next wake start"
        }
        refresh()
    }

    override fun setTtsSpeed(value: Float) {
        prefs.edit().putFloat("tts_speed", value.coerceIn(0.6f, 1.6f)).apply()
        refresh()
    }

    override fun setTtsPitch(value: Float) {
        prefs.edit().putFloat("tts_pitch", value.coerceIn(0.6f, 1.4f)).apply()
        toastMessage = "Pitch saved — Piper voice has no pitch control, so it is not applied"
        refresh()
    }

    override fun setPushToTalkOnly(enabled: Boolean) {
        prefs.edit().putBoolean("ptt_only", enabled).apply()
        if (enabled) {
            prefs.edit().putBoolean("wake_listening_enabled", false).apply()
            runCatching { WakeListeningService.stop(appContext) }
            toastMessage = "Push-to-talk only — wake word off"
        }
        refresh()
    }

    override fun setCaptionsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("captions_enabled", enabled).apply()
        refresh()
    }

    override fun reportFalseWake() {
        val next = prefs.getInt("false_wake_reports", 0) + 1
        prefs.edit().putInt("false_wake_reports", next).apply()
        toastMessage = "False wake logged ($next)"
        refresh()
    }

    override fun setRouterPolicy(policy: String) {
        prefs.edit().putString("router_policy", policy).apply()
        toastMessage = "Routing policy: $policy"
        refresh()
    }

    override fun updateAppearance(accentIntensity: Float, glassOpacity: Float, motionEnabled: Boolean) {
        prefs.edit()
            .putFloat("accent_intensity", accentIntensity.coerceIn(0.4f, 1.2f))
            .putFloat("glass_opacity", glassOpacity.coerceIn(0.28f, 0.92f))
            .putBoolean("motion_enabled", motionEnabled)
            .apply()
        refresh()
    }

    override fun exportVaultBackup(passphrase: String) {
        if (passphrase.length < 6) {
            toastMessage = "Use a passphrase of at least 6 characters"
            refresh()
            return
        }
        val jsonSnapshot = runCatching { db.exportSnapshotJson() }.getOrDefault("{}")
        runCatching {
            vaultStore.put(
                com.hadi.jarvis.companion.vault.VaultRecord(
                    id = "db-snapshot",
                    namespace = "backup",
                    createdEpochMs = System.currentTimeMillis(),
                    expiresEpochMs = null,
                    payloadJson = jsonSnapshot,
                ),
            )
        }
        val exported = vaultStore.exportEncrypted(passphrase.toCharArray())
        val stamp = LocalDate.now().toString()
        val msg = if (exported != null) {
            val dir = java.io.File(appContext.filesDir, "backups").apply { mkdirs() }
            val file = java.io.File(dir, "jarvis-backup-$stamp.json.enc")
            val wrote = runCatching { file.writeText(exported); true }.getOrDefault(false)
            if (wrote && file.length() > 0) {
                "Backup saved on $stamp: ${file.absolutePath} (${file.length()} B, encrypted)"
            } else {
                "Backup could not be written to storage"
            }
        } else {
            "Backup export returned empty"
        }
        prefs.edit().putString("last_backup_summary", msg).apply()
        toastMessage = msg
        refresh()
    }

    override fun deleteAllUserDataConfirmed() {
        reminders.clear()
        notes.clear()
        ledgerEntries.clear()
        consoleHistory.clear()
        focusHistory.clear()
        savedSkills.clear()
        recentNotifications.clear()
        prayerOffsets.clear()
        com.hadi.jarvis.companion.prayer.AlarmScheduler.cancelAllAlarms(appContext)
        runCatching { WakeListeningService.stop(appContext) }
        runCatching { db.wipeAllConfirmed() }
        ledgerEngine.deleteAllLedger(confirmedTap = true)
        ledgerEngine.deleteAllLocation(confirmedTap = true)
        auditLog.deleteAll(confirmedTap = true)
        notificationHub.clearAll()
        screenGuard.clearAll()
        memoryManager.clearAll()
        prayerManager.clearAll()
        emergencyEngine.clearAll()
        focusBlockedSet.clear()
        // Settings, rules, memory, emergency contact and layer switches go.
        // Downloaded models and online API keys are kept (delete those in
        // Models / Online Brain) — the toast says so honestly.
        prefs.edit().clear().apply()
        appContext.getSharedPreferences("jarvis_mp3_layers", Context.MODE_PRIVATE)
            .edit().clear().apply()
        appContext.getSharedPreferences("jarvis_mp3_vault", Context.MODE_PRIVATE)
            .edit().clear().apply()
        toastMessage = "All local user data deleted (downloaded models + online keys kept)"
        refresh()
    }

    private fun parseReminderDueMs(text: String, nowMs: Long): Long {
        val lower = text.lowercase(Locale.US)
        val bnDigits = mapOf(
            '০' to '0', '১' to '1', '২' to '2', '৩' to '3', '৪' to '4',
            '৫' to '5', '৬' to '6', '৭' to '7', '৮' to '8', '৯' to '9',
        )
        val normalized = lower.map { bnDigits[it] ?: it }.joinToString("")
        Regex("(\\d+)\\s*(মিনিট|minute|min)").find(normalized)?.let {
            return nowMs + it.groupValues[1].toLong() * 60_000L
        }
        Regex("(\\d+)\\s*(ঘণ্টা|ঘন্টা|hour|hr)").find(normalized)?.let {
            return nowMs + it.groupValues[1].toLong() * 3_600_000L
        }
        Regex("(\\d{1,2}):(\\d{2})").find(normalized)?.let {
            val cal = java.util.Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(java.util.Calendar.HOUR_OF_DAY, it.groupValues[1].toInt().coerceIn(0, 23))
                set(java.util.Calendar.MINUTE, it.groupValues[2].toInt().coerceIn(0, 59))
                set(java.util.Calendar.SECOND, 0)
            }
            if (cal.timeInMillis <= nowMs) cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
            return cal.timeInMillis
        }
        return nowMs + 60 * 60_000L
    }
}


