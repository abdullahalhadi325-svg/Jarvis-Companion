package com.hadi.jarvis.companion.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.hadi.jarvis.companion.orb.CutoutRectPx
import com.hadi.jarvis.companion.orb.DisplayCutoutCache
import com.hadi.jarvis.companion.ui.theme.JarvisCompanionTheme

private const val ROUTE_HOME = "home"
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
            JarvisCompanionTheme {
                JarvisApp()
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
    viewModel: JarvisViewModel = viewModel(),
) {
    val navController = rememberNavController()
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

    NavHost(
        navController = navController,
        startDestination = ROUTE_HOME,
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
                onModelsClick = {
                    navController.navigate(ROUTE_MODELS) {
                        launchSingleTop = true
                    }
                },
                onDiagnosticsClick = {
                    navController.navigate(ROUTE_DIAGNOSTICS_HUB) {
                        launchSingleTop = true
                    }
                },
                onSettingsClick = {
                    navController.navigate(ROUTE_SETTINGS_HUB) {
                        launchSingleTop = true
                    }
                },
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
                onNavigateBack = { navController.popBackStack() },
                brainModels = brainModels,
                profileBanner = profileBanner,
                onDownloadBrainModel = brainModelsProvider.brainModelsHost::downloadBrainModel,
                onImportBrainModel = brainModelsProvider.brainModelsHost::importBrainModel,
                onDeleteBrainModel = brainModelsProvider.brainModelsHost::deleteBrainModel,
                onLoadBrainModel = brainModelsProvider.brainModelsHost::loadBrainModel,
                onUnloadBrainModels = brainModelsProvider.brainModelsHost::unloadBrainModels,
                onOpenOnlineBrain = {
                    navController.navigate(ROUTE_ONLINE_BRAIN) {
                        launchSingleTop = true
                    }
                },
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
                    navController.navigate(target) {
                        launchSingleTop = true
                    }
                },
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
                onOpenOnlineBrain = {
                    navController.navigate(ROUTE_ONLINE_BRAIN) { launchSingleTop = true }
                },
                onOpenLayers = {
                    navController.navigate(ROUTE_LAYERS) { launchSingleTop = true }
                },
                onOpenPermissionWizard = {
                    navController.navigate(ROUTE_PERMISSION_WIZARD) { launchSingleTop = true }
                },
                onOpenActivityLog = {
                    navController.navigate(ROUTE_ACTIVITY_LOG) { launchSingleTop = true }
                },
                onOpenLayerConsole = {
                    navController.navigate(ROUTE_LAYER_CONSOLE) { launchSingleTop = true }
                },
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
    }
}
