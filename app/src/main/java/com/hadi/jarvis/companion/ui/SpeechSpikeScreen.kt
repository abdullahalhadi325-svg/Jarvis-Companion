package com.hadi.jarvis.companion.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hadi.jarvis.companion.R
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing
import java.util.Locale

private enum class PendingAudioAction {
    KWS,
    VAD_STT,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeechSpikeScreen(
    host: SpeechSpikeHost,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by host.state.collectAsStateWithLifecycle()

    var hasRecordPermission by remember {
        mutableStateOf(checkRecordPermission(context))
    }
    var pendingAudioAction by remember { mutableStateOf<PendingAudioAction?>(null) }
    var pendingImportModelId by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasRecordPermission = checkRecordPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            host.onScreenExited()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasRecordPermission = granted
        val action = pendingAudioAction
        pendingAudioAction = null
        if (granted) {
            when (action) {
                PendingAudioAction.KWS -> host.startKws()
                PendingAudioAction.VAD_STT -> host.startVadStt()
                null -> Unit
            }
        } else {
            host.logMessage("PERMISSION", "RECORD_AUDIO denied by user")
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val modelId = pendingImportModelId
        pendingImportModelId = null
        if (uri != null && modelId != null) {
            host.importModel(modelId, uri)
        }
    }

    fun requestAudioAction(action: PendingAudioAction) {
        val grantedNow = checkRecordPermission(context)
        hasRecordPermission = grantedNow
        if (grantedNow) {
            when (action) {
                PendingAudioAction.KWS -> host.startKws()
                PendingAudioAction.VAD_STT -> host.startVadStt()
            }
        } else {
            pendingAudioAction = action
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.speech_spike_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("speech_spike_back_button"),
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
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = JarvisSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.md),
        ) {
            item {
                PermissionCard(
                    granted = hasRecordPermission,
                )
            }

            item {
                Text(
                    text = stringResource(R.string.spike_models_header),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                uiState.manifestError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            items(uiState.models, key = { it.id }) { entry ->
                ManifestEntryCard(
                    entry = entry,
                    onDownload = { host.downloadModel(entry.id) },
                    onImport = {
                        pendingImportModelId = entry.id
                        importLauncher.launch(arrayOf("*/*"))
                    },
                )
            }

            item {
                KwsTestCard(
                    running = uiState.kwsRunning,
                    count = uiState.kwsCount,
                    lastDetection = uiState.kwsLastDetection,
                    error = uiState.kwsError,
                    onStart = { requestAudioAction(PendingAudioAction.KWS) },
                    onStop = host::stopKws,
                )
            }

            item {
                VadSttTestCard(
                    silenceSec = uiState.vadSilenceSec,
                    running = uiState.vadSttRunning,
                    partialText = uiState.partialTranscript,
                    finalText = uiState.finalTranscript,
                    error = uiState.vadSttError,
                    onSelectSilence = host::selectVadSilence,
                    onStart = { requestAudioAction(PendingAudioAction.VAD_STT) },
                    onStop = host::stopVadStt,
                )
            }

            item {
                TtsTestCard(
                    text = uiState.ttsInputText,
                    speaking = uiState.ttsSpeaking,
                    lastLatencyMs = uiState.ttsLastLatencyMs,
                    error = uiState.ttsError,
                    onTextChange = host::updateTtsText,
                    onSpeak = host::speakTts,
                    onStop = host::stopTts,
                )
            }

            item {
                DiagnosticsLogCard(
                    lines = uiState.logLines,
                    onCopy = {
                        val text = host.formattedLogText()
                        if (text.isNotEmpty()) {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Jarvis Diagnostics Log", text))
                        }
                    },
                    onShare = {
                        val text = host.formattedLogText()
                        if (text.isNotEmpty()) {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Jarvis Companion Speech Spike Log")
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share Diagnostics Log"))
                        }
                    },
                    onClear = host::clearLog,
                )
            }
        }
    }
}

@Composable
private fun PermissionCard(granted: Boolean) {
    SpikeSectionSurface {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs)) {
                Text(
                    text = stringResource(R.string.permission_record_audio_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(
                        if (granted) R.string.permission_granted else R.string.permission_not_granted,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("record_audio_permission_status"),
                )
            }
        }
    }
}

@Composable
private fun ManifestEntryCard(
    entry: SpikeModelEntryUi,
    onDownload: () -> Unit,
    onImport: () -> Unit,
) {
    val isBusy = entry.status is SpikeModelStatus.Downloading ||
        entry.status is SpikeModelStatus.Verifying ||
        entry.status is SpikeModelStatus.VerifyingProgress ||
        entry.status is SpikeModelStatus.Extracting

    SpikeSectionSurface {
        Text(
            text = "${entry.id} (${entry.kind})",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "License: ${entry.license}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "State: ${formatModelStatus(entry.status)}",
            style = MaterialTheme.typography.bodyMedium,
            color = statusTextColor(entry.status),
        )

        if (entry.status is SpikeModelStatus.Downloading) {
            val total = entry.status.totalBytes
            if (total != null && total > 0L) {
                LinearProgressIndicator(
                    progress = { (entry.status.bytesRead.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
        ) {
            Button(
                onClick = onDownload,
                enabled = !isBusy,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("download_${entry.id}"),
            ) {
                Text(
                    text = stringResource(R.string.action_download),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            OutlinedButton(
                onClick = onImport,
                enabled = !isBusy,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("import_${entry.id}"),
            ) {
                Text(
                    text = stringResource(R.string.action_import),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun KwsTestCard(
    running: Boolean,
    count: Int,
    lastDetection: String?,
    error: String?,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    SpikeSectionSurface {
        Text(
            text = stringResource(R.string.kws_test_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "Detections ('jarvis'): $count",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (lastDetection != null) {
            Text(
                text = "Last detection: $lastDetection",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Button(
            onClick = if (running) onStop else onStart,
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (running) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                contentColor = if (running) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("kws_toggle_button"),
        ) {
            Text(
                text = stringResource(if (running) R.string.action_stop_kws else R.string.action_start_kws),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun VadSttTestCard(
    silenceSec: Float,
    running: Boolean,
    partialText: String,
    finalText: String,
    error: String?,
    onSelectSilence: (Float) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    SpikeSectionSurface {
        Text(
            text = stringResource(R.string.vad_stt_test_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Text(
            text = stringResource(R.string.vad_silence_threshold_label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
        ) {
            listOf(0.6f, 1.4f).forEach { threshold ->
                val selected = silenceSec == threshold
                OutlinedButton(
                    onClick = { onSelectSilence(threshold) },
                    enabled = !running,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                        contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("vad_silence_$threshold"),
                ) {
                    Text(
                        text = "${threshold}s",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        Text(
            text = "Partial: ${partialText.ifEmpty { "-" }}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Final: ${finalText.ifEmpty { "-" }}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Button(
            onClick = if (running) onStop else onStart,
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (running) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                contentColor = if (running) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("vad_stt_toggle_button"),
        ) {
            Text(
                text = stringResource(if (running) R.string.action_stop_vad_stt else R.string.action_start_vad_stt),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun TtsTestCard(
    text: String,
    speaking: Boolean,
    lastLatencyMs: Double?,
    error: String?,
    onTextChange: (String) -> Unit,
    onSpeak: () -> Unit,
    onStop: () -> Unit,
) {
    SpikeSectionSurface {
        Text(
            text = stringResource(R.string.tts_test_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            label = { Text(text = stringResource(R.string.tts_input_label)) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tts_text_input"),
            minLines = 2,
            maxLines = 4,
        )

        if (lastLatencyMs != null) {
            Text(
                text = String.format(Locale.US, "First audio: %.1f ms", lastLatencyMs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
        ) {
            Button(
                onClick = onSpeak,
                enabled = !speaking,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("tts_speak_button"),
            ) {
                Text(
                    text = stringResource(R.string.action_speak),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            OutlinedButton(
                onClick = onStop,
                enabled = speaking,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("tts_stop_button"),
            ) {
                Text(
                    text = stringResource(R.string.action_stop),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun DiagnosticsLogCard(
    lines: List<String>,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onClear: () -> Unit,
) {
    SpikeSectionSurface {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.diagnostics_log_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                TextButton(
                    onClick = onCopy,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("copy_log_button"),
                ) {
                    Text(text = stringResource(R.string.action_copy))
                }
                TextButton(
                    onClick = onShare,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("share_log_button"),
                ) {
                    Text(text = stringResource(R.string.action_share))
                }
                TextButton(
                    onClick = onClear,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("clear_log_button"),
                ) {
                    Text(text = stringResource(R.string.action_clear))
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        if (lines.isEmpty()) {
            Text(
                text = stringResource(R.string.diagnostics_log_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs)) {
                lines.forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpikeSectionSurface(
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
            modifier = Modifier
                .fillMaxWidth()
                .padding(JarvisSpacing.md),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
        ) {
            content()
        }
    }
}

@Composable
private fun statusTextColor(status: SpikeModelStatus) = when (status) {
    SpikeModelStatus.NotDownloaded -> MaterialTheme.colorScheme.onSurfaceVariant
    is SpikeModelStatus.Downloading,
    SpikeModelStatus.Verifying,
    is SpikeModelStatus.VerifyingProgress,
    SpikeModelStatus.Extracting -> MaterialTheme.colorScheme.primary
    is SpikeModelStatus.ReadyVerified -> MaterialTheme.colorScheme.primary
    is SpikeModelStatus.ReadyUnverified -> MaterialTheme.colorScheme.onSurface
    is SpikeModelStatus.Failed -> MaterialTheme.colorScheme.error
}

private fun formatModelStatus(status: SpikeModelStatus): String = when (status) {
    SpikeModelStatus.NotDownloaded -> "not downloaded"
    is SpikeModelStatus.Downloading -> {
        val total = status.totalBytes
        if (total != null && total > 0L) {
            val pct = ((status.bytesRead * 100L) / total).coerceIn(0L, 100L)
            "downloading ($pct%)"
        } else {
            val kb = status.bytesRead / 1024L
            "downloading (${kb} KB)"
        }
    }
    SpikeModelStatus.Verifying -> "verifying"
    is SpikeModelStatus.VerifyingProgress -> "verifying (${(status.progress * 100).toInt()}%)"
    SpikeModelStatus.Extracting -> "extracting"
    is SpikeModelStatus.ReadyVerified -> "ready (verified ${status.sha256.take(10)})"
    is SpikeModelStatus.ReadyUnverified -> "ready-unverified (pin hash ${status.sha256.take(10)})"
    is SpikeModelStatus.Failed -> "failed: ${status.reason}"
}

private fun checkRecordPermission(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
