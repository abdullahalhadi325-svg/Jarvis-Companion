package com.hadi.jarvis.companion.diagnostics

import java.util.Locale
import kotlin.math.roundToInt

data class LatencyBucketStats(
    val sampleCount: Int,
    val p50Ms: Double?,
    val p95Ms: Double?,
)

data class ScopedLatencySummary(
    val scopeLabel: String,
    val sessionId: String?,
    val threshold: Float?,
    val cold: LatencyBucketStats,
    val warm: LatencyBucketStats,
)

data class EnvironmentCallCounter(
    val environment: WakeEnvironment,
    val detected: Int,
    val missed: Int,
    val target: Int,
) {
    val exceedsTarget: Boolean
        get() = environment.includedInGate && (detected + missed) > target
}

data class Call50Summary(
    val sessionId: String?,
    val countersByEnvironment: Map<WakeEnvironment, EnvironmentCallCounter>,
    val gateDetectedTotal: Int,
    val gateMissedTotal: Int,
    val gateCompletedTotal: Int,
    val gateTargetTotal: Int,
    val pocketDetected: Int,
    val pocketMissed: Int,
)

data class ThresholdComparisonRow(
    val threshold: Float,
    val detectedCount: Int,
    val missedCount: Int,
    val falseWakeCount: Int,
)

data class FalseWakeWatchSummary(
    val falseWakeCount: Int,
    val nearMissCount: Int,
    val elapsedNanos: Long,
    val ratePerHour: Double?,
)

data class BatteryRunSummary(
    val runKind: BatteryRunKind,
    val startRecord: JourneyRecord,
    val endRecord: JourneyRecord?,
    val elapsedNanos: Long,
    val percentPerHour: Double?,
    val chargeCounterDeltaUah: Long?,
    val chargingObserved: Boolean,
    val coarseStepNote: String,
)

object WakeStats {

    const val GATE_TARGET_50 = 50
    const val LATENCY_DEFINITION =
        "Wake-to-orb latency = t_orb_first_frame - t_kws_callback on single monotonic clock System.nanoTime() " +
            "(does not include time from when the user started speaking, which cannot be measured)."

    private data class DetectionMergeKey(
        val sessionId: String?,
        val tKwsCallbackNs: Long,
    )

    private data class SessionThresholdKey(
        val sessionId: String?,
        val thresholdX100: Int?,
    )

    /**
     * Merges durable [JourneyEventType.DETECTION_OUTCOME] records onto their initial
     * [JourneyEventType.DETECTED] / [JourneyEventType.FALSE_WAKE] records so detections survive
     * process death during the ~3 s orb presentation while preserving final orb/first-frame fields.
     */
    fun mergeDetectionOutcomes(records: List<JourneyRecord>): List<JourneyRecord> {
        val outcomeByKey = LinkedHashMap<DetectionMergeKey, JourneyRecord>()
        for (rec in records) {
            if (rec.eventType != JourneyEventType.DETECTION_OUTCOME) continue
            val tKws = rec.tKwsCallbackNs ?: continue
            outcomeByKey[DetectionMergeKey(rec.sessionId, tKws)] = rec
        }

        val merged = ArrayList<JourneyRecord>(records.size)
        for (rec in records) {
            if (rec.eventType == JourneyEventType.DETECTION_OUTCOME) continue
            if ((rec.eventType == JourneyEventType.DETECTED || rec.eventType == JourneyEventType.FALSE_WAKE) &&
                rec.tKwsCallbackNs != null
            ) {
                val outcome = outcomeByKey[DetectionMergeKey(rec.sessionId, rec.tKwsCallbackNs)]
                if (outcome != null) {
                    merged.add(
                        rec.copy(
                            tOrbFirstFrameNs = outcome.tOrbFirstFrameNs ?: rec.tOrbFirstFrameNs,
                            tListeningReadyNs = outcome.tListeningReadyNs ?: rec.tListeningReadyNs,
                            orbShown = outcome.orbShown ?: rec.orbShown,
                            orbNotShownReason = outcome.orbNotShownReason ?: rec.orbNotShownReason,
                        ),
                    )
                    continue
                }
            }
            merged.add(rec)
        }
        return merged
    }

