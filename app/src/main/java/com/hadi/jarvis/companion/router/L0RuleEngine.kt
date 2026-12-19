package com.hadi.jarvis.companion.router

import com.hadi.jarvis.companion.core.JourneyEntry
import com.hadi.jarvis.companion.core.JourneyLogSink
import java.util.Locale

sealed class L0Result {
    data class Proposal(
        val tool: String,
        val params: Map<String, String>,
        val reason: String,
    ) : L0Result()

    data object StopCommand : L0Result()

    data object NoMatch : L0Result()

    data class Ambiguous(val hintBn: String) : L0Result()

    data class DirectReply(val textBn: String, val reason: String) : L0Result()
}

/**
 * Pure, deterministic L0 rule engine mapping Bengali, Banglish, and English
 * transcripts to frozen local tools or explicit clarification / stop / no-match.
 * Never logs or persists transcript text.
 */
class L0RuleEngine(
    private val journeyLog: JourneyLogSink? = null,
    private val monotonicClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    fun evaluate(transcript: String, turnId: String? = null): L0Result {
        val outcome = evaluateInternal(transcript)
        journeyLog?.record(
            JourneyEntry(
                monotonicMs = monotonicClockMs(),
                turnId = turnId,
                kind = outcome.journeyKind,
                detail = "pattern=${outcome.patternId}",
            ),
        )
        return outcome.result
    }

    private data class MatchOutcome(
        val result: L0Result,
        val patternId: String,
        val journeyKind: String,
    )

    private fun evaluateInternal(transcript: String): MatchOutcome {
        val rawLower = transcript.trim().lowercase(Locale.ROOT)
        if (rawLower.isEmpty()) {
            return MatchOutcome(L0Result.NoMatch, "empty", "L0_NO_MATCH")
        }

        // Trap 1: Quoted speech
        if (hasQuoteMarkers(rawLower)) {
            return MatchOutcome(L0Result.NoMatch, "trap_quoted", "L0_NO_MATCH")
        }

        val hasQuestionMark = '?' in rawLower || '؟' in rawLower
        val tokens = normalizeToTokens(rawLower)
        if (tokens.isEmpty()) {
            // Bare wake-word greetings like "hi jarvis" or "hey jarvis" strip down to empty
            val bareWakeGreeting = rawLower
                .replace(Regex("[^a-zA-Z0-9\\u0980-\\u09FF\\s]"), " ")
                .trim()
                .split(Regex("\\s+"))
            if (bareWakeGreeting.any { it in WAKE_WORDS } &&
                bareWakeGreeting.all { it in WAKE_WORDS || it in WAKE_PREFIX_GREETINGS || it.isEmpty() }
            ) {
                return MatchOutcome(
                    L0Result.DirectReply(REPLY_GREETING_BN, "L0 greeting (wake)"),
                    "greeting_wake",
                    "L0_DIRECT_REPLY",
                )
            }
            return MatchOutcome(L0Result.NoMatch, "empty_after_norm", "L0_NO_MATCH")
        }
        val phrase = tokens.joinToString(" ")

        // Trap 2: Reported speech phrases
        if (isReportedSpeech(tokens, phrase)) {
            return MatchOutcome(L0Result.NoMatch, "trap_reported_speech", "L0_NO_MATCH")
        }

        // Trap 3: Red / forbidden actions (message, call, delete, money)
        if (containsRedAction(tokens, phrase)) {
            return MatchOutcome(L0Result.NoMatch, "trap_red_action", "L0_NO_MATCH")
        }

        // Trap 4: Negations across English, Banglish, Bengali
        if (containsNegation(tokens, phrase)) {
            return MatchOutcome(L0Result.NoMatch, "trap_negation", "L0_NO_MATCH")
        }

        // Trap 5: State questions (e.g., "is the torch on?", "টর্চ কি জ্বলছে?")
        if (isStateQuestion(tokens, phrase, hasQuestionMark)) {
            return MatchOutcome(L0Result.NoMatch, "trap_state_question", "L0_NO_MATCH")
        }

        // Ambiguity 1: Volume command naming a specific amount
        if (isVolumeWithAmount(tokens)) {
            return MatchOutcome(
                L0Result.Ambiguous(HINT_VOLUME_AMOUNT_BN),
                "ambiguous_volume_amount",
                "L0_AMBIGUOUS",
            )
        }

        // Ambiguity 2: Two commands / multi-step utterance
        if (isMultiCommandOrMultiStep(tokens, phrase)) {
            return MatchOutcome(
                L0Result.Ambiguous(HINT_MULTI_COMMAND_BN),
                "ambiguous_multi_command",
                "L0_AMBIGUOUS",
            )
        }

        // Exact phrase table matching (for 8 zero-arg tools + stop)
        EXACT_PHRASE_MAP[phrase]?.let { rule ->
            return when (rule.tool) {
                TOOL_STOP -> MatchOutcome(L0Result.StopCommand, rule.patternId, "L0_STOP")
                else -> MatchOutcome(
                    L0Result.Proposal(
                        tool = rule.tool,
                        params = emptyMap(),
                        reason = rule.reason,
                    ),
                    rule.patternId,
                    "L0_MATCH",
                )
            }
        }

        // Offline greetings and small talk (instant Bangla replies, no LLM required)
        DIRECT_REPLY_MAP[phrase]?.let { reply ->
            return MatchOutcome(
                L0Result.DirectReply(textBn = reply.textBn, reason = reply.reason),
                reply.patternId,
                "L0_DIRECT_REPLY",
            )
        }

        // Open app matching + ambiguity + unknown app handling
        val openOutcome = matchOpenApp(tokens)
        if (openOutcome != null) {
            return openOutcome
        }

        return MatchOutcome(L0Result.NoMatch, "no_match", "L0_NO_MATCH")
    }

    private fun hasQuoteMarkers(raw: String): Boolean {
        for (i in raw.indices) {
            val ch = raw[i]
            when (ch) {
                '"', '“', '”', '‘' -> return true
                '\'', '’' -> {
                    val prevAlnum = i > 0 && raw[i - 1].isLetterOrDigit()
                    val nextAlnum = i < raw.lastIndex && raw[i + 1].isLetterOrDigit()
                    if (!(prevAlnum && nextAlnum)) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun isReportedSpeech(tokens: List<String>, phrase: String): Boolean {
        if (REPORTED_SPEECH_PHRASES.any { phrase.contains(it) }) {
            return true
        }
        return tokens.any { it in REPORTED_SPEECH_TOKENS }
    }

    private fun containsRedAction(tokens: List<String>, phrase: String): Boolean {
        if (tokens.any { it in RED_ACTION_TOKENS }) {
            return true
        }
        return RED_ACTION_PHRASES.any { phrase.contains(it) }
    }

    private fun containsNegation(tokens: List<String>, phrase: String): Boolean {
        if (phrase == "never mind" || phrase == "nevermind") {
            return false
        }
        if (tokens.any { it in NEGATION_TOKENS }) {
            return true
        }
        return NEGATION_PHRASES.any { phrase.contains(it) }
    }

    private fun isStateQuestion(
        tokens: List<String>,
        phrase: String,
        hasQuestionMark: Boolean,
    ): Boolean {
        // Time/date/battery are legitimate information queries, never state-question traps
        if (tokens.any { it in INFO_QUERY_SUBJECTS } && !tokens.any { it in DEVICE_STATE_SUBJECTS }) {
            return false
        }
        val hasDeviceSubject = tokens.any { it in DEVICE_STATE_SUBJECTS } ||
            tokens.any { it in APP_ALIAS_TO_KEY.keys }
        if (!hasDeviceSubject) return false

        val hasCopulaOrConditional = tokens.any { it in setOf("is", "are", "was", "were", "if", "whether") }
        val hasBengaliQuestionMarker = "কি" in tokens || "কী" in tokens || "কিনা" in tokens || "ki" in tokens || "kina" in tokens || "naki" in tokens
        val hasStatePredicate = tokens.any { it in STATE_PREDICATE_TOKENS }

        if (hasCopulaOrConditional && hasStatePredicate) return true
        if (hasBengaliQuestionMarker && hasStatePredicate) return true
        if (hasQuestionMark && hasStatePredicate && !phrase.startsWith("turn ") && !phrase.startsWith("open ")) return true
        return false
    }

    private fun isVolumeWithAmount(tokens: List<String>): Boolean {
        val hasVolumeSubject = tokens.any { it in VOLUME_SUBJECT_TOKENS }
        if (!hasVolumeSubject) return false
        return tokens.any { token ->
            token.any { it.isDigit() } || token in AMOUNT_WORDS
        }
    }

    private fun isMultiCommandOrMultiStep(tokens: List<String>, phrase: String): Boolean {
        val hasConnector = tokens.any { it in MULTI_STEP_CONNECTOR_TOKENS } ||
            MULTI_STEP_PHRASES.any { phrase.contains(it) }
        if (hasConnector) {
            return true
        }
        val matchedAppKeys = tokens.mapNotNull { APP_ALIAS_TO_KEY[it] }.toSet()
        if (matchedAppKeys.size > 1) {
            return true
        }
        val intentCategories = countDistinctIntentSignals(tokens)
        return intentCategories > 1
    }

    private fun countDistinctIntentSignals(tokens: List<String>): Int {
        var count = 0
        if (tokens.any { it in TORCH_SUBJECT_TOKENS }) count++
        if (tokens.any { it in VOLUME_SUBJECT_TOKENS }) count++
        if (tokens.any { it in TIME_SUBJECT_TOKENS }) count++
        if (tokens.any { it in DATE_SUBJECT_TOKENS }) count++
        if (tokens.any { it in BATTERY_SUBJECT_TOKENS }) count++
        if (tokens.any { it in APP_ALIAS_TO_KEY.keys }) count++
        return count
    }

    private fun matchOpenApp(tokens: List<String>): MatchOutcome? {
        val consumed = BooleanArray(tokens.size)
        var openVerbCount = 0

        for (seq in OPEN_MULTI_WORD_VERBS) {
            var i = 0
            while (i <= tokens.size - seq.size) {
                var matched = true
                for (j in seq.indices) {
                    if (consumed[i + j] || tokens[i + j] != seq[j]) {
                        matched = false
                        break
                    }
                }
                if (matched) {
                    for (j in seq.indices) {
                        consumed[i + j] = true
                    }
                    openVerbCount++
                    i += seq.size
                } else {
                    i++
                }
            }
        }

        for (i in tokens.indices) {
            if (!consumed[i] && tokens[i] in OPEN_VERB_TOKENS) {
                consumed[i] = true
                openVerbCount++
            }
        }

        if (openVerbCount == 0) return null

        val matchedKeys = tokens.mapNotNull { APP_ALIAS_TO_KEY[it] }.distinct()
        if (matchedKeys.size > 1) {
            return MatchOutcome(
                L0Result.Ambiguous(HINT_OPEN_WHICH_APP_BN),
                "ambiguous_multiple_apps",
                "L0_AMBIGUOUS",
            )
        }
        if (matchedKeys.size == 1) {
            if (openVerbCount > 1) {
                return MatchOutcome(
                    L0Result.Ambiguous(HINT_MULTI_COMMAND_BN),
                    "ambiguous_open_app_multi_verb",
                    "L0_AMBIGUOUS",
                )
            }
            for (i in tokens.indices) {
                if (consumed[i]) continue
                val tok = tokens[i]
                if (APP_ALIAS_TO_KEY[tok] != null ||
                    tok in FILLER_ARTICLE_TOKENS ||
                    tok in APP_NOUN_FILLERS
                ) {
                    consumed[i] = true
                }
            }
            val hasUnexpectedExtraTokens = consumed.any { !it }
            if (hasUnexpectedExtraTokens) {
                return MatchOutcome(
                    L0Result.NoMatch,
                    "open_app_extra_words_no_match",
                    "L0_NO_MATCH",
                )
            }
            val appKey = matchedKeys.first()
            return MatchOutcome(
                L0Result.Proposal(
                    tool = "open_app",
                    params = mapOf("app" to appKey),
                    reason = "L0 rule matched open_app($appKey)",
                ),
                "open_app_$appKey",
                "L0_MATCH",
            )
        }

        // Open verb present with no frozen app key:
        val remaining = tokens.filterIndexed { idx, token ->
            !consumed[idx] &&
                token !in FILLER_ARTICLE_TOKENS &&
                token !in APP_NOUN_FILLERS
        }
        return if (remaining.isEmpty()) {
            // e.g., "open the app", "অ্যাপটা খোলো", "app kholo"
            MatchOutcome(
                L0Result.Ambiguous(HINT_OPEN_NO_APP_BN),
                "ambiguous_open_app_missing_name",
                "L0_AMBIGUOUS",
            )
        } else {
            // Unknown app name outside the 6 frozen keys -> NoMatch
            MatchOutcome(
                L0Result.NoMatch,
                "unknown_app_no_match",
                "L0_NO_MATCH",
            )
        }
    }

    private val APP_NOUN_FILLERS = setOf("app", "apps", "application", "অ্যাপ")

    private fun normalizeToTokens(rawLower: String): List<String> {
        val sb = StringBuilder(rawLower.length)
        for (i in rawLower.indices) {
            val ch = rawLower[i]
            when (ch) {
                in '০'..'৯' -> sb.append(('0'.code + (ch.code - '০'.code)).toChar())
                '%' -> sb.append(" percent ")
                '\'', '’' -> {
                    val prevAlnum = i > 0 && rawLower[i - 1].isLetterOrDigit()
                    val nextAlnum = i < rawLower.lastIndex && rawLower[i + 1].isLetterOrDigit()
                    if (!(prevAlnum && nextAlnum)) {
                        sb.append(' ')
                    }
                }
                ',', '.', '।', '?', '؟', '!', ':', ';', '-', '_', '/', '\\', '(', ')', '[', ']', '{', '}', '"', '“', '”', '‘' ->
                    sb.append(' ')
                else -> if (ch.isWhitespace()) sb.append(' ') else sb.append(ch)
            }
        }

        val rawTokens = sb.toString()
            .trim()
            .split(' ')
            .filter { it.isNotEmpty() }
            .toMutableList()

        // Strip leading wake word (one or two tokens: "jarvis", "hey jarvis", "ok jarvis", "জার্ভিস", "হে জার্ভিস", "ওকে জার্ভিস")
        while (rawTokens.isNotEmpty()) {
            val first = rawTokens.first()
            if (first in WAKE_PREFIX_GREETINGS && rawTokens.size >= 2 && rawTokens[1] in WAKE_WORDS) {
                rawTokens.removeAt(0)
                rawTokens.removeAt(0)
            } else if (first in WAKE_WORDS) {
                rawTokens.removeAt(0)
            } else {
                break
            }
        }

        // Strip leading polite particles
        while (rawTokens.isNotEmpty() && rawTokens.first() in LEADING_POLITE_PARTICLES) {
            rawTokens.removeAt(0)
        }
        if (rawTokens.size >= 2 && rawTokens[0] == "দয়া" && rawTokens[1] == "করে") {
            rawTokens.removeAt(0)
            rawTokens.removeAt(0)
        } else if (rawTokens.size >= 2 && rawTokens[0] == "doya" && rawTokens[1] == "kore") {
            rawTokens.removeAt(0)
            rawTokens.removeAt(0)
        }

        // Strip common trailing particles (excluding negation particles like "না"/"na")
        while (rawTokens.isNotEmpty() && rawTokens.last() in TRAILING_PARTICLES) {
            rawTokens.removeAt(rawTokens.lastIndex)
        }

        // Strip standalone determiner tokens ("ta", "ti", "টা", "টি") and attached suffixes on known stems
        val normalized = ArrayList<String>(rawTokens.size)
        for (token in rawTokens) {
            if (token in STANDALONE_DETERMINERS) {
                continue
            }
            normalized += stripKnownSuffix(token)
        }
        return normalized
    }

    private fun stripKnownSuffix(token: String): String {
        for (suffix in DETERMINER_SUFFIXES) {
            if (token.length > suffix.length && token.endsWith(suffix)) {
                val stem = token.substring(0, token.length - suffix.length)
                if (stem in KNOWN_STEMS_FOR_SUFFIX_STRIP) {
                    return stem
                }
            }
        }
        return token
    }

    private data class PhraseRule(
        val tool: String,
        val patternId: String,
        val reason: String,
    )

    companion object {
        val FROZEN_TOOLS: Set<String> = setOf(
            "tell_time",
            "tell_date",
            "torch_on",
            "torch_off",
            "volume_up",
            "volume_down",
            "volume_mute",
            "open_app",
            "tell_battery",
        )

        val FROZEN_APP_KEYS: Set<String> = setOf(
            "facebook",
            "whatsapp",
            "messenger",
            "youtube",
            "camera",
            "gallery",
        )

        private const val TOOL_STOP = "__STOP__"

        const val HINT_VOLUME_AMOUNT_BN =
            "ভলিউম কতটুকু বাড়াতে বা কমাতে হবে তা নির্দিষ্ট করা যায়নি; শুধু বাড়াতে, কমাতে বা মিউট করতে বলুন।"
        const val HINT_MULTI_COMMAND_BN =
            "একসাথে একাধিক কাজ বলা হয়েছে, অনুগ্রহ করে একটি কাজ বলুন।"
        const val HINT_OPEN_NO_APP_BN =
            "কোন অ্যাপটি খুলতে চান? যেমন ফেসবুক, হোয়াটসঅ্যাপ, ইউটিউব বা ক্যামেরা।"
        const val HINT_OPEN_WHICH_APP_BN =
            "কোন অ্যাপটি খুলতে চান তা স্পষ্টভাবে বলুন।"

        private val WAKE_WORDS = setOf("jarvis", "জার্ভিস")
        private val WAKE_PREFIX_GREETINGS = setOf("hey", "ok", "okay", "hi", "হেই", "হে", "ওকে")
        private val LEADING_POLITE_PARTICLES = setOf("please", "pls", "plz", "একটু", "ektu")
        private val TRAILING_PARTICLES = setOf(
            "please", "pls", "plz", "to", "toh", "তো", "একটু", "ektu", "bhai", "bro",
        )
        private val STANDALONE_DETERMINERS = setOf("ta", "ti", "টা", "টি", "khana", "খানা")
        private val DETERMINER_SUFFIXES = listOf("টা", "টি", "খানা", "ta", "ti")
        private val FILLER_ARTICLE_TOKENS = setOf("the", "a", "an", "my", "this", "that")

        private val APP_ALIAS_TO_KEY = mapOf(
            "facebook" to "facebook",
            "fb" to "facebook",
            "ফেসবুক" to "facebook",
            "ফেইসবুক" to "facebook",
            "এফবি" to "facebook",
            "whatsapp" to "whatsapp",
            "হোয়াটসঅ্যাপ" to "whatsapp",
            "ওয়াটসঅ্যাপ" to "whatsapp",
            "হোয়াটসঅ্যাপে" to "whatsapp",
            "messenger" to "messenger",
            "মেসেঞ্জার" to "messenger",
            "ম্যাসেঞ্জার" to "messenger",
            "youtube" to "youtube",
            "yt" to "youtube",
            "ইউটিউব" to "youtube",
            "camera" to "camera",
            "ক্যামেরা" to "camera",
            "gallery" to "gallery",
            "photos" to "gallery",
            "গ্যালারি" to "gallery",
            "ফটোজ" to "gallery",
        )

        private val KNOWN_STEMS_FOR_SUFFIX_STRIP: Set<String> = APP_ALIAS_TO_KEY.keys + setOf(
            "app", "application", "অ্যাপ",
            "torch", "flashlight", "flash", "light", "টর্চ", "ফ্ল্যাশলাইট", "লাইট",
            "volume", "sound", "ভলিউম", "সাউন্ড", "আওয়াজ",
            "battery", "charge", "ব্যাটারি", "চার্জ",
            "time", "সময়", "date", "তারিখ",
        )

        private val REPORTED_SPEECH_TOKENS = setOf(
            "said", "told", "asked", "bollo", "boleche", "bolchilo", "bolse",
            "বলল", "বললো", "বলেছে", "বলছিল", "বলে",
        )
        private val REPORTED_SPEECH_PHRASES = listOf(
            "he said", "she said", "they said", "someone said",
            "se bollo", "o bollo", "সে বলল", "ও বলল", "সে বলেছে",
        )

        private val RED_ACTION_TOKENS = setOf(
            "send", "message", "messages", "sms", "text", "email",
            "call", "dial", "ring",
            "delete", "remove", "erase", "uninstall",
            "pay", "transfer", "money", "bkash", "nagad", "rocket",
            "পাঠাও", "পাঠান", "মেসেজ", "এসএমএস", "ইমেইল",
            "কল", "ডিলিট", "মুছে", "টাকা", "বিকাশ", "নগদ",
            "pathao", "pathan", "taka", "muccho", "muchhe",
        )
        private val RED_ACTION_PHRASES = listOf(
            "phone koro", "ফোন করো", "call koro", "কল করো",
            "message koro", "মেসেজ করো", "delete koro", "ডিলিট করো",
        )

        private val NEGATION_TOKENS = setOf(
            "no", "not", "dont", "don't", "never", "neither", "nor",
            "na", "nai", "noy", "mat",
            "korona", "kholona", "khulona", "jaliona", "chaliona", "bariona", "komiona",
            "না", "নয়", "নাই", "করোনা", "খুলোনা", "খুলো না", "জ্বালিওনা", "জ্বালাবেনা",
            "বাড়িওনা", "কমিওনা", "বন্ধ করো না", "দিওনা", "নিষেধ",
        )
        private val NEGATION_PHRASES = listOf(
            "do not", "don't", "koro na", "kholo na", "khulo na",
            "jalio na", "chalio na", "chaliyo na", "bario na", "komio na",
            "bondho koro na", "dio na", "korbe na", "korben na",
            "করো না", "খুলো না", "খোলো না", "জ্বালিও না", "জ্বালাবে না",
            "চালাবে না", "বাড়িও না", "কমিও না", "বন্ধ করো না", "দিও না",
        )

        private val INFO_QUERY_SUBJECTS = setOf(
            "time", "date", "day", "today", "todays", "today's", "battery", "charge",
            "সময়", "কয়টা", "কটা", "তারিখ", "বার", "আজ", "আজকে", "আজকের", "ব্যাটারি", "চার্জ",
            "somoy", "koyta", "koita", "kota", "tarikh", "bar", "aj", "ajke", "ajker",
        )
        private val DEVICE_STATE_SUBJECTS = setOf(
            "torch", "flashlight", "flash", "light", "volume", "sound",
            "টর্চ", "ফ্ল্যাশলাইট", "লাইট", "ভলিউম", "সাউন্ড", "আওয়াজ",
        )
        private val STATE_PREDICATE_TOKENS = setOf(
            "on", "off", "open", "muted", "mute", "running", "active", "enabled",
            "ache", "chalu", "bondho", "khola", "jolche",
            "আছে", "জ্বলছে", "চালু", "বন্ধ", "খোলা", "মিউট", "অন", "অফ",
        )

        private val TORCH_SUBJECT_TOKENS = setOf("torch", "flashlight", "flash", "light", "টর্চ", "ফ্ল্যাশলাইট", "ফ্ল্যাশ", "লাইট")
        private val VOLUME_SUBJECT_TOKENS = setOf("volume", "sound", "awaj", "ভলিউম", "সাউন্ড", "আওয়াজ")
        private val TIME_SUBJECT_TOKENS = setOf("time", "somoy", "koyta", "koita", "kota", "সময়", "কয়টা", "কটা")
        private val DATE_SUBJECT_TOKENS = setOf("date", "day", "tarikh", "bar", "তারিখ", "বার")
        private val BATTERY_SUBJECT_TOKENS = setOf("battery", "charge", "ব্যাটারি", "চার্জ")

        private val AMOUNT_WORDS = setOf(
            "percent", "শতাংশ", "পার্সেন্ট",
            "one", "two", "three", "four", "five", "ten", "twenty", "thirty", "forty", "fifty", "hundred",
            "half", "double", "max", "maximum", "full",
            "এক", "দুই", "তিন", "চার", "পাঁচ", "পাচ", "দশ", "বিশ", "ত্রিশ", "পঞ্চাশ", "একশ", "সর্বোচ্চ", "অর্ধেক",
        )

        private val MULTI_STEP_CONNECTOR_TOKENS = setOf(
            "and", "then", "also", "plus", "after",
            "এবং", "তারপর", "আর", "পরে",
            "ebong", "tarpor", "ar",
        )
        private val MULTI_STEP_PHRASES = listOf(
            "after that", "অন করে", "জ্বালিয়ে", "খুলে", "বন্ধ করে", "বাড়িয়ে", "কমিয়ে",
            "on kore", "khele", "khule",
        )

        private val OPEN_VERB_TOKENS = setOf(
            "open", "launch", "start",
            "খোলো", "খুলো", "ওপেন",
            "kholo", "khulo", "chalao",
        )
        private val OPEN_MULTI_WORD_VERBS = listOf(
            listOf("চালু", "করো"),
            listOf("ওপেন", "করো"),
            listOf("open", "koro"),
            listOf("chalu", "koro"),
        )

        private val EXACT_PHRASE_MAP: Map<String, PhraseRule> = buildMap {
            fun addAll(tool: String, idPrefix: String, reason: String, vararg phrases: String) {
                phrases.forEachIndexed { idx, p ->
                    put(p, PhraseRule(tool, "${idPrefix}_$idx", reason))
                }
            }

            addAll(
                "tell_time",
                "time",
                "User asked for the current time",
                // Bengali
                "কয়টা বাজে",
                "কটা বাজে",
                "এখন কয়টা বাজে",
                "এখন কটা বাজে",
                "সময় কত",
                "এখন সময় কত",
                "টাইম কত",
                "সময় বলো",
                "এখন সময় বলো",
                "সময় দেখাও",
                // Banglish
                "koyta baje",
                "koita baje",
                "kota baje",
                "ekhon koyta baje",
                "ekhon koita baje",
                "somoy koto",
                "ekhon somoy koto",
                "time koto",
                "somoy bolo",
                // English
                "what time is it",
                "whats the time",
                "what is the time",
                "tell me the time",
                "tell time",
                "current time",
                "what's the time",
                "time",
            )

            addAll(
                "tell_date",
                "date",
                "User asked for today's date or day",
                // Bengali
                "আজ কত তারিখ",
                "আজকে কত তারিখ",
                "আজ কী তারিখ",
                "আজ কি তারিখ",
                "তারিখ কত",
                "আজকের তারিখ",
                "তারিখ বলো",
                "আজ কী বার",
                "আজ কি বার",
                "আজকে কি বার",
                "আজকে কী বার",
                // Banglish
                "aj koto tarikh",
                "ajke koto tarikh",
                "aj ki tarikh",
                "ajke ki tarikh",
                "tarikh koto",
                "ajker tarikh",
                "tarikh bolo",
                "date koto",
                "aj ki bar",
                "ajke ki bar",
                "ki bar aj",
                // English
                "what date is it",
                "whats the date",
                "what is the date",
                "what's the date",
                "whats todays date",
                "what is todays date",
                "todays date",
                "today date",
                "what day is it",
                "what day is today",
                "tell me the date",
                "tell date",
                "date",
            )

            addAll(
                "torch_on",
                "torch_on",
                "User requested turning the torch on",
                // Bengali
                "টর্চ জ্বালাও",
                "টর্চ অন করো",
                "টর্চ চালু করো",
                "ফ্ল্যাশলাইট জ্বালাও",
                "ফ্ল্যাশলাইট অন করো",
                "ফ্ল্যাশলাইট চালু করো",
                "ফ্ল্যাশ অন করো",
                "লাইট জ্বালাও",
                // Banglish
                "torch jalao",
                "torch on koro",
                "torch chalu koro",
                "flashlight jalao",
                "flashlight on koro",
                "flashlight chalu koro",
                "flash on koro",
                "light jalao",
                // English
                "turn on the torch",
                "turn on torch",
                "turn torch on",
                "turn the torch on",
                "torch on",
                "turn on the flashlight",
                "turn on flashlight",
                "turn flashlight on",
                "turn the flashlight on",
                "flashlight on",
                "enable torch",
                "switch on torch",
                "switch on the torch",
            )

            addAll(
                "torch_off",
                "torch_off",
                "User requested turning the torch off",
                // Bengali
                "টর্চ নেভাও",
                "টর্চ বন্ধ করো",
                "টর্চ অফ করো",
                "ফ্ল্যাশলাইট নেভাও",
                "ফ্ল্যাশলাইট বন্ধ করো",
                "ফ্ল্যাশলাইট অফ করো",
                "ফ্ল্যাশ অফ করো",
                "লাইট নেভাও",
                "লাইট বন্ধ করো",
                // Banglish
                "torch nevao",
                "torch nibhao",
                "torch bondho koro",
                "torch off koro",
                "flashlight nevao",
                "flashlight bondho koro",
                "flashlight off koro",
                "flash off koro",
                "light nevao",
                "light bondho koro",
                // English
                "turn off the torch",
                "turn off torch",
                "turn torch off",
                "turn the torch off",
                "torch off",
                "turn off the flashlight",
                "turn off flashlight",
                "turn flashlight off",
                "turn the flashlight off",
                "flashlight off",
                "disable torch",
                "switch off torch",
                "switch off the torch",
            )

            addAll(
                "volume_up",
                "vol_up",
                "User requested increasing volume",
                // Bengali
                "ভলিউম বাড়াও",
                "সাউন্ড বাড়াও",
                "আওয়াজ বাড়াও",
                "ভলিউম আপ করো",
                // Banglish
                "volume barao",
                "volume barhao",
                "sound barao",
                "sound barhao",
                "awaj barao",
                "volume up koro",
                // English
                "volume up",
                "turn up the volume",
                "turn up volume",
                "turn the volume up",
                "increase volume",
                "increase the volume",
                "raise volume",
                "raise the volume",
                "louder",
            )

            addAll(
                "volume_down",
                "vol_down",
                "User requested decreasing volume",
                // Bengali
                "ভলিউম কমাও",
                "সাউন্ড কমাও",
                "আওয়াজ কমাও",
                "ভলিউম ডাউন করো",
                // Banglish
                "volume komao",
                "sound komao",
                "awaj komao",
                "volume down koro",
                // English
                "volume down",
                "turn down the volume",
                "turn down volume",
                "turn the volume down",
                "decrease volume",
                "decrease the volume",
                "lower volume",
                "lower the volume",
                "quieter",
            )

            addAll(
                "volume_mute",
                "vol_mute",
                "User requested muting volume",
                // Bengali
                "ভলিউম মিউট করো",
                "সাউন্ড মিউট করো",
                "ভলিউম বন্ধ করো",
                "সাউন্ড বন্ধ করো",
                "আওয়াজ বন্ধ করো",
                "মিউট করো",
                "মিউট",
                // Banglish
                "volume mute koro",
                "sound mute koro",
                "volume bondho koro",
                "sound bondho koro",
                "awaj bondho koro",
                "mute koro",
                // English
                "mute",
                "mute volume",
                "mute the volume",
                "mute sound",
                "mute the sound",
                "volume mute",
                "silence volume",
            )

            addAll(
                "tell_battery",
                "battery",
                "User asked for battery level",
                // Bengali
                "ব্যাটারি কত",
                "ব্যাটারি কত পার্সেন্ট",
                "ব্যাটারি পার্সেন্টেজ",
                "ব্যাটারি লেভেল",
                "ব্যাটারি দেখাও",
                "ব্যাটারি বলো",
                "চার্জ কত",
                "ফোনে চার্জ কত",
                // Banglish
                "battery koto",
                "battery koto percent",
                "battery percentage",
                "battery level",
                "battery dekhao",
                "battery bolo",
                "charge koto",
                "phone charge koto",
                // English
                "battery",
                "battery level",
                "check battery",
                "tell battery",
                "tell me the battery",
                "tell me the battery level",
                "what is the battery",
                "whats the battery",
                "what is the battery level",
                "whats the battery level",
                "how much battery",
                "how much battery is left",
                "battery percentage",
                "charge level",
            )

            addAll(
                TOOL_STOP,
                "stop",
                "User requested stop",
                // Bengali
                "থামো",
                "থাম",
                "থামাও",
                "বন্ধ করো",
                "বাতিল করো",
                "বাদ দাও",
                "চুপ করো",
                "স্টপ",
                "স্টপ করো",
                // Banglish
                "thamo",
                "tham",
                "thamao",
                "bondho koro",
                "batil koro",
                "bad dao",
                "stop koro",
                "chup koro",
                // English
                "stop",
                "stop it",
                "cancel",
                "cancel it",
                "never mind",
                "nevermind",
                "close it",
                "abort",
                "quit",
            )
        }

        private data class DirectReplyRule(
            val patternId: String,
            val textBn: String,
            val reason: String,
        )

        const val REPLY_GREETING_BN = "হ্যালো! আমি জার্ভিস। বলুন, আজ কীভাবে সাহায্য করতে পারি?"
        const val REPLY_SALAM_BN = "ওয়ালাইকুমুস সালাম! আমি জার্ভিস। কীভাবে সাহায্য করতে পারি?"
        const val REPLY_HOW_ARE_YOU_BN = "আলহামদুলিল্লাহ, আমি ভালো আছি এবং সাহায্যের জন্য প্রস্তুত! আপনি কেমন আছেন?"
        const val REPLY_THANKS_BN = "আপনাকেও ধন্যবাদ! আর কিছু লাগলে বলুন।"
        const val REPLY_BYE_BN = "আল্লাহ হাফেজ! প্রয়োজন হলে আবার ডাকবেন।"
        const val REPLY_IDENTITY_BN = "আমি জার্ভিস কম্প্যানিয়ন — আপনার ব্যক্তিগত বাংলা সহায়ক।"
        const val REPLY_GOOD_MORNING_BN = "শুভ সকাল! আজকের দিনটি আপনার ভালো কাটুক। কীভাবে সাহায্য করতে পারি?"
        const val REPLY_GOOD_AFTERNOON_BN = "শুভ বিকাল! বলুন, কীভাবে সাহায্য করতে পারি?"
        const val REPLY_GOOD_EVENING_BN = "শুভ সন্ধ্যা! বলুন, কীভাবে সাহায্য করতে পারি?"
        const val REPLY_GOOD_NIGHT_BN = "শুভ রাত্রি! ভালো থাকবেন, আরামের ঘুম হোক।"

        private val DIRECT_REPLY_MAP: Map<String, DirectReplyRule> = buildMap {
            fun addReplies(patternId: String, textBn: String, reason: String, vararg phrases: String) {
                val rule = DirectReplyRule(patternId, textBn, reason)
                for (p in phrases) put(p, rule)
            }
            addReplies(
                "greet_hi",
                REPLY_GREETING_BN,
                "L0 greeting",
                "hi", "hii", "hiii", "hello", "helo", "hey", "hy",
                "হাই", "হ্যালো", "হেলো", "হেই", "ওহে",
            )
            addReplies(
                "greet_salam",
                REPLY_SALAM_BN,
                "L0 salam greeting",
                "salam", "assalamu alaikum", "assalamualaikum", "as salamu alaikum", "salaam", "slam",
                "সালাম", "আসসালামু আলাইকুম", "সালামু আলাইকুম", "আস সালামু আলাইকুম",
            )
            addReplies(
                "greet_how_are_you",
                REPLY_HOW_ARE_YOU_BN,
                "L0 small talk (how are you)",
                "how are you", "how r u", "how are u", "whats up", "what's up",
                "kemon acho", "kemon achen", "kemon aso", "ki khobor", "khobor ki",
                "কেমন আছো", "কেমন আছেন", "কেমন আছ", "কী খবর", "কি খবর", "খবর কী", "খবর কি",
            )
            addReplies(
                "greet_thanks",
                REPLY_THANKS_BN,
                "L0 small talk (thanks)",
                "thanks", "thank you", "thnx", "tysm", "dhonnobad", "shukriya", "jazakallah",
                "ধন্যবাদ", "থ্যাংকস", "থ্যাংক ইউ", "শুকরিয়া", "জাযাকাল্লাহ",
            )
            addReplies(
                "greet_bye",
                REPLY_BYE_BN,
                "L0 small talk (bye)",
                "bye", "goodbye", "good bye", "biday", "allah hafez", "alla hafez", "see you",
                "বিদায়", "বাই", "আল্লাহ হাফেজ", "আসি",
            )
            addReplies(
                "greet_identity",
                REPLY_IDENTITY_BN,
                "L0 identity",
                "who are you", "what is your name", "whats your name", "tumi ke", "tomar nam ki",
                "তুমি কে", "আপনি কে", "তোমার নাম কি", "তোমার নাম কী", "আপনার নাম কি",
            )
            addReplies(
                "greet_morning",
                REPLY_GOOD_MORNING_BN,
                "L0 greeting (morning)",
                "good morning", "gm", "shuvo shokal", "subho shokal", "শুভ সকাল",
            )
            addReplies(
                "greet_afternoon",
                REPLY_GOOD_AFTERNOON_BN,
                "L0 greeting (afternoon)",
                "good afternoon", "শুভ বিকাল", "শুভ দুপুর",
            )
            addReplies(
                "greet_evening",
                REPLY_GOOD_EVENING_BN,
                "L0 greeting (evening)",
                "good evening", "shuvo shondha", "শুভ সন্ধ্যা",
            )
            addReplies(
                "greet_night",
                REPLY_GOOD_NIGHT_BN,
                "L0 greeting (night)",
                "good night", "gn", "shuvo ratri", "শুভ রাত্রি", "শুভ রাত",
            )
        }

        internal fun allPatternEntriesForTest(): List<String> = buildList {
            addAll(EXACT_PHRASE_MAP.keys)
            addAll(DIRECT_REPLY_MAP.keys)
            val allOpenVerbs = OPEN_VERB_TOKENS + OPEN_MULTI_WORD_VERBS.map { it.joinToString(" ") }
            for (alias in APP_ALIAS_TO_KEY.keys) {
                for (verb in allOpenVerbs) {
                    add("$verb $alias")
                }
            }
        }
    }
}
