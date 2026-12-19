package com.hadi.jarvis.companion.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.hadi.jarvis.companion.orb.CutoutRectPx
import com.hadi.jarvis.companion.orb.DisplayCutoutCache
import com.hadi.jarvis.companion.ui.theme.JarvisAppearanceState
import com.hadi.jarvis.companion.ui.theme.JarvisBackdrop
import com.hadi.jarvis.companion.ui.theme.JarvisColors
import com.hadi.jarvis.companion.ui.theme.JarvisCompanionTheme
import com.hadi.jarvis.companion.ui.theme.JarvisRadius
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing
import com.hadi.jarvis.companion.ui.theme.LocalJarvisAppearance
import kotlinx.coroutines.delay

private const val ROUTE_HOME = "home"
private const val ROUTE_CONSOLE = "console"
private const val ROUTE_FEATURES = "features"
private const val ROUTE_MODELS = "models"
private const val ROUTE_DIAGNOSTICS_HUB = "diagnostics_hub"
private const val ROUTE_SPEECH_SPIKE = "speech_spike"
private const val ROUTE_ORB_SPIKE = "orb_spike"
private const val ROUTE_WAKE_MEASURE = "wake_measure"
private const val ROUTE_PHASE1_DIAGNOSTIC = "phase1_diagnostic"
private const val ROUTE_ONLINE_BRAIN = "online_brain"
private const val ROUTE_OFFLINE_BRAIN_DIAG = "offline_brain_diagnostic"
private const val ROUTE_SETTINGS_HUB = "settings_hub"
private const val ROUTE_LAYERS = "layers"
private const val ROUTE_PERMISSION_WIZARD = "permission_wizard"
private const val ROUTE_ACTIVITY_LOG = "activity_log"
private const val ROUTE_LAYER_CONSOLE = "layer_console"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        window.decorView.setOnApplyWindowInsetsListener { _, insets ->
            val cutout = insets.displayCutout
            if (cutout != null) {
                val mapped = cutout.boundingRects.map { rect ->
                    CutoutRectPx(rect.left, rect.top, rect.right, rect.bottom)
                }
                DisplayCutoutCache.updateFromBoundingRects(mapped)
            } else {
                DisplayCutoutCache.updateFromBoundingRects(emptyList())
            }
            insets
        }

        setContent {
            val appContext = LocalContext.current.applicationContext
            val hubHost = remember(appContext) {
                (appContext as JarvisHubHostProvider).jarvisHubHost
            }
            val hubState by hubHost.state.collectAsStateWithLifecycle()
            val appearance = remember(
                hubState.settings.accentIntensity,
                hubState.settings.glassOpacity,
                hubState.settings.motionEnabled,
            ) {
                JarvisAppearanceState(
                    accentIntensity = hubState.settings.accentIntensity,
                    glassOpacity = hubState.settings.glassOpacity,
                    motionEnabled = hubState.settings.motionEnabled,
                )
            }
            JarvisCompanionTheme(appearance = appearance) {
                JarvisApp(hubHost = hubHost, hubState = hubState)
            }
        }
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) {
            (applicationContext as? OrbSpikeHostProvider)
                ?.orbSpikeHost
                ?.controller
                ?.hideManualOverlayIfOwnedByActivity("activity_destroyed")
        }
        super.onDestroy()
    }
}

