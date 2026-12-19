package com.hadi.jarvis.companion.core

data class SentenceSplitResult(
    val completedSentences: List<String>,
    val remainder: String,
)

/**
 * Pure, stateless shared sentence chunker for Bengali danda (।), full stop,
 * question mark, and exclamation boundaries, guarding decimals, times, abbreviations,
 * and initials so partial streams never split mid-token.
 */
object SentenceChunker {

    private val ABBREVIATIONS = setOf(
        "dr", "mr", "mrs", "ms", "prof", "sr", "jr", "st", "vs", "etc",
        "no", "fig", "approx", "inc", "ltd", "co", "jan", "feb", "mar",
        "apr", "aug", "sept", "sep", "oct", "nov", "dec",
        "e.g", "i.e", "a.m", "p.m", "u.s", "u.k",
        "ড", "মো", "নং", "প্র", "ই",
    )

    fun splitCompleteSentences(buffer: String): SentenceSplitResult {
        if (buffer.isEmpty()) return SentenceSplitResult(emptyList(), "")
        val completed = mutableListOf<String>()
        var segmentStart = 0
        var i = 0
        while (i < buffer.length) {
            val ch = buffer[i]
            val isBoundaryChar = ch == '।' || ch == '.' || ch == '?' || ch == '!' || ch == '؟'
            if (isBoundaryChar && isTrueSentenceBoundary(buffer, i, ch)) {
                var end = i + 1
                while (end < buffer.length && buffer[end] in charArrayOf('"', '\'', ')', ']', '”', '’')) {
                    end++
                }
                val slice = buffer.substring(segmentStart, end).trim()
                if (slice.isNotEmpty()) {
                    completed += slice
                }
                while (end < buffer.length && buffer[end].isWhitespace()) {
                    end++
                }
                segmentStart = end
                i = end
                continue
            }
            i++
        }
        val remainder = if (segmentStart <= buffer.length) buffer.substring(segmentStart) else ""
        return SentenceSplitResult(completedSentences = completed, remainder = remainder)
    }

    fun flushRemainder(buffer: String): String? = buffer.trim().takeIf { it.isNotEmpty() }

    private fun isTrueSentenceBoundary(text: String, index: Int, ch: Char): Boolean {
        if (ch == '।' || ch == '?' || ch == '!' || ch == '؟') {
            return true
        }
        // ch == '.'
        // Guard ellipsis "..." — only split at the last dot of an ellipsis if followed by space/end
        if (index + 1 < text.length && text[index + 1] == '.') {
            return false
        }
        val prev = if (index > 0) text[index - 1] else null
        val next = if (index + 1 < text.length) text[index + 1] else null

        // Guard decimals / versions / time like 3.5, ১০.৩০, 1.2.3
        if (prev != null && next != null && prev.isDigitOrBengaliDigit() && next.isDigitOrBengaliDigit()) {
            return false
        }

        // Wait for at least one character after '.' before committing (streaming safety: "3." might become "3.5")
        if (next == null) {
            return false
        }

        // Must be followed by whitespace, quote, closing paren, or newline
        if (!next.isWhitespace() && next !in charArrayOf('"', '\'', ')', ']', '”', '’')) {
            return false
        }

        // Guard dotted multi-part tokens before the dot like "e.g." / "a.m." / "U.S."
        val wordBefore = extractTokenBeforeDot(text, index)
        if (wordBefore.isNotEmpty()) {
            val normalized = wordBefore.lowercase()
            if (normalized in ABBREVIATIONS) {
                return false
            }
            // Guard single Latin or Bengali initial letter like "A. Rahman" or "ক. খ."
            if (wordBefore.length == 1 && wordBefore[0].isLetter()) {
                return false
            }
        }
        return true
    }

    private fun extractTokenBeforeDot(text: String, dotIndex: Int): String {
        var start = dotIndex - 1
        while (start >= 0 && !text[start].isWhitespace() && text[start] != '(' && text[start] != '"' && text[start] != '\'') {
            start--
        }
        return text.substring(start + 1, dotIndex)
    }

    private fun Char.isDigitOrBengaliDigit(): Boolean =
        this in '0'..'9' || this in '\u09E6'..'\u09EF'
}

enum class SensitivityCategory {
    OTP_PIN_PASSWORD,
    BANKING_MONEY,
    PRECISE_LOCATION,
    HEALTH,
    PERSONAL_IDENTIFIER,
    PRIVATE_FAMILY,
}

data class SensitivityResult(
    val isSensitive: Boolean,
    val categories: Set<SensitivityCategory>,
    val redactedText: String,
)

/**
 * Pure, stateless deterministic sensitivity screen & secret redactor shared across
 * router, local LLM, context, and online request assembler.
 */
object SensitivityScreen {

    const val REDACTED_TOKEN = "[REDACTED]"

    private val API_KEY_OR_TOKEN_REGEX = Regex(
        """\b(?:AIza[0-9A-Za-z_-]{16,}|sk-or-v1-[0-9A-Za-z]{16,}|sk-[0-9A-Za-z_-]{16,}|gsk_[0-9A-Za-z_-]{16,}|ghp_[0-9A-Za-z]{16,}|Bearer\s+[0-9A-Za-z._-]{12,})\b""",
    )

