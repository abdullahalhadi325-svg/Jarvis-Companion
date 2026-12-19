package com.hadi.jarvis.companion.prayer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

data class PrayerCityPreset(
    val id: String,
    val label: String,
    val latitude: Double,
    val longitude: Double,
    val timezoneOffsetHours: Double,
    val defaultMethod: CalculationMethod = CalculationMethod.KARACHI,
)

object PrayerCityPresets {
    val presets: List<PrayerCityPreset> = listOf(
        PrayerCityPreset("dhaka", "Dhaka, BD", 23.8103, 90.4125, 6.0, CalculationMethod.KARACHI),
        PrayerCityPreset("chattogram", "Chattogram, BD", 22.3569, 91.7832, 6.0, CalculationMethod.KARACHI),
        PrayerCityPreset("sylhet", "Sylhet, BD", 24.8949, 91.8687, 6.0, CalculationMethod.KARACHI),
        PrayerCityPreset("rajshahi", "Rajshahi, BD", 24.3745, 88.6042, 6.0, CalculationMethod.KARACHI),
        PrayerCityPreset("khulna", "Khulna, BD", 22.8456, 89.5403, 6.0, CalculationMethod.KARACHI),
        PrayerCityPreset("barishal", "Barishal, BD", 22.7010, 90.3535, 6.0, CalculationMethod.KARACHI),
        PrayerCityPreset("rangpur", "Rangpur, BD", 25.7439, 89.2752, 6.0, CalculationMethod.KARACHI),
        PrayerCityPreset("makkah", "Makkah, SA", 21.3891, 39.8579, 3.0, CalculationMethod.UMM_AL_QURA),
        PrayerCityPreset("madinah", "Madinah, SA", 24.5247, 39.5692, 3.0, CalculationMethod.UMM_AL_QURA),
        PrayerCityPreset("london", "London, UK", 51.5072, -0.1276, 0.0, CalculationMethod.MWL),
    )

    fun byId(id: String): PrayerCityPreset =
        presets.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: presets.first()
}

data class ScheduledAlarmStatus(
    val scheduledCount: Int,
    val exactUsed: Boolean,
    val lastScheduledSummary: String,
)

/**
 * Schedules real AlarmManager exact (or safe inexact fallback) alarms for prayer times,
 * reminders, routines, and focus completion. Also persists metadata so alarms reschedule
 * automatically after device reboot without opening the app.
 */
object AlarmScheduler {

    private const val PREFS_NAME = "jarvis_alarm_prefs"
    private const val KEY_PRAYER_ALARMS_ENABLED = "prayer_alarms_enabled"
    private const val KEY_CITY_ID = "prayer_city_id"
    private const val KEY_LAT = "prayer_lat"
    private const val KEY_LON = "prayer_lon"
    private const val KEY_TZ = "prayer_tz"
    private const val KEY_METHOD = "prayer_method"
    private const val KEY_ASR = "prayer_asr"
    private const val KEY_LOCATION_LABEL = "prayer_location_label"
    private const val KEY_OFFSETS_PREFIX = "prayer_offset_"
    private const val KEY_REMINDER_IDS = "reminder_alarm_ids"
    private const val KEY_LAST_SUMMARY = "last_alarm_summary"
    private const val KEY_LAST_COUNT = "last_alarm_count"

    fun canScheduleExact(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            (context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.canScheduleExactAlarms() == true
    }

    fun savePrayerConfig(
        context: Context,
        enabled: Boolean,
        locationLabel: String,
        cityId: String,
        latitude: Double,
        longitude: Double,
        timezoneOffsetHours: Double,
        method: CalculationMethod,
        asrJuristic: AsrJuristic,
        offsets: Map<PrayerName, Int>,
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            putBoolean(KEY_PRAYER_ALARMS_ENABLED, enabled)
            putString(KEY_CITY_ID, cityId)
            putString(KEY_LOCATION_LABEL, locationLabel)
            putString(KEY_LAT, latitude.toString())
            putString(KEY_LON, longitude.toString())
            putString(KEY_TZ, timezoneOffsetHours.toString())
            putString(KEY_METHOD, method.name)
            putString(KEY_ASR, asrJuristic.name)
            PrayerName.entries.forEach { p ->
                putInt("$KEY_OFFSETS_PREFIX${p.name}", offsets[p] ?: 0)
            }
            apply()
        }
    }

