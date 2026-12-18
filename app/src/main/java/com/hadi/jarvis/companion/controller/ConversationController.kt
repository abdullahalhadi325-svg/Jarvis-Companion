package com.hadi.jarvis.companion.controller

import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.ToolResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class JarvisState {
    data object Idle : JarvisState()
    data object Listening : JarvisState()
    data object Thinking : JarvisState()
    data object Speaking : JarvisState()
    data object Working : JarvisState()
    data class Error(val message: String) : JarvisState()
}

class ConversationController(
    private val scope: CoroutineScope,
    private val listeningDurationMs: Long = DEFAULT_LISTENING_DURATION_MS,
) {
    private val _state = MutableStateFlow<JarvisState>(JarvisState.Idle)
    val state: StateFlow<JarvisState> = _state.asStateFlow()

    private var listeningTimeoutJob: Job? = null

    fun onEvent(event: JarvisEvent) {
        when (event) {
            JarvisEvent.TalkTriggered -> handleTalkTriggered()
            JarvisEvent.StopTriggered,
            JarvisEvent.SpeechFinished,
            JarvisEvent.Reset -> {
                cancelListeningTimeout()
                _state.value = JarvisState.Idle
            }

            is JarvisEvent.TranscriptReady,
            is JarvisEvent.TierSelected -> {
                cancelListeningTimeout()
                _state.value = JarvisState.Thinking
            }

            is JarvisEvent.ToolProposed -> {
                cancelListeningTimeout()
                _state.value = JarvisState.Working
            }

            is JarvisEvent.ToolCompleted -> {
                cancelListeningTimeout()
                _state.value = when (val result = event.result) {
                    is ToolResult.Success -> JarvisState.Speaking
                    is ToolResult.Failure -> JarvisState.Error(result.reason)
                }
            }

            is JarvisEvent.SpeechStarted -> {
                cancelListeningTimeout()
                _state.value = JarvisState.Speaking
            }

            is JarvisEvent.FaultOccurred -> {
                cancelListeningTimeout()
                _state.value = JarvisState.Error(event.message)
            }
        }
    }

    private fun handleTalkTriggered() {
        cancelListeningTimeout()
        _state.value = JarvisState.Listening
        listeningTimeoutJob = scope.launch {
            delay(listeningDurationMs)
            if (_state.value is JarvisState.Listening) {
                _state.value = JarvisState.Idle
            }
        }
    }

    private fun cancelListeningTimeout() {
        listeningTimeoutJob?.cancel()
        listeningTimeoutJob = null
    }

    companion object {
        const val DEFAULT_LISTENING_DURATION_MS = 1_000L
    }
}
