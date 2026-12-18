package com.hadi.jarvis.companion.profiler

enum class ThermalStep(val step: Int, val description: String, val captionBn: String?) {
    NORMAL(0, "Normal operation", null),
    STEP_1_ORB_REDUCED(1, "Orb frame rate / particles reduced", "তাপমাত্রা বৃদ্ধি: গ্রাফিক্স সীমিত করা হলো"),
    STEP_2_LLM_THROTTLED(2, "LLM threads and context reduced", "তাপমাত্রা বৃদ্ধি: মডেলের গতি কমানো হলো"),
    STEP_3_PROACTIVE_DEFERRED(3, "Proactive companion analysis deferred", "তাপমাত্রা বৃদ্ধি: ব্যাকগ্রাউন্ড বিশ্লেষণ স্থগিত"),
    STEP_4_LLM_SLEEPING(4, "LLM sleeping; rules/online fallback", "উচ্চ তাপমাত্রা: লোকাল মডেল সাময়িক বন্ধ"),
}

enum class WarmSleepState {
    WARM,
    IDLE_SLEEPING,
    LOW_BATTERY_SLEEPING,
    THERMAL_SLEEPING,
}

class WarmSleepAndThermalPolicy(
    val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    val lowBatteryThresholdPercent: Int = DEFAULT_LOW_BATTERY_PERCENT,
    val recoveryCooldownMs: Long = DEFAULT_RECOVERY_COOLDOWN_MS,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private var lastActivityMs: Long = clock()
    private var currentThermalStep: ThermalStep = ThermalStep.NORMAL
    private var lastThermalStepDownMs: Long = 0L

    fun recordActivity(now: Long = clock()) {
        lastActivityMs = now
    }

    fun evaluateWarmSleepState(
        isCharging: Boolean,
        batteryPercent: Int,
        now: Long = clock(),
    ): WarmSleepState {
        if (currentThermalStep == ThermalStep.STEP_4_LLM_SLEEPING) {
            return WarmSleepState.THERMAL_SLEEPING
        }
        if (!isCharging && batteryPercent < lowBatteryThresholdPercent) {
            return WarmSleepState.LOW_BATTERY_SLEEPING
        }
        if (!isCharging && (now - lastActivityMs >= idleTimeoutMs)) {
            return WarmSleepState.IDLE_SLEEPING
        }
        return WarmSleepState.WARM
    }

    fun updateThermalStatus(
        thermalStatusInt: Int,
        now: Long = clock(),
    ): ThermalStep {
        val targetStep = when (thermalStatusInt) {
            0 -> ThermalStep.NORMAL // THERMAL_STATUS_NONE
            1 -> ThermalStep.STEP_1_ORB_REDUCED // THERMAL_STATUS_LIGHT
            2 -> ThermalStep.STEP_2_LLM_THROTTLED // THERMAL_STATUS_MODERATE
            3 -> ThermalStep.STEP_3_PROACTIVE_DEFERRED // THERMAL_STATUS_SEVERE
            else -> ThermalStep.STEP_4_LLM_SLEEPING // THERMAL_STATUS_CRITICAL and higher
        }

        if (targetStep.step > currentThermalStep.step) {
            // Immediate step-down
            currentThermalStep = targetStep
            lastThermalStepDownMs = now
        } else if (targetStep.step < currentThermalStep.step) {
            // Recovery: require cooldown to prevent oscillation
            if (now - lastThermalStepDownMs >= recoveryCooldownMs) {
                // Step up one tier at a time towards target
                val nextStepVal = currentThermalStep.step - 1
                currentThermalStep = ThermalStep.entries.first { it.step == nextStepVal }
                lastThermalStepDownMs = now
            }
        }
        return currentThermalStep
    }

    fun currentStep(): ThermalStep = currentThermalStep

    companion object {
        const val DEFAULT_IDLE_TIMEOUT_MS = 10 * 60 * 1000L // 10 minutes
        const val DEFAULT_LOW_BATTERY_PERCENT = 15
        const val DEFAULT_RECOVERY_COOLDOWN_MS = 30 * 1000L // 30 seconds
    }
}
