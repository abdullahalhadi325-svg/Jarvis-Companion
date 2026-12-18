package com.hadi.jarvis.companion.controller

import com.hadi.jarvis.companion.core.BrainTier
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.ToolProposal
import com.hadi.jarvis.companion.core.ToolResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationControllerTest {

    @Test
    fun `initial state is Idle`() = runTest {
        val controller = ConversationController(scope = backgroundScope)
        assertEquals(JarvisState.Idle, controller.state.value)
    }

    @Test
    fun `talk triggered sets Listening then returns to Idle after one second`() = runTest {
        val controller = ConversationController(scope = backgroundScope)

        controller.onEvent(JarvisEvent.TalkTriggered)
        assertEquals(JarvisState.Listening, controller.state.value)

        advanceTimeBy(999L)
        runCurrent()
        assertEquals(JarvisState.Listening, controller.state.value)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(JarvisState.Idle, controller.state.value)
    }

    @Test
    fun `conversation events transition through Thinking Working Speaking and Idle`() = runTest {
        val controller = ConversationController(scope = backgroundScope)

        controller.onEvent(JarvisEvent.TalkTriggered)
        assertEquals(JarvisState.Listening, controller.state.value)

        controller.onEvent(JarvisEvent.TranscriptReady("Check battery"))
        assertEquals(JarvisState.Thinking, controller.state.value)

        controller.onEvent(JarvisEvent.TierSelected(BrainTier.RULE))
        assertEquals(JarvisState.Thinking, controller.state.value)

        controller.onEvent(
            JarvisEvent.ToolProposed(
                proposal = ToolProposal("diagnostics.battery", emptyMap(), "Read battery status"),
                fence = FenceLevel.SAFE,
            ),
        )
        assertEquals(JarvisState.Working, controller.state.value)

        controller.onEvent(JarvisEvent.ToolCompleted(ToolResult.Success("Battery 88%")))
        assertEquals(JarvisState.Speaking, controller.state.value)

        controller.onEvent(JarvisEvent.SpeechFinished)
        assertEquals(JarvisState.Idle, controller.state.value)
    }

    @Test
    fun `tool failure and fault events move to Error and reset returns to Idle`() = runTest {
        val controller = ConversationController(scope = backgroundScope)

        controller.onEvent(JarvisEvent.ToolCompleted(ToolResult.Failure("Owner approval missing")))
        assertEquals(JarvisState.Error("Owner approval missing"), controller.state.value)

        controller.onEvent(JarvisEvent.Reset)
        assertEquals(JarvisState.Idle, controller.state.value)

        controller.onEvent(JarvisEvent.FaultOccurred("Audio pipeline unavailable"))
        assertEquals(JarvisState.Error("Audio pipeline unavailable"), controller.state.value)

        controller.onEvent(JarvisEvent.StopTriggered)
        assertEquals(JarvisState.Idle, controller.state.value)
    }
}
