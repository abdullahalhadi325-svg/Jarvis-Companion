package com.hadi.jarvis.companion.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.core.ActionReceipt
import kotlinx.coroutines.flow.StateFlow

class JarvisViewModel(application: Application) : AndroidViewModel(application) {
    private val host: JarvisPhase1Host =
        (application as JarvisPhase1HostProvider).phase1Host

    val state: StateFlow<JarvisState> = host.controllerState
    val caption: StateFlow<String> = host.caption
    val voiceLevel: StateFlow<Float> = host.voiceLevel
    val latestReceipt: StateFlow<ActionReceipt?> = host.latestReceipt
    val pendingConfirmation: StateFlow<ConfirmationPromptUi?> = host.pendingConfirmation

    fun currentMonotonicMs(): Long = host.currentMonotonicMs()

    fun onTalkToJarvis() {
        host.onTalkPressed()
    }

    fun onTalkPermissionDenied() {
        host.onTalkPermissionDenied()
    }

    fun onStopPressed() {
        host.onStopPressed()
    }

    fun onTypedCommand(text: String) {
        host.onTypedCommand(text)
    }

    fun onConfirmationAllow(proposalId: String) {
        host.onConfirmationAllow(proposalId)
    }

    fun onConfirmationCancel(proposalId: String) {
        host.onConfirmationCancel(proposalId)
    }
}
