package com.hadi.jarvis.companion.wizard

import com.hadi.jarvis.companion.core.LayerId

enum class WizardStepId {
    MICROPHONE,
    NOTIFICATIONS,
    OVERLAY,
    EXACT_ALARMS,
    DND_ACCESS,
    BATTERY_EXEMPTION,
    HUAWEI_APP_LAUNCH,
    USAGE_ACCESS,
    NOTIFICATION_LISTENER,
    ACCESSIBILITY_SERVICE,
    STORAGE_ACCESS,
    ACTIVITY_RECOGNITION,
    LOCATION_OPTIONAL,
    ANDROID_13_RESTRICTED,
}

enum class WizardStepStatus {
    GRANTED,
    DENIED,
    NOT_NEEDED,
    MANUAL_CHECK,
    NEEDS_RESTRICTED_SETTINGS,
}

data class WizardStepDefinition(
    val id: WizardStepId,
    val title: String,
    val plainReason: String,
    val settingsHint: String,
    val enablesLayers: Set<LayerId>,
    val optional: Boolean = true,
)

data class WizardStepSnapshot(
    val definition: WizardStepDefinition,
    val status: WizardStepStatus,
    val actionLabel: String,
)

interface WizardSystemStateReader {
    fun readStatus(stepId: WizardStepId): WizardStepStatus
    fun isHuaweiOrHonorDevice(): Boolean
    fun sdkInt(): Int
}

object PermissionWizardCatalog {

