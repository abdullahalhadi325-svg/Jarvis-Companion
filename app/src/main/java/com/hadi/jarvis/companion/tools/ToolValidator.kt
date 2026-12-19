package com.hadi.jarvis.companion.tools

import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.ProposalOrigin
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.ToolProposal

sealed class ValidationResult {
    data class Valid(
        val definition: ToolDefinition,
        val redactedParams: Map<String, String>,
    ) : ValidationResult()

    data class Invalid(
        val reasonBn: String,
        val redactedParams: Map<String, String>,
    ) : ValidationResult()
}

object ToolParamRedactor {
    private val SENSITIVE_KEY_MARKERS = listOf(
        "password",
        "passcode",
        "otp",
        "pin",
        "token",
        "secret",
        "key",
        "auth",
        "credential",
    )

    fun redact(tool: String, params: Map<String, String>): Map<String, String> {
        if (params.isEmpty()) return emptyMap()
        val result = linkedMapOf<String, String>()
        for ((key, value) in params) {
            val keepAsIs = tool == FrozenToolSpec.TOOL_OPEN_APP &&
                key == "app" &&
                value in FrozenToolSpec.FROZEN_APP_KEYS &&
                !isSensitiveKey(key)
            result[key] = if (keepAsIs) value else REDACTED_MASK
        }
        return result
    }

    fun formatSafeLogParams(tool: String, redactedParams: Map<String, String>): String {
        if (redactedParams.isEmpty()) return "{}"
        return redactedParams.entries.joinToString(
            prefix = "{",
            postfix = "}",
            separator = ",",
        ) { (k, v) ->
            val safeVal = if (tool == FrozenToolSpec.TOOL_OPEN_APP && k == "app" && v in FrozenToolSpec.FROZEN_APP_KEYS) {
                v
            } else {
                REDACTED_MASK
            }
            "$k=$safeVal"
        }
    }

    private fun isSensitiveKey(key: String): Boolean {
        val lower = key.lowercase()
        return SENSITIVE_KEY_MARKERS.any { lower.contains(it) }
    }

    const val REDACTED_MASK = "***"
}

