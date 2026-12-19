package com.hadi.jarvis.companion.emergency

import com.hadi.jarvis.companion.core.AuditEntry
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.AuditLog

data class BackupContact(
    val id: String,
    val label: String,
    private val fullNumber: String,
    val isTestNumber: Boolean = false,
) {
    fun maskedNumber(): String {
        val digits = fullNumber.filter { it.isDigit() }
        return if (digits.length <= 4) "****" else "****${digits.takeLast(4)}"
    }

    internal fun dialNumber(): String = fullNumber
}

data class TheftSignals(
    val failedUnlocks: Int = 0,
    val simChangedOrRemoved: Boolean = false,
    val rapidUnfamiliarMovement: Boolean = false,
    val usageDeviation: Boolean = false,
    val suddenAirplaneOrPowerEvent: Boolean = false,
)

enum class TheftResponseStage {
    NONE,
    SILENT_LOG,
    DENSER_SAMPLING,
    ALERT_BACKUP,
}

data class DangerSignals(
    val runningCadence: Boolean = false,
    val suddenImpactOrFall: Boolean = false,
    val stillnessAfterImpact: Boolean = false,
    val unusualPlaceOrTime: Boolean = false,
    val abnormalMotion: Boolean = false,
    val familiarExerciseContext: Boolean = false,
    val pocketedScreenOffMoving: Boolean = false,
)

data class EmergencyPacket(
    val triggerReason: String,
    val batteryPct: Int,
    val lastPlaceLabel: String,
    val timeEpochMs: Long,
    val locationIncluded: Boolean,
    val isTestPacket: Boolean,
)

data class QueuedEmergencyAlert(
    val id: String,
    val maskedTarget: String,
    val packet: EmergencyPacket,
    val sent: Boolean = false,
)

/**
 * L3.8 Emergency Safety Engine.
 * - Backup contact masked in UI/logs; real contact armed ONLY after passing test + owner confirmation.
 * - Theft/danger detection BOTH default OFF until gates pass.
 * - Danger detection is strictly locked behind the jogging-test gate ("Off: jogging test not passed").
 * - Single signal never triggers outside contact.
 * - Threshold lowering forces jogging re-test.
 */
