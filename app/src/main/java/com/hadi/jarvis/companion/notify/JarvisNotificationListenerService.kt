package com.hadi.jarvis.companion.notify

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.atomic.AtomicReference

/**
 * Default-disarmed NotificationListenerService binding.
 * Only ingests notifications when the owner explicitly enables Notification Access AND allowlists the package.
 * All OTPs/PINs/passwords are redacted before entering memory.
 */
class JarvisNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
    }

    override fun onListenerDisconnected() {
        isConnected = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val posted = sbn ?: return
        val pkg = posted.packageName ?: return
        val hub = hubRef.get() ?: return
        if (pkg !in hub.getAllowedPackages()) return

        val extras = posted.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: ""
        val hasRemoteInput = posted.notification?.actions
            ?.any { action -> !action.remoteInputs.isNullOrEmpty() } == true

        val rec = hub.ingest(
            id = "${posted.key}_${posted.postTime}",
            packageName = pkg,
            senderLabel = title.ifBlank { pkg.substringAfterLast('.') },
            rawText = text,
            hasRemoteInput = hasRemoteInput,
        )
        if (rec != null) {
            onIngestedListener.get()?.invoke(rec)
        }
    }

    companion object {
        @Volatile
        var isConnected: Boolean = false
            private set

        private val hubRef = AtomicReference<NotificationHub?>(null)
        private val onIngestedListener = AtomicReference<((NotificationRecord) -> Unit)?>(null)

        fun bind(hub: NotificationHub, onIngested: ((NotificationRecord) -> Unit)? = null) {
            hubRef.set(hub)
            onIngestedListener.set(onIngested)
        }
    }
}
