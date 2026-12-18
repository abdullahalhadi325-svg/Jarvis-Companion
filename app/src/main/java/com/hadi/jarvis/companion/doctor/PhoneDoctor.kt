package com.hadi.jarvis.companion.doctor

import com.hadi.jarvis.companion.core.FenceLevel

data class PhoneDoctorMetrics(
    val freeStorageBytes: Long,
    val totalStorageBytes: Long,
    val jarvisRamMb: Long,
    val jarvisBatteryPctEstimate: Double,
    val jarvisDataKb: Long,
    val duplicateBytes: Long,
    val unusedAppCount: Int,
    val sensitivePermissionApps: Int,
    val backgroundKillCount: Int,
)

data class DoctorFinding(
    val code: String,
    val title: String,
    val detail: String,
    val isEstimate: Boolean,
    val suggestedFence: FenceLevel,
)

data class PhoneDoctorReport(
    val findings: List<DoctorFinding>,
    val honestLimits: List<String>,
    val jarvisCostLine: String,
    val weeklySummaryBn: String,
)

/**
 * L3.6 rule-based Phone Doctor with explicit honest limits on Android 10.
 * Never claims real battery health or direct clearing of other apps' caches.
 */
class PhoneDoctor {

    fun diagnose(metrics: PhoneDoctorMetrics): PhoneDoctorReport {
        val findings = mutableListOf<DoctorFinding>()
        val freeRatio = if (metrics.totalStorageBytes > 0) {
            metrics.freeStorageBytes.toDouble() / metrics.totalStorageBytes.toDouble()
        } else {
            1.0
        }
        val freeMb = metrics.freeStorageBytes / (1024L * 1024L)
        if (freeRatio < 0.12 || freeMb < 1500L) {
            findings += DoctorFinding(
                code = "LOW_STORAGE",
                title = "Storage pressure",
                detail = "Measured free space is ${freeMb} MB.",
                isEstimate = false,
                suggestedFence = FenceLevel.CONFIRM,
            )
        }
        if (metrics.duplicateBytes > 50L * 1024L * 1024L) {
            val dupMb = metrics.duplicateBytes / (1024L * 1024L)
            findings += DoctorFinding(
                code = "DUPLICATES",
                title = "Duplicate files found",
                detail = "${dupMb} MB of duplicate files (permanent delete requires RED tap).",
                isEstimate = false,
                suggestedFence = FenceLevel.RED,
            )
        }
        if (metrics.unusedAppCount > 0) {
            findings += DoctorFinding(
                code = "UNUSED_APPS",
                title = "Unused apps",
                detail = "${metrics.unusedAppCount} apps appear unused in the selected window.",
                isEstimate = true,
                suggestedFence = FenceLevel.RED,
            )
        }
        if (metrics.sensitivePermissionApps > 0) {
            findings += DoctorFinding(
                code = "PERM_AUDIT",
                title = "Sensitive permission audit",
                detail = "${metrics.sensitivePermissionApps} apps hold sensitive permissions.",
                isEstimate = false,
                suggestedFence = FenceLevel.SAFE,
            )
        }
        if (metrics.backgroundKillCount > 0) {
            findings += DoctorFinding(
                code = "BG_KILLS",
                title = "Background service kills",
                detail = "Jarvis was stopped ${metrics.backgroundKillCount} times (check Huawei App Launch).",
                isEstimate = false,
                suggestedFence = FenceLevel.SAFE,
            )
        }
        val jarvisCostLine =
            "Jarvis cost: ~${metrics.jarvisRamMb} MB RAM, ~${"%.1f".format(metrics.jarvisBatteryPctEstimate)}% battery (estimate), ${metrics.jarvisDataKb} KB data."
        val summaryBn =
            "ফোন রিপোর্ট: খালি জায়গা ${freeMb} MB, ${findings.size} টি বিষয়ে নজর দরকার।"
        return PhoneDoctorReport(
            findings = findings,
            honestLimits = HONEST_LIMITS,
            jarvisCostLine = jarvisCostLine,
            weeklySummaryBn = summaryBn,
        )
    }

    companion object {
        val HONEST_LIMITS = listOf(
            "Real battery wear/health cannot be read on Android 10.",
            "Jarvis cannot clear another app's cache directly (opens system panel).",
            "Battery share and unused-app windows marked as estimates are not exact hardware counters.",
        )
    }
}
