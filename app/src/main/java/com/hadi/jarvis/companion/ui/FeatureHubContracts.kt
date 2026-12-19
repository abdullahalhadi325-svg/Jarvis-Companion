package com.hadi.jarvis.companion.ui

import androidx.compose.runtime.Immutable
import com.hadi.jarvis.companion.core.LayerId
import kotlinx.coroutines.flow.StateFlow

enum class BottomTab(val route: String, val label: String) {
    HOME("home", "Home"),
    CONSOLE("console", "Console"),
    FEATURES("features", "Features"),
    MODELS("models", "Models"),
    SETTINGS("settings_hub", "Settings"),
}

enum class FeatureId(val route: String, val layerId: LayerId?) {
    PRAYER("feature_prayer", LayerId.PRAYER),
    FOCUS("feature_focus", LayerId.PRAYER),
    ORGANIZER("feature_organizer", LayerId.ORGANIZER),
    NOTIFICATIONS("feature_notifications", LayerId.NOTIFICATIONS),
    SCREEN_CONTROL("feature_screen_control", LayerId.SCREEN_CONTROL),
    LEDGER("feature_ledger", LayerId.LEDGER),
    COMPANION("feature_companion", LayerId.COMPANION_CHECKIN),
    EMERGENCY("feature_emergency", LayerId.EMERGENCY_THEFT),
    DOCTOR("feature_doctor", LayerId.PHONE_DOCTOR),
    PAPER("feature_paper", LayerId.PAPER_READER),
    VOICE("feature_voice", null),
    BRAINS("feature_brains", null),
}

enum class FeatureCategory(val label: String) {
    DAILY("Daily & Focus"),
    GUARD("Guard & Control"),
    LIFE("Life & Health"),
    AI("Voice & Brains"),
}

@Immutable
data class FeatureTileMeta(
    val id: FeatureId,
    val title: String,
    val shortDescription: String,
    val category: FeatureCategory,
    val supportsToggle: Boolean,
)

object FeatureHubCatalog {
    val features: List<FeatureTileMeta> = listOf(
        FeatureTileMeta(
            id = FeatureId.PRAYER,
            title = "Prayer & Routine",
            shortDescription = "Offline timings, offsets, qaza & safe routines",
            category = FeatureCategory.DAILY,
            supportsToggle = true,
        ),
        FeatureTileMeta(
            id = FeatureId.FOCUS,
            title = "Focus Mode",
            shortDescription = "Deep-work timer ring & blocked apps",
            category = FeatureCategory.DAILY,
            supportsToggle = true,
        ),
        FeatureTileMeta(
            id = FeatureId.ORGANIZER,
            title = "Organizer",
            shortDescription = "Reminders, notes, file scans & 30-day bin",
            category = FeatureCategory.DAILY,
            supportsToggle = true,
        ),
        FeatureTileMeta(
            id = FeatureId.NOTIFICATIONS,
            title = "Notifications",
            shortDescription = "Allowlist triage, scam shield & standing rules",
            category = FeatureCategory.GUARD,
            supportsToggle = true,
        ),
        FeatureTileMeta(
            id = FeatureId.SCREEN_CONTROL,
            title = "Screen Control",
            shortDescription = "Guarded routines, skills & emergency stop",
            category = FeatureCategory.GUARD,
            supportsToggle = true,
        ),
        FeatureTileMeta(
            id = FeatureId.LEDGER,
            title = "Life Ledger",
            shortDescription = "BDT expenses, promises, health & private places",
            category = FeatureCategory.LIFE,
            supportsToggle = true,
        ),
        FeatureTileMeta(
            id = FeatureId.COMPANION,
            title = "Companion",
            shortDescription = "Offline nudges, quiet hours & memory viewer",
            category = FeatureCategory.LIFE,
            supportsToggle = true,
        ),
        FeatureTileMeta(
            id = FeatureId.EMERGENCY,
            title = "Emergency",
            shortDescription = "Anti-theft guard, backup contact & safety gates",
            category = FeatureCategory.GUARD,
            supportsToggle = true,
        ),
        FeatureTileMeta(
            id = FeatureId.DOCTOR,
            title = "Phone Doctor",
            shortDescription = "Storage, RAM, cleanup proposals & honest limits",
            category = FeatureCategory.LIFE,
            supportsToggle = true,
        ),
        FeatureTileMeta(
            id = FeatureId.PAPER,
            title = "Paper Reader",
            shortDescription = "Shared text summaries & honest OCR status",
            category = FeatureCategory.AI,
            supportsToggle = true,
        ),
        FeatureTileMeta(
            id = FeatureId.VOICE,
            title = "Voice & Wake",
            shortDescription = "Wake threshold, Bangla STT/TTS & overlay orb",
            category = FeatureCategory.AI,
            supportsToggle = true,
        ),
        FeatureTileMeta(
            id = FeatureId.BRAINS,
            title = "Brains & Policy",
            shortDescription = "Local-first routing, online keys & Muse oversight",
            category = FeatureCategory.AI,
            supportsToggle = false,
        ),
    )

