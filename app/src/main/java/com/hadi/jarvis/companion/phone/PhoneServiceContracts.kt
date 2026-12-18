package com.hadi.jarvis.companion.phone

import java.time.DayOfWeek

data class WallClockReading(
    val year: Int,
    val monthOneBased: Int,
    val dayOfMonth: Int,
    val dayOfWeek: DayOfWeek,
    val hour24: Int,
    val minute: Int,
)

sealed class BatteryReading {
    data class Available(val percentage: Int) : BatteryReading()
    data class Unavailable(val reason: String) : BatteryReading()
}

sealed class TorchCommandResult {
    data object Dispatched : TorchCommandResult()
    data class NoHardware(val reason: String) : TorchCommandResult()
    data class Failed(val reason: String) : TorchCommandResult()
}

sealed class TorchStateReading {
    data class Known(val isOn: Boolean) : TorchStateReading()
    data class Unknown(val reason: String) : TorchStateReading()
}

data class VolumeState(
    val current: Int,
    val max: Int,
    val min: Int = 0,
)

sealed class VolumeReading {
    data class Available(val state: VolumeState) : VolumeReading()
    data class Unavailable(val reason: String) : VolumeReading()
}

sealed class VolumeSetResult {
    data object Applied : VolumeSetResult()
    data class Failed(val reason: String) : VolumeSetResult()
}

data class LauncherAppCandidate(
    val packageName: String,
    val activityName: String,
    val label: String,
)

sealed class AppResolutionResult {
    data class SingleMatch(val app: LauncherAppCandidate) : AppResolutionResult()
    data class NotFound(val appKey: String) : AppResolutionResult()
    data class Ambiguous(val appKey: String, val matchingLabels: List<String>) : AppResolutionResult()
}

sealed class AppLaunchResult {
    data object Dispatched : AppLaunchResult()
    data class Failed(val reason: String) : AppLaunchResult()
}

/**
 * Narrow boundary for all tool-related Android device and system-service calls.
 * Contains no business logic, no fence rules, and no receipt or Bengali copy formatting.
 */
interface PhoneServiceAdapter {
    fun currentWallClock(): WallClockReading
    fun readBatteryPercentage(): BatteryReading
    fun hasTorchHardware(): Boolean
    fun setTorchEnabled(enabled: Boolean): TorchCommandResult
    fun readTorchState(expected: Boolean? = null): TorchStateReading
    fun readMediaVolume(): VolumeReading
    fun setMediaVolume(level: Int): VolumeSetResult
    fun isDeviceLocked(): Boolean
    fun resolveLauncherApp(appKey: String): AppResolutionResult
    fun launchApp(candidate: LauncherAppCandidate): AppLaunchResult
    fun registerUnlockListener(onUnlocked: () -> Unit): AutoCloseable
}
