package com.hadi.jarvis.companion.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hadi.jarvis.companion.R
import com.hadi.jarvis.companion.ui.theme.AnimatedProgressRing
import com.hadi.jarvis.companion.ui.theme.GlassBadge
import com.hadi.jarvis.companion.ui.theme.GlassCard
import com.hadi.jarvis.companion.ui.theme.GlassEmptyState
import com.hadi.jarvis.companion.ui.theme.GlassIconBadge
import com.hadi.jarvis.companion.ui.theme.GlassPillButton
import com.hadi.jarvis.companion.ui.theme.GlassSectionHeader
import com.hadi.jarvis.companion.ui.theme.JarvisColors
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing

@Composable
fun ModelsScreen(
    models: List<SpikeModelEntryUi>,
    manifestError: String?,
    onDownloadModel: (String) -> Unit,
    onImportModel: (String, Uri) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    brainModels: List<BrainModelEntryUi> = emptyList(),
    profileBanner: DeviceProfileBannerUi? = null,
    onDownloadBrainModel: (String) -> Unit = {},
    onImportBrainModel: (String, Uri) -> Unit = { _, _ -> },
    onDeleteBrainModel: (String) -> Unit = {},
    onLoadBrainModel: (String) -> Unit = {},
    onUnloadBrainModels: () -> Unit = {},
    onOpenOnlineBrain: (() -> Unit)? = null,
    onOpenPaperReader: (() -> Unit)? = null,
    showBackButton: Boolean = true,
) {
    var pendingImportModelId by remember { mutableStateOf<String?>(null) }
    var pendingImportIsBrain by remember { mutableStateOf(false) }
    var deleteConfirmModel by remember { mutableStateOf<BrainModelEntryUi?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val targetId = pendingImportModelId
        val isBrain = pendingImportIsBrain
        pendingImportModelId = null
        pendingImportIsBrain = false
        if (uri != null && targetId != null) {
            if (isBrain) onImportBrainModel(targetId, uri) else onImportModel(targetId, uri)
        }
    }

    val speechRows = remember(models) {
        models.map { ModelsPresentation.buildRow(it) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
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
                if (showBackButton) {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("models_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = JarvisColors.TextPrimary,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.models_screen_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Local AI brain (primary) · Speech models · Optional online failover",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                contentPadding = PaddingValues(bottom = if (showBackButton) 32.dp else 110.dp),
            ) {
                // RAM-tier profiler banner
                if (profileBanner != null) {
                    item {
                        GlassCard(
                            accentBorder = true,
                            errorBorder = profileBanner.storageConstrained,
                            modifier = Modifier.testTag("models_profiler_banner"),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                GlassIconBadge(icon = JarvisIcons.Brain)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = profileBanner.tierLabel,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = JarvisColors.AccentGoldSoft,
                                    )
                                    Text(
                                        text = profileBanner.suggestionText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (profileBanner.show4GbLagWarning) {
                                Text(
                                    text = "4 GB RAM tier detected: stick to Qwen3-0.6B or lighter options to prevent lag.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisColors.StatusWarning,
                                )
                            }
                        }
                    }
                }

                // Online Brain Failover CTA
                if (onOpenOnlineBrain != null) {
                    item {
                        GlassCard(
                            onClick = onOpenOnlineBrain,
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    GlassIconBadge(icon = JarvisIcons.Key, tint = JarvisColors.StatusInfo)
                                    Column {
                                        Text(
                                            text = "Online Brain & API Keys",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "Optional failover: Gemini → OpenRouter → Groq (encrypted vault)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                GlassPillButton(
                                    label = "Open",
                                    onClick = onOpenOnlineBrain,
                                    modifier = Modifier.testTag("models_open_online_button"),
                                )
                            }
                        }
                    }
                }

                // Local Brain LLM / SLM models
                if (brainModels.isNotEmpty()) {
                    item {
                        GlassSectionHeader(title = "Offline brain models (Qwen3)")
                    }
                    items(brainModels, key = { "brain_${it.id}" }) { bm ->
                        BrainModelGlassCard(
                            model = bm,
                            onDownload = { onDownloadBrainModel(bm.id) },
                            onImport = {
                                pendingImportModelId = bm.id
                                pendingImportIsBrain = true
                                importLauncher.launch(arrayOf("*/*"))
                            },
                            onLoad = { onLoadBrainModel(bm.id) },
                            onUnload = onUnloadBrainModels,
                            onDeleteRequest = { deleteConfirmModel = bm },
                        )
                    }
                }

                // Honest OCR status card
                item {
                    GlassCard(
                        errorBorder = false,
                        modifier = Modifier.testTag("models_ocr_status_card"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Document OCR Engine",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Not installed in this build. Shared/pasted Bangla & English text summarization works offline.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (onOpenPaperReader != null) {
                                GlassPillButton(label = "Reader", onClick = onOpenPaperReader)
                            } else {
                                GlassBadge(text = "Not installed", color = JarvisColors.StatusWarning)
                            }
                        }
                    }
                }

                if (manifestError != null) {
                    item {
                        GlassCard(
                            errorBorder = true,
                            modifier = Modifier.testTag("models_manifest_error"),
                        ) {
                            Text(
                                text = "Manifest error: $manifestError",
                                style = MaterialTheme.typography.bodySmall,
                                color = JarvisColors.Error,
                            )
                        }
                    }
                }

                item {
                    GlassSectionHeader(title = "Speech & wake models (Sherpa ONNX)")
                }
                if (speechRows.isEmpty()) {
                    item {
                        GlassEmptyState(
                            icon = JarvisIcons.Models,
                            title = stringResource(R.string.models_empty_title),
                            description = stringResource(R.string.models_empty_body),
                        )
                    }
                } else {
                    items(speechRows, key = { "speech_${it.id}" }) { row ->
                        SpeechModelGlassCard(
                            row = row,
                            onDownload = { onDownloadModel(row.id) },
                            onImport = {
                                pendingImportModelId = row.id
                                pendingImportIsBrain = false
                                importLauncher.launch(arrayOf("*/*"))
                            },
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(JarvisSpacing.md)) }
            }
        }
    }

    deleteConfirmModel?.let { bm ->
        AlertDialog(
            onDismissRequest = { deleteConfirmModel = null },
            containerColor = JarvisColors.SurfaceElevated,
            title = { Text("Delete ${bm.displayName}?", color = JarvisColors.TextPrimary) },
            text = {
                Text(
                    "Remove this local model (${HomePresentation.formatBytes(bm.sizeBytes)}) from storage?",
                    color = JarvisColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteBrainModel(bm.id)
                        deleteConfirmModel = null
                    },
                    modifier = Modifier.testTag("brain_model_confirm_delete_${bm.id}"),
                ) {
                    Text(stringResource(R.string.action_delete), color = JarvisColors.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmModel = null }) {
                    Text(stringResource(R.string.confirmation_cancel), color = JarvisColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun BrainModelGlassCard(
    model: BrainModelEntryUi,
    onDownload: () -> Unit,
    onImport: () -> Unit,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    GlassCard(
        accentBorder = model.isResident,
        errorBorder = model.failureReason != null,
        modifier = Modifier.testTag("brain_model_row_${model.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (model.isBusy) {
                AnimatedProgressRing(progress = model.progress, size = 44.dp, strokeWidth = 4.dp)
            } else {
                GlassIconBadge(
                    icon = JarvisIcons.Brain,
                    tint = when {
                        model.isResident -> JarvisColors.StatusActive
                        model.isReady -> JarvisColors.AccentGold
                        else -> JarvisColors.TextSecondary
                    },
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${model.roleLabel} · ${HomePresentation.formatBytes(model.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${model.source} · ${model.license}",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextMuted,
                )
            }
            GlassBadge(
                text = if (model.isResident) "Loaded" else model.phaseLabel,
                color = when {
                    model.isResident -> JarvisColors.StatusActive
                    model.failureReason != null -> JarvisColors.Error
                    model.isReady -> JarvisColors.AccentGold
                    else -> JarvisColors.TextMuted
                },
            )
        }
        if (model.failureReason != null) {
            Text(
                text = model.failureReason,
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.Error,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
        ) {
            if (!model.isReady && !model.isBusy) {
                GlassPillButton(
                    label = stringResource(R.string.action_download),
                    icon = JarvisIcons.Download,
                    accent = true,
                    onClick = onDownload,
                    modifier = Modifier.weight(1f).testTag("brain_model_download_${model.id}"),
                )
                GlassPillButton(
                    label = stringResource(R.string.action_import),
                    onClick = onImport,
                    modifier = Modifier.testTag("brain_model_import_${model.id}"),
                )
            }
            if (model.isReady) {
                if (model.isResident) {
                    GlassPillButton(
                        label = "Unload",
                        onClick = onUnload,
                        modifier = Modifier.weight(1f).testTag("brain_model_unload_${model.id}"),
                    )
                } else {
                    GlassPillButton(
                        label = "Load",
                        accent = true,
                        onClick = onLoad,
                        modifier = Modifier.weight(1f).testTag("brain_model_load_${model.id}"),
                    )
                }
                GlassPillButton(
                    label = stringResource(R.string.action_delete),
                    danger = true,
                    onClick = onDeleteRequest,
                    modifier = Modifier.testTag("brain_model_delete_${model.id}"),
                )
            }
        }
    }
}

@Composable
private fun SpeechModelGlassCard(
    row: ModelRowPresentation,
    onDownload: () -> Unit,
    onImport: () -> Unit,
) {
    GlassCard(
        accentBorder = row.tone == ModelRowTone.VERIFIED,
        errorBorder = row.tone == ModelRowTone.ERROR,
        modifier = Modifier.testTag("model_row_${row.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (row.isBusy) {
                AnimatedProgressRing(
                    progress = row.determinateProgress,
                    size = 44.dp,
                    strokeWidth = 4.dp,
                    modifier = Modifier.testTag("model_progress_${row.id}"),
                )
            } else {
                GlassIconBadge(
                    icon = JarvisIcons.Voice,
                    tint = when (row.tone) {
                        ModelRowTone.VERIFIED -> JarvisColors.StatusActive
                        ModelRowTone.ERROR -> JarvisColors.Error
                        ModelRowTone.ACTIVE -> JarvisColors.AccentGold
                        else -> JarvisColors.TextSecondary
                    },
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val meta = listOfNotNull(row.roleLabel, row.sizeLabel).joinToString(" · ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = row.stateLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = when (row.tone) {
                        ModelRowTone.VERIFIED -> JarvisColors.StatusActive
                        ModelRowTone.ERROR -> JarvisColors.Error
                        else -> JarvisColors.TextMuted
                    },
                    modifier = Modifier.testTag("model_state_${row.id}"),
                )
            }
        }
        if (row.actionLabel != null || row.showImportAction) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                if (row.actionLabel != null && row.actionKind != ModelActionKind.NONE) {
                    GlassPillButton(
                        label = row.actionLabel,
                        icon = JarvisIcons.Download,
                        accent = row.actionKind == ModelActionKind.DOWNLOAD,
                        onClick = onDownload,
                        modifier = Modifier.weight(1f).testTag("model_action_${row.id}"),
                    )
                }
                if (row.showImportAction) {
                    GlassPillButton(
                        label = stringResource(R.string.action_import),
                        onClick = onImport,
                        modifier = Modifier.testTag("model_import_${row.id}"),
                    )
                }
            }
        }
    }
}
