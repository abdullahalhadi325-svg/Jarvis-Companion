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
fun CompanionFeatureScreen(
    state: CompanionUiState,
    onNavigateBack: () -> Unit,
    onSetNudges: (Boolean) -> Unit,
    onSetQuietHours: (Int, Int) -> Unit,
    onSetSensitivity: (Float) -> Unit,
    onAddMemory: (String) -> Unit,
    onDeleteMemory: (String) -> Unit,
) {
    var memoryDraft by remember { mutableStateOf("") }
    FeatureDetailScaffold(
        title = "Companion",
        subtitle = "Offline nudges, quiet hours & memory viewer",
        onNavigateBack = onNavigateBack,
    ) {
        GlassCard(accentBorder = state.nudgesEnabled) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Companion check-ins", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("Strictly offline phrasing · ${state.weeklyNudgeCount} nudges · ${state.llmCallsCount} LLM calls", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = state.nudgesEnabled,
                    onCheckedChange = onSetNudges,
                    colors = SwitchDefaults.colors(checkedThumbColor = JarvisColors.OnAccent, checkedTrackColor = JarvisColors.AccentGold),
                )
            }
            Text("Quiet hours: ${state.quietStartHour}:00 – ${state.quietEndHour}:00", style = MaterialTheme.typography.labelMedium, color = JarvisColors.AccentGoldSoft)
            Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                GlassStatusChip(label = "22:00–06:00", accent = state.quietStartHour == 22, onClick = { onSetQuietHours(22, 6) })
                GlassStatusChip(label = "23:00–07:00", accent = state.quietStartHour == 23, onClick = { onSetQuietHours(23, 7) })
                GlassStatusChip(label = "21:00–05:00", accent = state.quietStartHour == 21, onClick = { onSetQuietHours(21, 5) })
            }
            Text("Annoyance gate sensitivity (${(state.annoyanceSensitivity * 100).toInt()}%)", style = MaterialTheme.typography.labelMedium, color = JarvisColors.TextSecondary)
            Slider(
                value = state.annoyanceSensitivity,
                onValueChange = onSetSensitivity,
                valueRange = 0.1f..1f,
                colors = SliderDefaults.colors(thumbColor = JarvisColors.AccentGold, activeTrackColor = JarvisColors.AccentGold),
            )
        }

        GlassSectionHeader(title = "Local memory (OTP auto-refused)")
        GlassCard {
            GlassInputField(value = memoryDraft, onValueChange = { memoryDraft = it }, label = "Remember a preference or fact")
            GlassPillButton(
                label = "Save memory",
                icon = JarvisIcons.Plus,
                accent = true,
                onClick = {
                    if (memoryDraft.isNotBlank()) {
                        onAddMemory(memoryDraft)
                        memoryDraft = ""
                    }
                },
            )
        }
        if (state.memoryItems.isEmpty()) {
            GlassEmptyState(
                icon = JarvisIcons.Companion,
                title = "Memory is empty",
                description = "Facts you save stay encrypted on-device and never widen safety fences.",
            )
        } else {
            state.memoryItems.forEach { item ->
                GlassCard(contentPadding = PaddingValues(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(item, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onDeleteMemory(item) }) {
                            Icon(JarvisIcons.Trash, contentDescription = "Forget item", tint = JarvisColors.Error, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        GlassSectionHeader(title = "Learned routines (≥7 days data)")
        GlassCard {
            Text(
                text = if (state.learnedProposals.isEmpty()) {
                    "Data span: ${state.dataSpanDays} days. Jarvis waits for at least 7 days before proposing at most 1 routine per week."
                } else {
                    state.learnedProposals.joinToString("\n")
                },
                style = MaterialTheme.typography.bodySmall,
                color = JarvisColors.TextSecondary,
            )
        }
    }
}

@Composable
fun PaperFeatureScreen(
    state: PaperUiState,
    onNavigateBack: () -> Unit,
    onSummarizeText: (String) -> Unit,
    onProbeOcr: () -> Unit,
) {
    var textDraft by remember { mutableStateOf("") }
    FeatureDetailScaffold(
        title = "Paper Reader",
        subtitle = "Offline Bangla/English text summaries & honest OCR state",
        onNavigateBack = onNavigateBack,
    ) {
        GlassCard(errorBorder = !state.ocrInstalled) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Image OCR Engine", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                GlassBadge(text = if (state.ocrInstalled) "Installed" else "Not installed", color = JarvisColors.StatusWarning)
            }
            Text(state.ocrStatusLine, style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextSecondary)
            Text(state.languageLine, style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextMuted)
            GlassPillButton(label = "Check OCR status", onClick = onProbeOcr)
        }

        GlassSectionHeader(title = "Paste or share text (works offline)")
        GlassCard {
            GlassInputField(
                value = textDraft,
                onValueChange = { textDraft = it },
                label = "Paste document text (dates, amounts, phone numbers)",
                singleLine = false,
            )
            GlassPillButton(
                label = "Summarize & extract facts",
                icon = JarvisIcons.Paper,
                accent = true,
                onClick = { onSummarizeText(textDraft) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (!state.lastSummary.isNullOrBlank()) {
            GlassSectionHeader(title = "Summary")
            GlassCard(accentBorder = true) {
                Text(state.lastSummary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                if (state.extractedFacts.isNotEmpty()) {
                    Text("Extracted facts (confirm before saving):", style = MaterialTheme.typography.labelSmall, color = JarvisColors.AccentGoldSoft)
                    state.extractedFacts.forEach { f ->
                        Text("• $f", style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
fun VoiceFeatureScreen(
    state: VoiceUiState,
    onNavigateBack: () -> Unit,
    onSetWakeEnabled: (Boolean) -> Unit,
    onSetKwsThreshold: (Float) -> Unit,
    onSetTtsSpeed: (Float) -> Unit,
    onSetTtsPitch: (Float) -> Unit,
    onSetPttOnly: (Boolean) -> Unit,
    onSetCaptions: (Boolean) -> Unit,
    onSetOverlay: (Boolean) -> Unit,
    onReportFalseWake: () -> Unit,
) {
    FeatureDetailScaffold(
        title = "Voice & Wake",
        subtitle = "Keyword spotting, Bangla speech & overlay orb",
        onNavigateBack = onNavigateBack,
    ) {
        GlassCard(accentBorder = state.wakeEnabled) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Wake listening ('Jarvis')", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(if (state.micPermissionGranted) "Microphone granted" else "Microphone permission required", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = state.wakeEnabled,
                    onCheckedChange = onSetWakeEnabled,
                    colors = SwitchDefaults.colors(checkedThumbColor = JarvisColors.OnAccent, checkedTrackColor = JarvisColors.AccentGold),
                )
            }
            Text("Wake sensitivity threshold (${(state.kwsThreshold * 100).toInt()}%)", style = MaterialTheme.typography.labelMedium, color = JarvisColors.TextSecondary)
            Slider(
                value = state.kwsThreshold,
                onValueChange = onSetKwsThreshold,
                valueRange = 0.15f..0.9f,
                colors = SliderDefaults.colors(thumbColor = JarvisColors.AccentGold, activeTrackColor = JarvisColors.AccentGold),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("False wake reports: ${state.falseWakeReports}", style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextMuted)
                GlassPillButton(label = "Report false wake", onClick = onReportFalseWake)
            }
        }

        GlassSectionHeader(title = "Speech & output")
        GlassCard {
            Text("TTS Speed (${"%.2f".format(state.ttsSpeed)}×)", style = MaterialTheme.typography.labelMedium, color = JarvisColors.TextSecondary)
            Slider(
                value = state.ttsSpeed,
                onValueChange = onSetTtsSpeed,
                valueRange = 0.6f..1.6f,
                colors = SliderDefaults.colors(thumbColor = JarvisColors.AccentGold, activeTrackColor = JarvisColors.AccentGold),
            )
            Text("TTS Pitch (${"%.2f".format(state.ttsPitch)}×)", style = MaterialTheme.typography.labelMedium, color = JarvisColors.TextSecondary)
            Slider(
                value = state.ttsPitch,
                onValueChange = onSetTtsPitch,
                valueRange = 0.6f..1.4f,
                colors = SliderDefaults.colors(thumbColor = JarvisColors.AccentGold, activeTrackColor = JarvisColors.AccentGold),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Push-to-talk only", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Switch(checked = state.pushToTalkOnly, onCheckedChange = onSetPttOnly, colors = SwitchDefaults.colors(checkedThumbColor = JarvisColors.OnAccent, checkedTrackColor = JarvisColors.AccentGold))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Live captions", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Switch(checked = state.captionsEnabled, onCheckedChange = onSetCaptions, colors = SwitchDefaults.colors(checkedThumbColor = JarvisColors.OnAccent, checkedTrackColor = JarvisColors.AccentGold))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Floating overlay orb", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Switch(checked = state.overlayEnabled, onCheckedChange = onSetOverlay, colors = SwitchDefaults.colors(checkedThumbColor = JarvisColors.OnAccent, checkedTrackColor = JarvisColors.AccentGold))
            }
        }
    }
}

@Composable
fun BrainsFeatureScreen(
    state: BrainsUiState,
    onNavigateBack: () -> Unit,
    onSetRouterPolicy: (String) -> Unit,
    onOpenOnlineBrain: () -> Unit,
    onOpenModels: () -> Unit,
) {
    FeatureDetailScaffold(
        title = "Brains & Policy",
        subtitle = "Local-first routing, online keys & Muse oversight",
        onNavigateBack = onNavigateBack,
    ) {
        GlassCard(accentBorder = true) {
            Text("Routing policy", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                listOf("Privacy-first", "Speed", "Battery").forEach { pol ->
                    GlassStatusChip(label = pol, accent = state.routerPolicy == pol, onClick = { onSetRouterPolicy(pol) })
                }
            }
            Text(state.localRouterStatus, style = MaterialTheme.typography.bodySmall, color = JarvisColors.TextSecondary)
            Text(state.sensitiveRuleNote, style = MaterialTheme.typography.bodySmall, color = JarvisColors.AccentGoldSoft)
            Row(horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs)) {
                GlassPillButton(label = "Local models", accent = true, onClick = onOpenModels, modifier = Modifier.weight(1f))
                GlassPillButton(label = "Online keys", onClick = onOpenOnlineBrain, modifier = Modifier.weight(1f))
            }
        }

        GlassSectionHeader(title = "Online failover providers")
        GlassCard {
            GlassBadge(
                text = if (state.onlineMasterEnabled) "Failover enabled" else "Offline only",
                color = if (state.onlineMasterEnabled) JarvisColors.StatusInfo else JarvisColors.StatusActive,
            )
            state.providerSummary.forEach { line ->
                Text("• $line", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
        }

        GlassSectionHeader(title = "Muse oversight (fenced)")
        GlassCard {
            Text(state.museOversightStatus, style = MaterialTheme.typography.bodySmall, color = JarvisColors.AccentGoldSoft)
            Text(
                text = "Muse can audit reports and send fenced commands only. Permanent delete and money always require owner finger tap.",
                style = MaterialTheme.typography.bodySmall,
                color = JarvisColors.TextMuted,
            )
        }

        if (state.museAuditEntries.isNotEmpty()) {
            GlassSectionHeader(title = "Recent audit log")
            state.museAuditEntries.take(8).forEach { entry ->
                GlassCard(contentPadding = PaddingValues(12.dp)) {
                    Text(entry, style = MaterialTheme.typography.labelSmall, color = JarvisColors.TextSecondary)
                }
            }
        }
    }
}
