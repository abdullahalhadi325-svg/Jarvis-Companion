package com.hadi.jarvis.companion.orb

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbDynamicsTest {

    @Test
    fun `voice smoothing at 60 fps matches exact attack 0_55 and release 0_14 coefficients`() {
        val dt60 = 1.0 / 60.0
        val attacked = OrbDynamics.smoothVoiceStep(current = 0f, target = 1f, dtSeconds = dt60)
        assertEquals(0.55f, attacked, 1e-5f)

        val released = OrbDynamics.smoothVoiceStep(current = 1f, target = 0f, dtSeconds = dt60)
        assertEquals(0.86f, released, 1e-5f)
    }

    @Test
    fun `dt-corrected voice smoothing at 30 fps matches two 60 fps steps`() {
        val dt60 = 1.0 / 60.0
        val dt30 = 1.0 / 30.0

        // Attack 0 -> 1
        val step1A = OrbDynamics.smoothVoiceStep(0.2f, 0.9f, dt60)
        val step2A = OrbDynamics.smoothVoiceStep(step1A, 0.9f, dt60)
        val single30A = OrbDynamics.smoothVoiceStep(0.2f, 0.9f, dt30)
        assertEquals(step2A, single30A, 1e-5f)

        // Release 0.9 -> 0.1
        val step1R = OrbDynamics.smoothVoiceStep(0.9f, 0.1f, dt60)
        val step2R = OrbDynamics.smoothVoiceStep(step1R, 0.1f, dt60)
        val single30R = OrbDynamics.smoothVoiceStep(0.9f, 0.1f, dt30)
        assertEquals(step2R, single30R, 1e-5f)
    }

    @Test
    fun `state parameter table covers all six states within valid bounds`() {
        assertEquals(OrbVisualState.entries.toSet(), OrbStateTable.paramsByState.keys)
        OrbVisualState.entries.forEach { st ->
            val p = OrbStateTable.forState(st)
            assertTrue("glow positive for $st", p.glow in 0.1f..2.0f)
            assertTrue("beatAmp in range for $st", p.beatAmp in 0f..1.5f)
            assertTrue("beatRate positive for $st", p.beatRate in 0.1f..3.0f)
            assertTrue("swirl positive for $st", p.swirl in 0.1f..3.0f)
            assertTrue("voiceGain non-negative for $st", p.voiceGain >= 0f)
        }

        val idle = OrbStateTable.forState(OrbVisualState.IDLE)
        val error = OrbStateTable.forState(OrbVisualState.ERROR)
        val thinking = OrbStateTable.forState(OrbVisualState.THINKING)
        assertTrue("ERROR glow must be below IDLE glow", error.glow < idle.glow)
        assertEquals(0f, thinking.voiceGain, 1e-6f)
    }

    @Test
    fun `entrance offset math converts top cutout to positive uOffset_y, clamps radius below 1, and falls back to top centre`() {
        // Without cutout -> fallback top-centre, centred window x = 0, positive uOffset.y inside unit circle
        val fallback = OrbGeometry.computeOverlayPlacement(
            screenWidthPx = 1080,
            density = 3.0f,
            measuredCaptionWidthPx = 400,
            cutoutRect = null,
        )
        assertTrue(fallback.usedCutoutFallback)
        assertEquals(0, fallback.windowX)
        assertTrue(fallback.startOffsetY > 0f)
        assertTrue(hypot(fallback.startOffsetX, fallback.startOffsetY) < 1.0f)

        // With extreme left-corner cutout -> windowX clamped on screen and uOffset radius clamped < 1
        val offCenterCutout = CutoutRectPx(left = 20, top = 0, right = 80, bottom = 60)
        val placed = OrbGeometry.computeOverlayPlacement(
            screenWidthPx = 1080,
            density = 3.0f,
            measuredCaptionWidthPx = 600,
            cutoutRect = offCenterCutout,
        )
        assertFalse(placed.usedCutoutFallback)
        assertTrue(placed.windowWidthPx in (240 * 3)..(340 * 3))
        val halfScreen = 1080 / 2
        val maxAbsX = (1080 - placed.windowWidthPx) / 2
        assertTrue(placed.windowX in -maxAbsX..maxAbsX)
        assertTrue(halfScreen + placed.windowX - placed.windowWidthPx / 2 >= 0)
        assertTrue(hypot(placed.startOffsetX, placed.startOffsetY) <= OrbGeometry.MAX_OFFSET_RADIUS + 1e-4f)
    }

    @Test
    fun `simulate voice clock runs in real elapsed seconds independent of swirl rate and never falls behind on long hitches`() {
        var realSec = 0.0
        repeat(60) {
            realSec = OrbDynamics.advanceRealClockSeconds(realSec, 1.0 / 60.0)
        }
        assertEquals(1.0, realSec, 1e-5)

        // Long 0.5s frame hitch should advance realClockSeconds by the full 0.5s without 0.1s truncation
        val hitched = OrbDynamics.advanceRealClockSeconds(1.0, 0.5)
        assertEquals(1.5, hitched, 1e-6)

        val expected = OrbDynamics.simulateVoiceEnvelope(1.0)
        val expectedFormula = kotlin.math.min(
            1.0,
            0.35 +
                0.40 * kotlin.math.abs(kotlin.math.sin(1.0 * 5.3) * kotlin.math.sin(1.0 * 2.17 + 1.3)) +
                0.25 * kotlin.math.abs(kotlin.math.sin(1.0 * 11.7 + kotlin.math.sin(1.0 * 3.1) * 2.0)),
        ).toFloat()
        assertEquals(expectedFormula, expected, 1e-6f)
    }

    @Test
    fun `wake dismiss policy completes immediately when screen is off and forces timeout at 500ms when screen is on`() {
        assertEquals(
            WakeDismissAction.COMPLETE_IMMEDIATELY_SCREEN_OFF,
            WakeDismissPolicy.decideOnDismiss(screenInteractive = false),
        )
        assertEquals(
            WakeDismissAction.ANIMATE_WITH_TIMEOUT,
            WakeDismissPolicy.decideOnDismiss(screenInteractive = true),
        )
        assertFalse(WakeDismissPolicy.hasTimedOut(elapsedDismissMs = 499L))
        assertTrue(WakeDismissPolicy.hasTimedOut(elapsedDismissMs = 500L))
        assertTrue(WakeDismissPolicy.hasTimedOut(elapsedDismissMs = 750L))
    }

    @Test
    fun `wake completion gate records first frame once and fires completion exactly once across race paths`() {
        val firstFrames = mutableListOf<Long>()
        val completions = mutableListOf<Pair<Long, String>>()
        val gate = WakeOverlayCompletionGate(
            onFirstFrame = { firstFrames += it },
            onCompleted = { ts, reason -> completions += ts to reason },
        )

        gate.recordFirstFrame(1_000_000_000L)
        gate.recordFirstFrame(1_016_000_000L)
        assertEquals(listOf(1_000_000_000L), firstFrames)
        assertEquals(1_000_000_000L, gate.firstFrameNanos)

        val actionScreenOff = gate.beginDismiss(nowNanos = 2_000_000_000L, screenInteractive = false)
        assertEquals(WakeDismissAction.COMPLETE_IMMEDIATELY_SCREEN_OFF, actionScreenOff)
        assertFalse(gate.shouldForceTimeout(2_400_000_000L))
        assertTrue(gate.shouldForceTimeout(2_500_000_000L))

        assertTrue(gate.completeOnce(2_005_000_000L, "screen_off_immediate"))
        assertFalse(gate.completeOnce(2_500_000_000L, "dismiss_timeout"))
        assertFalse(gate.completeOnce(2_520_000_000L, "gl_dismiss_complete"))
        assertTrue(gate.isCompleted)
        assertFalse(gate.shouldForceTimeout(3_000_000_000L))
        assertEquals(listOf(2_005_000_000L to "screen_off_immediate"), completions)
    }
}
