package com.hadi.jarvis.companion.tools

import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.ToolProposal
import com.hadi.jarvis.companion.core.ToolResult

// README: tool execution with fences and receipts
class ToolFenceGate {
    fun requiresFingerApproval(fence: FenceLevel): Boolean = fence == FenceLevel.RED

    fun requiresConfirmation(fence: FenceLevel): Boolean =
        fence == FenceLevel.CONFIRM || fence == FenceLevel.RED

    fun evaluate(
        proposal: ToolProposal,
        fence: FenceLevel,
        ownerApproved: Boolean,
    ): ToolResult = when (fence) {
        FenceLevel.SAFE -> ToolResult.Success(
            proof = "Gate approval only (not an executed receipt) for ${proposal.tool} under $fence",
        )

        FenceLevel.CONFIRM -> if (ownerApproved) {
            ToolResult.Success(
                proof = "Gate approval only (not an executed receipt) for ${proposal.tool} under $fence",
            )
        } else {
            ToolResult.Failure(
                reason = "Owner confirmation required for CONFIRM action: ${proposal.tool}",
            )
        }

        FenceLevel.RED -> if (ownerApproved) {
            ToolResult.Success(
                proof = "Gate approval only (not an executed receipt) for ${proposal.tool} under $fence",
            )
        } else {
            ToolResult.Failure(
                reason = "Owner finger approval required for RED action: ${proposal.tool}",
            )
        }
    }
}