    fun percentile(valuesMs: List<Double>, fraction: Double): Double? {
        val valid = valuesMs.filter { it.isFinite() && it >= 0.0 }
        if (valid.isEmpty()) return null
        val sorted = valid.sorted()
        if (sorted.size == 1) return sorted[0]
        val f = fraction.coerceIn(0.0, 1.0)
        val pos = f * (sorted.size - 1)
        val lower = pos.toInt()
        val upper = minOf(lower + 1, sorted.size - 1)
        val weight = pos - lower
        return sorted[lower] * (1.0 - weight) + sorted[upper] * weight
    }

    fun computeColdWarmLatency(
        records: List<JourneyRecord>,
        sessionId: String? = null,
        thresholdFilter: Float? = null,
    ): Pair<LatencyBucketStats, LatencyBucketStats> {
        val merged = mergeDetectionOutcomes(records)
        val thrKeyFilter = thresholdFilter?.let { (it * 100f).roundToInt() }
        val scoped = merged.filter { rec ->
            (sessionId == null || rec.sessionId == sessionId) &&
                (thrKeyFilter == null || rec.threshold?.let { (it * 100f).roundToInt() } == thrKeyFilter)
        }
        val coldSamples = mutableListOf<Double>()
        val warmSamples = mutableListOf<Double>()
        for (rec in scoped) {
            if (rec.eventType != JourneyEventType.DETECTED) continue
            if (rec.orbShown != true) continue
            val tKws = rec.tKwsCallbackNs ?: continue
            val tOrb = rec.tOrbFirstFrameNs ?: continue
            if (tOrb < tKws) continue
            val ms = (tOrb - tKws) / 1_000_000.0
            when (rec.coldWarm) {
                ColdWarm.COLD -> coldSamples.add(ms)
                ColdWarm.WARM -> warmSamples.add(ms)
                null -> Unit
            }
        }
        val coldStats = LatencyBucketStats(
            sampleCount = coldSamples.size,
            p50Ms = percentile(coldSamples, 0.50),
            p95Ms = percentile(coldSamples, 0.95),
        )
        val warmStats = LatencyBucketStats(
            sampleCount = warmSamples.size,
            p50Ms = percentile(warmSamples, 0.50),
            p95Ms = percentile(warmSamples, 0.95),
        )
        return coldStats to warmStats
    }

    fun computePrimaryScopedLatency(
        records: List<JourneyRecord>,
        activeSessionId: String?,
        activeThreshold: Float,
        sessionActive: Boolean,
    ): ScopedLatencySummary {
        val merged = mergeDetectionOutcomes(records)
        if (sessionActive && activeSessionId != null) {
            val (cold, warm) = computeColdWarmLatency(
                records = merged,
                sessionId = activeSessionId,
                thresholdFilter = activeThreshold,
            )
            return ScopedLatencySummary(
                scopeLabel = String.format(Locale.US, "active session %s | thr=%.2f", activeSessionId, activeThreshold),
                sessionId = activeSessionId,
                threshold = activeThreshold,
                cold = cold,
                warm = warm,
            )
        }

        val latestLatencyRec = merged.lastOrNull { rec ->
            rec.eventType == JourneyEventType.DETECTED &&
                rec.orbShown == true &&
                rec.tKwsCallbackNs != null &&
                rec.tOrbFirstFrameNs != null &&
                rec.tOrbFirstFrameNs >= rec.tKwsCallbackNs
        }
        if (latestLatencyRec == null) {
            val empty = LatencyBucketStats(sampleCount = 0, p50Ms = null, p95Ms = null)
            return ScopedLatencySummary(
                scopeLabel = String.format(Locale.US, "no samples yet (active thr=%.2f)", activeThreshold),
                sessionId = activeSessionId,
                threshold = activeThreshold,
                cold = empty,
                warm = empty,
            )
        }
        val targetSid = latestLatencyRec.sessionId
        val targetThr = latestLatencyRec.threshold
        val (cold, warm) = computeColdWarmLatency(
            records = merged,
            sessionId = targetSid,
            thresholdFilter = targetThr,
        )
        val label = String.format(
            Locale.US,
            "latest session %s | thr=%s",
            targetSid ?: "unscoped",
            targetThr?.let { String.format(Locale.US, "%.2f", it) } ?: "n/a",
        )
        return ScopedLatencySummary(
            scopeLabel = label,
            sessionId = targetSid,
            threshold = targetThr,
            cold = cold,
            warm = warm,
        )
    }

