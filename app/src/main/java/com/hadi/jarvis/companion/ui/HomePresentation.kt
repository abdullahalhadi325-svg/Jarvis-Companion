package com.hadi.jarvis.companion.ui

import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.core.ActionReceipt
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.ReceiptOutcome
import com.hadi.jarvis.companion.orb.OrbVisualState
import java.util.Locale

data class HomeStatePresentation(
    val label: String,
    val orbVisualState: OrbVisualState,
    val isActive: Boolean,
    val isError: Boolean,
)

data class ReceiptCardPresentation(
    val proposalId: String,
    val outcomeLabel: String,
    val toolName: String,
    val fenceLabel: String,
    val bodyBn: String,
    val isFailureStyle: Boolean,
    val isUnverified: Boolean,
)

data class ConfirmationCardPresentation(
    val proposalId: String,
    val title: String,
    val summaryBn: String,
    val fenceLabel: String,
    val remainingSeconds: Int,
    val allowLabel: String,
    val cancelLabel: String,
)

data class StorageNoticePresentation(
    val summaryText: String,
    val isLowStorage: Boolean,
    val lowStorageWarning: String?,
)

data class HomeTextTemplates(
    val appTitle: String = "Jarvis Companion",
    val modelsAction: String = "Models",
    val diagnosticsAction: String = "Diagnostics",
    val settingsAction: String = "Settings",
    val talkAction: String = "Talk",
    val stopAction: String = "Stop",
    val commandHint: String = "Type a command",
    val sendAction: String = "Send",
    val stateIdle: String = "Idle",
    val stateListening: String = "Listening",
    val stateThinking: String = "Thinking",
    val stateWorking: String = "Working",
    val stateConfirming: String = "Confirming",
    val stateSpeaking: String = "Speaking",
    val stateErrorPrefix: String = "Error",
    val outcomeVerified: String = "Verified",
    val outcomeUnverified: String = "Unverified",
    val outcomeFailed: String = "Failed",
    val outcomeRefused: String = "Refused",
    val outcomeStopped: String = "Stopped",
    val outcomeHeldLocked: String = "Held while locked",
    val outcomeExpired: String = "Expired",
    val confirmationTitle: String = "Confirmation required",
    val confirmationAllow: String = "Allow",
    val confirmationCancel: String = "Cancel",
    val micGranted: String = "Microphone: Granted",
    val micNotGranted: String = "Microphone: Not granted",
    val lowStorageWarning: String = "Low storage: less than 500 MB free",
)

object HomePresentation {

    const val LOW_STORAGE_THRESHOLD_BYTES: Long = 500L * 1024L * 1024L

    fun describeState(
        state: JarvisState,
        text: HomeTextTemplates = HomeTextTemplates(),
    ): HomeStatePresentation {
        val label = when (state) {
            JarvisState.Idle -> text.stateIdle
            JarvisState.Listening -> text.stateListening
            JarvisState.Thinking -> text.stateThinking
            JarvisState.Working -> text.stateWorking
            JarvisState.Confirming -> text.stateConfirming
            JarvisState.Speaking -> text.stateSpeaking
            is JarvisState.Error -> "${text.stateErrorPrefix}: ${state.message}"
        }
        val active = when (state) {
            JarvisState.Listening,
            JarvisState.Thinking,
            JarvisState.Working,
            JarvisState.Confirming,
            JarvisState.Speaking,
            -> true

            JarvisState.Idle,
            is JarvisState.Error,
            -> false
        }
        return HomeStatePresentation(
            label = label,
            orbVisualState = mapJarvisStateToOrbVisualState(state),
            isActive = active,
            isError = state is JarvisState.Error,
        )
    }

    fun buildReceiptCard(
        receipt: ActionReceipt?,
        text: HomeTextTemplates = HomeTextTemplates(),
    ): ReceiptCardPresentation? {
        if (receipt == null) return null
        val outcomeLabel = when (receipt.outcome) {
            ReceiptOutcome.VERIFIED -> text.outcomeVerified
            ReceiptOutcome.UNVERIFIED -> text.outcomeUnverified
            ReceiptOutcome.FAILED -> text.outcomeFailed
            ReceiptOutcome.REFUSED -> text.outcomeRefused
            ReceiptOutcome.STOPPED -> text.outcomeStopped
            ReceiptOutcome.HELD_LOCKED -> text.outcomeHeldLocked
            ReceiptOutcome.EXPIRED -> text.outcomeExpired
        }
        val bodyBn = receipt.proofBn ?: receipt.failureReasonBn ?: ""
        val isFailureStyle = receipt.outcome == ReceiptOutcome.FAILED ||
            receipt.outcome == ReceiptOutcome.REFUSED
        return ReceiptCardPresentation(
            proposalId = receipt.proposalId,
            outcomeLabel = outcomeLabel,
            toolName = receipt.tool,
            fenceLabel = receipt.fence.name,
            bodyBn = bodyBn,
            isFailureStyle = isFailureStyle,
            isUnverified = receipt.outcome == ReceiptOutcome.UNVERIFIED,
        )
    }

    fun buildConfirmationCard(
        prompt: ConfirmationPromptUi?,
        currentMonoMs: Long,
        text: HomeTextTemplates = HomeTextTemplates(),
    ): ConfirmationCardPresentation? {
        if (prompt == null) return null
        val remainingMs = (prompt.expiresAtMonoMs - currentMonoMs).coerceAtLeast(0L)
        val remainingSeconds = ((remainingMs + 999L) / 1000L).toInt()
        return ConfirmationCardPresentation(
            proposalId = prompt.proposalId,
            title = text.confirmationTitle,
            summaryBn = prompt.summaryBn,
            fenceLabel = prompt.fence.name,
            remainingSeconds = remainingSeconds,
            allowLabel = text.confirmationAllow,
            cancelLabel = text.confirmationCancel,
        )
    }

    fun permissionText(
        hasRecordPermission: Boolean,
        text: HomeTextTemplates = HomeTextTemplates(),
    ): String = if (hasRecordPermission) text.micGranted else text.micNotGranted

    fun formatStorageNotice(
        freeBytes: Long?,
        appSizeBytes: Long?,
        text: HomeTextTemplates = HomeTextTemplates(),
    ): StorageNoticePresentation {
        val freeLabel = freeBytes?.let(::formatBytes) ?: "unavailable"
        val appLabel = appSizeBytes?.let(::formatBytes) ?: "unavailable"
        val isLow = freeBytes != null && freeBytes < LOW_STORAGE_THRESHOLD_BYTES
        return StorageNoticePresentation(
            summaryText = "Storage: $freeLabel free · App $appLabel",
            isLowStorage = isLow,
            lowStorageWarning = if (isLow) text.lowStorageWarning else null,
        )
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            safe >= gb -> String.format(Locale.US, "%.1f GB", safe / gb)
            safe >= mb -> String.format(Locale.US, "%.1f MB", safe / mb)
            safe >= kb -> String.format(Locale.US, "%.0f KB", safe / kb)
            else -> "$safe B"
        }
    }

    fun submitTypedCommand(
        rawInput: String,
        onSend: (String) -> Unit,
    ): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return rawInput
        }
        onSend(trimmed)
        return ""
    }

    fun isSendEnabled(rawInput: String): Boolean = rawInput.isNotBlank()
}
