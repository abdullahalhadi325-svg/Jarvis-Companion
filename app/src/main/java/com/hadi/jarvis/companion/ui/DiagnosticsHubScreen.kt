package com.hadi.jarvis.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hadi.jarvis.companion.R
import com.hadi.jarvis.companion.ui.theme.GlassCard
import com.hadi.jarvis.companion.ui.theme.GlassIconBadge
import com.hadi.jarvis.companion.ui.theme.JarvisColors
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
            testTag = "hub_offline_brain_diagnostic_button",
        ),
    )
}

@Composable
fun DiagnosticsHubScreen(
    onNavigateBack: () -> Unit,
    onOpenDiagnostic: (DiagnosticScreenId) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets.ime))
            .padding(horizontal = JarvisSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .weight(1f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = JarvisSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("diagnostics_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = JarvisColors.TextPrimary,
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.diagnostics_hub_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.diagnostics_hub_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(vertical = JarvisSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
            ) {
                items(DiagnosticsHubCatalog.entries, key = { it.id.name }) { entry ->
                    val desc = when (entry.id) {
                        DiagnosticScreenId.SPEECH_SPIKE -> stringResource(R.string.diagnostics_desc_speech_spike)
                        DiagnosticScreenId.ORB_SPIKE -> stringResource(R.string.diagnostics_desc_orb_spike)
                        DiagnosticScreenId.WAKE_MEASURE -> stringResource(R.string.diagnostics_desc_wake_measure)
                        DiagnosticScreenId.PHASE1_DIAGNOSTIC -> stringResource(R.string.diagnostics_desc_phase1)
                        DiagnosticScreenId.OFFLINE_BRAIN_DIAGNOSTIC -> stringResource(R.string.diagnostics_desc_offline_brain)
                    }
                    GlassCard(
                        onClick = { onOpenDiagnostic(entry.id) },
                        modifier = Modifier.testTag(entry.testTag),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GlassIconBadge(icon = JarvisIcons.Diagnostics)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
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
}
