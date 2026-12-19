package com.hadi.jarvis.companion.prayer

import com.hadi.jarvis.companion.core.FenceLevel
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

enum class PrayerName(val labelBn: String) {
    FAJR("ফজর"),
    SUNRISE("সূর্যোদয়"),
    DHUHR("যোহর"),
    ASR("আসর"),
    MAGHRIB("মাগরিব"),
    ISHA("এশা"),
}

enum class CalculationMethod(
    val displayName: String,
    val fajrAngle: Double,
    val ishaAngle: Double?,
    val ishaMinutesAfterMaghrib: Int? = null,
) {
    KARACHI("University of Islamic Sciences, Karachi", 18.0, 18.0),
    MWL("Muslim World League", 18.0, 17.0),
    ISNA("Islamic Society of North America", 15.0, 15.0),
    EGYPTIAN("Egyptian General Authority", 19.5, 17.5),
    UMM_AL_QURA("Umm al-Qura University, Makkah", 18.5, null, ishaMinutesAfterMaghrib = 90),
}

enum class AsrJuristic(val shadowFactor: Int) {
    STANDARD(1),
    HANAFI(2), // Default for Bangladesh / South Asia
}

enum class HighLatitudeRule {
    NONE,
    MIDDLE_OF_NIGHT,
    SEVENTH_OF_NIGHT,
    ANGLE_BASED,
}

data class PrayerConfig(
    val method: CalculationMethod = CalculationMethod.KARACHI,
    val asrJuristic: AsrJuristic = AsrJuristic.HANAFI,
    val highLatitudeRule: HighLatitudeRule = HighLatitudeRule.ANGLE_BASED,
    val minuteOffsets: Map<PrayerName, Int> = emptyMap(),
)

data class DailyPrayerTimes(
    val date: LocalDate,
    val hijriDate: HijriDate,
    val times: Map<PrayerName, LocalTime>,
)

data class HijriDate(
    val year: Int,
    val month: Int,
    val day: Int,
    val monthName: String,
)

/**
 * Pure offline astronomical prayer time & approximate Hijri calculator.
 * Zero network calls, defaults to Karachi + Hanafi Asr.
 */
object PrayerTimeCalculator {

    private val HIJRI_MONTHS = listOf(
        "Muharram", "Safar", "Rabi' al-Awwal", "Rabi' al-Thani",
        "Jumada al-Ula", "Jumada al-Thani", "Rajab", "Sha'ban",
        "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah",
    )

    fun calculateDay(
        date: LocalDate,
        latitude: Double,
        longitude: Double,
        timezoneOffsetHours: Double,
        config: PrayerConfig = PrayerConfig(),
    ): DailyPrayerTimes {
        val jd = julianDay(date.year, date.monthValue, date.dayOfMonth) - longitude / (15.0 * 24.0)
        val fajrH = sunAngleTime(jd, config.method.fajrAngle, 5.0 / 24.0, latitude, ccw = true)
        val sunriseH = sunAngleTime(jd, 0.833, 6.0 / 24.0, latitude, ccw = true)
        val dhuhrH = midDay(jd, 12.0 / 24.0)
        val asrH = asrTime(jd, config.asrJuristic.shadowFactor.toDouble(), 13.0 / 24.0, latitude)
        val sunsetH = sunAngleTime(jd, 0.833, 18.0 / 24.0, latitude, ccw = false)
        val ishaH = if (config.method.ishaMinutesAfterMaghrib != null) {
            sunsetH + config.method.ishaMinutesAfterMaghrib / 60.0
        } else {
            sunAngleTime(jd, config.method.ishaAngle ?: 18.0, 18.0 / 24.0, latitude, ccw = false)
        }

        val shift = timezoneOffsetHours - longitude / 15.0
        val nightDuration = fixHour((sunriseH + 24.0) - sunsetH)
        val adjFajr = adjustHighLat(fajrH, sunriseH, nightDuration, config.method.fajrAngle, config.highLatitudeRule, isFajr = true)
        val adjIsha = if (config.method.ishaAngle != null) {
            adjustHighLat(ishaH, sunsetH, nightDuration, config.method.ishaAngle, config.highLatitudeRule, isFajr = false)
        } else {
            ishaH
        }

        val rawHours = linkedMapOf(
            PrayerName.FAJR to (adjFajr + shift),
            PrayerName.SUNRISE to (sunriseH + shift),
            PrayerName.DHUHR to (dhuhrH + shift + 1.0 / 60.0), // 1 min ihtiyat safety
            PrayerName.ASR to (asrH + shift),
            PrayerName.MAGHRIB to (sunsetH + shift),
            PrayerName.ISHA to (adjIsha + shift),
        )

        val times = linkedMapOf<PrayerName, LocalTime>()
        for ((name, h) in rawHours) {
            val offsetMin = config.minuteOffsets[name] ?: 0
            times[name] = hoursToLocalTime(h, offsetMin)
        }

        return DailyPrayerTimes(
            date = date,
            hijriDate = approxHijri(date),
            times = times,
        )
    }

