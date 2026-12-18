package com.hadi.jarvis.companion.orb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrbFrameStatsTest {

    @Test
    fun `empty sample list returns zero count and null percentiles`() {
        val metrics = OrbFrameMetricsCalculator.compute(emptyList())
        assertEquals(0, metrics.sampleCount)
        assertEquals(0.0, metrics.durationSeconds, 1e-9)
        assertNull(metrics.p50Ms)
        assertNull(metrics.p95Ms)
        assertNull(metrics.over33MsPercent)
        assertNull(metrics.over50MsPercent)
        assertNull(metrics.over66MsPercent)
        assertNull(metrics.achievedFps)
    }

    @Test
    fun `single sample returns itself for both p50 and p95`() {
        val metrics = OrbFrameMetricsCalculator.compute(listOf(16.6))
        assertEquals(1, metrics.sampleCount)
        assertEquals(16.6, metrics.p50Ms!!, 1e-6)
        assertEquals(16.6, metrics.p95Ms!!, 1e-6)
        assertEquals(0.0, metrics.over33MsPercent!!, 1e-6)
        assertEquals(0.0, metrics.over50MsPercent!!, 1e-6)
        assertEquals(0.0, metrics.over66MsPercent!!, 1e-6)
    }

    @Test
    fun `known sample set computes percentiles and over-threshold percentages accurately`() {
        // 20 sorted values: 10..20, ..., 70 (16x 16ms, 1x 34ms, 1x 52ms, 1x 68ms, 1x 16ms)
        val samples = List(17) { 16.0 } + listOf(34.0, 52.0, 68.0)
        val metrics = OrbFrameMetricsCalculator.compute(samples)

        assertEquals(20, metrics.sampleCount)
        assertEquals(16.0, metrics.p50Ms!!, 1e-6)
        // pos = 0.95 * 19 = 18.05 -> 52.0 + 0.05 * (68.0 - 52.0) = 52.8
        assertEquals(52.8, metrics.p95Ms!!, 1e-6)
        // >33ms: 34, 52, 68 => 3/20 = 15%
        assertEquals(15.0, metrics.over33MsPercent!!, 1e-6)
        // >50ms: 52, 68 => 2/20 = 10%
        assertEquals(10.0, metrics.over50MsPercent!!, 1e-6)
        // >66ms: 68 => 1/20 = 5%
        assertEquals(5.0, metrics.over66MsPercent!!, 1e-6)
    }

    @Test
    fun `tier transition resets prevFrameNanos and avoids stale cross-tier delta`() {
        val tracker = OrbFrameStatsTracker()
        val t0 = 1_000_000_000L
        tracker.markShowRequested(OrbSurfaceBucket.IN_APP_FULL, t0)
        // Warm-up passes at 1_500ms; simulate 2s of FULL frames ending at t=4_000ms
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_FULL, t0 + 1_600_000_000L)
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_FULL, t0 + 1_616_666_667L)

        // Switch FULL -> LIGHT after a pause, then resume LIGHT much later
        tracker.onBucketTransition(OrbSurfaceBucket.IN_APP_FULL, OrbSurfaceBucket.IN_APP_LIGHT)
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_LIGHT, t0 + 6_000_000_000L)
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_LIGHT, t0 + 6_033_333_333L)

        // Switch back LIGHT -> FULL after pause; should NOT log a 4.4s delta against 1.616s!
        tracker.onBucketTransition(OrbSurfaceBucket.IN_APP_LIGHT, OrbSurfaceBucket.IN_APP_FULL)
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_FULL, t0 + 10_000_000_000L)
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_FULL, t0 + 10_016_666_667L)

        val snaps = tracker.snapshotAll()
        val fullMetrics = snaps.getValue(OrbSurfaceBucket.IN_APP_FULL).metrics
        val lightMetrics = snaps.getValue(OrbSurfaceBucket.IN_APP_LIGHT).metrics
        assertEquals(2, fullMetrics.sampleCount)
        assertEquals(16.666, fullMetrics.p95Ms!!, 0.05)
        assertEquals(1, lightMetrics.sampleCount)
        assertEquals(33.333, lightMetrics.p50Ms!!, 0.05)
    }

    @Test
    fun `resetAll clears samples, resets prevFrameNanos, and restores 500ms warmup gate`() {
        val tracker = OrbFrameStatsTracker()
        val t0 = 2_000_000_000L
        tracker.markShowRequested(OrbSurfaceBucket.IN_APP_FULL, t0)
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_FULL, t0 + 600_000_000L)
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_FULL, t0 + 616_000_000L)
        assertEquals(1, tracker.snapshotAll().getValue(OrbSurfaceBucket.IN_APP_FULL).metrics.sampleCount)

        val tReset = t0 + 1_000_000_000L
        tracker.resetAll(nowNanos = tReset)
        assertEquals(0, tracker.snapshotAll().getValue(OrbSurfaceBucket.IN_APP_FULL).metrics.sampleCount)

        // Frames within 500ms warmup window after reset must be excluded
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_FULL, tReset + 100_000_000L)
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_FULL, tReset + 484_000_000L)
        assertEquals(0, tracker.snapshotAll().getValue(OrbSurfaceBucket.IN_APP_FULL).metrics.sampleCount)

        // First frame once 500ms warmup gate elapses measures cleanly from last warmup frame (16ms)
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_FULL, tReset + 500_000_000L)
        val afterWarmup = tracker.snapshotAll().getValue(OrbSurfaceBucket.IN_APP_FULL).metrics
        assertEquals(1, afterWarmup.sampleCount)
        assertEquals(16.0, afterWarmup.p50Ms!!, 0.01)

        // A second resetAll clears samples and prevFrameNanos cleanly without a stale delta
        val tReset2 = tReset + 2_000_000_000L
        tracker.resetAll(nowNanos = tReset2)
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_FULL, tReset2 + 500_000_000L)
        tracker.onFrameRendered(OrbSurfaceBucket.IN_APP_FULL, tReset2 + 516_000_000L)
        val afterSecondReset = tracker.snapshotAll().getValue(OrbSurfaceBucket.IN_APP_FULL).metrics
        assertEquals(1, afterSecondReset.sampleCount)
        assertEquals(16.0, afterSecondReset.p50Ms!!, 0.01)
    }
}
