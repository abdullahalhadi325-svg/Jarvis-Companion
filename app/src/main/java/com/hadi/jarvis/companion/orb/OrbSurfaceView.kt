package com.hadi.jarvis.companion.orb

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.Display
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10

/**
 * Reusable transparent OpenGL ES 2.0 orb view powered by [GLSurfaceView] + [Choreographer].
 * Renders the approved ES 1.00 particle orb shader with premultiplied alpha so it composites
 * identically over dark or light backgrounds inside the app and in a system overlay window.
 */
class OrbSurfaceView(
    context: Context,
    private val viewSizeDp: Int,
    private val isOverlay: Boolean,
    private val statsTracker: OrbFrameStatsTracker,
    private val onFirstFrameDrawn: (frameTimeNanos: Long, latencyMs: Double) -> Unit = { _, _ -> },
    private val onFirstFrameDrawnSync: (frameTimeNanos: Long) -> Unit = {},
    private val onCaptionAlphaChanged: (Float) -> Unit = {},
    private val onGlError: (String?) -> Unit = {},
    private val logSink: (String) -> Unit = { Log.i(TAG_LOG, it) },
) : GLSurfaceView(context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val renderer = OrbGlRenderer()

    @Volatile
    private var activeRendering = false
    private var choreographerRunning = false
    private var lastSubmittedChoreographerNanos = 0L
    private var glPaused = false

    @Volatile
    private var latchedFirstFrameNanos: Long? = null

    private var lastFixedWidthPx = -1
    private var lastFixedHeightPx = -1

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!choreographerRunning || !activeRendering) return
            val tier = renderer.currentTier()
            val shouldRender = when (tier) {
                OrbTier.FULL -> true
                OrbTier.LIGHT -> {
                    // 30 ms threshold lands cleanly on every 2nd vsync at 60 Hz, 3rd at 90 Hz, 4th at 120 Hz -> ~30 fps.
                    lastSubmittedChoreographerNanos == 0L ||
                        (frameTimeNanos - lastSubmittedChoreographerNanos) >= LIGHT_TIER_INTERVAL_NS
                }
            }
            if (shouldRender && renderer.trySubmitChoreographerFrameTime(frameTimeNanos)) {
                lastSubmittedChoreographerNanos = frameTimeNanos
                requestRender()
            }
            if (choreographerRunning && activeRendering) {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(Rgba8888ConfigChooser { msg -> logSink(msg) })
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            updateSurfaceFixedSize(w, h, renderer.currentTier(), logChange = true)
        }
    }

    fun setOrbState(state: OrbVisualState) {
        renderer.setVisualState(state)
    }

    fun setVoiceControl(manualLevel: Float, simulate: Boolean) {
        renderer.setVoiceControl(manualLevel, simulate)
    }

    fun setTier(tier: OrbTier) {
        val prevTier = renderer.currentTier()
        val changed = renderer.setTier(tier)
        if (changed) {
            statsTracker.onBucketTransition(
                fromBucket = OrbSurfaceBucket.of(isOverlay = isOverlay, tier = prevTier),
                toBucket = OrbSurfaceBucket.of(isOverlay = isOverlay, tier = tier),
            )
            val w = width
            val h = height
            if (w > 0 && h > 0) {
                updateSurfaceFixedSize(w, h, tier, logChange = true)
            }
            lastSubmittedChoreographerNanos = 0L
        }
    }

    fun peekLatchedFirstFrameNanos(): Long? = latchedFirstFrameNanos

    fun startEntrance(
        showRequestedNanos: Long,
        startOffsetX: Float,
        startOffsetY: Float,
        onEntranceFinished: () -> Unit = {},
    ) {
        latchedFirstFrameNanos = null
        val bucket = currentBucket()
        statsTracker.markShowRequested(bucket, showRequestedNanos)
        renderer.beginEntrance(
            showRequestedNanos = showRequestedNanos,
            startOffsetX = startOffsetX,
            startOffsetY = startOffsetY,
            onEntranceFinished = onEntranceFinished,
        )
        setRenderActive(true)
    }

    fun startDismiss(onDismissFinished: () -> Unit) {
        renderer.beginDismiss {
            mainHandler.post {
                setRenderActive(false)
                onDismissFinished()
            }
        }
        if (!activeRendering) {
            setRenderActive(true)
        }
    }

    fun setRenderActive(active: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { setRenderActive(active) }
            return
        }
        if (activeRendering == active) return
        activeRendering = active
        if (active) {
            if (glPaused) {
                onResume()
                glPaused = false
            }
            renderer.onRenderingResumed()
            lastSubmittedChoreographerNanos = 0L
            statsTracker.onBucketTransition(fromBucket = null, toBucket = currentBucket())
            logSurfaceConfigSnapshot("rendering_started")
            startChoreographer()
        } else {
            stopChoreographer()
            statsTracker.onPauseOrStop(currentBucket())
            renderer.onRenderingPaused()
            if (!glPaused) {
                onPause()
                glPaused = true
            }
        }
    }

    fun onHostPause() {
        setRenderActive(false)
    }

    fun onHostResume(shouldRender: Boolean) {
        if (shouldRender) {
            setRenderActive(true)
        }
    }

    fun releaseView() {
        stopChoreographer()
        activeRendering = false
        statsTracker.onPauseOrStop(currentBucket())
        renderer.resetClocks()
        if (!glPaused) {
            onPause()
            glPaused = true
        }
    }

    fun currentBucket(): OrbSurfaceBucket =
        OrbSurfaceBucket.of(isOverlay = isOverlay, tier = renderer.currentTier())

    private fun startChoreographer() {
        if (choreographerRunning) return
        choreographerRunning = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stopChoreographer() {
        if (!choreographerRunning) return
        choreographerRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    private fun updateSurfaceFixedSize(
        viewWidthPx: Int,
        viewHeightPx: Int,
        tier: OrbTier,
        logChange: Boolean,
    ) {
        val surfW = OrbGeometry.computeRenderSurfacePx(viewSizeDp, viewWidthPx, tier)
        val surfH = OrbGeometry.computeRenderSurfacePx(viewSizeDp, viewHeightPx, tier)
        if (surfW != lastFixedWidthPx || surfH != lastFixedHeightPx) {
            lastFixedWidthPx = surfW
            lastFixedHeightPx = surfH
            holder.setFixedSize(surfW, surfH)
        }
        val hz = queryDisplayRefreshRateHz()
        statsTracker.recordSurfaceConfig(
            bucket = OrbSurfaceBucket.of(isOverlay, tier),
            widthPx = surfW,
            heightPx = surfH,
            scalePxPerDp = tier.pxPerDp,
            refreshRateHz = hz,
        )
        if (logChange) {
            logSurfaceConfigSnapshot("config_updated", surfW, surfH, tier, hz)
        }
    }

    private fun logSurfaceConfigSnapshot(
        reason: String,
        surfW: Int = lastFixedWidthPx.coerceAtLeast(1),
        surfH: Int = lastFixedHeightPx.coerceAtLeast(1),
        tier: OrbTier = renderer.currentTier(),
        hz: Float = queryDisplayRefreshRateHz(),
    ) {
        val kind = if (isOverlay) "overlay" else "in_app"
        logSink(
            String.format(
                Locale.US,
                "Surface[$kind/$reason]: tier=${tier.label} surface=${surfW}x${surfH}px scale=%.2fpx/dp refresh=%.1fHz",
                tier.pxPerDp,
                hz,
            ),
        )
    }

    private fun queryDisplayRefreshRateHz(): Float {
        val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.display
        } else {
            @Suppress("DEPRECATION")
            (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                ?.getDisplay(Display.DEFAULT_DISPLAY)
        }
        return display?.refreshRate ?: 60f
    }

    private enum class AnimPhase {
        IDLE_STEADY,
        ENTERING,
        DISMISSING,
    }

    private inner class OrbGlRenderer : Renderer {
        private val lock = Any()

        private var fullProgramId = 0
        private var lightProgramId = 0
        private var activeProgramId = 0
        private var compiledTier: OrbTier? = null

        private var aPosLoc = -1
        private var uResLoc = -1
        private var uTimeLoc = -1
        private var uVoiceLoc = -1
        private var uScaleLoc = -1
        private var uOffsetLoc = -1
        private var uAlphaLoc = -1
        private var uGlowLoc = -1
        private var uBeatAmpLoc = -1
        private var uBeatPhaseLoc = -1

        private var surfaceWidthPx = 1
        private var surfaceHeightPx = 1

        private var tier = OrbTier.FULL
        private var targetState = OrbVisualState.IDLE
        private var fromParams = OrbStateTable.forState(OrbVisualState.IDLE)
        private var toParams = OrbStateTable.forState(OrbVisualState.IDLE)
        private var stateTransitionElapsedMs = OrbDynamics.STATE_TRANSITION_MS

        private var manualVoiceLevel = 0.35f
        private var simulateVoice = false
        private var smoothedVoice = 0f

        private var realClockSeconds = 0.0
        private var morphClockSeconds = 0.0
        private var beatPhaseCycles = 0.0

        private var animPhase = AnimPhase.IDLE_STEADY
        private var animElapsedMs = 0.0
        private var startOffsetX = 0f
        private var startOffsetY = 0f
        private var showRequestedNanos = 0L
        private var awaitingFirstFrame = false
        private var onEntranceFinished: (() -> Unit)? = null
        private var onDismissFinished: (() -> Unit)? = null

        // Track last rendered transform so dismissing mid-entrance continues with zero jump
        private var lastScaleOut = 1f
        private var lastAlphaOut = 1f
        private var lastOffXOut = 0f
        private var lastOffYOut = 0f
        private var lastCapAlpha = 1f

        private var dismissFromScale = 1f
        private var dismissFromAlpha = 1f
        private var dismissFromOffX = 0f
        private var dismissFromOffY = 0f
        private var dismissFromCapAlpha = 1f

        private var lastTickNanos = 0L
        private val frameTimeLock = Any()
        private var pendingChoreographerNanos = 0L
        private var renderPendingConsume = false
        private var lastCaptionAlphaSent = -1f

        private val quadBuffer: FloatBuffer = ByteBuffer
            .allocateDirect(6 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f))
                position(0)
            }

        fun currentTier(): OrbTier = synchronized(lock) { tier }

        fun trySubmitChoreographerFrameTime(frameTimeNanos: Long): Boolean = synchronized(frameTimeLock) {
            if (renderPendingConsume) {
                false
            } else {
                pendingChoreographerNanos = frameTimeNanos
                renderPendingConsume = true
                true
            }
        }

        fun setVisualState(newState: OrbVisualState) {
            synchronized(lock) {
                if (targetState == newState) return
                val progress = (stateTransitionElapsedMs / OrbDynamics.STATE_TRANSITION_MS)
                    .coerceIn(0.0, 1.0)
                    .toFloat()
                fromParams = OrbStateTable.lerp(fromParams, toParams, progress)
                toParams = OrbStateTable.forState(newState)
                targetState = newState
                stateTransitionElapsedMs = 0.0
            }
        }

        fun setVoiceControl(manual: Float, simulate: Boolean) {
            synchronized(lock) {
                manualVoiceLevel = manual.coerceIn(0f, 1f)
                simulateVoice = simulate
            }
        }

        fun setTier(newTier: OrbTier): Boolean = synchronized(lock) {
            if (tier == newTier) return false
            tier = newTier
            true
        }

        fun beginEntrance(
            showRequestedNanos: Long,
            startOffsetX: Float,
            startOffsetY: Float,
            onEntranceFinished: () -> Unit,
        ) {
            synchronized(frameTimeLock) {
                pendingChoreographerNanos = 0L
                renderPendingConsume = false
            }
            synchronized(lock) {
                this.realClockSeconds = 0.0
                this.morphClockSeconds = 0.0
                this.beatPhaseCycles = 0.0
                this.smoothedVoice = 0f
                this.lastTickNanos = 0L
                this.showRequestedNanos = showRequestedNanos
                this.awaitingFirstFrame = true
                this.startOffsetX = startOffsetX
                this.startOffsetY = startOffsetY
                this.lastScaleOut = OrbDynamics.ENTRANCE_START_SCALE
                this.lastAlphaOut = OrbDynamics.ENTRANCE_START_ALPHA
                this.lastOffXOut = startOffsetX
                this.lastOffYOut = startOffsetY
                this.lastCapAlpha = 0f
                this.animPhase = AnimPhase.ENTERING
                this.animElapsedMs = 0.0
                this.onEntranceFinished = onEntranceFinished
                this.onDismissFinished = null
                this.lastCaptionAlphaSent = -1f
            }
        }

        fun beginDismiss(onDismissFinished: () -> Unit) {
            synchronized(lock) {
                if (animPhase == AnimPhase.DISMISSING) {
                    this.onDismissFinished = onDismissFinished
                    return
                }
                // Snapshot current animated transform so dismissing during entrance has zero jump
                this.dismissFromScale = lastScaleOut
                this.dismissFromAlpha = lastAlphaOut
                this.dismissFromOffX = lastOffXOut
                this.dismissFromOffY = lastOffYOut
                this.dismissFromCapAlpha = lastCapAlpha
                this.lastTickNanos = 0L
                this.animPhase = AnimPhase.DISMISSING
                this.animElapsedMs = 0.0
                this.onEntranceFinished = null
                this.onDismissFinished = onDismissFinished
            }
        }

        fun onRenderingResumed() {
            synchronized(lock) {
                lastTickNanos = 0L
            }
        }

        fun onRenderingPaused() {
            synchronized(frameTimeLock) {
                pendingChoreographerNanos = 0L
                renderPendingConsume = false
            }
            synchronized(lock) {
                lastTickNanos = 0L
            }
        }

        fun resetClocks() {
            synchronized(frameTimeLock) {
                pendingChoreographerNanos = 0L
                renderPendingConsume = false
            }
            synchronized(lock) {
                realClockSeconds = 0.0
                morphClockSeconds = 0.0
                beatPhaseCycles = 0.0
                smoothedVoice = 0f
                lastTickNanos = 0L
                awaitingFirstFrame = false
                animPhase = AnimPhase.IDLE_STEADY
                animElapsedMs = 0.0
            }
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            // Recompile shader variants cleanly on surface creation / EGL context loss
            // without touching CPU animation clocks, state, tier, or caption.
            fullProgramId = 0
            lightProgramId = 0
            activeProgramId = 0
            compiledTier = null
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_STENCIL_TEST)
            GLES20.glDisable(GLES20.GL_BLEND)
            ensureProgramForCurrentTier()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            surfaceWidthPx = maxOf(1, width)
            surfaceHeightPx = maxOf(1, height)
            GLES20.glViewport(0, 0, surfaceWidthPx, surfaceHeightPx)
        }

        override fun onDrawFrame(gl: GL10?) {
            val desiredTier = synchronized(lock) { tier }
            if (compiledTier != desiredTier || activeProgramId == 0) {
                if (!ensureProgramForTier(desiredTier)) {
                    GLES20.glClearColor(0f, 0f, 0f, 0f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    return
                }
            }

            // Require a genuine Choreographer frameTimeNanos before drawing/stamping the first entrance frame
            // or recording frame deltas. An implicit OS surface draw before Choreographer ticks clears transparently.
            val choreoFrameNanos = synchronized(frameTimeLock) {
                val ts = pendingChoreographerNanos
                pendingChoreographerNanos = 0L
                renderPendingConsume = false
                ts
            }
            if (choreoFrameNanos <= 0L) {
                GLES20.glClearColor(0f, 0f, 0f, 0f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                return
            }
            val frameTimeNanos = choreoFrameNanos

            var fireFirstFrame = false
            var firstFrameLatencyMs = 0.0
            var fireEntranceDone: (() -> Unit)? = null
            var fireDismissDone: (() -> Unit)? = null
            var captionAlphaToReport: Float? = null

            val uTimeVal: Float
            val uBeatPhaseVal: Float
            val uVoiceVal: Float
            val uScaleVal: Float
            val uOffXVal: Float
            val uOffYVal: Float
            val uAlphaVal: Float
            val uGlowVal: Float
            val uBeatAmpVal: Float
            val bucketSnapshot: OrbSurfaceBucket

            synchronized(lock) {
                bucketSnapshot = OrbSurfaceBucket.of(isOverlay, tier)
                val rawDtSeconds = if (lastTickNanos > 0L && frameTimeNanos > lastTickNanos) {
                    ((frameTimeNanos - lastTickNanos) / 1_000_000_000.0).coerceAtLeast(0.0)
                } else {
                    0.0
                }
                val dtSeconds = rawDtSeconds.coerceAtMost(0.1)
                lastTickNanos = frameTimeNanos
                val dtMs = dtSeconds * 1_000.0

                stateTransitionElapsedMs = minOf(
                    OrbDynamics.STATE_TRANSITION_MS,
                    stateTransitionElapsedMs + dtMs,
                )
                val stateProgress = (stateTransitionElapsedMs / OrbDynamics.STATE_TRANSITION_MS)
                    .coerceIn(0.0, 1.0)
                    .toFloat()
                val currentParams = OrbStateTable.lerp(fromParams, toParams, stateProgress)

                realClockSeconds = OrbDynamics.advanceRealClockSeconds(realClockSeconds, rawDtSeconds)
                morphClockSeconds += dtSeconds * currentParams.swirl
                beatPhaseCycles = (beatPhaseCycles + dtSeconds * currentParams.beatRate) % 1000.0

                val targetVoice = if (simulateVoice) {
                    OrbDynamics.simulateVoiceEnvelope(realClockSeconds)
                } else {
                    manualVoiceLevel
                }
                smoothedVoice = if (dtSeconds > 0.0) {
                    OrbDynamics.smoothVoiceStep(smoothedVoice, targetVoice, dtSeconds)
                } else {
                    smoothedVoice
                }
                uVoiceVal = OrbDynamics.effectiveVoice(smoothedVoice, currentParams.voiceGain)

                var scaleOut = 1f
                var alphaOut = 1f
                var offXOut = 0f
                var offYOut = 0f
                var capAlpha = 1f

                when (animPhase) {
                    AnimPhase.IDLE_STEADY -> {
                        // Audio-reactive beat: orb visibly swells with each syllable's volume.
                        scaleOut = 1f + 0.07f * uVoiceVal
                        alphaOut = 1f
                        offXOut = 0f
                        offYOut = 0f
                        capAlpha = 1f
                    }

                    AnimPhase.ENTERING -> {
                        animElapsedMs += dtMs
                        val p = (animElapsedMs / OrbDynamics.ENTRANCE_DURATION_MS).toFloat().coerceIn(0f, 1f)
                        val eased = OrbDynamics.decelerateEase(p)
                        scaleOut = OrbDynamics.ENTRANCE_START_SCALE +
                            (1f - OrbDynamics.ENTRANCE_START_SCALE) * eased
                        val alphaP = (animElapsedMs / OrbDynamics.ENTRANCE_ALPHA_FADE_MS).toFloat().coerceIn(0f, 1f)
                        alphaOut = OrbDynamics.ENTRANCE_START_ALPHA +
                            (1f - OrbDynamics.ENTRANCE_START_ALPHA) * alphaP
                        offXOut = startOffsetX * (1f - eased)
                        offYOut = startOffsetY * (1f - eased)
                        capAlpha = OrbDynamics.captionAlphaDuringEntrance(p)
                        if (animElapsedMs >= OrbDynamics.ENTRANCE_DURATION_MS) {
                            animPhase = AnimPhase.IDLE_STEADY
                            capAlpha = 1f
                            fireEntranceDone = onEntranceFinished
                            onEntranceFinished = null
                        }
                    }

                    AnimPhase.DISMISSING -> {
                        animElapsedMs += dtMs
                        val p = (animElapsedMs / OrbDynamics.DISMISS_DURATION_MS).toFloat().coerceIn(0f, 1f)
                        val eased = OrbDynamics.decelerateEase(p)
                        scaleOut = dismissFromScale + (OrbDynamics.ENTRANCE_START_SCALE - dismissFromScale) * eased
                        alphaOut = (dismissFromAlpha * (1f - p)).coerceIn(0f, 1f)
                        offXOut = dismissFromOffX + (startOffsetX - dismissFromOffX) * eased
                        offYOut = dismissFromOffY + (startOffsetY - dismissFromOffY) * eased
                        val fadePortion = if (p >= 0.40f) 0f else (1f - (p / 0.40f)).coerceIn(0f, 1f)
                        capAlpha = dismissFromCapAlpha * fadePortion
                        if (animElapsedMs >= OrbDynamics.DISMISS_DURATION_MS) {
                            realClockSeconds = 0.0
                            morphClockSeconds = 0.0
                            beatPhaseCycles = 0.0
                            smoothedVoice = 0f
                            lastTickNanos = 0L
                            animPhase = AnimPhase.IDLE_STEADY
                            capAlpha = 0f
                            fireDismissDone = onDismissFinished
                            onDismissFinished = null
                        }
                    }
                }

                lastScaleOut = scaleOut
                lastAlphaOut = alphaOut
                lastOffXOut = offXOut
                lastOffYOut = offYOut
                lastCapAlpha = capAlpha

                if (kotlin.math.abs(capAlpha - lastCaptionAlphaSent) >= 0.01f ||
                    (capAlpha == 0f && lastCaptionAlphaSent != 0f) ||
                    (capAlpha == 1f && lastCaptionAlphaSent != 1f)
                ) {
                    lastCaptionAlphaSent = capAlpha
                    captionAlphaToReport = capAlpha
                }

                if (awaitingFirstFrame) {
                    awaitingFirstFrame = false
                    fireFirstFrame = true
                    latchedFirstFrameNanos = frameTimeNanos
                    firstFrameLatencyMs = statsTracker.recordFirstFrameDrawn(
                        bucket = bucketSnapshot,
                        showRequestedNanos = showRequestedNanos,
                        firstFrameNanos = frameTimeNanos,
                    )
                }

                uTimeVal = morphClockSeconds.toFloat()
                uBeatPhaseVal = beatPhaseCycles.toFloat()
                uScaleVal = scaleOut
                uOffXVal = offXOut
                uOffYVal = offYOut
                uAlphaVal = alphaOut
                uGlowVal = currentParams.glow
                uBeatAmpVal = currentParams.beatAmp
            }

            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(activeProgramId)

            GLES20.glUniform2f(uResLoc, surfaceWidthPx.toFloat(), surfaceHeightPx.toFloat())
            GLES20.glUniform1f(uTimeLoc, uTimeVal)
            GLES20.glUniform1f(uVoiceLoc, uVoiceVal)
            GLES20.glUniform1f(uScaleLoc, uScaleVal)
            GLES20.glUniform2f(uOffsetLoc, uOffXVal, uOffYVal)
            GLES20.glUniform1f(uAlphaLoc, uAlphaVal)
            GLES20.glUniform1f(uGlowLoc, uGlowVal)
            GLES20.glUniform1f(uBeatAmpLoc, uBeatAmpVal)
            GLES20.glUniform1f(uBeatPhaseLoc, uBeatPhaseVal)

            quadBuffer.position(0)
            GLES20.glEnableVertexAttribArray(aPosLoc)
            GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, quadBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)

            statsTracker.onFrameRendered(bucketSnapshot, frameTimeNanos)

            captionAlphaToReport?.let { alpha ->
                mainHandler.post { onCaptionAlphaChanged(alpha) }
            }
            if (fireFirstFrame) {
                onFirstFrameDrawnSync(frameTimeNanos)
                logSink(
                    String.format(
                        Locale.US,
                        "First orb frame drawn (%s): t_orb_first_frame=%d ns latency=%.1f ms",
                        bucketSnapshot.label,
                        frameTimeNanos,
                        firstFrameLatencyMs,
                    ),
                )
                mainHandler.post { onFirstFrameDrawn(frameTimeNanos, firstFrameLatencyMs) }
            }
            fireEntranceDone?.let { cb ->
                logSink(
                    String.format(
                        Locale.US,
                        "Entrance finished (%s): monotonicNs=%d",
                        bucketSnapshot.label,
                        System.nanoTime(),
                    ),
                )
                mainHandler.post(cb)
            }
            fireDismissDone?.let { cb ->
                logSink(
                    String.format(
                        Locale.US,
                        "Dismiss finished (%s): monotonicNs=%d",
                        bucketSnapshot.label,
                        System.nanoTime(),
                    ),
                )
                mainHandler.post(cb)
            }
        }

        private fun ensureProgramForCurrentTier(): Boolean =
            ensureProgramForTier(synchronized(lock) { tier })

        private fun ensureProgramForTier(targetTier: OrbTier): Boolean {
            val cached = when (targetTier) {
                OrbTier.FULL -> fullProgramId
                OrbTier.LIGHT -> lightProgramId
            }
            val progId = if (cached != 0) {
                cached
            } else {
                val fragSource = OrbShader.fragmentShaderFor(targetTier)
                val built = buildProgram(OrbShader.VERT, fragSource, targetTier) ?: return false
                when (targetTier) {
                    OrbTier.FULL -> fullProgramId = built
                    OrbTier.LIGHT -> lightProgramId = built
                }
                built
            }
            activeProgramId = progId
            compiledTier = targetTier
            aPosLoc = GLES20.glGetAttribLocation(progId, "aPos")
            uResLoc = GLES20.glGetUniformLocation(progId, "uRes")
            uTimeLoc = GLES20.glGetUniformLocation(progId, "uTime")
            uVoiceLoc = GLES20.glGetUniformLocation(progId, "uVoice")
            uScaleLoc = GLES20.glGetUniformLocation(progId, "uScale")
            uOffsetLoc = GLES20.glGetUniformLocation(progId, "uOffset")
            uAlphaLoc = GLES20.glGetUniformLocation(progId, "uAlpha")
            uGlowLoc = GLES20.glGetUniformLocation(progId, "uGlow")
            uBeatAmpLoc = GLES20.glGetUniformLocation(progId, "uBeatAmp")
            uBeatPhaseLoc = GLES20.glGetUniformLocation(progId, "uBeatPhase")
            mainHandler.post { onGlError(null) }
            return true
        }

        private fun buildProgram(
            vertSource: String,
            fragSource: String,
            tier: OrbTier,
        ): Int? {
            val vertId = compileShader(GLES20.GL_VERTEX_SHADER, vertSource, "${tier.label}-VERT")
                ?: return null
            val fragId = compileShader(GLES20.GL_FRAGMENT_SHADER, fragSource, "${tier.label}-FRAG")
            if (fragId == null) {
                GLES20.glDeleteShader(vertId)
                return null
            }

            val progId = GLES20.glCreateProgram()
            if (progId == 0) {
                GLES20.glDeleteShader(vertId)
                GLES20.glDeleteShader(fragId)
                reportGlError("glCreateProgram returned 0 for ${tier.label}")
                return null
            }

            GLES20.glAttachShader(progId, vertId)
            GLES20.glAttachShader(progId, fragId)
            GLES20.glLinkProgram(progId)
            GLES20.glDeleteShader(vertId)
            GLES20.glDeleteShader(fragId)

            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(progId, GLES20.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] == 0) {
                val info = GLES20.glGetProgramInfoLog(progId)
                GLES20.glDeleteProgram(progId)
                reportGlError("Program link failed (${tier.label}): $info")
                return null
            }
            return progId
        }

        private fun compileShader(type: Int, source: String, label: String): Int? {
            val shaderId = GLES20.glCreateShader(type)
            if (shaderId == 0) {
                reportGlError("glCreateShader returned 0 for $label")
                return null
            }
            GLES20.glShaderSource(shaderId, source)
            GLES20.glCompileShader(shaderId)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shaderId, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val info = GLES20.glGetShaderInfoLog(shaderId)
                GLES20.glDeleteShader(shaderId)
                reportGlError("Shader compile failed ($label): $info")
                return null
            }
            return shaderId
        }

        private fun reportGlError(message: String) {
            Log.e(TAG_LOG, message)
            logSink("GL_ERROR: $message")
            mainHandler.post { onGlError(message) }
        }
    }

    private class Rgba8888ConfigChooser(
        private val logSink: (String) -> Unit,
    ) : EGLConfigChooser {

        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            val spec = intArrayOf(
                EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 0,
                EGL10.EGL_STENCIL_SIZE, 0,
                EGL10.EGL_NONE,
            )
            val countArr = IntArray(1)
            if (!egl.eglChooseConfig(display, spec, null, 0, countArr) || countArr[0] <= 0) {
                throw IllegalStateException("No matching RGBA8888 EGLConfig with depth=0 stencil=0 found")
            }
            val count = countArr[0]
            val configs = arrayOfNulls<EGLConfig>(count)
            if (!egl.eglChooseConfig(display, spec, configs, count, countArr)) {
                throw IllegalStateException("eglChooseConfig failed")
            }

            var bestConfig: EGLConfig? = null
            var bestPenalty = Int.MAX_VALUE
            var bestDesc = ""
            val value = IntArray(1)

            for (cfg in configs) {
                if (cfg == null) continue
                val r = queryAttrib(egl, display, cfg, EGL10.EGL_RED_SIZE, value)
                val g = queryAttrib(egl, display, cfg, EGL10.EGL_GREEN_SIZE, value)
                val b = queryAttrib(egl, display, cfg, EGL10.EGL_BLUE_SIZE, value)
                val a = queryAttrib(egl, display, cfg, EGL10.EGL_ALPHA_SIZE, value)
                val d = queryAttrib(egl, display, cfg, EGL10.EGL_DEPTH_SIZE, value)
                val s = queryAttrib(egl, display, cfg, EGL10.EGL_STENCIL_SIZE, value)
                val samples = queryAttrib(egl, display, cfg, EGL10.EGL_SAMPLES, value)
                if (r == 8 && g == 8 && b == 8 && a == 8 && samples == 0) {
                    val penalty = d * 100 + s * 100
                    if (penalty < bestPenalty) {
                        bestPenalty = penalty
                        bestConfig = cfg
                        bestDesc = "RGBA($r/$g/$b/$a) depth=$d stencil=$s samples=$samples"
                    }
                }
            }

            val chosen = bestConfig ?: configs.firstOrNull { it != null }
                ?: throw IllegalStateException("EGL returned null config")
            logSink("EGLConfig selected: ${if (bestDesc.isNotEmpty()) bestDesc else "fallback RGBA8888"}")
            return chosen
        }

        private fun queryAttrib(
            egl: EGL10,
            display: EGLDisplay,
            config: EGLConfig,
            attrib: Int,
            scratch: IntArray,
        ): Int {
            return if (egl.eglGetConfigAttrib(display, config, attrib, scratch)) scratch[0] else 0
        }

        companion object {
            private const val EGL_OPENGL_ES2_BIT = 4
        }
    }

    companion object {
        const val TAG_LOG = "JarvisOrbSpike"
        private const val LIGHT_TIER_INTERVAL_NS = 30_000_000L
    }
}
