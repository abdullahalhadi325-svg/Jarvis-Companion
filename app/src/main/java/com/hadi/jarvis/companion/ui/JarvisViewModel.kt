package com.hadi.jarvis.companion.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.hadi.jarvis.companion.controller.JarvisState
import kotlinx.coroutines.flow.StateFlow

class JarvisViewModel(application: Application) : AndroidViewModel(application) {
    private val host: JarvisPhase1Host =
        (application as JarvisPhase1HostProvider).phase1Host

    val state: StateFlow<JarvisState> = host.controllerState

    fun onTalkToJarvis() {
        host.onTalkPressed()
    }

    fun onTalkPermissionDenied() {
        host.onTalkPermissionDenied()
    }
}