    fun scheduleDailyPrayers(context: Context): ScheduledAlarmStatus {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean(KEY_PRAYER_ALARMS_ENABLED, false)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return ScheduledAlarmStatus(0, false, "AlarmManager unavailable")

        // Cancel existing prayer alarms cleanly first
        PrayerName.entries.filter { it != PrayerName.SUNRISE }.forEach { prayer ->
            cancelAlarm(context, alarmManager, requestCodeForPrayer(prayer), JarvisAlarmReceiver.ACTION_PRAYER_ALARM)
        }

        if (!enabled) {
            prefs.edit()
                .putInt(KEY_LAST_COUNT, 0)
                .putString(KEY_LAST_SUMMARY, "Prayer alarms off")
                .apply()
            return ScheduledAlarmStatus(0, canScheduleExact(context), "Prayer alarms off")
        }

        val lat = prefs.getString(KEY_LAT, null)?.toDoubleOrNull() ?: 23.8103
        val lon = prefs.getString(KEY_LON, null)?.toDoubleOrNull() ?: 90.4125
        val tz = prefs.getString(KEY_TZ, null)?.toDoubleOrNull() ?: 6.0
        val method = runCatching {
            CalculationMethod.valueOf(prefs.getString(KEY_METHOD, CalculationMethod.KARACHI.name) ?: CalculationMethod.KARACHI.name)
        }.getOrDefault(CalculationMethod.KARACHI)
        val asr = runCatching {
            AsrJuristic.valueOf(prefs.getString(KEY_ASR, AsrJuristic.HANAFI.name) ?: AsrJuristic.HANAFI.name)
        }.getOrDefault(AsrJuristic.HANAFI)
        val offsets = PrayerName.entries.associateWith { p ->
            prefs.getInt("$KEY_OFFSETS_PREFIX${p.name}", 0)
        }
        val config = PrayerConfig(method = method, asrJuristic = asr, minuteOffsets = offsets)

        val today = LocalDate.now()
        val nowTime = LocalTime.now()
        val todayTimes = PrayerTimeCalculator.calculateDay(today, lat, lon, tz, config)
        val tomorrowTimes = PrayerTimeCalculator.calculateDay(today.plusDays(1), lat, lon, tz, config)
        val zone = ZoneId.systemDefault()
        val exact = canScheduleExact(context)
        var scheduled = 0
        var nextLabel = ""
        var earliestMs = Long.MAX_VALUE

        PrayerName.entries.filter { it != PrayerName.SUNRISE }.forEach { prayer ->
            val todayAt = todayTimes.times[prayer] ?: return@forEach
            val targetDateTime = if (todayAt.isAfter(nowTime)) {
                LocalDateTime.of(today, todayAt)
            } else {
                val tmrAt = tomorrowTimes.times[prayer] ?: todayAt
                LocalDateTime.of(today.plusDays(1), tmrAt)
            }
            val triggerMs = ZonedDateTime.of(targetDateTime, zone).toInstant().toEpochMilli()
            val title = "${prayer.name.lowercase(Locale.US).replaceFirstChar { it.uppercaseChar() }} (${prayer.labelBn})"
            val body = "নামাজের সময় হয়েছে: ${prayer.labelBn} · ${targetDateTime.toLocalTime().hour.toString().padStart(2, '0')}:${targetDateTime.toLocalTime().minute.toString().padStart(2, '0')}"

            val ok = setAlarm(
                context = context,
                alarmManager = alarmManager,
                requestCode = requestCodeForPrayer(prayer),
                action = JarvisAlarmReceiver.ACTION_PRAYER_ALARM,
                triggerEpochMs = triggerMs,
                title = title,
                body = body,
                exact = exact,
                speakBanglaText = "এখন ${prayer.labelBn} এর ওয়াক্ত হয়েছে।",
            )
            if (ok) {
                scheduled++
                if (triggerMs < earliestMs) {
                    earliestMs = triggerMs
                    nextLabel = "$title at ${targetDateTime.toLocalTime().hour.toString().padStart(2, '0')}:${targetDateTime.toLocalTime().minute.toString().padStart(2, '0')}"
                }
            }
        }

        val summary = if (scheduled > 0) {
            val mode = if (exact) "Exact" else "Inexact"
            "$scheduled $mode alarms set · next $nextLabel"
        } else {
            "No prayer alarms scheduled"
        }
        prefs.edit()
            .putInt(KEY_LAST_COUNT, scheduled)
            .putString(KEY_LAST_SUMMARY, summary)
            .apply()
        return ScheduledAlarmStatus(scheduled, exact, summary)
    }

