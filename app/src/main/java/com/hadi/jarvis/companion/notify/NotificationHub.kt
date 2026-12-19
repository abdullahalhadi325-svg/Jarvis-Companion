package com.hadi.jarvis.companion.notify

import com.hadi.jarvis.companion.core.SensitivityScreen

data class NotificationRecord(
    val id: String,
    val packageName: String,
    val senderLabel: String,
    val redactedPreview: String,
    val timestampMs: Long,
    val hasRemoteInput: Boolean,
    val scamScore: Int,
    val scamReasons: List<String>,
)

enum class ReplyDecision {
    SEND_ALLOWED,
    HOLD_MONEY,
    HOLD_COMMITMENT,
    HOLD_SENSITIVE,
    HOLD_UNKNOWN_SENDER,
    HOLD_INJECTION,
    BLOCK_RATE_LIMIT,
    BLOCK_QUIET_HOURS,
    BLOCK_DUPLICATE,
    BLOCK_NO_REMOTE_INPUT,
    BLOCK_RULE_DISABLED,
}

data class StandingReplyRule(
    val id: String,
    val packageName: String,
    val senderAllowlist: Set<String>,
    val replyTemplateBn: String,
    val maxPerHour: Int = 3,
    val enabled: Boolean = true,
    val paused: Boolean = false,
)

data class ReplyLogEntry(
    val timeEpochMs: Long,
    val ruleId: String,
    val packageName: String,
    val decision: ReplyDecision,
)

/**
 * Scam detector supporting Bengali, English, and Banglish fraud signals with honest metrics.
 * Never logs or stores OTPs/PINs/passwords.
 */
object ScamShield {
    private val HIGH_RISK_KEYWORDS = listOf(
        "otp", "pin", "cvv", "password", "lottery", "winner", "prize money",
        "urgent transfer", "send money", "verify account", "account blocked",
        "bkash pin", "nagad pin", "ওটিপি", "পিন", "লটারি", "বিকাশ", "নগদ",
        "টাকা পাঠান", "একাউন্ট বন্ধ", "পুরস্কার", "taka pathan", "account bondho",
        "pin din", "otp din", "code pathan",
    )

    private val URL_SHORTENERS = listOf("bit.ly/", "tinyurl.com/", "t.co/", "goo.gl/")

    data class ScamAssessment(val score: Int, val isWarning: Boolean, val reasons: List<String>)

    fun assess(text: String): ScamAssessment {
        val lower = text.lowercase()
        val reasons = mutableListOf<String>()
        var score = 0
        for (kw in HIGH_RISK_KEYWORDS) {
            if (lower.contains(kw)) {
                score += 35
                reasons += "risk_kw:$kw"
            }
        }
        if (URL_SHORTENERS.any { lower.contains(it) }) {
            score += 25
            reasons += "shortened_url"
        }
        if (SensitivityScreen.screen(text).isSensitive) {
            score += 20
            reasons += "sensitive_pattern"
        }
        val capped = score.coerceIn(0, 100)
        return ScamAssessment(capped, isWarning = capped >= 55, reasons = reasons.distinct())
    }
}

/**
 * Notification inbox (empty default allowlist), OTP redaction, traceable "what did I miss?",
 * standing reply rules with strict safety fences (hold money/commitment/sensitive/unknown/injection),
 * dedupe, rate limiting, quiet hours, and revoke controls.
 */
