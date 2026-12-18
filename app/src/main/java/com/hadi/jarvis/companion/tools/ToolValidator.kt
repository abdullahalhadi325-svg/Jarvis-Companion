package com.hadi.jarvis.companion.tools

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

        val definition = registry.find(proposal.tool)
            ?: return ValidationResult.Invalid(
                reasonBn = "অজানা বা অনুমোদিত নয় এমন কমান্ড (${proposal.tool}) প্রত্যাখ্যান করা হয়েছে।",
                redactedParams = redacted,
            )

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
        }

        return ValidationResult.Valid(
            definition = definition,
            redactedParams = redacted,
        )
    }
}
