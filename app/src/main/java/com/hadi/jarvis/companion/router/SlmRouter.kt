package com.hadi.jarvis.companion.router

import com.hadi.jarvis.companion.core.JourneyEntry
import com.hadi.jarvis.companion.core.JourneyLogSink
import com.hadi.jarvis.companion.core.OnlineAvailability
import com.hadi.jarvis.companion.core.OnlineAvailabilitySnapshot
import com.hadi.jarvis.companion.core.ProposalOrigin
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.SensitivityScreen
import com.hadi.jarvis.companion.core.ToolProposal
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.hadi.jarvis.companion.core.SimpleJson

enum class RouterPath {
    L0_RULE,
    SLM_LIGHT,
    LOCAL_LLM,
    ONLINE,
    CLAUDE_OVERSIGHT,
    ASK_USER,
}

enum class TaskComplexity {
    LIGHT_FIXED,
    CONVERSATION,
    SUMMARY,
    COMPANION,
    ANALYSIS,
    HEAVY_ONLINE,
    OVERSIGHT_REPORT,
    UNKNOWN,
}

data class RouterInputs(
    val turnId: String,
    val transcript: String,
    val complexity: TaskComplexity,
    val internetKnown: Boolean?,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val speedNeeded: Boolean,
    val deviceTierLabel: String,
    val is4GbTier: Boolean,
    val slmReady: Boolean,
    val localLlmReady: Boolean,
    val hasExternalSegments: Boolean = false,
)

data class RouterDecisionRecord(
    val monotonicMs: Long,
    val turnId: String,
    val path: RouterPath,
    val reasonCode: String,
    val captionBn: String?,
    val inputsSummary: String,
    val proposal: ToolProposal? = null,
)

interface SlmTokenSource {
    suspend fun classifyToJson(systemPrompt: String, userText: String, maxTokens: Int): String?
}

/**
 * Deterministic router wrapping optional Qwen3-0.6B SLM structured JSON output.
 * Never composes conversation, summaries, or companion prose.
 * Never routes sensitive content to ONLINE.
 * Never logs raw transcript text or secrets.
 */
