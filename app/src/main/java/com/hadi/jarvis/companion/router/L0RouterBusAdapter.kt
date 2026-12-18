package com.hadi.jarvis.companion.router

import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.ClarificationKind
import com.hadi.jarvis.companion.core.EventBus
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.JourneyEntry
import com.hadi.jarvis.companion.core.JourneyLogSink
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.ToolProposal
import java.util.UUID

/**
 * Bus adapter for [L0RuleEngine]. Subscribes to [JarvisEvent.TranscriptReady],
 * ignores turns already cancelled via [JarvisEvent.TurnCancelled], and publishes
 * L0 proposals, clarifications, or stop commands echoing the envelope turnId.
 */
class L0RouterBusAdapter(
    private val engine: L0RuleEngine,
    private val bus: EventBus,
    private val journeyLogSink: JourneyLogSink? = null,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val monotonicClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {

    private val lock = Any()
    private val cancelledTurnIds = LinkedHashSet<String>()
    private var busSubscription: AutoCloseable? = null

    fun attachToBus(): AutoCloseable {
        busSubscription?.close()
        val handle = bus.subscribe { envelope ->
            onEnvelope(envelope)
        }
        busSubscription = handle
        return handle
    }

    fun detachFromBus() {
        busSubscription?.close()
        busSubscription = null
    }

    fun onEnvelope(envelope: BusEnvelope) {
        val turnId = envelope.turnId
        when (val event = envelope.event) {
            is JarvisEvent.TurnCancelled -> {
                if (turnId != null) {
                    synchronized(lock) {
                        if (cancelledTurnIds.size >= MAX_CANCELLED_TURNS) {
                            val oldest = cancelledTurnIds.firstOrNull()
                            if (oldest != null) cancelledTurnIds.remove(oldest)
                        }
                        cancelledTurnIds.add(turnId)
                    }
                }
            }

            is JarvisEvent.TranscriptReady -> {
                val isCancelled = turnId != null && synchronized(lock) { turnId in cancelledTurnIds }
                if (isCancelled) {
                    journeyLogSink?.record(
                        JourneyEntry(
                            monotonicMs = monotonicClockMs(),
                            turnId = turnId,
                            kind = "L0_SKIPPED_CANCELLED",
                            detail = "event=TranscriptReady",
                        ),
                    )
                    return
                }

                when (val res = engine.evaluate(event.text)) {
                    is L0Result.Proposal -> {
                        val proposal = ToolProposal(
                            id = idGenerator(),
                            tool = res.tool,
                            params = res.params,
                            reason = res.reason,
                            source = ProposalSource.L0,
                        )
                        bus.publish(
                            event = JarvisEvent.ToolProposed(
                                proposal = proposal,
                                fence = FenceLevel.SAFE,
                            ),
                            turnId = turnId,
                        )
                    }

                    L0Result.StopCommand -> {
                        bus.publish(
                            event = JarvisEvent.StopTriggered,
                            turnId = turnId,
                        )
                    }

                    L0Result.NoMatch -> {
                        bus.publish(
                            event = JarvisEvent.ClarificationRequested(
                                textBn = NO_MATCH_CAPTION_BN,
                                kind = ClarificationKind.NO_MATCH,
                            ),
                            turnId = turnId,
                        )
                    }

                    is L0Result.Ambiguous -> {
                        bus.publish(
                            event = JarvisEvent.ClarificationRequested(
                                textBn = res.hintBn,
                                kind = ClarificationKind.AMBIGUOUS,
                            ),
                            turnId = turnId,
                        )
                    }
                }
            }

            else -> Unit
        }
    }

    companion object {
        const val NO_MATCH_CAPTION_BN = "দুঃখিত, এই কথাটি এখনও বুঝতে পারিনি।"
        private const val MAX_CANCELLED_TURNS = 256
    }
}
