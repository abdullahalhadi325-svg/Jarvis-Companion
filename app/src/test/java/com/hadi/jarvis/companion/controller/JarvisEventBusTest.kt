package com.hadi.jarvis.companion.controller

import com.hadi.jarvis.companion.core.ActionReceipt
import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.CancelReason
import com.hadi.jarvis.companion.core.ConfirmationMethod
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.ReceiptOutcome
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class JarvisEventBusTest {

    @Test
    fun `sequence is strictly increasing and subscribers receive envelopes in order`() = runTest {
        var now = 10L
        val dispatcher = StandardTestDispatcher(testScheduler)
        val bus = JarvisEventBus(
            scope = backgroundScope,
            dispatcher = dispatcher,
            monotonicClockMs = { now++ },
        )

        val received = mutableListOf<BusEnvelope>()
        bus.subscribe { received += it }

        bus.publish(JarvisEvent.TalkTriggered, "t1")
        bus.publish(JarvisEvent.PartialTranscript("hi"), "t1")
        bus.publish(JarvisEvent.StopTriggered, null)
        runCurrent()

        assertEquals(3, received.size)
        assertTrue(received[0].sequence < received[1].sequence)
        assertTrue(received[1].sequence < received[2].sequence)
        assertEquals(listOf(10L, 11L, 12L), received.map { it.monotonicMs })
    }

    @Test
    fun `slow subscriber overflows drop voice level first then oldest non-critical and preserve critical events`() = runTest {
        val journey = InMemoryJourneyLog()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val bus = JarvisEventBus(
            scope = backgroundScope,
            dispatcher = dispatcher,
            monotonicClockMs = { 100L },
            journeyLog = journey,
            subscriberQueueCapacity = 4,
        )

        val received = mutableListOf<BusEnvelope>()
        bus.subscribe { received += it }

        // Publish 6 events before running dispatcher so bounded queue overflows
        bus.publish(JarvisEvent.VoiceLevelChanged(0.2f), "t1")
        bus.publish(JarvisEvent.StopTriggered, "t1")
        bus.publish(JarvisEvent.PartialTranscript("p1"), "t1")
        bus.publish(JarvisEvent.ConfirmationGranted("prop", ConfirmationMethod.TAP), "t1")
        bus.publish(JarvisEvent.PartialTranscript("p2"), "t1")
        bus.publish(JarvisEvent.PartialTranscript("p3"), "t1")
        runCurrent()

        assertEquals(4, received.size)
        assertTrue(received.any { it.event == JarvisEvent.StopTriggered })
        assertTrue(received.any { it.event is JarvisEvent.ConfirmationGranted })
        assertFalse(received.any { it.event is JarvisEvent.VoiceLevelChanged })
        assertEquals(2L, bus.droppedCount())
        assertTrue(journey.snapshot().any { it.kind == "BUS_DROP" && it.detail.contains("total=2") })
    }

    @Test
    fun `slow subscriber on multi-threaded dispatcher does not block fast subscriber`() = runTest {
        val bus = JarvisEventBus(
            scope = backgroundScope,
            dispatcher = Dispatchers.Default,
            monotonicClockMs = { 50L },
            subscriberQueueCapacity = 32,
        )
        val blockSlow = CountDownLatch(1)
        val slowStarted = CountDownLatch(1)
        val fastDone = CountDownLatch(5)
        val fastReceived = mutableListOf<BusEnvelope>()

        bus.subscribe {
            slowStarted.countDown()
            blockSlow.await(2, TimeUnit.SECONDS)
        }
        bus.subscribe { env ->
            synchronized(fastReceived) {
                fastReceived += env
            }
            fastDone.countDown()
        }

        repeat(5) { idx ->
            bus.publish(JarvisEvent.CaptionChanged("c$idx"), "t1")
        }

        assertTrue(slowStarted.await(2, TimeUnit.SECONDS))
        assertTrue(fastDone.await(2, TimeUnit.SECONDS))
        blockSlow.countDown()

        assertEquals(5, fastReceived.size)
    }

    @Test
    fun `TurnCancelled discards queued envelopes for that turn except TurnCancelled and held-locked receipt`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val bus = JarvisEventBus(
            scope = backgroundScope,
            dispatcher = dispatcher,
            monotonicClockMs = { 100L },
        )
        val received = mutableListOf<BusEnvelope>()
        bus.subscribe { received += it }

        bus.publish(JarvisEvent.TranscriptReady("torch on"), "t1")
        bus.publish(JarvisEvent.PartialTranscript("other"), "t2")
        bus.publish(
            JarvisEvent.ToolFinished(
                ActionReceipt(
                    proposalId = "p-held",
                    tool = "torch_on",
                    redactedParams = emptyMap(),
                    fence = FenceLevel.SAFE,
                    source = ProposalSource.L0,
                    onlineProvider = null,
                    startedAtMonoMs = 1L,
                    endedAtMonoMs = 2L,
                    outcome = ReceiptOutcome.HELD_LOCKED,
                    proofBn = "held",
                    failureReasonBn = null,
                ),
            ),
            "t1",
        )
        bus.publish(JarvisEvent.TurnCancelled(CancelReason.STOP), "t1")
        runCurrent()

        assertFalse(received.any { it.turnId == "t1" && it.event is JarvisEvent.TranscriptReady })
        assertTrue(received.any { it.turnId == "t2" && it.event is JarvisEvent.PartialTranscript })
        assertTrue(received.any { it.turnId == "t1" && it.event is JarvisEvent.ToolFinished })
        assertTrue(received.any { it.turnId == "t1" && it.event == JarvisEvent.TurnCancelled(CancelReason.STOP) })
    }

    @Test
    fun `unsubscribe close during flow prevents further deliveries safely`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val bus = JarvisEventBus(
            scope = backgroundScope,
            dispatcher = dispatcher,
            monotonicClockMs = { 100L },
        )
        val received = mutableListOf<BusEnvelope>()
        lateinit var handle: AutoCloseable
        handle = bus.subscribe { env ->
            received += env
            handle.close()
        }

        bus.publish(JarvisEvent.TalkTriggered, "t1")
        bus.publish(JarvisEvent.StopTriggered, "t1")
        runCurrent()

        assertEquals(1, received.size)
    }

    @Test
    fun `InMemoryJourneyLog caps at 500 entries`() {
        val log = InMemoryJourneyLog(capacity = 500)
        repeat(550) { idx ->
            log.record(
                com.hadi.jarvis.companion.core.JourneyEntry(
                    monotonicMs = idx.toLong(),
                    turnId = null,
                    kind = "E_$idx",
                    detail = "count=$idx",
                ),
            )
        }
        val snap = log.snapshot()
        assertEquals(500, snap.size)
        assertEquals("E_50", snap.first().kind)
        assertEquals("E_549", snap.last().kind)
    }

    @Test
    fun `concurrent publishers deliver envelopes to every subscriber in strict sequence order`() = runTest {
        val bus = JarvisEventBus(
            scope = backgroundScope,
            dispatcher = Dispatchers.Default,
            monotonicClockMs = { System.nanoTime() / 1_000_000L },
            subscriberQueueCapacity = 512,
        )
        val totalExpected = 4 * 50
        val sub1Done = CountDownLatch(totalExpected)
        val sub2Done = CountDownLatch(totalExpected)
        val sub1Received = mutableListOf<BusEnvelope>()
        val sub2Received = mutableListOf<BusEnvelope>()

        bus.subscribe { env ->
            synchronized(sub1Received) { sub1Received += env }
            sub1Done.countDown()
        }
        bus.subscribe { env ->
            synchronized(sub2Received) { sub2Received += env }
            sub2Done.countDown()
        }

        val startGate = CountDownLatch(1)
        val threads = (0 until 4).map { tIdx ->
            Thread {
                startGate.await()
                repeat(50) { i ->
                    bus.publish(JarvisEvent.PartialTranscript("t$tIdx-$i"), "turn-$tIdx")
                }
            }.apply { start() }
        }
        startGate.countDown()
        threads.forEach { it.join(3_000L) }

        assertTrue(sub1Done.await(3, TimeUnit.SECONDS))
        assertTrue(sub2Done.await(3, TimeUnit.SECONDS))

        assertEquals(totalExpected, sub1Received.size)
        assertEquals(totalExpected, sub2Received.size)
        for (i in 0 until totalExpected - 1) {
            assertTrue(
                "sub1 out of order at $i: ${sub1Received[i].sequence} -> ${sub1Received[i + 1].sequence}",
                sub1Received[i].sequence < sub1Received[i + 1].sequence,
            )
            assertTrue(
                "sub2 out of order at $i: ${sub2Received[i].sequence} -> ${sub2Received[i + 1].sequence}",
                sub2Received[i].sequence < sub2Received[i + 1].sequence,
            )
        }
    }

    @Test
    fun `cancelled-turn purge drops count toward droppedCount and journey log`() = runTest {
        val journey = InMemoryJourneyLog()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val bus = JarvisEventBus(
            scope = backgroundScope,
            dispatcher = dispatcher,
            monotonicClockMs = { 100L },
            journeyLog = journey,
        )
        val received = mutableListOf<BusEnvelope>()
        bus.subscribe { received += it }

        bus.publish(JarvisEvent.PartialTranscript("a"), "t-purge")
        bus.publish(JarvisEvent.PartialTranscript("b"), "t-purge")
        bus.publish(JarvisEvent.TranscriptReady("torch on"), "t-purge")
        bus.publish(JarvisEvent.PartialTranscript("keep"), "t-keep")
        bus.publish(JarvisEvent.TurnCancelled(CancelReason.STOP), "t-purge")
        runCurrent()

        assertEquals(2, received.size)
        assertEquals(3L, bus.droppedCount())
        assertEquals(3L, bus.droppedCountFlow.value)
        assertTrue(journey.snapshot().any { it.kind == "BUS_DROP" && it.detail.contains("dropped=3 total=3") })
    }
}
