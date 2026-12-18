package com.hadi.jarvis.companion.ui

import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.core.ActionReceipt
import com.hadi.jarvis.companion.core.FenceLevel
import kotlinx.coroutines.flow.StateFlow

data class JourneyEntryUi(
    val monotonicMs: Long,
    val kind: String,
)

data class ConfirmationPromptUi(
    val proposalId: String,
    val fence: FenceLevel,
    val summaryBn: String,
    val expiresAtMonoMs: Long,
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
    val latestReceipt: StateFlow<ActionReceipt?>
    val pendingConfirmation: StateFlow<ConfirmationPromptUi?>

    fun currentMonotonicMs(): Long
    fun onTalkPressed()
    fun onTalkPermissionDenied()
    fun onStopPressed()
    fun onPresetTranscript(text: String)
    fun onTypedCommand(text: String)
    fun onConfirmationAllow(proposalId: String)
    fun onConfirmationCancel(proposalId: String)
}

interface JarvisPhase1HostProvider {
    val phase1Host: JarvisPhase1Host
}
