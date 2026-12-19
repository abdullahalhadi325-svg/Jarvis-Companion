package com.hadi.jarvis.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.hadi.jarvis.companion.ui.theme.GlassStatusChip
import com.hadi.jarvis.companion.ui.theme.JarvisColors
import com.hadi.jarvis.companion.ui.theme.JarvisRadius
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing

@Composable
internal fun FeatureDetailScaffold(
    title: String,
    subtitle: String,
    onNavigateBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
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
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("feature_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = JarvisColors.TextPrimary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (trailing != null) trailing()
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
            ) {
                content()
                Spacer(modifier = Modifier.height(JarvisSpacing.xl))
            }
        }
    }
}

@Composable
internal fun GlassInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, color = JarvisColors.TextSecondary) },
        singleLine = singleLine,
        shape = RoundedCornerShape(JarvisRadius.md),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = JarvisColors.AccentGold,
            unfocusedBorderColor = JarvisColors.GlassBorder,
            focusedTextColor = JarvisColors.TextPrimary,
            unfocusedTextColor = JarvisColors.TextPrimary,
            cursorColor = JarvisColors.AccentGold,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun PrayerFeatureScreen(
    state: PrayerUiState,
    onNavigateBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onAdjustOffset: (String, Int) -> Unit,
    onToggleProtectedWindow: (Boolean) -> Unit,
    onLogQaza: (String) -> Unit,
    onAddRoutine: (String) -> Unit,
) {
    var routineDraft by remember { mutableStateOf("") }
    FeatureDetailScaffold(
        title = "Prayer & Routine",
        subtitle = state.locationNote,
        onNavigateBack = onNavigateBack,
        trailing = {
            Switch(
                checked = state.enabled,
                onCheckedChange = onToggleEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = JarvisColors.OnAccent,
                    checkedTrackColor = JarvisColors.AccentGold,
                ),
            )
        },
    ) {
        GlassCard(accentBorder = true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.hijriApprox.ifBlank { "Hijri date (approx.)" },
                        style = MaterialTheme.typography.titleMedium,
                        color = JarvisColors.AccentGoldSoft,
                    )
                    Text(
                        text = state.exactAlarmNote.ifBlank { "Offline calculation active." },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                GlassBadge(text = "Qaza: ${state.qazaCount}")
            }
            Text(
                text = state.mosqueDisclaimer,
                style = MaterialTheme.typography.bodySmall,
                color = JarvisColors.TextMuted,
            )
        }

        GlassSectionHeader(title = "Today's timetable & offsets")
        state.slots.forEach { slot ->
            GlassCard(
                accentBorder = slot.isNext,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = slot.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (slot.isNext) JarvisColors.AccentGold else MaterialTheme.colorScheme.onSurface,
                            )
                            if (slot.isNext) GlassBadge(text = "Next")
                        }
                        Text(
                            text = "${slot.timeText} · offset ${if (slot.offsetMinutes >= 0) "+" else ""}${slot.offsetMinutes}m",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlassStatusChip(label = "-1m", onClick = { onAdjustOffset(slot.name, -1) })
                        GlassStatusChip(label = "+1m", onClick = { onAdjustOffset(slot.name, 1) })
                        if (slot.name != "Sunrise") {
                            GlassStatusChip(label = "Qaza", onClick = { onLogQaza(slot.name) })
                        }
                    }
                }
            }
        }

        GlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Protected prayer window",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Softly hold non-urgent nudges during prayer time",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.protectedWindowEnabled,
                    onCheckedChange = onToggleProtectedWindow,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = JarvisColors.OnAccent,
                        checkedTrackColor = JarvisColors.AccentGold,
                    ),
                )
            }
        }

        GlassSectionHeader(title = "Safe routines (GREEN only)")
        GlassCard {
            GlassInputField(
                value = routineDraft,
                onValueChange = { routineDraft = it },
                label = "Routine name (e.g. Evening Dhikr)",
            )
            GlassPillButton(
                label = "Add safe routine",
                icon = JarvisIcons.Plus,
                accent = true,
                onClick = {
                    if (routineDraft.isNotBlank()) {
                        onAddRoutine(routineDraft)
                        routineDraft = ""
                    }
                },
            )
        }
        if (state.routines.isEmpty()) {
            GlassEmptyState(
                icon = JarvisIcons.Prayer,
                title = "No custom routines yet",
                description = "Add a safe routine above. Destructive (RED) actions are automatically rejected by the safety fence.",
            )
        } else {
            state.routines.forEach { rt ->
                GlassCard(contentPadding = PaddingValues(14.dp)) {
                    Text(rt, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
fun FocusFeatureScreen(
    state: FocusUiState,
    onNavigateBack: () -> Unit,
    onStartFocus: (String, Int) -> Unit,
    onStopFocus: () -> Unit,
    onAddBlockedApp: (String) -> Unit,
    onRemoveBlockedApp: (String) -> Unit,
) {
    var appDraft by remember { mutableStateOf("") }
    var selectedMin by remember { mutableIntStateOf(25) }
    val progress = if (state.active && state.totalSeconds > 0) {
        (state.remainingSeconds.toFloat() / state.totalSeconds.toFloat()).coerceIn(0f, 1f)
    } else 0f

    FeatureDetailScaffold(
        title = "Focus Mode",
        subtitle = if (state.active) "${state.label} active" else "Deep work & distraction guard",
        onNavigateBack = onNavigateBack,
    ) {
        GlassCard(accentBorder = state.active) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
            ) {
                AnimatedProgressRing(
                    progress = if (state.active) progress else 1f,
                    size = 148.dp,
                    strokeWidth = 8.dp,
                    color = if (state.active) JarvisColors.AccentGold else JarvisColors.OutlineStrong,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val mins = if (state.active) state.remainingSeconds / 60 else selectedMin
                        val secs = if (state.active) state.remainingSeconds % 60 else 0
                        Text(
                            text = "%02d:%02d".format(mins, secs),
                            style = MaterialTheme.typography.headlineMedium,
                            color = JarvisColors.TextPrimary,
                        )
                        Text(
                            text = if (state.active) "Remaining" else "Ready",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.TextSecondary,
                        )
                    }
                }
                if (!state.active) {
                    Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                        listOf(15, 25, 45, 60).forEach { m ->
                            GlassStatusChip(
                                label = "${m}m",
                                accent = selectedMin == m,
                                onClick = { selectedMin = m },
                            )
                        }
                    }
                    GlassPillButton(
                        label = "Start $selectedMin min focus",
                        icon = JarvisIcons.Focus,
                        accent = true,
                        onClick = { onStartFocus("Deep Focus", selectedMin) },
                        modifier = Modifier.fillMaxWidth().testTag("focus_start_button"),
                    )
                } else {
                    GlassPillButton(
                        label = "End focus early",
                        icon = JarvisIcons.Stop,
                        danger = true,
                        onClick = onStopFocus,
                        modifier = Modifier.fillMaxWidth().testTag("focus_stop_button"),
                    )
                }
                Text(
                    text = state.failsafeNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = JarvisColors.TextMuted,
                )
            }
        }

        GlassSectionHeader(title = "Blocked apps (Accessibility guard)")
        GlassCard {
            GlassInputField(
                value = appDraft,
                onValueChange = { appDraft = it },
                label = "Package name (e.g. com.instagram.android)",
            )
            GlassPillButton(
                label = "Add app to blocklist",
                icon = JarvisIcons.Plus,
                onClick = {
                    if (appDraft.isNotBlank()) {
                        onAddBlockedApp(appDraft)
                        appDraft = ""
                    }
                },
            )
        }
        if (state.blockedApps.isEmpty()) {
            GlassEmptyState(
                icon = JarvisIcons.Lock,
                title = "No apps blocked yet",
                description = "Add distracting package names above. During active Focus, Accessibility returns you home safely.",
            )
        } else {
            state.blockedApps.forEach { pkg ->
                GlassCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(pkg, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        GlassStatusChip(label = "Remove", onClick = { onRemoveBlockedApp(pkg) })
                    }
                }
            }
        }

        if (state.sessionHistory.isNotEmpty()) {
            GlassSectionHeader(title = "Session history")
            state.sessionHistory.forEach { line ->
                GlassCard(contentPadding = PaddingValues(12.dp)) {
                    Text(line, style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextSecondary)
                }
            }
        }
    }
}

