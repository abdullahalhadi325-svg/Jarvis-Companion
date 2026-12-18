package com.hadi.jarvis.companion.orb

import java.util.Locale

enum class OrbSurfaceBucket(val label: String) {
    IN_APP_FULL("In-app FULL"),
    IN_APP_LIGHT("In-app LIGHT"),
    OVERLAY_FULL("Overlay FULL"),
    OVERLAY_LIGHT("Overlay LIGHT"),
    ;

    companion object {
        fun of(isOverlay: Boolean, tier: OrbTier): OrbSurfaceBucket = when {
            !isOverlay && tier == OrbTier.FULL -> IN_APP_FULL
            !isOverlay && tier == OrbTier.LIGHT -> IN_APP_LIGHT
            isOverlay && tier == OrbTier.FULL -> OVERLAY_FULL
            else -> OVERLAY_LIGHT
        }
    }
}

data class OrbFrameMetrics(
    val sampleCount: Int,
    val durationSeconds: Double,
    val p50Ms: Double?,
    val p95Ms: Double?,
    val over33MsPercent: Double?,
    val over50MsPercent: Double?,
    val over66MsPercent: Double?,
    val achievedFps: Double?,
)

data class OrbBucketSnapshot(
    val bucket: OrbSurfaceBucket,
    val metrics: OrbFrameMetrics,
    val lastFirstFrameLatencyMs: Double?,
    val displayRefreshRateHz: Float?,
    val surfaceWidthPx: Int?,
    val surfaceHeightPx: Int?,
    val renderScalePxPerDp: Float?,
)

object OrbFrameMetricsCalculator {

    fun compute(deltasMs: List<Double>): OrbFrameMetrics {
        if (deltasMs.isEmpty()) {
            return OrbFrameMetrics(
                sampleCount = 0,
                durationSeconds = 0.0,
                p50Ms = null,
                p95Ms = null,
                over33MsPercent = null,
                over50MsPercent = null,
                over66MsPercent = null,
                achievedFps = null,
            )
        }
        val valid = deltasMs.filter { it.isFinite() && it >= 0.0 }
        if (valid.isEmpty()) {
            return OrbFrameMetrics(
                sampleCount = 0,
                durationSeconds = 0.0,
                p50Ms = null,
                p95Ms = null,
                over33MsPercent = null,
                over50MsPercent = null,
                over66MsPercent = null,
                achievedFps = null,
            )
        }
        val sorted = valid.sorted()
        val n = sorted.size
        val totalMs = valid.sum()
        val durationSec = totalMs / 1_000.0
        val fps = if (totalMs > 0.0) (n * 1_000.0 / totalMs) else null

        val over33 = valid.count { it > 33.0 } * 100.0 / n.toDouble()
        val over50 = valid.count { it > 50.0 } * 100.0 / n.toDouble()
        val over66 = valid.count { it > 66.0 } * 100.0 / n.toDouble()

        return OrbFrameMetrics(
            sampleCount = n,
            durationSeconds = durationSec,
            p50Ms = percentile(sorted, 0.50),
            p95Ms = percentile(sorted, 0.95),
            over33MsPercent = over33,
            over50MsPercent = over50,
            over66MsPercent = over66,
            achievedFps = fps,
        )
    }

    fun percentile(sortedValues: List<Double>, fraction: Double): Double? {
        if (sortedValues.isEmpty()) return null
        if (sortedValues.size == 1) return sortedValues[0]
        val f = fraction.coerceIn(0.0, 1.0)
        val pos = f * (sortedValues.size - 1)
        val lower = pos.toInt()
        val upper = minOf(lower + 1, sortedValues.size - 1)
        val weight = pos - lower
        return sortedValues[lower] * (1.0 - weight) + sortedValues[upper] * weight
    }
}

/**
 * Thread-safe frame delta collector separated into (in-app vs overlay) x (FULL vs LIGHT).
 * Excludes the first 500 ms after show from steady-state frame numbers while recording
 * entrance first-frame latency separately.
 */
class OrbFrameStatsTracker {

