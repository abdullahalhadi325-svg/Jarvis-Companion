package com.hadi.jarvis.companion.online

import com.hadi.jarvis.companion.core.BrainTier

// README: Gemini/OpenRouter/Groq routing
class OnlineRoutingSpec {
    enum class Provider {
        GEMINI,
        OPENROUTER,
        GROQ,
    }

    fun associatedTier(): BrainTier = BrainTier.ONLINE

    fun defaultFailoverOrder(): List<Provider> = listOf(
        Provider.GEMINI,
        Provider.OPENROUTER,
        Provider.GROQ,
    )
}
