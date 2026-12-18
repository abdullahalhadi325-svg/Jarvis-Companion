package com.hadi.jarvis.companion.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hadi.jarvis.companion.R
import com.hadi.jarvis.companion.orb.OrbBucketSnapshot
import com.hadi.jarvis.companion.orb.OrbCaptions
import com.hadi.jarvis.companion.orb.OrbGeometry
import com.hadi.jarvis.companion.orb.OrbSurfaceBucket
import com.hadi.jarvis.companion.orb.OrbSurfaceView
import com.hadi.jarvis.companion.orb.OrbTier
import com.hadi.jarvis.companion.orb.OrbVisualState
import com.hadi.jarvis.companion.ui.theme.JarvisColors
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OrbSpikeScreen(
    host: OrbSpikeHost,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = host.controller
    val orbState by controller.state.collectAsStateWithLifecycle()
    val batterySnapshot by host.batterySnapshot.collectAsStateWithLifecycle()

    var canDrawOverlays by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var lightTestBackground by remember { mutableStateOf(false) }
    var inAppCaptionAlpha by remember { mutableFloatStateOf(1f) }
    var inAppOrbView by remember { mutableStateOf<OrbSurfaceView?>(null) }

    val overlaySettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        canDrawOverlays = Settings.canDrawOverlays(context)
        host.logSpikeEvent("Returned from overlay settings: canDrawOverlays=$canDrawOverlays")
    }

    LaunchedEffect(orbState.visualState) {
        inAppOrbView?.setOrbState(orbState.visualState)
    }
    LaunchedEffect(orbState.tier) {
        inAppOrbView?.setTier(orbState.tier)
    }
    LaunchedEffect(orbState.manualVoiceLevel, orbState.simulateVoice) {
        inAppOrbView?.setVoiceControl(orbState.manualVoiceLevel, orbState.simulateVoice)
    }

    DisposableEffect(lifecycleOwner, controller) {
        controller.setOrbSpikeScreenVisible(true)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    canDrawOverlays = Settings.canDrawOverlays(context)
                    inAppOrbView?.onHostResume(shouldRender = true)
                    controller.setInAppRenderingActive(true)
                }

                Lifecycle.Event.ON_PAUSE -> {
                    inAppOrbView?.onHostPause()
                    controller.setInAppRenderingActive(false)
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.setInAppRenderingActive(false)
            controller.setOrbSpikeScreenVisible(false)
            inAppOrbView?.releaseView()
            inAppOrbView = null
        }
    }

    val activeCaption = remember(orbState.visualState, orbState.speakingCaptionText) {
        OrbCaptions.defaultFor(orbState.visualState, orbState.speakingCaptionText)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.orb_spike_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("orb_back_button"),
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Fixed top orb + caption test stage (never scrolls over controls; GL and caption bounds are disjoint)
            // Note: Pure White test background behind the orb is an explicit measurement toggle in the spec.
            val stageBackgroundColor = if (lightTestBackground) Color.White else MaterialTheme.colorScheme.background

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(stageBackgroundColor)
                    .padding(horizontal = JarvisSpacing.md, vertical = JarvisSpacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                Box(
                    modifier = Modifier
                        .size(OrbGeometry.IN_APP_ORB_DP.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            controller.onEmergencyStopTriggered("in_app_orb")
                        }
                        .testTag("orb_in_app_stage"),
                    contentAlignment = Alignment.Center,
                ) {
                    AndroidView(
                        factory = { ctx ->
                            OrbSurfaceView(
                                context = ctx,
                                viewSizeDp = OrbGeometry.IN_APP_ORB_DP,
                                isOverlay = false,
                                statsTracker = controller.statsTracker,
                                onCaptionAlphaChanged = { alpha -> inAppCaptionAlpha = alpha },
                                onGlError = { err -> controller.reportInAppGlError(err) },
                                logSink = { msg -> host.logSpikeEvent(msg) },
                            ).apply {
                                val current = controller.state.value
                                setOrbState(current.visualState)
                                setTier(current.tier)
                                setVoiceControl(current.manualVoiceLevel, current.simulateVoice)
                                startEntrance(
                                    showRequestedNanos = System.nanoTime(),
                                    startOffsetX = OrbGeometry.IN_APP_REPLAY_OFFSET_X,
                                    startOffsetY = OrbGeometry.IN_APP_REPLAY_OFFSET_Y,
                                )
                            }.also { inAppOrbView = it }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("orb_preview_surface"),
                    )
                }

                // Disjoint Bangla caption pill below the orb
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (activeCaption.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = JarvisColors.Background.copy(alpha = 0.84f * inAppCaptionAlpha),
                            border = BorderStroke(
                                1.dp,
                                JarvisColors.OutlineStrong.copy(alpha = 0.65f * inAppCaptionAlpha),
                            ),
                        ) {
                            Text(
                                text = activeCaption,
                                style = MaterialTheme.typography.bodyMedium,
                                color = JarvisColors.TextPrimary.copy(alpha = inAppCaptionAlpha),
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .padding(horizontal = JarvisSpacing.md, vertical = JarvisSpacing.xs)
                                    .testTag("orb_in_app_caption"),
                            )
                        }
                    }
                }
            }

            orbState.glError?.let { glErr ->
                Surface(
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Shader/GL error: $glErr",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onError,
                        modifier = Modifier.padding(horizontal = JarvisSpacing.md, vertical = JarvisSpacing.xs),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            // Scrollable spike controls below caption
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = JarvisSpacing.md),
                contentPadding = PaddingValues(vertical = JarvisSpacing.md),
                verticalArrangement = Arrangement.spacedBy(JarvisSpacing.md),
            ) {
                item {
                    OrbSectionCard {
                        Text(
                            text = "Orb State",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                        ) {
                            OrbVisualState.entries.forEach { stateItem ->
                                val selected = orbState.visualState == stateItem
                                FilterChip(
                                    selected = selected,
                                    onClick = { controller.setVisualState(stateItem, source = "orb_spike_ui") },
                                    label = { Text(stateItem.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("orb_state_${stateItem.name.lowercase()}"),
                                )
                            }
                        }
                        Text(
                            text = "Tap the orb above (or the overlay orb within 76 dp) to trigger emergency stop -> Idle.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                item {
                    OrbSectionCard {
                        Text(
                            text = "Voice Input, Tier, Test Background & Caption",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Simulate voice (preview envelope)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Switch(
                                checked = orbState.simulateVoice,
                                onCheckedChange = { controller.setSimulateVoice(it) },
                                modifier = Modifier.testTag("orb_simulate_voice_switch"),
                            )
                        }

                        Text(
                            text = String.format(Locale.US, "Voice level slider: %.2f", orbState.manualVoiceLevel),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Slider(
                            value = orbState.manualVoiceLevel,
                            onValueChange = { controller.setManualVoiceLevel(it) },
                            valueRange = 0f..1f,
                            enabled = !orbState.simulateVoice,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("orb_voice_slider"),
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
                        ) {
                            OrbTier.entries.forEach { tierOption ->
                                val selected = orbState.tier == tierOption
                                FilterChip(
                                    selected = selected,
                                    onClick = { controller.setTier(tierOption) },
                                    label = {
                                        Text("${tierOption.label} (${String.format(Locale.US, "%.2f", tierOption.pxPerDp)} px/dp)")
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("orb_tier_${tierOption.name.lowercase()}"),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Test background behind orb (Dark / Light)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Switch(
                                checked = lightTestBackground,
                                onCheckedChange = { lightTestBackground = it },
                                modifier = Modifier.testTag("orb_test_bg_switch"),
                            )
                        }

                        OutlinedTextField(
                            value = orbState.speakingCaptionText,
                            onValueChange = { controller.setSpeakingCaption(it) },
                            label = { Text("Speaking caption (Bangla)") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("orb_caption_input"),
                            minLines = 2,
                            maxLines = 4,
                        )

                        OutlinedButton(
                            onClick = {
                                inAppOrbView?.startEntrance(
                                    showRequestedNanos = System.nanoTime(),
                                    startOffsetX = OrbGeometry.IN_APP_REPLAY_OFFSET_X,
                                    startOffsetY = OrbGeometry.IN_APP_REPLAY_OFFSET_Y,
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("orb_replay_entrance_button"),
                        ) {
                            Text("Replay entrance")
                        }
                    }
                }

                item {
                    OrbSectionCard {
                        Text(
                            text = "Transparent Overlay (WindowManager)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (canDrawOverlays) "Overlay permission: On" else "Overlay permission: Off",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (canDrawOverlays) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("overlay_permission_status"),
                        )
                        if (!canDrawOverlays) {
                            Text(
                                text = "Enable Display over other apps so the orb can render above other apps. In-app orb stays active.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        orbState.overlayPlacementSummary?.let { info ->
                            Text(
                                text = info,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        orbState.overlayError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}"),
                                    )
                                    overlaySettingsLauncher.launch(intent)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("open_overlay_settings_button"),
                            ) {
                                Text("Open overlay settings")
                            }

                            Button(
                                onClick = {
                                    if (orbState.overlayVisible) {
                                        controller.dismissOverlay("user_hide_button")
                                    } else {
                                        controller.showManualOverlay()
                                    }
                                },
                                enabled = orbState.overlayVisible || canDrawOverlays,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("toggle_overlay_orb_button"),
                            ) {
                                Text(if (orbState.overlayVisible) "Hide overlay" else "Show overlay")
                            }
                        }
                    }
                }

                item {
                    OrbSectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Frame-Budget Instrumentation",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = "Excludes first 500 ms after show; first-frame latency reported separately.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        OrbSurfaceBucket.entries.forEach { bucket ->
                            val bSnap = orbState.bucketSnapshots.getValue(bucket)
                            BucketStatsRow(bSnap)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                        ) {
                            OutlinedButton(
                                onClick = { controller.resetFrameStats() },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("orb_reset_stats_button"),
                            ) {
                                Text("Reset stats")
                            }
                            OutlinedButton(
                                onClick = {
                                    val summary = controller.statsTracker.formatSummaryText()
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Jarvis Orb Frame Stats", summary))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("orb_copy_stats_button"),
                            ) {
                                Text("Copy stats")
                            }
                        }
                    }
                }

                item {
                    OrbSectionCard {
                        Text(
                            text = "Battery & Thermal Snapshot",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Button(
                            onClick = host::captureBatterySnapshot,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("orb_battery_snapshot_button"),
                        ) {
                            Text("Battery snapshot")
                        }
                        Text(
                            text = batterySnapshot?.formattedSummary
                                ?: "No battery snapshot captured yet. Reads sticky ACTION_BATTERY_CHANGED intent.",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BucketStatsRow(snapshot: OrbBucketSnapshot) {
    val m = snapshot.metrics
    val line = if (m.sampleCount == 0 && snapshot.lastFirstFrameLatencyMs == null) {
        "${snapshot.bucket.label}: no samples yet"
    } else {
        val lightPart = if (snapshot.bucket == OrbSurfaceBucket.IN_APP_LIGHT || snapshot.bucket == OrbSurfaceBucket.OVERLAY_LIGHT) {
            String.format(Locale.US, " | >66ms=%.1f%%", m.over66MsPercent ?: 0.0)
        } else {
            ""
        }
        String.format(
            Locale.US,
            "%s: n=%d (%.1fs) fps=%s p50=%s p95=%s >33ms=%.1f%% >50ms=%.1f%%%s | 1st=%s surf=%dx%d",
            snapshot.bucket.label,
            m.sampleCount,
            m.durationSeconds,
            m.achievedFps?.let { String.format(Locale.US, "%.1f", it) } ?: "-",
            m.p50Ms?.let { String.format(Locale.US, "%.1fms", it) } ?: "-",
            m.p95Ms?.let { String.format(Locale.US, "%.1fms", it) } ?: "-",
            m.over33MsPercent ?: 0.0,
            m.over50MsPercent ?: 0.0,
            lightPart,
            snapshot.lastFirstFrameLatencyMs?.let { String.format(Locale.US, "%.1fms", it) } ?: "-",
            snapshot.surfaceWidthPx ?: 0,
            snapshot.surfaceHeightPx ?: 0,
        )
    }
    Text(
        text = line,
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        color = if (m.sampleCount > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun OrbSectionCard(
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
