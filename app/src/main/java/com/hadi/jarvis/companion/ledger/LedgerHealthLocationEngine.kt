package com.hadi.jarvis.companion.ledger

import com.hadi.jarvis.companion.core.AuditEntry
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.AuditLog
import com.hadi.jarvis.companion.core.SensitivityScreen

enum class LedgerCategory {
    TASK,
    PROMISE,
    EXPENSE,
    STUDY,
    MEETING,
    DIARY,
    PRAYER,
    HEALTH,
    PLACE,
}

data class LedgerItem(
    val id: String,
    val category: LedgerCategory,
    val summary: String,
    val amountBdt: Double? = null,
    val personName: String? = null,
    val dueEpochMs: Long? = null,
    val createdEpochMs: Long,
    val confirmed: Boolean = true,
)

data class ParsedLedgerDraft(
    val category: LedgerCategory,
    val summary: String,
    val amountBdt: Double?,
    val personName: String?,
    val requiresReadBack: Boolean,
    val readBackBn: String,
)

enum class MotionKind {
    STILL,
    WALKING,
    RUNNING,
    VEHICLE,
    RICKSHAW_PROBABLE,
}

data class HealthSample(
    val timestampEpochMs: Long,
    val stepsDelta: Int,
    val cadenceSpm: Float,
    val speedMps: Float,
)

data class HealthClassification(
    val kind: MotionKind,
    val labelBn: String,
    val isProbable: Boolean,
)

data class HealthDailySummary(
    val dayKey: String,
    val steps: Int,
    val estimatedDistanceMeters: Double,
    val walkingMinutes: Int,
    val runningMinutes: Int,
    val vehicleMinutes: Int,
    val estimatedSleepHours: Double,
    val disclaimer: String = "Distance and sleep are estimates, not medical claims.",
)

data class PrivatePlace(
    val id: String,
    val label: String,
    val lat: Double,
    val lon: Double,
    val radiusMeters: Double,
)

data class PlaceVisit(
    val id: String,
    val dayKey: String,
    val placeLabel: String,
    val arrivedEpochMs: Long,
    val departedEpochMs: Long,
    val travelDurationMin: Int,
    val modeLabel: String,
)

data class PlaceSummaryPayload(
    val dayKey: String,
    val visitCount: Int,
    val placeLabels: List<String>,
    val totalTravelMinutes: Int,
)

/**
 * L3.5 Life Ledger, Offline Health Engine, and Location Privacy Engine.
 * - Never invents totals (computed directly from stored rows).
 * - Promise keeper holds detected promises until owner confirms.
 * - Redacts OTP/PIN/passwords before storage.
 * - Location switch defaults OFF, skips private places completely, keeps raw coords local-only,
 *   and gates delete-all behind RED confirmedTap.
 */
