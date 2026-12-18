package com.hadi.jarvis.companion.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hadi.jarvis.companion.R
import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing
import java.util.Locale

private const val PRESET_TORCH_ON = "টর্চ জ্বালাও"
private const val PRESET_TELL_TIME = "কয়টা বাজে"
private const val PRESET_NEGATION = "ফেসবুক খুলো না"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Phase1DiagnosticScreen(
    host: Phase1Host,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val controllerState by host.controllerState.collectAsStateWithLifecycle()
    val captionBn by host.captionBn.collectAsStateWithLifecycle()
    val voiceLevel by host.voiceLevel.collectAsStateWithLifecycle()
    val audioRunning by host.audioRunning.collectAsStateWithLifecycle()
    val droppedFrames by host.droppedFrameCount.collectAsStateWithLifecycle()
    val effectsStatus by host.audioEffectsStatus.collectAsStateWithLifecycle()
    val hasRecordPermission by host.hasRecordPermission.collectAsStateWithLifecycle()
    val lastL0Summary by host.lastL0Summary.collectAsStateWithLifecycle()
    val journeyEntries by host.recentJourneyEntries.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        host.refreshRecordPermission()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                host.refreshRecordPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        host.refreshRecordPermission()
    }

    val recentReversed = journeyEntries.takeLast(30).asReversed()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.phase1_diagnostic_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("phase1_back_button"),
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(horizontal = JarvisSpacing.md, vertical = JarvisSpacing.md),
                verticalArrangement = Arrangement.spacedBy(JarvisSpacing.md),
            ) {
                item {
                    DiagSectionCard(title = "Controller & Caption") {
                        val indicatorColor = when (controllerState) {
                            JarvisState.Idle -> MaterialTheme.colorScheme.onSurfaceVariant
                            JarvisState.Listening,
                            JarvisState.Thinking,
                            JarvisState.Speaking,
                            JarvisState.Working,
                            JarvisState.Confirming,
                            -> MaterialTheme.colorScheme.primary

                            is JarvisState.Error -> MaterialTheme.colorScheme.error
                        }
                        val stateLabel = when (val st = controllerState) {
                            JarvisState.Idle -> "Idle"
                            JarvisState.Listening -> "Listening"
                            JarvisState.Thinking -> "Thinking"
                            JarvisState.Speaking -> "Speaking"
                            JarvisState.Working -> "Working"
                            JarvisState.Confirming -> "Confirming"
                            is JarvisState.Error -> "Error: ${st.message}"
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(indicatorColor),
                            )
                            Spacer(modifier = Modifier.width(JarvisSpacing.xs))
                            Text(
                                text = "State: $stateLabel",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("diag_controller_state"),
                            )
                        }

                        Text(
                            text = "Caption: ${captionBn.ifBlank { "(none)" }}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("diag_caption_text"),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                        ) {
                            Button(
                                onClick = host::onTalkPressed,
                                shape = MaterialTheme.shapes.medium,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("diag_talk_button"),
                            ) {
                                Text(
                                    text = "Talk",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }

                            OutlinedButton(
                                onClick = host::onStopPressed,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("diag_stop_button"),
                            ) {
                                Text(
                                    text = stringResource(R.string.action_stop),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }

                item {
                    DiagSectionCard(title = "Audio Pipeline") {
                        Text(
                            text = "Recorder: ${if (audioRunning) "Running" else "Stopped"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("diag_audio_running"),
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs)) {
                            Text(
                                text = String.format(Locale.US, "Voice level: %.2f", voiceLevel),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("diag_voice_level_text"),
                            )
                            LinearProgressIndicator(
                                progress = { voiceLevel.coerceIn(0f, 1f) },
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .testTag("diag_voice_level_meter"),
                            )
                        }

                        Text(
                            text = "Dropped frames: $droppedFrames",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("diag_dropped_frames"),
                        )

                        Text(
                            text = "Effects: AEC=${effectsStatus.echoCanceler}, NS=${effectsStatus.noiseSuppressor}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("diag_audio_effects"),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "RECORD_AUDIO: ${if (hasRecordPermission) "Granted" else "Not granted"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (hasRecordPermission) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("diag_permission_state"),
                            )
                            Spacer(modifier = Modifier.width(JarvisSpacing.sm))
                            OutlinedButton(
                                onClick = {
                                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                enabled = !hasRecordPermission,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("diag_request_permission_button"),
                            ) {
                                Text(
                                    text = if (hasRecordPermission) "Granted" else "Request Permission",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }

                item {
                    DiagSectionCard(title = "L0 Rule Engine Presets") {
                        Text(
                            text = "Tool execution arrives in the next packet; a Working state after a preset proposal is expected and ends by watchdog or Stop.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Text(
                            text = "Last L0 result: $lastL0Summary",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("diag_last_l0_summary"),
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                            OutlinedButton(
                                onClick = { host.publishPresetTranscript(PRESET_TORCH_ON) },
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("preset_torch_on_button"),
                            ) {
                                Text(text = PRESET_TORCH_ON, style = MaterialTheme.typography.labelLarge)
                            }

                            OutlinedButton(
                                onClick = { host.publishPresetTranscript(PRESET_TELL_TIME) },
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("preset_tell_time_button"),
                            ) {
                                Text(text = PRESET_TELL_TIME, style = MaterialTheme.typography.labelLarge)
                            }

                            OutlinedButton(
                                onClick = { host.publishPresetTranscript(PRESET_NEGATION) },
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("preset_facebook_negation_button"),
                            ) {
                                Text(text = PRESET_NEGATION, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "Recent Journey Entries (${recentReversed.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }

                if (recentReversed.isEmpty()) {
                    item {
                        Text(
                            text = "No journey entries yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(recentReversed) { entry ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Text(
                                text = "${entry.monotonicMs} ms  •  ${entry.kind}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = JarvisSpacing.sm, vertical = JarvisSpacing.xs),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(JarvisSpacing.md),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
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
