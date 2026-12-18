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
private const val ROUTE_SPEECH_SPIKE = "speech_spike"
private const val ROUTE_ORB_SPIKE = "orb_spike"
private const val ROUTE_WAKE_MEASURE = "wake_measure"
private const val ROUTE_PHASE1_DIAGNOSTIC = "phase1_diagnostic"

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
    val appContext = LocalContext.current.applicationContext
    val speechProvider = appContext as SpeechSpikeHostProvider
    val orbProvider = appContext as OrbSpikeHostProvider
    val wakeProvider = appContext as WakeMeasureHostProvider
    val phase1Provider = appContext as JarvisPhase1HostProvider

    NavHost(
        navController = navController,
        startDestination = ROUTE_HOME,
    ) {
        composable(ROUTE_HOME) {
            HomeScreen(
                state = state,
                onTalkClick = viewModel::onTalkToJarvis,
                onModelsClick = {
                    navController.navigate(ROUTE_MODELS) {
                        launchSingleTop = true
                    }
                },
                onSpeechSpikeClick = {
                    navController.navigate(ROUTE_SPEECH_SPIKE) {
                        launchSingleTop = true
                    }
                },
                onOrbClick = {
                    navController.navigate(ROUTE_ORB_SPIKE) {
                        launchSingleTop = true
                    }
                },
                onWakeMeasureClick = {
                    navController.navigate(ROUTE_WAKE_MEASURE) {
                        launchSingleTop = true
                    }
                },
                onPhase1DiagnosticClick = {
                    navController.navigate(ROUTE_PHASE1_DIAGNOSTIC) {
                        launchSingleTop = true
                    }
                },
                onTalkPermissionDenied = viewModel::onTalkPermissionDenied,
            )
        }
        composable(ROUTE_MODELS) {
            ModelsScreen(
                onNavigateBack = { navController.popBackStack() },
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
    }
}
