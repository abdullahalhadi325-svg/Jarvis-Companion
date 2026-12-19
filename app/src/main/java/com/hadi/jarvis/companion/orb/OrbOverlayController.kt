package com.hadi.jarvis.companion.orb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class OverlayOwner {
    MANUAL_ACTIVITY,
    WAKE_ROOT,
}

data class OrbOverlayUiSnapshot(
    val visualState: OrbVisualState = OrbVisualState.IDLE,
    val tier: OrbTier = OrbTier.FULL,
    val manualVoiceLevel: Float = 0.35f,
    val simulateVoice: Boolean = false,
    val speakingCaptionText: String = OrbCaptions.DEFAULT_SPEAKING_CAPTION,
    val overlayVisible: Boolean = false,
    val overlayOwner: OverlayOwner? = null,
    val overlayError: String? = null,
    val overlayPlacementSummary: String? = null,
    val glError: String? = null,
    val bucketSnapshots: Map<OrbSurfaceBucket, OrbBucketSnapshot> =
        OrbSurfaceBucket.entries.associateWith { bucket ->
            OrbBucketSnapshot(
                bucket = bucket,
                metrics = OrbFrameMetricsCalculator.compute(emptyList()),
                lastFirstFrameLatencyMs = null,
                displayRefreshRateHz = null,
                surfaceWidthPx = null,
                surfaceHeightPx = null,
                renderScalePxPerDp = null,
            )
        },
)

/**
 * Manages the shared orb runtime state, [OrbFrameStatsTracker], and the transparent
 * [WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY] window (no foreground service or
 * notification for the overlay).
 */