    private class BucketBuffer {
        val deltasMs = ArrayList<Double>(2048)
        var steadyGateStartNanos: Long = Long.MAX_VALUE
        var prevFrameNanos: Long = 0L
        var lastFirstFrameLatencyMs: Double? = null
        var refreshRateHz: Float? = null
        var surfaceWidthPx: Int? = null
        var surfaceHeightPx: Int? = null
        var renderScalePxPerDp: Float? = null
    }

    private val lock = Any()
    private val buffers: Map<OrbSurfaceBucket, BucketBuffer> =
        OrbSurfaceBucket.entries.associateWith { BucketBuffer() }

    fun markShowRequested(
        bucket: OrbSurfaceBucket,
        showRequestedNanos: Long,
    ) {
        synchronized(lock) {
            val buf = buffers.getValue(bucket)
            buf.steadyGateStartNanos = showRequestedNanos + STEADY_STATE_WARMUP_NS
            buf.prevFrameNanos = 0L
        }
    }

    fun recordFirstFrameDrawn(
        bucket: OrbSurfaceBucket,
        showRequestedNanos: Long,
        firstFrameNanos: Long,
    ): Double {
        val latencyMs = ((firstFrameNanos - showRequestedNanos) / 1_000_000.0).coerceAtLeast(0.0)
        synchronized(lock) {
            val buf = buffers.getValue(bucket)
            buf.lastFirstFrameLatencyMs = latencyMs
            buf.steadyGateStartNanos = firstFrameNanos + STEADY_STATE_WARMUP_NS
            buf.prevFrameNanos = 0L
        }
        return latencyMs
    }

    fun recordSurfaceConfig(
        bucket: OrbSurfaceBucket,
        widthPx: Int,
        heightPx: Int,
        scalePxPerDp: Float,
        refreshRateHz: Float,
    ) {
        synchronized(lock) {
            val buf = buffers.getValue(bucket)
            buf.surfaceWidthPx = widthPx
            buf.surfaceHeightPx = heightPx
            buf.renderScalePxPerDp = scalePxPerDp
            buf.refreshRateHz = refreshRateHz
        }
    }

    fun onPauseOrStop(bucket: OrbSurfaceBucket) {
        synchronized(lock) {
            buffers.getValue(bucket).prevFrameNanos = 0L
        }
    }

    fun onBucketTransition(
        fromBucket: OrbSurfaceBucket?,
        toBucket: OrbSurfaceBucket,
    ) {
        synchronized(lock) {
            val fromBuf = fromBucket?.let { buffers.getValue(it) }
            fromBuf?.prevFrameNanos = 0L
            val toBuf = buffers.getValue(toBucket)
            toBuf.prevFrameNanos = 0L
            if (toBuf.steadyGateStartNanos == Long.MAX_VALUE &&
                fromBuf != null &&
                fromBuf.steadyGateStartNanos != Long.MAX_VALUE
            ) {
                toBuf.steadyGateStartNanos = fromBuf.steadyGateStartNanos
            }
        }
    }

    fun onFrameRendered(
        bucket: OrbSurfaceBucket,
        frameTimeNanos: Long,
    ) {
        synchronized(lock) {
            val buf = buffers.getValue(bucket)
            if (frameTimeNanos < buf.steadyGateStartNanos) {
                buf.prevFrameNanos = frameTimeNanos
                return
            }
            val prev = buf.prevFrameNanos
            buf.prevFrameNanos = frameTimeNanos
            if (prev > 0L && frameTimeNanos > prev) {
                buf.deltasMs.add((frameTimeNanos - prev) / 1_000_000.0)
            }
        }
    }

    fun snapshotAll(): Map<OrbSurfaceBucket, OrbBucketSnapshot> = synchronized(lock) {
        buffers.mapValues { (bucket, buf) ->
            OrbBucketSnapshot(
                bucket = bucket,
                metrics = OrbFrameMetricsCalculator.compute(buf.deltasMs.toList()),
                lastFirstFrameLatencyMs = buf.lastFirstFrameLatencyMs,
                displayRefreshRateHz = buf.refreshRateHz,
                surfaceWidthPx = buf.surfaceWidthPx,
                surfaceHeightPx = buf.surfaceHeightPx,
                renderScalePxPerDp = buf.renderScalePxPerDp,
            )
        }
    }

