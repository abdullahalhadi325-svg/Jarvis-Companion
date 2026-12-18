package com.hadi.jarvis.companion.orb

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

enum class OrbVisualState(val label: String) {
    IDLE("Idle"),
    LISTENING("Listening"),
    THINKING("Thinking"),
    SPEAKING("Speaking"),
    WORKING("Working"),
    ERROR("Error"),
}

enum class OrbTier(
    val label: String,
    val pxPerDp: Float,
    val targetFps: Int?,
) {
    FULL(label = "FULL", pxPerDp = 1.35f, targetFps = null),
    LIGHT(label = "LIGHT", pxPerDp = 0.95f, targetFps = 30),
}

data class OrbStateParams(
    val glow: Float,
    val beatAmp: Float,
    val beatRate: Float,
    val swirl: Float,
    val voiceGain: Float,
)

/**
 * Single authoritative parameter table for all six orb visual states.
 * Keep values here so they can be tuned in one place without touching rendering logic.
 */
object OrbStateTable {
    val paramsByState: Map<OrbVisualState, OrbStateParams> = mapOf(
        OrbVisualState.IDLE to OrbStateParams(
            glow = 0.72f,
            beatAmp = 0.55f,
            beatRate = 0.55f,
            swirl = 0.70f,
            voiceGain = 0.0f,
        ),
        OrbVisualState.LISTENING to OrbStateParams(
            glow = 1.15f,
            beatAmp = 1.05f,
            beatRate = 0.90f,
            swirl = 1.00f,
            voiceGain = 1.35f,
        ),
        OrbVisualState.THINKING to OrbStateParams(
            glow = 0.95f,
            beatAmp = 0.70f,
            beatRate = 1.15f,
            swirl = 1.70f,
            voiceGain = 0.0f,
        ),
        OrbVisualState.SPEAKING to OrbStateParams(
            glow = 1.25f,
            beatAmp = 1.10f,
            beatRate = 0.90f,
            swirl = 1.15f,
            voiceGain = 1.50f,
        ),
        OrbVisualState.WORKING to OrbStateParams(
            glow = 0.90f,
            beatAmp = 0.75f,
            beatRate = 1.00f,
            swirl = 1.25f,
            voiceGain = 0.0f,
        ),
        OrbVisualState.ERROR to OrbStateParams(
            glow = 0.45f,
            beatAmp = 0.15f,
            beatRate = 0.35f,
            swirl = 0.35f,
            voiceGain = 0.0f,
        ),
    )

    fun forState(state: OrbVisualState): OrbStateParams =
        paramsByState.getValue(state)

    fun lerp(from: OrbStateParams, to: OrbStateParams, t: Float): OrbStateParams {
        val f = t.coerceIn(0f, 1f)
        return OrbStateParams(
            glow = from.glow + (to.glow - from.glow) * f,
            beatAmp = from.beatAmp + (to.beatAmp - from.beatAmp) * f,
            beatRate = from.beatRate + (to.beatRate - from.beatRate) * f,
            swirl = from.swirl + (to.swirl - from.swirl) * f,
            voiceGain = from.voiceGain + (to.voiceGain - from.voiceGain) * f,
        )
    }
}

object OrbCaptions {
    const val DEFAULT_SPEAKING_CAPTION = "আমি শুনছি, তুমি বলো — আমি তোমার কথামতো কাজটা করে দিচ্ছি।"
    const val LISTENING_CAPTION = "শুনছি…"
    const val THINKING_CAPTION = "ভাবছে…"
    const val WORKING_CAPTION = "কাজ চলছে…"
    const val ERROR_CAPTION = "কাজটা করা যায়নি, আবার চেষ্টা করো।"

    fun defaultFor(state: OrbVisualState, speakingCaption: String): String = when (state) {
        OrbVisualState.IDLE -> ""
        OrbVisualState.LISTENING -> LISTENING_CAPTION
        OrbVisualState.THINKING -> THINKING_CAPTION
        OrbVisualState.SPEAKING -> speakingCaption
        OrbVisualState.WORKING -> WORKING_CAPTION
        OrbVisualState.ERROR -> ERROR_CAPTION
    }
}

object OrbDynamics {
    const val ATTACK_COEFF_60FPS = 0.55
    const val RELEASE_COEFF_60FPS = 0.14
    const val MAX_EFFECTIVE_VOICE = 1.50f
    const val STATE_TRANSITION_MS = 250.0
    const val ENTRANCE_DURATION_MS = 300.0
    const val ENTRANCE_START_SCALE = 0.10f
    const val ENTRANCE_ALPHA_FADE_MS = 80.0
    const val ENTRANCE_START_ALPHA = 0.12f
    const val DISMISS_DURATION_MS = 220.0