    fun computeLatencyBySessionAndThreshold(records: List<JourneyRecord>): List<ScopedLatencySummary> {
        val merged = mergeDetectionOutcomes(records)
        val keys = linkedSetOf<SessionThresholdKey>()
        for (rec in merged) {
            if (rec.eventType != JourneyEventType.DETECTED) continue
            if (rec.orbShown != true) continue
            val tKws = rec.tKwsCallbackNs ?: continue
            val tOrb = rec.tOrbFirstFrameNs ?: continue
            if (tOrb < tKws) continue
            keys.add(
                SessionThresholdKey(
                    sessionId = rec.sessionId,
                    thresholdX100 = rec.threshold?.let { (it * 100f).roundToInt() },
                ),
            )
        }
        return keys.map { key ->
            val thr = key.thresholdX100?.let { it / 100f }
            val (cold, warm) = computeColdWarmLatency(
                records = merged,
                sessionId = key.sessionId,
                thresholdFilter = thr,
            )
            ScopedLatencySummary(
                scopeLabel = String.format(
                    Locale.US,
                    "session=%s | thr=%s",
                    key.sessionId ?: "unscoped",
                    thr?.let { String.format(Locale.US, "%.2f", it) } ?: "n/a",
                ),
                sessionId = key.sessionId,
                threshold = thr,
                cold = cold,
                warm = warm,
            )
        }
    }

    fun computePercentPerHour(
        startPercent: Float?,
        endPercent: Float?,
        elapsedNanos: Long,
    ): Double? {
        if (startPercent == null || endPercent == null) return null
        if (!startPercent.isFinite() || !endPercent.isFinite()) return null
        if (elapsedNanos <= 0L) return null
        val elapsedHours = elapsedNanos.toDouble() / 3_600_000_000_000.0
        if (elapsedHours <= 0.0) return null
        val drainPct = (startPercent - endPercent).toDouble()
        return drainPct / elapsedHours
    }

    /**
     * Always scopes 50-call counters to the active [WakeSessionMode.DETECTION_50] session,
     * or the latest [WakeSessionMode.DETECTION_50] session in history so non-50 sessions never
     * zero out the 50-call numbers.
     */
    fun aggregate50CallCounters(
        records: List<JourneyRecord>,
        sessionId: String?,
    ): Call50Summary {
        val merged = mergeDetectionOutcomes(records)
        val requestedIs50 = sessionId != null && merged.any {
            it.sessionId == sessionId && it.sessionMode == WakeSessionMode.DETECTION_50
        }
        val target50SessionId = if (requestedIs50) {
            sessionId
        } else {
            merged.lastOrNull {
                it.sessionMode == WakeSessionMode.DETECTION_50 && it.sessionId != null
            }?.sessionId
        }
        val scoped = if (target50SessionId != null) {
            merged.filter { it.sessionId == target50SessionId }
        } else {
            emptyList()
        }

        val detectedByEnv = WakeEnvironment.entries.associateWith { 0 }.toMutableMap()
        val missedByEnv = WakeEnvironment.entries.associateWith { 0 }.toMutableMap()

        for (rec in scoped) {
            val env = rec.environment ?: continue
            when (rec.eventType) {
                JourneyEventType.DETECTED -> detectedByEnv[env] = (detectedByEnv[env] ?: 0) + 1
                JourneyEventType.MISSED -> missedByEnv[env] = (missedByEnv[env] ?: 0) + 1
                else -> Unit
            }
        }

        val counters = WakeEnvironment.entries.associateWith { env ->
            EnvironmentCallCounter(
                environment = env,
                detected = detectedByEnv[env] ?: 0,
                missed = missedByEnv[env] ?: 0,
                target = env.targetCount,
            )
        }

        val gateEnvs = WakeEnvironment.gateEnvironments
        val gateDetected = gateEnvs.sumOf { counters.getValue(it).detected }
        val gateMissed = gateEnvs.sumOf { counters.getValue(it).missed }
        val pocket = counters.getValue(WakeEnvironment.POCKET)

        return Call50Summary(
            sessionId = target50SessionId,
            countersByEnvironment = counters,
            gateDetectedTotal = gateDetected,
            gateMissedTotal = gateMissed,
            gateCompletedTotal = gateDetected + gateMissed,
            gateTargetTotal = GATE_TARGET_50,
            pocketDetected = pocket.detected,
            pocketMissed = pocket.missed,
        )
    }

