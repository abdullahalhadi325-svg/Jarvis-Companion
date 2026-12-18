package com.hadi.jarvis.companion.router

import com.hadi.jarvis.companion.core.BrainTier

// README: SLM routing decisions
class TierRoutingPolicy {
    fun escalationOrder(): List<BrainTier> = listOf(
        BrainTier.RULE,
        BrainTier.SLM_ROUTER,
        BrainTier.LOCAL_LLM,
        BrainTier.ONLINE,
        BrainTier.MUSE_OVERSIGHT,
    )

    fun nextFallback(current: BrainTier): BrainTier? {
        val order = escalationOrder()
        val index = order.indexOf(current)
        return if (index in 0 until order.lastIndex) order[index + 1] else null
    }
}
