package com.hadi.jarvis.companion.ui

import com.hadi.jarvis.companion.controller.JarvisState
import kotlinx.coroutines.flow.StateFlow

data class JourneyEntryUi(
    val monotonicMs: Long,
    val kind: String,
)

interface JarvisPhase1Host {
    val controllerState: StateFlow<JarvisState>
    val caption: StateFlow<String>
    val voiceLevel: StateFlow<Float>
    val audioRunning: StateFlow<Boolean>
    val droppedFrameCount: StateFlow<Long>
    val busDroppedCount: StateFlow<Long>
    val echoNoiseStatus: StateFlow<String>
    val lastL0Summary: StateFlow<String>
    val recentJourneyEntries: StateFlow<List<JourneyEntryUi>>

    fun onTalkPressed()
    fun onTalkPermissionDenied()
    fun onStopPressed()
    fun onPresetTranscript(text: String)
}

interface JarvisPhase1HostProvider {
    val phase1Host: JarvisPhase1Host
}