    fun aggregateThresholdComparisons(records: List<JourneyRecord>): List<ThresholdComparisonRow> {
        val merged = mergeDetectionOutcomes(records)
        val grouped = linkedMapOf<Int, Triple<Int, Int, Int>>() // scaled x100 -> (det, missed, fw)
        for (rec in merged) {
            val thr = rec.threshold ?: continue
            val key = (thr * 100f).roundToInt()
            val cur = grouped[key] ?: Triple(0, 0, 0)
            grouped[key] = when (rec.eventType) {
                JourneyEventType.DETECTED -> Triple(cur.first + 1, cur.second, cur.third)
                JourneyEventType.MISSED -> Triple(cur.first, cur.second + 1, cur.third)
                JourneyEventType.FALSE_WAKE -> Triple(cur.first, cur.second, cur.third + 1)
                else -> cur
            }
        }
        return grouped.entries
            .sortedBy { it.key }
            .map { (key, counts) ->
                ThresholdComparisonRow(
                    threshold = key / 100f,
                    detectedCount = counts.first,
                    missedCount = counts.second,
                    falseWakeCount = counts.third,
                )
            }
    }

    fun computeFalseWakeWatchStats(
        records: List<JourneyRecord>,
        sessionId: String?,
        nowMonotonicNs: Long,
        sessionActive: Boolean,
    ): FalseWakeWatchSummary {
        val merged = mergeDetectionOutcomes(records)
        val requestedIsFw = sessionId != null && merged.any {
            it.sessionId == sessionId && it.sessionMode == WakeSessionMode.FALSE_WAKE_WATCH
        }
        val targetSessionId = if (requestedIsFw) {
            sessionId
        } else {
            merged.lastOrNull {
                it.sessionMode == WakeSessionMode.FALSE_WAKE_WATCH && it.sessionId != null
            }?.sessionId
        }
        val scoped = if (targetSessionId != null) {
            merged.filter { it.sessionId == targetSessionId }
        } else {
            emptyList()
        }

        val startEvent = scoped.firstOrNull { it.eventType == JourneyEventType.SESSION_STARTED }
            ?: scoped.firstOrNull { it.eventType == JourneyEventType.SERVICE_STARTED }
        val stopEvent = scoped.lastOrNull {
            it.eventType == JourneyEventType.SERVICE_STOPPED || it.eventType == JourneyEventType.SERVICE_DIED
        }

        val elapsedNs = when {
            startEvent == null -> 0L
            sessionActive && stopEvent == null -> (nowMonotonicNs - startEvent.monotonicNs).coerceAtLeast(0L)
            stopEvent != null && stopEvent.monotonicNs >= startEvent.monotonicNs ->
                stopEvent.monotonicNs - startEvent.monotonicNs
            else -> (scoped.maxOfOrNull { it.monotonicNs } ?: startEvent.monotonicNs) - startEvent.monotonicNs
        }

        val fwCount = scoped.count { it.eventType == JourneyEventType.FALSE_WAKE }
        val nearMissCount = scoped.count { it.eventType == JourneyEventType.FALSE_WAKE && it.nearMissLabel == true }
        val hours = elapsedNs.toDouble() / 3_600_000_000_000.0
        val rate = if (hours > 0.0) fwCount / hours else null
        return FalseWakeWatchSummary(
            falseWakeCount = fwCount,
            nearMissCount = nearMissCount,
            elapsedNanos = elapsedNs,
            ratePerHour = rate,
        )
    }

