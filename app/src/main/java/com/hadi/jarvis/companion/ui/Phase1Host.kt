package com.hadi.jarvis.companion.ui

import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.core.JourneyEntry
import kotlinx.coroutines.flow.StateFlow

data class Phase1AudioEffectsUi(
    val echoCanceler: String = "UNAVAILABLE",
    val noiseSuppressor: String = "UNAVAILABLE",
)

interface Phase1Host {
    val controllerState: StateFlow<JarvisState>
    val captionBn: StateFlow<String>
    val voiceLevel: StateFlow<Float>
    val audioRunning: StateFlow<Boolean>
    val droppedFrameCount: StateFlow<Long>
    val audioEffectsStatus: StateFlow<Phase1AudioEffectsUi>
    val hasRecordPermission: StateFlow<Boolean>
    val lastL0Summary: StateFlow<String>
    val recentJourneyEntries: StateFlow<List<JourneyEntry>>

    fun onTalkPressed()
    fun onStopPressed()
    fun publishPresetTranscript(text: String)
    fun refreshRecordPermission()
}

interface Phase1HostProvider {
    val phase1Host: Phase1Host
}
