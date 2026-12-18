package com.hadi.jarvis.companion.orb

import com.hadi.jarvis.companion.core.FenceLevel

// README: transparent particle orb overlay
class OrbVisualPolicy {
    enum class SignalMode {
        CALM,
        ATTENTION,
        APPROVAL_REQUIRED,
    }

    fun signalModeFor(fence: FenceLevel): SignalMode = when (fence) {
        FenceLevel.SAFE -> SignalMode.CALM
        FenceLevel.CONFIRM -> SignalMode.ATTENTION
        FenceLevel.RED -> SignalMode.APPROVAL_REQUIRED
    }
}
