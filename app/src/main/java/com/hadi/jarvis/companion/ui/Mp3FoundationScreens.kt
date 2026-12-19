package com.hadi.jarvis.companion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.LayerId
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.shape.RoundedCornerShape
import com.hadi.jarvis.companion.ui.theme.GlassBadge
import com.hadi.jarvis.companion.ui.theme.GlassCard
import com.hadi.jarvis.companion.ui.theme.GlassIconBadge
import com.hadi.jarvis.companion.ui.theme.GlassPillButton
import com.hadi.jarvis.companion.ui.theme.GlassSectionHeader
import com.hadi.jarvis.companion.ui.theme.GlassStatusChip
import com.hadi.jarvis.companion.ui.theme.JarvisColors
import com.hadi.jarvis.companion.ui.theme.JarvisRadius
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsHubScreen(
    onNavigateBack: () -> Unit,
    onOpenOnlineBrain: () -> Unit,
    onOpenLayers: () -> Unit,
    onOpenPermissionWizard: () -> Unit,
    onOpenActivityLog: () -> Unit,
    onOpenLayerConsole: () -> Unit,
    modifier: Modifier = Modifier,
    settingsState: SettingsStateUi = SettingsStateUi(),
    onUpdateAppearance: (Float, Float, Boolean) -> Unit = { _, _, _ -> },
    onSetRouterPolicy: (String) -> Unit = {},
    onExportBackup: (String) -> Unit = {},
    onDeleteAllData: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenVoice: () -> Unit = {},
    onOpenBrains: () -> Unit = {},
    showBackButton: Boolean = true,
) {
    var showBackupDialog by remember { mutableStateOf(false) }
    var passphrase by remember { mutableStateOf("") }
    var showWipeDialog by remember { mutableStateOf(false) }

    val shortcuts = listOf(
        Triple("Voice & Wake", "Sensitivity, Bangla STT/TTS, PTT & floating orb", "settings_voice_button") to (JarvisIcons.Voice to onOpenVoice),
        Triple("Brains & Policy", "Local-first routing, online keys & Muse oversight", "settings_brains_button") to (JarvisIcons.Brain to onOpenBrains),
        Triple("Online Brain & API Keys", "Gemini, OpenRouter, Groq keys & tool fences", "settings_online_brain_button") to (JarvisIcons.Key to onOpenOnlineBrain),
        Triple("Permissions Center", "Real permission state, Huawei EMUI launch & guides", "settings_wizard_button") to (JarvisIcons.Shield to onOpenPermissionWizard),
        Triple("Assistant Layers", "Enable or disable individual assistant engines", "settings_layers_button") to (JarvisIcons.Features to onOpenLayers),
        Triple("Layer Console", "Direct raw console for Mega Packet 3 engines", "settings_layer_console_button") to (JarvisIcons.Console to onOpenLayerConsole),
        Triple("Activity Log", "Codes-and-counts audit trail", "settings_activity_log_button") to (JarvisIcons.Ledger to onOpenActivityLog),
        Triple("Diagnostics", "Speech, orb, wake, Phase 1 & offline brain benchmarks", "settings_diagnostics_button") to (JarvisIcons.Diagnostics to onOpenDiagnostics),
    )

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
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = JarvisColors.TextPrimary,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Appearance, privacy, backups, permissions & honest limits",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = if (showBackButton) 32.dp else 110.dp),
                verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
            ) {
                // Appearance & Motion (minimal solid surfaces — no glass blur)
                item { GlassSectionHeader(title = "Appearance & Motion") }
                item {
                    GlassCard(accentBorder = true) {
                        Text(
                            text = "Gold accent intensity (${(settingsState.accentIntensity * 100).toInt()}%)",
                            style = MaterialTheme.typography.labelMedium,
                            color = JarvisColors.TextSecondary,
                        )
                        Slider(
                            value = settingsState.accentIntensity,
                            onValueChange = {
                                onUpdateAppearance(it, settingsState.glassOpacity, settingsState.motionEnabled)
                            },
                            valueRange = 0.4f..1.2f,
                            colors = SliderDefaults.colors(
                                thumbColor = JarvisColors.AccentGold,
                                activeTrackColor = JarvisColors.AccentGold,
                            ),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Animations & press motion", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                                if (settingsState.reducedMotionBySystem) {
                                    Text("Paused automatically by battery saver / system setting", style = MaterialTheme.typography.labelSmall, color = JarvisColors.StatusWarning)
                                }
                            }
                            Switch(
                                checked = settingsState.motionEnabled,
                                onCheckedChange = {
                                    onUpdateAppearance(settingsState.accentIntensity, settingsState.glassOpacity, it)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = JarvisColors.OnAccent,
                                    checkedTrackColor = JarvisColors.AccentGold,
                                ),
                            )
                        }
                    }
                }

                // Routing Policy
                item { GlassSectionHeader(title = "Routing & Battery") }
                item {
                    GlassCard {
                        Text("Default brain routing", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                            listOf("Privacy-first", "Speed", "Battery").forEach { pol ->
                                GlassStatusChip(
                                    label = pol,
                                    accent = settingsState.routerPolicy == pol,
                                    onClick = { onSetRouterPolicy(pol) },
                                )
                            }
                        }
                        Text(
                            text = "Sensitive text (passwords, OTPs, banking) never leaves your phone to free online APIs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = JarvisColors.AccentGoldSoft,
                        )
                    }
                }

                // All Doors (<= 2 taps)
                item { GlassSectionHeader(title = "System & Controls") }
                items(shortcuts) { (meta, iconAction) ->
                    GlassCard(
                        onClick = iconAction.second,
                        contentPadding = PaddingValues(14.dp),
                        modifier = Modifier.testTag(meta.third),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GlassIconBadge(icon = iconAction.first, size = 38.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(meta.first, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                Text(meta.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Backup & Privacy
                item { GlassSectionHeader(title = "Encrypted Backup & Privacy") }
                item {
                    GlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Local user records", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                Text(settingsState.lastBackupSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            GlassBadge(text = "${settingsState.dataItemCount} items")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                            GlassPillButton(
                                label = "Export Vault",
                                icon = JarvisIcons.Lock,
                                accent = true,
                                onClick = { showBackupDialog = true },
                                modifier = Modifier.weight(1f).testTag("settings_export_backup_button"),
                            )
                            GlassPillButton(
                                label = "Wipe Data",
                                icon = JarvisIcons.Trash,
                                danger = true,
                                onClick = { showWipeDialog = true },
                                modifier = Modifier.weight(1f).testTag("settings_wipe_data_button"),
                            )
                        }
                    }
                }

                // About & Honest Limits
                item { GlassSectionHeader(title = "About & Honest Limits") }
                item {
                    GlassCard {
                        Text("Jarvis Companion · Local-first", style = MaterialTheme.typography.titleSmall, color = JarvisColors.AccentGoldSoft)
                        if (settingsState.deviceSummary.isNotBlank()) {
                            Text(settingsState.deviceSummary, style = MaterialTheme.typography.labelSmall, color = JarvisColors.TextMuted)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        settingsState.honestLimits.forEach { limit ->
                            Text("• $limit", style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }

    if (showBackupDialog) {
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            containerColor = JarvisColors.SurfaceElevated,
            title = { Text("Encrypted Vault Export", color = JarvisColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Enter a passphrase (min 6 chars) to verify PBKDF2 + AES-GCM encrypted export via VaultStore.",
                        style = MaterialTheme.typography.bodySmall,
                        color = JarvisColors.TextSecondary,
                    )
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("Passphrase", color = JarvisColors.TextSecondary) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(JarvisRadius.md),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = JarvisColors.AccentGold,
                            unfocusedBorderColor = JarvisColors.GlassBorder,
                            focusedTextColor = JarvisColors.TextPrimary,
                            unfocusedTextColor = JarvisColors.TextPrimary,
                        ),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onExportBackup(passphrase)
                    passphrase = ""
                    showBackupDialog = false
                }) {
                    Text("Export", color = JarvisColors.AccentGold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBackupDialog = false }) {
                    Text("Cancel", color = JarvisColors.TextSecondary)
                }
            },
        )
    }

    if (showWipeDialog) {
        AlertDialog(
            onDismissRequest = { showWipeDialog = false },
            containerColor = JarvisColors.SurfaceElevated,
            title = { Text("Delete all local data?", color = JarvisColors.TextPrimary) },
            text = {
                Text(
                    "RED action: permanently removes reminders, notes, ledger entries, location visits, console history, and audit logs from this phone.",
                    color = JarvisColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteAllData()
                    showWipeDialog = false
                }) {
                    Text("Delete All", color = JarvisColors.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeDialog = false }) {
                    Text("Cancel", color = JarvisColors.TextSecondary)
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayersScreen(
    host: LayersHost,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val layers by host.layers.collectAsStateWithLifecycle()
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text("Assistant Layers", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("layers_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = host::refresh, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Refresh")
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
                .padding(horizontal = JarvisSpacing.md)
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(vertical = JarvisSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
        ) {
            items(layers, key = { it.id.name }) { state ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(JarvisSpacing.md),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs)) {
                            Text(layerDisplayName(state.id), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                            val detail = if (!state.available) {
                                state.unavailableReason ?: "Unavailable on this build"
                            } else {
                                if (state.enabled) "Enabled" else "Off (default safe state)"
                            }
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (!state.available) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.enabled,
                            onCheckedChange = { host.setLayerEnabled(state.id, it) },
                            enabled = state.available,
                            modifier = Modifier.testTag("layer_switch_${state.id.name.lowercase()}"),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionWizardScreen(
    host: PermissionWizardHost,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val steps by host.steps.collectAsStateWithLifecycle()
    val feedback by host.feedbackMessage.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var pendingFallbackStepId by remember { mutableStateOf<String?>(null) }
    var deniedAttempts by remember { mutableStateOf(mapOf<String, Int>()) }
    var showSummary by remember { mutableStateOf(false) }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val fallbackId = pendingFallbackStepId
        pendingFallbackStepId = null
        host.refresh()
        if (!granted && fallbackId != null) {
            val count = (deniedAttempts[fallbackId] ?: 0) + 1
            deniedAttempts = deniedAttempts + (fallbackId to count)
            if (count >= 2) {
                host.openAppDetails()
            }
        }
    }

    val applicableSteps = steps.filter { it.statusLabel != "NOT NEEDED" }
    val grantedCount = applicableSteps.count { it.isGranted }
    val manualCount = applicableSteps.count { it.isManualCheck }
    val pendingSteps = applicableSteps.filter { !it.isGranted }

    DisposableEffect(lifecycleOwner, host) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                host.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text("Permission Wizard", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("wizard_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = host::refresh, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Refresh")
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
                .padding(horizontal = JarvisSpacing.md)
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(vertical = JarvisSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(JarvisSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    ) {
                        Text(
                            text = "$grantedCount / ${applicableSteps.size} granted" +
                                if (manualCount > 0) " · $manualCount manual check" else "",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Permissions only open when you tap. Optional steps can be skipped anytime.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                            OutlinedButton(
                                onClick = { showSummary = true },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wizard_finish_summary_button"),
                            ) {
                                Text("Finish & Summary")
                            }
                            OutlinedButton(
                                onClick = host::openAppDetails,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wizard_open_app_info_button"),
                            ) {
                                Text("App info")
                            }
                        }
                    }
                }
            }

            if (!feedback.isNullOrBlank()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = JarvisSpacing.md, vertical = JarvisSpacing.xs),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = feedback.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = host::dismissFeedback,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("OK")
                            }
                        }
                    }
                }
            }

            items(steps, key = { it.id }) { step ->
                val stepDeniedCount = deniedAttempts[step.id] ?: 0
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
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
                            Text(
                                text = step.title + if (step.optional) " (Optional)" else "",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                step.statusLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    step.isGranted -> MaterialTheme.colorScheme.primary
                                    step.isManualCheck -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        Text(step.plainReason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(step.settingsHint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (stepDeniedCount >= 2 && !step.isGranted) {
                            Text(
                                text = "Blocked after 2 denials. Tap Open App info > Permissions to enable it manually.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (!step.isGranted && step.statusLabel != "NOT NEEDED") {
                            Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                                OutlinedButton(
                                    onClick = {
                                        val runtimePerm = when (step.id) {
                                            "MICROPHONE" -> Manifest.permission.RECORD_AUDIO
                                            "NOTIFICATIONS" -> if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
                                            "ACTIVITY_RECOGNITION" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Manifest.permission.ACTIVITY_RECOGNITION else null
                                            "LOCATION_OPTIONAL" -> Manifest.permission.ACCESS_FINE_LOCATION
                                            else -> null
                                        }
                                        if (runtimePerm != null && stepDeniedCount < 2) {
                                            pendingFallbackStepId = step.id
                                            runtimePermissionLauncher.launch(runtimePerm)
                                        } else {
                                            host.openStepSettings(step.id)
                                        }
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("wizard_action_${step.id.lowercase()}"),
                                ) {
                                    Text(if (stepDeniedCount >= 2) "Open App info" else step.actionLabel)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSummary) {
        val summaryText = if (pendingSteps.isEmpty()) {
            "All applicable permissions are granted."
        } else {
            buildString {
                append("$grantedCount of ${applicableSteps.size} granted. Still off or manual check:\n")
                pendingSteps.forEach { p ->
                    append("• ${p.title} (${p.statusLabel})\n")
                }
            }.trimEnd()
        }
        AlertDialog(
            onDismissRequest = { showSummary = false },
            title = { Text("Permission Summary") },
            text = { Text(summaryText) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSummary = false
                        onNavigateBack()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Done")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSummary = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Stay")
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityLogScreen(
    host: ActivityLogHost,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries by host.entries.collectAsStateWithLifecycle()
    var showClearConfirm by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf<AuditKind?>(null) }
    val fmt = remember { SimpleDateFormat("MMM d HH:mm:ss", Locale.US) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text("Activity Log", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("activity_log_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { showClearConfirm = true },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("activity_log_clear_button"),
                    ) {
                        Text("Clear")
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
                .padding(horizontal = JarvisSpacing.md)
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(vertical = JarvisSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
        ) {
            item {
                Text(
                    "Codes and outcomes only. No OTPs, passwords, raw messages, or GPS coordinates are stored here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = JarvisSpacing.xs),
                )
            }
            if (selectedFilter != null) {
                item {
                    OutlinedButton(
                        onClick = {
                            selectedFilter = null
                            host.refresh(null)
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Showing ${selectedFilter?.name} · Tap to show all")
                    }
                }
            }
            if (entries.isEmpty()) {
                item {
                    Text(
                        "No activity entries recorded yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = JarvisSpacing.md),
                    )
                }
            }
            items(entries, key = { it.id }) { e ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(JarvisSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(e.kind.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(fmt.format(Date(e.timeEpochMs)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("${e.summaryCode} · ${e.outcome}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        Text("source=${e.source}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear activity log?") },
            text = { Text("This permanently deletes all recorded audit entries on this phone.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        host.deleteAllConfirmed()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("activity_log_confirm_clear"),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Mp3LayerConsoleScreen(
    host: Mp3ConsoleHost,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cards by host.cards.collectAsStateWithLifecycle()
    val feedback by host.feedbackBanner.collectAsStateWithLifecycle()
    var confirmDangerCard by remember { mutableStateOf<LayerConsoleCardUi?>(null) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text("Layer Console", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("layer_console_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = host::refresh, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Refresh")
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
                .padding(horizontal = JarvisSpacing.md)
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(vertical = JarvisSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
        ) {
            if (!feedback.isNullOrBlank()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(JarvisSpacing.sm),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(feedback.orEmpty(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = host::dismissFeedback, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }
            items(cards, key = { it.id.name }) { card ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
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
                            Text(card.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                            val badge = when {
                                !card.available -> "LOCKED"
                                card.enabled -> "ON"
                                else -> "OFF"
                            }
                            Text(
                                badge,
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    !card.available -> MaterialTheme.colorScheme.error
                                    card.enabled -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        Text(card.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!card.unavailableReason.isNullOrBlank()) {
                            Text(card.unavailableReason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                        Text(card.statusSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        card.detailLines.forEach { line ->
                            Text(line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                            modifier = Modifier.padding(top = JarvisSpacing.xs),
                        ) {
                            card.primaryActionLabel?.let { lbl ->
                                OutlinedButton(
                                    onClick = { host.runAction(card.id, "primary") },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("console_primary_${card.id.name.lowercase()}"),
                                ) { Text(lbl) }
                            }
                            card.secondaryActionLabel?.let { lbl ->
                                OutlinedButton(
                                    onClick = { host.runAction(card.id, "secondary") },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("console_secondary_${card.id.name.lowercase()}"),
                                ) { Text(lbl) }
                            }
                            card.dangerActionLabel?.let { lbl ->
                                Button(
                                    onClick = { confirmDangerCard = card },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("console_danger_${card.id.name.lowercase()}"),
                                ) { Text(lbl) }
                            }
                        }
                    }
                }
            }
        }
    }

    confirmDangerCard?.let { card ->
        AlertDialog(
            onDismissRequest = { confirmDangerCard = null },
            title = { Text("Confirm ${card.dangerActionLabel}") },
            text = { Text("This RED action requires your tap approval: ${card.title}.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDangerCard = null
                        host.runAction(card.id, "danger")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("console_danger_confirm"),
                ) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDangerCard = null }) { Text("Cancel") }
            },
        )
    }
}

private fun layerDisplayName(id: LayerId): String = when (id) {
    LayerId.PRAYER -> "Prayer, Focus & Routines"
    LayerId.ORGANIZER -> "Storage, Photos & Recycle Bin"
    LayerId.NOTIFICATIONS -> "Notifications, Scam Shield & Replies"
    LayerId.SCREEN_CONTROL -> "Guarded Screen Control"
    LayerId.LEDGER -> "Personal Ledger & Promises"
    LayerId.HEALTH -> "Offline Health & Motion"
    LayerId.LOCATION -> "Private Places (Location)"
    LayerId.MEMORY -> "Conversation & Long-Term Memory"
    LayerId.PROACTIVE -> "Learned Routines & Travel Alerts"
    LayerId.PHONE_DOCTOR -> "Phone Doctor"
    LayerId.PAPER_READER -> "Paper Reader (OCR)"
    LayerId.COMPANION_CHECKIN -> "Companion Check-ins"
    LayerId.EMERGENCY_THEFT -> "Theft Detection"
    LayerId.EMERGENCY_DANGER -> "Danger Detection (Jogging-Test Locked)"
    LayerId.REMOTE_CONTROL -> "Remote Control (Needs 2FA Sign-In)"
}
