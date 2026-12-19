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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hadi.jarvis.companion.R
import com.hadi.jarvis.companion.core.EngineDiagnosticSnapshot
import com.hadi.jarvis.companion.core.EngineId
import com.hadi.jarvis.companion.ui.theme.GlassBadge
import com.hadi.jarvis.companion.ui.theme.GlassCard
import com.hadi.jarvis.companion.ui.theme.GlassIconBadge
import com.hadi.jarvis.companion.ui.theme.GlassPillButton
import com.hadi.jarvis.companion.ui.theme.JarvisColors
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    engineDiagnostics: EngineDiagnosticSnapshot = EngineDiagnosticSnapshot(),
    testToneStatus: String? = null,
    testToneRunning: Boolean = false,
    engineActionStatus: String? = null,
    onRefreshEngineDiagnostics: () -> Unit = {},
    onPlayTestTone: () -> Unit = {},
    onTestEngine: (EngineId) -> Unit = {},
    onRetryQuarantined: (EngineId) -> Unit = {},
) {
    LaunchedEffect(Unit) {
        onRefreshEngineDiagnostics()
    }

    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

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
                item(key = "engine_health_card") {
                    GlassCard(
                        accentBorder = engineDiagnostics.quarantined.isNotEmpty(),
                        modifier = Modifier.testTag("diag_engine_health_card"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Engine Health & Audio",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = JarvisColors.TextPrimary,
                                )
                                Text(
                                    text = "Mic owner: ${engineDiagnostics.micOwner} · Resident: ${engineDiagnostics.residentSummary}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = JarvisColors.TextSecondary,
                                )
                            }
                            GlassPillButton(
                                label = "Refresh",
                                onClick = onRefreshEngineDiagnostics,
                                modifier = Modifier.testTag("diag_refresh_engine_button"),
                            )
                        }

                        Text(
                            text = "RAM: ${engineDiagnostics.freeRamMb}/${engineDiagnostics.totalRamMb} MB free · PSS: ${engineDiagnostics.processPssMb} MB",
                            style = MaterialTheme.typography.bodySmall,
                            color = JarvisColors.TextSecondary,
                        )
                        Text(
                            text = "Last breadcrumb: ${engineDiagnostics.lastBreadcrumb}",
                            style = MaterialTheme.typography.bodySmall,
                            color = JarvisColors.TextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )

                        HorizontalDivider(color = JarvisColors.Outline)

                        Text(
                            text = engineDiagnostics.audioRoute.formatLine(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (engineDiagnostics.audioRoute.isMuted) {
                                JarvisColors.StatusWarning
                            } else {
                                JarvisColors.TextSecondary
                            },
                            modifier = Modifier.testTag("diag_audio_route_text"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                        ) {
                            GlassPillButton(
                                label = if (testToneRunning) "Playing…" else "Play test tone",
                                accent = true,
                                enabled = !testToneRunning,
                                onClick = onPlayTestTone,
                                modifier = Modifier.testTag("diag_play_test_tone_button"),
                            )
                            if (!testToneStatus.isNullOrBlank()) {
                                Text(
                                    text = testToneStatus,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = JarvisColors.TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("diag_test_tone_status"),
                                )
                            }
                        }

                        engineDiagnostics.lastError?.let { err ->
                            val stamp = timeFormat.format(Date(err.timestampMs))
                            Text(
                                text = "Last error [$stamp] ${err.engineId.name} (${err.action}): ${err.reason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = JarvisColors.Error,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("diag_last_error_text"),
                            )
                        }

                        if (!engineActionStatus.isNullOrBlank()) {
                            Text(
                                text = engineActionStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = JarvisColors.AccentGold,
                                modifier = Modifier.testTag("diag_engine_action_status"),
                            )
                        }

                        if (engineDiagnostics.engineRows.isNotEmpty()) {
                            HorizontalDivider(color = JarvisColors.Outline)
                            Column(
                                verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                            ) {
                                engineDiagnostics.engineRows.forEach { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = row.engineId.displayName,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = JarvisColors.TextPrimary,
                                                )
                                                GlassBadge(
                                                    text = row.stateLabel,
                                                    color = when {
                                                        row.isQuarantined -> JarvisColors.StatusWarning
                                                        row.isResident -> JarvisColors.StatusSafe
                                                        else -> JarvisColors.TextMuted
                                                    },
                                                )
                                            }
                                            Text(
                                                text = row.detail.ifBlank { row.activeModelId ?: "No active model" },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = JarvisColors.TextSecondary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (row.isQuarantined) {
                                            GlassPillButton(
                                                label = "Retry",
                                                accent = true,
                                                onClick = { onRetryQuarantined(row.engineId) },
                                                modifier = Modifier
                                                    .padding(start = JarvisSpacing.xs)
                                                    .testTag("diag_retry_${row.engineId.name.lowercase()}"),
                                            )
                                        } else {
                                            GlassPillButton(
                                                label = "Test",
                                                onClick = { onTestEngine(row.engineId) },
                                                modifier = Modifier
                                                    .padding(start = JarvisSpacing.xs)
                                                    .testTag("diag_test_${row.engineId.name.lowercase()}"),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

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
