package com.hadi.jarvis.companion.prayer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.hadi.jarvis.companion.R

/**
 * Handles scheduled prayer, routine, reminder, and focus-end alarms cleanly on Android 10+.
 * Only posts a local notification; never executes RED/destructive actions in the background.
 */
class JarvisAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: defaultTitleFor(context, action)
        val body = intent.getStringExtra(EXTRA_BODY)?.takeIf { it.isNotBlank() }
            ?: defaultBodyFor(context, action)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, action.hashCode())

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

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .apply {
                if (pendingIntent != null) setContentIntent(pendingIntent)
            }
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.notify(notificationId, notification)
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
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_BODY = "extra_body"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }
}