    fun computeLatestBatterySummary(records: List<JourneyRecord>): BatteryRunSummary? {
        val startRec = records.lastOrNull { it.eventType == JourneyEventType.BATTERY_START } ?: return null
        val startIdx = records.lastIndexOf(startRec)
        val endRec = records.drop(startIdx + 1).lastOrNull { it.eventType == JourneyEventType.BATTERY_END }

        val elapsedNs = if (endRec != null && endRec.monotonicNs >= startRec.monotonicNs) {
            endRec.monotonicNs - startRec.monotonicNs
        } else {
            0L
        }
        val pctPerHr = if (endRec != null) {
            computePercentPerHour(startRec.batteryPercent, endRec.batteryPercent, elapsedNs)
        } else {
            null
        }
        val chargeDelta = if (endRec != null && startRec.chargeCounterUah != null && endRec.chargeCounterUah != null) {
            startRec.chargeCounterUah - endRec.chargeCounterUah
        } else {
            null
        }
        val charging = (startRec.charging == true) || (endRec?.charging == true)
        val dropPct = if (endRec != null && startRec.batteryPercent != null && endRec.batteryPercent != null) {
            kotlin.math.abs(startRec.batteryPercent - endRec.batteryPercent)
        } else {
            0f
        }
        val coarseNote = when {
            endRec == null -> "Battery session in progress (End not recorded yet)."
            charging -> "WARNING: Charging was active; not a valid battery drain measurement."
            elapsedNs < 2L * 3_600_000_000_000L -> "Coarse integer % steps or short run (<2h): report % drop cleanly without rounding into a pass (drop=${String.format(Locale.US, "%.1f%%", dropPct)})."
            else -> "Measured whole-device drain (Android 1% steps are coarse; delta=${String.format(Locale.US, "%.1f%%", dropPct)})."
        }

        return BatteryRunSummary(
            runKind = startRec.batteryRunKind ?: BatteryRunKind.LISTENING_ON,
            startRecord = startRec,
            endRecord = endRec,
            elapsedNanos = elapsedNs,
            percentPerHour = pctPerHr,
            chargeCounterDeltaUah = chargeDelta,
            chargingObserved = charging,
            coarseStepNote = coarseNote,
        )
    }