    fun smoothVoiceStep(
        current: Float,
        target: Float,
        dtSeconds: Double,
    ): Float {
        if (dtSeconds <= 0.0) return current.coerceIn(0f, 1f)
        val clampedTarget = target.coerceIn(0f, 1f)
        val clampedCurrent = current.coerceIn(0f, 1f)
        val k = if (clampedTarget > clampedCurrent) ATTACK_COEFF_60FPS else RELEASE_COEFF_60FPS
        val kPrime = (1.0 - (1.0 - k).pow(dtSeconds * 60.0)).toFloat().coerceIn(0f, 1f)
        return (clampedCurrent + (clampedTarget - clampedCurrent) * kPrime).coerceIn(0f, 1f)
    }

    fun effectiveVoice(smoothedVoice: Float, voiceGain: Float): Float =
        (smoothedVoice.coerceIn(0f, 1f).pow(0.65f) * voiceGain).coerceIn(0f, MAX_EFFECTIVE_VOICE)

    fun advanceRealClockSeconds(realElapsedSeconds: Double, dtSeconds: Double): Double =
        realElapsedSeconds + dtSeconds.coerceAtLeast(0.0)

    fun simulateVoiceEnvelope(timeSeconds: Double): Float {
        val raw = 0.35 +
            0.40 * abs(sin(timeSeconds * 5.3) * sin(timeSeconds * 2.17 + 1.3)) +
            0.25 * abs(sin(timeSeconds * 11.7 + sin(timeSeconds * 3.1) * 2.0))
        return min(1.0, raw).toFloat()
    }

    fun decelerateEase(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        val inv = 1f - c
        return 1f - inv * inv * inv
    }

    fun captionAlphaDuringEntrance(entranceProgress: Float): Float {
        val p = entranceProgress.coerceIn(0f, 1f)
        return if (p < 0.60f) 0f else ((p - 0.60f) / 0.40f).coerceIn(0f, 1f)
    }

    fun captionAlphaDuringDismiss(dismissProgress: Float): Float {
        val p = dismissProgress.coerceIn(0f, 1f)
        return if (p >= 0.40f) 0f else (1f - (p / 0.40f)).coerceIn(0f, 1f)
    }
}

enum class WakeDismissAction {
    COMPLETE_IMMEDIATELY_SCREEN_OFF,
    ANIMATE_WITH_TIMEOUT,
}

object WakeDismissPolicy {
    const val DISMISS_TIMEOUT_MS = 500L

    fun decideOnDismiss(screenInteractive: Boolean): WakeDismissAction =
        if (!screenInteractive) {
            WakeDismissAction.COMPLETE_IMMEDIATELY_SCREEN_OFF
        } else {
            WakeDismissAction.ANIMATE_WITH_TIMEOUT
        }

    fun hasTimedOut(elapsedDismissMs: Long, timeoutMs: Long = DISMISS_TIMEOUT_MS): Boolean =
        elapsedDismissMs >= timeoutMs
}

/**
 * Thread-safe single-shot gate coordinating first-frame delivery and wake overlay completion
 * across GL callbacks, screen-off immediate removal, dismiss timeouts, stop calls, and replacements.
 */
class WakeOverlayCompletionGate(
    private val onFirstFrame: (Long) -> Unit,
    private val onCompleted: (tListeningReadyNs: Long, reason: String) -> Unit,
) {
    private val firstFrameDelivered = java.util.concurrent.atomic.AtomicBoolean(false)
    private val completed = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    var firstFrameNanos: Long? = null
        private set

    @Volatile
    var dismissStartNanos: Long? = null
        private set

    fun recordFirstFrame(frameTimeNanos: Long) {
        if (firstFrameDelivered.compareAndSet(false, true)) {
            firstFrameNanos = frameTimeNanos
            onFirstFrame(frameTimeNanos)
        }
    }

    fun beginDismiss(nowNanos: Long, screenInteractive: Boolean): WakeDismissAction {
        if (dismissStartNanos == null) {
            dismissStartNanos = nowNanos
        }
        return WakeDismissPolicy.decideOnDismiss(screenInteractive)
    }

    fun shouldForceTimeout(nowNanos: Long, timeoutMs: Long = WakeDismissPolicy.DISMISS_TIMEOUT_MS): Boolean {
        if (completed.get()) return false
        val startNs = dismissStartNanos ?: return false
        val elapsedMs = (nowNanos - startNs) / 1_000_000L
        return WakeDismissPolicy.hasTimedOut(elapsedMs, timeoutMs)
    }

    fun completeOnce(tListeningReadyNs: Long, reason: String): Boolean {
        if (completed.compareAndSet(false, true)) {
            onCompleted(tListeningReadyNs, reason)
            return true
        }
        return false
    }

    val isCompleted: Boolean
        get() = completed.get()
}