class OrbOverlayController(
    private val appContext: Context,
    private val measurementSink: OrbMeasurementSink? = null,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    val statsTracker = OrbFrameStatsTracker()

    private val _state = MutableStateFlow(OrbOverlayUiSnapshot())
    val state: StateFlow<OrbOverlayUiSnapshot> = _state.asStateFlow()

    private var windowManager: WindowManager? = null
    private var overlayRoot: OverlayContainerView? = null
    private var overlayOrbView: OrbSurfaceView? = null
    private var overlayCaptionView: TextView? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var activeOwner: OverlayOwner? = null

    private var wakeAutoDismissRunnable: Runnable? = null
    private var dismissTimeoutRunnable: Runnable? = null
    private var activeWakeSession: WakeOverlayCompletionGate? = null
    private var screenReceiverRegistered = false

    private var orbSpikeScreenVisible = false
    private var inAppRenderingActive = false
    private var periodicRefreshScheduled = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (dismissTimeoutRunnable != null) {
                        logOrb("Screen OFF during dismiss: completing overlay removal immediately")
                        removeOverlayImmediately(reason = "screen_off_during_dismiss")
                    } else {
                        overlayOrbView?.onHostPause()
                        logOrb("Screen OFF: paused overlay GL rendering")
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (overlayRoot != null && dismissTimeoutRunnable == null) {
                        overlayOrbView?.onHostResume(shouldRender = true)
                        logOrb("Screen ON: resumed overlay GL rendering")
                    }
                }
            }
        }
    }

    private val periodicStatsRefresh = object : Runnable {
        override fun run() {
            if (!shouldPollStats()) {
                periodicRefreshScheduled = false
                return
            }
            refreshStatsSnapshot()
            mainHandler.postDelayed(this, STATS_REFRESH_INTERVAL_MS)
        }
    }

    fun setOrbSpikeScreenVisible(visible: Boolean) {
        orbSpikeScreenVisible = visible
        updateStatsPollingState()
        if (visible) {
            refreshStatsSnapshot()
        }
    }

    fun setInAppRenderingActive(active: Boolean) {
        inAppRenderingActive = active
        updateStatsPollingState()
    }

    private fun shouldPollStats(): Boolean =
        orbSpikeScreenVisible && (overlayRoot != null || inAppRenderingActive)

    private fun updateStatsPollingState() {
        val want = shouldPollStats()
        if (want && !periodicRefreshScheduled) {
            periodicRefreshScheduled = true
            mainHandler.postDelayed(periodicStatsRefresh, STATS_REFRESH_INTERVAL_MS)
        } else if (!want && periodicRefreshScheduled) {
            periodicRefreshScheduled = false
            mainHandler.removeCallbacks(periodicStatsRefresh)
        }
    }

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(appContext)

    fun setVisualState(newState: OrbVisualState, source: String = "ui") {
        val prev = _state.value.visualState
        _state.update { it.copy(visualState = newState) }
        overlayOrbView?.setOrbState(newState)
        updateOverlayCaptionText()
        if (prev != newState) {
            logOrb("State ($source): ${prev.label} -> ${newState.label} monotonicNs=${System.nanoTime()}")
        }
    }

    fun setTier(newTier: OrbTier) {
        val prev = _state.value.tier
        _state.update { it.copy(tier = newTier) }
        overlayOrbView?.setTier(newTier)
        if (prev != newTier) {
            logOrb("Tier switched: ${prev.label} -> ${newTier.label} monotonicNs=${System.nanoTime()}")
        }
    }

    fun setManualVoiceLevel(level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        _state.update { it.copy(manualVoiceLevel = clamped) }
        overlayOrbView?.setVoiceControl(clamped, _state.value.simulateVoice)
    }

    /** Live mic/TTS level from the voice loop; drives overlay orb beat. */
    fun setLiveVoiceLevel(level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        _state.update { it.copy(manualVoiceLevel = clamped, simulateVoice = false) }
        overlayOrbView?.setVoiceControl(clamped, false)
    }

    fun setSimulateVoice(enabled: Boolean) {
        _state.update { it.copy(simulateVoice = enabled) }
        overlayOrbView?.setVoiceControl(_state.value.manualVoiceLevel, enabled)
    }

    fun setSpeakingCaption(text: String) {
        _state.update { it.copy(speakingCaptionText = text) }
        updateOverlayCaptionText()
    }

    fun reportInAppGlError(error: String?) {
        _state.update { it.copy(glError = error) }
    }

    fun resetFrameStats() {
        val snapText = statsTracker.formatSummaryText()
        logOrb("Frame stats reset. Prior summary:\n$snapText")
        statsTracker.resetAll(System.nanoTime())
        refreshStatsSnapshot()
    }

    fun refreshStatsSnapshot() {
        _state.update { it.copy(bucketSnapshots = statsTracker.snapshotAll()) }
    }

    fun onEmergencyStopTriggered(source: String) {
        logOrb("Emergency stop tapped ($source): dismissing overlay and returning to IDLE monotonicNs=${System.nanoTime()}")
        setVisualState(OrbVisualState.IDLE, source = "emergency_stop")
        if (overlayRoot != null) {
            dismissOverlay(reason = "emergency_stop_$source")
        }
    }

    /**
     * Shows the Activity-owned manual overlay from the Orb Spike screen.
     * Runs synchronously on the main thread and never returns success before attach succeeds.
     */
    fun showManualOverlay(): Result<Unit> {
        if (!canDrawOverlays()) {
            val msg = "Overlay permission (SYSTEM_ALERT_WINDOW) is Off"
            _state.update { it.copy(overlayError = msg, overlayVisible = false) }
            logOrb("Show manual overlay denied: $msg")
            return Result.failure(SecurityException(msg))
        }
        return attachOrUpdateOverlay(
            owner = OverlayOwner.MANUAL_ACTIVITY,
            initialState = _state.value.visualState,
            forcedCaption = null,
            showRequestedNanos = System.nanoTime(),
            wakeCallbacks = null,
        )
    }

    /**
     * Shows the root/service-owned wake overlay in LISTENING state with Bangla caption "শুনছি…"
     * for [holdDurationMs] (~3 s), then dismisses smoothly and invokes [onCompleted] exactly once.
     * Restores the previous visualState if attach fails.
     */
    fun showWakeListeningOverlay(
        tKwsCallbackNanos: Long,
        holdDurationMs: Long = WAKE_OVERLAY_HOLD_MS,
        onFirstFrame: (frameTimeNanos: Long) -> Unit,
        onCompleted: (tListeningReadyNanos: Long, reason: String) -> Unit,
    ): Result<Unit> {
        if (!canDrawOverlays()) {
            val msg = "SYSTEM_ALERT_WINDOW permission not granted"
            logOrb("Wake overlay skipped: $msg")
            return Result.failure(SecurityException(msg))
        }
        val prevState = _state.value.visualState
        _state.update { it.copy(visualState = OrbVisualState.LISTENING) }
        val wakeCallbacks = WakeOverlayCompletionGate(onFirstFrame, onCompleted)
        val result = attachOrUpdateOverlay(
            owner = OverlayOwner.WAKE_ROOT,
            initialState = OrbVisualState.LISTENING,
            forcedCaption = OrbCaptions.LISTENING_CAPTION,
            showRequestedNanos = tKwsCallbackNanos,
            wakeCallbacks = wakeCallbacks,
        )
        if (result.isSuccess) {
            wakeAutoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
            val runnable = Runnable {
                if (activeOwner == OverlayOwner.WAKE_ROOT && overlayRoot != null) {
                    dismissOverlay(reason = "wake_hold_elapsed")
                }
            }
            wakeAutoDismissRunnable = runnable
            mainHandler.postDelayed(runnable, holdDurationMs)
        } else {
            // Restore previous visual state honestly if overlay failed to attach
            _state.update { it.copy(visualState = prevState) }
        }
        return result
    }

    fun hideManualOverlayIfOwnedByActivity(reason: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { hideManualOverlayIfOwnedByActivity(reason) }
            return
        }
        if (activeOwner == OverlayOwner.MANUAL_ACTIVITY && overlayRoot != null) {
            logOrb("Removing manual overlay ($reason) monotonicNs=${System.nanoTime()}")
            removeOverlayImmediately(reason = reason)
        }
    }

    fun dismissWakeOverlayImmediatelyIfShowing(reason: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { dismissWakeOverlayImmediatelyIfShowing(reason) }
            return
        }
        if (activeOwner == OverlayOwner.WAKE_ROOT && overlayRoot != null) {
            removeOverlayImmediately(reason = reason)
        } else {
            // If wake callbacks somehow remained without a window, ensure one-shot completion
            activeWakeSession?.let {
                activeWakeSession = null
                it.completeOnce(System.nanoTime(), reason)
            }
        }
    }

    fun dismissOverlay(reason: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { dismissOverlay(reason) }
            return
        }
        wakeAutoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        wakeAutoDismissRunnable = null
        val root = overlayRoot
        val orbView = overlayOrbView
        if (root == null || orbView == null) {
            val pending = activeWakeSession
            activeWakeSession = null
            pending?.completeOnce(System.nanoTime(), reason)
            _state.update { it.copy(overlayVisible = false, overlayOwner = null) }
            updateStatsPollingState()
            return
        }
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isInteractive = powerManager?.isInteractive ?: true
        val nowNs = System.nanoTime()
        val action = activeWakeSession?.beginDismiss(nowNs, isInteractive)
            ?: WakeDismissPolicy.decideOnDismiss(isInteractive)

        if (action == WakeDismissAction.COMPLETE_IMMEDIATELY_SCREEN_OFF) {
            logOrb("Screen OFF: immediate dismiss completion ($reason) monotonicNs=$nowNs")
            removeOverlayImmediately(reason = "${reason}_screen_off")
            return
        }

        logOrb("Dismiss requested ($reason) monotonicNs=$nowNs")
        dismissTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        val timeoutRunnable = Runnable {
            dismissTimeoutRunnable = null
            if (overlayRoot != null || activeWakeSession != null) {
                logOrb("Dismiss timeout (${WakeDismissPolicy.DISMISS_TIMEOUT_MS}ms): forcing immediate removal ($reason)")
                removeOverlayImmediately(reason = "${reason}_dismiss_timeout")
            }
        }
        dismissTimeoutRunnable = timeoutRunnable
        mainHandler.postDelayed(timeoutRunnable, WakeDismissPolicy.DISMISS_TIMEOUT_MS)

        orbView.startDismiss {
            removeOverlayImmediately(reason = reason)
        }
    }

    private fun attachOrUpdateOverlay(
        owner: OverlayOwner,
        initialState: OrbVisualState,
        forcedCaption: String?,
        showRequestedNanos: Long,
        wakeCallbacks: WakeOverlayCompletionGate?,
    ): Result<Unit> {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            val msg = "Overlay attach must be invoked on the main thread"
            logOrb("Overlay attach failed: $msg")
            _state.update { it.copy(overlayVisible = false, overlayError = msg) }
            return Result.failure(IllegalStateException(msg))
        }

        // Complete any existing wake overlay callback cleanly before replacing the window
        if (overlayRoot != null) {
            removeOverlayImmediately(reason = "replaced_by_${owner.name.lowercase()}")
        }

        val wm = (appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
            ?: return Result.failure(IllegalStateException("WindowManager unavailable"))
        windowManager = wm

        val dm = appContext.resources.displayMetrics
        val density = dm.density
        val screenWidthPx = dm.widthPixels
        val orbSizePx = (OrbGeometry.OVERLAY_ORB_DP * density).roundToInt()
        val captionAreaPx = (OrbGeometry.OVERLAY_CAPTION_AREA_DP * density).roundToInt()

        val snapshot = _state.value
        val captionStr = forcedCaption ?: OrbCaptions.defaultFor(initialState, snapshot.speakingCaptionText)

        val captionView = TextView(appContext).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            val padH = (12 * density).roundToInt()
            val padV = (6 * density).roundToInt()
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24f * density
                setColor(Color.argb(214, 10, 10, 11))
                setStroke(maxOf(1, (1 * density).roundToInt()), Color.argb(140, 63, 63, 70))
            }
            text = captionStr
            visibility = if (captionStr.isEmpty()) View.INVISIBLE else View.VISIBLE
            alpha = 0f
        }

        val measuredCaptionWidth = if (captionStr.isNotEmpty()) {
            val maxW = (OrbGeometry.OVERLAY_MAX_WIDTH_DP * density).roundToInt()
            captionView.measure(
                View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(captionAreaPx, View.MeasureSpec.AT_MOST),
            )
            captionView.measuredWidth
        } else {
            orbSizePx
        }

        val cutout = DisplayCutoutCache.cachedCutout
        val placement = OrbGeometry.computeOverlayPlacement(
            screenWidthPx = screenWidthPx,
            density = density,
            measuredCaptionWidthPx = measuredCaptionWidth,
            cutoutRect = cutout,
        )

        val cutoutDesc = if (cutout != null) {
            "cutout=[${cutout.left},${cutout.top}..${cutout.right},${cutout.bottom}]"
        } else {
            "cutout=fallback_top_centre"
        }
        logOrb(
            String.format(
                Locale.US,
                "Show overlay requested (%s): %s win=(%d,%d %dx%d) startOffset=(%.2f, %.2f) mode=SHORT_EDGES monotonicNs=%d",
                owner.name,
                cutoutDesc,
                placement.windowX,
                placement.windowY,
                placement.windowWidthPx,
                placement.windowHeightPx,
                placement.startOffsetX,
                placement.startOffsetY,
                showRequestedNanos,
            ),
        )

        activeWakeSession = wakeCallbacks
        activeOwner = owner

        val orbView = OrbSurfaceView(
            context = appContext,
            viewSizeDp = OrbGeometry.OVERLAY_ORB_DP,
            isOverlay = true,
            statsTracker = statsTracker,
            onFirstFrameDrawn = { frameNanos, _ ->
                if (activeOwner == owner && activeWakeSession === wakeCallbacks) {
                    wakeCallbacks?.recordFirstFrame(frameNanos)
                }
            },
            onFirstFrameDrawnSync = { frameNanos ->
                if (activeOwner == owner && activeWakeSession === wakeCallbacks) {
                    wakeCallbacks?.recordFirstFrame(frameNanos)
                }
            },
            onCaptionAlphaChanged = { alphaVal ->
                val cv = overlayCaptionView ?: return@OrbSurfaceView
                cv.alpha = alphaVal
                if (cv.text.isNullOrEmpty()) {
                    cv.visibility = View.INVISIBLE
                } else {
                    cv.visibility = View.VISIBLE
                }
            },
            onGlError = { err ->
                _state.update { it.copy(glError = err) }
            },
            logSink = { msg -> logOrb(msg) },
        ).apply {
            setOrbState(initialState)
            setTier(snapshot.tier)
            setVoiceControl(snapshot.manualVoiceLevel, snapshot.simulateVoice)
        }

        val rootLayout = OverlayContainerView(
            context = appContext,
            orbCenterX = placement.windowWidthPx / 2f,
            orbCenterY = orbSizePx / 2f,
            stopRadiusPx = OrbGeometry.STOP_TAP_RADIUS_DP * density,
            touchSlopPx = ViewConfiguration.get(appContext).scaledTouchSlop.toFloat(),
            onOrbStopTapped = { onEmergencyStopTriggered("overlay") },
        ).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            addView(
                orbView,
                LinearLayout.LayoutParams(orbSizePx, orbSizePx).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                },
            )
            addView(
                FrameLayout(appContext).apply {
                    addView(
                        captionView,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                        ),
                    )
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    captionAreaPx,
                ),
            )
        }

        val lp = WindowManager.LayoutParams(
            placement.windowWidthPx,
            placement.windowHeightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = placement.windowX
            y = placement.windowY
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        return runCatching {
            wm.addView(rootLayout, lp)
            overlayRoot = rootLayout
            overlayOrbView = orbView
            overlayCaptionView = captionView
            overlayParams = lp

            registerScreenReceiver()
            updateStatsPollingState()

            // Verify after layout whether OEM clamped negative y to 0.
            rootLayout.post {
                val winLoc = IntArray(2)
                rootLayout.getLocationOnScreen(winLoc)
                val clamped = placement.windowY < 0 && winLoc[1] >= 0
                if (clamped) {
                    logOrb("OEM clamped negative overlay y=${placement.windowY} to y=${winLoc[1]}")
                }
                val placementMsg = "cutout=${if (placement.usedCutoutFallback) "fallback_top_centre" else "cached"} " +
                    "win=${placement.windowWidthPx}x${placement.windowHeightPx} y=${winLoc[1]} " +
                    "cutoutMode=SHORT_EDGES${if (clamped) " (clamped)" else ""}"
                _state.update { it.copy(overlayPlacementSummary = placementMsg) }
            }

            _state.update {
                it.copy(
                    overlayVisible = true,
                    overlayOwner = owner,
                    overlayError = null,
                )
            }

            val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val isInteractive = powerManager?.isInteractive ?: true
            orbView.startEntrance(
                showRequestedNanos = showRequestedNanos,
                startOffsetX = placement.startOffsetX,
                startOffsetY = placement.startOffsetY,
            )
            if (!isInteractive) {
                orbView.onHostPause()
            }
        }.onFailure { error ->
            val reason = "${error::class.java.simpleName}: ${error.message ?: "WindowManager.addView failed"}"
            Log.e(OrbSurfaceView.TAG_LOG, "Overlay attach failed: $reason", error)
            logOrb("Overlay attach failed: $reason")
            orbView.releaseView()
            activeOwner = null
            activeWakeSession = null
            updateStatsPollingState()
            _state.update {
                it.copy(
                    overlayVisible = false,
                    overlayOwner = null,
                    overlayError = reason,
                )
            }
        }
    }

    private fun updateOverlayCaptionText() {
        val cv = overlayCaptionView ?: return
        if (activeOwner == OverlayOwner.WAKE_ROOT) return
        val s = _state.value
        val text = OrbCaptions.defaultFor(s.visualState, s.speakingCaptionText)
        cv.text = text
        cv.visibility = if (text.isEmpty()) View.INVISIBLE else View.VISIBLE
    }

    private fun removeOverlayImmediately(reason: String) {
        wakeAutoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        wakeAutoDismissRunnable = null
        dismissTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissTimeoutRunnable = null
        unregisterScreenReceiver()

        val orbView = overlayOrbView
        val root = overlayRoot
        val wm = windowManager
        val dismissedOwner = activeOwner
        val bucket = orbView?.currentBucket() ?: OrbSurfaceBucket.of(isOverlay = true, tier = _state.value.tier)
        val wakeSessionToComplete = activeWakeSession

        // Ensure a first frame already drawn on GL thread is never lost even if replacement runs
        // before the main-thread post executes.
        val latchedFirstFrame = orbView?.peekLatchedFirstFrameNanos()
        if (dismissedOwner == OverlayOwner.WAKE_ROOT && latchedFirstFrame != null) {
            wakeSessionToComplete?.recordFirstFrame(latchedFirstFrame)
        }

        orbView?.releaseView()
        if (root != null && wm != null) {
            runCatching { wm.removeViewImmediate(root) }
                .onFailure { err -> Log.w(OrbSurfaceView.TAG_LOG, "removeViewImmediate failed: ${err.message}") }
        }

        overlayRoot = null
        overlayOrbView = null
        overlayCaptionView = null
        overlayParams = null
        activeOwner = null
        activeWakeSession = null

        val bucketSummary = statsTracker.formatBucketSummaryLine(bucket)
        logOrb("Overlay removed ($reason, owner=$dismissedOwner) monotonicNs=${System.nanoTime()} | $bucketSummary")

        _state.update {
            it.copy(
                overlayVisible = false,
                overlayOwner = null,
                bucketSnapshots = statsTracker.snapshotAll(),
            )
        }
        updateStatsPollingState()

        if (dismissedOwner == OverlayOwner.WAKE_ROOT && wakeSessionToComplete != null) {
            wakeSessionToComplete.completeOnce(System.nanoTime(), reason)
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        appContext.registerReceiver(screenReceiver, filter)
        screenReceiverRegistered = true
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { appContext.unregisterReceiver(screenReceiver) }
        screenReceiverRegistered = false
    }

    private fun logOrb(message: String) {
        Log.i(OrbSurfaceView.TAG_LOG, message)
        measurementSink?.log("ORB", message)
    }

    private class OverlayContainerView(
        context: Context,
        private val orbCenterX: Float,
        private val orbCenterY: Float,
        private val stopRadiusPx: Float,
        private val touchSlopPx: Float,
        private val onOrbStopTapped: () -> Unit,
    ) : LinearLayout(context) {

        private var trackingOrbTap = false
        private var downX = 0f
        private var downY = 0f

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            return when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val insideOrbCircle = hypot(ev.x - orbCenterX, ev.y - orbCenterY) <= stopRadiusPx
                    if (insideOrbCircle) {
                        trackingOrbTap = true
                        downX = ev.x
                        downY = ev.y
                        true
                    } else {
                        trackingOrbTap = false
                        false
                    }
                }
                else -> false
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            return when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val insideOrbCircle = hypot(event.x - orbCenterX, event.y - orbCenterY) <= stopRadiusPx
                    if (insideOrbCircle) {
                        trackingOrbTap = true
                        downX = event.x
                        downY = event.y
                        true
                    } else {
                        trackingOrbTap = false
                        false
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!trackingOrbTap) {
                        false
                    } else {
                        val moved = hypot(event.x - downX, event.y - downY)
                        if (moved > maxOf(touchSlopPx, 24f)) {
                            trackingOrbTap = false
                        }
                        true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (trackingOrbTap) {
                        trackingOrbTap = false
                        val moved = hypot(event.x - downX, event.y - downY)
                        val stillInRadius = hypot(event.x - orbCenterX, event.y - orbCenterY) <= stopRadiusPx * 1.15f
                        if (moved <= maxOf(touchSlopPx, 24f) && stillInRadius) {
                            onOrbStopTapped()
                        }
                        true
                    } else {
                        false
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    trackingOrbTap = false
                    false
                }
                else -> false
            }
        }
    }

    companion object {
        private const val WAKE_OVERLAY_HOLD_MS = 3_000L
        private const val STATS_REFRESH_INTERVAL_MS = 250L
    }
}

interface OrbControllerProvider {
    val orbOverlayController: OrbOverlayController
}
