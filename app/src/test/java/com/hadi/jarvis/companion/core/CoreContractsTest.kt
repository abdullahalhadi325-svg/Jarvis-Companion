package com.hadi.jarvis.companion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreContractsTest {

    @Test
    fun `tool proposal preserves fields and value equality`() {
        val proposal = ToolProposal(
            id = "prop-1",
            tool = "open_app",
            params = mapOf("app" to "facebook"),
            reason = "Open facebook",
            source = ProposalSource.L0,
        )
        val sameProposal = ToolProposal(
            id = "prop-1",
            tool = "open_app",
            params = mapOf("app" to "facebook"),
            reason = "Open facebook",
            source = ProposalSource.L0,
        )

        assertEquals(sameProposal, proposal)
        assertEquals("prop-1", proposal.id)
        assertEquals("open_app", proposal.tool)
        assertEquals("facebook", proposal.params["app"])
        assertEquals("Open facebook", proposal.reason)
        assertEquals(ProposalSource.L0, proposal.source)
    }

    @Test
    fun `tool result represents success with proof and failure with reason`() {
        val success: ToolResult = ToolResult.Success(proof = "receipt-42")
        val failure: ToolResult = ToolResult.Failure(reason = "Fence blocked execution")

        assertTrue(success is ToolResult.Success)
        assertEquals("receipt-42", (success as ToolResult.Success).proof)
        assertTrue(failure is ToolResult.Failure)
        assertEquals("Fence blocked execution", (failure as ToolResult.Failure).reason)
    }

    @Test
    fun `brain tiers contain full escalation ladder`() {
        val expected = listOf(
            BrainTier.RULE,
            BrainTier.SLM_ROUTER,
            BrainTier.LOCAL_LLM,
            BrainTier.ONLINE,
            BrainTier.MUSE_OVERSIGHT,
        )
        assertEquals(expected, BrainTier.entries)
    }

    @Test
    fun `fence levels include safe confirm and red`() {
        val expected = listOf(FenceLevel.SAFE, FenceLevel.CONFIRM, FenceLevel.RED)
        assertEquals(expected, FenceLevel.entries)
        assertNotEquals(FenceLevel.SAFE, FenceLevel.RED)
        assertNotEquals(FenceLevel.CONFIRM, FenceLevel.RED)
    }

    @Test
    fun `p1a enums match exact contract entries`() {
        assertEquals(
            listOf(CancelReason.STOP, CancelReason.REPLACED, CancelReason.TIMEOUT),
            CancelReason.entries,
        )
        assertEquals(
            listOf(ClarificationKind.AMBIGUOUS, ClarificationKind.NO_MATCH),
            ClarificationKind.entries,
        )
        assertEquals(
            listOf(ConfirmationMethod.VOICE, ConfirmationMethod.TAP),
            ConfirmationMethod.entries,
        )
        assertEquals(
            listOf(DenialReason.USER, DenialReason.TIMEOUT),
            DenialReason.entries,
        )
        assertEquals(
            listOf(
                ProposalSource.L0,
                ProposalSource.SLM_ROUTER,
                ProposalSource.LOCAL_LLM,
                ProposalSource.ONLINE,
                ProposalSource.CLAUDE,
                ProposalSource.USER_UI,
                ProposalSource.SYSTEM,
            ),
            ProposalSource.entries,
        )
        assertEquals(
            listOf(
                ReceiptOutcome.VERIFIED,
                ReceiptOutcome.UNVERIFIED,
                ReceiptOutcome.FAILED,
                ReceiptOutcome.REFUSED,
                ReceiptOutcome.STOPPED,
                ReceiptOutcome.HELD_LOCKED,
                ReceiptOutcome.EXPIRED,
            ),
            ReceiptOutcome.entries,
        )
    }

    @Test
    fun `action receipt and bus envelope behave as immutable data classes`() {
        val receipt = ActionReceipt(
            proposalId = "prop-1",
            tool = "torch_on",
            redactedParams = emptyMap(),
            fence = FenceLevel.SAFE,
            source = ProposalSource.L0,
            startedAtMonoMs = 100L,
            endedAtMonoMs = 110L,
            outcome = ReceiptOutcome.VERIFIED,
            proofBn = "টর্চ চালু হয়েছে।",
            failureReasonBn = null,
        )
        assertEquals("prop-1", receipt.proposalId)
        assertEquals(ReceiptOutcome.VERIFIED, receipt.outcome)
        assertNull(receipt.failureReasonBn)

        val event = JarvisEvent.ToolFinished(receipt)
        val envelope = BusEnvelope(
            event = event,
            sequence = 1L,
            monotonicMs = 120L,
            turnId = "turn-1",
        )
        assertEquals(1L, envelope.sequence)
        assertEquals(120L, envelope.monotonicMs)
        assertEquals("turn-1", envelope.turnId)
        assertEquals(event, envelope.event)

        val journeyEntry = JourneyEntry(
            monotonicMs = 120L,
            turnId = "turn-1",
            kind = "TOOL_FINISHED_VERIFIED",
            detail = "from=Working to=Idle",
        )
        assertEquals("TOOL_FINISHED_VERIFIED", journeyEntry.kind)
    }

    @Test
    fun `jarvis events cover all lifecycle and p1a payloads including legacy ToolCompleted`() {
        val proposal = ToolProposal(
            id = "p-1",
            tool = "torch_on",
            params = emptyMap(),
            reason = "Torch on",
            source = ProposalSource.L0,
        )
        val receipt = ActionReceipt(
            proposalId = "p-1",
            tool = "torch_on",
            redactedParams = emptyMap(),
            fence = FenceLevel.SAFE,
            source = ProposalSource.L0,
            startedAtMonoMs = 10L,
            endedAtMonoMs = 20L,
            outcome = ReceiptOutcome.VERIFIED,
            proofBn = "হয়েছে",
            failureReasonBn = null,
        )
        val events: List<JarvisEvent> = listOf(
            JarvisEvent.TalkTriggered,
            JarvisEvent.StopTriggered,
            JarvisEvent.PartialTranscript("টর্চ"),
            JarvisEvent.TranscriptReady("টর্চ জ্বালাও"),
            JarvisEvent.StillThinking,
            JarvisEvent.TurnCancelled(CancelReason.TIMEOUT),
            JarvisEvent.TierSelected(BrainTier.SLM_ROUTER),
            JarvisEvent.ToolProposed(proposal, FenceLevel.SAFE),
            JarvisEvent.ClarificationRequested("বুঝিনি", ClarificationKind.NO_MATCH),
            JarvisEvent.ConfirmationRequested("p-1", FenceLevel.RED, "নিশ্চিত?", 500L),
            JarvisEvent.ConfirmationGranted("p-1", ConfirmationMethod.TAP),
            JarvisEvent.ConfirmationDenied("p-1", DenialReason.USER),
            JarvisEvent.ToolFinished(receipt),
            JarvisEvent.ToolCompleted(ToolResult.Success("ok")),
            JarvisEvent.SpeechStarted("Done"),
            JarvisEvent.SpeechFinished,
            JarvisEvent.CaptionChanged("শুনছি"),
            JarvisEvent.VoiceLevelChanged(0.5f),
            JarvisEvent.AudioFailed("অনুমতি নেই"),
            JarvisEvent.FaultOccurred("timeout"),
            JarvisEvent.Reset,
        )

        assertEquals(21, events.size)
        val proposed = events[7] as JarvisEvent.ToolProposed
        assertEquals(FenceLevel.SAFE, proposed.fence)
        assertEquals(proposal, proposed.proposal)
    }
}
