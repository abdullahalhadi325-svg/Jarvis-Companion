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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Single in-app EventBus implementation with monotonic sequence assignment,
 * per-subscriber bounded queues, slow-subscriber isolation, critical-event preservation,
 * and automatic queue discard for cancelled turns.
 */
class AppEventBus(
    private val scope: CoroutineScope,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val monotonicClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val subscriberQueueCapacity: Int = DEFAULT_SUBSCRIBER_QUEUE_CAPACITY,
    private val journeyLogSink: JourneyLogSink? = null,
) : EventBus {

    init {
        require(subscriberQueueCapacity > 0) { "subscriberQueueCapacity must be positive" }
    }

    private class SubscriberState(
        val dispatcher: CoroutineDispatcher,
        val handler: (BusEnvelope) -> Unit,
    ) {
        val lock = Any()
        val queue = ArrayDeque<BusEnvelope>()
        var draining = false
        var closed = false
    }

    private val publishLock = Any()
    private val subscribers = LinkedHashSet<SubscriberState>()
    private val heldLockedTurnIds = LinkedHashSet<String>()
    private var nextSequence = 0L

    private val _droppedEventCount = MutableStateFlow(0L)
    val droppedEventCount: StateFlow<Long> = _droppedEventCount.asStateFlow()
    private val totalDropped = AtomicLong(0L)

    override fun publish(event: JarvisEvent, turnId: String?) {
        val envelope: BusEnvelope
        val activeSubscribers: List<SubscriberState>
        val cancelTurnToPrune: String?

        synchronized(publishLock) {
            nextSequence += 1L
            val nowMs = monotonicClockMs()
            envelope = BusEnvelope(
                event = event,
                sequence = nextSequence,
                monotonicMs = nowMs,
                turnId = turnId,
            )
            if (event is JarvisEvent.ToolFinished &&
                event.receipt.outcome == ReceiptOutcome.HELD_LOCKED &&
                turnId != null
            ) {
                if (heldLockedTurnIds.size >= MAX_TRACKED_HELD_TURNS) {
                    val oldest = heldLockedTurnIds.firstOrNull()
                    if (oldest != null) heldLockedTurnIds.remove(oldest)
                }
                heldLockedTurnIds.add(turnId)
            }
            cancelTurnToPrune = if (event is JarvisEvent.TurnCancelled && turnId != null) {
                turnId
            } else {
                null
            }
            activeSubscribers = subscribers.toList()
        }

        val isHeldLockedTurn = turnId != null && synchronized(publishLock) { turnId in heldLockedTurnIds }

        for (sub in activeSubscribers) {
            var shouldLaunchDrain = false
            var droppedNow = 0
            synchronized(sub.lock) {
                if (sub.closed) return@synchronized

                if (cancelTurnToPrune != null) {
                    pruneCancelledTurnLocked(sub.queue, cancelTurnToPrune, isHeldLockedTurn)
                }

                val incomingIsCritical = isCritical(envelope.event)
                if (sub.queue.size >= subscriberQueueCapacity) {
                    if (envelope.event is JarvisEvent.VoiceLevelChanged) {
                        // Drop VoiceLevelChanged first rather than evicting any other event.
                        val removedLevel = removeOldestMatchingLocked(sub.queue) {
                            it.event is JarvisEvent.VoiceLevelChanged
                        }
                        if (!removedLevel) {
                            droppedNow += 1
                            return@synchronized
                        }
                        droppedNow += 1
                    } else if (!incomingIsCritical) {
                        val freed = removeOldestMatchingLocked(sub.queue) {
                            it.event is JarvisEvent.VoiceLevelChanged
                        } || removeOldestMatchingLocked(sub.queue) {
                            !isCritical(it.event)
                        }
                        if (!freed) {
                            // Queue holds only critical events; never drop a critical event for a non-critical one.
                            droppedNow += 1
                            return@synchronized
                        }
                        droppedNow += 1
                    } else {
                        // Incoming critical event: drop non-critical if any exist; otherwise allow bounded critical headroom.
                        val freed = removeOldestMatchingLocked(sub.queue) {
                            it.event is JarvisEvent.VoiceLevelChanged
                        } || removeOldestMatchingLocked(sub.queue) {
                            !isCritical(it.event)
                        }
                        if (freed) {
                            droppedNow += 1
                        }
                    }
                }

                sub.queue.addLast(envelope)
                if (!sub.draining) {
                    sub.draining = true
                    shouldLaunchDrain = true
                }
            }

            if (droppedNow > 0) {
                recordDrops(droppedNow, envelope.monotonicMs, envelope.turnId)
            }
            if (shouldLaunchDrain) {
                launchDrain(sub)
            }
        }
    }

    override fun subscribe(handler: (BusEnvelope) -> Unit): AutoCloseable =
        subscribe(defaultDispatcher, handler)

    fun subscribe(
        subscriberDispatcher: CoroutineDispatcher,
        handler: (BusEnvelope) -> Unit,
    ): AutoCloseable {
        val sub = SubscriberState(subscriberDispatcher, handler)
        synchronized(publishLock) {
            subscribers.add(sub)
        }
        return AutoCloseable {
            synchronized(publishLock) {
                subscribers.remove(sub)
            }
            synchronized(sub.lock) {
                sub.closed = true
                sub.queue.clear()
                sub.draining = false
            }
        }
    }

    private fun launchDrain(sub: SubscriberState) {
        scope.launch(sub.dispatcher) {
            while (true) {
                val next = synchronized(sub.lock) {
                    if (sub.closed || sub.queue.isEmpty()) {
                        sub.draining = false
                        return@launch
                    }
                    sub.queue.removeFirst()
                }
                try {
                    sub.handler(next)
                } catch (_: Throwable) {
                    // Subscriber exceptions are isolated so the bus and other subscribers keep running.
                }
            }
        }
    }

    private fun pruneCancelledTurnLocked(
        queue: ArrayDeque<BusEnvelope>,
        cancelledTurnId: String,
        isHeldLockedTurn: Boolean,
    ) {
        val iterator = queue.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (item.turnId == cancelledTurnId) {
                val preserve = item.event is JarvisEvent.TurnCancelled ||
                    (isHeldLockedTurn && item.event is JarvisEvent.ToolFinished)
                if (!preserve) {
                    iterator.remove()
                }
            }
        }
    }

    private inline fun removeOldestMatchingLocked(
        queue: ArrayDeque<BusEnvelope>,
        predicate: (BusEnvelope) -> Boolean,
    ): Boolean {
        val iterator = queue.iterator()
        while (iterator.hasNext()) {
            if (predicate(iterator.next())) {
                iterator.remove()
                return true
            }
        }
        return false
    }

    private fun isCritical(event: JarvisEvent): Boolean = when (event) {
        JarvisEvent.StopTriggered,
        is JarvisEvent.TurnCancelled,
        is JarvisEvent.ConfirmationGranted,
        is JarvisEvent.ConfirmationDenied,
        is JarvisEvent.ToolFinished,
        -> true

        else -> false
    }

    private fun recordDrops(count: Int, monotonicMs: Long, turnId: String?) {
        val updated = totalDropped.addAndGet(count.toLong())
        _droppedEventCount.value = updated
        journeyLogSink?.record(
            JourneyEntry(
                monotonicMs = monotonicMs,
                turnId = turnId,
                kind = "BUS_DROP",
                detail = "dropped=$count;total=$updated",
            ),
        )
    }

    companion object {
        const val DEFAULT_SUBSCRIBER_QUEUE_CAPACITY = 64
        private const val MAX_TRACKED_HELD_TURNS = 64
    }
}
