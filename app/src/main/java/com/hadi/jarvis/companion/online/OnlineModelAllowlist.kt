package com.hadi.jarvis.companion.online

import com.hadi.jarvis.companion.core.OnlineProvider

data class OnlineModelInfo(
    val id: String,
    val provider: OnlineProvider,
    val displayName: String,
    val supportsStreaming: Boolean,
    val supportsTools: Boolean,
    val isDefault: Boolean = false,
)

object OnlineModelAllowlist {

    val GEMINI_MODELS = listOf(
        OnlineModelInfo(
            id = "gemini-2.5-flash",
            provider = OnlineProvider.GEMINI,
            displayName = "Gemini 2.5 Flash",
            supportsStreaming = true,
            supportsTools = true,
            isDefault = true,
        ),
        OnlineModelInfo(
            id = "gemini-1.5-flash",
            provider = OnlineProvider.GEMINI,
            displayName = "Gemini 1.5 Flash",
            supportsStreaming = true,
            supportsTools = true,
        ),
        OnlineModelInfo(
            id = "gemini-1.5-pro",
            provider = OnlineProvider.GEMINI,
            displayName = "Gemini 1.5 Pro",
            supportsStreaming = true,
            supportsTools = true,
        ),
    )

    val OPENROUTER_MODELS = listOf(
        OnlineModelInfo(
            id = "google/gemma-3-27b-it:free",
            provider = OnlineProvider.OPENROUTER,
            displayName = "Gemma 3 27B (Free)",
            supportsStreaming = true,
            supportsTools = true,
            isDefault = true,
        ),
        OnlineModelInfo(
            id = "meta-llama/llama-3.3-70b-instruct:free",
            provider = OnlineProvider.OPENROUTER,
            displayName = "Llama 3.3 70B Instruct (Free)",
            supportsStreaming = true,
            supportsTools = true,
        ),
        OnlineModelInfo(
            id = "mistralai/mistral-7b-instruct:free",
            provider = OnlineProvider.OPENROUTER,
            displayName = "Mistral 7B Instruct (Free)",
            supportsStreaming = true,
            supportsTools = false,
        ),
    )

    val GROQ_MODELS = listOf(
        OnlineModelInfo(
            id = "llama-3.3-70b-versatile",
            provider = OnlineProvider.GROQ,
            displayName = "Llama 3.3 70B Versatile",
            supportsStreaming = true,
            supportsTools = true,
            isDefault = true,
        ),
        OnlineModelInfo(
            id = "llama-3.1-8b-instant",
            provider = OnlineProvider.GROQ,
            displayName = "Llama 3.1 8B Instant",
            supportsStreaming = true,
            supportsTools = true,
        ),
        OnlineModelInfo(
            id = "mixtral-8x7b-32768",
            provider = OnlineProvider.GROQ,
            displayName = "Mixtral 8x7B",
            supportsStreaming = true,
            supportsTools = false,
        ),
    )

    val ALL_MODELS: List<OnlineModelInfo> = GEMINI_MODELS + OPENROUTER_MODELS + GROQ_MODELS
    private val ALLOWLIST_SET: Set<String> = ALL_MODELS.map { it.id }.toSet()

    fun isAllowed(modelId: String): Boolean = modelId in ALLOWLIST_SET

    fun getModel(provider: OnlineProvider, modelId: String): OnlineModelInfo? =
        ALL_MODELS.firstOrNull { it.provider == provider && it.id == modelId }

    fun defaultModel(provider: OnlineProvider): OnlineModelInfo =
        ALL_MODELS.first { it.provider == provider && it.isDefault }

    fun modelsForProvider(provider: OnlineProvider): List<OnlineModelInfo> =
        ALL_MODELS.filter { it.provider == provider }
}