    fun scheduleReminderAlarm(
        context: Context,
        reminderId: String,
        title: String,
        triggerEpochMs: Long,
    ): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val safeTrigger = triggerEpochMs.coerceAtLeast(System.currentTimeMillis() + 5_000L)
        val reqCode = requestCodeForReminder(reminderId)
        val exact = canScheduleExact(context)
        val ok = setAlarm(
            context = context,
            alarmManager = alarmManager,
            requestCode = reqCode,
            action = JarvisAlarmReceiver.ACTION_REMINDER_ALARM,
            triggerEpochMs = safeTrigger,
            title = "Reminder",
            body = title,
            exact = exact,
            speakBanglaText = "রিমাইন্ডার: $title",
        )
        if (ok) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val set = prefs.getStringSet(KEY_REMINDER_IDS, emptySet()).orEmpty().toMutableSet()
            set += "$reminderId|$safeTrigger|$title"
            prefs.edit().putStringSet(KEY_REMINDER_IDS, set).apply()
        }
        return ok
    }

    fun cancelReminderAlarm(context: Context, reminderId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        cancelAlarm(context, alarmManager, requestCodeForReminder(reminderId), JarvisAlarmReceiver.ACTION_REMINDER_ALARM)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val set = prefs.getStringSet(KEY_REMINDER_IDS, emptySet()).orEmpty()
            .filterNot { it.startsWith("$reminderId|") }
            .toSet()
        prefs.edit().putStringSet(KEY_REMINDER_IDS, set).apply()
    }

    fun scheduleFocusEndAlarm(context: Context, label: String, triggerEpochMs: Long): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return setAlarm(
            context = context,
            alarmManager = alarmManager,
            requestCode = 9001,
            action = JarvisAlarmReceiver.ACTION_FOCUS_END,
            triggerEpochMs = triggerEpochMs.coerceAtLeast(System.currentTimeMillis() + 5_000L),
            title = "Focus Complete",
            body = "$label session finished.",
            exact = canScheduleExact(context),
            speakBanglaText = "$label ফোকাস সেশন শেষ হয়েছে।",
        )
    }

    fun cancelFocusEndAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        cancelAlarm(context, alarmManager, 9001, JarvisAlarmReceiver.ACTION_FOCUS_END)
    }

    fun rescheduleAllPersisted(context: Context): Int {
        var total = scheduleDailyPrayers(context).scheduledCount
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val entries = prefs.getStringSet(KEY_REMINDER_IDS, emptySet()).orEmpty()
        val stillFuture = mutableSetOf<String>()
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return total
        val exact = canScheduleExact(context)
        for (raw in entries) {
            val parts = raw.split('|', limit = 3)
            if (parts.size < 3) continue
            val id = parts[0]
            val ms = parts[1].toLongOrNull() ?: continue
            val text = parts[2]
            if (ms > now + 1_000L) {
                if (setAlarm(context, am, requestCodeForReminder(id), JarvisAlarmReceiver.ACTION_REMINDER_ALARM, ms, "Reminder", text, exact, "রিমাইন্ডার: $text")) {
                    total++
                    stillFuture += raw
                }
            }
        }
        prefs.edit().putStringSet(KEY_REMINDER_IDS, stillFuture).apply()
        return total
    }

    /** Cancel every prayer/reminder/focus alarm (delete-all, prayer OFF). */
    fun cancelAllAlarms(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        PrayerName.entries.filter { it != PrayerName.SUNRISE }.forEach { prayer ->
            cancelAlarm(context, am, requestCodeForPrayer(prayer), JarvisAlarmReceiver.ACTION_PRAYER_ALARM)
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.getStringSet(KEY_REMINDER_IDS, emptySet()).orEmpty().forEach { raw ->
            val id = raw.substringBefore('|')
            cancelAlarm(context, am, requestCodeForReminder(id), JarvisAlarmReceiver.ACTION_REMINDER_ALARM)
        }
        prefs.edit()
            .putStringSet(KEY_REMINDER_IDS, emptySet())
            .putBoolean(KEY_PRAYER_ALARMS_ENABLED, false)
            .putInt(KEY_LAST_COUNT, 0)
            .putString(KEY_LAST_SUMMARY, "Prayer alarms off")
            .apply()
        cancelFocusEndAlarm(context)
    }

    fun currentStatus(context: Context): ScheduledAlarmStatus {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val count = prefs.getInt(KEY_LAST_COUNT, 0)
        val summary = prefs.getString(KEY_LAST_SUMMARY, "Prayer alarms off") ?: "Prayer alarms off"
        return ScheduledAlarmStatus(count, canScheduleExact(context), summary)
    }

    private fun setAlarm(
        context: Context,
        alarmManager: AlarmManager,
        requestCode: Int,
        action: String,
        triggerEpochMs: Long,
        title: String,
        body: String,
        exact: Boolean,
        speakBanglaText: String,
    ): Boolean {
        val intent = Intent(context, JarvisAlarmReceiver::class.java).apply {
            this.action = action
            putExtra(JarvisAlarmReceiver.EXTRA_TITLE, title)
            putExtra(JarvisAlarmReceiver.EXTRA_BODY, body)
            putExtra(JarvisAlarmReceiver.EXTRA_NOTIFICATION_ID, requestCode)
            putExtra(JarvisAlarmReceiver.EXTRA_SPEAK_TEXT, speakBanglaText)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return runCatching {
            if (exact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerEpochMs, pi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerEpochMs, pi)
            }
            true
        }.getOrElse {
            runCatching {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerEpochMs, pi)
                true
            }.getOrDefault(false)
        }
    }

    private fun cancelAlarm(context: Context, alarmManager: AlarmManager, requestCode: Int, action: String) {
        val intent = Intent(context, JarvisAlarmReceiver::class.java).apply { this.action = action }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    private fun requestCodeForPrayer(prayer: PrayerName): Int = 4100 + prayer.ordinal
    private fun requestCodeForReminder(id: String): Int = 100_000 + (id.hashCode() and 0x0FFF_FFFF)
}
