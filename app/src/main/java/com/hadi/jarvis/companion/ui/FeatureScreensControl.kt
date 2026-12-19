package com.hadi.jarvis.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hadi.jarvis.companion.ui.theme.GlassBadge
import com.hadi.jarvis.companion.ui.theme.GlassCard
import com.hadi.jarvis.companion.ui.theme.GlassEmptyState
import com.hadi.jarvis.companion.ui.theme.GlassPillButton
import com.hadi.jarvis.companion.ui.theme.GlassSectionHeader
import com.hadi.jarvis.companion.ui.theme.GlassStatusChip
import com.hadi.jarvis.companion.ui.theme.JarvisColors
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing

@Composable
fun NotificationsFeatureScreen(
    state: NotificationsUiState,
    onNavigateBack: () -> Unit,
    onAddAllowedApp: (String) -> Unit,
    onRemoveAllowedApp: (String) -> Unit,
    onAddRule: (String, String) -> Unit,
    onDeleteRule: (String) -> Unit,
    onOpenPermissionWizard: () -> Unit,
) {
    var appDraft by remember { mutableStateOf("") }
    var rulePkg by remember { mutableStateOf("") }
    var ruleTpl by remember { mutableStateOf("") }

    FeatureDetailScaffold(
        title = "Notifications",
        subtitle = "Allowlist triage, scam shield & standing replies",
        onNavigateBack = onNavigateBack,
    ) {
        GlassCard(accentBorder = state.listenerConnected, errorBorder = !state.listenerConnected) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.listenerConnected) "Notification Guard connected" else "Notification Access is Off",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(state.quietHoursNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                GlassBadge(
                    text = if (state.listenerConnected) "Active" else "Off",
                    color = if (state.listenerConnected) JarvisColors.StatusActive else JarvisColors.Error,
                )
            }
            if (!state.listenerConnected) {
                GlassPillButton(label = "Open permission setup", accent = true, onClick = onOpenPermissionWizard)
            }
            Text(
                text = "Scam warnings: ${state.scamWarningCount} (false flags: ${state.falseScamCount})",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.AccentGoldSoft,
            )
        }

        GlassSectionHeader(title = "Allowed apps (default empty)")
        GlassCard {
            GlassInputField(value = appDraft, onValueChange = { appDraft = it }, label = "Package name")
            GlassPillButton(
                label = "Allow app",
                icon = JarvisIcons.Plus,
                onClick = {
                    if (appDraft.isNotBlank()) {
                        onAddAllowedApp(appDraft)
                        appDraft = ""
                    }
                },
            )
        }
        if (state.allowedPackages.isEmpty()) {
            GlassEmptyState(
                icon = JarvisIcons.Bell,
                title = "Zero apps allowed by default",
                description = "For privacy, Jarvis reads notifications only from packages you explicitly add above.",
            )
        } else {
            state.allowedPackages.forEach { pkg ->
                GlassCard(contentPadding = PaddingValues(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(pkg, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        GlassStatusChip(label = "Remove", onClick = { onRemoveAllowedApp(pkg) })
                    }
                }
            }
        }

        GlassSectionHeader(title = "Standing reply rules")
        GlassCard {
            GlassInputField(value = rulePkg, onValueChange = { rulePkg = it }, label = "App package | allowed senders (comma separated)")
            GlassInputField(value = ruleTpl, onValueChange = { ruleTpl = it }, label = "Bangla reply template")
            GlassPillButton(
                label = "Add standing rule",
                accent = true,
                onClick = {
                    if (ruleTpl.isNotBlank()) {
                        onAddRule(rulePkg, ruleTpl)
                        rulePkg = ""
                        ruleTpl = ""
                    }
                },
            )
        }
        state.standingRules.forEach { rule ->
            GlassCard(contentPadding = PaddingValues(14.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rule.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(rule.replyTemplate, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onDeleteRule(rule.id) }) {
                        Icon(JarvisIcons.Trash, contentDescription = "Delete rule", tint = JarvisColors.Error, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun ScreenControlFeatureScreen(
    state: ScreenControlUiState,
    onNavigateBack: () -> Unit,
    onAddAllowedApp: (String) -> Unit,
    onToggleRecording: () -> Unit,
    onEmergencyStop: () -> Unit,
    onResetStop: () -> Unit,
    onOpenPermissionWizard: () -> Unit,
) {
    var appDraft by remember { mutableStateOf("") }
    FeatureDetailScaffold(
        title = "Screen Control",
        subtitle = "Guarded routines, hard blocklist & emergency stop",
        onNavigateBack = onNavigateBack,
    ) {
        GlassCard(errorBorder = state.emergencyStopped, accentBorder = !state.emergencyStopped && state.accessibilityConnected) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.emergencyStopped) "Emergency Stop Engaged" else if (state.accessibilityConnected) "Accessibility Service Ready" else "Accessibility Service Off",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (state.emergencyStopped) JarvisColors.Error else MaterialTheme.colorScheme.onSurface,
                    )
                    Text("12-step / 60s safety budget · instant OTP stop", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                GlassBadge(
                    text = if (state.emergencyStopped) "STOPPED" else if (state.accessibilityConnected) "Ready" else "Off",
                    color = if (state.emergencyStopped) JarvisColors.Error else JarvisColors.AccentGold,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                GlassPillButton(label = "Emergency Stop", icon = JarvisIcons.Stop, danger = true, onClick = onEmergencyStop, modifier = Modifier.weight(1f))
                if (state.emergencyStopped) {
                    GlassPillButton(label = "Reset", onClick = onResetStop, modifier = Modifier.weight(1f))
                } else if (!state.accessibilityConnected) {
                    GlassPillButton(label = "Setup", accent = true, onClick = onOpenPermissionWizard, modifier = Modifier.weight(1f))
                }
            }
        }

        GlassSectionHeader(title = "Permanently blocked (Red fence)")
        GlassCard {
            state.blockedCategories.forEach { cat ->
                Text("• $cat", style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextSecondary)
            }
        }

        GlassSectionHeader(title = "Allowed routine apps")
        GlassCard {
            GlassInputField(value = appDraft, onValueChange = { appDraft = it }, label = "Package name")
            GlassPillButton(
                label = "Allow package",
                icon = JarvisIcons.Plus,
                onClick = {
                    if (appDraft.isNotBlank()) {
                        onAddAllowedApp(appDraft)
                        appDraft = ""
                    }
                },
            )
            if (state.allowedApps.isNotEmpty()) {
                state.allowedApps.forEach { pkg ->
                    Text("• $pkg", style = MaterialTheme.typography.bodySmall, color = JarvisColors.AccentGoldSoft)
                }
            }
        }

        GlassSectionHeader(title = "Teach-by-showing routines")
        GlassCard {
            GlassPillButton(
                label = if (state.recordingSkill) "Stop & save routine draft" else "Start routine recorder",
                accent = !state.recordingSkill,
                danger = state.recordingSkill,
                onClick = onToggleRecording,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.savedSkills.isEmpty()) {
                Text("No saved skills yet. Banking/OTP screens always stop recording.", style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextMuted)
            } else {
                state.savedSkills.forEach { s ->
                    Text("• $s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
fun EmergencyFeatureScreen(
    state: EmergencyUiState,
    onNavigateBack: () -> Unit,
    onSetBackupContact: (String) -> Unit,
    onSetArmed: (Boolean) -> Unit,
    onSetSensitivity: (Float) -> Unit,
    onEngageKillSwitch: () -> Unit,
    onOpenDeviceAdmin: () -> Unit,
) {
    var contactDraft by remember { mutableStateOf("") }
    FeatureDetailScaffold(
        title = "Emergency",
        subtitle = "Anti-theft guard, safety gates & remote kill switch",
        onNavigateBack = onNavigateBack,
    ) {
        GlassCard(accentBorder = state.armed) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Anti-theft guard", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("Backup: ${state.maskedBackupContact} · Offline queue: ${state.offlineQueueCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = state.armed,
                    onCheckedChange = onSetArmed,
                    colors = SwitchDefaults.colors(checkedThumbColor = JarvisColors.OnAccent, checkedTrackColor = JarvisColors.AccentGold),
                )
            }
            Text(state.limitsNote, style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextMuted)
            Text("Theft trigger sensitivity (${(state.theftSensitivity * 100).toInt()}%)", style = MaterialTheme.typography.labelMedium, color = JarvisColors.TextSecondary)
            Slider(
                value = state.theftSensitivity,
                onValueChange = onSetSensitivity,
                valueRange = 0.2f..1f,
                colors = SliderDefaults.colors(thumbColor = JarvisColors.AccentGold, activeTrackColor = JarvisColors.AccentGold),
            )
        }

        GlassSectionHeader(title = "Backup contact (masked)")
        GlassCard {
            GlassInputField(value = contactDraft, onValueChange = { contactDraft = it }, label = "Phone number (stored masked)")
            GlassPillButton(
                label = "Save backup contact",
                accent = true,
                onClick = {
                    if (contactDraft.isNotBlank()) {
                        onSetBackupContact(contactDraft)
                        contactDraft = ""
                    }
                },
            )
        }

        GlassSectionHeader(title = "Optional Device Admin lock")
        GlassCard {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Instant screen lock", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(if (state.deviceAdminEnabled) "Enabled (force-lock only)" else "Not enabled (optional opt-in)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!state.deviceAdminEnabled) {
                    GlassPillButton(label = "Enable", onClick = onOpenDeviceAdmin)
                } else {
                    GlassBadge(text = "Active", color = JarvisColors.StatusActive)
                }
            }
        }

        GlassSectionHeader(title = "Honest gate status")
        GlassCard(errorBorder = true) {
            Text("Danger detection", style = MaterialTheme.typography.titleSmall, color = JarvisColors.Error)
            Text(state.dangerLockedReason ?: "Unlocked", style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextSecondary)
            Text("Remote control", style = MaterialTheme.typography.titleSmall, color = JarvisColors.Error)
            Text(state.remoteControlStatus, style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextSecondary)
            GlassPillButton(label = "Engage remote kill switch", danger = true, onClick = onEngageKillSwitch)
        }
    }
}

@Composable
fun DoctorFeatureScreen(
    state: DoctorUiState,
    onNavigateBack: () -> Unit,
    onRunCheck: () -> Unit,
    onToggleTravelAlerts: (Boolean) -> Unit,
) {
    FeatureDetailScaffold(
        title = "Phone Doctor",
        subtitle = "Rule-based diagnostics & Android 10 honest limits",
        onNavigateBack = onNavigateBack,
    ) {
        GlassCard(accentBorder = true) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Free storage", style = MaterialTheme.typography.labelSmall, color = JarvisColors.TextSecondary)
                    Text("${state.freeMb / 1024} GB", style = MaterialTheme.typography.headlineSmall, color = JarvisColors.AccentGold)
                }
                Column {
                    Text("Jarvis RAM", style = MaterialTheme.typography.labelSmall, color = JarvisColors.TextSecondary)
                    Text("${state.appRamMb} MB", style = MaterialTheme.typography.headlineSmall, color = JarvisColors.TextPrimary)
                }
                Column {
                    Text("Battery", style = MaterialTheme.typography.labelSmall, color = JarvisColors.TextSecondary)
                    Text(
                        text = if (state.batteryPct >= 0) "${state.batteryPct}%" else "—",
                        style = MaterialTheme.typography.headlineSmall,
                        color = JarvisColors.TextPrimary,
                    )
                }
            }
            if (state.batteryTempC > 0f) {
                Text("Battery temp: ${state.batteryTempC}°C", style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextSecondary)
            }
            Text(state.jarvisCostLine, style = MaterialTheme.typography.bodySmall, color = JarvisColors.AccentGoldSoft)
            GlassPillButton(label = "Run check now", icon = JarvisIcons.Refresh, accent = true, onClick = onRunCheck)
        }

        GlassCard {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Offline travel alerts", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("Uses historical averages ('usually'), never live traffic", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = state.travelAlertsEnabled,
                    onCheckedChange = onToggleTravelAlerts,
                    colors = SwitchDefaults.colors(checkedThumbColor = JarvisColors.OnAccent, checkedTrackColor = JarvisColors.AccentGold),
                )
            }
        }

        GlassSectionHeader(title = "Findings")
        if (state.findings.isEmpty()) {
            GlassEmptyState(
                icon = JarvisIcons.Doctor,
                title = "All clear right now",
                description = "No storage or memory anomalies detected in Jarvis app scope.",
            )
        } else {
            state.findings.forEach { f ->
                GlassCard(contentPadding = PaddingValues(12.dp)) {
                    Text(f, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }

        GlassSectionHeader(title = "Honest Android 10 limits")
        GlassCard {
            state.honestLimits.forEach { limit ->
                Text("• $limit", style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextMuted)
            }
        }
    }
}
