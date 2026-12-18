package com.hadi.jarvis.companion.router

import com.hadi.jarvis.companion.core.JourneyEntry
import com.hadi.jarvis.companion.core.JourneyLogSink
import java.text.Normalizer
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
}

/**
 * Pure, deterministic rule engine mapping one transcript string to [L0Result].
 * Zero Android framework imports, zero randomness, zero time-of-day dependence,
 * and never logs or persists transcript text.
 */
class L0RuleEngine(
    private val journeyLogSink: JourneyLogSink? = null,
    private val monotonicClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {

    fun evaluate(transcript: String): L0Result {
        val rawNfc = Normalizer.normalize(transcript, Normalizer.Form.NFC).trim()
        if (rawNfc.isEmpty()) {
            logPatternMatch("empty", matched = false)
            return L0Result.NoMatch
        }

        // Quoted speech trap before stripping quotes.
        if (containsQuotedSpeech(rawNfc)) {
            logPatternMatch("trap_quoted", matched = false)
            return L0Result.NoMatch
        }

        val normalized = normalize(rawNfc)
        if (normalized.isEmpty()) {
            logPatternMatch("normalized_empty", matched = false)
            return L0Result.NoMatch
        }

        val tokens = normalized.split(' ').filter { it.isNotEmpty() }

        // Red-action guard: never propose message, call, delete, or money actions.
        if (containsRedAction(tokens, normalized)) {
            logPatternMatch("guard_red_action", matched = false)
            return L0Result.NoMatch
        }

        // Reported speech phrases trap ("he said ...", "সে বলল ...", "se bollo ...").
        if (containsReportedSpeech(tokens, normalized)) {
            logPatternMatch("trap_reported_speech", matched = false)
            return L0Result.NoMatch
        }

        // Negation trap in Bengali, Banglish, and English.
        if (containsNegation(tokens, normalized)) {
            logPatternMatch("trap_negation", matched = false)
            return L0Result.NoMatch
        }

        // State-question trap ("is the torch on?", "টর্চ কি অন আছে?", "torch ki on ache?").
        if (containsStateQuestion(tokens, normalized)) {
            logPatternMatch("trap_state_question", matched = false)
            return L0Result.NoMatch
        }

        // Multi-command / multi-step ambiguity trap.
        if (isMultiCommandOrMultiStep(normalized)) {
            logPatternMatch("ambiguous_multi_command", matched = false)
            return L0Result.Ambiguous(HINT_MULTI_COMMAND_BN)
        }

        // Volume with explicit amount -> Ambiguous.
        if (isVolumeWithAmount(tokens, normalized)) {
            logPatternMatch("ambiguous_volume_amount", matched = false)
            return L0Result.Ambiguous(HINT_VOLUME_AMOUNT_BN)
        }

        // Generic "open the app" without app name -> Ambiguous.
        if (isGenericOpenAppWithoutName(tokens, normalized)) {
            logPatternMatch("ambiguous_missing_app", matched = false)
            return L0Result.Ambiguous(HINT_MISSING_APP_BN)
        }

        // Multiple app names in one utterance -> Ambiguous.
        val mentionedApps = findMentionedAppKeys(normalized, tokens)
        if (mentionedApps.size > 1) {
            logPatternMatch("ambiguous_multiple_apps", matched = false)
            return L0Result.Ambiguous(HINT_MISSING_APP_BN)
        }

        // Single-command exact pattern matching.
        matchSingleCommand(normalized, tokens, mentionedApps.firstOrNull())?.let { (patternId, result) ->
            logPatternMatch(patternId, matched = true)
            return result
        }

        logPatternMatch("no_match", matched = false)
        return L0Result.NoMatch
    }

    private fun matchSingleCommand(
        normalized: String,
        tokens: List<String>,
        singleAppKey: String?,
    ): Pair<String, L0Result>? {
        // Check object-bearing commands BEFORE bare StopCommand so "torch off" / "টর্চ বন্ধ করো"
        // and "mute volume" / "সাউন্ড বন্ধ করো" map to their specific tools.
        if (normalized in TORCH_OFF_PHRASES) {
            return "torch_off" to L0Result.Proposal(TOOL_TORCH_OFF, emptyMap(), "L0 matched torch off")
        }
        if (normalized in TORCH_ON_PHRASES) {
            return "torch_on" to L0Result.Proposal(TOOL_TORCH_ON, emptyMap(), "L0 matched torch on")
        }
        if (normalized in VOLUME_MUTE_PHRASES) {
            return "volume_mute" to L0Result.Proposal(TOOL_VOLUME_MUTE, emptyMap(), "L0 matched volume mute")
        }
        if (normalized in VOLUME_UP_PHRASES) {
            return "volume_up" to L0Result.Proposal(TOOL_VOLUME_UP, emptyMap(), "L0 matched volume up")
        }
        if (normalized in VOLUME_DOWN_PHRASES) {
            return "volume_down" to L0Result.Proposal(TOOL_VOLUME_DOWN, emptyMap(), "L0 matched volume down")
        }
        if (normalized in TELL_TIME_PHRASES) {
            return "tell_time" to L0Result.Proposal(TOOL_TELL_TIME, emptyMap(), "L0 matched tell time")
        }
        if (normalized in TELL_DATE_PHRASES) {
            return "tell_date" to L0Result.Proposal(TOOL_TELL_DATE, emptyMap(), "L0 matched tell date")
        }
        if (normalized in TELL_BATTERY_PHRASES) {
            return "tell_battery" to L0Result.Proposal(TOOL_TELL_BATTERY, emptyMap(), "L0 matched tell battery")
        }

        // Open app: requires an open verb + one of the 6 frozen app keys (no unknown/close verb).
        if (singleAppKey != null && hasOpenAppVerb(tokens) && !hasCloseOrStopVerb(tokens)) {
            return "open_app:$singleAppKey" to L0Result.Proposal(
                tool = TOOL_OPEN_APP,
                params = mapOf("app" to singleAppKey),
                reason = "L0 matched open_app($singleAppKey)",
            )
        }

        // Bare Stop / Cancel / Close-it command (no app or tool object present).
        if (normalized in STOP_COMMAND_PHRASES) {
            return "stop_command" to L0Result.StopCommand
        }

        return null
    }

    private fun normalize(rawNfc: String): String {
        val digitsMapped = buildString(rawNfc.length) {
            for (ch in rawNfc) {
                append(
                    when (ch) {
                        in '\u09E6'..'\u09EF' -> ('0'.code + (ch.code - '\u09E6'.code)).toChar()
                        else -> ch
                    },
                )
            }
        }

        // Normalize common English contractions before stripping punctuation so apostrophes don't split "don't".
        val lower = digitsMapped.lowercase(Locale.ROOT)
            .replace("’", "'")
            .replace("‘", "'")
            .replace("don't", "dont")
            .replace("didn't", "didnt")
            .replace("isn't", "isnt")
            .replace("aren't", "arent")
            .replace("won't", "wont")
            .replace("can't", "cant")
            .replace("what's", "whats")
            .replace("it's", "its")
            .replace("today's", "todays")

        // Replace punctuation with spaces.
        val cleaned = buildString(lower.length) {
            for (ch in lower) {
                if (ch.isLetterOrDigit() || ch == '\u0980' || ch in '\u0981'..'\u09FF' || ch == '%' || ch == ' ') {
                    append(ch)
                } else {
                    append(' ')
                }
            }
        }

        val initialTokens = cleaned.split(' ')
            .filter { it.isNotEmpty() }
            .toMutableList()

        // Strip leading wake words ("jarvis", "জার্ভিস", "জারভিস", "hey jarvis", "ok jarvis").
        while (initialTokens.isNotEmpty()) {
            if (initialTokens.size >= 2 &&
                initialTokens[0] in WAKE_PREFIX_MODIFIERS &&
                initialTokens[1] in WAKE_WORDS
            ) {
                initialTokens.removeAt(0)
                initialTokens.removeAt(0)
            } else if (initialTokens[0] in WAKE_WORDS) {
                initialTokens.removeAt(0)
            } else {
                break
            }
        }

        // Strip common trailing polite particles (never strip "na"/"না"!).
        while (initialTokens.isNotEmpty() && initialTokens.last() in TRAILING_PARTICLES) {
            initialTokens.removeAt(initialTokens.lastIndex)
        }
        // Strip leading polite "please"/"প্লিজ"/"দয়া করে" if present.
        if (initialTokens.size >= 2 && initialTokens[0] == "দয়া" && initialTokens[1] == "করে") {
            initialTokens.removeAt(0)
            initialTokens.removeAt(0)
        }
        while (initialTokens.isNotEmpty() && initialTokens.first() in LEADING_POLITE) {
            initialTokens.removeAt(0)
        }

        // Normalize attached Bengali suffixes on known stems (e.g., "ফেসবুকটা" -> "ফেসবুক", "টর্চটাকে" -> "টর্চ")
        // and remove standalone Banglish/Bengali determiner tokens ("ta", "ti", "take", "টা", "টি").
        val finalTokens = ArrayList<String>(initialTokens.size)
        for (tok in initialTokens) {
            if (tok in DETACHED_SUFFIX_PARTICLES) continue
            val stripped = stripKnownStemSuffix(tok)
            finalTokens.add(stripped)
        }

        return finalTokens.joinToString(" ")
    }

    private fun stripKnownStemSuffix(token: String): String {
        for (stem in SUFFIX_STRIPPABLE_STEMS) {
            if (token.startsWith(stem) && token.length > stem.length) {
                val remainder = token.substring(stem.length)
                if (remainder in ATTACHED_SUFFIXES) {
                    return stem
                }
            }
        }
        return token
    }

    private fun containsQuotedSpeech(rawNfc: String): Boolean {
        val quoteChars = charArrayOf('"', '“', '”', '«', '»')
        if (rawNfc.any { it in quoteChars }) return true
        // Single quotes that wrap text (rather than English contractions like don't / today's).
        val singleQuoteCount = rawNfc.count { it == '\'' || it == '‘' || it == '’' }
        if (singleQuoteCount >= 2) return true
        return false
    }

    private fun containsRedAction(tokens: List<String>, normalized: String): Boolean {
        if (tokens.any { it in RED_ACTION_TOKENS }) return true
        return RED_ACTION_PHRASES.any { phrase -> containsWholePhrase(normalized, phrase) }
    }

    private fun containsReportedSpeech(tokens: List<String>, normalized: String): Boolean {
        if (tokens.any { it in REPORTED_SPEECH_TOKENS }) return true
        return REPORTED_SPEECH_PHRASES.any { phrase -> containsWholePhrase(normalized, phrase) }
    }

    private fun containsNegation(tokens: List<String>, normalized: String): Boolean {
        if (tokens.any { it in NEGATION_TOKENS }) return true
        // Attached Banglish/Bengali negations like "kholona", "jalaona", "খুলোনা", "জ্বালাওনা"
        for (tok in tokens) {
            if (tok in NEGATION_COMPOUND_WORDS) return true
            if (tok.endsWith("োনা") && tok.length > 3) return true
            if (tok.endsWith("াওনা") && tok.length > 4) return true
        }
        return NEGATION_PHRASES.any { phrase -> containsWholePhrase(normalized, phrase) }
    }

    private fun containsStateQuestion(tokens: List<String>, normalized: String): Boolean {
        if (STATE_QUESTION_PHRASES.any { containsWholePhrase(normalized, it) }) return true
        if ((tokens.firstOrNull() == "is" || tokens.firstOrNull() == "are") &&
            tokens.any { it in STATE_PREDICATES_EN }
        ) {
            return true
        }
        if ("ki" in tokens && tokens.any { it in STATE_PREDICATES_BANGLISH }) return true
        if (("কি" in tokens || "কী" in tokens) && tokens.any { it in STATE_PREDICATES_BN }) return true
        return false
    }

    private fun isMultiCommandOrMultiStep(normalized: String): Boolean {
        for (connector in MULTI_COMMAND_CONNECTORS) {
            if (containsWholePhrase(normalized, connector)) {
                val parts = normalized.split(" $connector ")
                if (parts.size >= 2) {
                    val left = parts[0].trim()
                    val right = parts.subList(1, parts.size).joinToString(" $connector ").trim()
                    if (looksLikeCommandFragment(left) && looksLikeCommandFragment(right)) {
                        return true
                    }
                    // Also handle "open facebook and youtube" where right side is just a second app name.
                    if (hasOpenAppVerb(left.split(' ')) && findMentionedAppKeys(right, right.split(' ')).isNotEmpty()) {
                        return true
                    }
                    // Also handle "what is the date and time" where right side is "time" / "date"
                    if ((containsAnyToken(left, TIME_DATE_NOUNS) && containsAnyToken(right, TIME_DATE_NOUNS))) {
                        return true
                    }
                }
            }
        }
        // Adjacent distinct intents without explicit connector, e.g. "torch on volume up"
        var intentHits = 0
        if (containsAnyPhrase(normalized, listOf("torch", "flashlight", "টর্চ", "ফ্ল্যাশলাইট"))) intentHits++
        if (containsAnyPhrase(normalized, listOf("volume", "sound", "ভলিউম", "সাউন্ড", "আওয়াজ", "awaj"))) intentHits++
        if (containsAnyPhrase(normalized, listOf("battery", "ব্যাটারি", "চার্জ", "charge"))) intentHits++
        if (findMentionedAppKeys(normalized, normalized.split(' ')).isNotEmpty()) intentHits++
        if (intentHits >= 2) return true
        return false
    }

    private fun isVolumeWithAmount(tokens: List<String>, normalized: String): Boolean {
        val hasVolumeCue = tokens.any { it in VOLUME_CUES } ||
            containsAnyPhrase(normalized, listOf("louder", "quieter"))
        if (!hasVolumeCue) return false
        if (tokens.any { tok -> tok.any { it.isDigit() } }) return true
        if (tokens.any { it in AMOUNT_WORDS }) return true
        return false
    }

    private fun isGenericOpenAppWithoutName(tokens: List<String>, normalized: String): Boolean {
        if (!hasOpenAppVerb(tokens)) return false
        val hasGenericAppWord = tokens.any { it in GENERIC_APP_WORDS }
        val mentionedApps = findMentionedAppKeys(normalized, tokens)
        return hasGenericAppWord && mentionedApps.isEmpty()
    }

    private fun findMentionedAppKeys(normalized: String, tokens: List<String>): Set<String> {
        val found = LinkedHashSet<String>()
        for ((appKey, aliases) in APP_ALIASES) {
            for (alias in aliases) {
                if (' ' in alias) {
                    if (containsWholePhrase(normalized, alias)) {
                        found.add(appKey)
                    }
                } else if (alias in tokens) {
                    found.add(appKey)
                }
            }
        }
        return found
    }

    private fun hasOpenAppVerb(tokens: List<String>): Boolean =
        tokens.any { it in OPEN_APP_VERBS }

    private fun hasCloseOrStopVerb(tokens: List<String>): Boolean =
        tokens.any { it in CLOSE_STOP_VERBS }

    private fun looksLikeCommandFragment(fragment: String): Boolean {
        if (fragment.isBlank()) return false
        val tokens = fragment.split(' ').filter { it.isNotEmpty() }
        if (fragment in TORCH_ON_PHRASES ||
            fragment in TORCH_OFF_PHRASES ||
            fragment in VOLUME_UP_PHRASES ||
            fragment in VOLUME_DOWN_PHRASES ||
            fragment in VOLUME_MUTE_PHRASES ||
            fragment in TELL_TIME_PHRASES ||
            fragment in TELL_DATE_PHRASES ||
            fragment in TELL_BATTERY_PHRASES ||
            fragment in STOP_COMMAND_PHRASES
        ) {
            return true
        }
        if (hasOpenAppVerb(tokens) && findMentionedAppKeys(fragment, tokens).isNotEmpty()) {
            return true
        }
        return tokens.any { it in COMMAND_CUES }
    }

    private fun containsWholePhrase(haystack: String, phrase: String): Boolean {
        if (haystack == phrase) return true
        return haystack.startsWith("$phrase ") ||
            haystack.endsWith(" $phrase") ||
            haystack.contains(" $phrase ")
    }

    private fun containsAnyPhrase(haystack: String, phrases: List<String>): Boolean =
        phrases.any { containsWholePhrase(haystack, it) }

    private fun containsAnyToken(text: String, targets: Set<String>): Boolean =
        text.split(' ').any { it in targets }

    private fun logPatternMatch(patternId: String, matched: Boolean) {
        journeyLogSink?.record(
            JourneyEntry(
                monotonicMs = monotonicClockMs(),
                turnId = null,
                kind = if (matched) "L0_MATCH" else "L0_NO_MATCH",
                detail = "pattern=$patternId",
            ),
        )
    }

    companion object {
        const val TOOL_TELL_TIME = "tell_time"
        const val TOOL_TELL_DATE = "tell_date"
        const val TOOL_TORCH_ON = "torch_on"
        const val TOOL_TORCH_OFF = "torch_off"
        const val TOOL_VOLUME_UP = "volume_up"
        const val TOOL_VOLUME_DOWN = "volume_down"
        const val TOOL_VOLUME_MUTE = "volume_mute"
        const val TOOL_OPEN_APP = "open_app"
        const val TOOL_TELL_BATTERY = "tell_battery"

        val FROZEN_TOOLS: Set<String> = setOf(
            TOOL_TELL_TIME,
            TOOL_TELL_DATE,
            TOOL_TORCH_ON,
            TOOL_TORCH_OFF,
            TOOL_VOLUME_UP,
            TOOL_VOLUME_DOWN,
            TOOL_VOLUME_MUTE,
            TOOL_OPEN_APP,
            TOOL_TELL_BATTERY,
        )

        val FROZEN_APPS: Set<String> = setOf(
            "facebook",
            "whatsapp",
            "messenger",
            "youtube",
            "camera",
            "gallery",
        )

        const val HINT_MULTI_COMMAND_BN = "একসাথে একটি মাত্র কাজ বলুন, একাধিক কাজ একসাথে করা যাবে না।"
        const val HINT_VOLUME_AMOUNT_BN = "ভলিউম কত করবেন তা নির্দিষ্ট নয়; শুধু বাড়াতে, কমাতে বা মিউট করতে বলুন।"
        const val HINT_MISSING_APP_BN = "কোন অ্যাপটি খুলতে চান? ফেসবুক, হোয়াটসঅ্যাপ, মেসেঞ্জার, ইউটিউব, ক্যামেরা নাকি গ্যালারি?"

        private val WAKE_WORDS = setOf("jarvis", "জার্ভিস", "জারভিস")
        private val WAKE_PREFIX_MODIFIERS = setOf("hey", "ok", "okay", "hi", "হেই", "ওকে")
        private val LEADING_POLITE = setOf("please", "pls", "প্লিজ")
        private val TRAILING_PARTICLES = setOf("please", "pls", "প্লিজ", "তো", "to", "ভাই", "bro")
        private val DETACHED_SUFFIX_PARTICLES = setOf("ta", "ti", "take", "টা", "টি", "টাকে", "the")
        private val ATTACHED_SUFFIXES = setOf("টা", "টি", "টাকে", "কে", "তে", "এ", "ের")

        private val SUFFIX_STRIPPABLE_STEMS = setOf(
            "ফেসবুক", "হোয়াটসঅ্যাপ", "মেসেঞ্জার", "ম্যাসেঞ্জার", "ইউটিউব", "ক্যামেরা", "গ্যালারি", "গ্যালারী",
            "টর্চ", "ফ্ল্যাশলাইট", "লাইট", "ভলিউম", "সাউন্ড", "আওয়াজ", "ব্যাটারি", "চার্জ", "অ্যাপ",
            "facebook", "whatsapp", "messenger", "youtube", "camera", "gallery", "torch", "volume", "battery", "app",
        )

        private val RED_ACTION_TOKENS = setOf(
            "message", "messages", "msg", "sms", "text", "send", "call", "dial",
            "delete", "remove", "erase", "money", "pay", "payment", "transfer", "taka", "bkash", "nagad", "rocket",
            "মেসেজ", "এসএমএস", "পাঠাও", "পাঠান", "কল", "ডিলিট", "মুছ", "মুছে", "টাকা", "বিকাশ", "নগদ", "রকেট", "ট্রান্সফার",
            "pathao", "pathan", "muche",
        )
        private val RED_ACTION_PHRASES = setOf(
            "ফোন করো", "ফোন দাও", "phone koro", "phone dao", "call koro", "call dao",
            "তাকা পাঠাও", "টাকা দাও", "taka pathao", "msg pathao", "message pathao",
        )

        private val REPORTED_SPEECH_TOKENS = setOf(
            "said", "told", "asked", "quoted", "wrote", "bollo", "bolchilo", "boleche", "bolse",
            "বলল", "বলেছে", "বললো", "বলছিল", "বলেছিল", "লিখেছে",
        )
        private val REPORTED_SPEECH_PHRASES = setOf(
            "he said", "she said", "they said", "someone said",
            "ও বলল", "সে বলল", "o bollo", "se bollo",
        )

        private val NEGATION_TOKENS = setOf(
            "not", "dont", "didnt", "never", "avoid", "wont", "cant",
            "না", "নয়", "নাই", "নি", "na", "noy", "nai",
        )
        private val NEGATION_COMPOUND_WORDS = setOf(
            "করোনা", "খুলোনা", "খোলোনা", "জ্বালাওনা", "নেভাওনা", "বাড়াওনা", "কমাওনা", "বলোনা",
            "korona", "kholona", "khulona", "jalaona", "nebhaona", "baraona", "komaona", "bolona",
        )
        private val NEGATION_PHRASES = setOf(
            "do not", "don t", "stop turning", "no need",
            "করে না", "করো না", "খোলো না", "খুলো না", "জ্বালাও না", "নেভাও না",
            "koro na", "kholo na", "khulo na", "jalao na", "nebhao na", "barao na", "komao na",
        )

        private val STATE_QUESTION_PHRASES = setOf(
            "is it on", "is it off", "torch on ache", "torch off ache", "light on ache",
            "জ্বলছে কিনা", "অন আছে কিনা", "অফ আছে কিনা", "খোলা আছে কিনা", "চালু আছে কিনা", "মিউট আছে কিনা",
            "on ache kina", "khola ache kina", "jolche kina",
        )
        private val STATE_PREDICATES_EN = setOf("on", "off", "open", "muted", "running", "enabled")
        private val STATE_PREDICATES_BANGLISH = setOf("on", "off", "khola", "chalu", "bondho", "mute", "jolche", "joltese", "ache")
        private val STATE_PREDICATES_BN = setOf("অন", "অফ", "খোলা", "চালু", "বন্ধ", "মিউট", "জ্বলছে", "আছে")

        private val MULTI_COMMAND_CONNECTORS = listOf(
            "and then", "after that", "then", "and", "plus",
            "তারপর", "এরপর", "এবং", "আর",
            "tarpor", "erpor", "ebong", "ar",
        )

        private val TIME_DATE_NOUNS = setOf("time", "date", "day", "সময়", "তারিখ", "বার", "somoy", "tarikh")

        private val VOLUME_CUES = setOf("volume", "sound", "ভলিউম", "সাউন্ড", "আওয়াজ", "awaj")
        private val AMOUNT_WORDS = setOf(
            "%", "percent", "percentage", "step", "steps", "level",
            "one", "two", "three", "four", "five", "ten", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety", "hundred", "half", "max", "full",
            "পার্সেন্ট", "শতাংশ", "ধাপ", "দুই", "তিন", "চার", "পাঁচ", "দশ", "বিশ", "ত্রিশ", "পঞ্চাশ", "শত", "অর্ধেক", "পুরো",
            "ek", "dui", "tin", "pach", "dosh", "bish", "ponchash", "dhap",
        )

        private val GENERIC_APP_WORDS = setOf("app", "application", "অ্যাপ", "অ্যাপটা", "অ্যাপস")
        private val OPEN_APP_VERBS = setOf("open", "launch", "start", "খোলো", "খুলো", "ওপেন", "চালু", "kholo", "khulo", "chalu")
        private val CLOSE_STOP_VERBS = setOf("close", "stop", "exit", "quit", "বন্ধ", "থামাও", "bondho", "bandho")

        private val COMMAND_CUES = setOf(
            "torch", "flashlight", "light", "টর্চ", "ফ্ল্যাশলাইট", "লাইট",
            "volume", "sound", "ভলিউম", "সাউন্ড", "আওয়াজ", "awaj", "mute", "মিউট",
            "time", "date", "সময়", "তারিখ", "বাজে", "baje", "somoy", "tarikh",
            "battery", "charge", "ব্যাটারি", "চার্জ",
            "open", "খোলো", "খুলো", "kholo", "khulo", "জ্বালাও", "jalao", "বাড়াও", "barao", "কমাও", "komao",
        )

        private val APP_ALIASES: Map<String, List<String>> = mapOf(
            "facebook" to listOf("facebook", "fb", "ফেসবুক", "এফবি"),
            "whatsapp" to listOf("whatsapp", "whats app", "হোয়াটসঅ্যাপ", "হোয়াটস অ্যাপ", "হোয়াটসএপ", "ওয়াটসঅ্যাপ"),
            "messenger" to listOf("messenger", "মেসেঞ্জার", "ম্যাসেঞ্জার"),
            "youtube" to listOf("youtube", "you tube", "yt", "ইউটিউব", "ইউ টিউব"),
            "camera" to listOf("camera", "ক্যামেরা", "ক্যামরা"),
            "gallery" to listOf("gallery", "photos", "গ্যালারি", "গ্যালারী", "ফটোস"),
        )

        private val TELL_TIME_PHRASES = setOf(
            "what time is it", "whats the time", "what is the time", "tell me the time", "tell time", "current time", "time",
            "কয়টা বাজে", "এখন কয়টা বাজে", "সময় কত", "এখন সময় কত", "টাইম কত", "কটা বাজে", "এখন কটা বাজে", "সময় বলো", "সময়টা বলো",
            "koyta baje", "ekhon koyta baje", "kota baje", "ekhon kota baje", "somoy koto", "ekhon somoy koto", "time koto", "somoy bolo",
        )

        private val TELL_DATE_PHRASES = setOf(
            "what is the date", "whats the date", "what date is it", "todays date", "what is todays date", "tell me the date", "tell date", "what day is it", "what day is today", "date",
            "আজ কী তারিখ", "আজ কি তারিখ", "তারিখ কত", "আজকের তারিখ কত", "আজ কত তারিখ", "আজ কী বার", "আজ কি বার", "তারিখ বলো", "আজকের দিন কী",
            "aj ki tarikh", "ajker tarikh koto", "aj koto tarikh", "tarikh koto", "tarikh bolo", "aj ki bar", "ajker din ki", "tarikh",
        )

        private val TORCH_ON_PHRASES = setOf(
            "torch on", "turn on torch", "turn torch on", "switch on torch", "flashlight on", "turn on flashlight", "turn flashlight on", "turn on light", "light on",
            "টর্চ জ্বালাও", "টর্চ অন করো", "টর্চ চালু করো", "টর্চ লাইট জ্বালাও", "টর্চ লাইট অন করো", "ফ্ল্যাশলাইট অন করো", "ফ্ল্যাশলাইট জ্বালাও", "ফ্ল্যাশ অন করো", "লাইট জ্বালাও", "টর্চ অন",
            "torch jalao", "torch on koro", "torch chalu koro", "torch light jalao", "flashlight on koro", "flashlight jalao", "flash on koro", "light jalao",
        )

        private val TORCH_OFF_PHRASES = setOf(
            "torch off", "turn off torch", "turn torch off", "switch off torch", "flashlight off", "turn off flashlight", "turn flashlight off", "turn off light", "light off",
            "টর্চ বন্ধ করো", "টর্চ অফ করো", "টর্চ নেভাও", "টর্চ লাইট বন্ধ করো", "টর্চ লাইট অফ করো", "ফ্ল্যাশলাইট বন্ধ করো", "ফ্ল্যাশলাইট অফ করো", "ফ্ল্যাশ অফ করো", "লাইট নেভাও", "লাইট বন্ধ করো", "টর্চ অফ",
            "torch bondho koro", "torch bandho koro", "torch off koro", "torch nebhao", "torch light bondho koro", "flashlight off koro", "flashlight bondho koro", "flash off koro", "light nebhao", "light bondho koro",
        )

        private val VOLUME_UP_PHRASES = setOf(
            "volume up", "turn up volume", "turn volume up", "increase volume", "louder", "raise volume",
            "ভলিউম বাড়াও", "সাউন্ড বাড়াও", "আওয়াজ বাড়াও", "ভলিউম একটু বাড়াও", "সাউন্ড একটু বাড়াও", "ভলিউম আপ করো", "ভলিউম আপ",
            "volume barao", "volume baraw", "sound barao", "awaj barao", "volume ektu barao", "sound ektu barao", "volume up koro",
        )

        private val VOLUME_DOWN_PHRASES = setOf(
            "volume down", "turn down volume", "turn volume down", "decrease volume", "lower volume", "quieter",
            "ভলিউম কমাও", "সাউন্ড কমাও", "আওয়াজ কমাও", "ভলিউম একটু কমাও", "সাউন্ড একটু কমাও", "ভলিউম ডাউন করো", "ভলিউম ডাউন",
            "volume komao", "volume komaw", "sound komao", "awaj komao", "volume ektu komao", "sound ektu komao", "volume down koro",
        )

        private val VOLUME_MUTE_PHRASES = setOf(
            "volume mute", "mute volume", "mute sound", "mute", "silent volume",
            "ভলিউম মিউট করো", "মিউট করো", "সাউন্ড মিউট করো", "সাউন্ড বন্ধ করো", "আওয়াজ বন্ধ করো", "ভলিউম বন্ধ করো", "মিউট",
            "volume mute koro", "mute koro", "sound mute koro", "sound bondho koro", "awaj bondho koro", "volume bondho koro",
        )

        private val TELL_BATTERY_PHRASES = setOf(
            "battery", "battery level", "what is battery level", "whats battery level", "check battery", "tell me battery", "tell battery", "how much battery", "battery percentage",
            "ব্যাটারি কত", "ব্যাটারি কত আছে", "ব্যাটারি কত শতাংশ", "ব্যাটারি চেক করো", "চার্জ কত", "চার্জ কত আছে", "ফোনের চার্জ কত", "ব্যাটারি লেভেল বলো", "ব্যাটারি",
            "battery koto", "battery koto ache", "battery check koro", "charge koto", "charge koto ache", "phoner charge koto", "battery level bolo",
        )

        private val STOP_COMMAND_PHRASES = setOf(
            "stop", "stop it", "cancel", "close it", "abort",
            "থামো", "থামুন", "বন্ধ করো", "বাদ দাও", "বাতিল করো", "এটা বন্ধ করো", "থামাও",
            "thamo", "thamun", "bondho koro", "bandho koro", "bad dao", "batil koro", "eta bondho koro", "thamao",
        )
    }
}