    private val LABELED_SECRET_REGEX = Regex(
        """(?i)\b(?:your\s+|my\s+|the\s+)?(?:secret\s+|private\s+|gopon\s+)?(otp|pin|password|passcode|passphrase|cvv|cvc|token|auth_code|mpin|verification\s+code|code|secret|ওটিপি|পিন|পাসওয়ার্ড|গোপন\s+কোড|কোড)\b(\s*(?:is|হলো|হল|:|=|-)?\s*)([A-Za-z0-9@#._-]{3,32})""",
    )

    private val CONTEXTUAL_OTP_DIGITS_REGEX = Regex(
        """(?i)(?:\b(?:otp|pin|code|password|passcode|verification|verify|ওটিপি|পিন|ভেরিফিকেশন)\b[^\d\n]{0,24})(\b[0-9\u09E6-\u09EF]{3,8}\b)""",
    )

    private val BANK_ACCOUNT_OR_CARD_DIGITS_REGEX = Regex(
        """\b(?:\d[ -]?){11,19}\b""",
    )

    private val PASSWORD_CONTEXT_KEYWORDS = listOf(
        "otp", "pin", "mpin", "password", "passcode", "passphrase", "cvv", "cvc",
        "secret key", "api key", "access token", "bearer ",
        "ওটিপি", "পিন", "পাসওয়ার্ড", "গোপন কোড",
    )

    private val BANKING_KEYWORDS = listOf(
        "bank", "account number", "routing", "iban", "credit card", "debit card",
        "bkash", "nagad", "rocket", "upay", "send money", "money transfer", "balance",
        "salary", "transaction", "bdt", "taka", "payment",
        "ব্যাংক", "অ্যাকাউন্ট", "বিকাশ", "নগদ", "রকেট", "উপায়", "টাকা পাঠ", "বেতন", "পেমেন্ট",
    )

    private val LOCATION_KEYWORDS = listOf(
        "latitude", "longitude", "gps", "coordinates", "home address", "exact location",
        "my address", "live location", "street address",
        "বাসার ঠিকানা", "সঠিক অবস্থান", "লোকেশন", "ঠিকানা",
    )

    private val HEALTH_KEYWORDS = listOf(
        "diagnosis", "prescription", "blood group", "blood pressure", "blood sugar",
        "diabetes", "symptom", "medical report", "hospital", "medicine", "doctor",
        "প্রেসক্রিপশন", "রক্তের গ্রুপ", "রোগ", "ওষুধ", "চিকিৎসা", "ডাক্তার", "অসুখ",
    )

    private val IDENTIFIER_KEYWORDS = listOf(
        "nid", "national id", "passport", "birth certificate", "ssn", "social security",
        "driving license", "tin number", "tax id",
        "এনআইডি", "জাতীয় পরিচয়পত্র", "পাসপোর্ট", "জন্ম নিবন্ধন",
    )

    private val FAMILY_KEYWORDS = listOf(
        "private family", "family secret", "personal diary", "divorce", "marital",
        "পারিবারিক", "ব্যক্তিগত গোপন", "সংসার",
    )

    fun screen(
        text: String,
        externalSensitiveVerdict: Boolean = false,
    ): SensitivityResult {
        val categories = linkedSetOf<SensitivityCategory>()
        var redacted = redactSecrets(text)
        val hasSecretReplacement = redacted != text

        val lower = text.lowercase()
        if (hasSecretReplacement || PASSWORD_CONTEXT_KEYWORDS.any { lower.contains(it) }) {
            categories += SensitivityCategory.OTP_PIN_PASSWORD
        }
        if (BANKING_KEYWORDS.any { lower.contains(it) } || BANK_ACCOUNT_OR_CARD_DIGITS_REGEX.containsMatchIn(text)) {
            categories += SensitivityCategory.BANKING_MONEY
            redacted = BANK_ACCOUNT_OR_CARD_DIGITS_REGEX.replace(redacted, REDACTED_TOKEN)
        }
        if (LOCATION_KEYWORDS.any { lower.contains(it) }) {
            categories += SensitivityCategory.PRECISE_LOCATION
        }
        if (HEALTH_KEYWORDS.any { lower.contains(it) }) {
            categories += SensitivityCategory.HEALTH
        }
        if (IDENTIFIER_KEYWORDS.any { lower.contains(it) }) {
            categories += SensitivityCategory.PERSONAL_IDENTIFIER
        }
        if (FAMILY_KEYWORDS.any { lower.contains(it) }) {
            categories += SensitivityCategory.PRIVATE_FAMILY
        }

        val isSensitive = externalSensitiveVerdict || categories.isNotEmpty()
        return SensitivityResult(
            isSensitive = isSensitive,
            categories = categories,
            redactedText = redacted,
        )
    }

    fun redactSecrets(text: String): String {
        if (text.isEmpty()) return text
        var out = API_KEY_OR_TOKEN_REGEX.replace(text, REDACTED_TOKEN)
        out = LABELED_SECRET_REGEX.replace(out) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}$REDACTED_TOKEN"
        }
        out = CONTEXTUAL_OTP_DIGITS_REGEX.replace(out) { match ->
            val full = match.value
            val digits = match.groupValues[1]
            full.removeSuffix(digits) + REDACTED_TOKEN
        }
        return out
    }
}

/** Composition-root hook so speech boot receiver can reschedule alarms without referencing prayer. */
object AlarmRescheduleHook {
    @Volatile
    var handler: ((android.content.Context) -> Unit)? = null
}
