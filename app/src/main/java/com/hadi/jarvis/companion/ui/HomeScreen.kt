package com.hadi.jarvis.companion.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import android.os.StatFs
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hadi.jarvis.companion.R
import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.core.ActionReceipt
import com.hadi.jarvis.companion.orb.OrbGeometry
import com.hadi.jarvis.companion.orb.OrbOverlayController
import com.hadi.jarvis.companion.orb.OrbSurfaceView
import com.hadi.jarvis.companion.ui.theme.GlassBadge
import com.hadi.jarvis.companion.ui.theme.GlassCard
import com.hadi.jarvis.companion.ui.theme.GlassIconBadge
import com.hadi.jarvis.companion.ui.theme.GlassPillButton
import com.hadi.jarvis.companion.ui.theme.GlassSectionHeader
import com.hadi.jarvis.companion.ui.theme.GlassStatusChip
import com.hadi.jarvis.companion.ui.theme.JarvisColors
import com.hadi.jarvis.companion.ui.theme.JarvisRadius
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    state: JarvisState,
    caption: String,
    voiceLevel: Float,
    latestReceipt: ActionReceipt?,
    pendingConfirmation: ConfirmationPromptUi?,
    orbController: OrbOverlayController,
    currentMonotonicMs: () -> Long,
    onTalkClick: () -> Unit,
    onTalkPermissionDenied: () -> Unit,
    onStopClick: () -> Unit,
    onSendCommand: (String) -> Unit,
    onConfirmationAllow: (String) -> Unit,
    onConfirmationCancel: (String) -> Unit,
    onModelsClick: () -> Unit,
    onDiagnosticsClick: () -> Unit,
    onSettingsClick: () -> Unit,
    homeDashboard: HomeDashboardUi = HomeDashboardUi(),
    onOpenConsole: () -> Unit = {},
    onOpenFeature: (FeatureId) -> Unit = {},
    onOpenPermissionWizard: () -> Unit = {},
    onDismissWizardBanner: () -> Unit = {},
    onToggleOverlay: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val templates = HomeTextTemplates(
        appTitle = stringResource(R.string.app_name),
        modelsAction = stringResource(R.string.action_models),
        diagnosticsAction = stringResource(R.string.action_diagnostics),
        settingsAction = stringResource(R.string.action_settings),
        talkAction = stringResource(R.string.action_talk),
        stopAction = stringResource(R.string.action_stop),
        commandHint = stringResource(R.string.hint_type_command),
        sendAction = stringResource(R.string.action_send),
        stateIdle = stringResource(R.string.status_idle),
        stateListening = stringResource(R.string.status_listening),
        stateThinking = stringResource(R.string.status_thinking),
        stateWorking = stringResource(R.string.status_working),
        stateConfirming = stringResource(R.string.status_confirming),
        stateSpeaking = stringResource(R.string.status_speaking),
        outcomeVerified = stringResource(R.string.receipt_outcome_verified),
        outcomeUnverified = stringResource(R.string.receipt_outcome_unverified),
        outcomeFailed = stringResource(R.string.receipt_outcome_failed),
        outcomeRefused = stringResource(R.string.receipt_outcome_refused),
        outcomeStopped = stringResource(R.string.receipt_outcome_stopped),
        outcomeHeldLocked = stringResource(R.string.receipt_outcome_held_locked),
        outcomeExpired = stringResource(R.string.receipt_outcome_expired),
        confirmationTitle = stringResource(R.string.confirmation_title),
        confirmationAllow = stringResource(R.string.confirmation_allow),
        confirmationCancel = stringResource(R.string.confirmation_cancel),
        micGranted = stringResource(R.string.mic_permission_granted),
        micNotGranted = stringResource(R.string.mic_permission_not_granted),
        lowStorageWarning = stringResource(R.string.storage_low_warning),
    )

    val statePres = remember(state, templates) {
        HomePresentation.describeState(state, templates)
    }

    var hasRecordPermission by remember {
        mutableStateOf(hasRecordAudioPermission(context))
    }
    var freeStorageBytes by remember { mutableStateOf<Long?>(null) }
    var appSizeBytes by remember { mutableStateOf<Long?>(null) }
    var orbView by remember { mutableStateOf<OrbSurfaceView?>(null) }

    var nowMonoMs by remember(pendingConfirmation?.proposalId) {
        mutableLongStateOf(currentMonotonicMs())
    }
    LaunchedEffect(pendingConfirmation?.proposalId, pendingConfirmation?.expiresAtMonoMs) {
        if (pendingConfirmation != null) {
            while (true) {
                nowMonoMs = currentMonotonicMs()
                delay(250L)
            }
        }
    }

    LaunchedEffect(Unit) {
        val (free, appBytes) = withContext(Dispatchers.IO) {
            readRealStorageStats(context)
        }
        freeStorageBytes = free
        appSizeBytes = appBytes
    }

    LaunchedEffect(statePres.orbVisualState) {
        orbView?.setOrbState(statePres.orbVisualState)
    }
    LaunchedEffect(voiceLevel) {
        orbView?.setVoiceControl(manualLevel = voiceLevel.coerceIn(0f, 1f), simulate = false)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    hasRecordPermission = hasRecordAudioPermission(context)
                    orbView?.onHostResume(shouldRender = true)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    orbView?.onHostPause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            orbView?.releaseView()
            orbView = null
        }
    }

    val talkPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val grantedNow = granted || hasRecordAudioPermission(context)
        hasRecordPermission = grantedNow
        if (!grantedNow) {
            onTalkPermissionDenied()
        }
    }

    val triggerTalk: () -> Unit = {
        if (hasRecordAudioPermission(context)) {
            hasRecordPermission = true
            onTalkClick()
        } else {
            talkPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val receiptCard = remember(latestReceipt, templates) {
        HomePresentation.buildReceiptCard(latestReceipt, templates)
    }
    val confirmationCard = remember(pendingConfirmation, nowMonoMs, templates) {
        HomePresentation.buildConfirmationCard(pendingConfirmation, nowMonoMs, templates)
    }
    val storageNotice = remember(freeStorageBytes, appSizeBytes, templates) {
        HomePresentation.formatStorageNotice(freeStorageBytes, appSizeBytes, templates)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = JarvisSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
        ) {
            // Top bar: Greeting + Date + Hijri + subtle action icons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = JarvisSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = homeDashboard.greeting,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val dateLine = listOf(homeDashboard.gregorianDate, homeDashboard.hijriDate)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    Text(
                        text = dateLine.ifBlank { stringResource(R.string.app_name) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onDiagnosticsClick,
                        modifier = Modifier.testTag("home_diagnostics_button"),
                    ) {
                        Icon(
                            imageVector = JarvisIcons.Diagnostics,
                            contentDescription = stringResource(R.string.action_diagnostics),
                            tint = JarvisColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onSettingsClick,
                        modifier = Modifier.testTag("home_settings_button"),
                    ) {
                        Icon(
                            imageVector = JarvisIcons.Settings,
                            contentDescription = stringResource(R.string.action_settings),
                            tint = JarvisColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Dismissible first-run Permission Wizard banner
            AnimatedVisibility(visible = homeDashboard.showWizardBanner) {
                GlassCard(
                    accentBorder = true,
                    contentPadding = PaddingValues(horizontal = JarvisSpacing.md, vertical = 12.dp),
                    onClick = onOpenPermissionWizard,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                    ) {
                        GlassIconBadge(icon = JarvisIcons.Shield, size = 36.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Finish phone setup (${homeDashboard.permissionsMissingCount} optional)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Huawei EMUI launch, notifications & overlay wizard",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDismissWizardBanner)
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Hide",
                                style = MaterialTheme.typography.labelMedium,
                                color = JarvisColors.AccentGold,
                            )
                        }
                    }
                }
            }

            // Scrollable live status chip row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                GlassStatusChip(
                    label = "${homeDashboard.nextPrayerLabel} · ${homeDashboard.nextPrayerCountdown}",
                    icon = JarvisIcons.Prayer,
                    accent = true,
                    onClick = { onOpenFeature(FeatureId.PRAYER) },
                )
                if (homeDashboard.batteryPct >= 0) {
                    val tempStr = if (homeDashboard.batteryTempC > 0f) " · ${homeDashboard.batteryTempC.toInt()}°C" else ""
                    GlassStatusChip(
                        label = "${homeDashboard.batteryPct}%$tempStr",
                        icon = JarvisIcons.Battery,
                        onClick = { onOpenFeature(FeatureId.DOCTOR) },
                    )
                }
                GlassStatusChip(
                    label = homeDashboard.activeBrainLabel,
                    icon = JarvisIcons.Brain,
                    dotColor = JarvisColors.StatusActive,
                    onClick = { onOpenFeature(FeatureId.BRAINS) },
                )
                GlassStatusChip(
                    label = homeDashboard.wakeStatusLabel,
                    icon = JarvisIcons.Voice,
                    dotColor = if (homeDashboard.wakeEnabled) JarvisColors.StatusActive else JarvisColors.TextMuted,
                    onClick = { onOpenFeature(FeatureId.VOICE) },
                )
            }

            // Hero Golden Particle Orb (OrbShader.kt preserved byte-identical!)
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(OrbGeometry.IN_APP_ORB_DP.dp)
                        .testTag("home_orb_hero"),
                    contentAlignment = Alignment.Center,
                ) {
                    AndroidView(
                        factory = { ctx ->
                            OrbSurfaceView(
                                context = ctx,
                                viewSizeDp = OrbGeometry.IN_APP_ORB_DP,
                                isOverlay = false,
                                statsTracker = orbController.statsTracker,
                            ).apply {
                                setOrbState(statePres.orbVisualState)
                                setVoiceControl(manualLevel = voiceLevel.coerceIn(0f, 1f), simulate = false)
                                startEntrance(
                                    showRequestedNanos = System.nanoTime(),
                                    startOffsetX = 0f,
                                    startOffsetY = 0f,
                                )
                            }.also { orbView = it }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Spacer(modifier = Modifier.height(JarvisSpacing.xxs))

                GlassStatusChip(
                    label = statePres.label,
                    dotColor = if (statePres.isActive) JarvisColors.AccentGold else JarvisColors.TextMuted,
                    accent = statePres.isActive,
                    modifier = Modifier.testTag("home_state_label"),
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = caption.ifBlank { "Tap Talk or pick a quick action below" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (caption.isNotBlank()) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = JarvisSpacing.md)
                        .testTag("home_caption_text"),
                )
            }

            // Primary Talk / PTT + Stop Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(JarvisColors.AccentGold, JarvisColors.AccentGoldSoft),
                            ),
                        )
                        .combinedClickable(
                            onClick = triggerTalk,
                            onLongClick = triggerTalk,
                        )
                        .testTag("home_talk_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = JarvisIcons.Mic,
                            contentDescription = null,
                            tint = JarvisColors.OnAccent,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = if (statePres.isActive) "Listening · Hold PTT" else "Talk to Jarvis",
                            style = MaterialTheme.typography.titleSmall,
                            color = JarvisColors.OnAccent,
                        )
                    }
                }
                AnimatedVisibility(
                    visible = statePres.isActive,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    GlassPillButton(
                        label = stringResource(R.string.action_stop),
                        icon = JarvisIcons.Stop,
                        danger = true,
                        onClick = onStopClick,
                        modifier = Modifier.testTag("home_stop_button"),
                    )
                }
            }

            // Quick Action Pill Row (<= 2 taps to everything)
            GlassSectionHeader(title = "Quick actions")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                QuickActionGlassPill("Console", JarvisIcons.Console, onOpenConsole)
                QuickActionGlassPill("Prayer", JarvisIcons.Prayer) { onOpenFeature(FeatureId.PRAYER) }
                QuickActionGlassPill("Focus", JarvisIcons.Focus) { onOpenFeature(FeatureId.FOCUS) }
                QuickActionGlassPill("Organize", JarvisIcons.Organizer) { onOpenFeature(FeatureId.ORGANIZER) }
                QuickActionGlassPill("Emergency", JarvisIcons.Emergency) { onOpenFeature(FeatureId.EMERGENCY) }
                QuickActionGlassPill("Models", JarvisIcons.Models, onModelsClick)
            }

            // Inline Confirmation Card (when action needs approval)
            if (confirmationCard != null) {
                GlassCard(
                    accentBorder = true,
                    modifier = Modifier.testTag("home_confirmation_card"),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.confirmation_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = JarvisColors.AccentGold,
                        )
                        Text(
                            text = stringResource(R.string.confirmation_countdown_seconds, confirmationCard.remainingSeconds),
                            style = MaterialTheme.typography.labelMedium,
                            color = JarvisColors.TextSecondary,
                            modifier = Modifier.testTag("confirmation_countdown_text"),
                        )
                    }
                    Text(
                        text = confirmationCard.summaryBn,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("confirmation_summary_text"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                    ) {
                        GlassPillButton(
                            label = stringResource(R.string.confirmation_cancel),
                            onClick = { onConfirmationCancel(confirmationCard.proposalId) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("confirmation_cancel_button"),
                        )
                        GlassPillButton(
                            label = stringResource(R.string.confirmation_allow),
                            accent = true,
                            onClick = { onConfirmationAllow(confirmationCard.proposalId) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("confirmation_allow_button"),
                        )
                    }
                }
            }

            // Latest Receipt Card
            if (receiptCard != null) {
                GlassCard(
                    errorBorder = receiptCard.isFailureStyle,
                    modifier = Modifier.testTag("home_receipt_card"),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassBadge(
                            text = receiptCard.outcomeLabel,
                            color = if (receiptCard.isFailureStyle) JarvisColors.Error else JarvisColors.StatusActive,
                            modifier = Modifier.testTag("receipt_outcome_text"),
                        )
                    }
                    Text(
                        text = receiptCard.bodyBn,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("receipt_body_text"),
                    )
                }
            }

            // "Today" Glass Card
            GlassSectionHeader(
                title = "Today",
                trailing = "Open Console",
                onTrailingClick = onOpenConsole,
            )
            GlassCard {
                homeDashboard.todayRoutineItems.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(JarvisColors.AccentGold),
                        )
                        Text(
                            text = item,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (!homeDashboard.lastActionSummary.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Last action: ${homeDashboard.lastActionSummary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = JarvisColors.AccentGoldSoft,
                    )
                }
                if (!homeDashboard.companionNudge.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = homeDashboard.companionNudge,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Floating Overlay Orb Toggle Card
            GlassCard(
                contentPadding = PaddingValues(horizontal = JarvisSpacing.md, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassIconBadge(icon = JarvisIcons.Companion, size = 36.dp)
                        Column {
                            Text(
                                text = "Floating overlay orb",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Shows Jarvis over other apps when Overlay is enabled",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Switch(
                        checked = homeDashboard.overlayActive,
                        onCheckedChange = onToggleOverlay,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = JarvisColors.OnAccent,
                            checkedTrackColor = JarvisColors.AccentGold,
                        ),
                    )
                }
            }

            // Subtle device / storage footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = JarvisSpacing.xxs),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (hasRecordPermission) templates.micGranted else templates.micNotGranted,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasRecordPermission) JarvisColors.StatusActive else JarvisColors.TextMuted,
                    modifier = Modifier.testTag("home_permission_status"),
                )
                Text(
                    text = storageNotice.summaryText,
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextMuted,
                    modifier = Modifier.testTag("home_storage_notice"),
                )
            }
            if (storageNotice.lowStorageWarning != null) {
                Text(
                    text = storageNotice.lowStorageWarning,
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.Error,
                    modifier = Modifier.testTag("home_storage_warning"),
                )
            }

            // Bottom clearance for floating liquid-glass nav bar
            Spacer(modifier = Modifier.height(92.dp).navigationBarsPadding())
        }
    }
}

@Composable
private fun QuickActionGlassPill(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    GlassCard(
        shape = RoundedCornerShape(JarvisRadius.lg),
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = Modifier.widthIn(min = 90.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = JarvisColors.AccentGold,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = JarvisColors.TextPrimary,
                maxLines = 1,
            )
        }
    }
}

private fun hasRecordAudioPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED

private fun readRealStorageStats(context: Context): Pair<Long, Long> {
    val freeBytes = runCatching {
        val stat = StatFs(Environment.getDataDirectory().absolutePath)
        stat.availableBlocksLong * stat.blockSizeLong
    }.getOrDefault(0L)
    val appBytes = runCatching {
        val filesTotal = directorySize(context.filesDir)
        val cacheTotal = directorySize(context.cacheDir)
        filesTotal + cacheTotal
    }.getOrDefault(0L)
    return freeBytes to appBytes
}

private fun directorySize(dir: java.io.File?): Long {
    if (dir == null || !dir.exists()) return 0L
    var total = 0L
    dir.walkTopDown().forEach { f ->
        if (f.isFile) total += f.length()
    }
    return total
}