class LedgerHealthLocationEngine(
    private val auditLog: AuditLog? = null,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    private var strideLengthMeters: Double = DEFAULT_STRIDE_METERS,
) {
    private val entries = linkedMapOf<String, LedgerItem>()
    private val pendingPromises = linkedMapOf<String, LedgerItem>()
    private val privatePlaces = linkedMapOf<String, PrivatePlace>()
    private val rawVisits = mutableListOf<RawVisit>()
    private var locationEnabled: Boolean = false
    private var locationPaused: Boolean = false
    private var rickshawMaxSpeedMps: Float = 5.5f

    private data class RawVisit(
        val visit: PlaceVisit,
        val lat: Double,
        val lon: Double,
    )

    // --- Ledger parsing & CRUD ---

    fun parseVoiceEntry(utterance: String): ParsedLedgerDraft {
        val clean = SensitivityScreen.redactSecrets(utterance.trim())
        val lower = clean.lowercase()
        val amount = parseAmountBdt(lower)
        val person = parsePerson(clean)
        val isExpense = amount != null || EXPENSE_HINTS.any { lower.contains(it) }
        val isPromise = PROMISE_HINTS.any { lower.contains(it) }
        val isStudy = STUDY_HINTS.any { lower.contains(it) }
        val category = when {
            isExpense -> LedgerCategory.EXPENSE
            isPromise -> LedgerCategory.PROMISE
            isStudy -> LedgerCategory.STUDY
            else -> LedgerCategory.TASK
        }
        val requiresReadBack = amount != null || person != null || isPromise
        val readBackBn = when {
            isExpense && amount != null -> "খরচ হিসেবে ${formatNum(amount)} টাকা লিখে রাখবো?"
            isPromise && person != null -> "$person কে দেওয়া কথা মনে রাখবো?"
            else -> "এটি লেজারে যোগ করবো?"
        }
        return ParsedLedgerDraft(
            category = category,
            summary = clean,
            amountBdt = amount,
            personName = person,
            requiresReadBack = requiresReadBack,
            readBackBn = readBackBn,
        )
    }

    fun addEntry(item: LedgerItem): LedgerItem {
        val safe = item.copy(
            summary = SensitivityScreen.redactSecrets(item.summary),
            personName = item.personName?.let { SensitivityScreen.redactSecrets(it) },
        )
        if (safe.category == LedgerCategory.PROMISE && !safe.confirmed) {
            pendingPromises[safe.id] = safe
            audit(AuditKind.TOOL_ACTION, "PROMISE_PENDING_CONFIRM", "HELD")
            return safe
        }
        entries[safe.id] = safe
        audit(AuditKind.TOOL_ACTION, "LEDGER_ADD_${safe.category.name}", "OK")
        return safe
    }

    /** Restore persisted rows into the engine so totals survive process death. */
    fun restoreEntries(items: List<LedgerItem>) {
        items.forEach { item ->
            if (item.category == LedgerCategory.PROMISE && !item.confirmed) {
                pendingPromises[item.id] = item
            } else {
                entries[item.id] = item
            }
        }
    }

    fun allEntries(): List<LedgerItem> = entries.values.toList() + pendingPromises.values.toList()

    fun confirmPromise(id: String, accepted: Boolean): Boolean {
        val item = pendingPromises.remove(id) ?: return false
        if (!accepted) {
            audit(AuditKind.TOOL_ACTION, "PROMISE_DISCARDED", "OK")
            return false
        }
        entries[item.id] = item.copy(confirmed = true)
        audit(AuditKind.TOOL_ACTION, "PROMISE_CONFIRMED", "OK")
        return true
    }

    fun correctEntry(id: String, newSummary: String, newAmountBdt: Double? = null): Boolean {
        val existing = entries[id] ?: return false
        entries[id] = existing.copy(
            summary = SensitivityScreen.redactSecrets(newSummary),
            amountBdt = newAmountBdt ?: existing.amountBdt,
        )
        audit(AuditKind.TOOL_ACTION, "LEDGER_CORRECT", "OK")
        return true
    }

    fun deleteEntry(id: String, confirmedVoiceOrTap: Boolean): Boolean {
        if (!confirmedVoiceOrTap) return false
        val removed = entries.remove(id) != null
        if (removed) audit(AuditKind.VAULT_DELETE, "LEDGER_DELETE_ONE", "OK")
        return removed
    }

    fun deleteAllLedger(confirmedTap: Boolean): Int {
        if (!confirmedTap) return 0
        val count = entries.size + pendingPromises.size
        entries.clear()
        pendingPromises.clear()
        audit(AuditKind.VAULT_DELETE, "LEDGER_DELETE_ALL", "OK")
        return count
    }

    fun search(query: String): List<LedgerItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return entries.values.toList()
        return entries.values.filter {
            it.summary.lowercase().contains(q) || (it.personName?.lowercase()?.contains(q) == true)
        }
    }

    fun pendingPromiseList(): List<LedgerItem> = pendingPromises.values.toList()

    fun confirmedPromises(): List<LedgerItem> =
        entries.values.filter { it.category == LedgerCategory.PROMISE && it.confirmed }

    /** Deterministic verified expense total computed strictly from stored rows. */
    fun totalExpensesBdt(): Double =
        entries.values
            .filter { it.category == LedgerCategory.EXPENSE }
            .sumOf { it.amountBdt ?: 0.0 }

    fun expenseSummaryBn(): String {
        val count = entries.values.count { it.category == LedgerCategory.EXPENSE }
        val total = totalExpensesBdt()
        return "মোট $count টি খরচের হিসাব আছে, সর্বমোট ${formatNum(total)} টাকা।"
    }

    // --- Health Engine (offline) ---

    fun setStrideLengthMeters(meters: Double) {
        strideLengthMeters = meters.coerceIn(0.45, 1.15)
    }

    fun recordRickshawCorrection(observedSpeedMps: Float) {
        rickshawMaxSpeedMps = ((rickshawMaxSpeedMps + observedSpeedMps) / 2f).coerceIn(3.5f, 8.0f)
    }

    fun classifyMotion(sample: HealthSample): HealthClassification {
        return when {
            sample.stepsDelta == 0 && sample.speedMps < 0.4f ->
                HealthClassification(MotionKind.STILL, "স্থির", isProbable = false)
            sample.stepsDelta <= 2 && sample.speedMps in 1.2f..rickshawMaxSpeedMps ->
                HealthClassification(MotionKind.RICKSHAW_PROBABLE, "সম্ভবত রিকশা বা ধীর যানবাহন", isProbable = true)
            sample.stepsDelta <= 2 && sample.speedMps > rickshawMaxSpeedMps ->
                HealthClassification(MotionKind.VEHICLE, "যানবাহন", isProbable = false)
            sample.cadenceSpm >= 135f ->
                HealthClassification(MotionKind.RUNNING, "দৌড়ানো", isProbable = false)
            else ->
                HealthClassification(MotionKind.WALKING, "হাঁটা", isProbable = false)
        }
    }

    fun estimateDistanceMeters(steps: Int): Double = (steps.coerceAtLeast(0)) * strideLengthMeters

    fun buildDailyHealthSummary(
        dayKey: String,
        samples: List<HealthSample>,
        inactiveSleepHours: Double,
    ): HealthDailySummary {
        var totalSteps = 0
        var walkMin = 0
        var runMin = 0
        var vehMin = 0
        for (s in samples) {
            totalSteps += s.stepsDelta.coerceAtLeast(0)
            when (classifyMotion(s).kind) {
                MotionKind.WALKING -> walkMin++
                MotionKind.RUNNING -> runMin++
                MotionKind.VEHICLE, MotionKind.RICKSHAW_PROBABLE -> vehMin++
                MotionKind.STILL -> {}
            }
        }
        return HealthDailySummary(
            dayKey = dayKey,
            steps = totalSteps,
            estimatedDistanceMeters = estimateDistanceMeters(totalSteps),
            walkingMinutes = walkMin,
            runningMinutes = runMin,
            vehicleMinutes = vehMin,
            estimatedSleepHours = inactiveSleepHours.coerceIn(0.0, 20.0),
        )
    }

    // --- Location Privacy (default OFF) ---

    fun isLocationEnabled(): Boolean = locationEnabled && !locationPaused

    fun setLocationEnabled(enabled: Boolean) {
        locationEnabled = enabled
        if (!enabled) locationPaused = false
        audit(AuditKind.LAYER_CHANGE, if (enabled) "LOCATION_ON" else "LOCATION_OFF", "OK")
    }

    fun pauseLocation() {
        locationPaused = true
        audit(AuditKind.PRIVACY_PAUSE, "LOCATION_PAUSED", "OK")
    }

    fun resumeLocation() {
        locationPaused = false
        audit(AuditKind.PRIVACY_PAUSE, "LOCATION_RESUMED", "OK")
    }

    fun addPrivatePlace(place: PrivatePlace) {
        privatePlaces[place.id] = place
    }

    fun isInsidePrivatePlace(lat: Double, lon: Double): Boolean {
        return privatePlaces.values.any { haversineMeters(lat, lon, it.lat, it.lon) <= it.radiusMeters }
    }

    /** Returns false if location is off/paused or inside any private place (zero sample stored). */
    fun recordVisitSample(
        id: String,
        dayKey: String,
        placeLabel: String,
        lat: Double,
        lon: Double,
        arrivedEpochMs: Long,
        departedEpochMs: Long,
        travelDurationMin: Int,
        modeLabel: String,
    ): Boolean {
        if (!isLocationEnabled()) return false
        if (isInsidePrivatePlace(lat, lon)) return false
        rawVisits += RawVisit(
            visit = PlaceVisit(id, dayKey, placeLabel, arrivedEpochMs, departedEpochMs, travelDurationMin, modeLabel),
            lat = lat,
            lon = lon,
        )
        return true
    }

    /** Aggregate summary payload strictly free of raw coordinates. */
    fun placeSummary(dayKey: String): PlaceSummaryPayload {
        val list = rawVisits.filter { it.visit.dayKey == dayKey }.map { it.visit }
        return PlaceSummaryPayload(
            dayKey = dayKey,
            visitCount = list.size,
            placeLabels = list.map { it.placeLabel }.distinct(),
            totalTravelMinutes = list.sumOf { it.travelDurationMin },
        )
    }

    fun deleteLocationDay(dayKey: String, confirmedVoiceOrTap: Boolean): Int {
        if (!confirmedVoiceOrTap) return 0
        val before = rawVisits.size
        rawVisits.removeAll { it.visit.dayKey == dayKey }
        val removed = before - rawVisits.size
        audit(AuditKind.VAULT_DELETE, "LOCATION_DELETE_DAY", "OK:$removed")
        return removed
    }

    fun deleteAllLocation(confirmedTap: Boolean): Int {
        if (!confirmedTap) return 0
        val removed = rawVisits.size
        rawVisits.clear()
        audit(AuditKind.VAULT_DELETE, "LOCATION_DELETE_ALL", "OK:$removed")
        return removed
    }

    fun storedVisitCount(): Int = rawVisits.size

    private fun parseAmountBdt(lower: String): Double? {
        val digitMatch = Regex("""(\d+(?:\.\d+)?)\s*(?:taka|tk|bdt|টাকা)""").find(lower)
        if (digitMatch != null) return digitMatch.groupValues[1].toDoubleOrNull()
        WORD_AMOUNTS.forEach { (word, value) ->
            if (lower.contains(word) && (lower.contains("taka") || lower.contains("tk") || lower.contains("টাকা"))) {
                return value
            }
        }
        return null
    }

    private fun parsePerson(text: String): String? {
        val m = Regex("""(?:kal|today|aj|কে|ke)\s+([A-Z][a-zA-Z]{2,20})""").find(text)
            ?: Regex("""([A-Z][a-zA-Z]{2,20})\s+(?:ke|কে)""").find(text)
        return m?.groupValues?.get(1)
    }

    private fun formatNum(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else "%.2f".format(v)

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        return 2 * r * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
    }

    private fun audit(kind: AuditKind, code: String, outcome: String) {
        auditLog?.record(
            AuditEntry(
                id = "led-${wallClockMs()}-$code",
                timeEpochMs = wallClockMs(),
                kind = kind,
                source = "ledger",
                summaryCode = code,
                outcome = outcome,
            ),
        )
    }

    companion object {
        const val DEFAULT_STRIDE_METERS = 0.72
        private val EXPENSE_HINTS = listOf("taka", "tk", "bdt", "spent", "gelo", "khoroch", "টাকা", "খরচ")
        private val PROMISE_HINTS = listOf("pathate hobe", "debo", "promise", "kotha", "কথা দিয়েছি", "পাঠাবো")
        private val STUDY_HINTS = listOf("study", "porashona", "pora", "পড়া", "ক্লাস")
        private val WORD_AMOUNTS = mapOf(
            "ponchash" to 50.0,
            "eksho" to 100.0,
            "duisho" to 200.0,
            "tinsho" to 300.0,
            "pachsho" to 500.0,
            "hajar" to 1000.0,
        )
    }
}
