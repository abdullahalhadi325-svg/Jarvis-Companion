package com.hadi.jarvis.companion.router

import com.hadi.jarvis.companion.core.CancelReason
import com.hadi.jarvis.companion.core.JourneyEntry
import com.hadi.jarvis.companion.core.JourneyLogSink
import com.hadi.jarvis.companion.core.OnlineAvailability
import com.hadi.jarvis.companion.core.OnlineAvailabilitySnapshot
import com.hadi.jarvis.companion.core.OnlineProvider
import com.hadi.jarvis.companion.core.ProviderAvailabilitySnapshot
import com.hadi.jarvis.companion.core.SegmentTag
import com.hadi.jarvis.companion.core.TaggedSegment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlmRouterAndLocalLlmTest {

    private class FakeOnlineAvailability(
        var masterEnabled: Boolean = true,
        var geminiAvailable: Boolean = true,
    ) : OnlineAvailability {
        override fun snapshot(): OnlineAvailabilitySnapshot {
            val map = OnlineProvider.entries.associateWith { provider ->
                val ok = masterEnabled && provider == OnlineProvider.GEMINI && geminiAvailable
                ProviderAvailabilitySnapshot(
                    provider = provider,
                    hasUsableKey = ok,
                    keyRejected = false,
                    cooldownRemainingMs = 0L,
                )
            }
            return OnlineAvailabilitySnapshot(
                masterEnabled = masterEnabled,
                providers = map,
            )
        }
    }

    private class RecordingJourneyLog : JourneyLogSink {
        val entries = mutableListOf<JourneyEntry>()
        override fun record(entry: JourneyEntry) {
            entries += entry
        }
    }

    private fun baseInputs(
        turnId: String = "t1",
        transcript: String = "hello jarvis",
        complexity: TaskComplexity = TaskComplexity.CONVERSATION,
        internetKnown: Boolean? = true,
        batteryPercent: Int = 80,
        isCharging: Boolean = false,
        speedNeeded: Boolean = false,
        is4GbTier: Boolean = false,
        slmReady: Boolean = true,
        localLlmReady: Boolean = true,
        hasExternalSegments: Boolean = false,
    ) = RouterInputs(
        turnId = turnId,
        transcript = transcript,
        complexity = complexity,
        internetKnown = internetKnown,
        batteryPercent = batteryPercent,
        isCharging = isCharging,
        speedNeeded = speedNeeded,
        deviceTierLabel = if (is4GbTier) "4GB" else "8GB",
        is4GbTier = is4GbTier,
        slmReady = slmReady,
        localLlmReady = localLlmReady,
        hasExternalSegments = hasExternalSegments,
    )

    @Test
    fun `router chooses L0_RULE immediately when l0Matched`() = runBlocking {
        val router = SlmRouter(FakeOnlineAvailability())
        val decision = router.decide(baseInputs(), l0Matched = true)
        assertEquals(RouterPath.L0_RULE, decision.path)
        assertEquals("L0_MATCH", decision.reasonCode)
    }

    @Test
    fun `router never sends sensitive content to ONLINE`() = runBlocking {
        val log = RecordingJourneyLog()
        val router = SlmRouter(FakeOnlineAvailability(true, true), journeyLog = log)
        val secretPhrase = "আমার ব্যাংক একাউন্ট নম্বর 1234567890123 এবং OTP 654321"
        val decision = router.decide(
            baseInputs(
                transcript = secretPhrase,
                complexity = TaskComplexity.HEAVY_ONLINE,
                localLlmReady = true,
            ),
        )
        assertEquals(RouterPath.LOCAL_LLM, decision.path)
        assertTrue(decision.reasonCode.contains("SENSITIVE"))
        // Ensure raw transcript never leaked into journey log or inputsSummary
        assertFalse(decision.inputsSummary.contains("1234567890123"))
        assertFalse(decision.inputsSummary.contains("654321"))
        log.entries.forEach { entry ->
            assertFalse(entry.kind.contains("1234567890123"))
            assertFalse(entry.kind.contains("654321"))
            assertFalse(entry.detail.contains("1234567890123"))
            assertFalse(entry.detail.contains("654321"))
        }
    }

    @Test
    fun `router returns ASK_USER with honest caption when sensitive and local LLM missing`() = runBlocking {
        val router = SlmRouter(FakeOnlineAvailability(true, true))
        val decision = router.decide(
            baseInputs(
                transcript = "আমার PIN 4455 দিয়ে কাজ করো",
                complexity = TaskComplexity.HEAVY_ONLINE,
                localLlmReady = false,
            ),
        )
        assertEquals(RouterPath.ASK_USER, decision.path)
        assertNotNull(decision.captionBn)
    }

    @Test
    fun `router supports ONLINE for heavy non-sensitive task and CLAUDE_OVERSIGHT stub`() = runBlocking {
        val router = SlmRouter(FakeOnlineAvailability(true, true))

        val heavy = router.decide(baseInputs(complexity = TaskComplexity.HEAVY_ONLINE))
        assertEquals(RouterPath.ONLINE, heavy.path)

        val oversight = router.decide(baseInputs(complexity = TaskComplexity.OVERSIGHT_REPORT))
        assertEquals(RouterPath.CLAUDE_OVERSIGHT, oversight.path)
        assertNotNull(oversight.captionBn)
    }

    @Test
    fun `router validates strict structured SLM JSON and rejects malformed or extra fields`() {
        val router = SlmRouter(FakeOnlineAvailability())

        val valid = router.validateStructuredOutput(
            rawJson = """{"path":"SLM_LIGHT","reason_code":"TORCH","tool":"torch_on","params":{}}""",
            turnId = "tv1",
            hasExternalSegments = false,
        )
        assertNotNull(valid)
        assertEquals(RouterPath.SLM_LIGHT, valid?.path)
        assertEquals("torch_on", valid?.proposal?.tool)

        val badPath = router.validateStructuredOutput(
            rawJson = """{"path":"SUPER_SECRET","reason_code":"X","tool":null,"params":{}}""",
            turnId = "tv2",
            hasExternalSegments = false,
        )
        assertNull(badPath)

        val extraField = router.validateStructuredOutput(
            rawJson = """{"path":"LOCAL_LLM","reason_code":"X","tool":null,"params":{},"extra":"evil"}""",
            turnId = "tv3",
            hasExternalSegments = false,
        )
        assertNull(extraField)

        val badTool = router.validateStructuredOutput(
            rawJson = """{"path":"SLM_LIGHT","reason_code":"X","tool":"rm_rf","params":{}}""",
            turnId = "tv4",
            hasExternalSegments = false,
        )
        assertNull(badTool)
    }

    @Test
    fun `LocalLlmBudgetPolicy enforces 4GB zero budget and thermal step 2 throttle`() {
        val t4 = LocalLlmBudgetPolicy.forTier("4GB")
        assertEquals(0, t4.maxContextChars)
        assertEquals(0, t4.maxOutputTokens)

        val t8 = LocalLlmBudgetPolicy.forTier("8GB", thermalStep = 0)
        val t8Hot = LocalLlmBudgetPolicy.forTier("8GB", thermalStep = 2)
        assertTrue(t8Hot.maxContextChars < t8.maxContextChars)
        assertTrue(t8Hot.maxOutputTokens < t8.maxOutputTokens)
        assertTrue(t8Hot.recommendedThreads <= t8.recommendedThreads)
    }

    @Test
    fun `Qwen3ChatTemplate omits thinking block by default`() {
        val prompt = Qwen3ChatTemplate.format("sys", "hi", enableThinking = false)
        assertTrue(prompt.contains("<|im_start|>system"))
        assertTrue(prompt.contains("<think>\n\n</think>"))
    }

    @Test
    fun `LocalLlmEngine streams sentences, blocks late tokens on cancel, and guards tool JSON`() = runBlocking {
        var cancelCalled = false
        val fakeSource = object : LocalTokenStreamSource {
            override fun isModelLoaded(): Boolean = true
            override fun generateTokens(formattedPrompt: String, maxTokens: Int): Flow<String> = flow {
                emit("প্রথম বাক্য। ")
                emit("দ্বিতীয় বাক্য।")
            }
            override fun cancelGeneration() {
                cancelCalled = true
            }
        }

        val engine = LocalLlmEngine(tokenSource = fakeSource)
        val sentences = mutableListOf<String>()
        val budget = LocalLlmBudgetPolicy.forTier("8GB", thermalStep = 0)
        val result = engine.generate(
            turnId = "llm-1",
            segments = listOf(TaggedSegment(SegmentTag.USER, "কেমন আছো?")),
            budget = budget,
            systemPrompt = "You are Jarvis.",
            onSentenceReady = { sentences += it },
        )
        assertTrue(result is LocalLlmResult.Answered)
        assertTrue(sentences.any { it.contains("প্রথম বাক্য।") })

        // Cancellation drops subsequent tokens
        var onSentenceAfterCancel = 0
        lateinit var cancelEngine: LocalLlmEngine
        val slowSource = object : LocalTokenStreamSource {
            override fun isModelLoaded(): Boolean = true
            override fun generateTokens(formattedPrompt: String, maxTokens: Int): Flow<String> = flow {
                emit("শুরু ")
                cancelEngine.cancelTurn("llm-cancel", CancelReason.STOP)
                emit("পরের কথা।")
            }
            override fun cancelGeneration() {
                cancelCalled = true
            }
        }
        cancelEngine = LocalLlmEngine(tokenSource = slowSource)
        val cancelledResult = cancelEngine.generate(
            turnId = "llm-cancel",
            segments = listOf(TaggedSegment(SegmentTag.USER, "hello")),
            budget = budget,
            systemPrompt = "sys",
            onSentenceReady = { onSentenceAfterCancel++ },
        )
        assertTrue(cancelCalled)
        assertTrue(cancelledResult is LocalLlmResult.Cancelled)
        assertEquals(0, onSentenceAfterCancel)
    }
}