    fun nextPrayer(day: DailyPrayerTimes, now: LocalTime): Pair<PrayerName, LocalTime> {
        val ordered = listOf(PrayerName.FAJR, PrayerName.DHUHR, PrayerName.ASR, PrayerName.MAGHRIB, PrayerName.ISHA)
        for (p in ordered) {
            val t = day.times[p] ?: continue
            if (t.isAfter(now)) return p to t
        }
        return PrayerName.FAJR to (day.times[PrayerName.FAJR] ?: LocalTime.of(5, 0))
    }

    /** Kuwaiti tabular Hijri approximation (labeled approximate offline). */
    fun approxHijri(date: LocalDate): HijriDate {
        val jd = julianDay(date.year, date.monthValue, date.dayOfMonth).toLong()
        var l = jd - 1948440L + 10632L
        val n = (l - 1L) / 10631L
        l = l - 10631L * n + 354L
        val j = ((10985L - l) / 5316L) * ((50L * l) / 17719L) + (l / 5670L) * ((43L * l) / 15238L)
        l = l - ((30L - j) / 15L) * ((17719L * j) / 50L) - (j / 16L) * ((15238L * j) / 43L) + 29L
        val month = ((24L * l) / 709L).toInt().coerceIn(1, 12)
        val day = (l - (709L * month) / 24L).toInt().coerceIn(1, 30)
        val year = (30L * n + j - 30L).toInt()
        return HijriDate(year, month, day, HIJRI_MONTHS[month - 1])
    }

    private fun adjustHighLat(
        timeH: Double,
        anchorH: Double,
        nightH: Double,
        angle: Double,
        rule: HighLatitudeRule,
        isFajr: Boolean,
    ): Double {
        if (!timeH.isNaN() && rule == HighLatitudeRule.NONE) return timeH
        val portion = when (rule) {
            HighLatitudeRule.NONE -> return timeH
            HighLatitudeRule.MIDDLE_OF_NIGHT -> 0.5
            HighLatitudeRule.SEVENTH_OF_NIGHT -> 1.0 / 7.0
            HighLatitudeRule.ANGLE_BASED -> angle / 60.0
        }
        val maxDiff = portion * nightH
        return if (isFajr) {
            val diff = fixHour(anchorH - timeH)
            if (timeH.isNaN() || diff > maxDiff) anchorH - maxDiff else timeH
        } else {
            val diff = fixHour(timeH - anchorH)
            if (timeH.isNaN() || diff > maxDiff) anchorH + maxDiff else timeH
        }
    }

    private fun julianDay(year: Int, month: Int, day: Int): Double {
        var y = year
        var m = month
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
    }

    private fun sunPosition(jd: Double): Pair<Double, Double> {
        val d = jd - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * d)
        val q = fixAngle(280.459 + 0.98564736 * d)
        val l = fixAngle(q + 1.915 * sinDeg(g) + 0.020 * sinDeg(2 * g))
        val e = 23.439 - 0.00000036 * d
        val ra = atan2Deg(cosDeg(e) * sinDeg(l), cosDeg(l)) / 15.0
        val eqt = q / 15.0 - fixHour(ra)
        val decl = asinDeg(sinDeg(e) * sinDeg(l))
        return decl to eqt
    }

    private fun midDay(jd: Double, t: Double): Double {
        val eqt = sunPosition(jd + t).second
        return fixHour(12.0 - eqt)
    }

    private fun sunAngleTime(jd: Double, angle: Double, t: Double, lat: Double, ccw: Boolean): Double {
        val decl = sunPosition(jd + t).first
        val noon = midDay(jd, t)
        val cosVal = (-sinDeg(angle) - sinDeg(decl) * sinDeg(lat)) / (cosDeg(decl) * cosDeg(lat))
        if (cosVal < -1.0 || cosVal > 1.0) return Double.NaN
        val span = acosDeg(cosVal) / 15.0
        return noon + if (ccw) -span else span
    }

    private fun asrTime(jd: Double, factor: Double, t: Double, lat: Double): Double {
        val decl = sunPosition(jd + t).first
        val angle = -acotDeg(factor + tanDeg(abs(lat - decl)))
        return sunAngleTime(jd, angle, t, lat, ccw = false)
    }

    private fun hoursToLocalTime(rawHours: Double, offsetMinutes: Int): LocalTime {
        if (rawHours.isNaN()) return LocalTime.MIDNIGHT
        val totalMinutes = (fixHour(rawHours) * 60.0).roundToInt() + offsetMinutes
        val wrapped = ((totalMinutes % 1440) + 1440) % 1440
        return LocalTime.of(wrapped / 60, wrapped % 60)
    }

    private fun fixAngle(a: Double): Double = a - 360.0 * floor(a / 360.0)
    private fun fixHour(h: Double): Double = h - 24.0 * floor(h / 24.0)
    private fun dtr(d: Double) = d * PI / 180.0
    private fun rtd(r: Double) = r * 180.0 / PI
    private fun sinDeg(d: Double) = sin(dtr(d))
    private fun cosDeg(d: Double) = cos(dtr(d))
    private fun tanDeg(d: Double) = tan(dtr(d))
    private fun asinDeg(x: Double) = rtd(asin(x))
    private fun acosDeg(x: Double) = rtd(acos(x))
    private fun atan2Deg(y: Double, x: Double) = rtd(atan2(y, x))
    private fun acotDeg(x: Double) = rtd(atan(1.0 / x))
}

