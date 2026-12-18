package com.hadi.jarvis.companion.proactive

import com.hadi.jarvis.companion.core.FenceLevel

// README: companion nudges and emergency signals
class ProactiveSignalRule {
    enum class Urgency {
        GENTLE_NUDGE,
        TIMELY_REMINDER,
        EMERGENCY,
    }

    fun requiredFence(urgency: Urgency): FenceLevel = when (urgency) {
        Urgency.GENTLE_NUDGE -> FenceLevel.SAFE
        Urgency.TIMELY_REMINDER -> FenceLevel.CONFIRM
        Urgency.EMERGENCY -> FenceLevel.RED
    }
}