data class CutoutRectPx(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class OverlayPlacement(
    val windowX: Int,
    val windowY: Int,
    val windowWidthPx: Int,
    val windowHeightPx: Int,
    val startOffsetX: Float,
    val startOffsetY: Float,
    val usedCutoutFallback: Boolean,
)

object OrbGeometry {
    const val IN_APP_ORB_DP = 260
    const val OVERLAY_ORB_DP = 220
    const val OVERLAY_CAPTION_AREA_DP = 76
    const val OVERLAY_MIN_WIDTH_DP = 240
    const val OVERLAY_MAX_WIDTH_DP = 340
    const val OVERLAY_ORB_CENTER_FROM_TOP_DP = 76
    const val STOP_TAP_RADIUS_DP = 76
    const val IN_APP_REPLAY_OFFSET_X = 0f
    const val IN_APP_REPLAY_OFFSET_Y = 0.85f
    const val MAX_OFFSET_RADIUS = 0.92f

    fun clampOverlayWidthPx(
        measuredCaptionWidthPx: Int,
        orbSizePx: Int,
        density: Float,
    ): Int {
        val minW = (OVERLAY_MIN_WIDTH_DP * density).roundToInt()
        val maxW = (OVERLAY_MAX_WIDTH_DP * density).roundToInt()
        return maxOf(orbSizePx, measuredCaptionWidthPx).coerceIn(minW, maxW)
    }

    fun computeRenderSurfacePx(
        viewSizeDp: Int,
        viewPixelSize: Int,
        tier: OrbTier,
    ): Int {
        val scaled = (viewSizeDp * tier.pxPerDp).roundToInt()
        return scaled.coerceIn(1, maxOf(1, viewPixelSize))
    }

    fun computeOverlayPlacement(
        screenWidthPx: Int,
        density: Float,
        measuredCaptionWidthPx: Int,
        cutoutRect: CutoutRectPx?,
    ): OverlayPlacement {
        val orbSizePx = (OVERLAY_ORB_DP * density).roundToInt()
        val captionAreaPx = (OVERLAY_CAPTION_AREA_DP * density).roundToInt()
        val windowWidthPx = clampOverlayWidthPx(measuredCaptionWidthPx, orbSizePx, density)
        val windowHeightPx = orbSizePx + captionAreaPx

        val targetOrbCenterY = OVERLAY_ORB_CENTER_FROM_TOP_DP * density
        val desiredWindowY = (targetOrbCenterY - orbSizePx / 2f).roundToInt()

        val halfScreenW = screenWidthPx / 2f
        val maxAbsWindowX = ((screenWidthPx - windowWidthPx) / 2f).coerceAtLeast(0f)

        val (targetCutoutX, targetCutoutY, fallback) = if (cutoutRect != null) {
            Triple(cutoutRect.centerX, cutoutRect.centerY, false)
        } else {
            Triple(halfScreenW, 12f * density, true)
        }

        val desiredWindowX = if (cutoutRect != null) {
            (targetCutoutX - halfScreenW).coerceIn(-maxAbsWindowX, maxAbsWindowX).roundToInt()
        } else {
            0
        }

        val finalOrbCenterX = halfScreenW + desiredWindowX
        val finalOrbCenterY = desiredWindowY + orbSizePx / 2f
        val (uOffX, uOffY) = cutoutCenterToOffset(
            cutoutCenterX = targetCutoutX,
            cutoutCenterY = targetCutoutY,
            orbCenterX = finalOrbCenterX,
            orbCenterY = finalOrbCenterY,
            orbSizePx = orbSizePx.toFloat(),
        )

        return OverlayPlacement(
            windowX = desiredWindowX,
            windowY = desiredWindowY,
            windowWidthPx = windowWidthPx,
            windowHeightPx = windowHeightPx,
            startOffsetX = uOffX,
            startOffsetY = uOffY,
            usedCutoutFallback = fallback,
        )
    }

    /**
     * Converts screen pixel delta between cutout centre and final orb centre into shader p units.
     * GL p.y is positive upward, so a cutout above the orb centre yields positive uOffset.y.
     * Magnitude is clamped below 1.0 so the emerging dot stays inside the orb view.
     */
    fun cutoutCenterToOffset(
        cutoutCenterX: Float,
        cutoutCenterY: Float,
        orbCenterX: Float,
        orbCenterY: Float,
        orbSizePx: Float,
    ): Pair<Float, Float> {
        val halfOrb = maxOf(1f, orbSizePx / 2f)
        val dx = (cutoutCenterX - orbCenterX) / halfOrb
        val dy = (orbCenterY - cutoutCenterY) / halfOrb
        val len = hypot(dx, dy)
        return if (len > MAX_OFFSET_RADIUS && len > 0f) {
            val scale = MAX_OFFSET_RADIUS / len
            (dx * scale) to (dy * scale)
        } else {
            dx to dy
        }
    }
}

/**
 * Caches Activity DisplayCutout top-edge bounding rect so overlay windows without cutout insets
 * still know where the notch / camera punch-hole sits.
 */
object DisplayCutoutCache {
    @Volatile
    var cachedCutout: CutoutRectPx? = null
        private set

    fun updateFromBoundingRects(rects: List<CutoutRectPx>) {
        if (rects.isEmpty()) {
            cachedCutout = null
            return
        }
        // Prefer the top-edge cutout if multiple cutouts exist.
        cachedCutout = rects.minByOrNull { it.top }
    }

    fun clearForTest() {
        cachedCutout = null
    }
}

fun interface OrbMeasurementSink {
    fun log(tag: String, message: String)
}
