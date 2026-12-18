package com.hadi.jarvis.companion.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing

@OptIn(ExperimentalMaterial3Api::class)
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

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.models_screen_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("models_back_button"),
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
            if (profileBanner != null) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                            .testTag("models_profiler_banner"),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    ) {
                        Column(
                            modifier = Modifier.padding(JarvisSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs),
                        ) {
                            Text(
                                text = "Device Profile · ${profileBanner.tierLabel} (suggestion only)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = profileBanner.suggestionText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (profileBanner.show4GbLagWarning) {
                                Text(
                                    text = "Warning: On 4GB-tier devices, running a local SLM may lag. Offline conversation is not available on this tier.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            if (onOpenOnlineBrain != null) {
                                TextButton(
                                    onClick = onOpenOnlineBrain,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("models_open_online_button"),
                                ) {
                                    Text("Configure Online Brain")
                                }
                            }
                        }
                    }
                }
            }

            if (brainModels.isNotEmpty()) {
                item {
                    Text(
                        text = "Offline Brain Models (ggml-org, verified SHA-256)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp),
                    )
                }
                items(brainModels, key = { "brain_${it.id}" }) { bm ->
                    BrainModelCard(
                        model = bm,
                        onDownload = { onDownloadBrainModel(bm.id) },
                        onImport = {
                            pendingImportModelId = bm.id
                            pendingImportIsBrain = true
                            importLauncher.launch(arrayOf("*/*"))
                        },
                        onLoad = { onLoadBrainModel(bm.id) },
                        onUnload = onUnloadBrainModels,
                        onDeleteClick = { deleteConfirmModel = bm },
                    )
                }
            }

            item {
                Text(
                    text = "Paper Intelligence (OCR)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp),
                )
            }
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .testTag("models_ocr_status_card"),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(
                        modifier = Modifier.padding(JarvisSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs),
                    ) {
                        Text(
                            text = "OCR engine not installed yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Language data: not downloaded. No OCR dependency is bundled in this build.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (models.isNotEmpty() || manifestError != null) {
                item {
                    Text(
                        text = "Speech Models",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp),
                    )
                }
            }

            if (manifestError != null) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                            .testTag("models_manifest_error"),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    ) {
                        Text(
                            text = manifestError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(JarvisSpacing.md),
                        )
                    }
                }
            } else if (models.isEmpty() && brainModels.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.models_no_entries),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp),
                    )
                }
            }

            items(models, key = { it.id }) { entry ->
                val row = remember(entry) { ModelsPresentation.buildRow(entry) }
                ModelRowCard(
                    row = row,
                    onDownload = { onDownloadModel(entry.id) },
                    onImport = {
                        pendingImportModelId = entry.id
                        pendingImportIsBrain = false
                        importLauncher.launch(arrayOf("*/*"))
                    },
                )
            }
        }
    }

    deleteConfirmModel?.let { bm ->
        AlertDialog(
            onDismissRequest = { deleteConfirmModel = null },
            title = { Text("Delete model?") },
            text = { Text("Delete ${bm.displayName} (${HomePresentation.formatBytes(bm.sizeBytes)}) from phone storage? You can download or import it again later.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteBrainModel(bm.id)
                        deleteConfirmModel = null
                    },
                    modifier = Modifier.testTag("brain_model_confirm_delete_${bm.id}"),
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmModel = null }) {
                    Text(stringResource(R.string.confirmation_cancel))
                }
            },
        )
    }
}

@Composable
private fun BrainModelCard(
    model: BrainModelEntryUi,
    onDownload: () -> Unit,
    onImport: () -> Unit,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val stateColor = when {
        model.failureReason != null -> MaterialTheme.colorScheme.error
        model.isResident || (model.isReady && model.isVerified) -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .testTag("brain_model_row_${model.id}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (model.failureReason != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(JarvisSpacing.md),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
        ) {
            Text(
                text = model.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "${model.roleLabel} · ${HomePresentation.formatBytes(model.sizeBytes)} · ${model.license}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Source: ${model.source}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (model.isBusy) {
                val p = model.progress
                if (p != null) {
                    LinearProgressIndicator(
                        progress = { p },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
            Text(
                text = model.failureReason?.let { "Failed: $it" } ?: model.phaseLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = stateColor,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!model.isReady && !model.isBusy) {
                    Button(
                        onClick = onDownload,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("brain_model_download_${model.id}"),
                    ) {
                        Text(if (model.failureReason != null) stringResource(R.string.action_retry) else stringResource(R.string.action_download))
                    }
                    OutlinedButton(
                        onClick = onImport,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("brain_model_import_${model.id}"),
                    ) {
                        Text(stringResource(R.string.action_import))
                    }
                }
                if (model.isReady && !model.isBusy) {
                    if (model.isResident) {
                        OutlinedButton(
                            onClick = onUnload,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("brain_model_unload_${model.id}"),
                        ) {
                            Text("Unload")
                        }
                    } else {
                        Button(
                            onClick = onLoad,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("brain_model_load_${model.id}"),
                        ) {
                            Text("Load")
                        }
                    }
                    TextButton(
                        onClick = onDeleteClick,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("brain_model_delete_${model.id}"),
                    ) {
                        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelRowCard(
    row: ModelRowPresentation,
    onDownload: () -> Unit,
    onImport: () -> Unit,
) {
    val stateColor = when (row.tone) {
        ModelRowTone.VERIFIED -> MaterialTheme.colorScheme.primary
        ModelRowTone.ERROR -> MaterialTheme.colorScheme.error
        ModelRowTone.ACTIVE -> MaterialTheme.colorScheme.onBackground
        ModelRowTone.UNVERIFIED,
        ModelRowTone.NEUTRAL,
        -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .testTag("model_row_${row.id}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (row.tone == ModelRowTone.ERROR) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.outline
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(JarvisSpacing.md),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs),
                ) {
                    Text(
                        text = row.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val meta = if (row.sizeLabel != null) {
                        "${row.roleLabel} · ${row.sizeLabel}"
                    } else {
                        row.roleLabel
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                when (row.actionKind) {
                    ModelActionKind.DOWNLOAD -> {
                        Button(
                            onClick = onDownload,
                            shape = MaterialTheme.shapes.medium,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("model_action_${row.id}"),
                        ) {
                            Text(
                                text = row.actionLabel ?: stringResource(R.string.action_download),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }

                    ModelActionKind.RETRY -> {
                        OutlinedButton(
                            onClick = onDownload,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("model_action_${row.id}"),
                        ) {
                            Text(
                                text = row.actionLabel ?: stringResource(R.string.action_retry),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }

                    ModelActionKind.NONE -> Unit
                }
            }

            if (row.isBusy) {
                val progress = row.determinateProgress
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .testTag("model_progress_${row.id}"),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .testTag("model_progress_${row.id}"),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = row.stateLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = stateColor,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("model_state_${row.id}"),
                )
                if (row.showImportAction) {
                    TextButton(
                        onClick = onImport,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("model_import_${row.id}"),
                    ) {
                        Text(
                            text = stringResource(R.string.action_import),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