    val allSteps: List<WizardStepDefinition> = listOf(
        WizardStepDefinition(
            id = WizardStepId.MICROPHONE,
            title = "Microphone",
            plainReason = "Needed so you can talk to Jarvis with your voice.",
            settingsHint = "Allow Microphone while using the app.",
            enablesLayers = emptySet(),
            optional = false,
        ),
        WizardStepDefinition(
            id = WizardStepId.NOTIFICATIONS,
            title = "Notifications",
            plainReason = "Needed for prayer reminders, check-ins, and background voice status.",
            settingsHint = "Enable notifications for Jarvis Companion.",
            enablesLayers = setOf(LayerId.PRAYER, LayerId.COMPANION_CHECKIN),
        ),
        WizardStepDefinition(
            id = WizardStepId.OVERLAY,
            title = "Display Over Other Apps",
            plainReason = "Shows the floating golden orb when you summon Jarvis.",
            settingsHint = "Turn on 'Display over other apps' for Jarvis Companion.",
            enablesLayers = emptySet(),
        ),
        WizardStepDefinition(
            id = WizardStepId.EXACT_ALARMS,
            title = "Exact Alarms",
            plainReason = "Fires prayer and focus reminders at the exact minute.",
            settingsHint = "Allow Alarms & reminders in App info.",
            enablesLayers = setOf(LayerId.PRAYER),
        ),
        WizardStepDefinition(
            id = WizardStepId.DND_ACCESS,
            title = "Do Not Disturb Access",
            plainReason = "Lets Jarvis silence notifications during prayer or focus and restore them after.",
            settingsHint = "Grant Do Not Disturb access to Jarvis Companion.",
            enablesLayers = setOf(LayerId.PRAYER),
        ),
        WizardStepDefinition(
            id = WizardStepId.BATTERY_EXEMPTION,
            title = "Battery Optimization Exemption",
            plainReason = "Keeps reminders and wake listening from being killed silently.",
            settingsHint = "Set Jarvis Companion to Don't optimize / Unrestricted.",
            enablesLayers = setOf(LayerId.PRAYER, LayerId.EMERGENCY_THEFT),
        ),
        WizardStepDefinition(
            id = WizardStepId.HUAWEI_APP_LAUNCH,
            title = "Huawei App Launch (EMUI)",
            plainReason = "Huawei phones stop background apps unless manual launch is enabled.",
            settingsHint = "Settings > Battery > App launch > Jarvis Companion > Manage manually (enable Auto-launch, Secondary launch, Run in background).",
            enablesLayers = setOf(LayerId.PRAYER, LayerId.NOTIFICATIONS, LayerId.EMERGENCY_THEFT),
        ),
        WizardStepDefinition(
            id = WizardStepId.USAGE_ACCESS,
            title = "Usage Access",
            plainReason = "Shows which apps take the most storage or time in Organizer and Phone Doctor.",
            settingsHint = "Enable Usage Access for Jarvis Companion.",
            enablesLayers = setOf(LayerId.ORGANIZER, LayerId.PHONE_DOCTOR),
        ),
        WizardStepDefinition(
            id = WizardStepId.NOTIFICATION_LISTENER,
            title = "Notification Access",
            plainReason = "Reads notifications from apps you explicitly allowlist for summaries and scam checks.",
            settingsHint = "On Android 13+, first tap App info > Allow restricted settings if blocked.",
            enablesLayers = setOf(LayerId.NOTIFICATIONS),
        ),
        WizardStepDefinition(
            id = WizardStepId.ACCESSIBILITY_SERVICE,
            title = "Accessibility Service",
            plainReason = "Enables guarded screen actions on apps you explicitly allowlist. Banking/password apps are hard-blocked.",
            settingsHint = "On Android 13+, first tap App info > Allow restricted settings if blocked.",
            enablesLayers = setOf(LayerId.SCREEN_CONTROL),
        ),
        WizardStepDefinition(
            id = WizardStepId.STORAGE_ACCESS,
            title = "Media / Files Selection",
            plainReason = "Uses Android Photo Picker and Documents picker — no broad all-files access required by default.",
            settingsHint = "Pick folders or images only when you want Organizer or Paper Reader to inspect them.",
            enablesLayers = setOf(LayerId.ORGANIZER, LayerId.PAPER_READER),
        ),
        WizardStepDefinition(
            id = WizardStepId.ACTIVITY_RECOGNITION,
            title = "Physical Activity",
            plainReason = "Counts steps and estimates walking/running offline for Health.",
            settingsHint = "Allow Physical activity permission.",
            enablesLayers = setOf(LayerId.HEALTH),
        ),
        WizardStepDefinition(
            id = WizardStepId.LOCATION_OPTIONAL,
            title = "Location (Optional, Separate Switch)",
            plainReason = "Off by default. Only used for private place labels if you turn Location ON.",
            settingsHint = "Leave off unless you want offline place history.",
            enablesLayers = setOf(LayerId.LOCATION),
        ),
        WizardStepDefinition(
            id = WizardStepId.ANDROID_13_RESTRICTED,
            title = "Android 13+ Restricted Settings",
            plainReason = "Sideloaded apps must be unlocked in App info before enabling Notification or Accessibility access.",
            settingsHint = "App info > top-right menu > Allow restricted settings.",
            enablesLayers = setOf(LayerId.NOTIFICATIONS, LayerId.SCREEN_CONTROL),
        ),
    )

    fun evaluate(reader: WizardSystemStateReader): List<WizardStepSnapshot> {
        val sdk = reader.sdkInt()
        val isHuawei = reader.isHuaweiOrHonorDevice()
        return allSteps.mapNotNull { def ->
            if (def.id == WizardStepId.HUAWEI_APP_LAUNCH && !isHuawei) {
                return@mapNotNull null
            }
            if (def.id == WizardStepId.ANDROID_13_RESTRICTED && sdk < 33) {
                return@mapNotNull null
            }
            val status = reader.readStatus(def.id)
            val action = when (status) {
                WizardStepStatus.GRANTED -> "Done"
                WizardStepStatus.NOT_NEEDED -> "Not needed"
                WizardStepStatus.NEEDS_RESTRICTED_SETTINGS -> "Open App info"
                WizardStepStatus.MANUAL_CHECK -> "Open guide"
                WizardStepStatus.DENIED -> "Open Settings"
            }
            WizardStepSnapshot(definition = def, status = status, actionLabel = action)
        }
    }
}