    val quickCommands: List<String> = listOf(
        "পরবর্তী নামাজ কখন?",
        "Start 25 min focus",
        "আজকের খরচ কত?",
        "Check phone health",
        "Show my reminders",
        "Emergency stop",
    )

    fun filter(query: String, category: FeatureCategory? = null): List<FeatureTileMeta> {
        val trimmed = query.trim().lowercase()
        return features.filter { meta ->
            val catMatch = category == null || meta.category == category
            val textMatch = trimmed.isEmpty() ||
                meta.title.lowercase().contains(trimmed) ||
                meta.shortDescription.lowercase().contains(trimmed) ||
                meta.category.label.lowercase().contains(trimmed)
            catMatch && textMatch
        }
    }

    fun metaFor(id: FeatureId): FeatureTileMeta = features.first { it.id == id }
}

enum class ConsoleSender { USER, JARVIS, SYSTEM }

enum class RouterBadge(val label: String) {
    L0("L0 Rule"),
    SLM("SLM"),
    LOCAL_LLM("Local LLM"),
    ONLINE("Online"),
    MUSE("Muse"),
}

@Immutable
data class ConsoleMessageUi(
    val id: String,
    val sender: ConsoleSender,
    val text: String,
    val timestampLabel: String,
    val routerBadge: RouterBadge? = null,
    val receiptSummary: String? = null,
    val receiptVerified: Boolean = false,
    val isError: Boolean = false,
)

@Immutable
data class HomeDashboardUi(
    val greeting: String = "Welcome back",
    val gregorianDate: String = "",
    val hijriDate: String = "",
    val nextPrayerLabel: String = "—",
    val nextPrayerCountdown: String = "",
    val batteryPct: Int = -1,
    val batteryTempC: Float = -1f,
    val activeBrainLabel: String = "Local L0 Ready",
    val wakeStatusLabel: String = "Wake off",
    val wakeEnabled: Boolean = false,
    val overlayActive: Boolean = false,
    val pendingRemindersCount: Int = 0,
    val todayRoutineItems: List<String> = emptyList(),
    val lastActionSummary: String? = null,
    val companionNudge: String? = null,
    val permissionsMissingCount: Int = 0,
    val showWizardBanner: Boolean = false,
)

@Immutable
data class PrayerSlotUi(
    val name: String,
    val timeText: String,
    val offsetMinutes: Int,
    val isNext: Boolean,
    val markedQaza: Boolean,
)

@Immutable
data class PrayerUiState(
    val enabled: Boolean = true,
    val hijriApprox: String = "",
    val locationNote: String = "Dhaka (Karachi / Hanafi offline)",
    val exactAlarmNote: String = "",
    val mosqueDisclaimer: String = "Always compare with your local mosque timetable and tune minute offsets below.",
    val slots: List<PrayerSlotUi> = emptyList(),
    val qazaCount: Int = 0,
    val protectedWindowEnabled: Boolean = false,
    val routines: List<String> = emptyList(),
)

