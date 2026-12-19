package com.hadi.jarvis.companion.emergency

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.hadi.jarvis.companion.R

/**
 * Minimal Device Admin receiver requested only when the owner explicitly opts in to
 * anti-theft screen lock (`force-lock`). Never enabled silently.
 */
class JarvisDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DEVICE_ADMIN_ENABLED, true)
            .apply()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DEVICE_ADMIN_ENABLED, false)
            .apply()
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return context.getString(R.string.device_admin_disable_warning)
    }

    companion object {
        const val PREFS_NAME = "jarvis_security_state"
        const val KEY_DEVICE_ADMIN_ENABLED = "device_admin_enabled"
    }
}
