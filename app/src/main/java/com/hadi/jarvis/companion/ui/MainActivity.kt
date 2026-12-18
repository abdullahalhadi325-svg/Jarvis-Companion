package com.hadi.jarvis.companion.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.hadi.jarvis.companion.ui.theme.JarvisCompanionTheme

private const val ROUTE_HOME = "home"
private const val ROUTE_MODELS = "models"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            JarvisCompanionTheme {
                JarvisApp()
            }
        }
    }
}

@Composable
private fun JarvisApp(
    viewModel: JarvisViewModel = viewModel(),
) {
    val navController = rememberNavController()
    val state by viewModel.state.collectAsStateWithLifecycle()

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
            )
        }
        composable(ROUTE_MODELS) {
            ModelsScreen(
                onNavigateBack = { navController.popBackStack() },
            )
        }
    }
}
