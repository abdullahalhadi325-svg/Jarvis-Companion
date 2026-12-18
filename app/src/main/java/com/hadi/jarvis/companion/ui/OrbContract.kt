package com.hadi.jarvis.companion.ui

import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.orb.OrbBucketSnapshot
import com.hadi.jarvis.companion.orb.OrbOverlayController
import com.hadi.jarvis.companion.orb.OrbSurfaceBucket
import com.hadi.jarvis.companion.orb.OrbTier
import com.hadi.jarvis.companion.orb.OrbVisualState
import kotlinx.coroutines.flow.StateFlow

fun mapJarvisStateToOrbVisualState(state: JarvisState): OrbVisualState = when (state) {
    JarvisState.Idle -> OrbVisualState.IDLE
    JarvisState.Listening -> OrbVisualState.LISTENING
    JarvisState.Thinking -> OrbVisualState.THINKING
    JarvisState.Speaking -> OrbVisualState.SPEAKING
    JarvisState.Working,
    JarvisState.Confirming,
    -> OrbVisualState.WORKING
    is JarvisState.Error -> OrbVisualState.ERROR
}

data class BatterySnapshotUi(
    val percent: Float?,
    val tempC: Float?,
    val charging: Boolean,
    val monotonicNs: Long,
    val formattedSummary: String,
)

interface OrbSpikeHost {
    val controller: OrbOverlayController
    val batterySnapshot: StateFlow<BatterySnapshotUi?>

    fun logSpikeEvent(message: String)
    fun captureBatterySnapshot()
}

interface OrbSpikeHostProvider {
    val orbSpikeHost: OrbSpikeHost
}
