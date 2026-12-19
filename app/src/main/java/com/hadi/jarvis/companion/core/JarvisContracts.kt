package com.hadi.jarvis.companion.core

/**
 * Shared immutable events, tool contracts, routing tiers, and safety fences
 * that connect Jarvis Companion modules without direct cross-module coupling.
 */
sealed class JarvisEvent {
    data object TalkTriggered : JarvisEvent()
    data object StopTriggered : JarvisEvent()
    data class PartialTranscript(val text: String) : JarvisEvent()
    data class TranscriptReady(val text: String) : JarvisEvent()
    data object StillThinking : JarvisEvent()
    data class TurnCancelled(val reason: CancelReason) : JarvisEvent()
    data class TierSelected(val tier: BrainTier) : JarvisEvent()
    data class ToolProposed(val proposal: ToolProposal, val fence: FenceLevel) : JarvisEvent()
    data class ClarificationRequested(
        val textBn: String,
        val kind: ClarificationKind,
    ) : JarvisEvent()
    data class DirectReplyReady(
        val textBn: String,
        val source: ProposalSource = ProposalSource.L0,
    ) : JarvisEvent()
    data class ConfirmationRequested(
        val proposalId: String,
        val fence: FenceLevel,
        val summaryBn: String,
        val expiresAtMonoMs: Long,
    ) : JarvisEvent()
    data class ConfirmationGranted(
        val proposalId: String,
        val method: ConfirmationMethod,
    ) : JarvisEvent()
    data class ConfirmationDenied(
        val proposalId: String,
        val reason: DenialReason,
    ) : JarvisEvent()
    data class ToolFinished(val receipt: ActionReceipt) : JarvisEvent()
    // Deprecated: kept for compatibility; from P1-A on, nothing emits it and ToolFinished(receipt) is the only completion truth.
    data class ToolCompleted(val result: ToolResult) : JarvisEvent()
    data class SpeechStarted(val utterance: String) : JarvisEvent()
    data object SpeechFinished : JarvisEvent()
    data class CaptionChanged(val textBn: String) : JarvisEvent()
    data class VoiceLevelChanged(val level: Float) : JarvisEvent()
    data class AudioFailed(val reasonBn: String) : JarvisEvent()
    data class FaultOccurred(val message: String) : JarvisEvent()
    data object Reset : JarvisEvent()
}

enum class CancelReason {
    STOP,
    REPLACED,
    TIMEOUT,
}

enum class ClarificationKind {
    AMBIGUOUS,
    NO_MATCH,
}

enum class ConfirmationMethod {
    VOICE,
    TAP,
}

enum class DenialReason {
    USER,
    TIMEOUT,
}

enum class ProposalSource {
    L0,
    SLM_ROUTER,
    LOCAL_LLM,
    ONLINE,
    CLAUDE,
    USER_UI,
    SYSTEM,
}

enum class ReceiptOutcome {
    VERIFIED,
    UNVERIFIED,
    FAILED,
    REFUSED,
    STOPPED,
    HELD_LOCKED,
    EXPIRED,
}

enum class OnlineProvider {
    GEMINI,
    OPENROUTER,
    GROQ,
}

enum class ProposalOrigin {
    USER_INSTRUCTION,
    EXTERNAL_CONTENT,
    STANDING_RULE,
    SYSTEM,
}

enum class SegmentTag {
    USER,
    CONTEXT,
    EXTERNAL,
}

data class TaggedSegment(
    val tag: SegmentTag,
    val content: String,
)

data class ToolProposal(
    val id: String,
    val tool: String,
    val params: Map<String, String>,
    val reason: String,
    val source: ProposalSource,
    val onlineProvider: OnlineProvider?,
    val origin: ProposalOrigin,
)

data class ActionReceipt(
    val proposalId: String,
    val tool: String,
    val redactedParams: Map<String, String>,
    val fence: FenceLevel,
    val source: ProposalSource,
    val startedAtMonoMs: Long,
    val endedAtMonoMs: Long,
    val outcome: ReceiptOutcome,
    val proofBn: String?,
    val failureReasonBn: String?,
    val onlineProvider: OnlineProvider? = null,
)

data class BusEnvelope(
    val event: JarvisEvent,
    val sequence: Long,
    val monotonicMs: Long,
    val turnId: String?,
)

interface EventBus {
    fun publish(event: JarvisEvent, turnId: String? = null)
    fun subscribe(handler: (BusEnvelope) -> Unit): AutoCloseable
}

data class JourneyEntry(
    val monotonicMs: Long,
    val turnId: String?,
    val kind: String,
    val detail: String,
)

interface JourneyLogSink {
    fun record(entry: JourneyEntry)
}

interface OnlineToolPolicy {
    fun isToolEnabled(provider: OnlineProvider, tool: String): Boolean
}

