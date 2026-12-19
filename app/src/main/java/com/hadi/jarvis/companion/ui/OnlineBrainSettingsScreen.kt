package com.hadi.jarvis.companion.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hadi.jarvis.companion.R
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.OnlineProvider
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineBrainSettingsScreen(
    host: OnlineBrainHost,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by host.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var deleteConfirmProvider by remember { mutableStateOf<OnlineProvider?>(null) }
    var showClearLogConfirm by remember { mutableStateOf(false) }

    // Apply FLAG_SECURE while the key-entry screen is visible
    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.online_brain_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("online_brain_back_button"),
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
                .imePadding()
                .padding(horizontal = JarvisSpacing.md),
            contentPadding = PaddingValues(vertical = JarvisSpacing.md),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.online_master_switch_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.online_master_switch_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = uiState.masterEnabled,
                                onCheckedChange = host::setMasterEnabled,
                                modifier = Modifier.testTag("online_master_switch"),
                            )
                        }
                        Text(
                            text = stringResource(R.string.online_phone_only_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (uiState.lastStatusCaptionBn.isNotBlank()) {
                            Text(
                                text = uiState.lastStatusCaptionBn,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            if (uiState.clipboardClearOfferProvider != null) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(JarvisSpacing.md),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.online_clear_clipboard_offer),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("", ""))
                                    host.dismissClipboardOffer()
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("online_clear_clipboard_button"),
                            ) {
                                Text(stringResource(R.string.action_clear))
                            }
                            TextButton(
                                onClick = host::dismissClipboardOffer,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.action_dismiss))
                            }
                        }
                    }
                }
            }

            items(uiState.providers, key = { it.provider.name }) { card ->
                ProviderSettingsCard(
                    card = card,
                    context = context,
                    onSaveKey = { chars -> host.saveKey(card.provider, chars) },
                    onDeleteKeyClick = { deleteConfirmProvider = card.provider },
                    onTestKeyClick = { host.testKey(card.provider) },
                    onSelectModel = { modelId -> host.selectModel(card.provider, modelId) },
                    onToggleTool = { tool, enabled -> host.setToolSwitch(card.provider, tool, enabled) },
                    onToggleSimulateLimit = { active -> host.setSimulateLimit(card.provider, active) },
                )
            }

            item {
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.online_action_log_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${uiState.actionLog.size} entries · ${uiState.totalRefusals} refusals",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = { showClearLogConfirm = true },
                                enabled = uiState.actionLog.isNotEmpty(),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("online_clear_log_button"),
                            ) {
                                Text(stringResource(R.string.action_clear))
                            }
                        }
                        if (uiState.actionLog.isEmpty()) {
                            Text(
                                text = stringResource(R.string.online_action_log_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            uiState.actionLog.take(20).forEach { entry ->
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text(
                                    text = "${entry.provider.name} · ${entry.tool} · ${entry.fence.name} · ${entry.outcome.name}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    deleteConfirmProvider?.let { provider ->
        AlertDialog(
            onDismissRequest = { deleteConfirmProvider = null },
            title = { Text(stringResource(R.string.online_delete_key_title)) },
            text = { Text("Remove the saved API key and Keystore alias for ${provider.name}?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        host.deleteKey(provider)
                        deleteConfirmProvider = null
                    },
                    modifier = Modifier.testTag("online_confirm_delete_key_button"),
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmProvider = null }) {
                    Text(stringResource(R.string.confirmation_cancel))
                }
            },
        )
    }

    if (showClearLogConfirm) {
        AlertDialog(
            onDismissRequest = { showClearLogConfirm = false },
            title = { Text(stringResource(R.string.online_clear_log_title)) },
            text = { Text(stringResource(R.string.online_clear_log_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        host.clearActionLog()
                        showClearLogConfirm = false
                    },
                    modifier = Modifier.testTag("online_confirm_clear_log_button"),
                ) {
                    Text(stringResource(R.string.action_clear), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearLogConfirm = false }) {
                    Text(stringResource(R.string.confirmation_cancel))
                }
            },
        )
    }
}

@Composable
private fun ProviderSettingsCard(
    card: OnlineProviderCardUi,
    context: Context,
    onSaveKey: (CharArray) -> Boolean,
    onDeleteKeyClick: () -> Unit,
    onTestKeyClick: () -> Unit,
    onSelectModel: (String) -> Unit,
    onToggleTool: (String, Boolean) -> Unit,
    onToggleSimulateLimit: (Boolean) -> Unit,
) {
    var keyDraft by remember(card.provider) { mutableStateOf("") }
    var saveFeedback by remember(card.provider) { mutableStateOf<String?>(null) }

    val statusText = when {
        !card.hasKey -> "Status: No key"
        card.keyRejected -> "Status: Key rejected"
        card.cooldownRemainingSeconds > 0L -> "Status: Limit cooldown (${card.cooldownRemainingSeconds}s remaining)"
        card.last4 != null -> "Status: Key saved (••••${card.last4})"
        else -> "Status: Key saved"
    }
    val statusColor = when {
        card.keyRejected -> MaterialTheme.colorScheme.error
        card.cooldownRemainingSeconds > 0L -> MaterialTheme.colorScheme.onSurfaceVariant
        card.hasKey -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .testTag("online_provider_card_${card.provider.name.lowercase()}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(JarvisSpacing.md),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
        ) {
            Text(
                text = card.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = statusColor,
            )
            Text(
                text = card.privacyNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Model allowlist selector
            Text(
                text = "Model (allowlist only)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs)) {
                card.allowedModels.forEach { model ->
                    val caps = buildList {
                        if (model.supportsStreaming) add("stream")
                        if (model.supportsTools) add("tools")
                    }.joinToString(", ").ifEmpty { "basic" }
                    FilterChip(
                        selected = model.id == card.selectedModelId,
                        onClick = { onSelectModel(model.id) },
                        label = { Text("${model.displayName} ($caps)") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("online_model_${card.provider.name.lowercase()}_${model.id}"),
                    )
                }
            }

            // Masked key input
            OutlinedTextField(
                value = keyDraft,
                onValueChange = { keyDraft = it },
                label = { Text(if (card.hasKey) "Replace API key" else "Add API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("online_key_input_${card.provider.name.lowercase()}"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        val chars = keyDraft.trim().toCharArray()
                        keyDraft = ""
                        val ok = onSaveKey(chars)
                        chars.fill('0')
                        saveFeedback = if (ok) "Key saved securely on phone." else "Could not save key."
                    },
                    enabled = keyDraft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("online_save_key_${card.provider.name.lowercase()}"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val text = cm?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                        if (text.isNotBlank()) keyDraft = text.trim()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_paste))
                }
                if (card.hasKey) {
                    TextButton(
                        onClick = onDeleteKeyClick,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("online_delete_key_${card.provider.name.lowercase()}"),
                    ) {
                        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (card.hasKey) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onTestKeyClick,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("online_test_key_${card.provider.name.lowercase()}"),
                    ) {
                        Text(stringResource(R.string.online_test_key_button))
                    }
                    Text(
                        text = stringResource(R.string.online_test_key_quota_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            saveFeedback?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            card.lastTestStatus?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            if (card.provider == OnlineProvider.GEMINI || card.provider == OnlineProvider.OPENROUTER) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Simulate limit (next request only)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Auto-expires after one request; does not persist.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = card.simulateLimitActive,
                        onCheckedChange = onToggleSimulateLimit,
                        modifier = Modifier.testTag("online_sim_limit_${card.provider.name.lowercase()}"),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = "Tool switches (RED always requires finger tap)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            card.toolSwitches.forEach { sw ->
                val fenceColor = when (sw.fence) {
                    FenceLevel.RED -> MaterialTheme.colorScheme.error
                    FenceLevel.CONFIRM -> MaterialTheme.colorScheme.primary
                    FenceLevel.SAFE -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = sw.toolName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "[${sw.fence.name}]",
                            style = MaterialTheme.typography.labelSmall,
                            color = fenceColor,
                        )
                    }
                    Switch(
                        checked = sw.enabled,
                        onCheckedChange = { onToggleTool(sw.toolName, it) },
                        modifier = Modifier.testTag("online_tool_${card.provider.name.lowercase()}_${sw.toolName}"),
                    )
                }
            }
            Spacer(modifier = Modifier.padding(top = JarvisSpacing.xxs))
        }
    }
}
