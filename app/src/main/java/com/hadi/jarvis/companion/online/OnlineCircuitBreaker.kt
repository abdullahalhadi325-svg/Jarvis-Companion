package com.hadi.jarvis.companion.online

import com.hadi.jarvis.companion.core.OnlineAvailability
import com.hadi.jarvis.companion.core.OnlineAvailabilitySnapshot
import com.hadi.jarvis.companion.core.OnlineProvider
import com.hadi.jarvis.companion.core.ProviderAvailabilitySnapshot

class OnlineCircuitBreaker(
    private val keyVault: OnlineKeyVault,
    private val preferencesStore: OnlinePreferencesStore,
    private val monotonicClockMs: () -> Long = { System.currentTimeMillis() },
) : OnlineAvailability {

    private data class ProviderCircuitState(
        var cooldownUntilMonoMs: Long = 0L,
        var consecutive429Count: Int = 0,
        var keyRejected: Boolean = false,
        var simulateLimitActive: Boolean = false,
    )

    private val lock = Any()
    private val states = OnlineProvider.entries.associateWith { ProviderCircuitState() }

    fun record429(provider: OnlineProvider, retryAfterSeconds: Long? = null, now: Long = monotonicClockMs()) {
        synchronized(lock) {
            val s = states[provider] ?: return
            val cooldownDurationMs = if (retryAfterSeconds != null && retryAfterSeconds > 0) {
                retryAfterSeconds * 1000L
            } else {
                val backoffMultiplier = (1 shl s.consecutive429Count.coerceAtMost(10))
                (BASE_COOLDOWN_MS * backoffMultiplier).coerceAtMost(MAX_COOLDOWN_MS)
            }
            s.cooldownUntilMonoMs = now + cooldownDurationMs
            s.consecutive429Count++
        }
    }

    fun recordKeyRejected(provider: OnlineProvider) {
        synchronized(lock) {
            states[provider]?.keyRejected = true
        }
    }

    fun recordSuccess(provider: OnlineProvider) {
        synchronized(lock) {
            val s = states[provider] ?: return
            s.consecutive429Count = 0
            s.cooldownUntilMonoMs = 0L
            s.keyRejected = false
        }
    }

    fun clearKeyRejected(provider: OnlineProvider) {
        synchronized(lock) {
            states[provider]?.keyRejected = false
        }
    }

    fun setSimulateLimit(provider: OnlineProvider, active: Boolean) {
        synchronized(lock) {
            states[provider]?.simulateLimitActive = active
        }
    }

    fun isSimulateLimitActive(provider: OnlineProvider): Boolean {
        synchronized(lock) {
            return states[provider]?.simulateLimitActive ?: false
        }
    }

    fun consumeSimulateLimit(provider: OnlineProvider): Boolean {
        synchronized(lock) {
            val s = states[provider] ?: return false
            val wasActive = s.simulateLimitActive
            s.simulateLimitActive = false
            return wasActive
        }
    }

    fun isProviderEligible(provider: OnlineProvider, now: Long = monotonicClockMs()): Boolean {
        synchronized(lock) {
            if (!preferencesStore.masterEnabled) return false
            if (!keyVault.hasKey(provider)) return false
            val s = states[provider] ?: return false
            if (s.keyRejected) return false
            if (s.cooldownUntilMonoMs > now) return false
            if (s.simulateLimitActive) return false
            return true
        }
    }

    override fun snapshot(): OnlineAvailabilitySnapshot {
        val now = monotonicClockMs()
        val master = preferencesStore.masterEnabled
        val map = mutableMapOf<OnlineProvider, ProviderAvailabilitySnapshot>()

        synchronized(lock) {
            for (p in OnlineProvider.entries) {
                val s = states[p] ?: ProviderCircuitState()
                val remainingCooldown = (s.cooldownUntilMonoMs - now).coerceAtLeast(0L)
                val hasKey = keyVault.hasKey(p)
                map[p] = ProviderAvailabilitySnapshot(
                    provider = p,
                    hasUsableKey = hasKey,
                    keyRejected = s.keyRejected,
                    cooldownRemainingMs = remainingCooldown,
                )
            }
        }

        return OnlineAvailabilitySnapshot(
            masterEnabled = master,
            providers = map,
            internetKnown = null,
        )
    }

    companion object {
        const val BASE_COOLDOWN_MS = 60_000L // 60 seconds
        const val MAX_COOLDOWN_MS = 15 * 60 * 1000L // 15 minutes
    }
}
