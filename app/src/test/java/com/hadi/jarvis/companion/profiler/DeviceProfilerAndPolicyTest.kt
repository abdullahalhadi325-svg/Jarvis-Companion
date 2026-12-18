package com.hadi.jarvis.companion.profiler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceProfilerAndPolicyTest {

    @Test
    fun `device tier classifier respects RAM boundaries and storage-wins rule`() {
        val abundantStorage = 20L * 1024L * 1024L * 1024L // 20 GB free

        // 4GB tier (< 5.5 GB)
        val ram4gb = 4L * 1024L * 1024L * 1024L
        val (tier4, constrained4) = DeviceTierClassifier.classify(ram4gb, abundantStorage, 8)
        assertEquals(DeviceHardwareTier.TIER_4GB, tier4)
        assertFalse(constrained4)

        // 8GB tier (5.5 GB - 10 GB, e.g. Huawei P30 with ~7.4 GB reported)
        val ram8gb = 7_800_000_000L
        val (tier8, constrained8) = DeviceTierClassifier.classify(ram8gb, abundantStorage, 8)
        assertEquals(DeviceHardwareTier.TIER_8GB, tier8)
        assertFalse(constrained8)

        // 12GB tier (10 GB - 14 GB)
        val ram12gb = 12L * 1024L * 1024L * 1024L
        val (tier12, constrained12) = DeviceTierClassifier.classify(ram12gb, abundantStorage, 8)
        assertEquals(DeviceHardwareTier.TIER_12GB, tier12)
        assertFalse(constrained12)

        // 16GB tier (> 14 GB)
        val ram16gb = 16L * 1024L * 1024L * 1024L
        val (tier16, constrained16) = DeviceTierClassifier.classify(ram16gb, abundantStorage, 8)
        assertEquals(DeviceHardwareTier.TIER_16GB, tier16)
        assertFalse(constrained16)

        // Storage-wins rule: 8GB RAM but only 1.2 GB free storage -> storage wins, caps to 4GB tier
        val lowStorage = 1_200_000_000L
        val (tierConstrained, constrainedFlag) = DeviceTierClassifier.classify(ram8gb, lowStorage, 8)
        assertEquals(DeviceHardwareTier.TIER_4GB, tierConstrained)
        assertTrue(constrainedFlag)
    }

    @Test
    fun `model suggestions match tier rules and 4GB tier never suggests local LLM`() {
        // 4GB tier
        val (model4, desc4) = DeviceTierClassifier.modelSuggestion(DeviceHardwareTier.TIER_4GB, storageConstrained = false)
        assertNull("4GB tier must not suggest local LLM", model4)
        assertTrue(desc4.contains("No Local LLM suggested"))

        // 8GB tier (P30 target)
        val (model8, desc8) = DeviceTierClassifier.modelSuggestion(DeviceHardwareTier.TIER_8GB, storageConstrained = false)
        assertEquals("qwen3-1.7b-q4_k_m", model8)
        assertTrue(desc8.contains("Huawei P30 target"))

        // Storage constrained
        val (modelConstrained, descConstrained) = DeviceTierClassifier.modelSuggestion(DeviceHardwareTier.TIER_8GB, storageConstrained = true)
        assertNull(modelConstrained)
        assertTrue(descConstrained.contains("Storage is limited"))
    }

    @Test
    fun `thread recommendation reserves core for UI and never recommends 8 threads`() {
        assertEquals(1, DeviceTierClassifier.recommendThreads(1))
        assertEquals(1, DeviceTierClassifier.recommendThreads(2))
        assertEquals(2, DeviceTierClassifier.recommendThreads(4))
        assertEquals(3, DeviceTierClassifier.recommendThreads(6))
        assertEquals(4, DeviceTierClassifier.recommendThreads(8))
        assertEquals(4, DeviceTierClassifier.recommendThreads(12))
        assertEquals(4, DeviceTierClassifier.recommendThreads(16))
    }

    @Test
    fun `warm sleep policy handles idle timeout, low battery, and thermal sleep in virtual time`() {
        var virtualTime = 1_000_000L
        val policy = WarmSleepAndThermalPolicy(
            idleTimeoutMs = 600_000L, // 10 minutes
            lowBatteryThresholdPercent = 15,
            recoveryCooldownMs = 30_000L,
            clock = { virtualTime },
        )

        // Initially warm
        assertEquals(WarmSleepState.WARM, policy.evaluateWarmSleepState(isCharging = false, batteryPercent = 80, now = virtualTime))

        // Idle for 11 minutes while not charging -> IDLE_SLEEPING
        virtualTime += 660_000L
        assertEquals(WarmSleepState.IDLE_SLEEPING, policy.evaluateWarmSleepState(isCharging = false, batteryPercent = 80, now = virtualTime))

        // When charging, remains warm even after long idle
        assertEquals(WarmSleepState.WARM, policy.evaluateWarmSleepState(isCharging = true, batteryPercent = 80, now = virtualTime))

        // Recent activity resets idle
        policy.recordActivity(now = virtualTime)
        assertEquals(WarmSleepState.WARM, policy.evaluateWarmSleepState(isCharging = false, batteryPercent = 80, now = virtualTime))

        // Low battery (<15%) when not charging -> LOW_BATTERY_SLEEPING
        assertEquals(WarmSleepState.LOW_BATTERY_SLEEPING, policy.evaluateWarmSleepState(isCharging = false, batteryPercent = 12, now = virtualTime))
        // But when charging, low battery does not sleep
        assertEquals(WarmSleepState.WARM, policy.evaluateWarmSleepState(isCharging = true, batteryPercent = 12, now = virtualTime))
    }

    @Test
    fun `thermal ladder steps down immediately with captions and recovers without oscillation`() {
        var virtualTime = 100_000L
        val policy = WarmSleepAndThermalPolicy(
            recoveryCooldownMs = 30_000L,
            clock = { virtualTime },
        )

        assertEquals(ThermalStep.NORMAL, policy.currentStep())

        // Moderate throttling (status 2) -> STEP 2 immediately
        val step2 = policy.updateThermalStatus(2, now = virtualTime)
        assertEquals(ThermalStep.STEP_2_LLM_THROTTLED, step2)
        assertEquals("তাপমাত্রা বৃদ্ধি: মডেলের গতি কমানো হলো", step2.captionBn)

        // Severe throttling (status 3) -> STEP 3 immediately
        virtualTime += 5_000L
        val step3 = policy.updateThermalStatus(3, now = virtualTime)
        assertEquals(ThermalStep.STEP_3_PROACTIVE_DEFERRED, step3)

        // Critical throttling (status 4) -> STEP 4 (LLM sleeping)
        virtualTime += 5_000L
        val step4 = policy.updateThermalStatus(4, now = virtualTime)
        assertEquals(ThermalStep.STEP_4_LLM_SLEEPING, step4)
        assertEquals(WarmSleepState.THERMAL_SLEEPING, policy.evaluateWarmSleepState(isCharging = true, batteryPercent = 90, now = virtualTime))

        // Temperature immediately drops to 0, but cooldown of 30s has NOT passed -> stays at step 4 (no oscillation!)
        virtualTime += 10_000L
        val coolingTooSoon = policy.updateThermalStatus(0, now = virtualTime)
        assertEquals(ThermalStep.STEP_4_LLM_SLEEPING, coolingTooSoon)

        // After 30s cooldown -> steps up one tier to step 3
        virtualTime += 21_000L // total 31s elapsed
        val stepAfterCooldown = policy.updateThermalStatus(0, now = virtualTime)
        assertEquals(ThermalStep.STEP_3_PROACTIVE_DEFERRED, stepAfterCooldown)

        // Another 30s -> steps up to step 2
        virtualTime += 31_000L
        val stepUp2 = policy.updateThermalStatus(0, now = virtualTime)
        assertEquals(ThermalStep.STEP_2_LLM_THROTTLED, stepUp2)
    }
}
