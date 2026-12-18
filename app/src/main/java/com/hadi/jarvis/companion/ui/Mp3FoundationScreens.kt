package com.hadi.jarvis.companion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHubScreen(
    onNavigateBack: () -> Unit,
    onOpenOnlineBrain: () -> Unit,
    onOpenLayers: () -> Unit,
    onOpenPermissionWizard: () -> Unit,
    onOpenActivityLog: () -> Unit,
    onOpenLayerConsole: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = listOf(
        Triple("Online Brain & API Keys", "Gemini, OpenRouter, Groq keys, model chips, and tool fences", "settings_online_brain_button") to onOpenOnlineBrain,
        Triple("Assistant Layers", "Enable or disable prayer, organizer, notify, screen, ledger, health, doctor, and safety layers", "settings_layers_button") to onOpenLayers,
        Triple("Layer Console", "Inspect live status and run local actions for all Mega Packet 3 layers", "settings_layer_console_button") to onOpenLayerConsole,
        Triple("Permission Wizard", "Real system permission state, Huawei EMUI launch, and Android 13+ restricted settings guides", "settings_wizard_button") to onOpenPermissionWizard,
        Triple("Activity Log", "Codes-and-counts audit trail of layer changes, tool actions, replies, and safety events", "settings_activity_log_button") to onOpenActivityLog,
    )
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            items(entries) { (meta, action) ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable(onClick = action)
                        .testTag(meta.third),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(JarvisSpacing.md),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs)) {
                            Text(meta.first, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                            Text(meta.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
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
        contentWindowInsets = WindowInsets.safeDrawing,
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
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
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
            items(steps, key = { it.id }) { step ->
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
                            Text(step.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                step.statusLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (step.isGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(step.plainReason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(step.settingsHint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!step.isGranted) {
                            OutlinedButton(
                                onClick = { host.openStepSettings(step.id) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wizard_action_${step.id.lowercase()}"),
                            ) {
                                Text(step.actionLabel)
                            }
                        }
                    }
                }
            }
        }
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
        contentWindowInsets = WindowInsets.safeDrawing,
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
        contentWindowInsets = WindowInsets.safeDrawing,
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
