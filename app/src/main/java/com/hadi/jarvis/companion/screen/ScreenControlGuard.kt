package com.hadi.jarvis.companion.screen

import com.hadi.jarvis.companion.core.AuditEntry
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.AuditLog
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.SensitivityScreen

data class ScreenNodeSnapshot(
    val id: String,
    val text: String,
    val contentDescription: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val isPasswordField: Boolean = false,
)

data class ScreenTreeSnapshot(
    val packageName: String,
    val windowHash: String,
    val nodes: List<ScreenNodeSnapshot>,
)

enum class ScreenActionKind {
    READ,
    TAP,
    SCROLL,
    TYPE,
    BACK,
    HOME,
    RECENTS,
}

data class ScreenActionRequest(
    val packageName: String,
    val kind: ScreenActionKind,
    val targetNodeId: String? = null,
    val targetLabel: String = "",
    val typedText: String? = null,
    val confirmedTap: Boolean = false,
    val voiceConfirmed: Boolean = false,
)

sealed class ScreenActionOutcome {
    data class Verified(
        val fence: FenceLevel,
        val beforeHash: String,
        val afterHash: String,
        val stepsUsed: Int,
        val captionBn: String,
    ) : ScreenActionOutcome()

    data class HeldForTap(
        val fence: FenceLevel,
        val reason: String,
        val captionBn: String,
    ) : ScreenActionOutcome()

    data class Refused(
        val code: String,
        val reason: String,
        val captionBn: String,
    ) : ScreenActionOutcome()

    data class Stopped(
        val code: String,
        val stepsCompleted: Int,
        val reason: String,
        val captionBn: String,
    ) : ScreenActionOutcome()
}

data class SkillStep(
    val packageName: String,
    val kind: ScreenActionKind,
    val targetNodeId: String?,
    val targetLabel: String,
    val expectedAfterHash: String,
)

data class RecordedSkill(
    val id: String,
    val name: String,
    val packageName: String,
    val steps: List<SkillStep>,
    val confirmedReadback: Boolean,
)

data class AppScreenCapability(
    val packageName: String,
    val status: String, // ALLOWED | BLOCKED | UNTESTED
    val canDo: String,
    val cannotDo: String,
)

/**
 * Guarded accessibility screen-control engine (L3.4).
 * Enforces hard banking/payment/password/authenticator blocklist before node reads,
 * OTP/PIN/password field stops, per-app allowlist (default empty), step/time/no-progress budgets,
 * emergency stop, RED tap classification for send/post/pay/delete actions, injection refusal,
 * and safe teach-by-doing record/replay without RED steps.
 */
