package com.hadi.jarvis.companion.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hadi.jarvis.companion.controller.ConversationController
import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.core.JarvisEvent
import kotlinx.coroutines.flow.StateFlow

class JarvisViewModel : ViewModel() {
    private val controller = ConversationController(scope = viewModelScope)

    val state: StateFlow<JarvisState> = controller.state

    fun onTalkToJarvis() {
        controller.onEvent(JarvisEvent.TalkTriggered)
    }
}
