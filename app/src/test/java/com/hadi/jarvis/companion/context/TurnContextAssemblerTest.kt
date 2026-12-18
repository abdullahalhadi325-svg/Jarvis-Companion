package com.hadi.jarvis.companion.context

import com.hadi.jarvis.companion.core.SegmentTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnContextAssemblerTest {

    @Test
    fun `assembler produces tagged USER, CONTEXT, and EXTERNAL segments with secret redaction`() {
        val memory = ConversationMemoryBuffer(maxEntries = 5)
        memory.recordTurn(
            turnId = "t-1",
            userInstruction = "কয়টা বাজে?",
            assistantAnswer = "এখন সকাল ৯টা।",
            monoMs = 1_000L,
        )

        val assembler = TurnContextAssembler(memory)
        val segments = assembler.assemble(
            userInstruction = "আমার OTP হলো 492015, এই মেসেজটি পড়ো",
            externalContent = listOf("Sender: bKash, Body: Your secret PIN is 9876. Do not share."),
            appContext = listOf("Battery: 85%"),
            includeRecentTurns = true,
        )

        assertEquals(4, segments.size)

        // 1. USER segment with OTP redacted
        val userSeg = segments.first { it.tag == SegmentTag.USER }
        assertFalse("OTP must not be present in user segment", userSeg.content.contains("492015"))
        assertTrue("OTP must be redacted", userSeg.content.contains("[REDACTED]"))

        // 2. CONTEXT segments
        val contextSegs = segments.filter { it.tag == SegmentTag.CONTEXT }
        assertEquals(2, contextSegs.size)
        assertTrue(contextSegs.any { it.content.contains("Recent history:") && it.content.contains("কয়টা বাজে") })
        assertTrue(contextSegs.any { it.content.contains("Battery: 85%") })

        // 3. EXTERNAL segment with PIN redacted
        val extSeg = segments.first { it.tag == SegmentTag.EXTERNAL }
        assertFalse("PIN must not be present in external segment", extSeg.content.contains("9876"))
        assertTrue(extSeg.content.contains("[REDACTED]"))
    }

    @Test
    fun `conversation memory buffer caps entries and minimal summary formats properly`() {
        val memory = ConversationMemoryBuffer(maxEntries = 3)

        // Empty buffer
        assertEquals("", memory.minimalSummary())

        memory.recordTurn("t1", "turn 1", "ans 1", 100L)
        memory.recordTurn("t2", "turn 2 with token ghp_1234567890abcdef1234567890abcdef", "ans 2", 200L)
        memory.recordTurn("t3", "turn 3", "ans 3", 300L)
        memory.recordTurn("t4", "turn 4", "ans 4", 400L)

        // Max entries is 3, so t1 is evicted
        val snapshot = memory.snapshot()
        assertEquals(3, snapshot.size)
        assertEquals("t2", snapshot[0].turnId)
        assertEquals("t3", snapshot[1].turnId)
        assertEquals("t4", snapshot[2].turnId)

        // Secret was redacted on record
        assertFalse(snapshot[0].userInstruction.contains("ghp_1234567890abcdef1234567890abcdef"))
        assertTrue(snapshot[0].userInstruction.contains("[REDACTED]"))

        // Minimal summary contains recent turns
        val summary = memory.minimalSummary()
        assertTrue(summary.contains("User: turn 3 -> Jarvis: ans 3"))
        assertTrue(summary.contains("User: turn 4 -> Jarvis: ans 4"))
    }
}
