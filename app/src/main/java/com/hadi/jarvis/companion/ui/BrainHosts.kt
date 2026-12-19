package com.hadi.jarvis.companion.ui

import android.net.Uri
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.OnlineProvider
import com.hadi.jarvis.companion.core.ReceiptOutcome
import kotlinx.coroutines.flow.StateFlow

data class BrainModelEntryUi(
    val id: String,
    val displayName: String,
    val roleLabel: String,
    val sizeBytes: Long,
    val license: String,
    val source: String,
    val phaseLabel: String,
    val isReady: Boolean,
    val isVerified: Boolean,
    val isResident: Boolean,
    val isBusy: Boolean,
    val progress: Float?,
    val failureReason: String?,
    val isActive: Boolean = false,
    val isActivating: Boolean = false,
    val isTesting: Boolean = false,
    val testNote: String? = null,
    val testFailed: Boolean = false,
)

data class DeviceProfileBannerUi(
    val tierLabel: String,
    val suggestionText: String,
    val show4GbLagWarning: Boolean,
    val storageConstrained: Boolean,
)

interface BrainModelsHost {
    val brainModels: StateFlow<List<BrainModelEntryUi>>
    val profileBanner: StateFlow<DeviceProfileBannerUi?>
    fun downloadBrainModel(id: String)
    fun importBrainModel(id: String, uri: Uri)
    fun deleteBrainModel(id: String)
    fun loadBrainModel(id: String)
    fun unloadBrainModels()
    fun verifyBrainModel(id: String) {}
    fun testBrainModel(id: String) {}
    fun cancelBrainModelTask(id: String) {}
    fun activateBrainModel(id: String) = loadBrainModel(id)
}

interface BrainModelsHostProvider {
    val brainModelsHost: BrainModelsHost
}

data class OnlineToolSwitchUi(
    val toolName: String,
    val fence: FenceLevel,
    val enabled: Boolean,
)

data class OnlineModelOptionUi(
    val id: String,
    val displayName: String,
    val supportsStreaming: Boolean,
    val supportsTools: Boolean,
)

data class OnlineProviderCardUi(
    val provider: OnlineProvider,
    val displayName: String,
    val hasKey: Boolean,
    val last4: String?,
    val keyRejected: Boolean,
    val cooldownRemainingSeconds: Long,
    val selectedModelId: String,
    val allowedModels: List<OnlineModelOptionUi>,
    val toolSwitches: List<OnlineToolSwitchUi>,
    val simulateLimitActive: Boolean,
    val privacyNote: String,
    val lastTestStatus: String?,
)

data class OnlineActionLogEntryUi(
    val proposalId: String,
    val provider: OnlineProvider,
    val tool: String,
    val fence: FenceLevel,
    val outcome: ReceiptOutcome,
    val timestampMs: Long,
)

data class OnlineBrainUiState(
    val masterEnabled: Boolean = true,
    val providers: List<OnlineProviderCardUi> = emptyList(),
    val actionLog: List<OnlineActionLogEntryUi> = emptyList(),
    val totalRefusals: Int = 0,
    val lastStatusCaptionBn: String = "",
    val lastAnsweringProvider: OnlineProvider? = null,
    val lastFirstTokenMs: Long? = null,
    val clipboardClearOfferProvider: OnlineProvider? = null,
)

interface OnlineBrainHost {
    val uiState: StateFlow<OnlineBrainUiState>
    fun setMasterEnabled(enabled: Boolean)
    fun saveKey(provider: OnlineProvider, keyChars: CharArray): Boolean
    fun dismissClipboardOffer()
    fun deleteKey(provider: OnlineProvider)
    fun testKey(provider: OnlineProvider)
    fun selectModel(provider: OnlineProvider, modelId: String)
    fun setToolSwitch(provider: OnlineProvider, toolName: String, enabled: Boolean)
    fun setSimulateLimit(provider: OnlineProvider, active: Boolean)
    fun clearActionLog()
}

interface OnlineBrainHostProvider {
    val onlineBrainHost: OnlineBrainHost
}

data class RouterDecisionUi(
    val monotonicMs: Long,
    val path: String,
    val reasonCode: String,
    val inputsSummary: String,
)

data class OfflineBrainDiagnosticUiState(
    val tierLabel: String = "Unknown",
    val totalRamMb: Long = 0L,
    val availableRamMb: Long = 0L,
    val cpuCores: Int = 0,
    val recommendedThreads: Int = 0,
    val freeStorageMb: Long = 0L,
    val thermalLabel: String = "Unknown",
    val isThermalProxy: Boolean = false,
    val processPssMb: Long = 0L,
    val warmSleepState: String = "WARM",
    val policyConstantsSummary: String = "",
    val models: List<BrainModelEntryUi> = emptyList(),
    val lastColdLoadMs: Long? = null,
    val recentDecisions: List<RouterDecisionUi> = emptyList(),
    val llmIsGenerating: Boolean = false,
    val llmLastFirstTokenMs: Long? = null,
    val llmLastTps: Float? = null,
    val onlineLastProvider: String = "None",
    val onlineLastFirstTokenMs: Long? = null,
    val onlineTotalAnswered: Int = 0,
    val onlineTotalFailovers: Int = 0,
    val sampleOutputLog: String = "",
    val benchmarkSummary: String = "",
    val nativeExerciseResult: String = "",
    val journeySnapshotLines: List<String> = emptyList(),
    val isRunningTask: Boolean = false,
)

interface OfflineBrainDiagnosticHost {
    val uiState: StateFlow<OfflineBrainDiagnosticUiState>
    fun refresh()
    fun loadModel(modelId: String)
    fun unloadModels()
    fun runSamplePromptSet()
    fun runBenchmark()
    fun exerciseNativeEntry()
    fun formattedDiagnosticLog(): String
}

interface OfflineBrainDiagnosticHostProvider {
    val offlineBrainDiagnosticHost: OfflineBrainDiagnosticHost
}
