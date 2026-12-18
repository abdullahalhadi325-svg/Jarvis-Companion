package com.hadi.jarvis.companion.controller

import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.EventBus
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.JourneyEntry
import com.hadi.jarvis.companion.core.JourneyLogSink
import com.hadi.jarvis.companion.core.ReceiptOutcome
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Single non-blocking in-process EventBus with strictly increasing sequence numbers,
 * per-subscriber bounded queues, slow-subscriber isolation, critical-event preservation,
 * and cancelled-turn queue discarding.
 */
class JarvisEventBus(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val monotonicClockMs: () -> Long,
    private val journeyLog: JourneyLogSink? = null,
    private val subscriberQueueCapacity: Int = DEFAULT_SUBSCRIBER_QUEUE_CAPACITY,
) : EventBus {

    init {
        require(subscriberQueueCapacity > 0) { "subscriberQueueCapacity must be positive" }
    }

    private class Subscriber(
        val handler: (BusEnvelope) -> Unit,
    ) {
        val lock = Any()
        val queue = ArrayDeque<BusEnvelope>()
        var active: Boolean = true
        var draining: Boolean = false
        var droppedCount: Long = 0L
    }

    private val sequenceGen = AtomicLong(0L)
    private val totalDrops = AtomicLong(0L)
    private val _droppedCountFlow = MutableStateFlow(0L)
    val droppedCountFlow: StateFlow<Long> = _droppedCountFlow.asStateFlow()

    private val publishLock = Any()
    private val subscribers = LinkedHashSet<Subscriber>()
    private val heldLockedTurnIds = LinkedHashSet<String>()

    fun droppedCount(): Long = totalDrops.get()

    override fun publish(event: JarvisEvent, turnId: String?) {
        val envelope: BusEnvelope
        val toSchedule = mutableListOf<Subscriber>()
        var newlyDropped = 0L

        // Assign sequence number AND enqueue to every subscriber under the same publishLock
        // so per-subscriber queues always preserve strict sequence order under concurrent publishers.
        synchronized(publishLock) {
            val seq = sequenceGen.incrementAndGet()
            val nowMs = monotonicClockMs()
            envelope = BusEnvelope(
                event = event,
                sequence = seq,
                monotonicMs = nowMs,
                turnId = turnId,
            )
            if (event is JarvisEvent.ToolFinished &&
                event.receipt.outcome == ReceiptOutcome.HELD_LOCKED &&
                turnId != null
            ) {
                rememberHeldLockedTurnLocked(turnId)
            }
            val heldTurnSnapshot = if (event is JarvisEvent.TurnCancelled && turnId != null) {
                heldLockedTurnIds.toSet()
            } else {
                emptySet()
            }
            for (sub in subscribers) {
                val (shouldSchedule, droppedForSub) = enqueueToSubscriber(sub, envelope, heldTurnSnapshot)
                if (droppedForSub > 0L) {
                    newlyDropped += droppedForSub
                }
                if (shouldSchedule) {
                    toSchedule += sub
                }
            }
        }

        for (sub in toSchedule) {
            scheduleDrain(sub)
        }

        if (newlyDropped > 0L) {
            val total = totalDrops.addAndGet(newlyDropped)
            _droppedCountFlow.value = total
            journeyLog?.record(
                JourneyEntry(
                    monotonicMs = envelope.monotonicMs,
                    turnId = null,
                    kind = "BUS_DROP",
                    detail = "dropped=$newlyDropped total=$total",
                ),
            )
        }
    }

    override fun subscribe(handler: (BusEnvelope) -> Unit): AutoCloseable {
        val sub = Subscriber(handler)
        synchronized(publishLock) {
            subscribers.add(sub)
        }
        return AutoCloseable {
            synchronized(publishLock) {
                subscribers.remove(sub)
            }
            synchronized(sub.lock) {
                sub.active = false
                sub.queue.clear()
            }
        }
    }

    private fun rememberHeldLockedTurnLocked(turnId: String) {
        if (heldLockedTurnIds.size >= MAX_HELD_LOCKED_TURNS) {
            val eldest = heldLockedTurnIds.firstOrNull()
            if (eldest != null) {
                heldLockedTurnIds.remove(eldest)
            }
        }
        heldLockedTurnIds.add(turnId)
    }

    private fun enqueueToSubscriber(
        sub: Subscriber,
        envelope: BusEnvelope,
        heldTurnIds: Set<String>,
    ): Pair<Boolean, Long> {
        synchronized(sub.lock) {
            if (!sub.active) {
                return false to 0L
            }

            var dropped = 0L
            if (envelope.event is JarvisEvent.TurnCancelled && envelope.turnId != null) {
                dropped += purgeCancelledTurnLocked(sub.queue, envelope.turnId, heldTurnIds)
            }

            if (sub.queue.size >= subscriberQueueCapacity) {
                val removed = dropOneNonCriticalLocked(sub.queue)
                if (removed) {
                    dropped += 1L
                    sub.queue.addLast(envelope)
                } else if (envelope.event.isCriticalEvent()) {
                    // Queue is full exclusively of critical events; keep bounded by evicting oldest.
                    sub.queue.removeFirst()
                    dropped += 1L
                    sub.queue.addLast(envelope)
                } else {
                    // Never drop critical events to make room for a non-critical incoming event.
                    dropped += 1L
                }
            } else {
                sub.queue.addLast(envelope)
            }

            if (dropped > 0L) {
                sub.droppedCount += dropped
            }

            val shouldSchedule = if (!sub.draining && sub.queue.isNotEmpty()) {
                sub.draining = true
                true
            } else {
                false
            }
            return shouldSchedule to dropped
        }
    }

    private fun purgeCancelledTurnLocked(
        queue: ArrayDeque<BusEnvelope>,
        cancelledTurnId: String,
        heldTurnIds: Set<String>,
    ): Long {
        var purged = 0L
        val iterator = queue.iterator()
        while (iterator.hasNext()) {
            val queued = iterator.next()
            if (queued.turnId != cancelledTurnId) continue
            if (queued.event is JarvisEvent.TurnCancelled) continue
            if (queued.event is JarvisEvent.ToolFinished &&
                (queued.event.receipt.outcome == ReceiptOutcome.HELD_LOCKED || cancelledTurnId in heldTurnIds)
            ) {
                continue
            }
            iterator.remove()
            purged += 1L
        }
        return purged
    }

    private fun dropOneNonCriticalLocked(queue: ArrayDeque<BusEnvelope>): Boolean {
        val voiceIter = queue.iterator()
        while (voiceIter.hasNext()) {
            if (voiceIter.next().event is JarvisEvent.VoiceLevelChanged) {
                voiceIter.remove()
                return true
            }
        }
        val nonCritIter = queue.iterator()
        while (nonCritIter.hasNext()) {
            if (!nonCritIter.next().event.isCriticalEvent()) {
                nonCritIter.remove()
                return true
            }
        }
        return false
    }

    private fun scheduleDrain(sub: Subscriber) {
        scope.launch(dispatcher) {
            while (true) {
                val next: BusEnvelope = synchronized(sub.lock) {
                    if (!sub.active || sub.queue.isEmpty()) {
                        sub.draining = false
                        return@launch
                    }
                    sub.queue.removeFirst()
                }
                val stillActive = synchronized(sub.lock) { sub.active }
                if (!stillActive) {
                    return@launch
                }
                try {
                    sub.handler(next)
                } catch (_: Throwable) {
                    // Subscriber failures must never disrupt the bus or other subscribers.
                }
            }
        }
    }

    private fun JarvisEvent.isCriticalEvent(): Boolean = when (this) {
        JarvisEvent.StopTriggered,
        is JarvisEvent.TurnCancelled,
        is JarvisEvent.ConfirmationGranted,
        is JarvisEvent.ConfirmationDenied,
        is JarvisEvent.ToolFinished,
        -> true
        else -> false
    }

    companion object {
        const val DEFAULT_SUBSCRIBER_QUEUE_CAPACITY = 64
        private const val MAX_HELD_LOCKED_TURNS = 128
    }
}
