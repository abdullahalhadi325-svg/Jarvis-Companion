package com.hadi.jarvis.companion.controller

import com.hadi.jarvis.companion.audio.AudioEffectsStatus
import com.hadi.jarvis.companion.audio.AudioFrameSource
import com.hadi.jarvis.companion.audio.AudioPipeline
import com.hadi.jarvis.companion.audio.AudioStartResult
import com.hadi.jarvis.companion.core.ActionReceipt
import com.hadi.jarvis.companion.core.BrainTier
import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.CancelReason
import com.hadi.jarvis.companion.core.ClarificationKind
import com.hadi.jarvis.companion.core.ConfirmationMethod
import com.hadi.jarvis.companion.core.DenialReason
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.ReceiptOutcome
import com.hadi.jarvis.companion.core.ToolProposal
import com.hadi.jarvis.companion.core.ToolResult
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationControllerTest {

    private class Harness(testScope: TestScope) {
        var nowMs = 1_000L
        val journeyLog = InMemoryJourneyLog()
        val dispatcher = StandardTestDispatcher(testScope.testScheduler)
        val bus = JarvisEventBus(
            scope = testScope.backgroundScope,
            dispatcher = dispatcher,
            monotonicClockMs = { nowMs },
            journeyLog = journeyLog,
        )
        val controller = ConversationController(
            scope = testScope.backgroundScope,
            eventBus = bus,
            journeyLog = journeyLog,
            monotonicClockMs = { nowMs },
        )
        val published = mutableListOf<BusEnvelope>()

        init {
            controller.attachToBus()
            bus.subscribe { published += it }
        }

        fun publish(event: JarvisEvent, turnId: String?, scope: TestScope) {
            bus.publish(event, turnId)
            scope.runCurrent()
        }
    }

    private fun sampleProposal(id: String = "prop-1") = ToolProposal(
        id = id,
        tool = "torch_on",
        params = emptyMap(),
        reason = "Turn on torch",
        source = ProposalSource.L0,
        onlineProvider = null,
        origin = com.hadi.jarvis.companion.core.ProposalOrigin.USER_INSTRUCTION,
    )

    private fun sampleReceipt(
        proposalId: String = "prop-1",
        outcome: ReceiptOutcome = ReceiptOutcome.VERIFIED,
        proofBn: String? = "টর্চ চালু হয়েছে।",
        failureReasonBn: String? = null,
    ) = ActionReceipt(
        proposalId = proposalId,
        tool = "torch_on",
        redactedParams = emptyMap(),
        fence = FenceLevel.SAFE,
        source = ProposalSource.L0,
        onlineProvider = null,
        startedAtMonoMs = 100L,
        endedAtMonoMs = 120L,
        outcome = outcome,
        proofBn = proofBn,
        failureReasonBn = failureReasonBn,
    )

    @Test
    fun `initial state is Idle`() = runTest {
        val h = Harness(this)
        assertEquals(JarvisState.Idle, h.controller.state.value)
    }

    @Test
    fun `listening times out at 10s with TurnCancelled TIMEOUT and Bengali caption`() = runTest {
        val h = Harness(this)
        h.publish(JarvisEvent.TalkTriggered, "t1", this)
        assertEquals(JarvisState.Listening, h.controller.state.value)
        assertTrue(h.published.any { it.event is JarvisEvent.CaptionChanged && it.turnId == "t1" })

        advanceTimeBy(9_999L)
        runCurrent()
        assertEquals(JarvisState.Listening, h.controller.state.value)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(JarvisState.Idle, h.controller.state.value)
        assertTrue(
            h.published.any {
                it.turnId == "t1" && it.event == JarvisEvent.TurnCancelled(CancelReason.TIMEOUT)
            },
        )
        assertTrue(
            h.published.any {
                it.turnId == "t1" &&
                    it.event == JarvisEvent.CaptionChanged(ConversationController.CAPTION_LISTENING_TIMEOUT_BN)
            },
        )
    }

    @Test
    fun `partial transcript updates caption only while Listening and starts no work`() = runTest {
        val h = Harness(this)
        h.publish(JarvisEvent.TalkTriggered, "t1", this)
        h.publish(JarvisEvent.PartialTranscript("টর্চ"), "t1", this)

        assertEquals(JarvisState.Listening, h.controller.state.value)
        assertTrue(h.published.any { it.event == JarvisEvent.CaptionChanged("টর্চ") && it.turnId == "t1" })
        assertFalse(h.published.any { it.event is JarvisEvent.ToolProposed })
        // Transcript text must never be written to journey log
        assertTrue(h.journeyLog.snapshot().none { it.detail.contains("টর্চ") })

        // Partial transcript for wrong turn or outside Listening is dropped
        h.publish(JarvisEvent.PartialTranscript("ভুল"), "other", this)
        assertFalse(h.published.any { it.event == JarvisEvent.CaptionChanged("ভুল") })
    }

    @Test
    fun `StillThinking emits once at 1200ms and never after leaving Thinking`() = runTest {
        val h = Harness(this)
        h.publish(JarvisEvent.TalkTriggered, "t1", this)
        h.publish(JarvisEvent.TranscriptReady("কয়টা বাজে"), "t1", this)
        assertEquals(JarvisState.Thinking, h.controller.state.value)

        advanceTimeBy(1_199L)
        runCurrent()
        assertEquals(0, h.published.count { it.event == JarvisEvent.StillThinking })

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1, h.published.count { it.event == JarvisEvent.StillThinking && it.turnId == "t1" })
        assertTrue(
            h.published.any {
                it.turnId == "t1" &&
                    it.event == JarvisEvent.CaptionChanged(ConversationController.CAPTION_STILL_THINKING_BN)
            },
        )

        // Transitioning to Working before another delay never emits StillThinking again
        h.publish(JarvisEvent.ToolProposed(sampleProposal(), FenceLevel.SAFE), "t1", this)
        assertEquals(JarvisState.Working, h.controller.state.value)
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, h.published.count { it.event == JarvisEvent.StillThinking })
    }

    @Test
    fun `leaving Thinking before 1200ms prevents StillThinking`() = runTest {
        val h = Harness(this)
        h.publish(JarvisEvent.TranscriptReady("টর্চ জ্বালাও"), "t1", this)
        assertEquals(JarvisState.Thinking, h.controller.state.value)

        advanceTimeBy(400L)
        runCurrent()
        h.publish(JarvisEvent.ToolProposed(sampleProposal(), FenceLevel.SAFE), "t1", this)
        assertEquals(JarvisState.Working, h.controller.state.value)

        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(0, h.published.count { it.event == JarvisEvent.StillThinking })
    }

    @Test
    fun `watchdogs fire at 15s Thinking, 20s Working, and 35s Confirming`() = runTest {
        // Thinking watchdog
        val h1 = Harness(this)
        h1.publish(JarvisEvent.TranscriptReady("hello"), "t1", this)
        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(JarvisState.Error(ConversationController.CAPTION_THINKING_TIMEOUT_BN), h1.controller.state.value)
        assertTrue(h1.published.any { it.turnId == "t1" && it.event == JarvisEvent.TurnCancelled(CancelReason.TIMEOUT) })

        // Working watchdog
        val h2 = Harness(this)
        h2.publish(JarvisEvent.TranscriptReady("hello"), "t2", this)
        h2.publish(JarvisEvent.ToolProposed(sampleProposal(), FenceLevel.SAFE), "t2", this)
        advanceTimeBy(20_000L)
        runCurrent()
        assertEquals(JarvisState.Error(ConversationController.CAPTION_WORKING_TIMEOUT_BN), h2.controller.state.value)
        assertTrue(h2.published.any { it.turnId == "t2" && it.event == JarvisEvent.TurnCancelled(CancelReason.TIMEOUT) })

        // Confirming watchdog
        val h3 = Harness(this)
        h3.publish(JarvisEvent.TranscriptReady("hello"), "t3", this)
        h3.publish(
            JarvisEvent.ConfirmationRequested("p3", FenceLevel.RED, "নিশ্চিত করুন", 99_999L),
            "t3",
            this,
        )
        assertEquals(JarvisState.Confirming, h3.controller.state.value)
        advanceTimeBy(35_000L)
        runCurrent()
        assertEquals(JarvisState.Error(ConversationController.CAPTION_CONFIRMING_TIMEOUT_BN), h3.controller.state.value)
        assertTrue(h3.published.any { it.turnId == "t3" && it.event == JarvisEvent.TurnCancelled(CancelReason.TIMEOUT) })
    }

    @Test
    fun `confirming flow granted and denied transitions`() = runTest {
        val h = Harness(this)
        h.publish(JarvisEvent.TranscriptReady("send"), "t1", this)
        h.publish(JarvisEvent.ToolProposed(sampleProposal("p1"), FenceLevel.RED), "t1", this)
        assertEquals(JarvisState.Working, h.controller.state.value)

        h.publish(
            JarvisEvent.ConfirmationRequested("p1", FenceLevel.RED, "নিশ্চিত করবেন?", 50_000L),
            "t1",
            this,
        )
        assertEquals(JarvisState.Confirming, h.controller.state.value)

        h.publish(JarvisEvent.ConfirmationDenied("p1", DenialReason.USER), "t1", this)
        assertEquals(JarvisState.Confirming, h.controller.state.value)
        assertTrue(
            h.published.any {
                it.turnId == "t1" &&
                    it.event == JarvisEvent.CaptionChanged(ConversationController.CAPTION_CONFIRM_DENIED_USER_BN)
            },
        )

        h.publish(JarvisEvent.ConfirmationGranted("p1", ConfirmationMethod.TAP), "t1", this)
        assertEquals(JarvisState.Working, h.controller.state.value)

        h.publish(JarvisEvent.ToolFinished(sampleReceipt("p1", ReceiptOutcome.VERIFIED)), "t1", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)
    }

    @Test
    fun `clarification ends turn and sets caption`() = runTest {
        val h = Harness(this)
        h.publish(JarvisEvent.TalkTriggered, "t1", this)
        h.publish(JarvisEvent.TranscriptReady("open app"), "t1", this)
        h.publish(
            JarvisEvent.ClarificationRequested("কোন অ্যাপ?", ClarificationKind.AMBIGUOUS),
            "t1",
            this,
        )
        assertEquals(JarvisState.Idle, h.controller.state.value)
        assertTrue(h.published.any { it.turnId == "t1" && it.event == JarvisEvent.CaptionChanged("কোন অ্যাপ?") })
    }

    @Test
    fun `held locked receipt ends turn and later final receipt updates caption only`() = runTest {
        val h = Harness(this)
        h.publish(JarvisEvent.TranscriptReady("torch on"), "t1", this)
        h.publish(JarvisEvent.ToolProposed(sampleProposal("p-lock"), FenceLevel.SAFE), "t1", this)
        h.publish(
            JarvisEvent.ToolFinished(
                sampleReceipt(
                    proposalId = "p-lock",
                    outcome = ReceiptOutcome.HELD_LOCKED,
                    proofBn = "ফোন আনলক করলে কাজটি হবে।",
                ),
            ),
            "t1",
            this,
        )
        assertEquals(JarvisState.Idle, h.controller.state.value)
        // Advancing past working watchdog must NOT trigger an error because HELD_LOCKED ended the turn
        advanceTimeBy(25_000L)
        runCurrent()
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // Later final receipt updates caption only without changing state (even if Idle or Listening)
        h.publish(JarvisEvent.TalkTriggered, "t2", this)
        assertEquals(JarvisState.Listening, h.controller.state.value)
        h.publish(
            JarvisEvent.ToolFinished(
                sampleReceipt(
                    proposalId = "p-lock",
                    outcome = ReceiptOutcome.VERIFIED,
                    proofBn = "টর্চ চালু সম্পন্ন হয়েছে।",
                ),
            ),
            "t1",
            this,
        )
        assertEquals(JarvisState.Listening, h.controller.state.value)
        assertTrue(h.published.any { it.event == JarvisEvent.CaptionChanged("টর্চ চালু সম্পন্ন হয়েছে।") })
    }

    @Test
    fun `tool finished outcomes map accurately to Idle and Error`() = runTest {
        val h = Harness(this)

        h.publish(JarvisEvent.TranscriptReady("a"), "t1", this)
        h.publish(
            JarvisEvent.ToolFinished(sampleReceipt("p1", ReceiptOutcome.UNVERIFIED, proofBn = "করা হয়েছে।")),
            "t1",
            this,
        )
        assertEquals(JarvisState.Idle, h.controller.state.value)

        h.publish(JarvisEvent.TranscriptReady("b"), "t2", this)
        h.publish(
            JarvisEvent.ToolFinished(
                sampleReceipt("p2", ReceiptOutcome.FAILED, proofBn = null, failureReasonBn = "ব্যর্থ হয়েছে।"),
            ),
            "t2",
            this,
        )
        assertEquals(JarvisState.Error("ব্যর্থ হয়েছে।"), h.controller.state.value)

        h.publish(JarvisEvent.TranscriptReady("c"), "t3", this)
        h.publish(
            JarvisEvent.ToolFinished(
                sampleReceipt("p3", ReceiptOutcome.REFUSED, proofBn = null, failureReasonBn = "বাতিল।"),
            ),
            "t3",
            this,
        )
        assertEquals(JarvisState.Error("বাতিল।"), h.controller.state.value)

        h.publish(JarvisEvent.TranscriptReady("d"), "t4", this)
        h.publish(
            JarvisEvent.ToolFinished(
                sampleReceipt("p4", ReceiptOutcome.EXPIRED, proofBn = null, failureReasonBn = "মেয়াদ শেষ।"),
            ),
            "t4",
            this,
        )
        assertEquals(JarvisState.Idle, h.controller.state.value)
    }

    @Test
    fun `stop works from every state and drops late results`() = runTest {
        val h = Harness(this)

        // 1. Idle -> Stop
        h.publish(JarvisEvent.StopTriggered, null, this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // 2. Listening -> Stop
        h.publish(JarvisEvent.TalkTriggered, "t-listen", this)
        h.publish(JarvisEvent.StopTriggered, null, this)
        assertEquals(JarvisState.Idle, h.controller.state.value)
        assertTrue(h.published.any { it.turnId == "t-listen" && it.event == JarvisEvent.TurnCancelled(CancelReason.STOP) })

        // Late result after Stop is dropped!
        h.publish(JarvisEvent.ToolProposed(sampleProposal(), FenceLevel.SAFE), "t-listen", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // 3. Thinking -> Stop
        h.publish(JarvisEvent.TranscriptReady("hi"), "t-think", this)
        assertEquals(JarvisState.Thinking, h.controller.state.value)
        h.publish(JarvisEvent.StopTriggered, null, this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // 4. Working -> Stop
        h.publish(JarvisEvent.TranscriptReady("hi"), "t-work", this)
        h.publish(JarvisEvent.ToolProposed(sampleProposal(), FenceLevel.SAFE), "t-work", this)
        assertEquals(JarvisState.Working, h.controller.state.value)
        h.publish(JarvisEvent.StopTriggered, null, this)
        assertEquals(JarvisState.Idle, h.controller.state.value)
        h.publish(JarvisEvent.ToolFinished(sampleReceipt()), "t-work", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // 5. Confirming -> Stop
        h.publish(JarvisEvent.TranscriptReady("hi"), "t-conf", this)
        h.publish(JarvisEvent.ConfirmationRequested("p", FenceLevel.RED, "ok?", 9000L), "t-conf", this)
        assertEquals(JarvisState.Confirming, h.controller.state.value)
        h.publish(JarvisEvent.StopTriggered, null, this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // 6. Speaking -> Stop
        h.publish(JarvisEvent.TranscriptReady("hi"), "t-spk", this)
        h.publish(JarvisEvent.SpeechStarted("হ্যালো"), "t-spk", this)
        assertEquals(JarvisState.Speaking, h.controller.state.value)
        h.publish(JarvisEvent.StopTriggered, null, this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // 7. Error -> Stop
        h.publish(JarvisEvent.FaultOccurred("boom"), null, this)
        assertEquals(JarvisState.Error("boom"), h.controller.state.value)
        h.publish(JarvisEvent.StopTriggered, null, this)
        assertEquals(JarvisState.Idle, h.controller.state.value)
    }

    @Test
    fun `turn replacement cancels old turn and drops late results from replaced turn`() = runTest {
        val h = Harness(this)
        h.publish(JarvisEvent.TalkTriggered, "t1", this)
        h.publish(JarvisEvent.TalkTriggered, "t2", this)

        assertEquals(JarvisState.Listening, h.controller.state.value)
        assertTrue(h.published.any { it.turnId == "t1" && it.event == JarvisEvent.TurnCancelled(CancelReason.REPLACED) })

        // Late results from replaced turn t1 are dropped
        h.publish(JarvisEvent.TranscriptReady("old"), "t1", this)
        h.publish(JarvisEvent.ToolProposed(sampleProposal(), FenceLevel.SAFE), "t1", this)
        assertEquals(JarvisState.Listening, h.controller.state.value)
    }

    @Test
    fun `overtaking response events are race-adopted in Idle Listening Thinking without resurrecting cancelled turns`() = runTest {
        val h = Harness(this)

        // Proposal overtaking initiating envelope while Idle
        h.publish(JarvisEvent.ToolProposed(sampleProposal(), FenceLevel.SAFE), "t-race-1", this)
        assertEquals(JarvisState.Working, h.controller.state.value)
        h.publish(JarvisEvent.StopTriggered, null, this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // Cancelled turn must never be resurrected even via race adoption
        h.publish(JarvisEvent.ToolProposed(sampleProposal(), FenceLevel.SAFE), "t-race-1", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // Clarification overtaking while Listening for another turn
        h.publish(JarvisEvent.TalkTriggered, "t-old", this)
        h.publish(
            JarvisEvent.ClarificationRequested("বুঝিনি", ClarificationKind.NO_MATCH),
            "t-race-2",
            this,
        )
        assertEquals(JarvisState.Idle, h.controller.state.value)
        assertTrue(h.published.any { it.turnId == "t-old" && it.event == JarvisEvent.TurnCancelled(CancelReason.REPLACED) })
    }

    @Test
    fun `illegal transitions stay in current state without crashing and log rejections`() = runTest {
        val h = Harness(this)

        // 1. Idle -> SpeechStarted
        h.publish(JarvisEvent.SpeechStarted("hi"), "t1", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // 2. Idle -> ConfirmationGranted
        h.publish(JarvisEvent.ConfirmationGranted("p1", ConfirmationMethod.TAP), "t1", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // 3. Idle -> TierSelected
        h.publish(JarvisEvent.TierSelected(BrainTier.RULE), "t1", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // 4. Listening -> SpeechFinished
        h.publish(JarvisEvent.TalkTriggered, "t1", this)
        h.publish(JarvisEvent.SpeechFinished, "t1", this)
        assertEquals(JarvisState.Listening, h.controller.state.value)

        // 5. Legacy ToolCompleted in any state
        h.publish(JarvisEvent.ToolCompleted(ToolResult.Success("ok")), "t1", this)
        assertEquals(JarvisState.Listening, h.controller.state.value)

        val rejectedCount = h.journeyLog.snapshot().count { it.kind.startsWith("REJECTED_") }
        assertTrue(rejectedCount >= 5)
    }

    @Test
    fun `duplicate TranscriptReady for same turn is ignored and audio failure rules hold`() = runTest {
        val h = Harness(this)

        // AudioFailed with no active turn updates caption only
        h.publish(JarvisEvent.AudioFailed("অনুমতি নেই"), null, this)
        assertEquals(JarvisState.Idle, h.controller.state.value)
        assertTrue(h.published.any { it.event == JarvisEvent.CaptionChanged("অনুমতি নেই") })

        // AudioFailed while Listening enters Error
        h.publish(JarvisEvent.TalkTriggered, "t1", this)
        h.publish(JarvisEvent.AudioFailed("মাইক্রোফোন ব্যস্ত"), "t1", this)
        assertEquals(JarvisState.Error("মাইক্রোফোন ব্যস্ত"), h.controller.state.value)

        // Duplicate TranscriptReady while Thinking is ignored
        h.publish(JarvisEvent.TranscriptReady("টর্চ জ্বালাও"), "t2", this)
        assertEquals(JarvisState.Thinking, h.controller.state.value)
        h.publish(JarvisEvent.TranscriptReady("টর্চ জ্বালাও"), "t2", this)
        assertEquals(JarvisState.Thinking, h.controller.state.value)
        assertTrue(h.journeyLog.snapshot().any { it.kind == "DUPLICATE_TRANSCRIPT_IGNORED" && it.turnId == "t2" })

        // TierSelected while Thinking stays in Thinking and logs
        h.publish(JarvisEvent.TierSelected(BrainTier.RULE), "t2", this)
        assertEquals(JarvisState.Thinking, h.controller.state.value)
        assertTrue(h.journeyLog.snapshot().any { it.kind == "TIER_SELECTED" && it.turnId == "t2" })

        // SpeechStarted -> Speaking -> SpeechFinished -> Idle
        h.publish(JarvisEvent.SpeechStarted("হয়েছে"), "t2", this)
        assertEquals(JarvisState.Speaking, h.controller.state.value)
        h.publish(JarvisEvent.SpeechFinished, "t2", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)
    }

    @Test
    fun `normally finished turns cannot be race-adopted and resurrected in Idle`() = runTest {
        val h = Harness(this)

        // 1. Finished via ClarificationRequested
        h.publish(JarvisEvent.TranscriptReady("open app"), "fin-clar", this)
        h.publish(
            JarvisEvent.ClarificationRequested("কোন অ্যাপ?", ClarificationKind.AMBIGUOUS),
            "fin-clar",
            this,
        )
        assertEquals(JarvisState.Idle, h.controller.state.value)
        h.publish(JarvisEvent.ToolProposed(sampleProposal(), FenceLevel.SAFE), "fin-clar", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // 2. Finished via ToolFinished(VERIFIED)
        h.publish(JarvisEvent.TranscriptReady("torch on"), "fin-tool", this)
        h.publish(JarvisEvent.ToolFinished(sampleReceipt("p-fin", ReceiptOutcome.VERIFIED)), "fin-tool", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)
        h.publish(JarvisEvent.ToolProposed(sampleProposal(), FenceLevel.SAFE), "fin-tool", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)

        // 3. Finished via SpeechFinished
        h.publish(JarvisEvent.TranscriptReady("say hi"), "fin-spk", this)
        h.publish(JarvisEvent.SpeechStarted("হ্যালো"), "fin-spk", this)
        h.publish(JarvisEvent.SpeechFinished, "fin-spk", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)
        h.publish(JarvisEvent.ToolProposed(sampleProposal(), FenceLevel.SAFE), "fin-spk", this)
        h.publish(JarvisEvent.TranscriptReady("late"), "fin-spk", this)
        assertEquals(JarvisState.Idle, h.controller.state.value)
    }

    @Test
    fun `controller and audio integration Talk then Talk while Listening ends in Listening for new turn with one recorder`() = runTest {
        var nowMs = 1_000L
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journeyLog = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, dispatcher, { nowMs }, journeyLog)
        val controller = ConversationController(
            scope = backgroundScope,
            eventBus = bus,
            journeyLog = journeyLog,
            monotonicClockMs = { nowMs },
        )

        val activeRecorders = AtomicInteger(0)
        val maxConcurrentRecorders = AtomicInteger(0)
        val fakeSource = object : AudioFrameSource {
            override fun hasRecordPermission(): Boolean = true

            override fun start(
                onFrame: (ShortArray) -> Unit,
                onFailure: (String) -> Unit,
            ): AudioStartResult {
                val nowActive = activeRecorders.incrementAndGet()
                maxConcurrentRecorders.updateAndGet { prev -> maxOf(prev, nowActive) }
                return AudioStartResult.Started(AudioEffectsStatus())
            }

            override fun stop() {
                activeRecorders.updateAndGet { cur -> maxOf(0, cur - 1) }
            }
        }
        val audioPipeline = AudioPipeline(
            eventBus = bus,
            frameSource = fakeSource,
            journeyLog = journeyLog,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { nowMs },
        )
        val observedStates = mutableListOf<JarvisState>()
        val published = mutableListOf<BusEnvelope>()
        bus.subscribe { env ->
            published += env
            observedStates += controller.state.value
        }

        val subCtrl = controller.attachToBus()
        val subAudio = audioPipeline.attachToBus()

        // First Talk
        bus.publish(JarvisEvent.TalkTriggered, "turn-1")
        runCurrent()
        assertEquals(JarvisState.Listening, controller.state.value)
        assertTrue(audioPipeline.isRunning.value)
        assertEquals(1, activeRecorders.get())

        // Second Talk while still Listening -> must replace cleanly, never Error
        bus.publish(JarvisEvent.TalkTriggered, "turn-2")
        runCurrent()

        assertEquals(JarvisState.Listening, controller.state.value)
        assertTrue(audioPipeline.isRunning.value)
        assertEquals(1, activeRecorders.get())
        assertEquals(1, maxConcurrentRecorders.get())
        assertFalse(observedStates.any { it is JarvisState.Error })
        assertFalse(published.any { it.event is JarvisEvent.AudioFailed })
        assertTrue(
            published.any {
                it.turnId == "turn-1" && it.event == JarvisEvent.TurnCancelled(CancelReason.REPLACED)
            },
        )

        // Stop shuts down turn-2 cleanly
        bus.publish(JarvisEvent.StopTriggered, null)
        runCurrent()
        assertEquals(JarvisState.Idle, controller.state.value)
        assertFalse(audioPipeline.isRunning.value)
        assertEquals(0, activeRecorders.get())

        subCtrl.close()
        subAudio.close()
    }
}
