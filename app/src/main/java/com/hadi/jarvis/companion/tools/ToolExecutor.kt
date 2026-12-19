package com.hadi.jarvis.companion.tools

import com.hadi.jarvis.companion.core.ActionReceipt
import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.ConfirmationMethod
import com.hadi.jarvis.companion.core.DenialReason
import com.hadi.jarvis.companion.core.EventBus
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.JourneyEntry
import com.hadi.jarvis.companion.core.JourneyLogSink
import com.hadi.jarvis.companion.core.OnlineActionLogEntry
import com.hadi.jarvis.companion.core.OnlineActionLogSink
import com.hadi.jarvis.companion.core.OnlineProvider
import com.hadi.jarvis.companion.core.OnlineToolPolicy
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.ReceiptOutcome
import com.hadi.jarvis.companion.core.ToolProposal
import com.hadi.jarvis.companion.phone.PhoneServiceAdapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Bus-driven tool executor enforcing validation, registry-owned safety fences,
 * 30s confirmation expiry, 60s held-while-locked queue (max 3 FIFO), turn cancellation,
 * atomic per-proposal terminal receipts, and honest verified/unverified/failed reporting.
 */
class ToolExecutor(
    private val eventBus: EventBus,
    private val phoneAdapter: PhoneServiceAdapter,
    private val journeyLog: JourneyLogSink,
    private val scope: CoroutineScope,
    private val workerDispatcher: CoroutineDispatcher,
    private val monotonicClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val confirmationTimeoutMs: Long = DEFAULT_CONFIRMATION_TIMEOUT_MS,
    private val heldLockedTimeoutMs: Long = DEFAULT_HELD_LOCKED_TIMEOUT_MS,
    private val maxHeldQueueSize: Int = DEFAULT_MAX_HELD_QUEUE_SIZE,
    private val toolRunner: PhoneToolRunner = PhoneToolRunner(phoneAdapter),
    extraDefinitions: List<ToolDefinition> = emptyList(),
    private val registry: ToolRegistry = ToolRegistry(
        toolRunner.createFrozenRegistry().allDefinitions() + extraDefinitions,
    ),
    private val fenceGate: ToolFenceGate = ToolFenceGate(),
    private val onlineToolPolicy: OnlineToolPolicy = object : OnlineToolPolicy {
        override fun isToolEnabled(provider: OnlineProvider, tool: String): Boolean = true
    },
    private val onlineActionLogSink: OnlineActionLogSink? = null,
) : AutoCloseable {

    data class TurnSecurityContext(
        val hasExternalSegments: Boolean,
        val userDerivedIntentTool: String?,
    )

    private val turnSecurityContexts = linkedMapOf<String, TurnSecurityContext>()

    fun setTurnSecurityContext(turnId: String, hasExternalSegments: Boolean, userDerivedIntentTool: String?) {
        synchronized(stateLock) {
            if (turnSecurityContexts.size >= MAX_TRACKED_IDS) {
                val eldest = turnSecurityContexts.keys.firstOrNull()
                if (eldest != null) turnSecurityContexts.remove(eldest)
            }
            turnSecurityContexts[turnId] = TurnSecurityContext(hasExternalSegments, userDerivedIntentTool)
        }
    }

    private enum class SessionPhase {
        AWAITING_CONFIRMATION,
        EXECUTING,
        HELD_LOCKED,
        TERMINAL_EMITTED,
    }

    private class ProposalSession(
        val proposal: ToolProposal,
        val turnId: String?,
        val definition: ToolDefinition,
        val fence: FenceLevel,
        val redactedParams: Map<String, String>,
        val startedAtMonoMs: Long,
        var phase: SessionPhase,
        var confirmExpiresAtMonoMs: Long = 0L,
        var heldExpiresAtMonoMs: Long = 0L,
        var irreversibleStepDispatched: Boolean = false,
        var workerJob: Job? = null,
        var expiryJob: Job? = null,
    )

    private val validator = ToolValidator(registry)
    private val stateLock = Any()

    private val sessionsByProposalId = linkedMapOf<String, ProposalSession>()
    private val heldQueue = ArrayDeque<ProposalSession>()
    private val processedProposalIds = LinkedHashSet<String>()
    private val cancelledTurnIds = LinkedHashSet<String>()

    private var busSubscription: AutoCloseable? = null
    private var unlockSubscription: AutoCloseable? = null

    fun attachToBus(): AutoCloseable {
        synchronized(stateLock) {
            if (busSubscription == null) {
                busSubscription = eventBus.subscribe(::onEnvelope)
            }
            if (unlockSubscription == null) {
                unlockSubscription = phoneAdapter.registerUnlockListener(::onDeviceUnlocked)
            }
        }
        return AutoCloseable { close() }
    }

    override fun close() {
        val busSub: AutoCloseable?
        val unlockSub: AutoCloseable?
        synchronized(stateLock) {
            busSub = busSubscription
            unlockSub = unlockSubscription
            busSubscription = null
            unlockSubscription = null
            sessionsByProposalId.values.forEach { session ->
                session.expiryJob?.cancel()
                session.workerJob?.cancel()
            }
            heldQueue.clear()
        }
        runCatching { busSub?.close() }
        runCatching { unlockSub?.close() }
    }

    fun capabilities(): List<ToolCapability> = toolRunner.capabilities()

    private val receiptWaiters = linkedMapOf<String, CompletableDeferred<ActionReceipt>>()

    /**
     * Online-brain tool dispatcher entry: publish the proposal through the
     * same fence/confirmation path as L0 and await its terminal receipt.
     */
    suspend fun executeProposalAndAwait(
        proposal: ToolProposal,
        hasExternalSegments: Boolean,
        userDerivedIntentTool: String?,
        turnId: String? = null,
    ): ActionReceipt {
        val waiter = CompletableDeferred<ActionReceipt>()
        synchronized(stateLock) { receiptWaiters[proposal.id] = waiter }
        if (turnId != null) {
            setTurnSecurityContext(turnId, hasExternalSegments, userDerivedIntentTool)
        }
        eventBus.publish(
            JarvisEvent.ToolProposed(
                proposal = proposal,
                fence = registry.find(proposal.tool)?.fence ?: FenceLevel.CONFIRM,
            ),
            turnId = turnId,
        )
        val receipt = withTimeoutOrNull(45_000L) { waiter.await() }
        synchronized(stateLock) { receiptWaiters.remove(proposal.id) }
        return receipt ?: ActionReceipt(
            proposalId = proposal.id,
            tool = proposal.tool,
            redactedParams = ToolParamRedactor.redact(proposal.tool, proposal.params),
            fence = registry.find(proposal.tool)?.fence ?: FenceLevel.CONFIRM,
            source = proposal.source,
            onlineProvider = proposal.onlineProvider,
            startedAtMonoMs = monotonicClockMs(),
            endedAtMonoMs = monotonicClockMs(),
            outcome = ReceiptOutcome.EXPIRED,
            proofBn = null,
            failureReasonBn = "Tool confirmation/execution timed out.",
        )
    }

    fun onDeviceUnlocked() {
        val toExecute = mutableListOf<ProposalSession>()
        val expiredSessions = mutableListOf<ProposalSession>()
        val now = monotonicClockMs()

        synchronized(stateLock) {
            if (phoneAdapter.isDeviceLocked()) {
                return
            }
            while (heldQueue.isNotEmpty()) {
                val session = heldQueue.removeFirst()
                if (session.phase != SessionPhase.HELD_LOCKED) {
                    continue
                }
                session.expiryJob?.cancel()
                session.expiryJob = null
                if (now >= session.heldExpiresAtMonoMs) {
                    session.phase = SessionPhase.TERMINAL_EMITTED
                    expiredSessions += session
                } else {
                    session.phase = SessionPhase.EXECUTING
                    toExecute += session
                }
            }
        }

        for (expired in expiredSessions) {
            publishReceipt(
                proposal = expired.proposal,
                redactedParams = expired.redactedParams,
                fence = expired.fence,
                startedAtMonoMs = expired.startedAtMonoMs,
                outcome = ReceiptOutcome.EXPIRED,
                proofBn = null,
                failureReasonBn = REASON_HELD_EXPIRED_BN,
                turnId = expired.turnId,
                journeyKind = "TOOL_HELD_EXPIRED",
            )
        }

        for (session in toExecute) {
            launchToolExecution(session)
        }
    }

    fun onEnvelope(envelope: BusEnvelope) {
        val turnId = envelope.turnId
        when (val event = envelope.event) {
            is JarvisEvent.TurnCancelled -> {
                if (turnId != null) {
                    cancelTurnSessions(turnId, reasonTag = event.reason.name)
                }
            }

            JarvisEvent.StopTriggered,
            JarvisEvent.Reset,
            -> {
                if (turnId != null) {
                    cancelTurnSessions(turnId, reasonTag = event::class.simpleName ?: "STOP")
                } else {
                    cancelAllActiveSessions(reasonTag = event::class.simpleName ?: "STOP")
                }
            }

            is JarvisEvent.ToolProposed -> {
                handleToolProposed(event.proposal, turnId)
            }

            is JarvisEvent.ConfirmationGranted -> {
                handleConfirmationGranted(event.proposalId, event.method)
            }

            is JarvisEvent.ConfirmationDenied -> {
                if (event.reason == DenialReason.USER) {
                    handleConfirmationUserDenied(event.proposalId)
                }
            }

            else -> Unit
        }
    }

    private fun handleToolProposed(
        proposal: ToolProposal,
        turnId: String?,
    ) {
        val startedAt = monotonicClockMs()
        var cancelledTurn = false
        var validation: ValidationResult? = null

        synchronized(stateLock) {
            if (turnId != null && turnId in cancelledTurnIds) {
                cancelledTurn = true
                if (proposal.id.isNotBlank()) {
                    rememberProcessedProposalLocked(proposal.id)
                }
            } else {
                val duplicate = proposal.id.isNotBlank() &&
                    (proposal.id in processedProposalIds || sessionsByProposalId.containsKey(proposal.id))
                val secContext = turnId?.let { turnSecurityContexts[it] }
                val res = validator.validate(
                    proposal = proposal,
                    alreadyProcessed = duplicate,
                    turnHasExternalSegments = secContext?.hasExternalSegments == true,
                    userDerivedIntentTool = secContext?.userDerivedIntentTool,
                )
                validation = res
                if (proposal.id.isNotBlank()) {
                    rememberProcessedProposalLocked(proposal.id)
                }
            }
        }

        if (cancelledTurn) {
            val redacted = ToolParamRedactor.redact(proposal.tool, proposal.params)
            val trustedFence = registry.find(proposal.tool)?.fence ?: FenceLevel.SAFE
            publishReceipt(
                proposal = proposal,
                redactedParams = redacted,
                fence = trustedFence,
                startedAtMonoMs = startedAt,
                outcome = ReceiptOutcome.STOPPED,
                proofBn = null,
                failureReasonBn = REASON_STOPPED_BEFORE_START_BN,
                turnId = turnId,
                journeyKind = "TOOL_STOPPED_PRE_START",
            )
            return
        }

        val resolvedValidation = validation ?: return
        if (resolvedValidation is ValidationResult.Invalid) {
            val trustedFence = registry.find(proposal.tool)?.fence ?: FenceLevel.SAFE
            publishReceipt(
                proposal = proposal,
                redactedParams = resolvedValidation.redactedParams,
                fence = trustedFence,
                startedAtMonoMs = startedAt,
                outcome = ReceiptOutcome.REFUSED,
                proofBn = null,
                failureReasonBn = resolvedValidation.reasonBn,
                turnId = turnId,
                journeyKind = "TOOL_VALIDATION_REFUSED",
            )
            return
        }

        val valid = resolvedValidation as ValidationResult.Valid
        if (proposal.source == ProposalSource.ONLINE && proposal.onlineProvider != null) {
            if (!onlineToolPolicy.isToolEnabled(proposal.onlineProvider, proposal.tool)) {
                publishReceipt(
                    proposal = proposal,
                    redactedParams = valid.redactedParams,
                    fence = valid.definition.fence,
                    startedAtMonoMs = startedAt,
                    outcome = ReceiptOutcome.REFUSED,
                    proofBn = null,
                    failureReasonBn = "মালিকের সেটিংসে ${proposal.onlineProvider.name}-এর জন্য '${proposal.tool}' টুলটি বন্ধ রাখা হয়েছে।",
                    turnId = turnId,
                    journeyKind = "TOOL_ONLINE_POLICY_REFUSED",
                )
                return
            }
        }
        val definition = valid.definition
        when (val gateDecision = fenceGate.evaluate(definition)) {
            is FenceDecision.DenyRedTool -> {
                publishReceipt(
                    proposal = proposal,
                    redactedParams = valid.redactedParams,
                    fence = gateDecision.fence,
                    startedAtMonoMs = startedAt,
                    outcome = ReceiptOutcome.REFUSED,
                    proofBn = null,
                    failureReasonBn = gateDecision.reasonBn,
                    turnId = turnId,
                    journeyKind = "TOOL_RED_REFUSED",
                )
            }

            is FenceDecision.RequireConfirmation -> {
                val expiresAt = startedAt + confirmationTimeoutMs
                val session = ProposalSession(
                    proposal = proposal,
                    turnId = turnId,
                    definition = definition,
                    fence = gateDecision.fence,
                    redactedParams = valid.redactedParams,
                    startedAtMonoMs = startedAt,
                    phase = SessionPhase.AWAITING_CONFIRMATION,
                    confirmExpiresAtMonoMs = expiresAt,
                )
                val cancelledDuringSetup = synchronized(stateLock) {
                    if (turnId != null && turnId in cancelledTurnIds) {
                        true
                    } else {
                        sessionsByProposalId[proposal.id] = session
                        session.expiryJob = scope.launch(workerDispatcher) {
                            delay(confirmationTimeoutMs)
                            onConfirmationTimeout(proposal.id)
                        }
                        false
                    }
                }
                if (cancelledDuringSetup) {
                    publishReceipt(
                        proposal = proposal,
                        redactedParams = valid.redactedParams,
                        fence = gateDecision.fence,
                        startedAtMonoMs = startedAt,
                        outcome = ReceiptOutcome.STOPPED,
                        proofBn = null,
                        failureReasonBn = REASON_STOPPED_BEFORE_START_BN,
                        turnId = turnId,
                        journeyKind = "TOOL_STOPPED_PRE_CONFIRM",
                    )
                    return
                }
                val summaryBn = definition.confirmationSummaryProvider(proposal.params)
                journeyLog.record(
                    JourneyEntry(
                        monotonicMs = startedAt,
                        turnId = turnId,
                        kind = "TOOL_CONFIRMATION_REQUESTED",
                        detail = "tool=${definition.name} fence=${gateDecision.fence.name} source=${proposal.source.name}",
                    ),
                )
                eventBus.publish(
                    JarvisEvent.ConfirmationRequested(
                        proposalId = proposal.id,
                        fence = gateDecision.fence,
                        summaryBn = summaryBn,
                        expiresAtMonoMs = expiresAt,
                    ),
                    turnId = turnId,
                )
            }

            is FenceDecision.ExecuteDirectly -> {
                val session = ProposalSession(
                    proposal = proposal,
                    turnId = turnId,
                    definition = definition,
                    fence = gateDecision.fence,
                    redactedParams = valid.redactedParams,
                    startedAtMonoMs = startedAt,
                    phase = SessionPhase.EXECUTING,
                )
                val racedCancel = synchronized(stateLock) {
                    if (turnId != null && turnId in cancelledTurnIds) {
                        true
                    } else {
                        sessionsByProposalId[proposal.id] = session
                        false
                    }
                }
                if (racedCancel) {
                    publishReceipt(
                        proposal = proposal,
                        redactedParams = valid.redactedParams,
                        fence = gateDecision.fence,
                        startedAtMonoMs = startedAt,
                        outcome = ReceiptOutcome.STOPPED,
                        proofBn = null,
                        failureReasonBn = REASON_STOPPED_BEFORE_START_BN,
                        turnId = turnId,
                        journeyKind = "TOOL_STOPPED_PRE_EXEC",
                    )
                } else {
                    launchToolExecution(session)
                }
            }
        }
    }

    private fun handleConfirmationGranted(proposalId: String, method: ConfirmationMethod) {
        val now = monotonicClockMs()
        val sessionToRun: ProposalSession?
        var shouldExpireNow = false

        synchronized(stateLock) {
            val session = sessionsByProposalId[proposalId] ?: return
            if (session.phase != SessionPhase.AWAITING_CONFIRMATION) {
                return
            }
            if (session.fence == FenceLevel.RED && method != ConfirmationMethod.TAP) {
                // RED fence strictly requires finger TAP; voice grant is rejected/ignored
                return
            }
            if (now >= session.confirmExpiresAtMonoMs) {
                session.expiryJob?.cancel()
                session.expiryJob = null
                session.phase = SessionPhase.TERMINAL_EMITTED
                sessionsByProposalId.remove(proposalId)
                sessionToRun = session
                shouldExpireNow = true
            } else {
                session.expiryJob?.cancel()
                session.expiryJob = null
                session.phase = SessionPhase.EXECUTING
                sessionToRun = session
            }
        }

        if (shouldExpireNow && sessionToRun != null) {
            eventBus.publish(
                JarvisEvent.ConfirmationDenied(proposalId, DenialReason.TIMEOUT),
                turnId = sessionToRun.turnId,
            )
            publishReceipt(
                proposal = sessionToRun.proposal,
                redactedParams = sessionToRun.redactedParams,
                fence = sessionToRun.fence,
                startedAtMonoMs = sessionToRun.startedAtMonoMs,
                outcome = ReceiptOutcome.EXPIRED,
                proofBn = null,
                failureReasonBn = REASON_CONFIRM_EXPIRED_BN,
                turnId = sessionToRun.turnId,
                journeyKind = "TOOL_CONFIRM_EXPIRED",
            )
            return
        }

        if (sessionToRun != null) {
            launchToolExecution(sessionToRun)
        }
    }

    private fun handleConfirmationUserDenied(proposalId: String) {
        val deniedSession: ProposalSession?
        synchronized(stateLock) {
            val session = sessionsByProposalId[proposalId] ?: return
            if (session.phase != SessionPhase.AWAITING_CONFIRMATION) {
                return
            }
            session.expiryJob?.cancel()
            session.expiryJob = null
            session.phase = SessionPhase.TERMINAL_EMITTED
            sessionsByProposalId.remove(proposalId)
            deniedSession = session
        }

        if (deniedSession != null) {
            publishReceipt(
                proposal = deniedSession.proposal,
                redactedParams = deniedSession.redactedParams,
                fence = deniedSession.fence,
                startedAtMonoMs = deniedSession.startedAtMonoMs,
                outcome = ReceiptOutcome.REFUSED,
                proofBn = null,
                failureReasonBn = REASON_CONFIRM_DENIED_USER_BN,
                turnId = deniedSession.turnId,
                journeyKind = "TOOL_CONFIRM_DENIED_USER",
            )
        }
    }

    private fun onConfirmationTimeout(proposalId: String) {
        val expiredSession: ProposalSession?
        synchronized(stateLock) {
            val session = sessionsByProposalId[proposalId] ?: return
            if (session.phase != SessionPhase.AWAITING_CONFIRMATION) {
                return
            }
            session.expiryJob = null
            session.phase = SessionPhase.TERMINAL_EMITTED
            sessionsByProposalId.remove(proposalId)
            expiredSession = session
        }

        if (expiredSession != null) {
            eventBus.publish(
                JarvisEvent.ConfirmationDenied(proposalId, DenialReason.TIMEOUT),
                turnId = expiredSession.turnId,
            )
            publishReceipt(
                proposal = expiredSession.proposal,
                redactedParams = expiredSession.redactedParams,
                fence = expiredSession.fence,
                startedAtMonoMs = expiredSession.startedAtMonoMs,
                outcome = ReceiptOutcome.EXPIRED,
                proofBn = null,
                failureReasonBn = REASON_CONFIRM_EXPIRED_BN,
                turnId = expiredSession.turnId,
                journeyKind = "TOOL_CONFIRM_EXPIRED",
            )
        }
    }

    private fun onHeldTimeout(proposalId: String) {
        val expiredSession: ProposalSession?
        synchronized(stateLock) {
            val session = sessionsByProposalId[proposalId] ?: return
            if (session.phase != SessionPhase.HELD_LOCKED) {
                return
            }
            heldQueue.remove(session)
            session.expiryJob = null
            session.phase = SessionPhase.TERMINAL_EMITTED
            sessionsByProposalId.remove(proposalId)
            expiredSession = session
        }

        if (expiredSession != null) {
            publishReceipt(
                proposal = expiredSession.proposal,
                redactedParams = expiredSession.redactedParams,
                fence = expiredSession.fence,
                startedAtMonoMs = expiredSession.startedAtMonoMs,
                outcome = ReceiptOutcome.EXPIRED,
                proofBn = null,
                failureReasonBn = REASON_HELD_EXPIRED_BN,
                turnId = expiredSession.turnId,
                journeyKind = "TOOL_HELD_EXPIRED",
            )
        }
    }

    private fun launchToolExecution(session: ProposalSession) {
        val job = scope.launch(workerDispatcher) {
            runSessionWork(session)
        }
        synchronized(stateLock) {
            if (session.phase == SessionPhase.EXECUTING) {
                session.workerJob = job
            } else {
                job.cancel()
            }
        }
    }

    private suspend fun runSessionWork(session: ProposalSession) {
        synchronized(stateLock) {
            if (session.phase != SessionPhase.EXECUTING) {
                return
            }
        }

        val lockedNow = runCatching { phoneAdapter.isDeviceLocked() }.getOrDefault(false)
        if (lockedNow) {
            when (session.definition.lockBehavior) {
                LockBehavior.EXECUTE_WHEN_LOCKED -> Unit

                LockBehavior.REFUSE_WHEN_LOCKED -> {
                    val emit = synchronized(stateLock) {
                        if (session.phase != SessionPhase.EXECUTING) {
                            false
                        } else {
                            session.phase = SessionPhase.TERMINAL_EMITTED
                            sessionsByProposalId.remove(session.proposal.id)
                            true
                        }
                    }
                    if (emit) {
                        publishReceipt(
                            proposal = session.proposal,
                            redactedParams = session.redactedParams,
                            fence = session.fence,
                            startedAtMonoMs = session.startedAtMonoMs,
                            outcome = ReceiptOutcome.REFUSED,
                            proofBn = null,
                            failureReasonBn = REASON_REFUSED_WHILE_LOCKED_BN,
                            turnId = session.turnId,
                            journeyKind = "TOOL_REFUSED_LOCKED",
                        )
                    }
                    return
                }

                LockBehavior.HOLD_WHEN_LOCKED -> {
                    val now = monotonicClockMs()
                    var queued = false
                    var queueFull = false
                    synchronized(stateLock) {
                        if (session.phase != SessionPhase.EXECUTING) {
                            return@synchronized
                        }
                        if (heldQueue.size >= maxHeldQueueSize) {
                            session.phase = SessionPhase.TERMINAL_EMITTED
                            sessionsByProposalId.remove(session.proposal.id)
                            queueFull = true
                        } else {
                            session.phase = SessionPhase.HELD_LOCKED
                            session.heldExpiresAtMonoMs = now + heldLockedTimeoutMs
                            heldQueue.addLast(session)
                            session.expiryJob = scope.launch(workerDispatcher) {
                                delay(heldLockedTimeoutMs)
                                onHeldTimeout(session.proposal.id)
                            }
                            queued = true
                        }
                    }
                    if (queueFull) {
                        publishReceipt(
                            proposal = session.proposal,
                            redactedParams = session.redactedParams,
                            fence = session.fence,
                            startedAtMonoMs = session.startedAtMonoMs,
                            outcome = ReceiptOutcome.REFUSED,
                            proofBn = null,
                            failureReasonBn = REASON_HELD_QUEUE_FULL_BN,
                            turnId = session.turnId,
                            journeyKind = "TOOL_HELD_QUEUE_FULL",
                        )
                        return
                    }
                    if (queued) {
                        publishReceipt(
                            proposal = session.proposal,
                            redactedParams = session.redactedParams,
                            fence = session.fence,
                            startedAtMonoMs = session.startedAtMonoMs,
                            outcome = ReceiptOutcome.HELD_LOCKED,
                            proofBn = PROOF_HELD_LOCKED_BN,
                            failureReasonBn = null,
                            turnId = session.turnId,
                            journeyKind = "TOOL_HELD_LOCKED",
                        )
                        return
                    }
                    return
                }
            }
        }

        val execContext = object : ToolExecutionContext {
            override fun markIrreversibleStepDispatched() {
                synchronized(stateLock) {
                    session.irreversibleStepDispatched = true
                }
            }
        }

        val outcome = try {
            session.definition.handler.execute(session.proposal.params, execContext)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ToolExecutionOutcome.Failed("কাজটি চালানোর সময় ত্রুটি হয়েছে: ${t.message ?: t::class.java.simpleName}")
        }

        val canEmit = synchronized(stateLock) {
            if (session.phase != SessionPhase.EXECUTING) {
                false
            } else {
                session.phase = SessionPhase.TERMINAL_EMITTED
                sessionsByProposalId.remove(session.proposal.id)
                true
            }
        }
        if (!canEmit) {
            return
        }

        when (outcome) {
            is ToolExecutionOutcome.Verified -> publishReceipt(
                proposal = session.proposal,
                redactedParams = session.redactedParams,
                fence = session.fence,
                startedAtMonoMs = session.startedAtMonoMs,
                outcome = ReceiptOutcome.VERIFIED,
                proofBn = outcome.proofBn,
                failureReasonBn = null,
                turnId = session.turnId,
                journeyKind = "TOOL_VERIFIED",
            )

            is ToolExecutionOutcome.Unverified -> publishReceipt(
                proposal = session.proposal,
                redactedParams = session.redactedParams,
                fence = session.fence,
                startedAtMonoMs = session.startedAtMonoMs,
                outcome = ReceiptOutcome.UNVERIFIED,
                proofBn = outcome.proofBn,
                failureReasonBn = null,
                turnId = session.turnId,
                journeyKind = "TOOL_UNVERIFIED",
            )

            is ToolExecutionOutcome.Failed -> publishReceipt(
                proposal = session.proposal,
                redactedParams = session.redactedParams,
                fence = session.fence,
                startedAtMonoMs = session.startedAtMonoMs,
                outcome = ReceiptOutcome.FAILED,
                proofBn = null,
                failureReasonBn = outcome.reasonBn,
                turnId = session.turnId,
                journeyKind = "TOOL_FAILED",
            )

            is ToolExecutionOutcome.Refused -> publishReceipt(
                proposal = session.proposal,
                redactedParams = session.redactedParams,
                fence = session.fence,
                startedAtMonoMs = session.startedAtMonoMs,
                outcome = ReceiptOutcome.REFUSED,
                proofBn = null,
                failureReasonBn = outcome.reasonBn,
                turnId = session.turnId,
                journeyKind = "TOOL_REFUSED",
            )
        }
    }

    private fun cancelTurnSessions(turnId: String, reasonTag: String) {
        val toStop = mutableListOf<Pair<ProposalSession, SessionPhase>>()
        synchronized(stateLock) {
            rememberCancelledTurnLocked(turnId)
            val iterator = sessionsByProposalId.entries.iterator()
            while (iterator.hasNext()) {
                val (_, session) = iterator.next()
                if (session.turnId == turnId && session.phase != SessionPhase.TERMINAL_EMITTED) {
                    val prevPhase = session.phase
                    session.phase = SessionPhase.TERMINAL_EMITTED
                    session.expiryJob?.cancel()
                    session.workerJob?.cancel()
                    heldQueue.remove(session)
                    iterator.remove()
                    toStop += session to prevPhase
                }
            }
        }
        emitStoppedReceipts(toStop, reasonTag)
    }

    private fun cancelAllActiveSessions(reasonTag: String) {
        val toStop = mutableListOf<Pair<ProposalSession, SessionPhase>>()
        synchronized(stateLock) {
            val iterator = sessionsByProposalId.entries.iterator()
            while (iterator.hasNext()) {
                val (_, session) = iterator.next()
                if (session.phase != SessionPhase.TERMINAL_EMITTED) {
                    session.turnId?.let(::rememberCancelledTurnLocked)
                    val prevPhase = session.phase
                    session.phase = SessionPhase.TERMINAL_EMITTED
                    session.expiryJob?.cancel()
                    session.workerJob?.cancel()
                    heldQueue.remove(session)
                    iterator.remove()
                    toStop += session to prevPhase
                }
            }
        }
        emitStoppedReceipts(toStop, reasonTag)
    }

    private fun emitStoppedReceipts(
        toStop: List<Pair<ProposalSession, SessionPhase>>,
        reasonTag: String,
    ) {
        for ((session, prevPhase) in toStop) {
            val reasonBn = when {
                session.irreversibleStepDispatched -> REASON_STOPPED_IRREVERSIBLE_BN
                prevPhase == SessionPhase.AWAITING_CONFIRMATION -> REASON_STOPPED_CONFIRMING_BN
                prevPhase == SessionPhase.HELD_LOCKED -> REASON_STOPPED_HELD_BN
                else -> REASON_STOPPED_RUNNING_BN
            }
            publishReceipt(
                proposal = session.proposal,
                redactedParams = session.redactedParams,
                fence = session.fence,
                startedAtMonoMs = session.startedAtMonoMs,
                outcome = ReceiptOutcome.STOPPED,
                proofBn = null,
                failureReasonBn = reasonBn,
                turnId = session.turnId,
                journeyKind = "TOOL_STOPPED_$reasonTag",
            )
        }
    }

    private fun publishReceipt(
        proposal: ToolProposal,
        redactedParams: Map<String, String>,
        fence: FenceLevel,
        startedAtMonoMs: Long,
        outcome: ReceiptOutcome,
        proofBn: String?,
        failureReasonBn: String?,
        turnId: String?,
        journeyKind: String,
    ) {
        val endedAt = monotonicClockMs().coerceAtLeast(startedAtMonoMs)
        val receipt = ActionReceipt(
            proposalId = proposal.id,
            tool = proposal.tool,
            redactedParams = redactedParams,
            fence = fence,
            source = proposal.source,
            onlineProvider = proposal.onlineProvider,
            startedAtMonoMs = startedAtMonoMs,
            endedAtMonoMs = endedAt,
            outcome = outcome,
            proofBn = proofBn,
            failureReasonBn = failureReasonBn,
        )
        if (proposal.source == ProposalSource.ONLINE && proposal.onlineProvider != null) {
            onlineActionLogSink?.record(
                OnlineActionLogEntry(
                    proposalId = proposal.id,
                    provider = proposal.onlineProvider,
                    tool = proposal.tool,
                    fence = fence,
                    outcome = outcome,
                    monotonicMs = endedAt,
                ),
            )
        }
        val paramsLog = ToolParamRedactor.formatSafeLogParams(proposal.tool, redactedParams)
        journeyLog.record(
            JourneyEntry(
                monotonicMs = endedAt,
                turnId = turnId,
                kind = journeyKind,
                detail = "tool=${proposal.tool} fence=${fence.name} source=${proposal.source.name} outcome=${outcome.name} params=$paramsLog",
            ),
        )
        synchronized(stateLock) { receiptWaiters.remove(receipt.proposalId) }?.complete(receipt)
        eventBus.publish(JarvisEvent.ToolFinished(receipt), turnId = turnId)
    }

    private fun rememberCancelledTurnLocked(turnId: String) {
        if (cancelledTurnIds.size >= MAX_TRACKED_IDS) {
            val eldest = cancelledTurnIds.firstOrNull()
            if (eldest != null) {
                cancelledTurnIds.remove(eldest)
            }
        }
        cancelledTurnIds.add(turnId)
    }

    private fun rememberProcessedProposalLocked(proposalId: String) {
        if (processedProposalIds.size >= MAX_PROCESSED_PROPOSALS) {
            val eldest = processedProposalIds.firstOrNull()
            if (eldest != null) {
                processedProposalIds.remove(eldest)
            }
        }
        processedProposalIds.add(proposalId)
    }

    companion object {
        const val DEFAULT_CONFIRMATION_TIMEOUT_MS = 30_000L
        const val DEFAULT_HELD_LOCKED_TIMEOUT_MS = 60_000L
        const val DEFAULT_MAX_HELD_QUEUE_SIZE = 3

        private const val MAX_TRACKED_IDS = 256
        private const val MAX_PROCESSED_PROPOSALS = 2048

        const val PROOF_HELD_LOCKED_BN =
            "ফোন লক আছে; ৬০ সেকেন্ডের মধ্যে আনলক করলে কাজটি চালানো হবে।"
        const val REASON_HELD_EXPIRED_BN =
            "৬০ সেকেন্ডের মধ্যে ফোন আনলক না হওয়ায় অপেক্ষমাণ কাজটির সময় শেষ হয়েছে।"
        const val REASON_HELD_QUEUE_FULL_BN =
            "লক থাকা অবস্থায় একসাথে সর্বোচ্চ ৩টি কাজ অপেক্ষায় রাখা যায়; নতুন কাজটি গ্রহণ করা হয়নি।"
        const val REASON_REFUSED_WHILE_LOCKED_BN =
            "ফোন লক থাকা অবস্থায় অ্যাপ খোলা যাবে না; আগে ফোন আনলক করুন।"
        const val REASON_CONFIRM_DENIED_USER_BN =
            "ব্যবহারকারীর অনুমতি না পাওয়ায় কাজটি বাতিল করা হয়েছে।"
        const val REASON_CONFIRM_EXPIRED_BN =
            "৩০ সেকেন্ডের মধ্যে অনুমতি না পাওয়ায় কাজটির সময় শেষ হয়েছে।"
        const val REASON_STOPPED_BEFORE_START_BN =
            "কাজ শুরু হওয়ার আগেই ব্যবহারকারীর নির্দেশে থামানো হয়েছে।"
        const val REASON_STOPPED_CONFIRMING_BN =
            "অনুমোদন অপেক্ষমাণ অবস্থায় কাজটি থামানো হয়েছে।"
        const val REASON_STOPPED_HELD_BN =
            "অপেক্ষমাণ কাজটি ব্যবহারকারীর নির্দেশে থামানো হয়েছে।"
        const val REASON_STOPPED_RUNNING_BN =
            "কাজটি চলাকালীন ব্যবহারকারীর নির্দেশে থামানো হয়েছে।"
        const val REASON_STOPPED_IRREVERSIBLE_BN =
            "কাজটির নির্দেশ ইতিমধ্যে পাঠানো হয়ে গিয়েছিল, তাই তা ফেরানো যায়নি; বাকি প্রক্রিয়া থামানো হয়েছে।"
    }
}