@Composable
private fun JarvisApp(
    hubHost: JarvisHubHost,
    hubState: JarvisHubState,
    viewModel: JarvisViewModel = viewModel(),
) {
    val navController = rememberNavController()
    val appearance = LocalJarvisAppearance.current
    val navBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStack?.destination?.route ?: ROUTE_HOME

    val state by viewModel.state.collectAsStateWithLifecycle()
    val caption by viewModel.caption.collectAsStateWithLifecycle()
    val voiceLevel by viewModel.voiceLevel.collectAsStateWithLifecycle()
    val latestReceipt by viewModel.latestReceipt.collectAsStateWithLifecycle()
    val pendingConfirmation by viewModel.pendingConfirmation.collectAsStateWithLifecycle()

    val appContext = LocalContext.current.applicationContext
    val speechProvider = appContext as SpeechSpikeHostProvider
    val orbProvider = appContext as OrbSpikeHostProvider
    val wakeProvider = appContext as WakeMeasureHostProvider
    val phase1Provider = appContext as JarvisPhase1HostProvider
    val brainModelsProvider = appContext as BrainModelsHostProvider
    val onlineBrainProvider = appContext as OnlineBrainHostProvider
    val offlineBrainDiagProvider = appContext as OfflineBrainDiagnosticHostProvider
    val layersProvider = appContext as LayersHostProvider
    val wizardProvider = appContext as PermissionWizardHostProvider
    val activityLogProvider = appContext as ActivityLogHostProvider
    val mp3ConsoleProvider = appContext as Mp3ConsoleHostProvider
    val engineHealthHost = remember(appContext) {
        (appContext as EngineHealthHostProvider).engineHealthHost
    }
    val engineDiagnostics by engineHealthHost.diagnostics.collectAsStateWithLifecycle()
    val engineStatusNotice by engineHealthHost.statusNotice.collectAsStateWithLifecycle()
    val testToneStatus by engineHealthHost.testToneStatus.collectAsStateWithLifecycle()
    val testToneRunning by engineHealthHost.testToneRunning.collectAsStateWithLifecycle()
    val engineActionStatus by engineHealthHost.engineActionStatus.collectAsStateWithLifecycle()

    val topLevelRoutes = remember {
        setOf(ROUTE_HOME, ROUTE_FEATURES, ROUTE_MODELS, ROUTE_SETTINGS_HUB)
    }
    val showBottomBar = currentRoute in topLevelRoutes

    val openTab: (BottomTab) -> Unit = { tab ->
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }
    val openFeature: (FeatureId) -> Unit = { id ->
        navController.navigate(id.route) {
            launchSingleTop = true
        }
    }
    val openRoute: (String) -> Unit = { route ->
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    LaunchedEffect(hubState.toastMessage) {
        if (hubState.toastMessage != null) {
            delay(2600L)
            hubHost.dismissToast()
        }
    }

    val motionDuration = if (appearance.effectiveMotion) 220 else 0

    JarvisBackdrop {
        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = ROUTE_HOME,
                modifier = Modifier.fillMaxSize(),
                enterTransition = {
                    if (motionDuration == 0) fadeIn(tween(0))
                    else fadeIn(tween(motionDuration)) + slideInHorizontally(tween(motionDuration)) { it / 24 }
                },
                exitTransition = {
                    fadeOut(tween(motionDuration))
                },
                popEnterTransition = {
                    if (motionDuration == 0) fadeIn(tween(0))
                    else fadeIn(tween(motionDuration)) + slideInHorizontally(tween(motionDuration)) { -it / 24 }
                },
                popExitTransition = {
                    if (motionDuration == 0) fadeOut(tween(0))
                    else fadeOut(tween(motionDuration)) + slideOutHorizontally(tween(motionDuration)) { it / 24 }
                },
            ) {
                composable(ROUTE_HOME) {
                    HomeScreen(
                        state = state,
                        caption = caption,
                        voiceLevel = voiceLevel,
                        latestReceipt = latestReceipt,
                        pendingConfirmation = pendingConfirmation,
                        orbController = orbProvider.orbSpikeHost.controller,
                        currentMonotonicMs = viewModel::currentMonotonicMs,
                        onTalkClick = viewModel::onTalkToJarvis,
                        onTalkPermissionDenied = viewModel::onTalkPermissionDenied,
                        onStopClick = viewModel::onStopPressed,
                        onSendCommand = viewModel::onTypedCommand,
                        onConfirmationAllow = viewModel::onConfirmationAllow,
                        onConfirmationCancel = viewModel::onConfirmationCancel,
                        onModelsClick = { openTab(BottomTab.MODELS) },
                        onDiagnosticsClick = { openRoute(ROUTE_DIAGNOSTICS_HUB) },
                        onSettingsClick = { openTab(BottomTab.SETTINGS) },
                        homeDashboard = hubState.home,
                        onOpenConsole = { openRoute(ROUTE_CONSOLE) },
                        onOpenFeature = openFeature,
                        onOpenPermissionWizard = { openRoute(ROUTE_PERMISSION_WIZARD) },
                        onDismissWizardBanner = hubHost::dismissWizardBanner,
                        onToggleOverlay = hubHost::setOverlayOrbEnabled,
                        statusNotice = engineStatusNotice,
                        quarantinedEngines = engineDiagnostics.quarantined,
                        safeModeNoticeDismissed = engineDiagnostics.safeModeNoticeDismissed,
                        onDismissSafeModeNotice = engineHealthHost::dismissSafeModeNotice,
                        onRetryQuarantined = engineHealthHost::retryQuarantinedEngine,
                    )
                }
                composable(ROUTE_CONSOLE) {
                    ConsoleScreen(
                        messages = hubState.consoleMessages,
                        controllerState = state,
                        pendingConfirmation = pendingConfirmation,
                        onSendCommand = hubHost::sendConsoleCommand,
                        onClearHistory = hubHost::clearConsoleHistory,
                        onTalkClick = viewModel::onTalkToJarvis,
                        onStopClick = viewModel::onStopPressed,
                        onConfirmationAllow = viewModel::onConfirmationAllow,
                        onConfirmationCancel = viewModel::onConfirmationCancel,
                    )
                }
                composable(ROUTE_FEATURES) {
                    FeaturesHubScreen(
                        statuses = hubState.featureStatuses,
                        enabledFlags = hubState.featureEnabled,
                        onOpenFeature = openFeature,
                        onToggleFeature = hubHost::setFeatureEnabled,
                    )
                }
                composable(ROUTE_MODELS) {
                    val speechState by speechProvider.speechSpikeHost.state.collectAsStateWithLifecycle()
                    val brainModels by brainModelsProvider.brainModelsHost.brainModels.collectAsStateWithLifecycle()
                    val profileBanner by brainModelsProvider.brainModelsHost.profileBanner.collectAsStateWithLifecycle()
                    ModelsScreen(
                        models = speechState.models,
                        manifestError = speechState.manifestError,
                        onDownloadModel = speechProvider.speechSpikeHost::downloadModel,
                        onImportModel = speechProvider.speechSpikeHost::importModel,
                        onActivateModel = speechProvider.speechSpikeHost::activateModel,
                        onVerifyModel = speechProvider.speechSpikeHost::verifyModel,
                        onCancelModelTask = speechProvider.speechSpikeHost::cancelModelTask,
                        onDeleteModel = speechProvider.speechSpikeHost::deleteModel,
                        onTestModel = speechProvider.speechSpikeHost::testModel,
                        onDownloadCustomModel = speechProvider.speechSpikeHost::downloadCustomModel,
                        onNavigateBack = { navController.popBackStack() },
                        brainModels = brainModels,
                        profileBanner = profileBanner,
                        onDownloadBrainModel = brainModelsProvider.brainModelsHost::downloadBrainModel,
                        onImportBrainModel = brainModelsProvider.brainModelsHost::importBrainModel,
                        onDeleteBrainModel = brainModelsProvider.brainModelsHost::deleteBrainModel,
                        onLoadBrainModel = brainModelsProvider.brainModelsHost::activateBrainModel,
                        onVerifyBrainModel = brainModelsProvider.brainModelsHost::verifyBrainModel,
                        onTestBrainModel = brainModelsProvider.brainModelsHost::testBrainModel,
                        onCancelBrainModelTask = brainModelsProvider.brainModelsHost::cancelBrainModelTask,
                        onUnloadBrainModels = brainModelsProvider.brainModelsHost::unloadBrainModels,
                        onOpenOnlineBrain = { openRoute(ROUTE_ONLINE_BRAIN) },
                        onOpenPaperReader = { openFeature(FeatureId.PAPER) },
                        showBackButton = false,
                    )
                }
                composable(ROUTE_ONLINE_BRAIN) {
                    OnlineBrainSettingsScreen(
                        host = onlineBrainProvider.onlineBrainHost,
                        onNavigateBack = { navController.popBackStack() },
                    )
                }
                composable(ROUTE_DIAGNOSTICS_HUB) {
                    DiagnosticsHubScreen(
                        onNavigateBack = { navController.popBackStack() },
                        onOpenDiagnostic = { screenId ->
                            val target = when (screenId) {
                                DiagnosticScreenId.SPEECH_SPIKE -> ROUTE_SPEECH_SPIKE
                                DiagnosticScreenId.ORB_SPIKE -> ROUTE_ORB_SPIKE
                                DiagnosticScreenId.WAKE_MEASURE -> ROUTE_WAKE_MEASURE
                                DiagnosticScreenId.PHASE1_DIAGNOSTIC -> ROUTE_PHASE1_DIAGNOSTIC
                                DiagnosticScreenId.OFFLINE_BRAIN_DIAGNOSTIC -> ROUTE_OFFLINE_BRAIN_DIAG
                            }
                            openRoute(target)
                        },
                        engineDiagnostics = engineDiagnostics,
                        testToneStatus = testToneStatus,
                        testToneRunning = testToneRunning,
                        engineActionStatus = engineActionStatus,
                        onRefreshEngineDiagnostics = engineHealthHost::refreshDiagnostics,
                        onPlayTestTone = engineHealthHost::playTestTone,
                        onTestEngine = engineHealthHost::runEngineSelfTest,
                        onRetryQuarantined = engineHealthHost::retryQuarantinedEngine,
                    )
                }
                composable(ROUTE_SPEECH_SPIKE) {
                    SpeechSpikeScreen(
                        host = speechProvider.speechSpikeHost,
                        onNavigateBack = { navController.popBackStack() },
                    )
                }
                composable(ROUTE_ORB_SPIKE) {
                    OrbSpikeScreen(
                        host = orbProvider.orbSpikeHost,
                        onNavigateBack = { navController.popBackStack() },
                    )
                }
                composable(ROUTE_WAKE_MEASURE) {
                    WakeMeasureScreen(
                        host = wakeProvider.wakeMeasureHost,
                        onNavigateBack = { navController.popBackStack() },
                    )
                }
                composable(ROUTE_PHASE1_DIAGNOSTIC) {
                    Phase1DiagnosticScreen(
                        host = phase1Provider.phase1Host,
                        onNavigateBack = { navController.popBackStack() },
                    )
                }
                composable(ROUTE_OFFLINE_BRAIN_DIAG) {
                    OfflineBrainDiagnosticScreen(
                        host = offlineBrainDiagProvider.offlineBrainDiagnosticHost,
                        onNavigateBack = { navController.popBackStack() },
                    )
                }
                composable(ROUTE_SETTINGS_HUB) {
                    SettingsHubScreen(
                        onNavigateBack = { navController.popBackStack() },
                        onOpenOnlineBrain = { openRoute(ROUTE_ONLINE_BRAIN) },
                        onOpenLayers = { openRoute(ROUTE_LAYERS) },
                        onOpenPermissionWizard = { openRoute(ROUTE_PERMISSION_WIZARD) },
                        onOpenActivityLog = { openRoute(ROUTE_ACTIVITY_LOG) },
                        onOpenLayerConsole = { openRoute(ROUTE_LAYER_CONSOLE) },
                        settingsState = hubState.settings,
                        onUpdateAppearance = hubHost::updateAppearance,
                        onSetRouterPolicy = hubHost::setRouterPolicy,
                        onExportBackup = hubHost::exportVaultBackup,
                        onDeleteAllData = hubHost::deleteAllUserDataConfirmed,
                        onOpenDiagnostics = { openRoute(ROUTE_DIAGNOSTICS_HUB) },
                        onOpenVoice = { openFeature(FeatureId.VOICE) },
                        onOpenBrains = { openFeature(FeatureId.BRAINS) },
                        showBackButton = false,
                    )
                }
                composable(ROUTE_LAYERS) {
                    LayersScreen(
                        host = layersProvider.layersHost,
                        onNavigateBack = { navController.popBackStack() },
                    )
                }
                composable(ROUTE_PERMISSION_WIZARD) {
                    PermissionWizardScreen(
                        host = wizardProvider.permissionWizardHost,
                        onNavigateBack = { navController.popBackStack() },
                    )
                }
                composable(ROUTE_ACTIVITY_LOG) {
                    ActivityLogScreen(
                        host = activityLogProvider.activityLogHost,
                        onNavigateBack = { navController.popBackStack() },
                    )
                }
                composable(ROUTE_LAYER_CONSOLE) {
                    Mp3LayerConsoleScreen(
                        host = mp3ConsoleProvider.mp3ConsoleHost,
                        onNavigateBack = { navController.popBackStack() },
                    )
                }

                // 12 Dedicated Feature Detail Screens
                composable(FeatureId.PRAYER.route) {
                    PrayerFeatureScreen(
                        state = hubState.prayer,
                        onNavigateBack = { navController.popBackStack() },
                        onToggleEnabled = { hubHost.setFeatureEnabled(FeatureId.PRAYER, it) },
                        onAdjustOffset = hubHost::adjustPrayerOffset,
                        onToggleProtectedWindow = hubHost::togglePrayerProtectedWindow,
                        onLogQaza = hubHost::incrementQaza,
                        onAddRoutine = hubHost::addSafeRoutine,
                    )
                }
                composable(FeatureId.FOCUS.route) {
                    FocusFeatureScreen(
                        state = hubState.focus,
                        onNavigateBack = { navController.popBackStack() },
                        onStartFocus = hubHost::startFocus,
                        onStopFocus = hubHost::stopFocus,
                        onAddBlockedApp = hubHost::addFocusBlockedApp,
                        onRemoveBlockedApp = hubHost::removeFocusBlockedApp,
                    )
                }
                composable(FeatureId.ORGANIZER.route) {
                    OrganizerFeatureScreen(
                        state = hubState.organizer,
                        onNavigateBack = { navController.popBackStack() },
                        onAddReminder = hubHost::addReminder,
                        onAddNote = hubHost::addNote,
                        onDeleteReminder = hubHost::deleteReminder,
                        onPruneBin = hubHost::pruneRecycleBin,
                        onScanAppStorage = hubHost::runOrganizerScan,
                    )
                }
                composable(FeatureId.LEDGER.route) {
                    LedgerFeatureScreen(
                        state = hubState.ledger,
                        onNavigateBack = { navController.popBackStack() },
                        onAddExpense = hubHost::addExpenseFromText,
                        onConfirmPromise = hubHost::confirmPromise,
                        onToggleLocation = hubHost::toggleLocationEnabled,
                        onDeleteAllLedger = hubHost::deleteAllLedgerConfirmed,
                        onDeleteAllLocation = hubHost::deleteAllLocationConfirmed,
                    )
                }
                composable(FeatureId.NOTIFICATIONS.route) {
                    NotificationsFeatureScreen(
                        state = hubState.notifications,
                        onNavigateBack = { navController.popBackStack() },
                        onAddAllowedApp = hubHost::addAllowedNotificationApp,
                        onRemoveAllowedApp = hubHost::removeAllowedNotificationApp,
                        onAddRule = hubHost::addStandingRule,
                        onDeleteRule = hubHost::deleteStandingRule,
                        onOpenPermissionWizard = { openRoute(ROUTE_PERMISSION_WIZARD) },
                    )
                }
                composable(FeatureId.SCREEN_CONTROL.route) {
                    ScreenControlFeatureScreen(
                        state = hubState.screenControl,
                        onNavigateBack = { navController.popBackStack() },
                        onAddAllowedApp = hubHost::addScreenAllowedApp,
                        onToggleRecording = hubHost::toggleSkillRecording,
                        onEmergencyStop = hubHost::triggerScreenEmergencyStop,
                        onResetStop = hubHost::resetScreenEmergencyStop,
                        onOpenPermissionWizard = { openRoute(ROUTE_PERMISSION_WIZARD) },
                    )
                }
                composable(FeatureId.EMERGENCY.route) {
                    EmergencyFeatureScreen(
                        state = hubState.emergency,
                        onNavigateBack = { navController.popBackStack() },
                        onSetBackupContact = hubHost::setBackupContact,
                        onSetArmed = hubHost::setAntiTheftArmed,
                        onSetSensitivity = hubHost::setTheftSensitivity,
                        onEngageKillSwitch = hubHost::engageRemoteKillSwitch,
                        onOpenDeviceAdmin = hubHost::openDeviceAdminPrompt,
                    )
                }
                composable(FeatureId.DOCTOR.route) {
                    DoctorFeatureScreen(
                        state = hubState.doctor,
                        onNavigateBack = { navController.popBackStack() },
                        onRunCheck = hubHost::runPhoneDoctorCheck,
                        onToggleTravelAlerts = hubHost::setTravelAlertsEnabled,
                    )
                }
                composable(FeatureId.COMPANION.route) {
                    CompanionFeatureScreen(
                        state = hubState.companion,
                        onNavigateBack = { navController.popBackStack() },
                        onSetNudges = hubHost::setCompanionNudges,
                        onSetQuietHours = hubHost::setQuietHours,
                        onSetSensitivity = hubHost::setAnnoyanceSensitivity,
                        onAddMemory = hubHost::addMemoryItem,
                        onDeleteMemory = hubHost::deleteMemoryItem,
                    )
                }
                composable(FeatureId.PAPER.route) {
                    PaperFeatureScreen(
                        state = hubState.paper,
                        onNavigateBack = { navController.popBackStack() },
                        onSummarizeText = hubHost::summarizeSuppliedText,
                        onProbeOcr = hubHost::probeOcrEngine,
                    )
                }
                composable(FeatureId.VOICE.route) {
                    VoiceFeatureScreen(
                        state = hubState.voice,
                        onNavigateBack = { navController.popBackStack() },
                        onSetWakeEnabled = hubHost::setWakeEnabled,
                        onSetKwsThreshold = hubHost::setKwsThreshold,
                        onSetTtsSpeed = hubHost::setTtsSpeed,
                        onSetTtsPitch = hubHost::setTtsPitch,
                        onSetPttOnly = hubHost::setPushToTalkOnly,
                        onSetCaptions = hubHost::setCaptionsEnabled,
                        onSetOverlay = hubHost::setOverlayOrbEnabled,
                        onReportFalseWake = hubHost::reportFalseWake,
                    )
                }
                composable(FeatureId.BRAINS.route) {
                    BrainsFeatureScreen(
                        state = hubState.brains,
                        onNavigateBack = { navController.popBackStack() },
                        onSetRouterPolicy = hubHost::setRouterPolicy,
                        onOpenOnlineBrain = { openRoute(ROUTE_ONLINE_BRAIN) },
                        onOpenModels = { openTab(BottomTab.MODELS) },
                    )
                }
            }

            // Floating toast banner above bottom bar
            AnimatedVisibility(
                visible = hubState.toastMessage != null,
                enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
                exit = fadeOut(tween(180)) + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (showBottomBar) 96.dp else 28.dp)
                    .padding(horizontal = JarvisSpacing.md)
                    .navigationBarsPadding(),
            ) {
                hubState.toastMessage?.let { msg ->
                    Box(
                        modifier = Modifier
                            .widthIn(max = 420.dp)
                            .clip(CircleShape)
                            .background(JarvisColors.SurfaceElevated.copy(alpha = 0.94f))
                            .border(1.dp, JarvisColors.AccentGold.copy(alpha = 0.45f), CircleShape)
                            .clickable { hubHost.dismissToast() }
                            .padding(horizontal = JarvisSpacing.md, vertical = 10.dp),
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelLarge,
                            color = JarvisColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Floating Liquid-Glass Bottom Navigation Bar (hidden while IME is open)
            val imeVisible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
            AnimatedVisibility(
                visible = showBottomBar && !imeVisible,
                enter = fadeIn(tween(180)) + slideInVertically { it },
                exit = fadeOut(tween(150)) + slideOutVertically { it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                LiquidGlassBottomBar(
                    currentRoute = currentRoute,
                    onSelectTab = openTab,
                )
            }
        }
    }
}

@Composable
private fun LiquidGlassBottomBar(
    currentRoute: String,
    onSelectTab: (BottomTab) -> Unit,
) {
    val items = remember {
        listOf(
            BottomTab.HOME to JarvisIcons.Home,
            BottomTab.FEATURES to JarvisIcons.Features,
            BottomTab.MODELS to JarvisIcons.Models,
            BottomTab.SETTINGS to JarvisIcons.Settings,
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(JarvisColors.GlassBar),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(JarvisColors.Outline),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = JarvisSpacing.sm, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { (tab, icon) ->
                val selected = currentRoute == tab.route
                GlassNavTabItem(
                    label = tab.label,
                    icon = icon,
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("nav_tab_${tab.name.lowercase()}"),
                )
            }
        }
    }
}

@Composable
private fun GlassNavTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = if (selected) JarvisColors.AccentGold else JarvisColors.TextSecondary
    Box(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(JarvisRadius.sm))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (selected) JarvisColors.AccentGoldDim else Color.Transparent)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
