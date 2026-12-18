package com.hadi.jarvis.companion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreContractsTest {

    @Test
    fun `tool proposal preserves fields and value equality`() {
        val proposal = ToolProposal(
            tool = "ledger.append",
            params = mapOf("category" to "expense", "amount" to "120"),
            reason = "Record coffee purchase",
        )
        val sameProposal = ToolProposal(
            tool = "ledger.append",
            params = mapOf("category" to "expense", "amount" to "120"),
            reason = "Record coffee purchase",
        )

        assertEquals(sameProposal, proposal)
        assertEquals("ledger.append", proposal.tool)
        assertEquals("120", proposal.params["amount"])
        assertEquals("Record coffee purchase", proposal.reason)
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
    fun `jarvis events cover lifecycle payloads`() {
        val proposal = ToolProposal("send.sms", mapOf("to" to "owner"), "Confirm send")
        val events: List<JarvisEvent> = listOf(
            JarvisEvent.TalkTriggered,
            JarvisEvent.StopTriggered,
            JarvisEvent.TranscriptReady("hello jarvis"),
            JarvisEvent.TierSelected(BrainTier.SLM_ROUTER),
            JarvisEvent.ToolProposed(proposal, FenceLevel.RED),
            JarvisEvent.ToolCompleted(ToolResult.Success("ok")),
            JarvisEvent.SpeechStarted("Done"),
            JarvisEvent.SpeechFinished,
            JarvisEvent.FaultOccurred("timeout"),
            JarvisEvent.Reset,
        )

        assertEquals(10, events.size)
        val proposed = events[4] as JarvisEvent.ToolProposed
        assertEquals(FenceLevel.RED, proposed.fence)
        assertEquals(proposal, proposed.proposal)
    }
}
