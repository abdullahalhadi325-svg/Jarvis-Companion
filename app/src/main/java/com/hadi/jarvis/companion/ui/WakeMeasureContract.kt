package com.hadi.jarvis.companion.ui

import kotlinx.coroutines.flow.StateFlow

enum class WakeModeUi(val label: String) {
    DETECTION_50("Detection 50-call"),
    FALSE_WAKE_WATCH("False-wake watch"),
    BATTERY_RUN("Battery run"),
    THRESHOLD_TUNING("Threshold tuning"),
}

enum class WakeEnvUi(
    val label: String,
    val targetCount: Int,
    val includedInGate: Boolean,
) {
    QUIET_NEAR("quiet-near (~0.5 m)", 15, true),
    QUIET_1M("quiet-1m", 15, true),
    FAR("far (2-3 m)", 10, true),
    NOISY("noisy (fan/TV/talk)", 10, true),
    POCKET("pocket (excluded)", 0, false),
}

enum class WakeReadinessUi(val label: String) {
    READY("LISTENING READY"),
    NOT_READY("NOT READY (orb showing)"),
    NOT_READY_RECREATING("NOT READY (recreating spotter)"),
    OFF("OFF"),
}

enum class BatteryKindUi(val label: String) {
    LISTENING_ON("listening-on"),
    LISTENING_OFF("listening-off (baseline)"),
}

data class WakeEnvCounterUi(
    val env: WakeEnvUi,
    val detected: Int,
    val missed: Int,
    val target: Int,
    val overTarget: Boolean,
)

data class ThresholdRowUi(
    val threshold: Float,
    val detected: Int,
    val missed: Int,
    val falseWakes: Int,
)

data class WakeMeasureUiState(
    val kwsModelReady: Boolean = false,
    val kwsModelStatusText: String = "Not checked",
    val readiness: WakeReadinessUi = WakeReadinessUi.OFF,
    val isStarting: Boolean = false,
    val isListening: Boolean = false,
    val selectedMode: WakeModeUi = WakeModeUi.DETECTION_50,
    val selectedEnv: WakeEnvUi = WakeEnvUi.QUIET_NEAR,
    val nearMissIntentional: Boolean = false,
    val threshold: Float = 0.25f,
    val isThresholdLocked: Boolean = false,
    val errorMessage: String? = null,
    val statusNote: String? = null,
    val envCounters: List<WakeEnvCounterUi> = emptyList(),
    val gateDetectedTotal: Int = 0,
    val gateMissedTotal: Int = 0,
    val gateCompletedTotal: Int = 0,
    val gateTargetTotal: Int = 50,
    val pocketDetected: Int = 0,
    val pocketMissed: Int = 0,
    val falseWakeCount: Int = 0,
    val nearMissCount: Int = 0,
    val watchElapsedText: String = "00:00:00",
    val falseWakeRateText: String = "n/a (0s)",
    val thresholdRows: List<ThresholdRowUi> = emptyList(),
    val latencyScopeText: String = "Scope: no samples yet",
    val coldLatencyText: String = "n=0 (no samples yet)",
    val warmLatencyText: String = "n=0 (no samples yet)",
    val batteryKind: BatteryKindUi = BatteryKindUi.LISTENING_ON,
    val batteryActive: Boolean = false,
    val batterySummaryText: String = "No battery session started yet.",
    val batteryChargingWarning: Boolean = false,
    val recentEventLines: List<String> = emptyList(),
    val hasJourneyRecords: Boolean = false,
)

interface WakeMeasureHost {
    val state: StateFlow<WakeMeasureUiState>

    fun selectMode(mode: WakeModeUi)
    fun selectEnvironment(env: WakeEnvUi)
    fun setNearMissIntentional(enabled: Boolean)
    fun updateThreshold(threshold: Float)
    fun startListening()
    fun stopListening()
    fun markMiss()
    fun markFalseWake()
    fun selectBatteryKind(kind: BatteryKindUi)
    fun startBatterySession()
    fun endBatterySession()
    fun formattedExportSummary(): String
    fun clearJourneyLog()
}

interface WakeMeasureHostProvider {
    val wakeMeasureHost: WakeMeasureHost
}