data class QazaRecord(
    val prayer: PrayerName,
    val count: Int,
)

data class RoutineRule(
    val id: String,
    val name: String,
    val triggerLabel: String,
    val steps: List<Pair<String, FenceLevel>>,
    val enabled: Boolean = true,
)

data class FocusLockState(
    val active: Boolean = false,
    val label: String = "",
    val startedEpochMs: Long = 0L,
    val expiresEpochMs: Long = 0L,
    val previousDndFilter: Int? = null,
)

/**
 * Prayer reminders, qaza counter, focus-lock with auto-release + emergency release +
 * hard-protection for Settings/uninstall, and safe-only routines (rejects RED steps).
 */
class PrayerRoutineManager(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val qazaCounts = linkedMapOf<PrayerName, Int>().apply {
        PrayerName.entries.filter { it != PrayerName.SUNRISE }.forEach { put(it, 0) }
    }
    private val reminders = linkedMapOf<PrayerName, Int>() // minutes before prayer
    private val routines = linkedMapOf<String, RoutineRule>()
    private var focusState = FocusLockState()

    val protectedPackages: Set<String> = setOf(
        "com.android.settings",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.huawei.systemmanager",
        "com.android.dialer",
        "com.android.emergency",
    )

    fun setReminder(prayer: PrayerName, minutesBefore: Int) {
        reminders[prayer] = minutesBefore.coerceIn(0, 60)
    }

    fun getReminders(): Map<PrayerName, Int> = reminders.toMap()

    fun logQaza(prayer: PrayerName, delta: Int = 1): Int {
        if (prayer == PrayerName.SUNRISE) return 0
        val next = ((qazaCounts[prayer] ?: 0) + delta).coerceAtLeast(0)
        qazaCounts[prayer] = next
        return next
    }

    fun qazaSnapshot(): Map<PrayerName, Int> = qazaCounts.toMap()

    fun restoreQaza(counts: Map<PrayerName, Int>) {
        counts.forEach { (prayer, count) ->
            if (prayer != PrayerName.SUNRISE) qazaCounts[prayer] = count.coerceAtLeast(0)
        }
    }

    fun restoreFocus(state: FocusLockState) {
        focusState = if (state.active && clockMs() < state.expiresEpochMs) state else FocusLockState()
    }

    fun clearAll() {
        qazaCounts.keys.forEach { qazaCounts[it] = 0 }
        routines.clear()
        focusState = FocusLockState()
    }

    /** Routines reject RED steps automatically so unattended routines never send/delete/spend. */
    fun registerRoutine(rule: RoutineRule): Boolean {
        if (rule.steps.any { it.second == FenceLevel.RED }) {
            return false
        }
        routines[rule.id] = rule
        return true
    }

    fun listRoutines(): List<RoutineRule> = routines.values.toList()

    fun runRoutine(id: String): List<String>? {
        val rule = routines[id] ?: return null
        if (!rule.enabled) return emptyList()
        if (rule.steps.any { it.second == FenceLevel.RED }) return null
        return rule.steps.map { it.first }
    }

    fun startFocus(label: String, durationMinutes: Int, previousDndFilter: Int? = null): FocusLockState {
        val now = clockMs()
        val cappedMinutes = durationMinutes.coerceIn(1, 240)
        focusState = FocusLockState(
            active = true,
            label = label.ifBlank { "Focus" },
            startedEpochMs = now,
            expiresEpochMs = now + cappedMinutes * 60_000L,
            previousDndFilter = previousDndFilter,
        )
        return focusState
    }

    fun currentFocusState(): FocusLockState {
        if (focusState.active && clockMs() >= focusState.expiresEpochMs) {
            focusState = FocusLockState(active = false, previousDndFilter = focusState.previousDndFilter)
        }
        return focusState
    }

    /** Emergency release always works immediately with zero lock-in. */
    fun endFocus(reason: String = "manual"): FocusLockState {
        val prevDnd = focusState.previousDndFilter
        focusState = FocusLockState(active = false, previousDndFilter = prevDnd)
        return focusState
    }

    fun isPackageBlockedByFocus(packageName: String): Boolean {
        if (!currentFocusState().active) return false
        if (packageName in protectedPackages) return false // Never block Settings, uninstall, or emergency
        return true
    }

    /** Exact-alarm fallback description when SCHEDULE_EXACT_ALARM is not granted. */
    fun reminderScheduleNote(canScheduleExactAlarms: Boolean): String = if (canScheduleExactAlarms) {
        "Exact alarm active"
    } else {
        "Inexact fallback (grant Exact Alarms for minute-accurate azan)"
    }
}
