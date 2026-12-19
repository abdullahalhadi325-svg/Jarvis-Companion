package com.hadi.jarvis.companion.router

import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.ClarificationKind
import com.hadi.jarvis.companion.core.EventBus
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.ToolProposal
import java.util.UUID

/**
 * Bus adapter connecting [EventBus] TranscriptReady events to [L0RuleEngine],
 * echoing envelope turnId and ignoring turns already recorded as cancelled.
 */
class L0BusAdapter(
    private val engine: L0RuleEngine,
    private val eventBus: EventBus,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val escalateNoMatch: ((turnId: String?, text: String) -> Unit)? = null,
) {
    private val lock = Any()
    private val cancelledTurnIds = LinkedHashSet<String>()

    fun attachToBus(): AutoCloseable = eventBus.subscribe(::onEnvelope)

    fun onEnvelope(envelope: BusEnvelope) {
        val turnId = envelope.turnId
        when (val event = envelope.event) {
            is JarvisEvent.TurnCancelled -> {
                if (turnId != null) {
                    synchronized(lock) {
                        rememberCancelledTurnLocked(turnId)
                    }
                }
            }

            is JarvisEvent.TranscriptReady -> {
                if (turnId != null) {
                    val alreadyCancelled = synchronized(lock) { turnId in cancelledTurnIds }
                    if (alreadyCancelled) {
                        return
                    }
                }

                when (val result = engine.evaluate(event.text, turnId = turnId)) {
                    is L0Result.Proposal -> {
                        val proposal = ToolProposal(
                            id = idGenerator(),
                            tool = result.tool,
                            params = result.params,
                            reason = result.reason,
                            source = ProposalSource.L0,
                            onlineProvider = null,
                            origin = com.hadi.jarvis.companion.core.ProposalOrigin.USER_INSTRUCTION,
                        )
                        eventBus.publish(
                            JarvisEvent.ToolProposed(proposal = proposal, fence = FenceLevel.SAFE),
                            turnId = turnId,
                        )
                    }

                    L0Result.StopCommand -> {
                        eventBus.publish(JarvisEvent.StopTriggered, turnId = turnId)
                    }

                    L0Result.NoMatch -> {
                        if (escalateNoMatch != null) {
                            escalateNoMatch.invoke(turnId, event.text)
                        } else {
                            eventBus.publish(
                                JarvisEvent.ClarificationRequested(
                                    textBn = NO_MATCH_CAPTION_BN,
                                    kind = ClarificationKind.NO_MATCH,
                                ),
                                turnId = turnId,
                            )
                        }
                    }

                    is L0Result.Ambiguous -> {
                        eventBus.publish(
                            JarvisEvent.ClarificationRequested(
                                textBn = result.hintBn,
                                kind = ClarificationKind.AMBIGUOUS,
                            ),
                            turnId = turnId,
                        )
                    }

                    is L0Result.DirectReply -> {
                        eventBus.publish(
                            JarvisEvent.DirectReplyReady(
                                textBn = result.textBn,
                                source = ProposalSource.L0,
                            ),
                            turnId = turnId,
                        )
                    }
                }
            }

            else -> Unit
        }
    }

    private fun rememberCancelledTurnLocked(turnId: String) {
        if (cancelledTurnIds.size >= MAX_CANCELLED_TURNS) {
            val eldest = cancelledTurnIds.firstOrNull()
            if (eldest != null) {
                cancelledTurnIds.remove(eldest)
            }
        }
        cancelledTurnIds.add(turnId)
    }

    companion object {
        private const val MAX_CANCELLED_TURNS = 256
        const val NO_MATCH_CAPTION_BN = "দুঃখিত, এই কথাটা এখনো বুঝতে পারিনি।"
    }
}
