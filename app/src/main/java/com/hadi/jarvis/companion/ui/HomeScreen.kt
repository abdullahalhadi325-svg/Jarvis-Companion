package com.hadi.jarvis.companion.ui

import android.Manifest
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.hadi.jarvis.companion.ui.theme.JarvisRadius
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing
import java.io.File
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
    onSettingsClick: () -> Unit = {},
    modifier: Modifier = Modifier,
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
    var commandText by remember { mutableStateOf("") }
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
        // Per spec: after permission grant, the user taps Talk again (no auto-start).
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

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = JarvisSpacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Quiet top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(top = JarvisSpacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = templates.appTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onModelsClick,
                        contentPadding = PaddingValues(horizontal = JarvisSpacing.sm),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("home_models_button"),
                    ) {
                        Text(
                            text = templates.modelsAction,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = onDiagnosticsClick,
                        contentPadding = PaddingValues(horizontal = JarvisSpacing.xs),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("home_diagnostics_button"),
                    ) {
                        Text(
                            text = templates.diagnosticsAction,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = onSettingsClick,
                        contentPadding = PaddingValues(horizontal = JarvisSpacing.xs),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("home_settings_button"),
                    ) {
                        Text(
                            text = templates.settingsAction,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.height(JarvisSpacing.sm))

                // Hero Orb stage at approved proportions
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

                Spacer(modifier = Modifier.height(JarvisSpacing.sm))

                StateBadge(presentation = statePres)

                Spacer(modifier = Modifier.height(JarvisSpacing.xs))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 24.dp)
                        .padding(horizontal = JarvisSpacing.md),
                    contentAlignment = Alignment.Center,
                ) {
                    if (caption.isNotEmpty()) {
                        Text(
                            text = caption,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("home_caption_text"),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(JarvisSpacing.md))

                // Fixed-height action row: Stop never shifts the orb
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            val grantedNow = hasRecordAudioPermission(context)
                            hasRecordPermission = grantedNow
                            if (grantedNow) {
                                onTalkClick()
                            } else {
                                talkPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .widthIn(min = 160.dp)
                            .heightIn(min = 48.dp)
                            .testTag("home_talk_button"),
                    ) {
                        Text(
                            text = templates.talkAction,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    if (statePres.isActive) {
                        OutlinedButton(
                            onClick = onStopClick,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("home_stop_button"),
                        ) {
                            Text(
                                text = templates.stopAction,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(JarvisSpacing.md))

                // Typed command path (test and mic-fallback input)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = commandText,
                        onValueChange = { commandText = it },
                        placeholder = {
                            Text(
                                text = templates.commandHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                commandText = HomePresentation.submitTypedCommand(commandText, onSendCommand)
                            },
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_command_input"),
                    )

                    OutlinedButton(
                        onClick = {
                            commandText = HomePresentation.submitTypedCommand(commandText, onSendCommand)
                        },
                        enabled = HomePresentation.isSendEnabled(commandText),
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(
                            1.dp,
                            if (HomePresentation.isSendEnabled(commandText)) {
                                MaterialTheme.colorScheme.outlineVariant
                            } else {
                                MaterialTheme.colorScheme.outline
                            },
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onBackground,
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("home_command_send_button"),
                    ) {
                        Text(
                            text = templates.sendAction,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                if (confirmationCard != null) {
                    Spacer(modifier = Modifier.height(JarvisSpacing.md))
                    ConfirmationCard(
                        card = confirmationCard,
                        onAllow = { onConfirmationAllow(confirmationCard.proposalId) },
                        onCancel = { onConfirmationCancel(confirmationCard.proposalId) },
                    )
                }

                if (receiptCard != null) {
                    Spacer(modifier = Modifier.height(JarvisSpacing.md))
                    ReceiptCard(card = receiptCard)
                }

                Spacer(modifier = Modifier.height(JarvisSpacing.lg))
            }

            // Quiet secondary system footer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(vertical = JarvisSpacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xxs),
            ) {
                Text(
                    text = HomePresentation.permissionText(hasRecordPermission, templates),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("home_permission_status"),
                )
                Text(
                    text = storageNotice.summaryText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("home_storage_notice"),
                )
                storageNotice.lowStorageWarning?.let { warning ->
                    Text(
                        text = warning,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("home_storage_warning"),
                    )
                }
            }
        }
    }
}

@Composable
private fun StateBadge(presentation: HomeStatePresentation) {
    val dotColor = when {
        presentation.isError -> MaterialTheme.colorScheme.error
        presentation.isActive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = when {
        presentation.isError -> MaterialTheme.colorScheme.error
        presentation.isActive -> MaterialTheme.colorScheme.outlineVariant
        else -> MaterialTheme.colorScheme.outline
    }
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = JarvisSpacing.md, vertical = JarvisSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = presentation.label,
                style = MaterialTheme.typography.labelLarge,
                color = if (presentation.isError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.testTag("home_state_label"),
            )
        }
    }
}

@Composable
private fun ConfirmationCard(
    card: ConfirmationCardPresentation,
    onAllow: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_confirmation_card"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(JarvisSpacing.md),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FenceBadge(fenceLabel = card.fenceLabel)
                    Text(
                        text = stringResource(R.string.confirmation_countdown_seconds, card.remainingSeconds),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("confirmation_countdown_text"),
                    )
                }
            }

            Text(
                text = card.summaryBn,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("confirmation_summary_text"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirmation_cancel_button"),
                ) {
                    Text(text = card.cancelLabel, style = MaterialTheme.typography.labelLarge)
                }

                Button(
                    onClick = onAllow,
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirmation_allow_button"),
                ) {
                    Text(text = card.allowLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun ReceiptCard(card: ReceiptCardPresentation) {
    val borderColor = when {
        card.isFailureStyle -> MaterialTheme.colorScheme.error
        card.isUnverified -> MaterialTheme.colorScheme.outlineVariant
        else -> MaterialTheme.colorScheme.outline
    }
    val outcomeColor = when {
        card.isFailureStyle -> MaterialTheme.colorScheme.error
        card.isUnverified -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_receipt_card"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(JarvisSpacing.md),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = card.outcomeLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = outcomeColor,
                        modifier = Modifier.testTag("receipt_outcome_text"),
                    )
                    Text(
                        text = card.toolName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FenceBadge(fenceLabel = card.fenceLabel)
            }

            if (card.bodyBn.isNotEmpty()) {
                Text(
                    text = card.bodyBn,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("receipt_body_text"),
                )
            }
        }
    }
}

@Composable
private fun FenceBadge(fenceLabel: String) {
    Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(JarvisRadius.sm),
        color = MaterialTheme.colorScheme.secondary,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Text(
            text = fenceLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = JarvisSpacing.xs, vertical = JarvisSpacing.xxs),
        )
    }
}

private fun hasRecordAudioPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED

private fun readRealStorageStats(context: Context): Pair<Long?, Long?> {
    val freeBytes = runCatching {
        StatFs(context.filesDir.absolutePath).availableBytes
    }.getOrNull()

    val statsBytes = runCatching {
        val storageStatsManager = context.getSystemService(StorageStatsManager::class.java)
        storageStatsManager?.queryStatsForUid(StorageManager.UUID_DEFAULT, Process.myUid())
            ?.let { it.appBytes + it.dataBytes + it.cacheBytes }
    }.getOrNull()

    val appSizeBytes = statsBytes ?: runCatching {
        var total = 0L
        context.applicationInfo.sourceDir?.let { total += File(it).length() }
        context.applicationInfo.splitSourceDirs?.forEach { path -> total += File(path).length() }
        total += directorySizeBytes(context.filesDir)
        total += directorySizeBytes(context.cacheDir)
        total
    }.getOrNull()

    return freeBytes to appSizeBytes
}

private fun directorySizeBytes(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