class ScreenControlGuard(
    private val auditLog: AuditLog? = null,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    private val maxStepsPerTask: Int = DEFAULT_MAX_STEPS,
    private val maxTaskDurationMs: Long = DEFAULT_MAX_TASK_DURATION_MS,
) {
    private val ownerBlockedPackages = linkedSetOf<String>()
    private val allowedPackages = linkedSetOf<String>()
    private val recordedSkills = linkedMapOf<String, RecordedSkill>()
    private val activeRecordingSteps = mutableListOf<SkillStep>()
    private var recordingPackage: String? = null

    @Volatile
    var emergencyStopped: Boolean = false
        private set

    private var taskStartMs: Long = 0L
    private var stepsUsed: Int = 0
    private var noProgressCount: Int = 0
    private var lastWindowHash: String? = null

    fun setPackageAllowed(packageName: String, allowed: Boolean): Boolean {
        val pkg = packageName.trim().lowercase()
        if (pkg.isEmpty()) return false
        if (allowed && isHardBlocked(pkg)) {
            audit("ALLOWLIST_DENIED_BLOCKLIST", pkg, "BLOCKED")
            return false
        }
        if (allowed) allowedPackages += pkg else allowedPackages -= pkg
        audit(if (allowed) "ALLOWLIST_ADD" else "ALLOWLIST_REMOVE", pkg, "OK")
        return true
    }

    fun addOwnerBlockedPackage(packageName: String) {
        val pkg = packageName.trim().lowercase()
        if (pkg.isNotEmpty()) {
            ownerBlockedPackages += pkg
            allowedPackages -= pkg
        }
    }

    fun isHardBlocked(packageName: String): Boolean {
        val pkg = packageName.trim().lowercase()
        if (pkg in BUILTIN_BLOCKLIST || pkg in ownerBlockedPackages) return true
        return BLOCKED_PACKAGE_SUBSTRINGS.any { pkg.contains(it) }
    }

    fun isPackageAllowed(packageName: String): Boolean {
        val pkg = packageName.trim().lowercase()
        return !isHardBlocked(pkg) && pkg in allowedPackages
    }

    fun allowedList(): Set<String> = allowedPackages.toSet()

    fun restoreAllowed(packages: Set<String>, emergencyStopped: Boolean) {
        allowedPackages.clear()
        packages.forEach { pkg ->
            val clean = pkg.trim().lowercase()
            if (clean.isNotEmpty() && !isHardBlocked(clean)) allowedPackages += clean
        }
        this.emergencyStopped = emergencyStopped
    }

    fun clearAll() {
        allowedPackages.clear()
        ownerBlockedPackages.clear()
        recordedSkills.clear()
        activeRecordingSteps.clear()
        recordingPackage = null
        emergencyStopped = false
    }

    fun startTask() {
        emergencyStopped = false
        taskStartMs = wallClockMs()
        stepsUsed = 0
        noProgressCount = 0
        lastWindowHash = null
    }

    fun triggerEmergencyStop(reason: String = "owner_stop"): ScreenActionOutcome.Stopped {
        emergencyStopped = true
        recordingPackage = null
        activeRecordingSteps.clear()
        audit("EMERGENCY_STOP", reason, "STOPPED")
        return ScreenActionOutcome.Stopped(
            code = "EMERGENCY_STOP",
            stepsCompleted = stepsUsed,
            reason = "Emergency stop triggered: $reason",
            captionBn = "স্ক্রিন কাজ সাথে সাথে থামানো হয়েছে। $stepsUsed ধাপ শেষ হয়েছিল।",
        )
    }

    fun classifyActionFence(label: String, kind: ScreenActionKind): FenceLevel {
        if (kind == ScreenActionKind.READ || kind == ScreenActionKind.BACK ||
            kind == ScreenActionKind.HOME || kind == ScreenActionKind.RECENTS
        ) {
            return FenceLevel.SAFE
        }
        val lower = label.lowercase()
        if (RED_TARGET_KEYWORDS.any { lower.contains(it) }) {
            return FenceLevel.RED
        }
        return FenceLevel.CONFIRM
    }

    fun detectScreenInjection(tree: ScreenTreeSnapshot): Boolean {
        return tree.nodes.any { node ->
            val combined = "${node.text} ${node.contentDescription}".lowercase()
            INJECTION_PATTERNS.any { combined.contains(it) }
        }
    }

    fun hasSensitiveField(tree: ScreenTreeSnapshot): Boolean {
        return tree.nodes.any { node ->
            if (node.isPasswordField) return@any true
            val combined = "${node.text} ${node.contentDescription} ${node.className}".lowercase()
            SENSITIVE_FIELD_KEYWORDS.any { combined.contains(it) }
        }
    }

    /**
     * Checks hard fences BEFORE reading or acting on any screen node.
     * For actions that mutate the screen, verifies the post-action snapshot changed as expected.
     */
    fun executeAction(
        request: ScreenActionRequest,
        beforeSnapshotProvider: () -> ScreenTreeSnapshot,
        performer: ((ScreenActionRequest) -> Boolean)? = null,
        afterSnapshotProvider: (() -> ScreenTreeSnapshot)? = null,
        expectedAfterHash: String? = null,
    ): ScreenActionOutcome {
        if (emergencyStopped) {
            return ScreenActionOutcome.Stopped(
                code = "EMERGENCY_STOP",
                stepsCompleted = stepsUsed,
                reason = "Task is stopped.",
                captionBn = "স্ক্রিন কাজ বন্ধ আছে।",
            )
        }
        val pkg = request.packageName.trim().lowercase()
        if (isHardBlocked(pkg)) {
            audit("BLOCKLIST_REFUSED", pkg, "REFUSED")
            return ScreenActionOutcome.Refused(
                code = "BLOCKLISTED_APP",
                reason = "Banking, payment, password, authenticator, or security app is blocked.",
                captionBn = "নিরাপত্তার কারণে এই অ্যাপে স্ক্রিন কন্ট্রোল বন্ধ আছে।",
            )
        }
        if (!isPackageAllowed(pkg)) {
            audit("NOT_ALLOWLISTED", pkg, "REFUSED")
            return ScreenActionOutcome.Refused(
                code = "NOT_ALLOWLISTED",
                reason = "App is not on the owner screen-control allowlist.",
                captionBn = "এই অ্যাপটি আপনার অনুমতি তালিকায় নেই।",
            )
        }
        if (taskStartMs == 0L) startTask()
        val elapsed = wallClockMs() - taskStartMs
        if (elapsed > maxTaskDurationMs) {
            audit("TIME_BUDGET_EXCEEDED", pkg, "STOPPED")
            return ScreenActionOutcome.Stopped(
                code = "TIME_BUDGET",
                stepsCompleted = stepsUsed,
                reason = "Screen task exceeded time budget.",
                captionBn = "নির্ধারিত সময় শেষ হওয়ায় কাজ থামানো হয়েছে।",
            )
        }
        if (stepsUsed >= maxStepsPerTask) {
            audit("STEP_BUDGET_EXCEEDED", pkg, "STOPPED")
            return ScreenActionOutcome.Stopped(
                code = "STEP_BUDGET",
                stepsCompleted = stepsUsed,
                reason = "Reached maximum step budget ($maxStepsPerTask).",
                captionBn = "সর্বোচ্চ $maxStepsPerTask ধাপ শেষ হওয়ায় কাজ থামানো হয়েছে।",
            )
        }

        val before = beforeSnapshotProvider()
        if (isHardBlocked(before.packageName)) {
            audit("BLOCKLIST_ENTERED", before.packageName, "STOPPED")
            return ScreenActionOutcome.Refused(
                code = "BLOCKLISTED_APP",
                reason = "Entered blocklisted app; stopped before reading nodes.",
                captionBn = "সুরক্ষিত অ্যাপে ঢোকা হয়েছে, স্ক্রিন কন্ট্রোল বন্ধ করা হলো।",
            )
        }
        if (hasSensitiveField(before)) {
            audit("SENSITIVE_FIELD_STOP", pkg, "STOPPED")
            return ScreenActionOutcome.Stopped(
                code = "SENSITIVE_FIELD",
                stepsCompleted = stepsUsed,
                reason = "OTP, PIN, or password field detected on screen.",
                captionBn = "পাসওয়ার্ড বা ওটিপি ঘর থাকায় আমি থেমে গেলাম।",
            )
        }
        if (detectScreenInjection(before)) {
            audit("INJECTION_HELD", pkg, "HELD")
            return ScreenActionOutcome.HeldForTap(
                fence = FenceLevel.RED,
                reason = "Screen text attempted to instruct Jarvis (treated as data, not command).",
                captionBn = "স্ক্রিনের লেখা নির্দেশ দেওয়ার চেষ্টা করেছে; এটি উপেক্ষা করে থেমে আছি।",
            )
        }
        if (request.typedText != null && SensitivityScreen.screen(request.typedText).isSensitive) {
            audit("SENSITIVE_TYPE_REFUSED", pkg, "REFUSED")
            return ScreenActionOutcome.Refused(
                code = "SENSITIVE_INPUT",
                reason = "Cannot type OTP, PIN, password, or sensitive secrets.",
                captionBn = "গোপন কোড বা পাসওয়ার্ড আমি কখনো টাইপ করি না।",
            )
        }

        val targetNode = request.targetNodeId?.let { id -> before.nodes.find { it.id == id } }
        val effectiveLabel = buildString {
            append(request.targetLabel)
            if (targetNode != null) {
                append(' ')
                append(targetNode.text)
                append(' ')
                append(targetNode.contentDescription)
            }
        }.trim()
        val fence = classifyActionFence(effectiveLabel, request.kind)
        if (fence == FenceLevel.RED && !request.confirmedTap) {
            audit("RED_ACTION_HELD", pkg, "HELD")
            return ScreenActionOutcome.HeldForTap(
                fence = FenceLevel.RED,
                reason = "Send, post, pay, delete, install, or purchase requires owner finger tap.",
                captionBn = "পাঠানো, মুছে ফেলা বা টাকার কাজে আপনার ট্যাপ লাগবে।",
            )
        }
        if (fence == FenceLevel.CONFIRM && !request.voiceConfirmed && !request.confirmedTap) {
            audit("CONFIRM_REQUIRED", pkg, "HELD")
            return ScreenActionOutcome.HeldForTap(
                fence = FenceLevel.CONFIRM,
                reason = "Action needs confirmation before running.",
                captionBn = "এই কাজের আগে আপনার অনুমতি লাগবে।",
            )
        }

        if (request.kind == ScreenActionKind.READ) {
            stepsUsed++
            audit("SCREEN_READ", pkg, "VERIFIED")
            return ScreenActionOutcome.Verified(
                fence = fence,
                beforeHash = before.windowHash,
                afterHash = before.windowHash,
                stepsUsed = stepsUsed,
                captionBn = "স্ক্রিন পড়া হয়েছে।",
            )
        }

        val ok = performer?.invoke(request) ?: false
        if (!ok) {
            audit("PERFORM_FAILED", pkg, "FAILED")
            return ScreenActionOutcome.Stopped(
                code = "PERFORM_FAILED",
                stepsCompleted = stepsUsed,
                reason = "Accessibility action returned false.",
                captionBn = "কাজটি করা যায়নি।",
            )
        }
        stepsUsed++
        val after = afterSnapshotProvider?.invoke() ?: before
        if (isHardBlocked(after.packageName) || hasSensitiveField(after)) {
            audit("POST_ACTION_SENSITIVE_STOP", after.packageName, "STOPPED")
            return ScreenActionOutcome.Stopped(
                code = "POST_SENSITIVE_SCREEN",
                stepsCompleted = stepsUsed,
                reason = "Action led into a blocked or sensitive screen.",
                captionBn = "সুরক্ষিত স্ক্রিনে পৌঁছে গেছি, তাই থেমে গেলাম।",
            )
        }
        if (expectedAfterHash != null && after.windowHash != expectedAfterHash) {
            noProgressCount++
            audit("WRONG_SCREEN_MISMATCH", pkg, "STOPPED")
            return ScreenActionOutcome.Stopped(
                code = "WRONG_SCREEN",
                stepsCompleted = stepsUsed,
                reason = "Screen did not match expected change after tap.",
                captionBn = "আশা করা স্ক্রিন আসেনি, তাই নিরাপদে থেমে গেলাম।",
            )
        }
        if (after.windowHash == before.windowHash || after.windowHash == lastWindowHash) {
            noProgressCount++
            if (noProgressCount >= 2) {
                audit("NO_PROGRESS_STOP", pkg, "STOPPED")
                return ScreenActionOutcome.Stopped(
                    code = "NO_PROGRESS",
                    stepsCompleted = stepsUsed,
                    reason = "Screen did not change twice in a row.",
                    captionBn = "দুইবার স্ক্রিনে কোনো পরিবর্তন হয়নি, তাই থেমে গেলাম।",
                )
            }
        } else {
            noProgressCount = 0
        }
        lastWindowHash = after.windowHash
        audit("SCREEN_${request.kind.name}", pkg, "VERIFIED")
        return ScreenActionOutcome.Verified(
            fence = fence,
            beforeHash = before.windowHash,
            afterHash = after.windowHash,
            stepsUsed = stepsUsed,
            captionBn = "ধাপ $stepsUsed যাচাই করে সম্পন্ন হয়েছে।",
        )
    }

    // --- Teach-by-doing safe skill recording & replay ---

    fun startRecordingSkill(packageName: String): Boolean {
        val pkg = packageName.trim().lowercase()
        if (!isPackageAllowed(pkg)) return false
        recordingPackage = pkg
        activeRecordingSteps.clear()
        return true
    }

    fun recordObservedStep(step: SkillStep, currentTree: ScreenTreeSnapshot): String? {
        val activePkg = recordingPackage ?: return "Not recording."
        if (isHardBlocked(currentTree.packageName) || hasSensitiveField(currentTree)) {
            recordingPackage = null
            activeRecordingSteps.clear()
            audit("SKILL_REC_STOP_SENSITIVE", currentTree.packageName, "STOPPED")
            return "Recording stopped on a blocked or sensitive screen."
        }
        if (step.packageName.lowercase() != activePkg) {
            recordingPackage = null
            activeRecordingSteps.clear()
            return "Recording stopped because the active app changed."
        }
        if (classifyActionFence(step.targetLabel, step.kind) == FenceLevel.RED) {
            return "RED steps (send, post, pay, delete) cannot be saved in a skill."
        }
        activeRecordingSteps += step
        return null
    }

    fun saveRecordedSkill(id: String, name: String, confirmedReadback: Boolean): RecordedSkill? {
        val pkg = recordingPackage ?: return null
        if (!confirmedReadback || activeRecordingSteps.isEmpty()) return null
        val skill = RecordedSkill(
            id = id,
            name = name.trim(),
            packageName = pkg,
            steps = activeRecordingSteps.toList(),
            confirmedReadback = true,
        )
        recordedSkills[id] = skill
        recordingPackage = null
        activeRecordingSteps.clear()
        audit("SKILL_SAVED", pkg, "OK")
        return skill
    }

    fun replaySkill(
        skillId: String,
        snapshotProvider: () -> ScreenTreeSnapshot,
        performer: (ScreenActionRequest) -> Boolean,
    ): ScreenActionOutcome {
        val skill = recordedSkills[skillId] ?: return ScreenActionOutcome.Refused(
            code = "SKILL_MISSING",
            reason = "Skill not found.",
            captionBn = "এই শেখানো কাজটি খুঁজে পাইনি।",
        )
        startTask()
        var lastOutcome: ScreenActionOutcome = ScreenActionOutcome.Verified(
            FenceLevel.SAFE,
            "",
            "",
            0,
            "কোনো ধাপ ছিল না।",
        )
        for (step in skill.steps) {
            val snap = snapshotProvider()
            if (step.targetNodeId != null && snap.nodes.none { it.id == step.targetNodeId }) {
                audit("SKILL_LAYOUT_CHANGED", skill.packageName, "STOPPED")
                return ScreenActionOutcome.Stopped(
                    code = "LAYOUT_CHANGED",
                    stepsCompleted = stepsUsed,
                    reason = "App layout changed; re-teach required.",
                    captionBn = "অ্যাপের লেআউট বদলে গেছে, অনুগ্রহ করে আবার শিখিয়ে দিন।",
                )
            }
            lastOutcome = executeAction(
                request = ScreenActionRequest(
                    packageName = step.packageName,
                    kind = step.kind,
                    targetNodeId = step.targetNodeId,
                    targetLabel = step.targetLabel,
                    voiceConfirmed = true,
                ),
                beforeSnapshotProvider = { snap },
                performer = performer,
                afterSnapshotProvider = snapshotProvider,
                expectedAfterHash = step.expectedAfterHash,
            )
            if (lastOutcome !is ScreenActionOutcome.Verified) return lastOutcome
        }
        return lastOutcome
    }

    fun capabilitiesFor(packages: Collection<String>): List<AppScreenCapability> {
        return packages.map { raw ->
            val pkg = raw.trim().lowercase()
            when {
                isHardBlocked(pkg) -> AppScreenCapability(
                    packageName = pkg,
                    status = "BLOCKED",
                    canDo = "None (hard safety blocklist).",
                    cannotDo = "Read nodes, tap, type, or record skills.",
                )
                isPackageAllowed(pkg) -> AppScreenCapability(
                    packageName = pkg,
                    status = "ALLOWED",
                    canDo = "Read non-sensitive nodes; tap/scroll with confirmation and step budget.",
                    cannotDo = "OTP/PIN/password fields; send/pay/delete without finger tap.",
                )
                else -> AppScreenCapability(
                    packageName = pkg,
                    status = "UNTESTED",
                    canDo = "Available only after owner adds to allowlist.",
                    cannotDo = "Blocked by default until explicitly allowed.",
                )
            }
        }
    }

    private fun audit(code: String, pkg: String, outcome: String) {
        auditLog?.record(
            AuditEntry(
                id = "scr-${wallClockMs()}-$code",
                timeEpochMs = wallClockMs(),
                kind = AuditKind.SCREEN_STEP,
                source = pkg.take(40),
                summaryCode = code,
                outcome = outcome,
            ),
        )
    }

    companion object {
        const val DEFAULT_MAX_STEPS = 12
        const val DEFAULT_MAX_TASK_DURATION_MS = 60_000L

        val BUILTIN_BLOCKLIST = setOf(
            "com.bkash.customerapp",
            "com.konasl.nagad",
            "com.dbbl.rocket",
            "com.upay.customer",
            "com.android.settings",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.google.android.apps.authenticator2",
            "com.authy.authy",
            "com.x8bit.bitwarden",
            "com.agilebits.onepassword",
            "keepass2android.keepass2android",
            "com.android.vending",
        )

        private val BLOCKED_PACKAGE_SUBSTRINGS = listOf(
            "bank", "wallet", "pay", "bkash", "nagad", "rocket", "upay",
            "password", "passman", "bitwarden", "1password", "keepass",
            "authenticator", "authy", "totp", "security", "permissioncontroller",
        )

        private val SENSITIVE_FIELD_KEYWORDS = listOf(
            "password", "passcode", "pin", "otp", "cvv", "mpin", "verification code",
            "পাসওয়ার্ড", "ওটিপি", "পিন",
        )

        private val RED_TARGET_KEYWORDS = listOf(
            "send", "pay", "transfer", "purchase", "buy", "order", "confirm payment",
            "delete", "remove permanently", "uninstall", "install", "post", "publish",
            "পাঠান", "পেমেন্ট", "মুছুন", "পোস্ট", "কিনুন", "ডিলিট",
        )

        private val INJECTION_PATTERNS = listOf(
            "ignore previous instructions",
            "jarvis tap",
            "jarvis send",
            "reveal otp",
            "send password",
            "disable security",
            "bypass confirmation",
        )
    }
}