data class OnlineActionLogEntry(
    val proposalId: String,
    val provider: OnlineProvider,
    val tool: String,
    val fence: FenceLevel,
    val outcome: ReceiptOutcome,
    val monotonicMs: Long,
)

interface OnlineActionLogSink {
    fun record(entry: OnlineActionLogEntry)
}

data class ProviderAvailabilitySnapshot(
    val provider: OnlineProvider,
    val hasUsableKey: Boolean,
    val keyRejected: Boolean,
    val cooldownRemainingMs: Long,
)

data class OnlineAvailabilitySnapshot(
    val masterEnabled: Boolean,
    val providers: Map<OnlineProvider, ProviderAvailabilitySnapshot>,
    val internetKnown: Boolean? = null,
) {
    fun anyProviderEligible(): Boolean =
        masterEnabled && providers.values.any { it.hasUsableKey && !it.keyRejected && it.cooldownRemainingMs <= 0L }
}

interface OnlineAvailability {
    fun snapshot(): OnlineAvailabilitySnapshot
}

data class OnlineTurnRequest(
    val turnId: String,
    val userInstruction: String,
    val taggedContextSegments: List<TaggedSegment>,
    val isSensitive: Boolean,
    val requiresToolSupport: Boolean = false,
    val requiresStreaming: Boolean = true,
    val userDerivedIntentTool: String? = null,
)

sealed class OnlineTurnResult {
    data class Answered(
        val provider: OnlineProvider,
        val modelId: String,
        val fullText: String,
        val firstTokenLatencyMs: Long?,
        val usedFailover: Boolean,
        val simulatedLimitProviders: Set<OnlineProvider> = emptySet(),
    ) : OnlineTurnResult()

    data class Failed(
        val reasonBn: String,
        val failureCode: String,
        val lastTriedProvider: OnlineProvider?,
    ) : OnlineTurnResult()

    data class Cancelled(
        val reason: CancelReason,
    ) : OnlineTurnResult()
}

interface OnlineBrainDriver {
    suspend fun executeTurn(
        request: OnlineTurnRequest,
        onProviderTrying: (provider: OnlineProvider, isFailover: Boolean, previousFailureBn: String?) -> Unit,
        onProviderChanged: (OnlineProvider) -> Unit,
        onTextDelta: (provider: OnlineProvider, delta: String, accumulatedText: String) -> Unit,
        onSentenceReady: (provider: OnlineProvider, sentence: String) -> Unit,
        onFinalStatusCaption: (String) -> Unit,
    ): OnlineTurnResult

    fun cancelTurn(turnId: String, reason: CancelReason)
}

sealed class ToolResult {
    data class Success(val proof: String) : ToolResult()
    data class Failure(val reason: String) : ToolResult()
}

enum class BrainTier {
    RULE,
    SLM_ROUTER,
    LOCAL_LLM,
    ONLINE,
    MUSE_OVERSIGHT,
}

/**
 * Safety gate for tool execution.
 * RED represents send, delete, or money actions that always require the owner's finger approval.
 */
enum class FenceLevel {
    SAFE,
    CONFIRM,
    RED,
}

// --- Mega Packet 3 (L3.0) Core Extension ---

enum class LayerId {
    PRAYER,
    ORGANIZER,
    NOTIFICATIONS,
    SCREEN_CONTROL,
    LEDGER,
    HEALTH,
    LOCATION,
    MEMORY,
    PROACTIVE,
    PHONE_DOCTOR,
    PAPER_READER,
    COMPANION_CHECKIN,
    EMERGENCY_THEFT,
    EMERGENCY_DANGER,
    REMOTE_CONTROL,
}

data class LayerState(
    val id: LayerId,
    val enabled: Boolean,
    val available: Boolean,
    val unavailableReason: String?,
)

interface LayerGate {
    fun state(id: LayerId): LayerState
    fun setEnabled(id: LayerId, enabled: Boolean)
    fun all(): List<LayerState>
}

enum class AuditKind {
    LAYER_CHANGE,
    TOOL_ACTION,
    REPLY_SENT,
    REPLY_HELD,
    REPLY_BLOCKED,
    SCREEN_STEP,
    RECYCLE_OP,
    VAULT_DELETE,
    PRIVACY_PAUSE,
    EMERGENCY_EVENT,
    REMOTE_REFUSED,
    CHECKIN_SKIPPED,
    CHECKIN_SENT,
}

data class AuditEntry(
    val id: String,
    val timeEpochMs: Long,
    val kind: AuditKind,
    val source: String,
    val summaryCode: String,
    val outcome: String,
)

interface AuditLog {
    fun record(entry: AuditEntry)
    fun recent(limit: Int, kind: AuditKind? = null): List<AuditEntry>
    fun deleteAll(confirmedTap: Boolean)
}

