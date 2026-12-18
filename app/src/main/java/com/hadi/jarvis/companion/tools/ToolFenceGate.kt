package com.hadi.jarvis.companion.tools

import com.hadi.jarvis.companion.core.FenceLevel

sealed class FenceDecision {
    data class ExecuteDirectly(val fence: FenceLevel) : FenceDecision()
    data class RequireConfirmation(val fence: FenceLevel) : FenceDecision()
    data class DenyRedTool(val fence: FenceLevel, val reasonBn: String) : FenceDecision()
}

/**
 * Computes the safety gate decision solely from the trusted [ToolDefinition] in the executor registry.
 * Never trusts claimed fences from proposals and never produces a success outcome on its own.
 */
class ToolFenceGate {
    fun requiresFingerApproval(fence: FenceLevel): Boolean = fence == FenceLevel.RED

    fun requiresConfirmation(fence: FenceLevel): Boolean =
        fence == FenceLevel.CONFIRM || fence == FenceLevel.RED

    fun evaluate(definition: ToolDefinition): FenceDecision = when (definition.fence) {
        FenceLevel.SAFE -> FenceDecision.ExecuteDirectly(FenceLevel.SAFE)
        FenceLevel.CONFIRM -> FenceDecision.RequireConfirmation(FenceLevel.CONFIRM)
        FenceLevel.RED -> FenceDecision.DenyRedTool(
            fence = FenceLevel.RED,
            reasonBn = "উচ্চ-ঝুঁকির কাজ (${definition.name}) এই ধাপে অনুমতি ছাড়া বা স্বয়ংক্রিয়ভাবে চালানো নিষিদ্ধ।",
        )
    }
}
