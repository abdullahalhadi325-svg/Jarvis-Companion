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
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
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

import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.foundation.shape.RoundedCornerShape
import com.hadi.jarvis.companion.ui.theme.JarvisRadius

@Composable
fun ModelsScreen(
    models: List<SpikeModelEntryUi>,
    manifestError: String?,
    onDownloadModel: (String) -> Unit,
    onImportModel: (String, Uri) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onActivateModel: (String) -> Unit = {},
    onVerifyModel: (String) -> Unit = {},
    onCancelModelTask: (String) -> Unit = {},
    onDeleteModel: (String) -> Unit = {},
    onTestModel: (String) -> Unit = {},
    onDownloadCustomModel: (String, String, String?) -> Unit = { _, _, _ -> },
    brainModels: List<BrainModelEntryUi> = emptyList(),
    profileBanner: DeviceProfileBannerUi? = null,
    onDownloadBrainModel: (String) -> Unit = {},
    onImportBrainModel: (String, Uri) -> Unit = { _, _ -> },
    onDeleteBrainModel: (String) -> Unit = {},
    onLoadBrainModel: (String) -> Unit = {},
    onVerifyBrainModel: (String) -> Unit = {},
    onTestBrainModel: (String) -> Unit = {},
    onCancelBrainModelTask: (String) -> Unit = {},
    onUnloadBrainModels: () -> Unit = {},
    onOpenOnlineBrain: (() -> Unit)? = null,
    onOpenPaperReader: (() -> Unit)? = null,
    showBackButton: Boolean = true,
) {
    var pendingImportModelId by remember { mutableStateOf<String?>(null) }
    var pendingImportIsBrain by remember { mutableStateOf(false) }
    var deleteConfirmModel by remember { mutableStateOf<BrainModelEntryUi?>(null) }
    var deleteConfirmSpeechRow by remember { mutableStateOf<ModelRowPresentation?>(null) }
    var customUrlExpanded by remember { mutableStateOf(false) }
    var customTargetId by remember { mutableStateOf("stt-bn-zipformer") }
    var customUrl by remember { mutableStateOf("") }
    var customSha by remember { mutableStateOf("") }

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
                    .imePadding(),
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
                            onUse = { onLoadBrainModel(bm.id) },
                            onVerify = { onVerifyBrainModel(bm.id) },
                            onTest = { onTestBrainModel(bm.id) },
                            onCancel = { onCancelBrainModelTask(bm.id) },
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
                            onActivate = { onActivateModel(row.id) },
                            onVerify = { onVerifyModel(row.id) },
                            onCancel = { onCancelModelTask(row.id) },
                            onTest = { onTestModel(row.id) },
                            onDeleteRequest = { deleteConfirmSpeechRow = row },
                        )
                    }
                }

                // Custom Hugging Face / direct URL download
                item {
                    GlassSectionHeader(
                        title = "Custom URL Download (Hugging Face)",
                        trailing = if (customUrlExpanded) "Hide" else "Expand",
                        onTrailingClick = { customUrlExpanded = !customUrlExpanded },
                    )
                }
                if (customUrlExpanded) {
                    item {
                        GlassCard(modifier = Modifier.testTag("models_custom_url_card")) {
                            Text(
                                text = "Paste a direct HTTPS URL (e.g. Hugging Face resolve/main link) for a speech model slot.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val slots = remember(models) { models.map { it.id } }
                            if (slots.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    slots.take(3).forEach { slotId ->
                                        GlassPillButton(
                                            label = slotId.substringBefore('-').uppercase(),
                                            selected = customTargetId == slotId,
                                            onClick = { customTargetId = slotId },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                if (slots.size > 3) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        slots.drop(3).forEach { slotId ->
                                            GlassPillButton(
                                                label = slotId.substringBefore('-').uppercase(),
                                                selected = customTargetId == slotId,
                                                onClick = { customTargetId = slotId },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = customUrl,
                                onValueChange = { customUrl = it },
                                label = { Text("HTTPS model URL") },
                                singleLine = true,
                                shape = RoundedCornerShape(JarvisRadius.md),
                                modifier = Modifier.fillMaxWidth().testTag("models_custom_url_input"),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = JarvisColors.AccentGold,
                                    unfocusedBorderColor = JarvisColors.Outline,
                                    focusedTextColor = JarvisColors.TextPrimary,
                                    unfocusedTextColor = JarvisColors.TextPrimary,
                                ),
                            )
                            OutlinedTextField(
                                value = customSha,
                                onValueChange = { customSha = it },
                                label = { Text("Expected SHA-256 (optional)") },
                                singleLine = true,
                                shape = RoundedCornerShape(JarvisRadius.md),
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = JarvisColors.AccentGold,
                                    unfocusedBorderColor = JarvisColors.Outline,
                                    focusedTextColor = JarvisColors.TextPrimary,
                                    unfocusedTextColor = JarvisColors.TextPrimary,
                                ),
                            )
                            GlassPillButton(
                                label = "Download from URL",
                                accent = true,
                                enabled = customUrl.trim().startsWith("https://", ignoreCase = true),
                                onClick = {
                                    onDownloadCustomModel(customTargetId, customUrl.trim(), customSha.trim().ifBlank { null })
                                    customUrl = ""
                                    customSha = ""
                                    customUrlExpanded = false
                                },
                                modifier = Modifier.fillMaxWidth().testTag("models_custom_url_download"),
                            )
                        }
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

    deleteConfirmSpeechRow?.let { row ->
        AlertDialog(
            onDismissRequest = { deleteConfirmSpeechRow = null },
            containerColor = JarvisColors.SurfaceElevated,
            title = { Text("Delete ${row.displayName}?", color = JarvisColors.TextPrimary) },
            text = {
                Text(
                    "Remove this speech model from local storage? You can download or import it again anytime.",
                    color = JarvisColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteModel(row.id)
                        deleteConfirmSpeechRow = null
                    },
                    modifier = Modifier.testTag("speech_model_confirm_delete_${row.id}"),
                ) {
                    Text(stringResource(R.string.action_delete), color = JarvisColors.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmSpeechRow = null }) {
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
    onUse: () -> Unit,
    onVerify: () -> Unit,
    onTest: () -> Unit,
    onCancel: () -> Unit,
    onUnload: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    GlassCard(
        accentBorder = model.isResident || model.isActive,
        errorBorder = model.failureReason != null || model.testFailed,
        modifier = Modifier.testTag("brain_model_row_${model.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (model.isBusy || model.isActivating || model.isTesting) {
                AnimatedProgressRing(progress = model.progress, size = 44.dp, strokeWidth = 4.dp)
            } else {
                GlassIconBadge(
                    icon = JarvisIcons.Brain,
                    tint = when {
                        model.isResident -> JarvisColors.StatusActive
                        model.isActive || model.isReady -> JarvisColors.AccentGold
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
                text = when {
                    model.isActivating -> "Activating…"
                    model.isTesting -> "Testing…"
                    model.isResident -> "Loaded"
                    model.isActive && model.isReady -> "Active"
                    else -> model.phaseLabel
                },
                color = when {
                    model.isResident -> JarvisColors.StatusActive
                    model.failureReason != null || model.testFailed -> JarvisColors.Error
                    model.isActive || model.isReady -> JarvisColors.AccentGold
                    else -> JarvisColors.TextMuted
                },
            )
        }
        if (model.failureReason != null) {
            Text(
                text = model.failureReason,
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.Error,
                modifier = Modifier.testTag("brain_model_error_${model.id}"),
            )
        }
        if (model.testNote != null) {
            Text(
                text = model.testNote,
                style = MaterialTheme.typography.labelSmall,
                color = if (model.testFailed) JarvisColors.Error else JarvisColors.StatusSafe,
                modifier = Modifier.testTag("brain_model_test_note_${model.id}"),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
        ) {
            when {
                model.isBusy -> {
                    GlassPillButton(
                        label = "Cancel",
                        onClick = onCancel,
                        modifier = Modifier.weight(1f).testTag("brain_model_cancel_${model.id}"),
                    )
                }
                !model.isReady -> {
                    GlassPillButton(
                        label = if (model.failureReason != null) "Retry" else stringResource(R.string.action_download),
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
                else -> {
                    if (model.isResident) {
                        GlassPillButton(
                            label = "Unload",
                            onClick = onUnload,
                            modifier = Modifier.weight(1f).testTag("brain_model_unload_${model.id}"),
                        )
                    } else {
                        GlassPillButton(
                            label = "Use",
                            accent = !model.isActive,
                            selected = model.isActive,
                            onClick = onUse,
                            modifier = Modifier.weight(1f).testTag("brain_model_load_${model.id}"),
                        )
                    }
                    if (!model.isVerified) {
                        GlassPillButton(
                            label = "Verify",
                            onClick = onVerify,
                            modifier = Modifier.testTag("brain_model_verify_${model.id}"),
                        )
                    }
                    GlassPillButton(
                        label = "Test",
                        selected = model.isActive,
                        onClick = onTest,
                        modifier = Modifier.testTag("brain_model_test_${model.id}"),
                    )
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
}

@Composable
private fun SpeechModelGlassCard(
    row: ModelRowPresentation,
    onDownload: () -> Unit,
    onImport: () -> Unit,
    onActivate: () -> Unit,
    onVerify: () -> Unit,
    onCancel: () -> Unit,
    onTest: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    GlassCard(
        accentBorder = row.isActive || row.tone == ModelRowTone.VERIFIED,
        errorBorder = row.tone == ModelRowTone.ERROR || row.testFailed,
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
                    tint = when {
                        row.isActive -> JarvisColors.AccentGold
                        row.tone == ModelRowTone.VERIFIED -> JarvisColors.StatusSafe
                        row.tone == ModelRowTone.ERROR || row.testFailed -> JarvisColors.Error
                        row.tone == ModelRowTone.ACTIVE -> JarvisColors.AccentGold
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
                        ModelRowTone.VERIFIED -> JarvisColors.StatusSafe
                        ModelRowTone.UNVERIFIED -> JarvisColors.StatusWarning
                        ModelRowTone.ERROR -> JarvisColors.Error
                        else -> JarvisColors.TextMuted
                    },
                    modifier = Modifier.testTag("model_state_${row.id}"),
                )
            }
            if (row.isActive) {
                GlassBadge(text = "Active", color = JarvisColors.AccentGold)
            }
        }
        if (row.testNote != null) {
            Text(
                text = row.testNote,
                style = MaterialTheme.typography.labelSmall,
                color = if (row.testFailed) JarvisColors.Error else JarvisColors.StatusSafe,
                modifier = Modifier.testTag("model_test_note_${row.id}"),
            )
        }
        if (row.isBusy) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                GlassPillButton(
                    label = "Cancel",
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).testTag("model_cancel_${row.id}"),
                )
            }
        } else if (row.isReady) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                if (!row.isActive) {
                    GlassPillButton(
                        label = "Use",
                        accent = true,
                        onClick = onActivate,
                        modifier = Modifier.weight(1f).testTag("model_use_${row.id}"),
                    )
                } else {
                    GlassPillButton(
                        label = "Test",
                        selected = true,
                        onClick = onTest,
                        modifier = Modifier.weight(1f).testTag("model_test_${row.id}"),
                    )
                }
                if (row.showVerifyAction) {
                    GlassPillButton(
                        label = "Verify",
                        onClick = onVerify,
                        modifier = Modifier.testTag("model_verify_${row.id}"),
                    )
                }
                if (row.isActive) {
                    GlassPillButton(
                        label = "Replace",
                        onClick = onImport,
                        modifier = Modifier.testTag("model_import_${row.id}"),
                    )
                }
                GlassPillButton(
                    label = stringResource(R.string.action_delete),
                    danger = true,
                    onClick = onDeleteRequest,
                    modifier = Modifier.testTag("model_delete_${row.id}"),
                )
            }
        } else if (row.actionLabel != null || row.showImportAction) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                if (row.actionLabel != null && row.actionKind != ModelActionKind.NONE) {
                    GlassPillButton(
                        label = row.actionLabel,
                        icon = JarvisIcons.Download,
                        accent = row.actionKind == ModelActionKind.DOWNLOAD || row.actionKind == ModelActionKind.RETRY,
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
