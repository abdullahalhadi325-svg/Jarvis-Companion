package com.hadi.jarvis.companion.speech

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Restores opted-in wake listening and broadcasts a local reschedule signal after reboot.
 * Never enables microphone listening unless the owner explicitly toggled it ON in settings.
 */
class JarvisBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val wakeEnabled = prefs.getBoolean(KEY_WAKE_ON_BOOT, false)
        if (wakeEnabled) {
            runCatching {
                WakeListeningService.start(
                    context,
                    prefs.getFloat("kws_threshold", 0.45f),
                )
            }
        }

        // Reschedule prayer/reminder alarms via composition-root hook
        // (alarm receiver stays unexported; no fake-alarm surface).
        runCatching {
            com.hadi.jarvis.companion.core.AlarmRescheduleHook.handler?.invoke(context)
        }
    }

    companion object {
        const val PREFS_NAME = "jarvis_companion_prefs"
        const val KEY_WAKE_ON_BOOT = "wake_listening_enabled"
        const val ACTION_RESCHEDULE_ALARMS = "com.hadi.jarvis.companion.core.RESCHEDULE_ALARMS"
    }
}