class EmergencySafetyEngine(
    private val auditLog: AuditLog? = null,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
) {
    private var realContact: BackupContact? = null
    private var testContact: BackupContact? = null
    private var testPassed: Boolean = false
    private var personInformedConfirmed: Boolean = false

    var theftDetectionArmed: Boolean = false
        private set
    var dangerDetectionArmed: Boolean = false
        private set
    var joggingTestPassed: Boolean = false
        private set
    var theftThreshold: Int = DEFAULT_THEFT_THRESHOLD
        private set
    var dangerThreshold: Int = DEFAULT_DANGER_THRESHOLD
        private set
    var silentTheftMode: Boolean = true
        private set

    var baseAskWaitSeconds: Int = DEFAULT_ASK_WAIT_SEC
    var pocketAskWaitSeconds: Int = DEFAULT_POCKET_WAIT_SEC

    private var currentTheftScore: Int = 0
    private var askingActive: Boolean = false
    private val offlineQueue = mutableListOf<QueuedEmergencyAlert>()

    fun configureTestContact(contact: BackupContact) {
        testContact = contact.copy(isTestNumber = true)
    }

    fun configureRealContact(contact: BackupContact) {
        realContact = contact.copy(isTestNumber = false)
        personInformedConfirmed = false
        testPassed = false
    }

    fun markTestSendResult(succeeded: Boolean) {
        testPassed = succeeded
        audit("EMERGENCY_TEST_SEND", if (succeeded) "PASSED" else "FAILED")
    }

    fun confirmPersonInformed(confirmed: Boolean) {
        personInformedConfirmed = confirmed
    }

    fun isRealContactArmed(): Boolean =
        realContact != null && testPassed && personInformedConfirmed

    fun restoreContact(contact: BackupContact?, testPassed: Boolean, personInformed: Boolean, armed: Boolean) {
        realContact = contact?.copy(isTestNumber = false)
        this.testPassed = testPassed && realContact != null
        personInformedConfirmed = personInformed && realContact != null
        theftDetectionArmed = armed && isRealContactArmed()
    }

    fun backupContactOrNull(): BackupContact? = realContact
    fun testPassedFlag(): Boolean = testPassed
    fun personInformedFlag(): Boolean = personInformedConfirmed

    fun clearAll() {
        realContact = null
        testContact = null
        testPassed = false
        personInformedConfirmed = false
        theftDetectionArmed = false
        dangerDetectionArmed = false
        offlineQueue.clear()
        askingActive = false
    }

    fun maskedBackupDisplay(): String =
        realContact?.maskedNumber() ?: "Not configured"

    fun dangerGateStatus(): Pair<Boolean, String?> =
        if (joggingTestPassed) true to null else false to JOGGING_TEST_REQUIRED_MSG

    fun recordJoggingTestResult(
        exerciseSessionsPassed: Int,
        zeroOutsideCallsInExercise: Boolean,
        simulationTestContactOk: Boolean,
    ): Boolean {
        val ok = exerciseSessionsPassed >= 10 && zeroOutsideCallsInExercise && simulationTestContactOk
        joggingTestPassed = ok
        if (!ok) dangerDetectionArmed = false
        audit("JOGGING_TEST", if (ok) "PASSED" else "FAILED")
        return ok
    }

    fun setDangerDetectionArmed(armed: Boolean): Boolean {
        if (armed && !joggingTestPassed) {
            dangerDetectionArmed = false
            audit("DANGER_ARM_REFUSED", "JOGGING_TEST_MISSING")
            return false
        }
        dangerDetectionArmed = armed
        return true
    }

    fun setTheftDetectionArmed(armed: Boolean) {
        theftDetectionArmed = armed
    }

    /** Lowering threshold (more sensitive) forces jogging re-test and disarms danger detection. */
    fun updateDangerThreshold(newThreshold: Int) {
        val clamped = newThreshold.coerceIn(30, 100)
        if (clamped < dangerThreshold) {
            joggingTestPassed = false
            dangerDetectionArmed = false
            audit("DANGER_THRESHOLD_LOWERED", "RETEST_REQUIRED")
        }
        dangerThreshold = clamped
    }

    // --- Theft scoring (multi-signal only) ---

    fun evaluateTheft(signals: TheftSignals): Pair<Int, TheftResponseStage> {
        var score = 0
        var activeSignals = 0
        if (signals.failedUnlocks >= 3) {
            score += 35; activeSignals++
        }
        if (signals.simChangedOrRemoved) {
            score += 40; activeSignals++
        }
        if (signals.rapidUnfamiliarMovement) {
            score += 25; activeSignals++
        }
        if (signals.usageDeviation) {
            score += 15; activeSignals++
        }
        if (signals.suddenAirplaneOrPowerEvent) {
            score += 20; activeSignals++
        }
        currentTheftScore = score
        val stage = when {
            activeSignals == 0 -> TheftResponseStage.NONE
            activeSignals == 1 -> TheftResponseStage.SILENT_LOG // Single signal never contacts outside
            score >= theftThreshold && theftDetectionArmed -> TheftResponseStage.ALERT_BACKUP
            score >= 45 -> TheftResponseStage.DENSER_SAMPLING
            else -> TheftResponseStage.SILENT_LOG
        }
        if (stage != TheftResponseStage.NONE) {
            audit("THEFT_STAGE_${stage.name}", "score=$score")
        }
        return score to stage
    }

    fun onOwnerUnlocked() {
        currentTheftScore = 0
        askingActive = false
        audit("OWNER_UNLOCK_CLEAR", "OK")
    }

    fun shouldSpeakInTheftMode(): Boolean = !silentTheftMode

    // --- Danger scoring (multi-signal only, familiar exercise lowers score) ---

    fun evaluateDanger(signals: DangerSignals): Pair<Int, Boolean> {
        var score = 0
        var activeCount = 0
        if (signals.runningCadence) { score += 15; activeCount++ }
        if (signals.suddenImpactOrFall) { score += 40; activeCount++ }
        if (signals.stillnessAfterImpact) { score += 35; activeCount++ }
        if (signals.unusualPlaceOrTime) { score += 20; activeCount++ }
        if (signals.abnormalMotion) { score += 20; activeCount++ }
        if (signals.familiarExerciseContext) { score = (score - 45).coerceAtLeast(0) }

        val shouldAsk = dangerDetectionArmed && activeCount >= 2 && score >= dangerThreshold
        if (shouldAsk) askingActive = true
        return score to shouldAsk
    }

    fun askWaitSeconds(signals: DangerSignals): Int =
        if (signals.pocketedScreenOffMoving) pocketAskWaitSeconds else baseAskWaitSeconds

    fun cancelAskByOwner(method: String) {
        askingActive = false
        audit("DANGER_CANCELLED", method)
    }

    fun isAskingActive(): Boolean = askingActive

    /** Builds and sends/queues an emergency packet. Never fakes delivery when offline. */
    fun triggerEmergency(
        triggerReason: String,
        batteryPct: Int,
        lastPlaceLabel: String,
        isOnline: Boolean,
        isTestMode: Boolean,
        sender: (String, EmergencyPacket) -> Boolean,
    ): QueuedEmergencyAlert? {
        val target = if (isTestMode) {
            testContact ?: return null
        } else {
            if (!isRealContactArmed()) return null
            realContact ?: return null
        }
        val packet = EmergencyPacket(
            triggerReason = triggerReason,
            batteryPct = batteryPct.coerceIn(0, 100),
            lastPlaceLabel = lastPlaceLabel,
            timeEpochMs = wallClockMs(),
            locationIncluded = lastPlaceLabel.isNotBlank(),
            isTestPacket = isTestMode,
        )
        val delivered = isOnline && sender(target.dialNumber(), packet)
        val alert = QueuedEmergencyAlert(
            id = "emg-${wallClockMs()}",
            maskedTarget = target.maskedNumber(),
            packet = packet,
            sent = delivered,
        )
        if (!delivered) {
            offlineQueue += alert
            audit("EMERGENCY_QUEUED_OFFLINE", target.maskedNumber())
        } else {
            audit(if (isTestMode) "EMERGENCY_TEST_SENT" else "EMERGENCY_SENT", target.maskedNumber())
        }
        return alert
    }

    fun flushOfflineQueue(isOnline: Boolean, sender: (String, EmergencyPacket) -> Boolean): Int {
        if (!isOnline || offlineQueue.isEmpty()) return 0
        var sentCount = 0
        val remaining = mutableListOf<QueuedEmergencyAlert>()
        for (item in offlineQueue) {
            val number = if (item.packet.isTestPacket) testContact?.dialNumber() else realContact?.dialNumber()
            if (number != null && sender(number, item.packet)) {
                sentCount++
                audit("EMERGENCY_QUEUE_FLUSHED", item.maskedTarget)
            } else {
                remaining += item
            }
        }
        offlineQueue.clear()
        offlineQueue += remaining
        return sentCount
    }

    fun pendingOfflineCount(): Int = offlineQueue.size

    fun batterySensingTier(batteryPct: Int): String = when {
        batteryPct <= 15 -> "LOW_BATTERY_LIGHT (owner trigger active)"
        batteryPct <= 35 -> "CONSERVATIVE"
        else -> "NORMAL_EVENT_DRIVEN"
    }

    private fun audit(code: String, outcome: String) {
        auditLog?.record(
            AuditEntry(
                id = "emg-${wallClockMs()}-$code",
                timeEpochMs = wallClockMs(),
                kind = AuditKind.EMERGENCY_EVENT,
                source = "emergency",
                summaryCode = code,
                outcome = outcome,
            ),
        )
    }

    companion object {
        const val JOGGING_TEST_REQUIRED_MSG = "Off: jogging test not passed"
        const val DEFAULT_THEFT_THRESHOLD = 70
        const val DEFAULT_DANGER_THRESHOLD = 70
        const val DEFAULT_ASK_WAIT_SEC = 45
        const val DEFAULT_POCKET_WAIT_SEC = 90
        const val LIMITS_NOTE = "If the phone is powered off or SIM removed, no alert can be sent."
    }
}
