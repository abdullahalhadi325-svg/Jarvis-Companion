package com.hadi.jarvis.companion.emergency

import com.hadi.jarvis.companion.core.AuditEntry
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.AuditLog

enum class RemoteCommandType {
    LOCATE_NOW,
    RING,
    LOCK_SCREEN_MESSAGE,
    REPORT_BATTERY_PLACE,
    START_EMERGENCY_PACKET,
}

data class RemoteCommandRequest(
    val command: String,
    val nonce: String,
    val issuedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val authenticatedSession: Boolean,
    val signaturePresent: Boolean,
)

sealed class RemoteCommandResult {
    data class Accepted(val type: RemoteCommandType) : RemoteCommandResult()
    data class Refused(val code: String, val reason: String) : RemoteCommandResult()
}

interface RemoteAuthBackend {
    val isAvailable: Boolean
    val unavailableReason: String
}

class AbsentRemoteAuthBackend : RemoteAuthBackend {
    override val isAvailable: Boolean = false
    override val unavailableReason: String = UNAVAILABLE_MESSAGE

    companion object {
        const val UNAVAILABLE_MESSAGE = "Remote control needs secure account sign-in, not available yet"
    }
}

/**
 * L3.9 Remote Control Gate.
 * Ships default OFF and unavailable because this app has no 2FA owner-account backend.
 * Enforces allowlist-only commands, session auth, signature presence, expiry, nonce replay guard,
 * on-phone kill switch, and full audit logging.
 */
class RemoteControlGate(
    private val authBackend: RemoteAuthBackend = AbsentRemoteAuthBackend(),
    private val auditLog: AuditLog? = null,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val usedNonces = mutableSetOf<String>()
    private var enabled: Boolean = false
    private var killSwitchEngaged: Boolean = false

    fun availability(): Pair<Boolean, String?> =
        if (authBackend.isAvailable) true to null else false to authBackend.unavailableReason

    fun isEnabled(): Boolean = authBackend.isAvailable && enabled && !killSwitchEngaged

    fun setEnabled(enable: Boolean, confirmedRedTap: Boolean): Boolean {
        if (!enable) {
            enabled = false
            audit("REMOTE_DISABLED", "OK")
            return true
        }
        if (!authBackend.isAvailable || !confirmedRedTap) {
            enabled = false
            audit("REMOTE_ENABLE_REFUSED", if (!authBackend.isAvailable) "NO_AUTH_BACKEND" else "NO_TAP")
            return false
        }
        killSwitchEngaged = false
        enabled = true
        audit("REMOTE_ENABLED", "OK")
        return true
    }

    fun engageKillSwitch() {
        killSwitchEngaged = true
        enabled = false
        audit("REMOTE_KILL_SWITCH", "STOPPED")
    }

    fun evaluate(request: RemoteCommandRequest): RemoteCommandResult {
        if (!authBackend.isAvailable) {
            audit("REMOTE_NO_BACKEND", "REFUSED")
            return RemoteCommandResult.Refused("UNAVAILABLE", authBackend.unavailableReason)
        }
        if (killSwitchEngaged || !enabled) {
            audit("REMOTE_DISABLED", "REFUSED")
            return RemoteCommandResult.Refused("DISABLED", "Remote control is off.")
        }
        if (!request.authenticatedSession || !request.signaturePresent) {
            audit("REMOTE_UNAUTHENTICATED", "REFUSED")
            return RemoteCommandResult.Refused("UNAUTHENTICATED", "Authenticated signed session required.")
        }
        val now = wallClockMs()
        if (request.expiresAtEpochMs <= now || (request.expiresAtEpochMs - request.issuedAtEpochMs) > MAX_TTL_MS) {
            audit("REMOTE_EXPIRED", "REFUSED")
            return RemoteCommandResult.Refused("EXPIRED", "Command expired.")
        }
        if (request.nonce.isBlank() || request.nonce in usedNonces) {
            audit("REMOTE_REPLAY", "REFUSED")
            return RemoteCommandResult.Refused("REPLAY", "Nonce already used or empty.")
        }
        val type = runCatching { RemoteCommandType.valueOf(request.command.uppercase()) }.getOrNull()
        if (type == null) {
            audit("REMOTE_FORBIDDEN_CMD", request.command.take(24))
            return RemoteCommandResult.Refused(
                "NOT_ALLOWLISTED",
                "Command not in remote allowlist (delete/money/messages/camera/mic/files forbidden).",
            )
        }
        usedNonces += request.nonce
        audit("REMOTE_ACCEPTED", type.name)
        return RemoteCommandResult.Accepted(type)
    }

    private fun audit(code: String, outcome: String) {
        auditLog?.record(
            AuditEntry(
                id = "rem-${wallClockMs()}-$code",
                timeEpochMs = wallClockMs(),
                kind = AuditKind.REMOTE_REFUSED,
                source = "remote",
                summaryCode = code,
                outcome = outcome,
            ),
        )
    }

    companion object {
        const val MAX_TTL_MS = 5L * 60L * 1000L
    }
}
