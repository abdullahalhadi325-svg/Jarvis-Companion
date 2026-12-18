package com.hadi.jarvis.companion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            onlineProvider = null,
            origin = ProposalOrigin.USER_INSTRUCTION,
        )
        val sameProposal = ToolProposal(
            id = "prop-1",
            tool = "open_app",
            params = mapOf("app" to "facebook"),
            reason = "Open facebook",
            source = ProposalSource.L0,
            onlineProvider = null,
            origin = ProposalOrigin.USER_INSTRUCTION,
        )

        assertEquals(sameProposal, proposal)
        assertEquals("prop-1", proposal.id)
        assertEquals("open_app", proposal.tool)
        assertEquals("facebook", proposal.params["app"])
        assertEquals("Open facebook", proposal.reason)
        assertEquals(ProposalSource.L0, proposal.source)
        assertNull(proposal.onlineProvider)
        assertEquals(ProposalOrigin.USER_INSTRUCTION, proposal.origin)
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
        assertEquals(
            listOf(OnlineProvider.GEMINI, OnlineProvider.OPENROUTER, OnlineProvider.GROQ),
            OnlineProvider.entries,
        )
        assertEquals(
            listOf(
                ProposalOrigin.USER_INSTRUCTION,
                ProposalOrigin.EXTERNAL_CONTENT,
                ProposalOrigin.STANDING_RULE,
                ProposalOrigin.SYSTEM,
            ),
            ProposalOrigin.entries,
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
            onlineProvider = null,
            startedAtMonoMs = 100L,
            endedAtMonoMs = 110L,
            outcome = ReceiptOutcome.VERIFIED,
            proofBn = "টর্চ চালু হয়েছে।",
            failureReasonBn = null,
        )
        assertEquals("prop-1", receipt.proposalId)
        assertEquals(ReceiptOutcome.VERIFIED, receipt.outcome)
        assertNull(receipt.failureReasonBn)
        assertNull(receipt.onlineProvider)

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
            onlineProvider = null,
            origin = ProposalOrigin.USER_INSTRUCTION,
        )
        val receipt = ActionReceipt(
            proposalId = "p-1",
            tool = "torch_on",
            redactedParams = emptyMap(),
            fence = FenceLevel.SAFE,
            source = ProposalSource.L0,
            onlineProvider = null,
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

    @Test
    fun `sentence chunker splits Bengali danda and English endings without breaking decimals or abbreviations`() {
        val text = "আজকের তাপমাত্রা ২৫.৫ ডিগ্রি সেলসিয়াস। আপনি কেমন আছেন? Dr. Rahman is here. Please call him!"
        val result = SentenceChunker.splitCompleteSentences(text)
        assertEquals(
            listOf(
                "আজকের তাপমাত্রা ২৫.৫ ডিগ্রি সেলসিয়াস।",
                "আপনি কেমন আছেন?",
                "Dr. Rahman is here.",
                "Please call him!",
            ),
            result.completedSentences,
        )
        assertEquals("", result.remainder)

        // Streaming partial test: decimal should not split prematurely
        val partial = "এখন সময় ১০."
        val splitPartial = SentenceChunker.splitCompleteSentences(partial)
        assertEquals(0, splitPartial.completedSentences.size)
        assertEquals("এখন সময় ১০.", splitPartial.remainder)

        val completedStream = partial + "৩০ মিনিট।"
        val splitCompleted = SentenceChunker.splitCompleteSentences(completedStream)
        assertEquals(listOf("এখন সময় ১০.৩০ মিনিট।"), splitCompleted.completedSentences)
    }

    @Test
    fun `sensitivity screen redacts secret keys, OTPs, passwords, and classifies categories`() {
        val clean = "আজকের আবহাওয়া কেমন?"
        val cleanResult = SensitivityScreen.screen(clean)
        assertFalse(cleanResult.isSensitive)
        assertTrue(cleanResult.categories.isEmpty())
        assertEquals(clean, cleanResult.redactedText)

        val otpText = "Your verification OTP is 482910 for account"
        val otpResult = SensitivityScreen.screen(otpText)
        assertTrue(otpResult.isSensitive)
        assertTrue(otpResult.categories.contains(SensitivityCategory.OTP_PIN_PASSWORD))
        assertFalse(otpResult.redactedText.contains("482910"))

        val bankText = "আমার বিকাশ অ্যাকাউন্ট ১২৩৪৫৬৭৮৯০১২ এ টাকা পাঠান"
        val bankResult = SensitivityScreen.screen(bankText)
        assertTrue(bankResult.isSensitive)
        assertTrue(bankResult.categories.contains(SensitivityCategory.BANKING_MONEY))

        val keyText = "Using sk-or-v1-abcdef1234567890abcdef1234567890 to connect"
        val keyResult = SensitivityScreen.screen(keyText)
        assertTrue(keyResult.isSensitive)
        assertFalse(keyResult.redactedText.contains("sk-or-v1"))
    }
}
