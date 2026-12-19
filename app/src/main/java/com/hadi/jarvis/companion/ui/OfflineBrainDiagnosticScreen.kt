package com.hadi.jarvis.companion.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hadi.jarvis.companion.R
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineBrainDiagnosticScreen(
    host: OfflineBrainDiagnosticHost,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by host.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        host.refresh()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.offline_brain_diag_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("offline_diag_back_button"),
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
                DiagCard(title = "Device Profile & Tier") {
                    Text("Tier: ${state.tierLabel}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Text("RAM: ${state.availableRamMb} MB free / ${state.totalRamMb} MB total", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("CPU cores: ${state.cpuCores} · Recommended threads: ${state.recommendedThreads}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("Free storage: ${state.freeStorageMb} MB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        "Thermal: ${state.thermalLabel}" + if (state.isThermalProxy) " (proxy)" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("Process PSS: ${state.processPssMb} MB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("Warm/sleep state: ${state.warmSleepState}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    if (state.policyConstantsSummary.isNotBlank()) {
                        Text(state.policyConstantsSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            item {
                DiagCard(title = "Brain Models & Lifecycle") {
                    if (state.models.isEmpty()) {
                        Text("No brain models loaded from catalog.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        state.models.forEach { m ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(m.displayName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        "${m.phaseLabel} · resident=${m.isResident}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (m.isResident) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (m.isResident) {
                                    OutlinedButton(
                                        onClick = host::unloadModels,
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("diag_unload_${m.id}"),
                                    ) {
                                        Text("Unload")
                                    }
                                } else if (m.isReady) {
                                    Button(
                                        onClick = { host.loadModel(m.id) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                        ),
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("diag_load_${m.id}"),
                                    ) {
                                        Text("Load")
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                    Text(
                        "Last cold load: ${state.lastColdLoadMs?.let { "${it} ms" } ?: "not measured"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                DiagCard(title = "LLM & Online Telemetry") {
                    Text(
                        "Local LLM: generating=${state.llmIsGenerating} · first token=${state.llmLastFirstTokenMs?.let { "${it} ms" } ?: "unmeasured"} · speed=${state.llmLastTps?.let { "%.1f tok/s".format(it) } ?: "unmeasured"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "Online last provider: ${state.onlineLastProvider} · first token=${state.onlineLastFirstTokenMs?.let { "${it} ms" } ?: "unmeasured"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "Online answered=${state.onlineTotalAnswered} · failovers=${state.onlineTotalFailovers}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                DiagCard(title = "Checks & Benchmark Controls") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    ) {
                        Button(
                            onClick = host::runSamplePromptSet,
                            enabled = !state.isRunningTask,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("diag_run_samples"),
                        ) {
                            Text("Sample Set")
                        }
                        OutlinedButton(
                            onClick = host::runBenchmark,
                            enabled = !state.isRunningTask,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("diag_run_benchmark"),
                        ) {
                            Text("Bench (5x)")
                        }
                    }
                    OutlinedButton(
                        onClick = host::exerciseNativeEntry,
                        enabled = !state.isRunningTask,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("diag_exercise_native"),
                    ) {
                        Text("Exercise Native Entry (API 29 / @FastNative check)")
                    }
                    if (state.nativeExerciseResult.isNotBlank()) {
                        Text(state.nativeExerciseResult, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (state.benchmarkSummary.isNotBlank()) {
                        Text(state.benchmarkSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (state.sampleOutputLog.isNotBlank()) {
                        Text(state.sampleOutputLog, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            item {
                DiagCard(title = "Recent Router Decisions (codes only)") {
                    if (state.recentDecisions.isEmpty()) {
                        Text("No routing decisions recorded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        state.recentDecisions.take(15).forEach { d ->
                            Text(
                                "${d.monotonicMs}ms · ${d.path} (${d.reasonCode})\n${d.inputsSummary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }

            item {
                DiagCard(title = "Export Diagnostic Log") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val text = host.formattedDiagnosticLog()
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Jarvis Brain Diagnostic", text))
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("diag_copy_log"),
                        ) {
                            Text(stringResource(R.string.action_copy))
                        }
                        OutlinedButton(
                            onClick = {
                                val text = host.formattedDiagnosticLog()
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, text)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Share Diagnostic Log"))
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("diag_share_log"),
                        ) {
                            Text(stringResource(R.string.action_share))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(JarvisSpacing.md),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            content()
        }
    }
}