@Immutable
data class FocusUiState(
    val active: Boolean = false,
    val label: String = "Deep Focus",
    val remainingSeconds: Int = 0,
    val totalSeconds: Int = 1500,
    val blockedApps: List<String> = emptyList(),
    val sessionHistory: List<String> = emptyList(),
    val failsafeNote: String = "Settings, Phone, and Emergency apps always remain reachable.",
)

@Immutable
data class OrganizerItemUi(
    val id: String,
    val kind: String,
    val text: String,
    val meta: String,
)

@Immutable
data class OrganizerUiState(
    val enabled: Boolean = true,
    val freeMb: Long = 0L,
    val totalMb: Long = 0L,
    val reminders: List<OrganizerItemUi> = emptyList(),
    val notes: List<OrganizerItemUi> = emptyList(),
    val recycleBinCount: Int = 0,
    val recycleBinItems: List<String> = emptyList(),
    val pendingProposals: List<String> = emptyList(),
    val storageNote: String = "No broad storage access. Use the system file picker for folders outside app storage.",
)

@Immutable
data class StandingRuleUi(
    val id: String,
    val label: String,
    val replyTemplate: String,
    val active: Boolean,
)

@Immutable
data class NotificationsUiState(
    val enabled: Boolean = true,
    val listenerConnected: Boolean = false,
    val allowedPackages: List<String> = emptyList(),
    val scamWarningCount: Int = 0,
    val falseScamCount: Int = 0,
    val standingRules: List<StandingRuleUi> = emptyList(),
    val recentAlerts: List<String> = emptyList(),
    val quietHoursNote: String = "22:00 – 06:30 (OTP & secrets always redacted)",
)

@Immutable
data class ScreenControlUiState(
    val enabled: Boolean = true,
    val accessibilityConnected: Boolean = false,
    val emergencyStopped: Boolean = false,
    val recordingSkill: Boolean = false,
    val allowedApps: List<String> = emptyList(),
    val savedSkills: List<String> = emptyList(),
    val blockedCategories: List<String> = listOf(
        "Banking & MFS (bKash, Nagad, Rocket)",
        "Passwords & Authenticators",
        "Android Settings & Security",
        "Any screen showing an OTP",
    ),
)

@Immutable
data class LedgerEntryUi(
    val id: String,
    val title: String,
    val amountText: String,
    val meta: String,
)

@Immutable
data class LedgerUiState(
    val enabled: Boolean = true,
    val totalSummaryBn: String = "৳০",
    val expenses: List<LedgerEntryUi> = emptyList(),
    val pendingPromises: List<String> = emptyList(),
    val confirmedPromises: List<String> = emptyList(),
    val healthEstimateNote: String = "Activity & distance are sensor estimates. No medical claims.",
    val motionStepsToday: Int = 0,
    val locationEnabled: Boolean = false,
    val storedVisitsCount: Int = 0,
    val privatePlacesCount: Int = 0,
    val batteryCostNote: String = "Motion sensor: low · GPS location (default OFF): medium-high",
)

@Immutable
data class CompanionUiState(
    val enabled: Boolean = true,
    val nudgesEnabled: Boolean = true,
    val quietStartHour: Int = 22,
    val quietEndHour: Int = 6,
    val annoyanceSensitivity: Float = 0.65f,
    val weeklyNudgeCount: Int = 0,
    val llmCallsCount: Int = 0,
    val memoryItems: List<String> = emptyList(),
    val learnedProposals: List<String> = emptyList(),
    val dataSpanDays: Int = 0,
)

@Immutable
data class EmergencyUiState(
    val enabled: Boolean = true,
    val armed: Boolean = false,
    val deviceAdminEnabled: Boolean = false,
    val maskedBackupContact: String = "Not set",
    val offlineQueueCount: Int = 0,
    val dangerLockedReason: String? = "Locked until 10-session jogging test passes on this phone.",
    val joggingSessionsPassed: Int = 0,
    val remoteControlAvailable: Boolean = false,
    val remoteControlStatus: String = "Unavailable: 2FA backend is not provisioned.",
    val theftSensitivity: Float = 0.7f,
    val limitsNote: String = "Single-signal triggers never contact outside. Anti-theft lock requires Device Admin opt-in.",
)

