package com.hadi.jarvis.companion.proactive

import com.hadi.jarvis.companion.core.AuditEntry
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.AuditLog

enum class CompanionSituationType {
    LONG_WALK,
    LONG_SCREEN,
    LONG_SITTING,
    WATER_REST,
    PAST_SLEEP,
    LOW_BATTERY,
    STUDY_BREAK,
    GOAL_REACHED,
    PRE_PRAYER,
}

data class CompanionContextState(
    val inPrayerOrFocus: Boolean = false,
    val inCallOrMeeting: Boolean = false,
    val inSleepWindow: Boolean = false,
    val replyRuleActive: Boolean = false,
    val emergencyActive: Boolean = false,
    val underBatteryOrRamPressure: Boolean = false,
    val localLlmAvailable: Boolean = true,
)

data class CompanionFacts(
    val type: CompanionSituationType,
    val verifiedNumbers: Set<String>,
    val summaryContext: String,
)

data class MediaPauseRule(
    val packageName: String,
    val afterMinutes: Int,
    val mode: String, // WARN_FIRST | ASK_FIRST | PAUSE_FIRST
)

sealed class CompanionDecision {
    data class Speak(
        val type: CompanionSituationType,
        val sentenceBn: String,
    ) : CompanionDecision()

    data class Silence(
        val type: CompanionSituationType,
        val reason: String,
    ) : CompanionDecision()
}

data class MediaPauseOutcome(
    val paused: Boolean,
    val captionBn: String,
    val honestFallback: Boolean,
)

/**
 * L3.7 Companion Behavior — strictly offline, local-LLM composed, zero templates, zero online calls.
 * Annoyance gate runs BEFORE the LLM is ever invoked.
 */