class SlmRouter(
    private val onlineAvailability: OnlineAvailability,
    private val allowedTools: Map<String, Set<String>> = DEFAULT_ALLOWED_TOOL_PARAMS,
    private val allowedAppKeys: Set<String> = DEFAULT_ALLOWED_APPS,
    private val slmSource: SlmTokenSource? = null,
    private val journeyLog: JourneyLogSink? = null,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    private val _recentDecisions = MutableStateFlow<List<RouterDecisionRecord>>(emptyList())
    val recentDecisions: StateFlow<List<RouterDecisionRecord>> = _recentDecisions.asStateFlow()

    val lastDecision: RouterDecisionRecord?
        get() = _recentDecisions.value.lastOrNull()

    suspend fun decide(
        inputs: RouterInputs,
        l0Matched: Boolean = false,
    ): RouterDecisionRecord {
        if (l0Matched) {
            return recordDecision(
                inputs = inputs,
                path = RouterPath.L0_RULE,
                reasonCode = "L0_MATCH",
                captionBn = null,
                sensitive = false,
                onlineSnap = null,
            )
        }

        val screen = SensitivityScreen.screen(inputs.transcript, externalSensitiveVerdict = false)
        val onlineSnap = onlineAvailability.snapshot()

        val lower = inputs.transcript.trim().lowercase(Locale.ROOT)
        if (looksLikeOversightRequest(lower, inputs.complexity)) {
            return recordDecision(
                inputs = inputs,
                path = RouterPath.CLAUDE_OVERSIGHT,
                reasonCode = "OVERSIGHT_PENDING",
                captionBn = "রিপোর্ট ও অডিট পর্যবেক্ষণ পথ এখনো যুক্ত হয়নি; স্থানীয়ভাবে লগ রাখা হলো।",
                sensitive = screen.isSensitive,
                onlineSnap = onlineSnap,
            )
        }

        // Sensitive turns NEVER route online (Owner Decision 7)
        if (screen.isSensitive) {
            return if (inputs.localLlmReady && !inputs.is4GbTier) {
                recordDecision(
                    inputs = inputs,
                    path = RouterPath.LOCAL_LLM,
                    reasonCode = "SENSITIVE_LOCAL_ONLY",
                    captionBn = "সংবেদনশীল তথ্য ফোনেই প্রক্রিয়া করা হচ্ছে।",
                    sensitive = true,
                    onlineSnap = onlineSnap,
                )
            } else {
                recordDecision(
                    inputs = inputs,
                    path = RouterPath.ASK_USER,
                    reasonCode = "SENSITIVE_NO_LOCAL_LLM",
                    captionBn = "সংবেদনশীল তথ্য অনলাইনে পাঠানো হয় না, এবং লোকাল মডেল প্রস্তুত নেই।",
                    sensitive = true,
                    onlineSnap = onlineSnap,
                )
            }
        }

        // Conversation, companion, summary, and analysis NEVER handled by SLM prose
        if (inputs.complexity in LOCAL_LLM_TASKS) {
            return chooseProsePath(inputs, onlineSnap, screen.isSensitive)
        }

        if (inputs.complexity == TaskComplexity.HEAVY_ONLINE) {
            return chooseOnlineOrFallback(inputs, onlineSnap, screen.isSensitive)
        }

        // Light fixed tasks or unknown complexity: consult SLM if ready and validate JSON strictly
        val activeSlmSource = slmSource
        if (inputs.slmReady && activeSlmSource != null) {
            val rawJson = runCatching {
                activeSlmSource.classifyToJson(
                    systemPrompt = buildRouterSystemPrompt(),
                    userText = SensitivityScreen.redactSecrets(inputs.transcript),
                    maxTokens = MAX_ROUTER_OUTPUT_TOKENS,
                )
            }.getOrNull()

            if (rawJson != null) {
                val parsed = validateStructuredOutput(
                    rawJson = rawJson,
                    turnId = inputs.turnId,
                    hasExternalSegments = inputs.hasExternalSegments,
                )
                if (parsed != null) {
                    return when (parsed.path) {
                        RouterPath.L0_RULE,
                        RouterPath.ASK_USER,
                        -> recordDecision(inputs, RouterPath.ASK_USER, parsed.reasonCode, parsed.clarificationBn ?: ASK_CLARIFY_BN, false, onlineSnap)

                        RouterPath.SLM_LIGHT -> {
                            val prop = parsed.proposal
                            if (prop == null) {
                                recordDecision(inputs, RouterPath.ASK_USER, "SLM_MISSING_PROPOSAL", ASK_CLARIFY_BN, false, onlineSnap)
                            } else {
                                recordDecision(inputs, RouterPath.SLM_LIGHT, parsed.reasonCode, null, false, onlineSnap, prop)
                            }
                        }

                        RouterPath.LOCAL_LLM -> chooseProsePath(inputs, onlineSnap, false)
                        RouterPath.ONLINE -> chooseOnlineOrFallback(inputs, onlineSnap, false)
                        RouterPath.CLAUDE_OVERSIGHT -> recordDecision(
                            inputs,
                            RouterPath.CLAUDE_OVERSIGHT,
                            parsed.reasonCode,
                            "রিপোর্ট ও অডিট পর্যবেক্ষণ পথ এখনো যুক্ত হয়নি।",
                            false,
                            onlineSnap,
                        )
                    }
                }
                // Validator rejection -> safe ASK_USER
                return recordDecision(
                    inputs = inputs,
                    path = RouterPath.ASK_USER,
                    reasonCode = "SLM_VALIDATION_REJECTED",
                    captionBn = ASK_CLARIFY_BN,
                    sensitive = false,
                    onlineSnap = onlineSnap,
                )
            }
        }

        // Fallback when SLM is not ready: prefer local LLM if available, otherwise ask user honestly
        if (inputs.localLlmReady && !inputs.is4GbTier && inputs.complexity == TaskComplexity.UNKNOWN) {
            return recordDecision(
                inputs = inputs,
                path = RouterPath.LOCAL_LLM,
                reasonCode = "FALLBACK_LOCAL_LLM",
                captionBn = null,
                sensitive = false,
                onlineSnap = onlineSnap,
            )
        }

        return recordDecision(
            inputs = inputs,
            path = RouterPath.ASK_USER,
            reasonCode = if (!inputs.slmReady) "SLM_NOT_READY" else "LOW_CONFIDENCE_ASK",
            captionBn = ASK_CLARIFY_BN,
            sensitive = false,
            onlineSnap = onlineSnap,
        )
    }

    private fun chooseProsePath(
        inputs: RouterInputs,
        onlineSnap: OnlineAvailabilitySnapshot,
        sensitive: Boolean,
    ): RouterDecisionRecord {
        if (inputs.localLlmReady && !inputs.is4GbTier) {
            return recordDecision(
                inputs = inputs,
                path = RouterPath.LOCAL_LLM,
                reasonCode = "PROSE_LOCAL_LLM",
                captionBn = null,
                sensitive = sensitive,
                onlineSnap = onlineSnap,
            )
        }
        // On 4GB tier or when local LLM is missing, try online if allowed and available
        if (!sensitive && canRouteOnline(inputs, onlineSnap)) {
            return recordDecision(
                inputs = inputs,
                path = RouterPath.ONLINE,
                reasonCode = if (inputs.is4GbTier) "TIER_4GB_ONLINE" else "LOCAL_LLM_MISSING_ONLINE",
                captionBn = "লোকাল মডেল না থাকায় অনলাইন ব্রেন চেষ্টা করা হচ্ছে।",
                sensitive = false,
                onlineSnap = onlineSnap,
            )
        }
        val reason = if (inputs.is4GbTier) {
            "4GB টিয়ারে লোকাল মডেল নেই এবং অনলাইন ব্রেন বন্ধ বা অনুপলব্ধ।"
        } else {
            "লোকাল মডেল ডাউনলোড বা লোড করা নেই এবং অনলাইন ব্রেন অনুপলব্ধ।"
        }
        return recordDecision(
            inputs = inputs,
            path = RouterPath.ASK_USER,
            reasonCode = if (inputs.is4GbTier) "TIER_4GB_NO_ONLINE" else "LOCAL_LLM_NOT_READY",
            captionBn = reason,
            sensitive = sensitive,
            onlineSnap = onlineSnap,
        )
    }

    private fun chooseOnlineOrFallback(
        inputs: RouterInputs,
        onlineSnap: OnlineAvailabilitySnapshot,
        sensitive: Boolean,
    ): RouterDecisionRecord {
        if (!sensitive && canRouteOnline(inputs, onlineSnap)) {
            return recordDecision(
                inputs = inputs,
                path = RouterPath.ONLINE,
                reasonCode = "ONLINE_SELECTED",
                captionBn = null,
                sensitive = false,
                onlineSnap = onlineSnap,
            )
        }
        val onlineBlockReason = explainOnlineUnavailable(inputs, onlineSnap)
        return if (inputs.localLlmReady && !inputs.is4GbTier) {
            recordDecision(
                inputs = inputs,
                path = RouterPath.LOCAL_LLM,
                reasonCode = "ONLINE_UNAVAILABLE_$onlineBlockReason",
                captionBn = "অনলাইন অনুপলব্ধ ($onlineBlockReason); লোকাল ব্রেনে উত্তর দিচ্ছি।",
                sensitive = sensitive,
                onlineSnap = onlineSnap,
            )
        } else {
            recordDecision(
                inputs = inputs,
                path = RouterPath.ASK_USER,
                reasonCode = "ONLINE_UNAVAILABLE_$onlineBlockReason",
                captionBn = onlineUnavailableCaptionBn(onlineBlockReason),
                sensitive = sensitive,
                onlineSnap = onlineSnap,
            )
        }
    }

    private fun canRouteOnline(
        inputs: RouterInputs,
        snap: OnlineAvailabilitySnapshot,
    ): Boolean {
        if (inputs.internetKnown == false) return false
        return snap.anyProviderEligible()
    }

    private fun explainOnlineUnavailable(
        inputs: RouterInputs,
        snap: OnlineAvailabilitySnapshot,
    ): String {
        if (inputs.internetKnown == false) return "NO_INTERNET"
        if (!snap.masterEnabled) return "MASTER_OFF"
        val hasAnyKey = snap.providers.values.any { it.hasUsableKey }
        if (!hasAnyKey) return "NO_KEY"
        val allRejected = snap.providers.values.filter { it.hasUsableKey }.all { it.keyRejected }
        if (allRejected) return "KEY_REJECTED"
        return "ALL_COOLDOWN"
    }

    private fun onlineUnavailableCaptionBn(code: String): String = when (code) {
        "NO_INTERNET" -> "ইন্টারনেট সংযোগ নেই এবং লোকাল মডেল প্রস্তুত নেই।"
        "MASTER_OFF" -> "অনলাইন ব্রেন বন্ধ আছে এবং লোকাল মডেল প্রস্তুত নেই।"
        "NO_KEY" -> "কোনো API Key সংরক্ষিত নেই। Settings > Online Brain থেকে Key যোগ করুন।"
        "KEY_REJECTED" -> "API Key বাতিল হয়েছে। Settings > Online Brain-এ সঠিক Key দিন।"
        else -> "সব অনলাইন ব্রেন কুলডাউনে আছে। কিছুক্ষণ পরে আবার চেষ্টা করুন।"
    }

    private fun looksLikeOversightRequest(lower: String, complexity: TaskComplexity): Boolean {
        if (complexity == TaskComplexity.OVERSIGHT_REPORT) return true
        return lower.contains("muse report") || lower.contains("audit report") || lower.contains("অডিট রিপোর্ট")
    }

    data class ValidatedRouterOutput(
        val path: RouterPath,
        val reasonCode: String,
        val proposal: ToolProposal?,
        val clarificationBn: String?,
    )

    /**
     * Strictly validates structured JSON output from the SLM router.
     * Rejects malformed JSON, extra keys, unknown paths, unknown tools, wrong params, or oversized values.
     */
    fun validateStructuredOutput(
        rawJson: String,
        turnId: String,
        hasExternalSegments: Boolean,
    ): ValidatedRouterOutput? {
        if (rawJson.length > MAX_JSON_LENGTH) return null
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null

        val obj = SimpleJson.parseObject(trimmed) ?: return null

        val keys = obj.keys
        val allowedKeys = setOf("path", "reason_code", "tool", "params")
        if (!keys.all { it in allowedKeys }) return null
        if ("path" !in keys || "reason_code" !in keys) return null

        val pathStr = obj["path"] as? String ?: return null
        val path = runCatching { RouterPath.valueOf(pathStr) }.getOrNull() ?: return null
        val reasonCode = obj["reason_code"] as? String ?: return null
        if (reasonCode.isBlank() || reasonCode.length > MAX_REASON_CODE_LEN) return null

        val rawTool = obj["tool"]
        val toolName = if (rawTool != null) {
            val t = rawTool as? String ?: return null
            if (t.isBlank() || t.length > 64) return null
            t
        } else {
            null
        }

        val paramsMap = linkedMapOf<String, String>()
        val rawParams = obj["params"]
        if (rawParams != null) {
            val paramsObj = rawParams as? Map<*, *> ?: return null
            for ((pkAny, pv) in paramsObj) {
                val pk = pkAny as? String ?: return null
                if (pk.length > 32 || pv !is String || pv.length > 64) return null
                paramsMap[pk] = pv
            }
        }

        if (path == RouterPath.SLM_LIGHT) {
            if (toolName == null) return null
            val expectedParams = allowedTools[toolName] ?: return null
            if (!paramsMap.keys.all { it in expectedParams }) return null
            if (toolName == "open_app") {
                val app = paramsMap["app"] ?: return null
                if (app !in allowedAppKeys || paramsMap.size != 1) return null
            } else if (expectedParams.isEmpty() && paramsMap.isNotEmpty()) {
                return null
            }
            val proposal = ToolProposal(
                id = idGenerator(),
                tool = toolName,
                params = paramsMap,
                reason = "slm:$reasonCode",
                source = ProposalSource.SLM_ROUTER,
                onlineProvider = null,
                origin = if (hasExternalSegments) ProposalOrigin.EXTERNAL_CONTENT else ProposalOrigin.USER_INSTRUCTION,
            )
            return ValidatedRouterOutput(path, reasonCode, proposal, null)
        }

        // Non-SLM_LIGHT decisions must not carry rogue tool proposals
        if (toolName != null || paramsMap.isNotEmpty()) return null
        return ValidatedRouterOutput(path, reasonCode, null, null)
    }

    private fun buildRouterSystemPrompt(): String {
        val toolList = allowedTools.keys.take(MAX_TOOLS_IN_PROMPT).joinToString(",")
        return "Output ONLY JSON with keys: path, reason_code, optional tool, optional params. " +
            "Paths: SLM_LIGHT, LOCAL_LLM, ONLINE, CLAUDE_OVERSIGHT, ASK_USER. " +
            "Tools: $toolList. Never answer in prose."
    }

    private fun recordDecision(
        inputs: RouterInputs,
        path: RouterPath,
        reasonCode: String,
        captionBn: String?,
        sensitive: Boolean,
        onlineSnap: OnlineAvailabilitySnapshot?,
        proposal: ToolProposal? = null,
    ): RouterDecisionRecord {
        val internetCode = when (inputs.internetKnown) {
            true -> "Y"
            false -> "N"
            null -> "U"
        }
        val onlineState = if (onlineSnap == null) {
            "NA"
        } else if (onlineSnap.anyProviderEligible()) {
            "AVAIL"
        } else if (!onlineSnap.masterEnabled) {
            "OFF"
        } else {
            "UNAVAIL"
        }
        // Counts and codes only — never transcript text or secrets
        val summary = "tier=${inputs.deviceTierLabel} cx=${inputs.complexity.name} sens=$sensitive net=$internetCode " +
            "bat=${inputs.batteryPercent}% chg=${inputs.isCharging} slm=${inputs.slmReady} llm=${inputs.localLlmReady} onl=$onlineState"

        val entry = RouterDecisionRecord(
            monotonicMs = clock(),
            turnId = inputs.turnId,
            path = path,
            reasonCode = reasonCode,
            captionBn = captionBn,
            inputsSummary = summary,
            proposal = proposal,
        )

        val updated = (_recentDecisions.value + entry).takeLast(MAX_HISTORY)
        _recentDecisions.value = updated

        journeyLog?.record(
            JourneyEntry(
                monotonicMs = entry.monotonicMs,
                turnId = inputs.turnId,
                kind = "ROUTER_DECISION",
                detail = "path=${path.name} reason=$reasonCode $summary",
            ),
        )
        return entry
    }

    companion object {
        private const val MAX_JSON_LENGTH = 512
        private const val MAX_REASON_CODE_LEN = 48
        private const val MAX_ROUTER_OUTPUT_TOKENS = 64
        private const val MAX_TOOLS_IN_PROMPT = 12
        private const val MAX_HISTORY = 40

        const val ASK_CLARIFY_BN = "কথাটি স্পষ্টভাবে বুঝতে পারিনি; একটু পরিষ্কার করে বলবেন?"

        val LOCAL_LLM_TASKS: Set<TaskComplexity> = setOf(
            TaskComplexity.CONVERSATION,
            TaskComplexity.SUMMARY,
            TaskComplexity.COMPANION,
            TaskComplexity.ANALYSIS,
        )

        val DEFAULT_ALLOWED_APPS: Set<String> = setOf(
            "facebook", "whatsapp", "messenger", "youtube", "camera", "gallery",
        )

        val DEFAULT_ALLOWED_TOOL_PARAMS: Map<String, Set<String>> = linkedMapOf(
            "tell_time" to emptySet(),
            "tell_date" to emptySet(),
            "tell_battery" to emptySet(),
            "torch_on" to emptySet(),
            "torch_off" to emptySet(),
            "volume_up" to emptySet(),
            "volume_down" to emptySet(),
            "volume_mute" to emptySet(),
            "open_app" to setOf("app"),
        )
    }
}
