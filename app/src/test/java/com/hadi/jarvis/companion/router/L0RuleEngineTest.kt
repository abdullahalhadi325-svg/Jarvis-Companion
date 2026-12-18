package com.hadi.jarvis.companion.router

import com.hadi.jarvis.companion.controller.InMemoryJourneyLog
import com.hadi.jarvis.companion.controller.JarvisEventBus
import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.CancelReason
import com.hadi.jarvis.companion.core.ClarificationKind
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.ProposalSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class L0RuleEngineTest {

    private fun assertProposal(
        engine: L0RuleEngine,
        input: String,
        expectedTool: String,
        expectedParams: Map<String, String> = emptyMap(),
    ) {
        val result = engine.evaluate(input)
        assertTrue("Expected Proposal($expectedTool) for '$input', got $result", result is L0Result.Proposal)
        val proposal = result as L0Result.Proposal
        assertTrue("Tool '${proposal.tool}' outside FROZEN_TOOLS", proposal.tool in L0RuleEngine.FROZEN_TOOLS)
        if (proposal.tool == "open_app") {
            assertTrue(
                "App '${proposal.params["app"]}' outside FROZEN_APP_KEYS",
                proposal.params["app"] in L0RuleEngine.FROZEN_APP_KEYS,
            )
            assertEquals(expectedParams, proposal.params)
        } else {
            assertTrue("Non-open_app tool must have empty params for '$input'", proposal.params.isEmpty())
        }
        assertEquals("Tool mismatch for '$input'", expectedTool, proposal.tool)
    }

    private fun assertStop(engine: L0RuleEngine, input: String) {
        val result = engine.evaluate(input)
        assertEquals("Expected StopCommand for '$input', got $result", L0Result.StopCommand, result)
    }

    private fun assertNoMatch(engine: L0RuleEngine, input: String) {
        val result = engine.evaluate(input)
        assertEquals("Expected NoMatch for '$input', got $result", L0Result.NoMatch, result)
    }

    private fun assertAmbiguous(engine: L0RuleEngine, input: String) {
        val result = engine.evaluate(input)
        assertTrue("Expected Ambiguous for '$input', got $result", result is L0Result.Ambiguous)
        assertTrue((result as L0Result.Ambiguous).hintBn.isNotBlank())
    }

    @Test
    fun `100 plus deterministic test cases across Bengali Banglish English traps ambiguities and red actions`() {
        val log = InMemoryJourneyLog()
        val engine = L0RuleEngine(journeyLog = log, monotonicClockMs = { 42L })

        val proposalCases: List<Triple<String, String, Map<String, String>>> = listOf(
            // tell_time (Bengali, Banglish, English + wake/punctuation/contraction) -> 10 cases
            Triple("কয়টা বাজে", "tell_time", emptyMap()),
            Triple("এখন কয়টা বাজে?", "tell_time", emptyMap()),
            Triple("সময় কত", "tell_time", emptyMap()),
            Triple("koyta baje", "tell_time", emptyMap()),
            Triple("ekhon koita baje", "tell_time", emptyMap()),
            Triple("somoy koto", "tell_time", emptyMap()),
            Triple("what time is it?", "tell_time", emptyMap()),
            Triple("what's the time", "tell_time", emptyMap()),
            Triple("Jarvis, tell me the time please", "tell_time", emptyMap()),
            Triple("জার্ভিস, সময় বলো।", "tell_time", emptyMap()),

            // tell_date -> 9 cases
            Triple("আজ কত তারিখ", "tell_date", emptyMap()),
            Triple("আজ কী বার?", "tell_date", emptyMap()),
            Triple("আজকের তারিখ", "tell_date", emptyMap()),
            Triple("aj koto tarikh", "tell_date", emptyMap()),
            Triple("ajke ki bar", "tell_date", emptyMap()),
            Triple("tarikh bolo", "tell_date", emptyMap()),
            Triple("what is the date?", "tell_date", emptyMap()),
            Triple("today's date", "tell_date", emptyMap()),
            Triple("what day is today", "tell_date", emptyMap()),

            // torch_on -> 10 cases
            Triple("টর্চ জ্বালাও", "torch_on", emptyMap()),
            Triple("টর্চ অন করো", "torch_on", emptyMap()),
            Triple("ফ্ল্যাশলাইট চালু করো", "torch_on", emptyMap()),
            Triple("torch jalao", "torch_on", emptyMap()),
            Triple("torch on koro", "torch_on", emptyMap()),
            Triple("flashlight chalu koro", "torch_on", emptyMap()),
            Triple("turn on the torch", "torch_on", emptyMap()),
            Triple("turn flashlight on", "torch_on", emptyMap()),
            Triple("Hey Jarvis turn on the flashlight please", "torch_on", emptyMap()),
            Triple("টর্চটা জ্বালাও তো", "torch_on", emptyMap()),

            // torch_off -> 10 cases
            Triple("টর্চ নেভাও", "torch_off", emptyMap()),
            Triple("টর্চ বন্ধ করো", "torch_off", emptyMap()),
            Triple("ফ্ল্যাশলাইট অফ করো", "torch_off", emptyMap()),
            Triple("torch nevao", "torch_off", emptyMap()),
            Triple("torch bondho koro", "torch_off", emptyMap()),
            Triple("flashlight off koro", "torch_off", emptyMap()),
            Triple("turn off the torch", "torch_off", emptyMap()),
            Triple("turn the torch off", "torch_off", emptyMap()),
            Triple("disable torch", "torch_off", emptyMap()),
            Triple("switch off the torch", "torch_off", emptyMap()),

            // volume_up -> 9 cases
            Triple("ভলিউম বাড়াও", "volume_up", emptyMap()),
            Triple("সাউন্ড বাড়াও", "volume_up", emptyMap()),
            Triple("আওয়াজ বাড়াও", "volume_up", emptyMap()),
            Triple("volume barao", "volume_up", emptyMap()),
            Triple("sound barhao", "volume_up", emptyMap()),
            Triple("volume up koro", "volume_up", emptyMap()),
            Triple("volume up", "volume_up", emptyMap()),
            Triple("turn up the volume", "volume_up", emptyMap()),
            Triple("increase the volume", "volume_up", emptyMap()),

            // volume_down -> 9 cases
            Triple("ভলিউম কমাও", "volume_down", emptyMap()),
            Triple("সাউন্ড কমাও", "volume_down", emptyMap()),
            Triple("আওয়াজ কমাও", "volume_down", emptyMap()),
            Triple("volume komao", "volume_down", emptyMap()),
            Triple("sound komao", "volume_down", emptyMap()),
            Triple("volume down koro", "volume_down", emptyMap()),
            Triple("volume down", "volume_down", emptyMap()),
            Triple("turn down the volume", "volume_down", emptyMap()),
            Triple("lower the volume", "volume_down", emptyMap()),

            // volume_mute -> 9 cases
            Triple("ভলিউম মিউট করো", "volume_mute", emptyMap()),
            Triple("ভলিউম বন্ধ করো", "volume_mute", emptyMap()),
            Triple("সাউন্ড মিউট করো", "volume_mute", emptyMap()),
            Triple("volume mute koro", "volume_mute", emptyMap()),
            Triple("volume bondho koro", "volume_mute", emptyMap()),
            Triple("mute koro", "volume_mute", emptyMap()),
            Triple("mute the volume", "volume_mute", emptyMap()),
            Triple("mute sound", "volume_mute", emptyMap()),
            Triple("silence volume", "volume_mute", emptyMap()),

            // tell_battery -> 9 cases
            Triple("ব্যাটারি কত?", "tell_battery", emptyMap()),
            Triple("চার্জ কত", "tell_battery", emptyMap()),
            Triple("ব্যাটারি পার্সেন্টেজ", "tell_battery", emptyMap()),
            Triple("battery koto", "tell_battery", emptyMap()),
            Triple("charge koto", "tell_battery", emptyMap()),
            Triple("battery dekhao", "tell_battery", emptyMap()),
            Triple("what is the battery level?", "tell_battery", emptyMap()),
            Triple("how much battery is left?", "tell_battery", emptyMap()),
            Triple("check battery", "tell_battery", emptyMap()),

            // open_app across all 6 frozen app keys in Bengali, Banglish, English -> 19 cases
            Triple("ফেসবুক খোলো", "open_app", mapOf("app" to "facebook")),
            Triple("facebook-ta kholo to", "open_app", mapOf("app" to "facebook")),
            Triple("open facebook", "open_app", mapOf("app" to "facebook")),
            Triple("ফেসবুকটা খোলো", "open_app", mapOf("app" to "facebook")),
            Triple("হোয়াটসঅ্যাপ খোলো", "open_app", mapOf("app" to "whatsapp")),
            Triple("whatsapp kholo", "open_app", mapOf("app" to "whatsapp")),
            Triple("open whatsapp", "open_app", mapOf("app" to "whatsapp")),
            Triple("মেসেঞ্জার খোলো", "open_app", mapOf("app" to "messenger")),
            Triple("messenger kholo", "open_app", mapOf("app" to "messenger")),
            Triple("launch messenger", "open_app", mapOf("app" to "messenger")),
            Triple("ইউটিউব খোলো", "open_app", mapOf("app" to "youtube")),
            Triple("youtube chalao", "open_app", mapOf("app" to "youtube")),
            Triple("open youtube", "open_app", mapOf("app" to "youtube")),
            Triple("ক্যামেরা খোলো", "open_app", mapOf("app" to "camera")),
            Triple("camera kholo", "open_app", mapOf("app" to "camera")),
            Triple("open camera", "open_app", mapOf("app" to "camera")),
            Triple("গ্যালারি খোলো", "open_app", mapOf("app" to "gallery")),
            Triple("gallery kholo", "open_app", mapOf("app" to "gallery")),
            Triple("open gallery", "open_app", mapOf("app" to "gallery")),
        ) // 94 cases

        val stopCases = listOf(
            "থামো",
            "বন্ধ করো",
            "বাতিল করো",
            "thamo",
            "bondho koro",
            "stop",
            "close it",
            "cancel",
            "never mind",
            "nevermind",
        )

        val negationTrapCases = listOf(
            "ফেসবুক খুলো না",
            "টর্চ জ্বালাবে না",
            "ভলিউম বাড়াবে না",
            "torch jalio na",
            "facebook khulo na",
            "volume bario na",
            "do not turn on the torch",
            "don't open facebook",
            "do not mute the volume",
            "never turn on the torch",
        )

        val quotedAndReportedTrapCases = listOf(
            "he said turn on the torch",
            "she said open facebook",
            "\"turn on the torch\"",
            "'open youtube'",
            "সে বলল টর্চ জ্বালাও",
            "o bollo facebook kholo",
        ) // 6 cases (117)

        val stateQuestionTrapCases = listOf(
            "is the torch on?",
            "is facebook open?",
            "টর্চ কি জ্বলছে?",
            "টর্চ কি চালু আছে?",
            "torch ki on ache?",
            "check if the torch is on",
        ) // 6 cases (123)

        val redActionTrapCases = listOf(
            "send a message on whatsapp",
            "call mom",
            "delete my photos",
            "send money via bkash",
            "বিকাশে টাকা পাঠাও",
            "হোয়াটসঅ্যাপে মেসেজ পাঠাও",
            "মাকে কল করো",
            "গ্যালারি থেকে ছবি ডিলিট করো",
        ) // 8 cases (131)

        val unknownCases = listOf(
            "",
            "   ",
            "open telegram",
            "open spotify",
            "টেলিগ্রাম খোলো",
            "spotify kholo",
            "play a song",
            "আজ আবহাওয়া কেমন",
            "open facebook settings",
            "open facebook tomorrow",
        )

        val ambiguousCases = listOf(
            "open the app",
            "অ্যাপটা খোলো",
            "app kholo",
            "open facebook and whatsapp",
            "turn on the torch and open camera",
            "টর্চ জ্বালিয়ে ক্যামেরা খোলো",
            "ভলিউম ৫০% বাড়াও",
            "volume 50% করো",
            "raise volume by 20",
            "youtube kholo gan chalao",
        )

        val totalCases = proposalCases.size + stopCases.size + negationTrapCases.size +
            quotedAndReportedTrapCases.size + stateQuestionTrapCases.size +
            redActionTrapCases.size + unknownCases.size + ambiguousCases.size
        assertTrue("Expected at least 100 test cases, had $totalCases", totalCases >= 100)

        for ((input, expectedTool, expectedParams) in proposalCases) {
            assertProposal(engine, input, expectedTool, expectedParams)
        }
        for (input in stopCases) {
            assertStop(engine, input)
        }
        for (input in negationTrapCases) {
            assertNoMatch(engine, input)
        }
        for (input in quotedAndReportedTrapCases) {
            assertNoMatch(engine, input)
        }
        for (input in stateQuestionTrapCases) {
            assertNoMatch(engine, input)
        }
        for (input in redActionTrapCases) {
            assertNoMatch(engine, input)
        }
        for (input in unknownCases) {
            assertNoMatch(engine, input)
        }
        for (input in ambiguousCases) {
            assertAmbiguous(engine, input)
        }

        // Verify journey log stores pattern IDs only, never raw transcript text
        val entries = log.snapshot()
        assertEquals(totalCases, entries.size)
        assertFalse(entries.any { it.detail.contains("টর্চ জ্বালাও") })
        assertFalse(entries.any { it.detail.contains("facebook-ta kholo") })
        assertTrue(entries.all { it.detail.startsWith("pattern=") })
    }

    @Test
    fun `L0 matching completes well under 50 ms per transcript across full pattern table on JVM`() {
        val engine = L0RuleEngine()
        val fullPatternTable = L0RuleEngine.allPatternEntriesForTest()
        assertTrue("Expected full pattern table > 150 entries, got ${fullPatternTable.size}", fullPatternTable.size > 150)
        // Warm up once
        fullPatternTable.forEach { engine.evaluate(it) }

        for (pattern in fullPatternTable) {
            val startNs = System.nanoTime()
            engine.evaluate(pattern)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            assertTrue("Evaluation of '$pattern' took $elapsedMs ms (> 50 ms)", elapsedMs < 50.0)
        }
    }

    @Test
    fun `L0BusAdapter echoes turnId attaches UUID and L0 source and ignores cancelled turns`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val bus = JarvisEventBus(backgroundScope, dispatcher, { 100L })
        var idSeq = 0
        val adapter = L0BusAdapter(
            engine = L0RuleEngine(),
            eventBus = bus,
            idGenerator = { "uuid-${++idSeq}" },
        )
        val sub = adapter.attachToBus()
        val published = mutableListOf<BusEnvelope>()
        bus.subscribe { published += it }

        // 1. Proposal
        bus.publish(JarvisEvent.TranscriptReady("টর্চ জ্বালাও"), "turn-1")
        runCurrent()
        val propEnv = published.single { it.event is JarvisEvent.ToolProposed }
        val proposed = propEnv.event as JarvisEvent.ToolProposed
        assertEquals("turn-1", propEnv.turnId)
        assertEquals("uuid-1", proposed.proposal.id)
        assertEquals("torch_on", proposed.proposal.tool)
        assertEquals(ProposalSource.L0, proposed.proposal.source)
        assertEquals(FenceLevel.SAFE, proposed.fence)

        // 2. StopCommand -> StopTriggered
        bus.publish(JarvisEvent.TranscriptReady("থামো"), "turn-2")
        runCurrent()
        assertTrue(published.any { it.turnId == "turn-2" && it.event == JarvisEvent.StopTriggered })

        // 3. NoMatch -> ClarificationRequested(NO_MATCH)
        bus.publish(JarvisEvent.TranscriptReady("ফেসবুক খুলো না"), "turn-3")
        runCurrent()
        assertTrue(
            published.any {
                it.turnId == "turn-3" &&
                    it.event is JarvisEvent.ClarificationRequested &&
                    it.event.kind == ClarificationKind.NO_MATCH
            },
        )

        // 4. Ambiguous -> ClarificationRequested(AMBIGUOUS)
        bus.publish(JarvisEvent.TranscriptReady("অ্যাপটা খোলো"), "turn-4")
        runCurrent()
        assertTrue(
            published.any {
                it.turnId == "turn-4" &&
                    it.event is JarvisEvent.ClarificationRequested &&
                    it.event.kind == ClarificationKind.AMBIGUOUS
            },
        )

        // 5. Transcript for already cancelled turn is ignored
        bus.publish(JarvisEvent.TurnCancelled(CancelReason.STOP), "turn-5")
        runCurrent()
        val beforeCount = published.size
        bus.publish(JarvisEvent.TranscriptReady("কয়টা বাজে"), "turn-5")
        runCurrent()
        assertEquals(beforeCount + 1, published.size) // Only TranscriptReady itself, no ToolProposed

        sub.close()
    }
}
