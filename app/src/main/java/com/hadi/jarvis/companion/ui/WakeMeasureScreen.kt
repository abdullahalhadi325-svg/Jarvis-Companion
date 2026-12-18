package com.hadi.jarvis.companion.ui

import android.Manifest
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hadi.jarvis.companion.R
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WakeMeasureScreen(
    host: WakeMeasureHost,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by host.state.collectAsStateWithLifecycle()

    var hasMic by remember { mutableStateOf(hasPermission(context, Manifest.permission.RECORD_AUDIO)) }
    var hasNotif by remember { mutableStateOf(checkNotificationPermission(context)) }
    var hasOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMic = hasPermission(context, Manifest.permission.RECORD_AUDIO)
                hasNotif = checkNotificationPermission(context)
                hasOverlay = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMic = granted || hasPermission(context, Manifest.permission.RECORD_AUDIO)
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        hasNotif = checkNotificationPermission(context)
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        hasMic = hasPermission(context, Manifest.permission.RECORD_AUDIO)
        hasNotif = checkNotificationPermission(context)
        hasOverlay = Settings.canDrawOverlays(context)
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text("Clear journey log?") },
            text = {
                Text("This permanently deletes all saved wake measurement events, 50-call counters, false-wake watch records, latency samples, and battery logs.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirmDialog = false
                        host.clearJourneyLog()
                    },
                    modifier = Modifier.testTag("confirm_clear_journey_log"),
                ) {
                    Text("Clear log", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.wake_measure_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("wake_measure_back_button"),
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
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.md),
        ) {
            // Big honest state header + Start/Stop
            item {
                val readyColor = when (uiState.readiness) {
                    WakeReadinessUi.READY -> MaterialTheme.colorScheme.primary
                    WakeReadinessUi.NOT_READY,
                    WakeReadinessUi.NOT_READY_RECREATING -> MaterialTheme.colorScheme.error
                    WakeReadinessUi.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                WakeSectionCard {
                    Text(
                        text = uiState.readiness.label,
                        style = MaterialTheme.typography.headlineLarge,
                        color = readyColor,
                        modifier = Modifier.testTag("wake_readiness_banner"),
                    )
                    Text(
                        text = "KWS model (kws-gigaspeech): ${uiState.kwsModelStatusText}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (uiState.kwsModelReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                    if (!uiState.kwsModelReady) {
                        Text(
                            text = "Verified kws-gigaspeech model required. Download or import + verify SHA-256 on the Speech Spike screen first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    uiState.statusNote?.let { note ->
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    uiState.errorMessage?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    val canStop = uiState.isListening || uiState.isStarting
                    val canStart = hasMic && hasNotif && uiState.kwsModelReady && !canStop
                    Button(
                        onClick = {
                            if (canStop) {
                                host.stopListening()
                            } else {
                                host.startListening()
                            }
                        },
                        enabled = canStop || canStart,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (canStop) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            contentColor = if (canStop) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("wake_start_stop_button"),
                    ) {
                        Text(
                            when {
                                uiState.isListening -> "Stop listening"
                                uiState.isStarting -> "Stop (starting...)"
                                else -> "Start listening"
                            },
                        )
                    }
                    if (!uiState.isListening && !uiState.isStarting && !canStart) {
                        val reason = when {
                            !hasMic -> "Start disabled: Microphone permission is Off."
                            !hasNotif -> "Start disabled: Notifications permission/setting is Off (required for microphone foreground service notice)."
                            else -> "Start disabled: Verified KWS model required (check Speech Spike screen)."
                        }
                        Text(
                            text = reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            // Honest permission states
            item {
                WakeSectionCard {
                    Text(
                        text = "Permissions",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    PermissionRow(
                        label = "Microphone (RECORD_AUDIO)",
                        granted = hasMic,
                        buttonLabel = "Request mic",
                        testTag = "wake_req_mic_button",
                        onAction = {
                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                    )
                    PermissionRow(
                        label = "Notifications (POST_NOTIFICATIONS)",
                        granted = hasNotif,
                        buttonLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "Request notif" else "Notif settings",
                        testTag = "wake_req_notif_button",
                        onAction = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                                settingsLauncher.launch(intent)
                            }
                        },
                    )
                    PermissionRow(
                        label = "Overlay (SYSTEM_ALERT_WINDOW)",
                        granted = hasOverlay,
                        buttonLabel = "Overlay settings",
                        testTag = "wake_req_overlay_button",
                        onAction = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}"),
                            )
                            settingsLauncher.launch(intent)
                        },
                    )
                    if (!hasOverlay) {
                        Text(
                            text = "Overlay is Off: wake detections still count and log with orb_shown=false (latency absent).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Session mode + Environment + Threshold
            item {
                WakeSectionCard {
                    Text(
                        text = "Session Mode & Environment",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = when {
                            uiState.isListening -> "Session mode (locked while listening)"
                            uiState.isStarting -> "Session mode (locked while starting)"
                            else -> "Choose session mode before starting:"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    ) {
                        WakeModeUi.entries.forEach { mode ->
                            FilterChip(
                                selected = uiState.selectedMode == mode,
                                enabled = !uiState.isListening && !uiState.isStarting,
                                onClick = { host.selectMode(mode) },
                                label = { Text(mode.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wake_mode_${mode.name.lowercase()}"),
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    Text(
                        text = "Environment label (can change mid-session):",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    ) {
                        WakeEnvUi.entries.forEach { env ->
                            FilterChip(
                                selected = uiState.selectedEnv == env,
                                onClick = { host.selectEnvironment(env) },
                                label = { Text(env.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wake_env_${env.name.lowercase()}"),
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = String.format(Locale.US, "KWS keywordsThreshold: %.2f", uiState.threshold),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (uiState.isThresholdLocked) {
                            Text(
                                text = "LOCKED (50-call)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Slider(
                        value = uiState.threshold,
                        onValueChange = { raw ->
                            val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.05f, 0.60f)
                            host.updateThreshold(snapped)
                        },
                        valueRange = 0.05f..0.60f,
                        steps = 10,
                        enabled = !uiState.isThresholdLocked && !uiState.isStarting,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wake_threshold_slider"),
                    )
                    Text(
                        text = when {
                            uiState.isThresholdLocked ->
                                "Threshold is locked for this 50-call session. Stop listening to change threshold."
                            uiState.isListening ->
                                "Changing threshold recreates the KWS spotter with the new keywordsThreshold and logs old -> new."
                            else ->
                                "Threshold changes while stopped are saved for the next listening start."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 50-call breakdown card
            item {
                WakeSectionCard {
                    Text(
                        text = "Detection 50-Call Progress (15 / 15 / 10 / 10)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Gate total (excludes pocket): detected=${uiState.gateDetectedTotal}/${uiState.gateTargetTotal}, missed=${uiState.gateMissedTotal}, completed=${uiState.gateCompletedTotal}/${uiState.gateTargetTotal}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    uiState.envCounters.forEach { counter ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = counter.env.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = buildString {
                                    append("det=${counter.detected}, miss=${counter.missed} / ${counter.target}")
                                    if (counter.overTarget) append(" [over target]")
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = if (counter.overTarget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = "Pocket (excluded from gate): det=${uiState.pocketDetected}, miss=${uiState.pocketMissed}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = host::markMiss,
                        enabled = uiState.isListening,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("wake_mark_miss_button"),
                    ) {
                        Text("Mark miss (${uiState.selectedEnv.label})")
                    }
                }
            }

            // False-wake watch card
            item {
                WakeSectionCard {
                    Text(
                        text = "False-Wake Watch",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "False wakes: ${uiState.falseWakeCount} (near-miss labeled: ${uiState.nearMissCount})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Watch elapsed: ${uiState.watchElapsedText} | Rate: ${uiState.falseWakeRateText}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Near-miss word intentionally spoken (label only, no transcript)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f).padding(end = JarvisSpacing.xs),
                        )
                        Switch(
                            checked = uiState.nearMissIntentional,
                            onCheckedChange = host::setNearMissIntentional,
                            modifier = Modifier.testTag("wake_near_miss_switch"),
                        )
                    }
                    OutlinedButton(
                        onClick = host::markFalseWake,
                        enabled = uiState.isListening,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("wake_mark_false_button"),
                    ) {
                        Text("Mark false wake")
                    }
                }
            }

            // Threshold tuning comparison table
            if (uiState.thresholdRows.isNotEmpty() || uiState.selectedMode == WakeModeUi.THRESHOLD_TUNING) {
                item {
                    WakeSectionCard {
                        Text(
                            text = "Per-Threshold Comparison",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (uiState.thresholdRows.isEmpty()) {
                            Text(
                                text = "No threshold samples recorded yet. Test at least 3 thresholds here before picking one for the 50-call gate.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            uiState.thresholdRows.forEach { row ->
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "thr=%.2f -> det=%d | miss=%d | false=%d",
                                        row.threshold,
                                        row.detected,
                                        row.missed,
                                        row.falseWakes,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            // Wake-to-orb live latency card
            item {
                WakeSectionCard {
                    Text(
                        text = "Wake-to-Orb Latency (Single Clock: System.nanoTime)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = uiState.latencyScopeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Cold (first detection per start): ${uiState.coldLatencyText}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Warm (later detections): ${uiState.warmLatencyText}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Measured as t_orb_first_frame - t_kws_callback; excludes speech start time which cannot be measured.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Battery panel
            item {
                WakeSectionCard {
                    Text(
                        text = "Battery Run Panel",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    ) {
                        BatteryKindUi.entries.forEach { kind ->
                            FilterChip(
                                selected = uiState.batteryKind == kind,
                                enabled = !uiState.batteryActive,
                                onClick = { host.selectBatteryKind(kind) },
                                label = { Text(kind.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("wake_battery_kind_${kind.name.lowercase()}"),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                    ) {
                        Button(
                            onClick = host::startBatterySession,
                            enabled = !uiState.batteryActive,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("wake_battery_start_button"),
                        ) {
                            Text("Start battery session")
                        }
                        OutlinedButton(
                            onClick = host::endBatterySession,
                            enabled = uiState.batteryActive,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("wake_battery_end_button"),
                        ) {
                            Text("End battery session")
                        }
                    }

                    if (uiState.batteryChargingWarning) {
                        Text(
                            text = "WARNING: Charging is active. A charging run is NOT a valid drain measurement.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        text = uiState.batterySummaryText,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Export + Journey Log controls
            item {
                WakeSectionCard {
                    Text(
                        text = "Journey Log & Plain-Text Export",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Persisted in app-private storage across process death. Contains zero audio and zero transcripts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val text = host.formattedExportSummary()
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Jarvis Wake Summary", text))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("wake_copy_summary_button"),
                        ) {
                            Text("Copy summary")
                        }
                        OutlinedButton(
                            onClick = {
                                val text = host.formattedExportSummary()
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Jarvis Wake Measure Summary")
                                    putExtra(Intent.EXTRA_TEXT, text)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share Wake Summary"))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("wake_share_summary_button"),
                        ) {
                            Text("Share summary")
                        }
                    }

                    OutlinedButton(
                        onClick = { showClearConfirmDialog = true },
                        enabled = uiState.hasJourneyRecords && !uiState.isListening && !uiState.isStarting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("wake_clear_log_button"),
                    ) {
                        Text("Clear log")
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    if (uiState.recentEventLines.isEmpty()) {
                        Text(
                            text = "No journey events recorded yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs)) {
                            uiState.recentEventLines.forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    buttonLabel: String,
    testTag: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = JarvisSpacing.xs)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (granted) "On" else "Off",
                style = MaterialTheme.typography.labelLarge,
                color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
        OutlinedButton(
            onClick = onAction,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag(testTag),
        ) {
            Text(buttonLabel)
        }
    }
}

@Composable
private fun WakeSectionCard(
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

private fun hasPermission(context: Context, permission: String): Boolean =
    context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private fun checkNotificationPermission(context: Context): Boolean {
    val nm = context.getSystemService(NotificationManager::class.java)
    val osEnabled = nm?.areNotificationsEnabled() ?: true
    if (!osEnabled) return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
    } else {
        true
    }
}
