package com.hadi.jarvis.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.ui.theme.GlassBadge
import com.hadi.jarvis.companion.ui.theme.GlassCard
import com.hadi.jarvis.companion.ui.theme.GlassEmptyState
import com.hadi.jarvis.companion.ui.theme.GlassPillButton
import com.hadi.jarvis.companion.ui.theme.GlassStatusChip
import com.hadi.jarvis.companion.ui.theme.JarvisColors
import com.hadi.jarvis.companion.ui.theme.JarvisRadius
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing

@Composable
fun ConsoleScreen(
    messages: List<ConsoleMessageUi>,
    controllerState: JarvisState,
    pendingConfirmation: ConfirmationPromptUi?,
    onSendCommand: (String) -> Unit,
    onClearHistory: () -> Unit,
    onTalkClick: () -> Unit,
    onStopClick: () -> Unit,
    onConfirmationAllow: (String) -> Unit,
    onConfirmationCancel: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val imeBottomPx = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)
    val imeVisible = imeBottomPx > 0

    LaunchedEffect(messages.size, imeVisible) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val submit: () -> Unit = {
        val clean = draft.trim()
        if (clean.isNotEmpty()) {
            onSendCommand(clean)
            draft = ""
        }
    }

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
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = JarvisSpacing.xs, bottom = JarvisSpacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Console",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Bangla + English · local-first command center",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (messages.isNotEmpty()) {
                    IconButton(
                        onClick = onClearHistory,
                        modifier = Modifier.testTag("console_clear_button"),
                    ) {
                        Icon(
                            imageVector = JarvisIcons.Trash,
                            contentDescription = "Clear history",
                            tint = JarvisColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Golden quick-command chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = JarvisSpacing.xs),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                FeatureHubCatalog.quickCommands.forEach { cmd ->
                    GlassStatusChip(
                        label = cmd,
                        accent = cmd.startsWith("Emergency"),
                        onClick = { onSendCommand(cmd) },
                    )
                }
            }

            // Conversation stream
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("console_message_list"),
                verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                contentPadding = PaddingValues(vertical = JarvisSpacing.xs),
            ) {
                if (messages.isEmpty()) {
                    item {
                        GlassEmptyState(
                            icon = JarvisIcons.Console,
                            title = "Ready for your command",
                            description = "Ask in Bangla or English. Each reply shows which brain answered (L0, SLM, Local LLM, Online, or Muse) and verifies actions with a receipt.",
                            actionLabel = "Ask next prayer",
                            onAction = { onSendCommand("পরবর্তী নামাজ কখন?") },
                            actionTestTag = "console_empty_cta",
                        )
                    }
                } else {
                    items(messages, key = { it.id }) { msg ->
                        ConsoleBubble(msg)
                    }
                }

                if (pendingConfirmation != null) {
                    item {
                        GlassCard(accentBorder = true) {
                            Text(
                                text = "Confirmation required",
                                style = MaterialTheme.typography.titleSmall,
                                color = JarvisColors.AccentGold,
                            )
                            Text(
                                text = pendingConfirmation.summaryBn,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                            ) {
                                GlassPillButton(
                                    label = "Cancel",
                                    onClick = { onConfirmationCancel(pendingConfirmation.proposalId) },
                                    modifier = Modifier.weight(1f),
                                )
                                GlassPillButton(
                                    label = "Allow",
                                    accent = true,
                                    onClick = { onConfirmationAllow(pendingConfirmation.proposalId) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            // Bottom glass input bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .padding(top = JarvisSpacing.xs)
                    .clip(RoundedCornerShape(JarvisRadius.xl))
                    .background(JarvisColors.GlassBase.copy(alpha = 0.84f))
                    .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(JarvisRadius.xl))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(
                    onClick = if (controllerState is JarvisState.Idle || controllerState is JarvisState.Error) {
                        onTalkClick
                    } else {
                        onStopClick
                    },
                    modifier = Modifier.testTag("console_voice_button"),
                ) {
                    Icon(
                        imageVector = if (controllerState is JarvisState.Idle || controllerState is JarvisState.Error) {
                            JarvisIcons.Mic
                        } else {
                            JarvisIcons.Stop
                        },
                        contentDescription = "Voice input",
                        tint = if (controllerState is JarvisState.Idle) JarvisColors.AccentGold else JarvisColors.Error,
                        modifier = Modifier.size(22.dp),
                    )
                }

                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = {
                        Text(
                            text = "Type command (বাংলা / English)…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = JarvisColors.TextMuted,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisColors.AccentGold.copy(alpha = 0.5f),
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedTextColor = JarvisColors.TextPrimary,
                        unfocusedTextColor = JarvisColors.TextPrimary,
                        cursorColor = JarvisColors.AccentGold,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("console_input"),
                )

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(JarvisColors.AccentGold)
                        .testTag("console_send_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    IconButton(onClick = submit) {
                        Icon(
                            imageVector = JarvisIcons.Send,
                            contentDescription = "Send",
                            tint = JarvisColors.OnAccent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (imeVisible) 8.dp else 16.dp))
        }
    }
}

@Composable
private fun ConsoleBubble(msg: ConsoleMessageUi) {
    val isUser = msg.sender == ConsoleSender.USER
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        GlassCard(
            accentBorder = isUser,
            errorBorder = msg.isError,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            if (!isUser && msg.routerBadge != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassBadge(
                        text = msg.routerBadge.label,
                        color = when (msg.routerBadge) {
                            RouterBadge.L0 -> JarvisColors.StatusActive
                            RouterBadge.SLM -> JarvisColors.StatusInfo
                            RouterBadge.LOCAL_LLM -> JarvisColors.AccentGold
                            RouterBadge.ONLINE -> JarvisColors.StatusWarning
                            RouterBadge.MUSE -> JarvisColors.AccentGoldSoft
                        },
                    )
                    Text(
                        text = msg.timestampLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextMuted,
                    )
                }
            }
            Text(
                text = msg.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (isUser) {
                Text(
                    text = msg.timestampLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextMuted,
                )
            }
            if (!msg.receiptSummary.isNullOrBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = JarvisIcons.Check,
                        contentDescription = null,
                        tint = if (msg.receiptVerified) JarvisColors.StatusActive else JarvisColors.TextMuted,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = msg.receiptSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (msg.receiptVerified) JarvisColors.StatusActive else JarvisColors.TextMuted,
                    )
                }
            }
        }
    }
}
