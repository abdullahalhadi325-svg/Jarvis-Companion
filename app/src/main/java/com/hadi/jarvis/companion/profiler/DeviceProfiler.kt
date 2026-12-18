package com.hadi.jarvis.companion.profiler

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import java.io.File

enum class DeviceHardwareTier(val displayName: String, val ramRangeDesc: String) {
    TIER_4GB("4GB Tier (Light)", "Under 5.5 GB RAM"),
    TIER_8GB("8GB Tier (Mainstay)", "5.5 GB - 10 GB RAM"),
    TIER_12GB("12GB Tier", "10 GB - 14 GB RAM"),
    TIER_16GB("16GB Tier (Ceiling)", "Over 14 GB RAM"),
}

data class DeviceProfileSnapshot(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val cpuCores: Int,
    val freeStorageBytes: Long,
    val thermalStatus: Int,
    val thermalStatusLabel: String,
    val isThermalProxy: Boolean,
    val tier: DeviceHardwareTier,
    val suggestedModelId: String?,
    val suggestionDescription: String,
    val recommendedThreads: Int,
    val storageConstrained: Boolean,
)

object DeviceTierClassifier {
    // 5.5 GB, 10 GB, 14 GB thresholds
    const val RAM_4GB_LIMIT = 5_905_580_032L // 5.5 GB
    const val RAM_8GB_LIMIT = 10_737_418_240L // 10 GB
    const val RAM_12GB_LIMIT = 15_032_385_536L // 14 GB

    const val MIN_STORAGE_FOR_8GB = 2_684_354_560L // 2.5 GB

    fun classify(
        totalRamBytes: Long,
        freeStorageBytes: Long,
        cpuCores: Int,
    ): Pair<DeviceHardwareTier, Boolean> {
        val rawTier = when {
            totalRamBytes < RAM_4GB_LIMIT -> DeviceHardwareTier.TIER_4GB
            totalRamBytes < RAM_8GB_LIMIT -> DeviceHardwareTier.TIER_8GB
            totalRamBytes < RAM_12GB_LIMIT -> DeviceHardwareTier.TIER_12GB
            else -> DeviceHardwareTier.TIER_16GB
        }

        // Storage-wins rule: if free storage is too low for the 8GB+ models (requires >= 2.5 GB for model + 500MB safety)
        val storageConstrained = rawTier != DeviceHardwareTier.TIER_4GB && freeStorageBytes < MIN_STORAGE_FOR_8GB
        val effectiveTier = if (storageConstrained) {
            DeviceHardwareTier.TIER_4GB
        } else {
            rawTier
        }

        return Pair(effectiveTier, storageConstrained)
    }

    fun recommendThreads(cpuCores: Int): Int {
        // Decode typically 2-4 big cores, at least one core left for UI/audio, never 8 threads by default
        return when {
            cpuCores <= 2 -> 1
            cpuCores <= 4 -> 2
            cpuCores <= 6 -> 3
            else -> 4
        }
    }

    fun modelSuggestion(tier: DeviceHardwareTier, storageConstrained: Boolean): Pair<String?, String> {
        if (storageConstrained) {
            return Pair(
                null,
                "Suggestion: Storage is limited. Use L0 rule engine offline; SLM router optional with lag warning. Free up space for Local LLM.",
            )
        }
        return when (tier) {
            DeviceHardwareTier.TIER_4GB -> Pair(
                null,
                "Suggestion: L0 rules primary. SLM router optional (lag warned). No Local LLM suggested for this tier.",
            )

            DeviceHardwareTier.TIER_8GB -> Pair(
                "qwen3-1.7b-q4_k_m",
                "Suggestion: Local LLM 1.7B mainstay with SLM router (Huawei P30 target, swap path active).",
            )

            DeviceHardwareTier.TIER_12GB -> Pair(
                "qwen3-1.7b-q4_k_m",
                "Suggestion: Local LLM 1.7B and SLM router resident together.",
            )

            DeviceHardwareTier.TIER_16GB -> Pair(
                "qwen3-1.7b-q4_k_m",
                "Suggestion: Local LLM 1.7B (4B ceiling optional on modern benchmark pass).",
            )
        }
    }
}

class DeviceProfiler(
    private val context: Context,
) {
    fun profile(filesDir: File = context.filesDir): DeviceProfileSnapshot {
        val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        actManager?.getMemoryInfo(memInfo)

        val totalRam = if (memInfo.totalMem > 0L) memInfo.totalMem else 8L * 1024L * 1024L * 1024L
        val availRam = memInfo.availMem
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val stat = StatFs(filesDir.absolutePath)
        val freeStorage = stat.availableBytes

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val (thermalStatus, isProxy) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
            Pair(powerManager.currentThermalStatus, false)
        } else {
            Pair(0, true) // Proxy on older platforms
        }

        val thermalLabel = formatThermalStatus(thermalStatus, isProxy)
        val (tier, storageConstrained) = DeviceTierClassifier.classify(totalRam, freeStorage, cores)
        val (suggestedModelId, suggestionDesc) = DeviceTierClassifier.modelSuggestion(tier, storageConstrained)
        val threads = DeviceTierClassifier.recommendThreads(cores)

        return DeviceProfileSnapshot(
            totalRamBytes = totalRam,
            availableRamBytes = availRam,
            cpuCores = cores,
            freeStorageBytes = freeStorage,
            thermalStatus = thermalStatus,
            thermalStatusLabel = thermalLabel,
            isThermalProxy = isProxy,
            tier = tier,
            suggestedModelId = suggestedModelId,
            suggestionDescription = suggestionDesc,
            recommendedThreads = threads,
            storageConstrained = storageConstrained,
        )
    }

    private fun formatThermalStatus(status: Int, isProxy: Boolean): String {
        val label = when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "Normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "Light Throttling"
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderate Throttling"
            PowerManager.THERMAL_STATUS_SEVERE -> "Severe Throttling"
            PowerManager.THERMAL_STATUS_CRITICAL -> "Critical Thermal"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency Thermal"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Thermal Shutdown"
            else -> "Normal"
        }
        return if (isProxy) "$label (API 29 proxy)" else label
    }
}
