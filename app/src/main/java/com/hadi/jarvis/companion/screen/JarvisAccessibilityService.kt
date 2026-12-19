package com.hadi.jarvis.companion.screen

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class RecordedScreenStep(
    val packageName: String,
    val action: String,
    val targetLabel: String,
    val timestampMs: Long,
)

/**
 * Default-disarmed AccessibilityService for guarded screen control, focus-mode app checks,
 * teach-by-showing routine recording, and verified routine replay.
 * Enforces hard banking/payment/password/authenticator/settings blocklist BEFORE inspecting window contents.
 */
class JarvisAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
        activeInstanceRef.set(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        val pkg = ev.packageName?.toString()?.lowercase() ?: return
        lastForegroundPackage = pkg

        val focusChecker = focusBlockCallback.get()
        if (focusChecker != null && ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (focusChecker.invoke(pkg)) {
                performGlobalAction(GLOBAL_ACTION_HOME)
                return
            }
        }

        val guard = guardRef.get() ?: return
        if (guard.isHardBlocked(pkg)) {
            if (isRecording.get()) {
                // Immediately abort recording if owner enters a sensitive app.
                isRecording.set(false)
                onRecordingAbortedListener.get()?.invoke("Recording stopped: entered protected app ($pkg).")
            }
            return
        }

        if (isRecording.get() && !guard.isPackageAllowed(pkg)) {
            // Recording only inside owner-allowlisted apps (audit P0).
            isRecording.set(false)
            onRecordingAbortedListener.get()?.invoke("Recording stopped: $pkg is not on the screen allowlist.")
            return
        }
        if (isRecording.get() && ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val label = ev.text?.joinToString(" ")?.trim().orEmpty()
                .ifBlank { ev.contentDescription?.toString()?.trim().orEmpty() }
            if (label.isNotBlank() && recordedSteps.size < MAX_RECORDED_STEPS) {
                recordedSteps.add(
                    RecordedScreenStep(
                        packageName = pkg,
                        action = "tap",
                        targetLabel = label.take(64),
                        timestampMs = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    override fun onInterrupt() {
        isRecording.set(false)
        guardRef.get()?.triggerEmergencyStop("accessibility_interrupted")
    }

    override fun onDestroy() {
        isConnected = false
        isRecording.set(false)
        activeInstanceRef.compareAndSet(this, null)
        super.onDestroy()
    }

    private fun performTapByLabelInternal(label: String): Result<String> {
        val root = rootInActiveWindow
            ?: return Result.failure(IllegalStateException("No active window available"))
        val pkg = root.packageName?.toString()?.lowercase().orEmpty()
        val guard = guardRef.get()
        if (guard != null && (guard.isHardBlocked(pkg) || guard.emergencyStopped)) {
            return Result.failure(SecurityException("Screen action blocked on protected app or emergency stop active"))
        }
        val matches = root.findAccessibilityNodeInfosByText(label)
        val clickable = matches?.firstOrNull { it.isClickable } ?: matches?.firstOrNull()?.parent?.takeIf { it.isClickable }
            ?: return Result.failure(IllegalStateException("Control '$label' not found on screen"))
        val ok = clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return if (ok) {
            Result.success("Tapped '$label'")
        } else {
            Result.failure(IllegalStateException("Failed to click '$label'"))
        }
    }

    private fun performScrollForwardInternal(): Result<String> {
        val root = rootInActiveWindow
            ?: return Result.failure(IllegalStateException("No active window available"))
        val pkg = root.packageName?.toString()?.lowercase().orEmpty()
        val guard = guardRef.get()
        if (guard != null && (guard.isHardBlocked(pkg) || guard.emergencyStopped)) {
            return Result.failure(SecurityException("Scroll blocked on protected app or emergency stop active"))
        }
        val scrollable = findScrollableNode(root)
            ?: return Result.failure(IllegalStateException("No scrollable view found"))
        val ok = scrollable.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        return if (ok) Result.success("Scrolled forward") else Result.failure(IllegalStateException("Scroll action rejected"))
    }

    private fun performTypeTextInternal(text: String): Result<String> {
        val root = rootInActiveWindow
            ?: return Result.failure(IllegalStateException("No active window available"))
        val pkg = root.packageName?.toString()?.lowercase().orEmpty()
        val guard = guardRef.get()
        if (guard != null && (guard.isHardBlocked(pkg) || guard.emergencyStopped)) {
            return Result.failure(SecurityException("Typing blocked on protected app or emergency stop active"))
        }
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return Result.failure(IllegalStateException("No focused text input field"))
        if (focused.isPassword) {
            return Result.failure(SecurityException("Refusing to type into a password field"))
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) Result.success("Entered text") else Result.failure(IllegalStateException("Failed to enter text"))
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val found = findScrollableNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    companion object {
        private const val MAX_RECORDED_STEPS = 25

        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        var lastForegroundPackage: String? = null
            private set

        private val guardRef = AtomicReference<ScreenControlGuard?>(null)
        private val focusBlockCallback = AtomicReference<((String) -> Boolean)?>(null)
        private val onRecordingAbortedListener = AtomicReference<((String) -> Unit)?>(null)
        private val activeInstanceRef = AtomicReference<JarvisAccessibilityService?>(null)
        private val isRecording = AtomicBoolean(false)
        private val recordedSteps = CopyOnWriteArrayList<RecordedScreenStep>()

        fun bind(
            guard: ScreenControlGuard,
            shouldBlockPackageInFocus: ((String) -> Boolean)? = null,
            onRecordingAborted: ((String) -> Unit)? = null,
        ) {
            guardRef.set(guard)
            focusBlockCallback.set(shouldBlockPackageInFocus)
            onRecordingAbortedListener.set(onRecordingAborted)
        }

        fun startRecording(): Boolean {
            if (!isConnected) return false
            recordedSteps.clear()
            isRecording.set(true)
            return true
        }

        fun stopRecording(): List<RecordedScreenStep> {
            isRecording.set(false)
            return recordedSteps.toList()
        }

        fun performBack(): Result<String> {
            val svc = activeInstanceRef.get()
                ?: return Result.failure(IllegalStateException("Accessibility Service not connected"))
            return if (svc.performGlobalAction(GLOBAL_ACTION_BACK)) {
                Result.success("Navigated back")
            } else {
                Result.failure(IllegalStateException("Back action rejected"))
            }
        }

        fun performHome(): Result<String> {
            val svc = activeInstanceRef.get()
                ?: return Result.failure(IllegalStateException("Accessibility Service not connected"))
            return if (svc.performGlobalAction(GLOBAL_ACTION_HOME)) {
                Result.success("Returned to Home")
            } else {
                Result.failure(IllegalStateException("Home action rejected"))
            }
        }

        fun tapByLabel(label: String): Result<String> {
            val svc = activeInstanceRef.get()
                ?: return Result.failure(IllegalStateException("Accessibility Service not connected"))
            return svc.performTapByLabelInternal(label)
        }

        fun scrollForward(): Result<String> {
            val svc = activeInstanceRef.get()
                ?: return Result.failure(IllegalStateException("Accessibility Service not connected"))
            return svc.performScrollForwardInternal()
        }

        /** Current window snapshot for the guard (empty if unavailable). */
        fun snapshot(): ScreenTreeSnapshot {
            val svc = activeInstanceRef.get()
                ?: return ScreenTreeSnapshot("", "unavailable", emptyList())
            val root = svc.rootInActiveWindow
                ?: return ScreenTreeSnapshot(lastForegroundPackage.orEmpty(), "no-window", emptyList())
            val nodes = mutableListOf<ScreenNodeSnapshot>()
            fun walk(node: AccessibilityNodeInfo?, depth: Int) {
                if (node == null || depth > 12 || nodes.size >= 200) return
                nodes += ScreenNodeSnapshot(
                    id = node.viewIdResourceName.orEmpty(),
                    text = node.text?.toString().orEmpty().take(80),
                    contentDescription = node.contentDescription?.toString().orEmpty().take(80),
                    className = node.className?.toString().orEmpty(),
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    isPasswordField = node.isPassword,
                )
                for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1)
            }
            walk(root, 0)
            val pkg = root.packageName?.toString()?.lowercase().orEmpty()
            val hash = (pkg + nodes.joinToString("|") { it.text + it.contentDescription }).hashCode().toString()
            return ScreenTreeSnapshot(pkg, hash, nodes)
        }

        /** Perform one guarded action; guard checks happen in ScreenControlGuard. */
        fun perform(request: ScreenActionRequest): Boolean {
            val result = when (request.kind) {
                ScreenActionKind.READ -> Result.success("read")
                ScreenActionKind.TAP -> tapByLabel(request.targetLabel)
                ScreenActionKind.SCROLL -> scrollForward()
                ScreenActionKind.TYPE -> typeText(request.typedText.orEmpty())
                ScreenActionKind.BACK -> performBack()
                ScreenActionKind.HOME -> performHome()
                ScreenActionKind.RECENTS -> {
                    val svc = activeInstanceRef.get()
                    if (svc != null && svc.performGlobalAction(GLOBAL_ACTION_RECENTS)) {
                        Result.success("recents")
                    } else {
                        Result.failure(IllegalStateException("Recents rejected"))
                    }
                }
            }
            return result.isSuccess
        }

        fun typeText(text: String): Result<String> {
            val svc = activeInstanceRef.get()
                ?: return Result.failure(IllegalStateException("Accessibility Service not connected"))
            return svc.performTypeTextInternal(text)
        }
    }
}
