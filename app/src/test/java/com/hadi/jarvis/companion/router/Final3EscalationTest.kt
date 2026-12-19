package com.hadi.jarvis.companion.router

import com.hadi.jarvis.companion.controller.InMemoryJourneyLog
import com.hadi.jarvis.companion.controller.JarvisEventBus
import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.JarvisEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Final3 regression: greetings answer instantly in Bangla, and an unknown
 * message escalates to the brain path instead of the old dead-end caption.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Final3EscalationTest {

    @Test
    fun hiGetsInstantBanglaGreeting() {
        val engine = L0RuleEngine()
        for (input in listOf("hi", "hello", "হাই", "হ্যালো", "আসসালামু আলাইকুম")) {
            val result = engine.evaluate(input)
            assertTrue("Expected DirectReply for '$input', got $result", result is L0Result.DirectReply)
            assertTrue((result as L0Result.DirectReply).textBn.isNotBlank())
        }
    }

    @Test
    fun unknownMessageEscalatesInsteadOfDeadEnd() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val bus = JarvisEventBus(
            scope = backgroundScope,
            dispatcher = dispatcher,
            monotonicClockMs = { 0L },
            journeyLog = InMemoryJourneyLog(),
        )
        val escalated = mutableListOf<Pair<String?, String>>()
        val published = mutableListOf<BusEnvelope>()
        bus.subscribe { published.add(it) }
        val adapter = L0BusAdapter(
            engine = L0RuleEngine(),
            eventBus = bus,
            escalateNoMatch = { turnId, text -> escalated.add(turnId to text) },
        )
        adapter.attachToBus()
        bus.publish(JarvisEvent.TranscriptReady(text = "মহাবিশ্বের বয়স কত?"), turnId = "t1")
        runCurrent()
        assertEquals(listOf("t1" to "মহাবিশ্বের বয়স কত?"), escalated)
        assertTrue(
            "No dead-end clarification may be published when escalation is wired",
            published.none { it.event is JarvisEvent.ClarificationRequested },
        )
    }
}
