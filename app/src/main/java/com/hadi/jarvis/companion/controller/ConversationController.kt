package com.hadi.jarvis.companion.controller

import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.CancelReason
import com.hadi.jarvis.companion.core.DenialReason
import com.hadi.jarvis.companion.core.EventBus
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.JourneyEntry
import com.hadi.jarvis.companion.core.JourneyLogSink
import com.hadi.jarvis.companion.core.ReceiptOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class JarvisState {
    data object Idle : JarvisState()
    data object Listening : JarvisState()
    data object Thinking : JarvisState()
    data object Working : JarvisState()
    data object Confirming : JarvisState()
    data object Speaking : JarvisState()
    data class Error(val message: String) : JarvisState()
}

class ConversationController(
    private val scope: CoroutineScope,
    private val eventBus: EventBus,
    private val journeyLog: JourneyLogSink,
    private val monotonicClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val listeningTimeoutMs: Long = DEFAULT_LISTENING_TIMEOUT_MS,
    private val stillThinkingDelayMs: Long = DEFAULT_STILL_THINKING_DELAY_MS,
    private val thinkingWatchdogMs: Long = DEFAULT_THINKING_WATCHDOG_MS,
    private val workingWatchdogMs: Long = DEFAULT_WORKING_WATCHDOG_MS,
    private val confirmingWatchdogMs: Long = DEFAULT_CONFIRMING_WATCHDOG_MS,
    private val speakingWatchdogMs: Long = DEFAULT_SPEAKING_WATCHDOG_MS,
    /** Production voice loop speaks replies: reply -> Speaking -> SpeechFinished -> Idle. */
    private val expectSpeechAfterReply: Boolean = false,
) {
    private val lock = Any()
    private val _state = MutableStateFlow<JarvisState>(JarvisState.Idle)
    val state: StateFlow<JarvisState> = _state.asStateFlow()

    private var activeTurnId: String? = null
    private var stillThinkingEmittedForTurn = false

    private val cancelledTurnIds = LinkedHashSet<String>()
    private val finishedTurnIds = LinkedHashSet<String>()
    private val heldLockedProposalIds = LinkedHashSet<String>()
    private val heldLockedTurnIds = LinkedHashSet<String>()

    private var listeningTimeoutJob: Job? = null
    private var stillThinkingJob: Job? = null
    private var stageWatchdogJob: Job? = null

    fun attachToBus(): AutoCloseable = eventBus.subscribe(::onEnvelope)

    fun onEnvelope(envelope: BusEnvelope) {
        val pendingPublications = mutableListOf<Pair<JarvisEvent, String?>>()
        val pendingJourney = mutableListOf<JourneyEntry>()

        synchronized(lock) {
            val event = envelope.event
            val turnId = envelope.turnId
            val nowMs = monotonicClockMs()

            when (event) {
                is JarvisEvent.CaptionChanged,
                is JarvisEvent.VoiceLevelChanged,
                JarvisEvent.StillThinking,
                is JarvisEvent.TurnCancelled,
                -> {
                    // Ambient or controller-emitted events are never illegal and trigger no transition.
                    return
                }

                JarvisEvent.StopTriggered,
                JarvisEvent.Reset,
                -> {
                    handleStopOrResetLocked(
                        nowMs = nowMs,
                        kind = event.eventName(),
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.FaultOccurred -> {
                    handleFaultLocked(
                        message = event.message,
                        nowMs = nowMs,
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                JarvisEvent.TalkTriggered -> {
                    handleTalkTriggeredLocked(
                        turnId = turnId,
                        nowMs = nowMs,
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.PartialTranscript -> {
                    handlePartialTranscriptLocked(
                        event = event,
                        turnId = turnId,
                        nowMs = nowMs,
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.TranscriptReady -> {
                    handleTranscriptReadyLocked(
                        turnId = turnId,
                        nowMs = nowMs,
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.TierSelected -> {
                    if (_state.value is JarvisState.Thinking &&
                        (turnId == null || (turnId == activeTurnId && turnId !in cancelledTurnIds))
                    ) {
                        pendingJourney += JourneyEntry(
                            monotonicMs = nowMs,
                            turnId = activeTurnId,
                            kind = "TIER_SELECTED",
                            detail = "state=${_state.value.stateName()} tier=${event.tier.name}",
                        )
                    } else {
                        recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_turn", pendingJourney)
                    }
                }

                is JarvisEvent.ToolProposed -> {
                    handleToolProposedLocked(
                        turnId = turnId,
                        nowMs = nowMs,
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.ClarificationRequested -> {
                    handleClarificationRequestedLocked(
                        event = event,
                        turnId = turnId,
                        nowMs = nowMs,
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.DirectReplyReady -> {
                    handleDirectReplyReadyLocked(
                        event = event,
                        turnId = turnId,
                        nowMs = nowMs,
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.ConfirmationRequested -> {
                    handleConfirmationRequestedLocked(
                        event = event,
                        turnId = turnId,
                        nowMs = nowMs,
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.ConfirmationGranted -> {
                    handleConfirmationGrantedLocked(
                        turnId = turnId,
                        nowMs = nowMs,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.ConfirmationDenied -> {
                    handleConfirmationDeniedLocked(
                        event = event,
                        turnId = turnId,
                        nowMs = nowMs,
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.ToolFinished -> {
                    handleToolFinishedLocked(
                        event = event,
                        turnId = turnId,
                        nowMs = nowMs,
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.SpeechStarted -> {
                    val current = _state.value
                    if ((current is JarvisState.Thinking || current is JarvisState.Working ||
                            current is JarvisState.Speaking) &&
                        turnId != null && turnId !in cancelledTurnIds && turnId == activeTurnId
                    ) {
                        cancelTimersLocked()
                        transitionStateLocked(JarvisState.Speaking, nowMs, turnId, "SPEECH_STARTED", pendingJourney)
                        startStageWatchdogLocked(
                            turnId = turnId,
                            delayMs = speakingWatchdogMs,
                            expectedStateCheck = { _state.value is JarvisState.Speaking },
                            timeoutReasonBn = CAPTION_SPEAKING_TIMEOUT_BN,
                            stageName = "Speaking",
                        )
                    } else {
                        recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_turn", pendingJourney)
                    }
                }

                JarvisEvent.SpeechFinished -> {
                    if (_state.value is JarvisState.Speaking &&
                        (turnId == null || (turnId == activeTurnId && !isTurnEndedLocked(turnId)))
                    ) {
                        val completedTurn = activeTurnId
                        cancelTimersLocked()
                        activeTurnId = null
                        stillThinkingEmittedForTurn = false
                        if (completedTurn != null) {
                            rememberFinishedTurnLocked(completedTurn)
                        }
                        transitionStateLocked(JarvisState.Idle, nowMs, completedTurn, "SPEECH_FINISHED", pendingJourney)
                    } else {
                        recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_turn", pendingJourney)
                    }
                }

                is JarvisEvent.AudioFailed -> {
                    handleAudioFailedLocked(
                        event = event,
                        turnId = turnId,
                        nowMs = nowMs,
                        publications = pendingPublications,
                        journey = pendingJourney,
                    )
                }

                is JarvisEvent.ToolCompleted -> {
                    recordRejectedLocked(event, turnId, nowMs, "deprecated_tool_completed", pendingJourney)
                }
            }
        }

        for (entry in pendingJourney) {
            journeyLog.record(entry)
        }
        for ((pubEvent, pubTurnId) in pendingPublications) {
            eventBus.publish(pubEvent, pubTurnId)
        }
    }

    private fun handleStopOrResetLocked(
        nowMs: Long,
        kind: String,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        cancelTimersLocked()
        val oldTurn = activeTurnId
        activeTurnId = null
        stillThinkingEmittedForTurn = false
        if (oldTurn != null) {
            rememberCancelledTurnLocked(oldTurn)
            publications += JarvisEvent.TurnCancelled(CancelReason.STOP) to oldTurn
        }
        transitionStateLocked(JarvisState.Idle, nowMs, oldTurn, kind, journey)
    }

    private fun handleFaultLocked(
        message: String,
        nowMs: Long,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        cancelTimersLocked()
        val oldTurn = activeTurnId
        activeTurnId = null
        stillThinkingEmittedForTurn = false
        if (oldTurn != null) {
            rememberCancelledTurnLocked(oldTurn)
            publications += JarvisEvent.TurnCancelled(CancelReason.STOP) to oldTurn
        }
        transitionStateLocked(JarvisState.Error(message), nowMs, oldTurn, "FAULT_OCCURRED", journey)
        publications += JarvisEvent.CaptionChanged(message) to oldTurn
    }

    private fun handleTalkTriggeredLocked(
        turnId: String?,
        nowMs: Long,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        if (turnId.isNullOrBlank() || isTurnEndedLocked(turnId)) {
            recordRejectedLocked(JarvisEvent.TalkTriggered, turnId, nowMs, "missing_or_ended_turn_id", journey)
            return
        }
        cancelTimersLocked()
        val oldTurn = activeTurnId
        if (oldTurn != null && oldTurn != turnId) {
            rememberCancelledTurnLocked(oldTurn)
            publications += JarvisEvent.TurnCancelled(CancelReason.REPLACED) to oldTurn
        }
        activeTurnId = turnId
        stillThinkingEmittedForTurn = false
        transitionStateLocked(JarvisState.Listening, nowMs, turnId, "TALK_TRIGGERED", journey)
        publications += JarvisEvent.CaptionChanged(CAPTION_LISTENING_BN) to turnId
        startListeningTimeoutLocked(turnId)
    }

    private fun handlePartialTranscriptLocked(
        event: JarvisEvent.PartialTranscript,
        turnId: String?,
        nowMs: Long,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        if (_state.value is JarvisState.Listening &&
            turnId != null && turnId !in cancelledTurnIds && turnId == activeTurnId
        ) {
            if (event.text.isNotBlank()) {
                publications += JarvisEvent.CaptionChanged(event.text) to turnId
            }
            journey += JourneyEntry(
                monotonicMs = nowMs,
                turnId = turnId,
                kind = "PARTIAL_TRANSCRIPT",
                detail = "state=Listening",
            )
        } else {
            recordRejectedLocked(event, turnId, nowMs, "partial_outside_listening_or_wrong_turn", journey)
        }
    }

    private fun handleTranscriptReadyLocked(
        turnId: String?,
        nowMs: Long,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        if (turnId.isNullOrBlank() || isTurnEndedLocked(turnId)) {
            recordRejectedLocked(
                JarvisEvent.TranscriptReady(""),
                turnId,
                nowMs,
                "missing_or_ended_turn_id",
                journey,
            )
            return
        }
        val current = _state.value
        if (turnId == activeTurnId &&
            (current is JarvisState.Thinking ||
                current is JarvisState.Working ||
                current is JarvisState.Confirming ||
                current is JarvisState.Speaking)
        ) {
            journey += JourneyEntry(
                monotonicMs = nowMs,
                turnId = turnId,
                kind = "DUPLICATE_TRANSCRIPT_IGNORED",
                detail = "state=${current.stateName()}",
            )
            return
        }

        cancelTimersLocked()
        val oldTurn = activeTurnId
        if (oldTurn != null && oldTurn != turnId) {
            rememberCancelledTurnLocked(oldTurn)
            publications += JarvisEvent.TurnCancelled(CancelReason.REPLACED) to oldTurn
        }
        activeTurnId = turnId
        stillThinkingEmittedForTurn = false
        transitionStateLocked(JarvisState.Thinking, nowMs, turnId, "TRANSCRIPT_READY", journey)
        startThinkingTimersLocked(turnId)
    }

    private fun handleToolProposedLocked(
        turnId: String?,
        nowMs: Long,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        val current = _state.value
        val canAcceptState = current is JarvisState.Idle ||
            current is JarvisState.Listening ||
            current is JarvisState.Thinking
        if (!canAcceptState || turnId.isNullOrBlank() || isTurnEndedLocked(turnId)) {
            recordRejectedLocked("ToolProposed", turnId, nowMs, "illegal_state_or_ended_turn", journey)
            return
        }
        adoptTurnIfNeededLocked(turnId, publications)
        cancelTimersLocked()
        transitionStateLocked(JarvisState.Working, nowMs, turnId, "TOOL_PROPOSED", journey)
        startStageWatchdogLocked(
            turnId = turnId,
            delayMs = workingWatchdogMs,
            expectedStateCheck = { _state.value is JarvisState.Working },
            timeoutReasonBn = CAPTION_WORKING_TIMEOUT_BN,
            stageName = "Working",
        )
    }

    private fun handleClarificationRequestedLocked(
        event: JarvisEvent.ClarificationRequested,
        turnId: String?,
        nowMs: Long,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        val current = _state.value
        val canAcceptState = current is JarvisState.Idle ||
            current is JarvisState.Listening ||
            current is JarvisState.Thinking
        if (!canAcceptState || turnId.isNullOrBlank()) {
            recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_ended_turn", journey)
            return
        }
        adoptTurnIfNeededLocked(turnId, publications)
        cancelTimersLocked()
        stillThinkingEmittedForTurn = false
        enterSpeakingOrIdleLocked(turnId, nowMs, "CLARIFICATION_${event.kind.name}", journey)
        publications += JarvisEvent.CaptionChanged(event.textBn) to turnId
    }

    private fun handleDirectReplyReadyLocked(
        event: JarvisEvent.DirectReplyReady,
        turnId: String?,
        nowMs: Long,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        val current = _state.value
        val canAcceptState = current is JarvisState.Idle ||
            current is JarvisState.Listening ||
            current is JarvisState.Thinking
        if (!canAcceptState || turnId.isNullOrBlank() || isTurnEndedLocked(turnId)) {
            recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_ended_turn", journey)
            return
        }
        adoptTurnIfNeededLocked(turnId, publications)
        cancelTimersLocked()
        stillThinkingEmittedForTurn = false
        enterSpeakingOrIdleLocked(turnId, nowMs, "DIRECT_REPLY_${event.source.name}", journey)
        publications += JarvisEvent.CaptionChanged(event.textBn) to turnId
    }


    /** Reply is about to be spoken (or caption-only SpeechFinished follows). */
    private fun enterSpeakingOrIdleLocked(
        turnId: String,
        nowMs: Long,
        kind: String,
        journey: MutableList<JourneyEntry>,
    ) {
        if (expectSpeechAfterReply) {
            activeTurnId = turnId
            transitionStateLocked(JarvisState.Speaking, nowMs, turnId, kind, journey)
            startStageWatchdogLocked(
                turnId = turnId,
                delayMs = speakingWatchdogMs,
                expectedStateCheck = { _state.value is JarvisState.Speaking },
                timeoutReasonBn = CAPTION_SPEAKING_TIMEOUT_BN,
                stageName = "Speaking",
            )
        } else {
            activeTurnId = null
            rememberFinishedTurnLocked(turnId)
            transitionStateLocked(JarvisState.Idle, nowMs, turnId, kind, journey)
        }
    }

    private fun handleConfirmationRequestedLocked(
        event: JarvisEvent.ConfirmationRequested,
        turnId: String?,
        nowMs: Long,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        val current = _state.value
        if (turnId.isNullOrBlank() || isTurnEndedLocked(turnId)) {
            recordRejectedLocked(event, turnId, nowMs, "missing_or_ended_turn_id", journey)
            return
        }
        val accepted = when {
            current is JarvisState.Working && turnId == activeTurnId -> true
            current is JarvisState.Idle || current is JarvisState.Listening || current is JarvisState.Thinking -> {
                adoptTurnIfNeededLocked(turnId, publications)
                true
            }
            else -> false
        }
        if (!accepted) {
            recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_turn", journey)
            return
        }
        cancelTimersLocked()
        transitionStateLocked(JarvisState.Confirming, nowMs, turnId, "CONFIRMATION_REQUESTED", journey)
        publications += JarvisEvent.CaptionChanged(event.summaryBn) to turnId
        startStageWatchdogLocked(
            turnId = turnId,
            delayMs = confirmingWatchdogMs,
            expectedStateCheck = { _state.value is JarvisState.Confirming },
            timeoutReasonBn = CAPTION_CONFIRMING_TIMEOUT_BN,
            stageName = "Confirming",
        )
    }

    private fun handleConfirmationGrantedLocked(
        turnId: String?,
        nowMs: Long,
        journey: MutableList<JourneyEntry>,
    ) {
        if (_state.value is JarvisState.Confirming &&
            turnId != null && turnId !in cancelledTurnIds && turnId == activeTurnId
        ) {
            cancelTimersLocked()
            transitionStateLocked(JarvisState.Working, nowMs, turnId, "CONFIRMATION_GRANTED", journey)
            startStageWatchdogLocked(
                turnId = turnId,
                delayMs = workingWatchdogMs,
                expectedStateCheck = { _state.value is JarvisState.Working },
                timeoutReasonBn = CAPTION_WORKING_TIMEOUT_BN,
                stageName = "Working",
            )
        } else {
            recordRejectedLocked("ConfirmationGranted", turnId, nowMs, "illegal_state_or_turn", journey)
        }
    }

    private fun handleConfirmationDeniedLocked(
        event: JarvisEvent.ConfirmationDenied,
        turnId: String?,
        nowMs: Long,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        if (_state.value is JarvisState.Confirming &&
            turnId != null && turnId !in cancelledTurnIds && turnId == activeTurnId
        ) {
            val caption = when (event.reason) {
                DenialReason.USER -> CAPTION_CONFIRM_DENIED_USER_BN
                DenialReason.TIMEOUT -> CAPTION_CONFIRM_DENIED_TIMEOUT_BN
            }
            publications += JarvisEvent.CaptionChanged(caption) to turnId
            journey += JourneyEntry(
                monotonicMs = nowMs,
                turnId = turnId,
                kind = "CONFIRMATION_DENIED_${event.reason.name}",
                detail = "state=Confirming",
            )
        } else {
            recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_turn", journey)
        }
    }

    private fun handleToolFinishedLocked(
        event: JarvisEvent.ToolFinished,
        turnId: String?,
        nowMs: Long,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        val receipt = event.receipt
        if (turnId != null && turnId in cancelledTurnIds) {
            recordRejectedLocked(event, turnId, nowMs, "cancelled_turn", journey)
            return
        }

        // Caption-only follow-up exception for commands previously held while locked.
        val isHeldLockedFollowUp = receipt.outcome != ReceiptOutcome.HELD_LOCKED &&
            (receipt.proposalId in heldLockedProposalIds ||
                (turnId != null && turnId in heldLockedTurnIds && turnId != activeTurnId))
        if (isHeldLockedFollowUp) {
            heldLockedProposalIds.remove(receipt.proposalId)
            if (turnId != null) {
                heldLockedTurnIds.remove(turnId)
            }
            val caption = receipt.proofBn ?: receipt.failureReasonBn ?: ""
            publications += JarvisEvent.CaptionChanged(caption) to turnId
            journey += JourneyEntry(
                monotonicMs = nowMs,
                turnId = turnId,
                kind = "HELD_LOCKED_FINAL_RECEIPT",
                detail = "state=${_state.value.stateName()} outcome=${receipt.outcome.name}",
            )
            return
        }

        val current = _state.value
        if (turnId.isNullOrBlank() || isTurnEndedLocked(turnId)) {
            recordRejectedLocked(event, turnId, nowMs, "missing_or_ended_turn_id", journey)
            return
        }
        val accepted = when {
            (current is JarvisState.Thinking || current is JarvisState.Working || current is JarvisState.Confirming) &&
                turnId == activeTurnId -> true
            current is JarvisState.Idle || current is JarvisState.Listening || current is JarvisState.Thinking -> {
                adoptTurnIfNeededLocked(turnId, publications)
                true
            }
            else -> false
        }
        if (!accepted) {
            recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_turn", journey)
            return
        }

        cancelTimersLocked()
        stillThinkingEmittedForTurn = false

        when (receipt.outcome) {
            ReceiptOutcome.VERIFIED,
            ReceiptOutcome.UNVERIFIED,
            -> {
                enterSpeakingOrIdleLocked(turnId, nowMs, "TOOL_FINISHED_${receipt.outcome.name}", journey)
                publications += JarvisEvent.CaptionChanged(receipt.proofBn ?: "") to turnId
            }

            ReceiptOutcome.HELD_LOCKED -> {
                activeTurnId = null
                rememberFinishedTurnLocked(turnId)
                rememberHeldLockedLocked(receipt.proposalId, turnId)
                transitionStateLocked(
                    JarvisState.Idle,
                    nowMs,
                    turnId,
                    "TOOL_FINISHED_HELD_LOCKED",
                    journey,
                )
                publications += JarvisEvent.CaptionChanged(receipt.proofBn ?: "") to turnId
            }

            ReceiptOutcome.FAILED,
            ReceiptOutcome.REFUSED,
            -> {
                activeTurnId = null
                rememberFinishedTurnLocked(turnId)
                val reason = receipt.failureReasonBn ?: CAPTION_TOOL_FAILED_FALLBACK_BN
                transitionStateLocked(
                    JarvisState.Error(reason),
                    nowMs,
                    turnId,
                    "TOOL_FINISHED_${receipt.outcome.name}",
                    journey,
                )
                publications += JarvisEvent.CaptionChanged(reason) to turnId
            }

            ReceiptOutcome.STOPPED,
            ReceiptOutcome.EXPIRED,
            -> {
                val reason = receipt.failureReasonBn ?: ""
                enterSpeakingOrIdleLocked(turnId, nowMs, "TOOL_FINISHED_${receipt.outcome.name}", journey)
                publications += JarvisEvent.CaptionChanged(reason) to turnId
            }
        }
    }

    private fun handleAudioFailedLocked(
        event: JarvisEvent.AudioFailed,
        turnId: String?,
        nowMs: Long,
        publications: MutableList<Pair<JarvisEvent, String?>>,
        journey: MutableList<JourneyEntry>,
    ) {
        if (turnId != null && turnId in cancelledTurnIds) {
            recordRejectedLocked(event, turnId, nowMs, "cancelled_turn", journey)
            return
        }
        val current = _state.value
        if (current is JarvisState.Listening && (turnId == null || turnId == activeTurnId)) {
            val failedTurn = activeTurnId
            cancelTimersLocked()
            activeTurnId = null
            stillThinkingEmittedForTurn = false
            if (failedTurn != null) {
                rememberCancelledTurnLocked(failedTurn)
            }
            transitionStateLocked(
                JarvisState.Error(event.reasonBn),
                nowMs,
                failedTurn ?: turnId,
                "AUDIO_FAILED",
                journey,
            )
            publications += JarvisEvent.CaptionChanged(event.reasonBn) to (failedTurn ?: turnId)
        } else if (activeTurnId == null) {
            publications += JarvisEvent.CaptionChanged(event.reasonBn) to turnId
            journey += JourneyEntry(
                monotonicMs = nowMs,
                turnId = turnId,
                kind = "AUDIO_FAILED_CAPTION_ONLY",
                detail = "state=${current.stateName()}",
            )
        } else {
            recordRejectedLocked(event, turnId, nowMs, "audio_failed_wrong_state_or_turn", journey)
        }
    }

    private fun adoptTurnIfNeededLocked(
        turnId: String,
        publications: MutableList<Pair<JarvisEvent, String?>>,
    ) {
        val oldTurn = activeTurnId
        if (oldTurn != null && oldTurn != turnId) {
            rememberCancelledTurnLocked(oldTurn)
            publications += JarvisEvent.TurnCancelled(CancelReason.REPLACED) to oldTurn
        }
        activeTurnId = turnId
        stillThinkingEmittedForTurn = false
    }

    private fun startListeningTimeoutLocked(turnId: String) {
        listeningTimeoutJob = scope.launch {
            delay(listeningTimeoutMs)
            onListeningTimeout(turnId)
        }
    }

    private fun onListeningTimeout(turnId: String) {
        val publications = mutableListOf<Pair<JarvisEvent, String?>>()
        var entry: JourneyEntry? = null
        synchronized(lock) {
            if (activeTurnId != turnId || _state.value !is JarvisState.Listening) {
                return
            }
            val nowMs = monotonicClockMs()
            cancelTimersLocked()
            activeTurnId = null
            stillThinkingEmittedForTurn = false
            rememberCancelledTurnLocked(turnId)
            val prev = _state.value
            _state.value = JarvisState.Idle
            entry = JourneyEntry(
                monotonicMs = nowMs,
                turnId = turnId,
                kind = "LISTENING_TIMEOUT",
                detail = "from=${prev.stateName()} to=Idle",
            )
            publications += JarvisEvent.TurnCancelled(CancelReason.TIMEOUT) to turnId
            publications += JarvisEvent.CaptionChanged(CAPTION_LISTENING_TIMEOUT_BN) to turnId
        }
        entry?.let(journeyLog::record)
        for ((pubEvent, pubTurnId) in publications) {
            eventBus.publish(pubEvent, pubTurnId)
        }
    }

    private fun startThinkingTimersLocked(turnId: String) {
        stillThinkingJob = scope.launch {
            delay(stillThinkingDelayMs)
            onStillThinkingTimer(turnId)
        }
        startStageWatchdogLocked(
            turnId = turnId,
            delayMs = thinkingWatchdogMs,
            expectedStateCheck = { _state.value is JarvisState.Thinking },
            timeoutReasonBn = CAPTION_THINKING_TIMEOUT_BN,
            stageName = "Thinking",
        )
    }

    private fun onStillThinkingTimer(turnId: String) {
        val publications = mutableListOf<Pair<JarvisEvent, String?>>()
        var entry: JourneyEntry? = null
        synchronized(lock) {
            if (activeTurnId != turnId ||
                _state.value !is JarvisState.Thinking ||
                stillThinkingEmittedForTurn
            ) {
                return
            }
            stillThinkingEmittedForTurn = true
            val nowMs = monotonicClockMs()
            entry = JourneyEntry(
                monotonicMs = nowMs,
                turnId = turnId,
                kind = "STILL_THINKING",
                detail = "state=Thinking",
            )
            publications += JarvisEvent.StillThinking to turnId
            publications += JarvisEvent.CaptionChanged(CAPTION_STILL_THINKING_BN) to turnId
        }
        entry?.let(journeyLog::record)
        for ((pubEvent, pubTurnId) in publications) {
            eventBus.publish(pubEvent, pubTurnId)
        }
    }

    private fun startStageWatchdogLocked(
        turnId: String,
        delayMs: Long,
        expectedStateCheck: () -> Boolean,
        timeoutReasonBn: String,
        stageName: String,
    ) {
        stageWatchdogJob = scope.launch {
            delay(delayMs)
            onWatchdogExpired(turnId, expectedStateCheck, timeoutReasonBn, stageName)
        }
    }

    private fun onWatchdogExpired(
        turnId: String,
        expectedStateCheck: () -> Boolean,
        timeoutReasonBn: String,
        stageName: String,
    ) {
        val publications = mutableListOf<Pair<JarvisEvent, String?>>()
        var entry: JourneyEntry? = null
        synchronized(lock) {
            if (activeTurnId != turnId || !expectedStateCheck()) {
                return
            }
            val nowMs = monotonicClockMs()
            cancelTimersLocked()
            activeTurnId = null
            stillThinkingEmittedForTurn = false
            rememberCancelledTurnLocked(turnId)
            val prev = _state.value
            _state.value = JarvisState.Error(timeoutReasonBn)
            entry = JourneyEntry(
                monotonicMs = nowMs,
                turnId = turnId,
                kind = "WATCHDOG_TIMEOUT_${stageName.uppercase()}",
                detail = "from=${prev.stateName()} to=Error",
            )
            publications += JarvisEvent.TurnCancelled(CancelReason.TIMEOUT) to turnId
            publications += JarvisEvent.CaptionChanged(timeoutReasonBn) to turnId
        }
        entry?.let(journeyLog::record)
        for ((pubEvent, pubTurnId) in publications) {
            eventBus.publish(pubEvent, pubTurnId)
        }
    }

    private fun cancelTimersLocked() {
        listeningTimeoutJob?.cancel()
        listeningTimeoutJob = null
        stillThinkingJob?.cancel()
        stillThinkingJob = null
        stageWatchdogJob?.cancel()
        stageWatchdogJob = null
    }

    private fun transitionStateLocked(
        newState: JarvisState,
        nowMs: Long,
        turnId: String?,
        kind: String,
        journey: MutableList<JourneyEntry>,
    ) {
        val prev = _state.value
        _state.value = newState
        journey += JourneyEntry(
            monotonicMs = nowMs,
            turnId = turnId,
            kind = kind,
            detail = "from=${prev.stateName()} to=${newState.stateName()}",
        )
    }

    private fun recordRejectedLocked(
        event: JarvisEvent,
        turnId: String?,
        nowMs: Long,
        reason: String,
        journey: MutableList<JourneyEntry>,
    ) {
        recordRejectedLocked(event.eventName(), turnId, nowMs, reason, journey)
    }

    private fun recordRejectedLocked(
        eventName: String,
        turnId: String?,
        nowMs: Long,
        reason: String,
        journey: MutableList<JourneyEntry>,
    ) {
        journey += JourneyEntry(
            monotonicMs = nowMs,
            turnId = turnId,
            kind = "REJECTED_$eventName",
            detail = "state=${_state.value.stateName()} reason=$reason",
        )
    }

    private fun isTurnEndedLocked(turnId: String): Boolean =
        turnId in cancelledTurnIds || turnId in finishedTurnIds

    private fun rememberCancelledTurnLocked(turnId: String) {
        if (cancelledTurnIds.size >= MAX_CANCELLED_TURNS) {
            val eldest = cancelledTurnIds.firstOrNull()
            if (eldest != null) {
                cancelledTurnIds.remove(eldest)
            }
        }
        cancelledTurnIds.add(turnId)
    }

    private fun rememberFinishedTurnLocked(turnId: String) {
        if (finishedTurnIds.size >= MAX_CANCELLED_TURNS) {
            val eldest = finishedTurnIds.firstOrNull()
            if (eldest != null) {
                finishedTurnIds.remove(eldest)
            }
        }
        finishedTurnIds.add(turnId)
    }

    private fun rememberHeldLockedLocked(proposalId: String, turnId: String) {
        if (heldLockedProposalIds.size >= MAX_HELD_LOCKED) {
            val eldest = heldLockedProposalIds.firstOrNull()
            if (eldest != null) {
                heldLockedProposalIds.remove(eldest)
            }
        }
        heldLockedProposalIds.add(proposalId)
        if (heldLockedTurnIds.size >= MAX_HELD_LOCKED) {
            val eldest = heldLockedTurnIds.firstOrNull()
            if (eldest != null) {
                heldLockedTurnIds.remove(eldest)
            }
        }
        heldLockedTurnIds.add(turnId)
    }

    private fun JarvisState.stateName(): String = when (this) {
        JarvisState.Idle -> "Idle"
        JarvisState.Listening -> "Listening"
        JarvisState.Thinking -> "Thinking"
        JarvisState.Working -> "Working"
        JarvisState.Confirming -> "Confirming"
        JarvisState.Speaking -> "Speaking"
        is JarvisState.Error -> "Error"
    }

    private fun JarvisEvent.eventName(): String = this::class.simpleName ?: "UnknownEvent"

    companion object {
        const val DEFAULT_LISTENING_TIMEOUT_MS = 10_000L
        const val DEFAULT_STILL_THINKING_DELAY_MS = 1_200L
        const val DEFAULT_THINKING_WATCHDOG_MS = 90_000L
        const val DEFAULT_WORKING_WATCHDOG_MS = 20_000L
        const val DEFAULT_CONFIRMING_WATCHDOG_MS = 35_000L
        const val DEFAULT_SPEAKING_WATCHDOG_MS = 90_000L

        private const val MAX_CANCELLED_TURNS = 256
        private const val MAX_HELD_LOCKED = 128

        const val CAPTION_LISTENING_BN = "শুনছি, বলুন…"
        const val CAPTION_LISTENING_TIMEOUT_BN = "কিছু শোনা যায়নি।"
        const val CAPTION_STILL_THINKING_BN = "ভাবছি…"
        const val CAPTION_THINKING_TIMEOUT_BN = "সিদ্ধান্ত নিতে বেশি সময় লাগছে, সময় শেষ হয়েছে।"
        const val CAPTION_WORKING_TIMEOUT_BN = "কাজ শেষ হতে বেশি সময় লাগছে, সময় শেষ হয়েছে।"
        const val CAPTION_CONFIRMING_TIMEOUT_BN = "নিশ্চিতকরণের সময় শেষ হয়েছে।"
        const val CAPTION_CONFIRM_DENIED_USER_BN = "অনুমোদন বাতিল করা হয়েছে।"
        const val CAPTION_CONFIRM_DENIED_TIMEOUT_BN = "নিশ্চিতকরণের সময় শেষ হয়েছে।"
        const val CAPTION_SPEAKING_TIMEOUT_BN = "বলতে বেশি সময় লাগছে, থামানো হয়েছে।"
        const val CAPTION_TOOL_FAILED_FALLBACK_BN = "কাজটি সম্পন্ন করা যায়নি।"
    }
}

