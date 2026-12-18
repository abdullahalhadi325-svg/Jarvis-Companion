package com.hadi.jarvis.companion.core

/**
 * Shared immutable events, tool contracts, routing tiers, and safety fences
 * that connect Jarvis Companion modules without direct cross-module coupling.
 */
sealed class JarvisEvent {
    data object TalkTriggered : JarvisEvent()
    data object StopTriggered : JarvisEvent()
    data class TranscriptReady(val text: String) : JarvisEvent()
    data class TierSelected(val tier: BrainTier) : JarvisEvent()
    data class ToolProposed(val proposal: ToolProposal, val fence: FenceLevel) : JarvisEvent()
    data class ToolCompleted(val result: ToolResult) : JarvisEvent()
    data class SpeechStarted(val utterance: String) : JarvisEvent()
    data object SpeechFinished : JarvisEvent()
    data class FaultOccurred(val message: String) : JarvisEvent()
    data object Reset : JarvisEvent()
}

data class ToolProposal(
    val tool: String,
    val params: Map<String, String>,
    val reason: String,
)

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