class CompanionBehavior(
    private val auditLog: AuditLog? = null,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    private val dailyCap: Int = DEFAULT_DAILY_CAP,
    private val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
) {
    private val disabledTypes = mutableSetOf<CompanionSituationType>()
    private val lastSentByType = mutableMapOf<CompanionSituationType, Long>()
    private val recentSentences = LinkedHashSet<String>()
    private var sentTodayCount: Int = 0
    private var sentTodayDayKey: String = ""
    private val mediaPauseRules = linkedMapOf<String, MediaPauseRule>()
    private val pausedPackages = mutableSetOf<String>()
    private var resumeBackoffToday: Int = 0

    var llmInvocations: Int = 0
        private set

    fun evaluate(
        dayKey: String,
        facts: CompanionFacts,
        context: CompanionContextState,
        localLlmComposer: ((CompanionFacts) -> String?)?,
    ): CompanionDecision {
        if (dayKey != sentTodayDayKey) {
            sentTodayDayKey = dayKey
            sentTodayCount = 0
            resumeBackoffToday = 0
        }
        // Annoyance gate BEFORE LLM call
        val gateReason = checkAnnoyanceGate(facts.type, context)
        if (gateReason != null) {
            audit(AuditKind.CHECKIN_SKIPPED, facts.type.name, gateReason)
            return CompanionDecision.Silence(facts.type, gateReason)
        }
        if (!context.localLlmAvailable || localLlmComposer == null) {
            audit(AuditKind.CHECKIN_SKIPPED, facts.type.name, "LOCAL_LLM_UNAVAILABLE")
            return CompanionDecision.Silence(facts.type, "Local LLM unavailable; no template fallback.")
        }

        llmInvocations++
        val candidate = localLlmComposer.invoke(facts)?.trim().orEmpty()
        if (candidate.isEmpty()) {
            audit(AuditKind.CHECKIN_SKIPPED, facts.type.name, "LLM_CHOSE_SILENCE")
            return CompanionDecision.Silence(facts.type, "Model chose silence.")
        }
        if (candidate in recentSentences) {
            audit(AuditKind.CHECKIN_SKIPPED, facts.type.name, "DUPLICATE_WORDING_DROPPED")
            return CompanionDecision.Silence(facts.type, "Repeated wording dropped.")
        }
        if (!allNumbersVerified(candidate, facts.verifiedNumbers)) {
            audit(AuditKind.CHECKIN_SKIPPED, facts.type.name, "UNVERIFIED_NUMBER_DROPPED")
            return CompanionDecision.Silence(facts.type, "Unverified number dropped.")
        }

        recentSentences += candidate
        while (recentSentences.size > 40) recentSentences.remove(recentSentences.first())
        lastSentByType[facts.type] = wallClockMs()
        sentTodayCount++
        audit(AuditKind.CHECKIN_SENT, facts.type.name, "SPOKEN")
        return CompanionDecision.Speak(facts.type, candidate)
    }

    /** Handles phrases like "birokto koro na" / "eta ar bolo na". */
    fun handleDismissPhrase(phrase: String, type: CompanionSituationType): Boolean {
        val lower = phrase.lowercase()
        val match = DISMISS_PHRASES.any { lower.contains(it) }
        if (match) {
            disabledTypes += type
            audit(AuditKind.PRIVACY_PAUSE, "DISMISSED_${type.name}", "TYPE_DISABLED")
        }
        return match
    }

    fun isTypeDisabled(type: CompanionSituationType): Boolean = type in disabledTypes

    fun reEnableType(type: CompanionSituationType) {
        disabledTypes -= type
    }

    fun weeklyNudgeCount(): Int = sentTodayCount

    // --- Owner-written Media Pause rules ---

    fun setMediaPauseRule(rule: MediaPauseRule) {
        mediaPauseRules[rule.packageName.lowercase()] = rule
    }

    fun attemptMediaPause(
        packageName: String,
        elapsedMinutes: Int,
        mediaSessionPauseSupported: Boolean,
        performPause: () -> Boolean,
    ): MediaPauseOutcome {
        val pkg = packageName.lowercase()
        val rule = mediaPauseRules[pkg] ?: return MediaPauseOutcome(
            paused = false,
            captionBn = "",
            honestFallback = false,
        )
        if (elapsedMinutes < rule.afterMinutes || resumeBackoffToday >= 3) {
            return MediaPauseOutcome(paused = false, captionBn = "", honestFallback = false)
        }
        if (rule.mode != "PAUSE_FIRST") {
            return MediaPauseOutcome(
                paused = false,
                captionBn = "অনেকক্ষণ দেখছেন; একটু বিরতি নেবেন?",
                honestFallback = false,
            )
        }
        if (!mediaSessionPauseSupported) {
            return MediaPauseOutcome(
                paused = false,
                captionBn = "এই অ্যাপটি সরাসরি পজ করা যায় না; একটু বিশ্রাম নিন।",
                honestFallback = true,
            )
        }
        val ok = performPause()
        if (ok) {
            pausedPackages += pkg
            return MediaPauseOutcome(paused = true, captionBn = "বিরতির জন্য পজ করা হয়েছে।", honestFallback = false)
        }
        return MediaPauseOutcome(
            paused = false,
            captionBn = "পজ করা যায়নি; একটু বিশ্রাম নিতে পারেন।",
            honestFallback = true,
        )
    }

    fun resumeMedia(packageName: String, performResume: () -> Boolean): Boolean {
        val ok = performResume()
        if (ok) {
            pausedPackages -= packageName.lowercase()
            resumeBackoffToday++
        }
        return ok
    }

    private fun checkAnnoyanceGate(type: CompanionSituationType, ctx: CompanionContextState): String? {
        if (type in disabledTypes) return "TYPE_DISABLED"
        if (ctx.inPrayerOrFocus) return "IN_PRAYER_OR_FOCUS"
        if (ctx.inCallOrMeeting) return "IN_CALL_OR_MEETING"
        if (ctx.inSleepWindow) return "IN_SLEEP_WINDOW"
        if (ctx.replyRuleActive) return "REPLY_RULE_ACTIVE"
        if (ctx.emergencyActive) return "EMERGENCY_ACTIVE"
        if (ctx.underBatteryOrRamPressure) return "BATTERY_OR_RAM_PRESSURE"
        if (sentTodayCount >= dailyCap) return "DAILY_CAP_REACHED"
        val last = lastSentByType[type] ?: 0L
        if (last > 0L && (wallClockMs() - last) < minIntervalMs) return "MIN_INTERVAL"
        return null
    }

    private fun allNumbersVerified(sentence: String, verifiedNumbers: Set<String>): Boolean {
        val matches = NUMBER_REGEX.findAll(sentence).map { it.value }.toList()
        if (matches.isEmpty()) return true
        return matches.all { it in verifiedNumbers }
    }

    private fun audit(kind: AuditKind, source: String, outcome: String) {
        auditLog?.record(
            AuditEntry(
                id = "cmp-${wallClockMs()}-$source",
                timeEpochMs = wallClockMs(),
                kind = kind,
                source = source,
                summaryCode = kind.name,
                outcome = outcome,
            ),
        )
    }

    companion object {
        const val DEFAULT_DAILY_CAP = 5
        const val DEFAULT_MIN_INTERVAL_MS = 45L * 60L * 1000L
        private val NUMBER_REGEX = Regex("""[0-9\u09E6-\u09EF]+(?:\.[0-9\u09E6-\u09EF]+)?""")
        private val DISMISS_PHRASES = listOf("birokto koro na", "eta ar bolo na", "বিরক্ত করো না", "এটা আর বলো না")
    }
}
