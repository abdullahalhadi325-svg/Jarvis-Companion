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
    data object Speaking : JarvisState()
    data object Working : JarvisState()
    data object Confirming : JarvisState()
    data class Error(val message: String) : JarvisState()
}

/**
 * Pure Kotlin state machine for turn lifecycle, timers, watchdogs, and turn-id safety.
 * Contains zero Android framework calls so all transitions and timeouts run in virtual time.
 */
class ConversationController(
    private val scope: CoroutineScope,
    private val bus: EventBus? = null,
    private val journeyLog: JourneyLogSink? = null,
    private val monotonicClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val listeningDurationMs: Long = DEFAULT_LISTENING_DURATION_MS,
    private val stillThinkingDelayMs: Long = DEFAULT_STILL_THINKING_DELAY_MS,
    private val thinkingWatchdogMs: Long = DEFAULT_THINKING_WATCHDOG_MS,
    private val workingWatchdogMs: Long = DEFAULT_WORKING_WATCHDOG_MS,
    private val confirmingWatchdogMs: Long = DEFAULT_CONFIRMING_WATCHDOG_MS,
) {

    private val lock = Any()

    private val _state = MutableStateFlow<JarvisState>(JarvisState.Idle)
    val state: StateFlow<JarvisState> = _state.asStateFlow()

    private val _captionBn = MutableStateFlow("")
    val captionBn: StateFlow<String> = _captionBn.asStateFlow()

    private val _voiceLevel = MutableStateFlow(0f)
    val voiceLevel: StateFlow<Float> = _voiceLevel.asStateFlow()

    private var activeTurnId: String? = null
    private var stillThinkingSentForTurn: Boolean = false
    private var turnGeneration: Long = 0L

    private val closedTurnIds = LinkedHashSet<String>()
    private val heldLockedTurnIds = LinkedHashSet<String>()

    private var listeningTimeoutJob: Job? = null
    private var stillThinkingJob: Job? = null
    private var stageWatchdogJob: Job? = null
    private var busSubscription: AutoCloseable? = null

    fun attachToBus(eventBus: EventBus = bus ?: error("EventBus not provided")): AutoCloseable {
        busSubscription?.close()
        val handle = eventBus.subscribe { envelope ->
            onEnvelope(envelope)
        }
        busSubscription = handle
        return handle
    }

    fun detachFromBus() {
        busSubscription?.close()
        busSubscription = null
    }

    fun currentActiveTurnId(): String? = synchronized(lock) { activeTurnId }

    fun onEvent(event: JarvisEvent, turnId: String? = null) {
        onEnvelope(
            BusEnvelope(
                event = event,
                sequence = 0L,
                monotonicMs = monotonicClockMs(),
                turnId = turnId,
            ),
        )
    }

    fun onEnvelope(envelope: BusEnvelope) {
        val toPublish = mutableListOf<Pair<JarvisEvent, String?>>()
        val toLog = mutableListOf<JourneyEntry>()
        val nowMs = envelope.monotonicMs

        synchronized(lock) {
            val event = envelope.event
            val turnId = envelope.turnId

            when (event) {
                is JarvisEvent.TalkTriggered -> handleTalkLocked(turnId, nowMs, toPublish, toLog)

                is JarvisEvent.StopTriggered,
                is JarvisEvent.Reset,
                -> handleStopOrResetLocked(event, turnId, nowMs, toPublish, toLog)

                is JarvisEvent.PartialTranscript -> handlePartialTranscriptLocked(turnId, event.text, nowMs, toPublish, toLog)

                is JarvisEvent.TranscriptReady -> handleTranscriptReadyLocked(turnId, nowMs, toPublish, toLog)

                is JarvisEvent.TierSelected -> handleTierSelectedLocked(turnId, nowMs, toLog)

                is JarvisEvent.ToolProposed -> handleToolProposedLocked(turnId, nowMs, toPublish, toLog)

                is JarvisEvent.ClarificationRequested -> handleClarificationLocked(event, turnId, nowMs, toPublish, toLog)

                is JarvisEvent.ConfirmationRequested -> handleConfirmationRequestedLocked(event, turnId, nowMs, toPublish, toLog)

                is JarvisEvent.ConfirmationGranted -> handleConfirmationGrantedLocked(turnId, nowMs, toLog)

                is JarvisEvent.ConfirmationDenied -> handleConfirmationDeniedLocked(event, turnId, nowMs, toPublish, toLog)

                is JarvisEvent.ToolFinished -> handleToolFinishedLocked(event, turnId, nowMs, toPublish, toLog)

                is JarvisEvent.SpeechStarted -> handleSpeechStartedLocked(turnId, nowMs, toLog)

                is JarvisEvent.SpeechFinished -> handleSpeechFinishedLocked(turnId, nowMs, toLog)

                is JarvisEvent.AudioFailed -> handleAudioFailedLocked(event, turnId, nowMs, toPublish, toLog)

                is JarvisEvent.FaultOccurred -> handleFaultLocked(event, nowMs, toPublish, toLog)

                is JarvisEvent.ToolCompleted -> {
                    recordRejectedLocked(event, turnId, nowMs, "legacy_tool_completed_ignored", toLog)
                }

                is JarvisEvent.CaptionChanged -> {
                    if ((turnId == null && activeTurnId == null) ||
                        (turnId != null && turnId == activeTurnId && turnId !in closedTurnIds)
                    ) {
                        _captionBn.value = event.textBn
                    }
                }

                is JarvisEvent.VoiceLevelChanged -> {
                    if (_state.value is JarvisState.Listening) {
                        _voiceLevel.value = event.level.coerceIn(0f, 1f)
                    } else if (event.level == 0f) {
                        _voiceLevel.value = 0f
                    }
                }

                is JarvisEvent.StillThinking,
                is JarvisEvent.TurnCancelled,
                -> Unit
            }
        }

        toLog.forEach { entry -> journeyLog?.record(entry) }
        val targetBus = bus
        if (targetBus != null) {
            toPublish.forEach { (evt, tId) -> targetBus.publish(evt, tId) }
        }
    }

    private fun handleTalkLocked(
        turnId: String?,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ) {
        if (turnId.isNullOrBlank()) {
            recordRejectedLocked(JarvisEvent.TalkTriggered, turnId, nowMs, "missing_turn_id", toLog)
            return
        }
        if (turnId in closedTurnIds) {
            recordRejectedLocked(JarvisEvent.TalkTriggered, turnId, nowMs, "turn_already_closed", toLog)
            return
        }

        val previousTurn = activeTurnId
        if (previousTurn != null && previousTurn != turnId) {
            markClosedLocked(previousTurn)
            toPublish += JarvisEvent.TurnCancelled(CancelReason.REPLACED) to previousTurn
        }

        cancelAllTimersLocked()
        turnGeneration += 1L
        val gen = turnGeneration
        activeTurnId = turnId
        stillThinkingSentForTurn = false
        _voiceLevel.value = 0f

        transitionLocked(JarvisState.Listening, "TalkTriggered", turnId, nowMs, toLog)
        setCaptionLocked(CAPTION_LISTENING_BN, turnId, toPublish)
        scheduleListeningTimeoutLocked(turnId, gen)
    }

    private fun handleStopOrResetLocked(
        event: JarvisEvent,
        turnId: String?,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ) {
        val currentTurn = activeTurnId
        cancelAllTimersLocked()
        turnGeneration += 1L
        _voiceLevel.value = 0f
        if (currentTurn != null) {
            markClosedLocked(currentTurn)
            activeTurnId = null
            toPublish += JarvisEvent.TurnCancelled(CancelReason.STOP) to currentTurn
        }
        stillThinkingSentForTurn = false
        transitionLocked(JarvisState.Idle, eventName(event), turnId ?: currentTurn, nowMs, toLog)
    }

    private fun handlePartialTranscriptLocked(
        turnId: String?,
        text: String,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ) {
        if (_state.value !is JarvisState.Listening ||
            turnId.isNullOrBlank() ||
            turnId != activeTurnId ||
            turnId in closedTurnIds
        ) {
            recordRejectedLocked(JarvisEvent.PartialTranscript(""), turnId, nowMs, "invalid_partial_state_or_turn", toLog)
            return
        }
        // Display caption only; never triggers L0 or tool work and never logs transcript text.
        setCaptionLocked(text, turnId, toPublish)
        toLog += JourneyEntry(
            monotonicMs = nowMs,
            turnId = turnId,
            kind = "EVENT_ACCEPTED",
            detail = "event=PartialTranscript;state=Listening",
        )
    }

    private fun handleTranscriptReadyLocked(
        turnId: String?,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ) {
        if (turnId.isNullOrBlank() || turnId in closedTurnIds) {
            recordRejectedLocked(JarvisEvent.TranscriptReady(""), turnId, nowMs, "missing_or_cancelled_turn", toLog)
            return
        }
        val currentState = _state.value
        if (turnId == activeTurnId &&
            (currentState is JarvisState.Thinking ||
                currentState is JarvisState.Working ||
                currentState is JarvisState.Confirming ||
                currentState is JarvisState.Speaking)
        ) {
            toLog += JourneyEntry(
                monotonicMs = nowMs,
                turnId = turnId,
                kind = "DUPLICATE_IGNORED",
                detail = "event=TranscriptReady;state=${stateName(currentState)}",
            )
            return
        }

        val previousTurn = activeTurnId
        if (previousTurn != null && previousTurn != turnId) {
            markClosedLocked(previousTurn)
            toPublish += JarvisEvent.TurnCancelled(CancelReason.REPLACED) to previousTurn
        }

        cancelAllTimersLocked()
        turnGeneration += 1L
        val gen = turnGeneration
        activeTurnId = turnId
        stillThinkingSentForTurn = false
        _voiceLevel.value = 0f

        transitionLocked(JarvisState.Thinking, "TranscriptReady", turnId, nowMs, toLog)
        scheduleStillThinkingLocked(turnId, gen)
        scheduleStageWatchdogLocked(
            expectedState = JarvisState.Thinking,
            expectedTurnId = turnId,
            expectedGen = gen,
            timeoutMs = thinkingWatchdogMs,
            timeoutReasonBn = ERR_THINKING_TIMEOUT_BN,
            stageLabel = "Thinking",
        )
    }

    private fun handleTierSelectedLocked(
        turnId: String?,
        nowMs: Long,
        toLog: MutableList<JourneyEntry>,
    ) {
        if (_state.value !is JarvisState.Thinking ||
            (turnId != null && (turnId in closedTurnIds || turnId != activeTurnId))
        ) {
            recordRejectedLocked(JarvisEvent.TierSelected(com.hadi.jarvis.companion.core.BrainTier.RULE), turnId, nowMs, "tier_outside_thinking", toLog)
            return
        }
        toLog += JourneyEntry(
            monotonicMs = nowMs,
            turnId = turnId ?: activeTurnId,
            kind = "EVENT_ACCEPTED",
            detail = "event=TierSelected;state=Thinking",
        )
    }

    private fun handleToolProposedLocked(
        turnId: String?,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ) {
        val currentState = _state.value
        val validState = currentState is JarvisState.Idle ||
            currentState is JarvisState.Listening ||
            currentState is JarvisState.Thinking
        if (!validState || !resolveResponseTurnLocked(turnId, allowRaceAdopt = true, nowMs, toPublish, toLog)) {
            recordRejectedLocked("ToolProposed", turnId, nowMs, "illegal_state_or_turn", toLog)
            return
        }

        cancelAllTimersLocked()
        turnGeneration += 1L
        val gen = turnGeneration
        val resolvedTurn = activeTurnId!!
        _voiceLevel.value = 0f

        transitionLocked(JarvisState.Working, "ToolProposed", resolvedTurn, nowMs, toLog)
        scheduleStageWatchdogLocked(
            expectedState = JarvisState.Working,
            expectedTurnId = resolvedTurn,
            expectedGen = gen,
            timeoutMs = workingWatchdogMs,
            timeoutReasonBn = ERR_WORKING_TIMEOUT_BN,
            stageLabel = "Working",
        )
    }

    private fun handleClarificationLocked(
        event: JarvisEvent.ClarificationRequested,
        turnId: String?,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ) {
        val currentState = _state.value
        val validState = currentState is JarvisState.Idle ||
            currentState is JarvisState.Listening ||
            currentState is JarvisState.Thinking
        if (!validState || !resolveResponseTurnLocked(turnId, allowRaceAdopt = true, nowMs, toPublish, toLog)) {
            recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_turn", toLog)
            return
        }

        cancelAllTimersLocked()
        turnGeneration += 1L
        val resolvedTurn = activeTurnId!!
        markClosedLocked(resolvedTurn)
        activeTurnId = null
        stillThinkingSentForTurn = false
        _voiceLevel.value = 0f

        setCaptionLocked(event.textBn, resolvedTurn, toPublish)
        transitionLocked(JarvisState.Idle, "ClarificationRequested(${event.kind.name})", resolvedTurn, nowMs, toLog)
    }

    private fun handleConfirmationRequestedLocked(
        event: JarvisEvent.ConfirmationRequested,
        turnId: String?,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ) {
        val currentState = _state.value
        val validState = currentState is JarvisState.Idle ||
            currentState is JarvisState.Listening ||
            currentState is JarvisState.Thinking ||
            currentState is JarvisState.Working
        if (!validState || !resolveResponseTurnLocked(turnId, allowRaceAdopt = true, nowMs, toPublish, toLog)) {
            recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_turn", toLog)
            return
        }

        cancelAllTimersLocked()
        turnGeneration += 1L
        val gen = turnGeneration
        val resolvedTurn = activeTurnId!!
        _voiceLevel.value = 0f

        setCaptionLocked(event.summaryBn, resolvedTurn, toPublish)
        transitionLocked(JarvisState.Confirming, "ConfirmationRequested", resolvedTurn, nowMs, toLog)
        scheduleStageWatchdogLocked(
            expectedState = JarvisState.Confirming,
            expectedTurnId = resolvedTurn,
            expectedGen = gen,
            timeoutMs = confirmingWatchdogMs,
            timeoutReasonBn = ERR_CONFIRMING_TIMEOUT_BN,
            stageLabel = "Confirming",
        )
    }

    private fun handleConfirmationGrantedLocked(
        turnId: String?,
        nowMs: Long,
        toLog: MutableList<JourneyEntry>,
    ) {
        if (_state.value !is JarvisState.Confirming ||
            turnId.isNullOrBlank() ||
            turnId != activeTurnId ||
            turnId in closedTurnIds
        ) {
            recordRejectedLocked("ConfirmationGranted", turnId, nowMs, "illegal_state_or_turn", toLog)
            return
        }

        cancelAllTimersLocked()
        turnGeneration += 1L
        val gen = turnGeneration
        transitionLocked(JarvisState.Working, "ConfirmationGranted", turnId, nowMs, toLog)
        scheduleStageWatchdogLocked(
            expectedState = JarvisState.Working,
            expectedTurnId = turnId,
            expectedGen = gen,
            timeoutMs = workingWatchdogMs,
            timeoutReasonBn = ERR_WORKING_TIMEOUT_BN,
            stageLabel = "Working",
        )
    }

    private fun handleConfirmationDeniedLocked(
        event: JarvisEvent.ConfirmationDenied,
        turnId: String?,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ) {
        if (_state.value !is JarvisState.Confirming ||
            turnId.isNullOrBlank() ||
            turnId != activeTurnId ||
            turnId in closedTurnIds
        ) {
            recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_turn", toLog)
            return
        }

        val deniedCaption = when (event.reason) {
            DenialReason.USER -> CAPTION_CONFIRMATION_DENIED_USER_BN
            DenialReason.TIMEOUT -> CAPTION_CONFIRMATION_DENIED_TIMEOUT_BN
        }
        setCaptionLocked(deniedCaption, turnId, toPublish)
        toLog += JourneyEntry(
            monotonicMs = nowMs,
            turnId = turnId,
            kind = "EVENT_ACCEPTED",
            detail = "event=ConfirmationDenied(${event.reason.name});state=Confirming",
        )
    }

    private fun handleToolFinishedLocked(
        event: JarvisEvent.ToolFinished,
        turnId: String?,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ) {
        val receipt = event.receipt

        // Sole held-locked final receipt exception: update caption after turn ended, without changing state.
        if (turnId != null &&
            turnId in heldLockedTurnIds &&
            receipt.outcome != ReceiptOutcome.HELD_LOCKED
        ) {
            heldLockedTurnIds.remove(turnId)
            val caption = receipt.proofBn ?: receipt.failureReasonBn ?: CAPTION_DONE_BN
            setCaptionLocked(caption, turnId, toPublish)
            toLog += JourneyEntry(
                monotonicMs = nowMs,
                turnId = turnId,
                kind = "HELD_LOCKED_FINAL_RECEIPT",
                detail = "outcome=${receipt.outcome.name};state=${stateName(_state.value)}",
            )
            return
        }

        val currentState = _state.value
        val validState = currentState is JarvisState.Idle ||
            currentState is JarvisState.Listening ||
            currentState is JarvisState.Thinking ||
            currentState is JarvisState.Working ||
            currentState is JarvisState.Confirming
        if (!validState || !resolveResponseTurnLocked(turnId, allowRaceAdopt = true, nowMs, toPublish, toLog)) {
            recordRejectedLocked(event, turnId, nowMs, "illegal_state_or_turn", toLog)
            return
        }

        cancelAllTimersLocked()
        turnGeneration += 1L
        val resolvedTurn = activeTurnId!!
        markClosedLocked(resolvedTurn)
        activeTurnId = null
        stillThinkingSentForTurn = false
        _voiceLevel.value = 0f

        when (receipt.outcome) {
            ReceiptOutcome.VERIFIED,
            ReceiptOutcome.UNVERIFIED,
            -> {
                val caption = receipt.proofBn ?: CAPTION_DONE_BN
                setCaptionLocked(caption, resolvedTurn, toPublish)
                transitionLocked(JarvisState.Idle, "ToolFinished(${receipt.outcome.name})", resolvedTurn, nowMs, toLog)
            }

            ReceiptOutcome.HELD_LOCKED -> {
                markHeldLockedTurnLocked(resolvedTurn)
                val caption = receipt.proofBn ?: CAPTION_HELD_LOCKED_BN
                setCaptionLocked(caption, resolvedTurn, toPublish)
                transitionLocked(JarvisState.Idle, "ToolFinished(HELD_LOCKED)", resolvedTurn, nowMs, toLog)
            }

            ReceiptOutcome.FAILED,
            ReceiptOutcome.REFUSED,
            -> {
                val reason = receipt.failureReasonBn ?: ERR_TOOL_FAILED_BN
                setCaptionLocked(reason, resolvedTurn, toPublish)
                transitionLocked(JarvisState.Error(reason), "ToolFinished(${receipt.outcome.name})", resolvedTurn, nowMs, toLog)
            }

            ReceiptOutcome.STOPPED,
            ReceiptOutcome.EXPIRED,
            -> {
                val reason = receipt.failureReasonBn ?: CAPTION_STOPPED_BN
                setCaptionLocked(reason, resolvedTurn, toPublish)
                transitionLocked(JarvisState.Idle, "ToolFinished(${receipt.outcome.name})", resolvedTurn, nowMs, toLog)
            }
        }
    }

    private fun handleSpeechStartedLocked(
        turnId: String?,
        nowMs: Long,
        toLog: MutableList<JourneyEntry>,
    ) {
        val currentState = _state.value
        val validState = currentState is JarvisState.Thinking || currentState is JarvisState.Working
        if (!validState ||
            turnId.isNullOrBlank() ||
            turnId != activeTurnId ||
            turnId in closedTurnIds
        ) {
            recordRejectedLocked("SpeechStarted", turnId, nowMs, "illegal_state_or_turn", toLog)
            return
        }
        cancelAllTimersLocked()
        turnGeneration += 1L
        transitionLocked(JarvisState.Speaking, "SpeechStarted", turnId, nowMs, toLog)
    }

    private fun handleSpeechFinishedLocked(
        turnId: String?,
        nowMs: Long,
        toLog: MutableList<JourneyEntry>,
    ) {
        if (_state.value !is JarvisState.Speaking) {
            recordRejectedLocked(JarvisEvent.SpeechFinished, turnId, nowMs, "speech_finished_outside_speaking", toLog)
            return
        }
        if (turnId != null && (turnId in closedTurnIds || turnId != activeTurnId)) {
            recordRejectedLocked(JarvisEvent.SpeechFinished, turnId, nowMs, "turn_mismatch", toLog)
            return
        }
        cancelAllTimersLocked()
        turnGeneration += 1L
        val finishedTurn = activeTurnId
        if (finishedTurn != null) {
            markClosedLocked(finishedTurn)
            activeTurnId = null
        }
        stillThinkingSentForTurn = false
        transitionLocked(JarvisState.Idle, "SpeechFinished", finishedTurn ?: turnId, nowMs, toLog)
    }

    private fun handleAudioFailedLocked(
        event: JarvisEvent.AudioFailed,
        turnId: String?,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ) {
        if (turnId != null && turnId in closedTurnIds) {
            recordRejectedLocked(event, turnId, nowMs, "cancelled_turn_audio_failed", toLog)
            return
        }
        val currentTurn = activeTurnId
        if (currentTurn == null) {
            setCaptionLocked(event.reasonBn, null, toPublish)
            toLog += JourneyEntry(
                monotonicMs = nowMs,
                turnId = null,
                kind = "AUDIO_FAILED_NO_TURN",
                detail = "state=${stateName(_state.value)}",
            )
            return
        }
        if (_state.value is JarvisState.Listening && (turnId == null || turnId == currentTurn)) {
            cancelAllTimersLocked()
            turnGeneration += 1L
            markClosedLocked(currentTurn)
            activeTurnId = null
            stillThinkingSentForTurn = false
            _voiceLevel.value = 0f
            setCaptionLocked(event.reasonBn, currentTurn, toPublish)
            transitionLocked(JarvisState.Error(event.reasonBn), "AudioFailed", currentTurn, nowMs, toLog)
            return
        }
        recordRejectedLocked(event, turnId, nowMs, "audio_failed_state_or_turn_mismatch", toLog)
    }

    private fun handleFaultLocked(
        event: JarvisEvent.FaultOccurred,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ) {
        val currentTurn = activeTurnId
        cancelAllTimersLocked()
        turnGeneration += 1L
        _voiceLevel.value = 0f
        if (currentTurn != null) {
            markClosedLocked(currentTurn)
            activeTurnId = null
            toPublish += JarvisEvent.TurnCancelled(CancelReason.STOP) to currentTurn
        }
        stillThinkingSentForTurn = false
        transitionLocked(JarvisState.Error(event.message), "FaultOccurred", currentTurn, nowMs, toLog)
    }

    private fun resolveResponseTurnLocked(
        turnId: String?,
        allowRaceAdopt: Boolean,
        nowMs: Long,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
        toLog: MutableList<JourneyEntry>,
    ): Boolean {
        if (turnId.isNullOrBlank()) return false
        if (turnId in closedTurnIds) return false
        if (turnId == activeTurnId) return true
        val currentState = _state.value
        val canAdoptState = currentState is JarvisState.Idle ||
            currentState is JarvisState.Listening ||
            currentState is JarvisState.Thinking
        if (!allowRaceAdopt || !canAdoptState) return false

        val oldTurn = activeTurnId
        if (oldTurn != null) {
            markClosedLocked(oldTurn)
            cancelAllTimersLocked()
            toPublish += JarvisEvent.TurnCancelled(CancelReason.REPLACED) to oldTurn
        }
        activeTurnId = turnId
        stillThinkingSentForTurn = false
        toLog += JourneyEntry(
            monotonicMs = nowMs,
            turnId = turnId,
            kind = "RACE_TURN_ADOPTED",
            detail = "previousState=${stateName(currentState)}",
        )
        return true
    }

    private fun scheduleListeningTimeoutLocked(turnId: String, gen: Long) {
        listeningTimeoutJob = scope.launch {
            delay(listeningDurationMs)
            val toPublish = mutableListOf<Pair<JarvisEvent, String?>>()
            val toLog = mutableListOf<JourneyEntry>()
            val nowMs = monotonicClockMs()
            synchronized(lock) {
                if (turnGeneration != gen || activeTurnId != turnId || _state.value !is JarvisState.Listening) {
                    return@launch
                }
                cancelAllTimersLocked()
                turnGeneration += 1L
                markClosedLocked(turnId)
                activeTurnId = null
                stillThinkingSentForTurn = false
                _voiceLevel.value = 0f

                toPublish += JarvisEvent.TurnCancelled(CancelReason.TIMEOUT) to turnId
                setCaptionLocked(CAPTION_LISTENING_TIMEOUT_BN, turnId, toPublish)
                transitionLocked(JarvisState.Idle, "ListeningTimeout", turnId, nowMs, toLog)
            }
            toLog.forEach { journeyLog?.record(it) }
            val targetBus = bus
            if (targetBus != null) {
                toPublish.forEach { (evt, tId) -> targetBus.publish(evt, tId) }
            }
        }
    }

    private fun scheduleStillThinkingLocked(turnId: String, gen: Long) {
        stillThinkingJob = scope.launch {
            delay(stillThinkingDelayMs)
            val toPublish = mutableListOf<Pair<JarvisEvent, String?>>()
            val toLog = mutableListOf<JourneyEntry>()
            val nowMs = monotonicClockMs()
            synchronized(lock) {
                if (turnGeneration != gen ||
                    activeTurnId != turnId ||
                    _state.value !is JarvisState.Thinking ||
                    stillThinkingSentForTurn
                ) {
                    return@launch
                }
                stillThinkingSentForTurn = true
                toPublish += JarvisEvent.StillThinking to turnId
                setCaptionLocked(CAPTION_STILL_THINKING_BN, turnId, toPublish)
                toLog += JourneyEntry(
                    monotonicMs = nowMs,
                    turnId = turnId,
                    kind = "STILL_THINKING",
                    detail = "state=Thinking",
                )
            }
            toLog.forEach { journeyLog?.record(it) }
            val targetBus = bus
            if (targetBus != null) {
                toPublish.forEach { (evt, tId) -> targetBus.publish(evt, tId) }
            }
        }
    }

    private fun scheduleStageWatchdogLocked(
        expectedState: JarvisState,
        expectedTurnId: String,
        expectedGen: Long,
        timeoutMs: Long,
        timeoutReasonBn: String,
        stageLabel: String,
    ) {
        stageWatchdogJob = scope.launch {
            delay(timeoutMs)
            val toPublish = mutableListOf<Pair<JarvisEvent, String?>>()
            val toLog = mutableListOf<JourneyEntry>()
            val nowMs = monotonicClockMs()
            synchronized(lock) {
                if (turnGeneration != expectedGen ||
                    activeTurnId != expectedTurnId ||
                    _state.value != expectedState
                ) {
                    return@launch
                }
                cancelAllTimersLocked()
                turnGeneration += 1L
                markClosedLocked(expectedTurnId)
                activeTurnId = null
                stillThinkingSentForTurn = false
                _voiceLevel.value = 0f

                setCaptionLocked(timeoutReasonBn, expectedTurnId, toPublish)
                toPublish += JarvisEvent.TurnCancelled(CancelReason.TIMEOUT) to expectedTurnId
                transitionLocked(
                    JarvisState.Error(timeoutReasonBn),
                    "WatchdogTimeout($stageLabel)",
                    expectedTurnId,
                    nowMs,
                    toLog,
                )
            }
            toLog.forEach { journeyLog?.record(it) }
            val targetBus = bus
            if (targetBus != null) {
                toPublish.forEach { (evt, tId) -> targetBus.publish(evt, tId) }
            }
        }
    }

    private fun cancelAllTimersLocked() {
        listeningTimeoutJob?.cancel()
        listeningTimeoutJob = null
        stillThinkingJob?.cancel()
        stillThinkingJob = null
        stageWatchdogJob?.cancel()
        stageWatchdogJob = null
    }

    private fun setCaptionLocked(
        captionBn: String,
        turnId: String?,
        toPublish: MutableList<Pair<JarvisEvent, String?>>,
    ) {
        _captionBn.value = captionBn
        toPublish += JarvisEvent.CaptionChanged(captionBn) to turnId
    }

    private fun transitionLocked(
        newState: JarvisState,
        trigger: String,
        turnId: String?,
        nowMs: Long,
        toLog: MutableList<JourneyEntry>,
    ) {
        val oldState = _state.value
        _state.value = newState
        toLog += JourneyEntry(
            monotonicMs = nowMs,
            turnId = turnId,
            kind = "STATE_TRANSITION",
            detail = "trigger=$trigger;from=${stateName(oldState)};to=${stateName(newState)}",
        )
    }

    private fun recordRejectedLocked(
        event: JarvisEvent,
        turnId: String?,
        nowMs: Long,
        reason: String,
        toLog: MutableList<JourneyEntry>,
    ) {
        recordRejectedLocked(eventName(event), turnId, nowMs, reason, toLog)
    }

    private fun recordRejectedLocked(
        eventName: String,
        turnId: String?,
        nowMs: Long,
        reason: String,
        toLog: MutableList<JourneyEntry>,
    ) {
        toLog += JourneyEntry(
            monotonicMs = nowMs,
            turnId = turnId,
            kind = "TRANSITION_REJECTED",
            detail = "event=$eventName;state=${stateName(_state.value)};reason=$reason",
        )
    }

    private fun markClosedLocked(turnId: String) {
        if (closedTurnIds.size >= MAX_CLOSED_TURN_IDS) {
            val oldest = closedTurnIds.firstOrNull()
            if (oldest != null) closedTurnIds.remove(oldest)
        }
        closedTurnIds.add(turnId)
    }

    private fun markHeldLockedTurnLocked(turnId: String) {
        if (heldLockedTurnIds.size >= MAX_HELD_LOCKED_TURN_IDS) {
            val oldest = heldLockedTurnIds.firstOrNull()
            if (oldest != null) heldLockedTurnIds.remove(oldest)
        }
        heldLockedTurnIds.add(turnId)
    }

    private fun stateName(state: JarvisState): String = when (state) {
        JarvisState.Idle -> "Idle"
        JarvisState.Listening -> "Listening"
        JarvisState.Thinking -> "Thinking"
        JarvisState.Speaking -> "Speaking"
        JarvisState.Working -> "Working"
        JarvisState.Confirming -> "Confirming"
        is JarvisState.Error -> "Error"
    }

    private fun eventName(event: JarvisEvent): String = when (event) {
        JarvisEvent.TalkTriggered -> "TalkTriggered"
        JarvisEvent.StopTriggered -> "StopTriggered"
        is JarvisEvent.PartialTranscript -> "PartialTranscript"
        is JarvisEvent.TranscriptReady -> "TranscriptReady"
        JarvisEvent.StillThinking -> "StillThinking"
        is JarvisEvent.TurnCancelled -> "TurnCancelled"
        is JarvisEvent.TierSelected -> "TierSelected"
        is JarvisEvent.ToolProposed -> "ToolProposed"
        is JarvisEvent.ClarificationRequested -> "ClarificationRequested"
        is JarvisEvent.ConfirmationRequested -> "ConfirmationRequested"
        is JarvisEvent.ConfirmationGranted -> "ConfirmationGranted"
        is JarvisEvent.ConfirmationDenied -> "ConfirmationDenied"
        is JarvisEvent.ToolFinished -> "ToolFinished"
        is JarvisEvent.ToolCompleted -> "ToolCompleted"
        is JarvisEvent.SpeechStarted -> "SpeechStarted"
        JarvisEvent.SpeechFinished -> "SpeechFinished"
        is JarvisEvent.CaptionChanged -> "CaptionChanged"
        is JarvisEvent.VoiceLevelChanged -> "VoiceLevelChanged"
        is JarvisEvent.AudioFailed -> "AudioFailed"
        is JarvisEvent.FaultOccurred -> "FaultOccurred"
        JarvisEvent.Reset -> "Reset"
    }

    companion object {
        const val DEFAULT_LISTENING_DURATION_MS = 10_000L
        const val DEFAULT_STILL_THINKING_DELAY_MS = 1_200L
        const val DEFAULT_THINKING_WATCHDOG_MS = 15_000L
        const val DEFAULT_WORKING_WATCHDOG_MS = 20_000L
        const val DEFAULT_CONFIRMING_WATCHDOG_MS = 35_000L
        private const val MAX_CLOSED_TURN_IDS = 256
        private const val MAX_HELD_LOCKED_TURN_IDS = 64

        const val CAPTION_LISTENING_BN = "শুনছি…"
        const val CAPTION_LISTENING_TIMEOUT_BN = "কিছু শোনা যায়নি।"
        const val CAPTION_STILL_THINKING_BN = "ভাবছি…"
        const val CAPTION_CONFIRMATION_DENIED_USER_BN = "অনুমোদন দেওয়া হয়নি।"
        const val CAPTION_CONFIRMATION_DENIED_TIMEOUT_BN = "অনুমোদনের সময় শেষ হয়েছে।"
        const val CAPTION_DONE_BN = "কাজ শেষ হয়েছে।"
        const val CAPTION_HELD_LOCKED_BN = "ফোন লক থাকায় কাজটি অপেক্ষায় রাখা হয়েছে।"
        const val CAPTION_STOPPED_BN = "কাজটি থামানো হয়েছে।"
        const val ERR_THINKING_TIMEOUT_BN = "চিন্তার ধাপে সময় শেষ হয়েছে।"
        const val ERR_WORKING_TIMEOUT_BN = "কাজের ধাপে সময় শেষ হয়েছে।"
        const val ERR_CONFIRMING_TIMEOUT_BN = "অনুমোদনের ধাপে সময় শেষ হয়েছে।"
        const val ERR_TOOL_FAILED_BN = "কাজটি সম্পন্ন করা যায়নি।"
    }
}