@Immutable
data class DoctorUiState(
    val enabled: Boolean = true,
    val freeMb: Long = 0L,
    val totalMb: Long = 0L,
    val appRamMb: Long = 0L,
    val batteryPct: Int = -1,
    val batteryTempC: Float = -1f,
    val jarvisCostLine: String = "",
    val findings: List<String> = emptyList(),
    val cleanupProposals: List<String> = emptyList(),
    val honestLimits: List<String> = emptyList(),
    val travelAlertsEnabled: Boolean = false,
)

@Immutable
data class PaperUiState(
    val enabled: Boolean = true,
    val ocrInstalled: Boolean = false,
    val ocrStatusLine: String = "OCR engine not installed in this build.",
    val languageLine: String = "Text intake supports English & Bangla summaries offline.",
    val lastSummary: String? = null,
    val extractedFacts: List<String> = emptyList(),
)

@Immutable
data class VoiceUiState(
    val wakeEnabled: Boolean = false,
    val kwsThreshold: Float = 0.45f,
    val ttsSpeed: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val pushToTalkOnly: Boolean = false,
    val captionsEnabled: Boolean = true,
    val overlayEnabled: Boolean = false,
    val wakeDetections: Int = 0,
    val falseWakeReports: Int = 0,
    val micPermissionGranted: Boolean = false,
    val sttReady: Boolean = false,
    val ttsReady: Boolean = false,
)

@Immutable
data class BrainsUiState(
    val routerPolicy: String = "Privacy-first",
    val localRouterStatus: String = "Rule L0 active · Qwen3-0.6B/1.7B optional local brain",
    val onlineMasterEnabled: Boolean = false,
    val providerSummary: List<String> = emptyList(),
    val sensitiveRuleNote: String = "Passwords, OTPs, banking, and private memory text NEVER route to free online APIs.",
    val museOversightStatus: String = "Standby (oversight, report, audit & fenced command only)",
    val museAuditEntries: List<String> = emptyList(),
)

@Immutable
data class SettingsStateUi(
    val accentIntensity: Float = 1.0f,
    val glassOpacity: Float = 0.58f,
    val motionEnabled: Boolean = true,
    val reducedMotionBySystem: Boolean = false,
    val routerPolicy: String = "Privacy-first",
    val lastBackupSummary: String = "No backup exported yet",
    val dataItemCount: Int = 0,
    val deviceSummary: String = "",
    val honestLimits: List<String> = listOf(
        "OCR engine is not bundled; supplied/shared text reading works offline.",
        "Remote control 2FA backend is absent; remote control remains locked OFF.",
        "Danger detection stays locked until a 10-session jogging test passes on this device.",
        "Android 10 restricts battery wear metrics and clearing other apps' caches.",
    ),
)

@Immutable
data class JarvisHubState(
    val home: HomeDashboardUi = HomeDashboardUi(),
    val featureStatuses: Map<FeatureId, String> = emptyMap(),
    val featureEnabled: Map<FeatureId, Boolean> = emptyMap(),
    val consoleMessages: List<ConsoleMessageUi> = emptyList(),
    val prayer: PrayerUiState = PrayerUiState(),
    val focus: FocusUiState = FocusUiState(),
    val organizer: OrganizerUiState = OrganizerUiState(),
    val notifications: NotificationsUiState = NotificationsUiState(),
    val screenControl: ScreenControlUiState = ScreenControlUiState(),
    val ledger: LedgerUiState = LedgerUiState(),
    val companion: CompanionUiState = CompanionUiState(),
    val emergency: EmergencyUiState = EmergencyUiState(),
    val doctor: DoctorUiState = DoctorUiState(),
    val paper: PaperUiState = PaperUiState(),
    val voice: VoiceUiState = VoiceUiState(),
    val brains: BrainsUiState = BrainsUiState(),
    val settings: SettingsStateUi = SettingsStateUi(),
    val toastMessage: String? = null,
)