@Composable
fun OrganizerFeatureScreen(
    state: OrganizerUiState,
    onNavigateBack: () -> Unit,
    onAddReminder: (String) -> Unit,
    onAddNote: (String) -> Unit,
    onDeleteReminder: (String) -> Unit,
    onPruneBin: () -> Unit,
    onScanAppStorage: () -> Unit,
) {
    var reminderDraft by remember { mutableStateOf("") }
    var noteDraft by remember { mutableStateOf("") }
    FeatureDetailScaffold(
        title = "Organizer",
        subtitle = "Free: ${state.freeMb / 1024} GB · Bin: ${state.recycleBinCount} items",
        onNavigateBack = onNavigateBack,
    ) {
        GlassCard {
            Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                GlassIconBadge(icon = JarvisIcons.Organizer)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Scoped storage guard", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(state.storageNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                GlassPillButton(label = "Check storage", onClick = onScanAppStorage, modifier = Modifier.weight(1f))
                GlassPillButton(label = "Prune bin", danger = state.recycleBinCount > 0, onClick = onPruneBin, modifier = Modifier.weight(1f))
            }
        }

        GlassSectionHeader(title = "Reminders")
        GlassCard {
            GlassInputField(value = reminderDraft, onValueChange = { reminderDraft = it }, label = "New reminder")
            GlassPillButton(
                label = "Save reminder",
                icon = JarvisIcons.Plus,
                accent = true,
                onClick = {
                    if (reminderDraft.isNotBlank()) {
                        onAddReminder(reminderDraft)
                        reminderDraft = ""
                    }
                },
            )
        }
        if (state.reminders.isEmpty()) {
            GlassEmptyState(
                icon = JarvisIcons.Bell,
                title = "No reminders saved",
                description = "Add reminders above or say them in the Console.",
            )
        } else {
            state.reminders.forEach { item ->
                GlassCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                            Text(item.meta, style = MaterialTheme.typography.labelSmall, color = JarvisColors.TextMuted)
                        }
                        IconButton(onClick = { onDeleteReminder(item.id) }) {
                            Icon(JarvisIcons.Trash, contentDescription = "Delete reminder", tint = JarvisColors.Error, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        GlassSectionHeader(title = "Quick notes")
        GlassCard {
            GlassInputField(value = noteDraft, onValueChange = { noteDraft = it }, label = "Quick note")
            GlassPillButton(
                label = "Add note",
                onClick = {
                    if (noteDraft.isNotBlank()) {
                        onAddNote(noteDraft)
                        noteDraft = ""
                    }
                },
            )
        }
        state.notes.forEach { note ->
            GlassCard(contentPadding = PaddingValues(14.dp)) {
                Text(note.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(note.meta, style = MaterialTheme.typography.labelSmall, color = JarvisColors.TextMuted)
            }
        }

        GlassSectionHeader(title = "30-day recycle bin")
        if (state.recycleBinItems.isEmpty()) {
            GlassEmptyState(
                icon = JarvisIcons.Trash,
                title = "Recycle bin empty",
                description = "Removed organizer files stay recoverable here for 30 days. Permanent deletion always requires your tap.",
            )
        } else {
            state.recycleBinItems.forEach { entry ->
                GlassCard(contentPadding = PaddingValues(12.dp)) {
                    Text(entry, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
fun LedgerFeatureScreen(
    state: LedgerUiState,
    onNavigateBack: () -> Unit,
    onAddExpense: (String) -> Unit,
    onConfirmPromise: (String) -> Unit,
    onToggleLocation: (Boolean) -> Unit,
    onDeleteAllLedger: () -> Unit,
    onDeleteAllLocation: () -> Unit,
) {
    var entryDraft by remember { mutableStateOf("") }
    var promiseDraft by remember { mutableStateOf("") }
    var confirmDeleteLedger by remember { mutableStateOf(false) }
    var confirmDeleteLocation by remember { mutableStateOf(false) }

    FeatureDetailScaffold(
        title = "Life Ledger",
        subtitle = "Verified BDT totals, promises & private places",
        onNavigateBack = onNavigateBack,
    ) {
        GlassCard(accentBorder = true) {
            Text("Total expenses (local)", style = MaterialTheme.typography.labelMedium, color = JarvisColors.TextSecondary)
            Text(state.totalSummaryBn, style = MaterialTheme.typography.headlineMedium, color = JarvisColors.AccentGold)
            Text(state.healthEstimateNote, style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextMuted)
        }

        GlassSectionHeader(title = "Add expense / note")
        GlassCard {
            GlassInputField(value = entryDraft, onValueChange = { entryDraft = it }, label = "e.g. Tea 40 tk or চা ৪০ টাকা")
            GlassPillButton(
                label = "Save entry",
                icon = JarvisIcons.Plus,
                accent = true,
                onClick = {
                    if (entryDraft.isNotBlank()) {
                        onAddExpense(entryDraft)
                        entryDraft = ""
                    }
                },
            )
        }
        if (state.expenses.isEmpty()) {
            GlassEmptyState(
                icon = JarvisIcons.Ledger,
                title = "No ledger entries yet",
                description = "Log expenses in Bangla or English above. Totals are computed directly on your phone.",
            )
        } else {
            state.expenses.forEach { e ->
                GlassCard(contentPadding = PaddingValues(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(e.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                            Text(e.meta, style = MaterialTheme.typography.labelSmall, color = JarvisColors.TextMuted)
                        }
                        Text(e.amountText, style = MaterialTheme.typography.titleSmall, color = JarvisColors.AccentGoldSoft)
                    }
                }
            }
        }

        GlassSectionHeader(title = "Promises keeper")
        GlassCard {
            GlassInputField(value = promiseDraft, onValueChange = { promiseDraft = it }, label = "Promise to remember")
            GlassPillButton(
                label = "Confirm promise",
                onClick = {
                    if (promiseDraft.isNotBlank()) {
                        onConfirmPromise(promiseDraft)
                        promiseDraft = ""
                    }
                },
            )
            state.confirmedPromises.forEach { p ->
                Text("• $p", style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextPrimary)
            }
        }

        GlassSectionHeader(title = "Private places & sensors")
        GlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Private Places (default OFF)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("Visits stored: ${state.storedVisitsCount} · Raw coordinates stay on phone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = state.locationEnabled,
                    onCheckedChange = onToggleLocation,
                    colors = SwitchDefaults.colors(checkedThumbColor = JarvisColors.OnAccent, checkedTrackColor = JarvisColors.AccentGold),
                )
            }
            Text(state.batteryCostNote, style = MaterialTheme.typography.labelSmall, color = JarvisColors.TextMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                GlassPillButton(label = "Delete ledger", danger = true, onClick = { confirmDeleteLedger = true }, modifier = Modifier.weight(1f))
                GlassPillButton(label = "Delete places", danger = true, onClick = { confirmDeleteLocation = true }, modifier = Modifier.weight(1f))
            }
        }
    }

    if (confirmDeleteLedger) {
        AlertDialog(
            onDismissRequest = { confirmDeleteLedger = false },
            containerColor = JarvisColors.SurfaceElevated,
            title = { Text("Delete all ledger records?", color = JarvisColors.TextPrimary) },
            text = { Text("This RED action permanently removes all local ledger entries.", color = JarvisColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { onDeleteAllLedger(); confirmDeleteLedger = false }) {
                    Text("Delete", color = JarvisColors.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteLedger = false }) { Text("Cancel", color = JarvisColors.TextSecondary) }
            },
        )
    }
    if (confirmDeleteLocation) {
        AlertDialog(
            onDismissRequest = { confirmDeleteLocation = false },
            containerColor = JarvisColors.SurfaceElevated,
            title = { Text("Delete all location visits?", color = JarvisColors.TextPrimary) },
            text = { Text("Removes all private-place visit history stored on this phone.", color = JarvisColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { onDeleteAllLocation(); confirmDeleteLocation = false }) {
                    Text("Delete", color = JarvisColors.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteLocation = false }) { Text("Cancel", color = JarvisColors.TextSecondary) }
            },
        )
    }
}
