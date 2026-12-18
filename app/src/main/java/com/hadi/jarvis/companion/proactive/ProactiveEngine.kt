package com.hadi.jarvis.companion.proactive

import com.hadi.jarvis.companion.core.AuditEntry
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.AuditLog

data class RoutineObservation(
    val patternKey: String,
    val label: String,
    val dayIndex: Int,
)

enum class ProposalStatus {
    PROPOSED,
    ACCEPTED,
    DECLINED,
    DISABLED,
}

data class LearnedRoutineProposal(
    val id: String,
    val patternKey: String,
    val reasonBn: String,
    val occurrences: Int,
    val status: ProposalStatus,
)

data class TravelTripSample(
    val routeKey: String,
    val durationMinutes: Int,
)

data class TravelAlertRule(
    val id: String,
    val routeKey: String,
    val destinationLabel: String,
    val arrivalEpochMs: Long,
    val prepMinutes: Int,
    val defaultTravelMinutes: Int,
)

data class ComputedTravelAlert(
    val ruleId: String,
    val leaveByEpochMs: Long,
    val usedTravelMinutes: Int,
    val captionBn: String,
    val usedHistoricalAverage: Boolean,
    val claimsLiveTraffic: Boolean = false,
)

/**
 * L3.6 Learned-routine proposals (>= 7 days data, <= 1/week, decline suppresses permanently)
 * and Travel-aware alerts (historical average phrased as "usually", never claiming live traffic offline).
 */
class ProactiveEngine(
    private val auditLog: AuditLog? = null,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val observations = mutableListOf<RoutineObservation>()
    private val proposals = linkedMapOf<String, LearnedRoutineProposal>()
    private val suppressedPatterns = mutableSetOf<String>()
    private var lastProposalEpochMs: Long = 0L

    private val tripHistory = mutableListOf<TravelTripSample>()
    private val learnedMargins = mutableMapOf<String, Int>()
    private val travelRules = linkedMapOf<String, TravelAlertRule>()

    fun recordObservation(patternKey: String, label: String, dayIndex: Int) {
        observations += RoutineObservation(patternKey, label, dayIndex)
    }

    fun dataSpanDays(): Int {
        if (observations.isEmpty()) return 0
        val min = observations.minOf { it.dayIndex }
        val max = observations.maxOf { it.dayIndex }
        return (max - min) + 1
    }

    /** Generates at most one proposal per 7 days, only after >= 7 days of real data. */
    fun maybeGenerateProposal(minOccurrences: Int = 3): LearnedRoutineProposal? {
        if (dataSpanDays() < MIN_DATA_DAYS) return null
        val now = wallClockMs()
        if (lastProposalEpochMs > 0L && (now - lastProposalEpochMs) < ONE_WEEK_MS) return null
        val candidate = observations
            .filter { it.patternKey !in suppressedPatterns }
            .groupBy { it.patternKey }
            .entries
            .map { (k, list) -> k to list }
            .filter { (_, list) -> list.size >= minOccurrences }
            .maxByOrNull { (_, list) -> list.size }
            ?: return null

        val (key, items) = candidate
        val label = items.first().label
        val proposal = LearnedRoutineProposal(
            id = "rp-$now-$key",
            patternKey = key,
            reasonBn = "${items.size} দিন ধরে \"$label\" দেখা গেছে। রুটিন বানাবো?",
            occurrences = items.size,
            status = ProposalStatus.PROPOSED,
        )
        proposals[proposal.id] = proposal
        lastProposalEpochMs = now
        audit("ROUTINE_PROPOSED", key, "PROPOSED")
        return proposal
    }

    fun respondToProposal(id: String, accept: Boolean): LearnedRoutineProposal? {
        val current = proposals[id] ?: return null
        val updated = if (accept) {
            current.copy(status = ProposalStatus.ACCEPTED)
        } else {
            suppressedPatterns += current.patternKey
            current.copy(status = ProposalStatus.DECLINED)
        }
        proposals[id] = updated
        audit(if (accept) "ROUTINE_ACCEPTED" else "ROUTINE_DECLINED", current.patternKey, updated.status.name)
        return updated
    }

    fun proposals(): List<LearnedRoutineProposal> = proposals.values.toList()

    fun isSuppressed(patternKey: String): Boolean = patternKey in suppressedPatterns

    // --- Travel alerts ---

    fun recordTrip(routeKey: String, durationMinutes: Int) {
        if (durationMinutes > 0) tripHistory += TravelTripSample(routeKey, durationMinutes)
    }

    fun setTravelRule(rule: TravelAlertRule) {
        travelRules[rule.id] = rule
    }

    fun dismissAlertAndTeachMargin(routeKey: String, extraMinutes: Int = 5) {
        learnedMargins[routeKey] = (learnedMargins[routeKey] ?: 0) + extraMinutes.coerceIn(1, 30)
    }

    fun computeTravelAlert(
        ruleId: String,
        inPrayerOrFocus: Boolean = false,
        inQuietHours: Boolean = false,
    ): ComputedTravelAlert? {
        if (inPrayerOrFocus || inQuietHours) return null
        val rule = travelRules[ruleId] ?: return null
        val history = tripHistory.filter { it.routeKey == rule.routeKey }
        val useHistory = history.size >= 2
        val baseTravel = if (useHistory) {
            history.map { it.durationMinutes }.average().toInt()
        } else {
            rule.defaultTravelMinutes
        }
        val margin = learnedMargins[rule.routeKey] ?: 0
        val totalMinutes = baseTravel + rule.prepMinutes + margin
        val leaveBy = rule.arrivalEpochMs - (totalMinutes * 60_000L)
        val caption = if (useHistory) {
            "${rule.destinationLabel}-এ যেতে সাধারণত $baseTravel মিনিট লাগে; প্রস্তুতিসহ $totalMinutes মিনিট আগে রওনা হোন।"
        } else {
            "${rule.destinationLabel}-এর জন্য আনুমানিক $totalMinutes মিনিট আগে রওনা হোন।"
        }
        return ComputedTravelAlert(
            ruleId = rule.id,
            leaveByEpochMs = leaveBy,
            usedTravelMinutes = baseTravel,
            captionBn = caption,
            usedHistoricalAverage = useHistory,
            claimsLiveTraffic = false,
        )
    }

    private fun audit(code: String, key: String, outcome: String) {
        auditLog?.record(
            AuditEntry(
                id = "pro-${wallClockMs()}-$code",
                timeEpochMs = wallClockMs(),
                kind = AuditKind.TOOL_ACTION,
                source = key.take(32),
                summaryCode = code,
                outcome = outcome,
            ),
        )
    }

    companion object {
        const val MIN_DATA_DAYS = 7
        const val ONE_WEEK_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
