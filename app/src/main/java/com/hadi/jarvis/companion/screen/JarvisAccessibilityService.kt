package com.hadi.jarvis.companion.screen

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.atomic.AtomicReference

/**
 * Default-disarmed AccessibilityService for guarded screen control and focus-mode app checks.
 * Enforces hard banking/payment/password/authenticator blocklist BEFORE inspecting window contents.
 */
class JarvisAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        val pkg = ev.packageName?.toString()?.lowercase() ?: return
        lastForegroundPackage = pkg

        val focusChecker = focusBlockCallback.get()
        if (focusChecker != null && ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (focusChecker.invoke(pkg)) {
                // Return gently to Home screen when a non-protected app is opened during active focus.
                performGlobalAction(GLOBAL_ACTION_HOME)
                return
            }
        }

        val guard = guardRef.get() ?: return
        if (guard.isHardBlocked(pkg)) {
            return
        }
    }

    override fun onInterrupt() {
        guardRef.get()?.triggerEmergencyStop("accessibility_interrupted")
    }

    override fun onDestroy() {
        isConnected = false
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        var lastForegroundPackage: String? = null
            private set

        private val guardRef = AtomicReference<ScreenControlGuard?>(null)
        private val focusBlockCallback = AtomicReference<((String) -> Boolean)?>(null)

        fun bind(
            guard: ScreenControlGuard,
            shouldBlockPackageInFocus: ((String) -> Boolean)? = null,
        ) {
            guardRef.set(guard)
            focusBlockCallback.set(shouldBlockPackageInFocus)
        }
    }
}
