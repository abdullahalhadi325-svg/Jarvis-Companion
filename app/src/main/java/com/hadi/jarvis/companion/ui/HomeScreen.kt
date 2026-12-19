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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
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
import com.hadi.jarvis.companion.core.EngineId
import com.hadi.jarvis.companion.core.QuarantineEntry
import com.hadi.jarvis.companion.orb.OrbGeometry
import com.hadi.jarvis.companion.orb.OrbOverlayController
import com.hadi.jarvis.companion.orb.OrbSurfaceView
import com.hadi.jarvis.companion.ui.theme.GlassBadge
import com.hadi.jarvis.companion.ui.theme.GlassCard
import com.hadi.jarvis.companion.ui.theme.GlassPillButton
import com.hadi.jarvis.companion.ui.theme.JarvisColors
import com.hadi.jarvis.companion.ui.theme.JarvisRadius
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
    statusNotice: String? = null,
    quarantinedEngines: List<QuarantineEntry> = emptyList(),
    safeModeNoticeDismissed: Boolean = false,
    onDismissSafeModeNotice: () -> Unit = {},
    onRetryQuarantined: (EngineId) -> Unit = {},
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

    var typedCommand by remember { mutableStateOf("") }
    var hasRecordPermission by remember { mutableStateOf(hasRecordAudioPermission(context)) }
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

    val submitInput: () -> Unit = {
        typedCommand = HomePresentation.submitTypedCommand(typedCommand, onSendCommand)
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

    val imeVisible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
            .padding(horizontal = JarvisSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Minimal Header: Title + Next Prayer line + 1-tap Console icon
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .padding(top = JarvisSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                )
                val prayerLine = buildString {
                    if (homeDashboard.nextPrayerLabel.isNotBlank() && homeDashboard.nextPrayerLabel != "—") {
                        append(homeDashboard.nextPrayerLabel)
                        if (homeDashboard.nextPrayerCountdown.isNotBlank()) {
                            append(" · ")
                            append(homeDashboard.nextPrayerCountdown)
                        }
                    } else if (homeDashboard.gregorianDate.isNotBlank()) {
                        append(homeDashboard.gregorianDate)
                    } else {
                        append(homeDashboard.activeBrainLabel)
                    }
                }
                Text(
                    text = prayerLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onOpenFeature(FeatureId.PRAYER) },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(
                    onClick = onOpenConsole,
                    modifier = Modifier.testTag("home_console_button"),
                ) {
                    Icon(
                        imageVector = JarvisIcons.Console,
                        contentDescription = "Console",
                        tint = JarvisColors.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onOpenPermissionWizard,
                    modifier = Modifier.testTag("home_wizard_button"),
                ) {
                    Icon(
                        imageVector = JarvisIcons.Shield,
                        contentDescription = "Permissions",
                        tint = if (homeDashboard.permissionsMissingCount > 0) JarvisColors.AccentGold else JarvisColors.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Scrollable center stage (orb + active prompt/receipt only)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AnimatedVisibility(visible = homeDashboard.showWizardBanner) {
                Surface(
                    shape = RoundedCornerShape(JarvisRadius.md),
                    color = JarvisColors.Surface,
                    border = BorderStroke(1.dp, JarvisColors.AccentGold.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = JarvisSpacing.sm)
                        .clickable(onClick = onOpenPermissionWizard),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Setup pending (${homeDashboard.permissionsMissingCount} permissions)",
                                style = MaterialTheme.typography.titleSmall,
                                color = JarvisColors.TextPrimary,
                            )
                            Text(
                                text = "Tap to check Huawei EMUI launch, overlay & access",
                                style = MaterialTheme.typography.bodySmall,
                                color = JarvisColors.TextSecondary,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDismissWizardBanner)
                                .padding(horizontal = 10.dp),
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

            AnimatedVisibility(visible = quarantinedEngines.isNotEmpty() && !safeModeNoticeDismissed) {
                Surface(
                    shape = RoundedCornerShape(JarvisRadius.md),
                    color = JarvisColors.Surface,
                    border = BorderStroke(1.dp, JarvisColors.StatusWarning.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = JarvisSpacing.sm)
                        .testTag("home_safe_mode_notice"),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Safe Mode: ${quarantinedEngines.size} engine paused",
                                style = MaterialTheme.typography.titleSmall,
                                color = JarvisColors.StatusWarning,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onDismissSafeModeNotice)
                                    .padding(horizontal = 10.dp)
                                    .testTag("safe_mode_dismiss"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Hide",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = JarvisColors.TextSecondary,
                                )
                            }
                        }
                        quarantinedEngines.forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.engineId.displayName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = JarvisColors.TextPrimary,
                                    )
                                    Text(
                                        text = entry.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = JarvisColors.TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                GlassPillButton(
                                    label = "Retry",
                                    accent = true,
                                    onClick = { onRetryQuarantined(entry.engineId) },
                                    modifier = Modifier
                                        .padding(start = JarvisSpacing.xs)
                                        .testTag("safe_mode_retry_${entry.engineId.name.lowercase()}"),
                                )
                            }
                        }
                    }
                }
            }

            // Center Golden Particle Orb (OrbShader.kt preserved byte-identical!)
            Box(
                modifier = Modifier
                    .size(OrbGeometry.IN_APP_ORB_DP.dp)
                    .clickable(onClick = triggerTalk)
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

            Spacer(modifier = Modifier.height(JarvisSpacing.sm))

            Text(
                text = statusNotice?.takeIf { it.isNotBlank() } ?: statePres.label,
                style = MaterialTheme.typography.labelMedium,
                color = if (!statusNotice.isNullOrBlank() || statePres.isActive) JarvisColors.AccentGold else JarvisColors.TextSecondary,
                modifier = Modifier.testTag("home_state_label"),
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = caption.ifBlank { "Tap the orb or ask anything" },
                style = MaterialTheme.typography.bodyLarge,
                color = if (caption.isNotBlank()) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = JarvisSpacing.md)
                    .testTag("home_caption_text"),
            )

            // Inline Confirmation Card (shown ONLY when an action awaits confirmation)
            if (confirmationCard != null) {
                Spacer(modifier = Modifier.height(JarvisSpacing.md))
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

            // Inline Latest Receipt Card (shown ONLY when a real action receipt exists)
            if (receiptCard != null) {
                Spacer(modifier = Modifier.height(JarvisSpacing.sm))
                GlassCard(
                    errorBorder = receiptCard.isFailureStyle,
                    modifier = Modifier.testTag("home_receipt_card"),
                ) {
                    GlassBadge(
                        text = receiptCard.outcomeLabel,
                        color = if (receiptCard.isFailureStyle) JarvisColors.Error else JarvisColors.StatusSafe,
                        modifier = Modifier.testTag("receipt_outcome_text"),
                    )
                    Text(
                        text = receiptCard.bodyBn,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("receipt_body_text"),
                    )
                }
            }
        }

        // Bottom dock: 4 quiet suggestion chips + single input bar + subtle status line
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = if (imeVisible) 8.dp else 78.dp),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                val suggestions = remember {
                    listOf(
                        "পরবর্তী নামাজ কখন?" to "পরবর্তী নামাজ কখন?",
                        "25 min focus" to "Start 25 min focus",
                        "আজকের খরচ" to "আজকের খরচ কত?",
                        "Phone health" to "Check phone health",
                    )
                }
                suggestions.forEach { (label, command) ->
                    Surface(
                        shape = CircleShape,
                        color = JarvisColors.Surface,
                        border = BorderStroke(1.dp, JarvisColors.Outline),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable { onSendCommand(command) },
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = JarvisColors.TextSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                OutlinedTextField(
                    value = typedCommand,
                    onValueChange = { typedCommand = it },
                    placeholder = {
                        Text(
                            text = templates.commandHint,
                            color = JarvisColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    shape = CircleShape,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submitInput() }),
                    trailingIcon = {
                        if (typedCommand.isNotBlank()) {
                            IconButton(
                                onClick = submitInput,
                                modifier = Modifier.testTag("home_send_button"),
                            ) {
                                Icon(
                                    imageVector = JarvisIcons.Send,
                                    contentDescription = templates.sendAction,
                                    tint = JarvisColors.AccentGold,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisColors.AccentGold,
                        unfocusedBorderColor = JarvisColors.Outline,
                        focusedContainerColor = JarvisColors.Surface,
                        unfocusedContainerColor = JarvisColors.Surface,
                        focusedTextColor = JarvisColors.TextPrimary,
                        unfocusedTextColor = JarvisColors.TextPrimary,
                        cursorColor = JarvisColors.AccentGold,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_command_input"),
                )

                AnimatedVisibility(
                    visible = statePres.isActive,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = JarvisColors.Error.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, JarvisColors.Error.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onStopClick)
                            .testTag("home_stop_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = JarvisIcons.Stop,
                                contentDescription = templates.stopAction,
                                tint = JarvisColors.Error,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                if (!statePres.isActive) {
                    Surface(
                        shape = CircleShape,
                        color = JarvisColors.AccentGold,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .clickable(onClick = triggerTalk)
                            .testTag("home_talk_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = JarvisIcons.Mic,
                                contentDescription = templates.talkAction,
                                tint = JarvisColors.OnAccent,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (hasRecordPermission) templates.micGranted else templates.micNotGranted,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasRecordPermission) JarvisColors.TextMuted else JarvisColors.StatusWarning,
                    modifier = Modifier.testTag("home_permission_status"),
                )
                Text(
                    text = storageNotice.summaryText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (storageNotice.isLowStorage) JarvisColors.Error else JarvisColors.TextMuted,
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