interface JarvisHubHost {
    val state: StateFlow<JarvisHubState>

    fun refresh()
    fun dismissToast()
    fun setFeatureEnabled(id: FeatureId, enabled: Boolean)

    // Console
    fun sendConsoleCommand(text: String)
    fun clearConsoleHistory()

    // Home / Wizard / Overlay
    fun dismissWizardBanner()
    fun setOverlayOrbEnabled(enabled: Boolean)

    // Prayer
    fun adjustPrayerOffset(prayerName: String, deltaMinutes: Int)
    fun togglePrayerProtectedWindow(enabled: Boolean)
    fun incrementQaza(prayerName: String)
    fun addSafeRoutine(title: String)

    // Focus
    fun startFocus(label: String, minutes: Int)
    fun stopFocus()
    fun addFocusBlockedApp(pkg: String)
    fun removeFocusBlockedApp(pkg: String)

    // Organizer
    fun addReminder(text: String)
    fun addNote(text: String)
    fun deleteReminder(id: String)
    fun pruneRecycleBin()
    fun runOrganizerScan()

    // Notifications
    fun addAllowedNotificationApp(pkg: String)
    fun removeAllowedNotificationApp(pkg: String)
    fun addStandingRule(label: String, template: String)
    fun deleteStandingRule(id: String)

    // Screen Control
    fun addScreenAllowedApp(pkg: String)
    fun toggleSkillRecording()
    fun triggerScreenEmergencyStop()
    fun resetScreenEmergencyStop()

    // Life Ledger
    fun addExpenseFromText(text: String)
    fun confirmPromise(text: String)
    fun toggleLocationEnabled(enabled: Boolean)
    fun deleteAllLedgerConfirmed()
    fun deleteAllLocationConfirmed()

    // Companion
    fun setCompanionNudges(enabled: Boolean)
    fun setQuietHours(startHour: Int, endHour: Int)
    fun setAnnoyanceSensitivity(value: Float)
    fun addMemoryItem(text: String)
    fun deleteMemoryItem(text: String)

    // Emergency
    fun setBackupContact(phone: String)
    fun setAntiTheftArmed(armed: Boolean)
    fun setTheftSensitivity(value: Float)
    fun engageRemoteKillSwitch()
    fun openDeviceAdminPrompt()

    // Doctor
    fun runPhoneDoctorCheck()
    fun setTravelAlertsEnabled(enabled: Boolean)

    // Paper Reader
    fun summarizeSuppliedText(text: String)
    fun probeOcrEngine()

    // Voice
    fun setWakeEnabled(enabled: Boolean)
    fun setKwsThreshold(value: Float)
    fun setTtsSpeed(value: Float)
    fun setTtsPitch(value: Float)
    fun setPushToTalkOnly(enabled: Boolean)
    fun setCaptionsEnabled(enabled: Boolean)
    fun reportFalseWake()

    // Brains
    fun setRouterPolicy(policy: String)

    // Settings
    fun updateAppearance(accentIntensity: Float, glassOpacity: Float, motionEnabled: Boolean)
    fun exportVaultBackup(passphrase: String)
    fun deleteAllUserDataConfirmed()
}

interface JarvisHubHostProvider {
    val jarvisHubHost: JarvisHubHost
}

object RouterBadgeFormatter {
    fun infer(source: String): RouterBadge = when {
        source.contains("muse", ignoreCase = true) -> RouterBadge.MUSE
        source.contains("online", ignoreCase = true) || source.contains("gemini", ignoreCase = true) -> RouterBadge.ONLINE
        source.contains("llm", ignoreCase = true) || source.contains("1.7", ignoreCase = true) -> RouterBadge.LOCAL_LLM
        source.contains("slm", ignoreCase = true) || source.contains("0.6", ignoreCase = true) -> RouterBadge.SLM
        else -> RouterBadge.L0
    }
}