    fun formatExportSummary(
        records: List<JourneyRecord>,
        activeMode: WakeSessionMode,
        activeSessionId: String?,
        activeThreshold: Float,
        nowMonotonicNs: Long,
        sessionActive: Boolean,
    ): String {
        val merged = mergeDetectionOutcomes(records)
        val call50 = aggregate50CallCounters(merged, activeSessionId)
        val primaryLatency = computePrimaryScopedLatency(
            records = merged,
            activeSessionId = activeSessionId,
            activeThreshold = activeThreshold,
            sessionActive = sessionActive,
        )
        val allLatencyScopes = computeLatencyBySessionAndThreshold(merged)
        val fwWatch = computeFalseWakeWatchStats(
            records = merged,
            sessionId = if (activeMode == WakeSessionMode.FALSE_WAKE_WATCH) activeSessionId else null,
            nowMonotonicNs = nowMonotonicNs,
            sessionActive = sessionActive && activeMode == WakeSessionMode.FALSE_WAKE_WATCH,
        )
        val battery = computeLatestBatterySummary(merged)
        val thresholdRows = aggregateThresholdComparisons(merged)
        val scoreCount = merged.count { it.eventType == JourneyEventType.DETECTED && it.score != null }
        val suppressedCount = merged.count { it.eventType == JourneyEventType.SUPPRESSED_WHILE_NOT_READY }

        return buildString {
            appendLine("=== Jarvis Wake Measure Summary ===")
            appendLine("Session mode: ${activeMode.label}")
            appendLine(String.format(Locale.US, "Active threshold: %.2f", activeThreshold))
            appendLine("Score availability: ${if (scoreCount > 0) "present on $scoreCount events" else "absent (sherpa-onnx v1.13.8 KeywordSpotterResult exposes no confidence score)"}")
            appendLine("Audio / transcripts stored: none (count and timing only)")
            appendLine()
            appendLine("-- Detection 50-Call Breakdown (15/15/10/10 gate targets; pocket excluded) --")
            appendLine("  50-call session: ${call50.sessionId ?: "none"}")
            WakeEnvironment.gateEnvironments.forEach { env ->
                val c = call50.countersByEnvironment.getValue(env)
                appendLine("  ${env.label}: detected=${c.detected}, missed=${c.missed}, target=${c.target}")
            }
            appendLine("  Gate total: detected=${call50.gateDetectedTotal}/${call50.gateTargetTotal}, missed=${call50.gateMissedTotal}, completed=${call50.gateCompletedTotal}/${call50.gateTargetTotal}")
            appendLine("  Pocket (excluded from gate): detected=${call50.pocketDetected}, missed=${call50.pocketMissed}")
            appendLine()
            appendLine("-- False-Wake Watch --")
            appendLine("  False wakes: ${fwWatch.falseWakeCount} (near-miss labeled: ${fwWatch.nearMissCount})")
            appendLine("  Watch duration: ${formatDurationHms(fwWatch.elapsedNanos)}")
            appendLine("  Rate: ${fwWatch.ratePerHour?.let { String.format(Locale.US, "%.2f / hr", it) } ?: "n/a (0s)"}")
            appendLine("  Suppressed while NOT READY: $suppressedCount")
            appendLine()
            appendLine("-- Wake-to-Orb Latency (single monotonic clock: System.nanoTime()) --")
            appendLine("  Definition: $LATENCY_DEFINITION")
            appendLine("  Primary scope (${primaryLatency.scopeLabel}):")
            appendLine("    Cold: n=${primaryLatency.cold.sampleCount}, p50=${fmtMs(primaryLatency.cold.p50Ms)}, p95=${fmtMs(primaryLatency.cold.p95Ms)}")
            appendLine("    Warm: n=${primaryLatency.warm.sampleCount}, p50=${fmtMs(primaryLatency.warm.p50Ms)}, p95=${fmtMs(primaryLatency.warm.p95Ms)}")
            if (allLatencyScopes.size > 1) {
                appendLine("  All recorded (session, threshold) scopes (never pooled across thresholds/sessions):")
                allLatencyScopes.forEach { s ->
                    appendLine(
                        "    ${s.scopeLabel}: cold(n=${s.cold.sampleCount}, p50=${fmtMs(s.cold.p50Ms)}, p95=${fmtMs(s.cold.p95Ms)}) | " +
                            "warm(n=${s.warm.sampleCount}, p50=${fmtMs(s.warm.p50Ms)}, p95=${fmtMs(s.warm.p95Ms)})",
                    )
                }
            }
            appendLine()
            if (thresholdRows.isNotEmpty()) {
                appendLine("-- Threshold Tuning Comparison --")
                thresholdRows.forEach { row ->
                    appendLine(
                        String.format(
                            Locale.US,
                            "  thr=%.2f: detected=%d, missed=%d, false_wake=%d",
                            row.threshold,
                            row.detectedCount,
                            row.missedCount,
                            row.falseWakeCount,
                        ),
                    )
                }
                appendLine()
            }
            appendLine("-- Battery Run --")
            if (battery == null) {
                appendLine("  No battery session recorded yet.")
            } else {
                appendLine("  Kind: ${battery.runKind.label}")
                appendLine("  Start: ${formatBatteryPoint(battery.startRecord)}")
                appendLine("  End: ${battery.endRecord?.let { formatBatteryPoint(it) } ?: "pending"}")
                appendLine("  Elapsed: ${formatDurationHms(battery.elapsedNanos)}")
                appendLine("  Drain rate: ${battery.percentPerHour?.let { String.format(Locale.US, "%.2f %%/hr", it) } ?: "n/a"}")
                battery.chargeCounterDeltaUah?.let { appendLine("  Charge counter delta: $it uAh") }
                appendLine("  Notes: ${battery.coarseStepNote}")
            }
        }.trimEnd()
    }

    private fun formatBatteryPoint(r: JourneyRecord): String {
        val pct = r.batteryPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "n/a"
        val temp = r.batteryTempC?.let { String.format(Locale.US, "%.1fC", it) } ?: "n/a"
        val chg = when (r.charging) {
            true -> "charging"
            false -> "discharging"
            null -> "unknown"
        }
        val screen = when (r.screenOn) {
            true -> "screen_on"
            false -> "screen_off"
            null -> "screen_unknown"
        }
        val cc = r.chargeCounterUah?.let { ", chargeCounter=${it}uAh" } ?: ""
        val th = r.thermalStatus?.let { ", thermal=$it" } ?: ""
        return "pct=$pct, temp=$temp, $chg, $screen$cc$th"
    }

    fun formatDurationHms(elapsedNanos: Long): String {
        val secs = (elapsedNanos / 1_000_000_000L).coerceAtLeast(0L)
        val h = secs / 3600L
        val m = (secs % 3600L) / 60L
        val s = secs % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    private fun fmtMs(value: Double?): String =
        value?.let { String.format(Locale.US, "%.1f ms", it) } ?: "n/a"
}
