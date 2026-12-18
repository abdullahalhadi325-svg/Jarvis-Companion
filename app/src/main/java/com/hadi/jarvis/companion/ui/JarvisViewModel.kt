package com.hadi.jarvis.companion.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.hadi.jarvis.companion.controller.JarvisState
import kotlinx.coroutines.flow.StateFlow

class JarvisViewModel(
    private val host: Phase1Host,
) : ViewModel() {
    val state: StateFlow<JarvisState> = host.controllerState

    fun onTalkToJarvis() {
        host.onTalkPressed()
    }

    companion object {
        fun factory(host: Phase1Host): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return JarvisViewModel(host) as T
                }
            }
    }
}
