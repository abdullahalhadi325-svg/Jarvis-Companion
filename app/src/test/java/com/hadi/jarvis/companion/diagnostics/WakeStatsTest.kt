package com.hadi.jarvis.companion.diagnostics

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeStatsTest {

    @Test
    fun `p50 and p95 handle empty, single sample, and keep cold vs warm strictly separate`() {
        val empty = WakeStats.computeColdWarmLatency(emptyList())
        assertEquals(0, empty.first.sampleCount)
        assertNull(empty.first.p50Ms)
        assertNull(empty.first.p95Ms)
        assertEquals(0, empty.second.sampleCount)
        assertNull(empty.second.p50Ms)
        assertNull(empty.second.p95Ms)

        val records = listOf(
            // Cold: 900 ms — must NEVER mix into warm
            JourneyRecord(
                eventType = JourneyEventType.DETECTED,
                monotonicNs = 1_000_000_000L,
                coldWarm = ColdWarm.COLD,
                orbShown = true,
                tKwsCallbackNs = 1_000_000_000L,
                tOrbFirstFrameNs = 1_900_000_000L,
            ),
            // Warm: 100 ms, 200 ms, 300 ms
            JourneyRecord(
                eventType = JourneyEventType.DETECTED,
                monotonicNs = 2_000_000_000L,
                coldWarm = ColdWarm.WARM,
                orbShown = true,
                tKwsCallbackNs = 2_000_000_000L,
                tOrbFirstFrameNs = 2_100_000_000L,
            ),
            JourneyRecord(
                eventType = JourneyEventType.DETECTED,
                monotonicNs = 3_000_000_000L,
                coldWarm = ColdWarm.WARM,
                orbShown = true,
                tKwsCallbackNs = 3_000_000_000L,
                tOrbFirstFrameNs = 3_200_000_000L,
            ),
            JourneyRecord(
                eventType = JourneyEventType.DETECTED,
                monotonicNs = 4_000_000_000L,
                coldWarm = ColdWarm.WARM,
                orbShown = true,
                tKwsCallbackNs = 4_000_000_000L,
                tOrbFirstFrameNs = 4_300_000_000L,
            ),
            // Ignored when orbShown is false
            JourneyRecord(
                eventType = JourneyEventType.DETECTED,
                monotonicNs = 5_000_000_000L,
                coldWarm = ColdWarm.WARM,
                orbShown = false,
                orbNotShownReason = "permission off",
                tKwsCallbackNs = 5_000_000_000L,
                tOrbFirstFrameNs = null,
            ),
        )

        val (cold, warm) = WakeStats.computeColdWarmLatency(records)
        assertEquals(1, cold.sampleCount)
        assertEquals(900.0, cold.p50Ms!!, 1e-6)
        assertEquals(900.0, cold.p95Ms!!, 1e-6)

        assertEquals(3, warm.sampleCount)
        assertEquals(200.0, warm.p50Ms!!, 1e-6)
        // pos = 0.95 * 2 = 1.9 -> 200 + 0.9 * (300 - 200) = 290
        assertEquals(290.0, warm.p95Ms!!, 1e-6)
    }

    @Test
    fun `percentPerHour computes drain rate and guards zero or negative elapsed time`() {
        val twoHoursNs = 2L * 3_600_000_000_000L
        val rate = WakeStats.computePercentPerHour(80f, 77f, twoHoursNs)
        assertEquals(1.5, rate!!, 1e-6)

        assertNull(WakeStats.computePercentPerHour(80f, 77f, 0L))
        assertNull(WakeStats.computePercentPerHour(80f, 77f, -1_000L))
        assertNull(WakeStats.computePercentPerHour(null, 77f, twoHoursNs))
        assertNull(WakeStats.computePercentPerHour(80f, null, twoHoursNs))
    }

    @Test
    fun `50-call counter aggregation enforces 15-15-10-10 targets, excludes pocket from gate total, and computes false wake rate`() {
        val sid = "s_test_1"
        val records = mutableListOf(
            JourneyRecord(
                eventType = JourneyEventType.SESSION_STARTED,
                monotonicNs = 1_000_000_000L,
                sessionMode = WakeSessionMode.DETECTION_50,
                sessionId = sid,
            ),
        )
        repeat(14) {
            records += JourneyRecord(JourneyEventType.DETECTED, 2_000_000_000L, WakeSessionMode.DETECTION_50, sid, WakeEnvironment.QUIET_NEAR)
        }
        records += JourneyRecord(JourneyEventType.MISSED, 2_100_000_000L, WakeSessionMode.DETECTION_50, sid, WakeEnvironment.QUIET_NEAR)
        repeat(15) {
            records += JourneyRecord(JourneyEventType.DETECTED, 3_000_000_000L, WakeSessionMode.DETECTION_50, sid, WakeEnvironment.QUIET_1M)
        }
        repeat(9) {
            records += JourneyRecord(JourneyEventType.DETECTED, 4_000_000_000L, WakeSessionMode.DETECTION_50, sid, WakeEnvironment.FAR)
        }
        records += JourneyRecord(JourneyEventType.MISSED, 4_100_000_000L, WakeSessionMode.DETECTION_50, sid, WakeEnvironment.FAR)
        repeat(10) {
            records += JourneyRecord(JourneyEventType.DETECTED, 5_000_000_000L, WakeSessionMode.DETECTION_50, sid, WakeEnvironment.NOISY)
        }
        // Pocket calls must NOT inflate gate total
        repeat(5) {
            records += JourneyRecord(JourneyEventType.DETECTED, 6_000_000_000L, WakeSessionMode.DETECTION_50, sid, WakeEnvironment.POCKET)
        }
        records += JourneyRecord(JourneyEventType.MISSED, 6_100_000_000L, WakeSessionMode.DETECTION_50, sid, WakeEnvironment.POCKET)

        val summary = WakeStats.aggregate50CallCounters(records, sid)
        assertEquals(14, summary.countersByEnvironment.getValue(WakeEnvironment.QUIET_NEAR).detected)
        assertEquals(1, summary.countersByEnvironment.getValue(WakeEnvironment.QUIET_NEAR).missed)
        assertEquals(15, summary.countersByEnvironment.getValue(WakeEnvironment.QUIET_NEAR).target)
        assertFalse(summary.countersByEnvironment.getValue(WakeEnvironment.QUIET_NEAR).exceedsTarget)

        assertEquals(15, summary.countersByEnvironment.getValue(WakeEnvironment.QUIET_1M).target)
        assertEquals(10, summary.countersByEnvironment.getValue(WakeEnvironment.FAR).target)
        assertEquals(10, summary.countersByEnvironment.getValue(WakeEnvironment.NOISY).target)

        assertEquals(48, summary.gateDetectedTotal)
        assertEquals(2, summary.gateMissedTotal)
        assertEquals(50, summary.gateCompletedTotal)
        assertEquals(50, summary.gateTargetTotal)
        assertEquals(5, summary.pocketDetected)
        assertEquals(1, summary.pocketMissed)

        // False-wake watch rate per hour (2 hours elapsed, 3 false wakes -> 1.5 / hr)
        val fwId = "s_fw_2"
        val fwRecords = listOf(
            JourneyRecord(JourneyEventType.SESSION_STARTED, 10_000_000_000L, WakeSessionMode.FALSE_WAKE_WATCH, fwId),
            JourneyRecord(JourneyEventType.FALSE_WAKE, 100_000_000_000L, WakeSessionMode.FALSE_WAKE_WATCH, fwId, WakeEnvironment.NOISY),
            JourneyRecord(JourneyEventType.FALSE_WAKE, 200_000_000_000L, WakeSessionMode.FALSE_WAKE_WATCH, fwId, WakeEnvironment.NOISY, nearMissLabel = true),
            JourneyRecord(JourneyEventType.FALSE_WAKE, 300_000_000_000L, WakeSessionMode.FALSE_WAKE_WATCH, fwId, WakeEnvironment.NOISY),
        )
        val twoHoursAfterStart = 10_000_000_000L + 2L * 3_600_000_000_000L
        val fwSummary = WakeStats.computeFalseWakeWatchStats(
            records = fwRecords,
            sessionId = fwId,
            nowMonotonicNs = twoHoursAfterStart,
            sessionActive = true,
        )
        assertEquals(3, fwSummary.falseWakeCount)
        assertEquals(1, fwSummary.nearMissCount)
        assertEquals(1.5, fwSummary.ratePerHour!!, 1e-6)
    }

    @Test
    fun `journey log JSONL persists across reload and never stores audio or transcript fields`() {
        val tempDir = Files.createTempDirectory("jarvis_journey_test").toFile()
        try {
            val log = JourneyLog(tempDir)
            val sample = JourneyRecord(
                eventType = JourneyEventType.DETECTED,
                monotonicNs = 123_456_789L,
                sessionMode = WakeSessionMode.DETECTION_50,
                sessionId = "s1",
                environment = WakeEnvironment.QUIET_1M,
                threshold = 0.25f,
                score = null,
                coldWarm = ColdWarm.COLD,
                tKwsCallbackNs = 123_456_789L,
                tOrbFirstFrameNs = 223_456_789L,
                tListeningReadyNs = 3_223_456_789L,
                orbShown = true,
                screenOn = true,
                charging = false,
                batteryPercent = 82.0f,
                batteryTempC = 31.4f,
                chargeCounterUah = 2_800_000L,
                thermalStatus = "NONE",
                modelLoadMs = 142.5,
                note = "line \"quoted\"\nok",
            )
            log.append(sample)

            val rawJson = log.logFile.readText()
            assertFalse(rawJson.contains("\"transcript\""))
            assertFalse(rawJson.contains("\"audio\""))

            val reloaded = JourneyLog(tempDir).readAll()
            assertEquals(1, reloaded.size)
            val decoded = reloaded.first()
            assertNotNull(decoded)
            assertEquals(sample, decoded)
            assertTrue(log.logFile.isFile)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `detection durability preserves detection on crash and merges detection_outcome cleanly`() {
        val sid = "s_durability"
        val tKws1 = 10_000_000_000L
        val tOrb1 = 10_095_000_000L
        val tKws2 = 20_000_000_000L
        val records = listOf(
            // Complete detection: initial DETECTED + later DETECTION_OUTCOME
            JourneyRecord(
                eventType = JourneyEventType.DETECTED,
                monotonicNs = tKws1,
                sessionMode = WakeSessionMode.DETECTION_50,
                sessionId = sid,
                environment = WakeEnvironment.QUIET_NEAR,
                threshold = 0.25f,
                coldWarm = ColdWarm.COLD,
                tKwsCallbackNs = tKws1,
                orbShown = null,
            ),
            JourneyRecord(
                eventType = JourneyEventType.DETECTION_OUTCOME,
                monotonicNs = tKws1 + 3_000_000_000L,
                sessionMode = WakeSessionMode.DETECTION_50,
                sessionId = sid,
                environment = WakeEnvironment.QUIET_NEAR,
                threshold = 0.25f,
                coldWarm = ColdWarm.COLD,
                tKwsCallbackNs = tKws1,
                tOrbFirstFrameNs = tOrb1,
                tListeningReadyNs = tKws1 + 3_000_000_000L,
                orbShown = true,
            ),
            // Incomplete detection (process died before DETECTION_OUTCOME written): still counts!
            JourneyRecord(
                eventType = JourneyEventType.DETECTED,
                monotonicNs = tKws2,
                sessionMode = WakeSessionMode.DETECTION_50,
                sessionId = sid,
                environment = WakeEnvironment.QUIET_NEAR,
                threshold = 0.25f,
                coldWarm = ColdWarm.WARM,
                tKwsCallbackNs = tKws2,
                orbShown = null,
            ),
        )

        val merged = WakeStats.mergeDetectionOutcomes(records)
        assertEquals(2, merged.size)
        assertEquals(true, merged[0].orbShown)
        assertEquals(tOrb1, merged[0].tOrbFirstFrameNs)
        assertNull(merged[1].orbShown)

        val call50 = WakeStats.aggregate50CallCounters(records, sid)
        assertEquals(2, call50.gateDetectedTotal)

        val (cold, warm) = WakeStats.computeColdWarmLatency(records, sessionId = sid, thresholdFilter = 0.25f)
        assertEquals(1, cold.sampleCount)
        assertEquals(95.0, cold.p50Ms!!, 1e-6)
        assertEquals(0, warm.sampleCount)
    }

    @Test
    fun `50-call counters stay intact after starting later non-50 session and latency stays scoped per session and threshold`() {
        val sid50 = "s_50_1"
        val sidFw = "s_fw_2"
        val records = listOf(
            JourneyRecord(JourneyEventType.SESSION_STARTED, 1_000L, WakeSessionMode.DETECTION_50, sid50, WakeEnvironment.QUIET_NEAR, 0.25f),
            JourneyRecord(
                eventType = JourneyEventType.DETECTED,
                monotonicNs = 1_000_000_000L,
                sessionMode = WakeSessionMode.DETECTION_50,
                sessionId = sid50,
                environment = WakeEnvironment.QUIET_NEAR,
                threshold = 0.25f,
                coldWarm = ColdWarm.WARM,
                tKwsCallbackNs = 1_000_000_000L,
                tOrbFirstFrameNs = 1_120_000_000L,
                orbShown = true,
            ),
            // Later false-wake / tuning sessions must NOT wipe out 50-call totals or mix thr=0.35 into thr=0.25
            JourneyRecord(JourneyEventType.SESSION_STARTED, 2_000_000_000L, WakeSessionMode.FALSE_WAKE_WATCH, sidFw, WakeEnvironment.NOISY, 0.35f),
            JourneyRecord(JourneyEventType.FALSE_WAKE, 3_000_000_000L, WakeSessionMode.FALSE_WAKE_WATCH, sidFw, WakeEnvironment.NOISY, 0.35f),
            JourneyRecord(
                eventType = JourneyEventType.DETECTED,
                monotonicNs = 4_000_000_000L,
                sessionMode = WakeSessionMode.THRESHOLD_TUNING,
                sessionId = "s_thr_3",
                environment = WakeEnvironment.QUIET_1M,
                threshold = 0.35f,
                coldWarm = ColdWarm.WARM,
                tKwsCallbackNs = 4_000_000_000L,
                tOrbFirstFrameNs = 4_300_000_000L,
                orbShown = true,
            ),
        )

        val call50WhenViewingFw = WakeStats.aggregate50CallCounters(records, sessionId = sidFw)
        assertEquals(sid50, call50WhenViewingFw.sessionId)
        assertEquals(1, call50WhenViewingFw.gateDetectedTotal)

        val primary = WakeStats.computePrimaryScopedLatency(
            records = records,
            activeSessionId = "s_thr_3",
            activeThreshold = 0.35f,
            sessionActive = true,
        )
        assertEquals(1, primary.warm.sampleCount)
        assertEquals(300.0, primary.warm.p50Ms!!, 1e-6)
        assertTrue(primary.scopeLabel.contains("0.35"))

        val scopes = WakeStats.computeLatencyBySessionAndThreshold(records)
        assertEquals(2, scopes.size)
        assertEquals(120.0, scopes[0].warm.p50Ms!!, 1e-6)
        assertEquals(300.0, scopes[1].warm.p50Ms!!, 1e-6)
    }

    @Test
    fun `battery and stopped threshold records with null sessionId do not overwrite completed 50-call or false-wake numbers`() {
        val sid50 = "s_50_done"
        val sidFw = "s_fw_done"
        val records = mutableListOf(
            JourneyRecord(JourneyEventType.SESSION_STARTED, 1_000_000_000L, WakeSessionMode.DETECTION_50, sid50, WakeEnvironment.QUIET_NEAR, 0.25f),
            JourneyRecord(JourneyEventType.DETECTED, 2_000_000_000L, WakeSessionMode.DETECTION_50, sid50, WakeEnvironment.QUIET_NEAR, 0.25f),
            JourneyRecord(JourneyEventType.DETECTED, 3_000_000_000L, WakeSessionMode.DETECTION_50, sid50, WakeEnvironment.QUIET_1M, 0.25f),
            JourneyRecord(JourneyEventType.MISSED, 4_000_000_000L, WakeSessionMode.DETECTION_50, sid50, WakeEnvironment.FAR, 0.25f),
            JourneyRecord(JourneyEventType.SESSION_STARTED, 5_000_000_000L, WakeSessionMode.FALSE_WAKE_WATCH, sidFw, WakeEnvironment.NOISY, 0.25f),
            JourneyRecord(JourneyEventType.FALSE_WAKE, 6_000_000_000L, WakeSessionMode.FALSE_WAKE_WATCH, sidFw, WakeEnvironment.NOISY, 0.25f),
            // Non-session / stopped records written afterward with sessionId = null
            JourneyRecord(JourneyEventType.BATTERY_START, 7_000_000_000L, WakeSessionMode.BATTERY_RUN, sessionId = null),
            JourneyRecord(JourneyEventType.BATTERY_END, 8_000_000_000L, WakeSessionMode.BATTERY_RUN, sessionId = null),
            JourneyRecord(JourneyEventType.THRESHOLD_CHANGED, 9_000_000_000L, sessionMode = null, sessionId = null, threshold = 0.40f),
            // Even a malformed DETECTION_50 / FALSE_WAKE_WATCH record with sessionId = null must not clobber real session
            JourneyRecord(JourneyEventType.BATTERY_START, 10_000_000_000L, WakeSessionMode.DETECTION_50, sessionId = null),
            JourneyRecord(JourneyEventType.THRESHOLD_CHANGED, 11_000_000_000L, WakeSessionMode.FALSE_WAKE_WATCH, sessionId = null, threshold = 0.45f),
        )

        val call50 = WakeStats.aggregate50CallCounters(records, sessionId = null)
        assertEquals(sid50, call50.sessionId)
        assertEquals(2, call50.gateDetectedTotal)
        assertEquals(1, call50.gateMissedTotal)

        val fw = WakeStats.computeFalseWakeWatchStats(
            records = records,
            sessionId = null,
            nowMonotonicNs = 5_000_000_000L + 3_600_000_000_000L,
            sessionActive = false,
        )
        assertEquals(1, fw.falseWakeCount)
        assertEquals(1_000_000_000L, fw.elapsedNanos)
    }
}