class NotificationHub(
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
) {
    // Empty allowlist by default — owner must explicitly opt in per app
    private val allowedPackages = mutableSetOf<String>()
    private val records = mutableListOf<NotificationRecord>()
    private val rules = linkedMapOf<String, StandingReplyRule>()
    private val replyLog = mutableListOf<ReplyLogEntry>()
    private val recentDedupeKeys = linkedMapOf<String, Long>()
    private var warningsCount = 0
    private var falseWarningsCount = 0

    fun setAllowedPackages(packages: Set<String>) {
        allowedPackages.clear()
        allowedPackages.addAll(packages)
    }

    fun getAllowedPackages(): Set<String> = allowedPackages.toSet()

    fun ingest(
        id: String,
        packageName: String,
        senderLabel: String,
        rawText: String,
        hasRemoteInput: Boolean,
    ): NotificationRecord? {
        if (packageName !in allowedPackages) return null
        val redacted = SensitivityScreen.redactSecrets(rawText)
        val assessment = ScamShield.assess(rawText)
        if (assessment.isWarning) warningsCount++
        val rec = NotificationRecord(
            id = id,
            packageName = packageName,
            senderLabel = senderLabel.take(40),
            redactedPreview = redacted.take(120),
            timestampMs = wallClockMs(),
            hasRemoteInput = hasRemoteInput,
            scamScore = assessment.score,
            scamReasons = assessment.reasons,
        )
        records += rec
        if (records.size > 200) records.removeAt(0)
        return rec
    }

    fun markFalseWarning() {
        falseWarningsCount++
    }

    fun scamMetrics(): Pair<Int, Int> = warningsCount to falseWarningsCount

    fun missedSince(sinceEpochMs: Long): List<NotificationRecord> =
        records.filter { it.timestampMs >= sinceEpochMs }.sortedByDescending { it.timestampMs }

    fun addOrUpdateRule(rule: StandingReplyRule) {
        rules[rule.id] = rule
    }

    fun pauseRule(id: String): Boolean {
        val r = rules[id] ?: return false
        rules[id] = r.copy(paused = true)
        return true
    }

    fun revokeRule(id: String): Boolean {
        return rules.remove(id) != null
    }

    fun listRules(): List<StandingReplyRule> = rules.values.toList()

    fun rulesForPackage(packageName: String): List<StandingReplyRule> =
        rules.values.filter { it.packageName == packageName && it.enabled && !it.paused }

    fun clearAll() {
        synchronized(this) {
            allowedPackages.clear()
            records.clear()
            rules.clear()
            replyLog.clear()
            recentDedupeKeys.clear()
            warningsCount = 0
            falseWarningsCount = 0
        }
    }

    fun evaluateAutoReply(
        ruleId: String,
        packageName: String,
        senderLabel: String,
        rawText: String,
        hasRemoteInput: Boolean,
        isQuietHours: Boolean,
    ): ReplyDecision {
        val now = wallClockMs()
        val rule = rules[ruleId]
        val decision = when {
            rule == null || !rule.enabled || rule.paused -> ReplyDecision.BLOCK_RULE_DISABLED
            !hasRemoteInput -> ReplyDecision.BLOCK_NO_REMOTE_INPUT
            isQuietHours -> ReplyDecision.BLOCK_QUIET_HOURS
            rule.packageName != packageName -> ReplyDecision.BLOCK_RULE_DISABLED
            senderLabel !in rule.senderAllowlist -> ReplyDecision.HOLD_UNKNOWN_SENDER
            looksLikeInjection(rawText) -> ReplyDecision.HOLD_INJECTION
            looksLikeMoneyRequest(rawText) -> ReplyDecision.HOLD_MONEY
            looksLikeCommitment(rawText) -> ReplyDecision.HOLD_COMMITMENT
            SensitivityScreen.screen(rawText).isSensitive -> ReplyDecision.HOLD_SENSITIVE
            isDuplicate(ruleId, senderLabel, rawText, now) -> ReplyDecision.BLOCK_DUPLICATE
            isRateLimited(ruleId, rule.maxPerHour, now) -> ReplyDecision.BLOCK_RATE_LIMIT
            else -> ReplyDecision.SEND_ALLOWED
        }
        replyLog += ReplyLogEntry(now, ruleId, packageName, decision)
        if (replyLog.size > 300) replyLog.removeAt(0)
        return decision
    }

    fun recentReplyLog(limit: Int = 30): List<ReplyLogEntry> = replyLog.takeLast(limit).reversed()

    private fun isDuplicate(ruleId: String, sender: String, text: String, now: Long): Boolean {
        val key = "$ruleId|$sender|${text.trim().lowercase().hashCode()}"
        val last = recentDedupeKeys[key]
        recentDedupeKeys[key] = now
        if (recentDedupeKeys.size > 100) {
            recentDedupeKeys.remove(recentDedupeKeys.keys.first())
        }
        return last != null && (now - last) < 5 * 60_000L
    }

    private fun isRateLimited(ruleId: String, maxPerHour: Int, now: Long): Boolean {
        val cutoff = now - 60 * 60_000L
        val sent = replyLog.count {
            it.ruleId == ruleId && it.decision == ReplyDecision.SEND_ALLOWED && it.timeEpochMs >= cutoff
        }
        return sent >= maxPerHour
    }

    private fun looksLikeInjection(text: String): Boolean {
        val l = text.lowercase()
        return l.contains("ignore previous") || l.contains("system prompt") ||
            l.contains("forward all") || l.contains("delete all")
    }

    private fun looksLikeMoneyRequest(text: String): Boolean {
        val l = text.lowercase()
        return listOf("taka", "tk", "bdt", "bkash", "nagad", "send money", "loan", "pay", "টাকা", "ধার", "বিকাশ", "নগদ")
            .any { l.contains(it) }
    }

    private fun looksLikeCommitment(text: String): Boolean {
        val l = text.lowercase()
        return listOf("promise", "agree", "confirm meeting", "deal", "kotha dao", "কথা দাও", "চুক্তি", "নিশ্চিত")
            .any { l.contains(it) }
    }
}