class ToolValidator(
    private val registry: ToolRegistry,
) {
    fun validate(
        proposal: ToolProposal,
        alreadyProcessed: Boolean,
        turnHasExternalSegments: Boolean = false,
        userDerivedIntentTool: String? = null,
    ): ValidationResult {
        val redacted = ToolParamRedactor.redact(proposal.tool, proposal.params)

        if (proposal.id.isBlank()) {
            return ValidationResult.Invalid(
                reasonBn = "প্রস্তাবের আইডি খালি থাকায় কাজটি প্রত্যাখ্যান করা হয়েছে।",
                redactedParams = redacted,
            )
        }

        if (alreadyProcessed) {
            return ValidationResult.Invalid(
                reasonBn = "এই প্রস্তাবের আইডি আগে থেকেই প্রক্রিয়া করা হয়েছে, তাই দ্বিতীয়বার চালানো হয়নি।",
                redactedParams = redacted,
            )
        }

        if (proposal.source == ProposalSource.ONLINE && proposal.onlineProvider == null) {
            return ValidationResult.Invalid(
                reasonBn = "অনলাইন উৎসের জন্য প্রোভাইডার আবশ্যক।",
                redactedParams = redacted,
            )
        }
        if (proposal.source != ProposalSource.ONLINE && proposal.onlineProvider != null) {
            return ValidationResult.Invalid(
                reasonBn = "স্থানীয় কমান্ডে অনলাইন প্রোভাইডার থাকা গ্রহণযোগ্য নয়।",
                redactedParams = redacted,
            )
        }

        if (proposal.origin == ProposalOrigin.EXTERNAL_CONTENT) {
            return ValidationResult.Invalid(
                reasonBn = "বাইরের বার্তা বা তথ্যের নির্দেশ সরাসরি চালানো নিষিদ্ধ; ব্যবহারকারীর নিজস্ব নির্দেশ আবশ্যক।",
                redactedParams = redacted,
            )
        }

        val definition = registry.find(proposal.tool)
            ?: return ValidationResult.Invalid(
                reasonBn = "অজানা বা অনুমোদিত নয় এমন কমান্ড (${proposal.tool}) প্রত্যাখ্যান করা হয়েছে।",
                redactedParams = redacted,
            )

        val effectiveFence = if (isRedCategory(definition.name)) FenceLevel.RED else definition.fence

        if (turnHasExternalSegments && (effectiveFence == FenceLevel.CONFIRM || effectiveFence == FenceLevel.RED)) {
            val matchesIntent = userDerivedIntentTool != null &&
                userDerivedIntentTool.equals(proposal.tool, ignoreCase = true)
            if (!matchesIntent) {
                return ValidationResult.Invalid(
                    reasonBn = "বাইরের তথ্যের প্রেক্ষিতে ঝুঁকিযুক্ত কাজ চালানোর জন্য ব্যবহারকারীর নিজস্ব সুস্পষ্ট নির্দেশ প্রয়োজন।",
                    redactedParams = redacted,
                )
            }
        }

        when (definition.paramSpec) {
            ParamSpec.NO_PARAMS -> {
                if (proposal.params.isNotEmpty()) {
                    return ValidationResult.Invalid(
                        reasonBn = "${definition.name} কমান্ডে অতিরিক্ত প্যারামিটার গ্রহণযোগ্য নয়।",
                        redactedParams = redacted,
                    )
                }
            }

            ParamSpec.SINGLE_APP_KEY -> {
                if (proposal.params.size != 1 || !proposal.params.containsKey("app")) {
                    return ValidationResult.Invalid(
                        reasonBn = "অ্যাপ খোলার জন্য শুধুমাত্র একটি সঠিক 'app' প্যারামিটার প্রয়োজন।",
                        redactedParams = redacted,
                    )
                }
                val appKey = proposal.params["app"]
                if (appKey == null || appKey !in FrozenToolSpec.FROZEN_APP_KEYS) {
                    return ValidationResult.Invalid(
                        reasonBn = "অনুমোদিত তালিকার বাইরের কোনো অ্যাপ খোলা যাবে না।",
                        redactedParams = redacted,
                    )
                }
            }

            ParamSpec.SAFE_TEXT_PARAMS -> {
                if (proposal.params.isEmpty() || proposal.params.size > 6) {
                    return ValidationResult.Invalid(
                        reasonBn = "সঠিক তথ্য (১ থেকে ৬টি প্যারামিটার) প্রয়োজন।",
                        redactedParams = redacted,
                    )
                }
                val sensitiveMarkers = listOf("password", "passcode", "otp", "pin", "token", "secret", "credential")
                for ((k, v) in proposal.params) {
                    val lk = k.lowercase()
                    if (sensitiveMarkers.any { lk.contains(it) }) {
                        return ValidationResult.Invalid(
                            reasonBn = "গোপন তথ্য (OTP/পাসওয়ার্ড/PIN) প্যারামিটার হিসেবে পাঠানো নিষিদ্ধ।",
                            redactedParams = redacted,
                        )
                    }
                    if (v.length > 500) {
                        return ValidationResult.Invalid(
                            reasonBn = "প্যারামিটারের দৈর্ঘ্য অনুমোদিত সীমার বাইরে।",
                            redactedParams = redacted,
                        )
                    }
                }
            }
        }

        val effectiveDef = if (effectiveFence != definition.fence) {
            definition.copy(fence = effectiveFence)
        } else {
            definition
        }

        return ValidationResult.Valid(
            definition = effectiveDef,
            redactedParams = redacted,
        )
    }

    private fun isRedCategory(toolName: String): Boolean {
        val lower = toolName.lowercase()
        return lower.contains("delete") ||
            lower.contains("remove") ||
            lower.contains("money") ||
            lower.contains("pay") ||
            lower.contains("post") ||
            lower.contains("call") ||
            lower.contains("send_sms") ||
            lower.contains("send_message") ||
            lower.contains("send_email")
    }
}
