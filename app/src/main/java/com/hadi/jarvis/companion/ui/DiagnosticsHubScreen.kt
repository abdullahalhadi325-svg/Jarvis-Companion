package com.hadi.jarvis.companion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hadi.jarvis.companion.R
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing

enum class DiagnosticScreenId {
    SPEECH_SPIKE,
    ORB_SPIKE,
    WAKE_MEASURE,
    PHASE1_DIAGNOSTIC,
    OFFLINE_BRAIN_DIAGNOSTIC,
}

data class DiagnosticHubEntry(
    val id: DiagnosticScreenId,
    val title: String,
    val testTag: String,
)

object DiagnosticsHubCatalog {
    val entries: List<DiagnosticHubEntry> = listOf(
        DiagnosticHubEntry(
            id = DiagnosticScreenId.SPEECH_SPIKE,
            title = "Speech Spike",
            testTag = "hub_speech_spike_button",
        ),
        DiagnosticHubEntry(
            id = DiagnosticScreenId.ORB_SPIKE,
            title = "Orb Spike",
            testTag = "hub_orb_spike_button",
        ),
        DiagnosticHubEntry(
            id = DiagnosticScreenId.WAKE_MEASURE,
            title = "Wake Measure",
            testTag = "hub_wake_measure_button",
        ),
        DiagnosticHubEntry(
            id = DiagnosticScreenId.PHASE1_DIAGNOSTIC,
            title = "Phase 1 Diagnostic",
            testTag = "hub_phase1_diagnostic_button",
        ),
        DiagnosticHubEntry(
            id = DiagnosticScreenId.OFFLINE_BRAIN_DIAGNOSTIC,
            title = "Offline Brain Diagnostic",
            testTag = "hub_offline_brain_diag_button",
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsHubScreen(
    onNavigateBack: () -> Unit,
    onOpenDiagnostic: (DiagnosticScreenId) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.diagnostics_hub_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("diagnostics_hub_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = JarvisSpacing.md),
            contentPadding = PaddingValues(vertical = JarvisSpacing.md),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Text(
                    text = stringResource(R.string.diagnostics_hub_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .padding(bottom = JarvisSpacing.xs),
                )
            }

            items(DiagnosticsHubCatalog.entries, key = { it.id.name }) { entry ->
                val titleRes = when (entry.id) {
                    DiagnosticScreenId.SPEECH_SPIKE -> R.string.action_speech_spike
                    DiagnosticScreenId.ORB_SPIKE -> R.string.action_orb
                    DiagnosticScreenId.WAKE_MEASURE -> R.string.action_wake_measure
                    DiagnosticScreenId.PHASE1_DIAGNOSTIC -> R.string.action_phase1_diagnostic
                    DiagnosticScreenId.OFFLINE_BRAIN_DIAGNOSTIC -> R.string.offline_brain_diag_title
                }
                val descRes = when (entry.id) {
                    DiagnosticScreenId.SPEECH_SPIKE -> R.string.diagnostics_desc_speech_spike
                    DiagnosticScreenId.ORB_SPIKE -> R.string.diagnostics_desc_orb_spike
                    DiagnosticScreenId.WAKE_MEASURE -> R.string.diagnostics_desc_wake_measure
                    DiagnosticScreenId.PHASE1_DIAGNOSTIC -> R.string.diagnostics_desc_phase1
                    DiagnosticScreenId.OFFLINE_BRAIN_DIAGNOSTIC -> R.string.diagnostics_desc_offline_brain
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .clickable { onOpenDiagnostic(entry.id) }
                        .testTag(entry.testTag),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = JarvisSpacing.md, vertical = JarvisSpacing.md),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs),
                        ) {
                            Text(
                                text = stringResource(titleRes),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(descRes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
