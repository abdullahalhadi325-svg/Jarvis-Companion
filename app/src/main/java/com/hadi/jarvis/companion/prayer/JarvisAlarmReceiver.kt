package com.hadi.jarvis.companion.prayer

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import com.hadi.jarvis.companion.R
import java.util.Locale

/**
 * Handles scheduled prayer, routine, reminder, focus-end, snooze/dismiss, and reboot reschedule
 * broadcasts cleanly on Android 10+.
 */
class JarvisAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, action.hashCode())

        if (action == ACTION_DISMISS) {
            manager?.cancel(notificationId)
            return
        }

        if (action == ACTION_SNOOZE) {
            manager?.cancel(notificationId)
            val title = intent.getStringExtra(EXTRA_TITLE) ?: context.getString(R.string.alarm_title_reminder)
            val body = intent.getStringExtra(EXTRA_BODY) ?: context.getString(R.string.alarm_body_reminder)
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val snoozeIntent = Intent(context, JarvisAlarmReceiver::class.java).apply {
                this.action = ACTION_REMINDER_ALARM
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_BODY, "$body (snoozed 10m)")
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                putExtra(EXTRA_SPEAK_TEXT, intent.getStringExtra(EXTRA_SPEAK_TEXT))
            }
            val pi = PendingIntent.getBroadcast(
                context,
                notificationId,
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val trigger = System.currentTimeMillis() + 10L * 60L * 1000L
            runCatching {
                if (AlarmScheduler.canScheduleExact(context)) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
                }
            }
            return
        }

        if (action == ACTION_RESCHEDULE_ALARMS ||
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            AlarmScheduler.rescheduleAllPersisted(context)
            return
        }

        val title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: defaultTitleFor(context, action)
        val body = intent.getStringExtra(EXTRA_BODY)?.takeIf { it.isNotBlank() }
            ?: defaultBodyFor(context, action)
        val speakText = intent.getStringExtra(EXTRA_SPEAK_TEXT)

        ensureChannel(context)
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pendingIntent = if (launchIntent != null) {
            PendingIntent.getActivity(
                context,
                notificationId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            null
        }

        val snoozePi = PendingIntent.getBroadcast(
            context,
            notificationId + 10000,
            Intent(context, JarvisAlarmReceiver::class.java).apply {
                this.action = ACTION_SNOOZE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_BODY, body)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                putExtra(EXTRA_SPEAK_TEXT, speakText)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissPi = PendingIntent.getBroadcast(
            context,
            notificationId + 20000,
            Intent(context, JarvisAlarmReceiver::class.java).apply {
                this.action = ACTION_DISMISS
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val soundUri = RingtoneManager.getDefaultUri(
            if (action == ACTION_PRAYER_ALARM) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setSound(soundUri)
            .setAutoCancel(true)
            .addAction(0, "Snooze 10m", snoozePi)
            .addAction(0, "Dismiss", dismissPi)
            .apply {
                if (pendingIntent != null) setContentIntent(pendingIntent)
            }
            .build()

        manager?.notify(notificationId, notification)

        // Automatically re-schedule the next day's prayer alarm after one fires.
        if (action == ACTION_PRAYER_ALARM) {
            AlarmScheduler.scheduleDailyPrayers(context)
        }

        // Best-effort spoken cue when TTS text is supplied (non-blocking).
        if (!speakText.isNullOrBlank()) {
            val pending = goAsync()
            var ttsRef: TextToSpeech? = null
            var finished = false
            fun finishOnce() {
                if (!finished) {
                    finished = true
                    runCatching { ttsRef?.shutdown() }
                    pending.finish()
                }
            }
            ttsRef = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val tts = ttsRef
                    val bn = Locale("bn", "BD")
                    val res = tts?.setLanguage(bn)
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts?.language = Locale.US
                    }
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) = finishOnce()
                        @Deprecated("deprecated")
                        override fun onError(utteranceId: String?) = finishOnce()
                        override fun onError(utteranceId: String?, errorCode: Int) = finishOnce()
                    })
                    val spoken = tts?.speak(
                        speakText, TextToSpeech.QUEUE_FLUSH, null, "jarvis_alarm_$notificationId",
                    )
                    if (spoken == TextToSpeech.ERROR) finishOnce()
                } else {
                    finishOnce()
                }
            }
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notification_channel_reminders),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = context.getString(R.string.notification_channel_reminders_desc)
                    enableVibration(true)
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun defaultTitleFor(context: Context, action: String): String = when (action) {
        ACTION_PRAYER_ALARM -> context.getString(R.string.alarm_title_prayer)
        ACTION_FOCUS_END -> context.getString(R.string.alarm_title_focus_end)
        ACTION_ROUTINE_ALARM -> context.getString(R.string.alarm_title_routine)
        else -> context.getString(R.string.alarm_title_reminder)
    }

    private fun defaultBodyFor(context: Context, action: String): String = when (action) {
        ACTION_PRAYER_ALARM -> context.getString(R.string.alarm_body_prayer)
        ACTION_FOCUS_END -> context.getString(R.string.alarm_body_focus_end)
        ACTION_ROUTINE_ALARM -> context.getString(R.string.alarm_body_routine)
        else -> context.getString(R.string.alarm_body_reminder)
    }

    companion object {
        const val CHANNEL_ID = "jarvis_prayer_reminders"
        const val ACTION_PRAYER_ALARM = "com.hadi.jarvis.companion.prayer.PRAYER_ALARM"
        const val ACTION_ROUTINE_ALARM = "com.hadi.jarvis.companion.prayer.ROUTINE_ALARM"
        const val ACTION_REMINDER_ALARM = "com.hadi.jarvis.companion.prayer.REMINDER_ALARM"
        const val ACTION_FOCUS_END = "com.hadi.jarvis.companion.prayer.FOCUS_END"
        const val ACTION_SNOOZE = "com.hadi.jarvis.companion.prayer.ALARM_SNOOZE"
        const val ACTION_DISMISS = "com.hadi.jarvis.companion.prayer.ALARM_DISMISS"
        const val ACTION_RESCHEDULE_ALARMS = "com.hadi.jarvis.companion.core.RESCHEDULE_ALARMS"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_BODY = "extra_body"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        const val EXTRA_SPEAK_TEXT = "extra_speak_text"
    }
}