    fun snapshot(bucket: OrbSurfaceBucket): OrbBucketSnapshot = synchronized(lock) {
        val buf = buffers.getValue(bucket)
        OrbBucketSnapshot(
            bucket = bucket,
            metrics = OrbFrameMetricsCalculator.compute(buf.deltasMs.toList()),
            lastFirstFrameLatencyMs = buf.lastFirstFrameLatencyMs,
            displayRefreshRateHz = buf.refreshRateHz,
            surfaceWidthPx = buf.surfaceWidthPx,
            surfaceHeightPx = buf.surfaceHeightPx,
            renderScalePxPerDp = buf.renderScalePxPerDp,
        )
    }

    fun resetAll(nowNanos: Long = System.nanoTime()) {
        synchronized(lock) {
            buffers.values.forEach { buf ->
                buf.deltasMs.clear()
                buf.prevFrameNanos = 0L
                buf.steadyGateStartNanos = nowNanos + STEADY_STATE_WARMUP_NS
                buf.lastFirstFrameLatencyMs = null
            }
        }
    }

    fun formatSummaryText(): String {
        val snap = snapshotAll()
        return buildString {
            OrbSurfaceBucket.entries.forEach { bucket ->
                val b = snap.getValue(bucket)
                val m = b.metrics
                val lightSuffix = if (bucket == OrbSurfaceBucket.IN_APP_LIGHT || bucket == OrbSurfaceBucket.OVERLAY_LIGHT) {
                    " | >66ms=${fmtPct(m.over66MsPercent)}"
                } else {
                    ""
                }
                appendLine(
                    "${bucket.label}: n=${m.sampleCount}, dur=${String.format(Locale.US, "%.1fs", m.durationSeconds)}, " +
                        "fps=${fmtFps(m.achievedFps)}, p50=${fmtMs(m.p50Ms)}, p95=${fmtMs(m.p95Ms)}, " +
                        ">33ms=${fmtPct(m.over33MsPercent)}, >50ms=${fmtPct(m.over50MsPercent)}$lightSuffix | " +
                        "1stFrame=${fmtMs(b.lastFirstFrameLatencyMs)}, surf=${b.surfaceWidthPx ?: 0}x${b.surfaceHeightPx ?: 0}, " +
                        "scale=${b.renderScalePxPerDp?.let { String.format(Locale.US, "%.2f", it) } ?: "-"}px/dp, " +
                        "hz=${b.displayRefreshRateHz?.let { String.format(Locale.US, "%.0f", it) } ?: "-"}",
                )
            }
        }.trimEnd()
    }

    fun formatBucketSummaryLine(bucket: OrbSurfaceBucket): String {
        val b = snapshot(bucket)
        val m = b.metrics
        val lightSuffix = if (bucket == OrbSurfaceBucket.IN_APP_LIGHT || bucket == OrbSurfaceBucket.OVERLAY_LIGHT) {
            " >66ms=${fmtPct(m.over66MsPercent)}"
        } else {
            ""
        }
        return "${bucket.label}: n=${m.sampleCount} dur=${String.format(Locale.US, "%.1fs", m.durationSeconds)} " +
            "fps=${fmtFps(m.achievedFps)} p50=${fmtMs(m.p50Ms)} p95=${fmtMs(m.p95Ms)} " +
            ">33ms=${fmtPct(m.over33MsPercent)} >50ms=${fmtPct(m.over50MsPercent)}$lightSuffix"
    }

    private fun fmtMs(value: Double?): String =
        value?.let { String.format(Locale.US, "%.2f ms", it) } ?: "-"

    private fun fmtPct(value: Double?): String =
        value?.let { String.format(Locale.US, "%.1f%%", it) } ?: "-"

    private fun fmtFps(value: Double?): String =
        value?.let { String.format(Locale.US, "%.1f", it) } ?: "-"

    companion object {
        const val STEADY_STATE_WARMUP_NS = 500_000_000L
    }
}
