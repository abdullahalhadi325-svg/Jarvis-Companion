package com.hadi.jarvis.companion.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.hadi.jarvis.companion.R
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Default-disarmed NotificationListenerService binding.
 * Only ingests notifications when the owner explicitly enables Notification Access AND allowlists the package.
 * Retains RemoteInput reply actions strictly for owner-configured standing rules (never auto-replies on
 * money, OTP, promises, personal, or suspicious messages). Posts local scam-warning notifications.
 */
class JarvisNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        ensureScamChannel(this)
    }

    override fun onListenerDisconnected() {
        isConnected = false
        replyActions.clear()
        super.onListenerDisconnected()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn?.key?.let { replyActions.remove(it) }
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
        val replyAction = posted.notification?.actions
            ?.firstOrNull { action -> !action.remoteInputs.isNullOrEmpty() && action.actionIntent != null }
        val hasRemoteInput = replyAction != null

        if (replyAction != null) {
            if (replyActions.size >= MAX_CACHED_ACTIONS) {
                val oldestKey = replyActions.keys.firstOrNull()
                if (oldestKey != null) replyActions.remove(oldestKey)
            }
            replyActions[posted.key] = CachedReplyAction(
                packageName = pkg,
                senderLabel = title.ifBlank { pkg.substringAfterLast('.') },
                pendingIntent = replyAction.actionIntent,
                remoteInputs = replyAction.remoteInputs,
            )
        }

        val recId = "${posted.key}_${posted.postTime}"
        // Layer gate: notifications layer off = no ingest, no auto-reply.
        if (layerEnabledRef.get()?.invoke() == false) return
        val rec = hub.ingest(
            id = recId,
            packageName = pkg,
            senderLabel = title.ifBlank { pkg.substringAfterLast('.') },
            rawText = text,
            hasRemoteInput = hasRemoteInput,
        ) ?: return

        onIngestedListener.get()?.invoke(rec)

        // Standing reply dispatch (audit P0: evaluate + send were dead code).
        // Every fence in evaluateAutoReply must pass; sender must be allowlisted.
        if (hasRemoteInput && rec.scamScore < 55) {
            val quiet = quietHoursRef.get()?.invoke() == true
            for (rule in hub.rulesForPackage(pkg)) {
                val decision = hub.evaluateAutoReply(
                    ruleId = rule.id,
                    packageName = pkg,
                    senderLabel = rec.senderLabel,
                    rawText = text,
                    hasRemoteInput = hasRemoteInput,
                    isQuietHours = quiet,
                )
                if (decision == ReplyDecision.SEND_ALLOWED) {
                    val sent = sendReplyForKey(this, posted.key, rule.replyTemplateBn)
                    onReplySentListener.get()?.invoke(rule, rec, sent.isSuccess)
                    break
                }
            }
        }

        if (rec.scamScore >= 55) {
            postScamWarningNotification(
                context = this,
                sender = rec.senderLabel,
                appPackage = pkg,
            )
        }
    }

    private data class CachedReplyAction(
        val packageName: String,
        val senderLabel: String,
        val pendingIntent: PendingIntent,
        val remoteInputs: Array<RemoteInput>,
    )

    companion object {
        private const val SCAM_CHANNEL_ID = "jarvis_scam_shield"
        private const val MAX_CACHED_ACTIONS = 24

        @Volatile
        var isConnected: Boolean = false
            private set

        private val hubRef = AtomicReference<NotificationHub?>(null)
        private val onIngestedListener = AtomicReference<((NotificationRecord) -> Unit)?>(null)
        private val layerEnabledRef = AtomicReference<(() -> Boolean)?>(null)
        private val quietHoursRef = AtomicReference<(() -> Boolean)?>(null)
        private val onReplySentListener =
            AtomicReference<((StandingReplyRule, NotificationRecord, Boolean) -> Unit)?>(null)
        private val replyActions = ConcurrentHashMap<String, CachedReplyAction>()

        fun bind(
            hub: NotificationHub,
            onIngested: ((NotificationRecord) -> Unit)? = null,
            layerEnabled: (() -> Boolean)? = null,
            isQuietHours: (() -> Boolean)? = null,
            onReplySent: ((StandingReplyRule, NotificationRecord, Boolean) -> Unit)? = null,
        ) {
            hubRef.set(hub)
            onIngestedListener.set(onIngested)
            layerEnabledRef.set(layerEnabled)
            quietHoursRef.set(isQuietHours)
            onReplySentListener.set(onReplySent)
        }

        /**
         * Dispatches a reply via RemoteInput ONLY after caller verifies standing rule eligibility
         * (no money/promise/personal/suspicious text). Returns honest success/failure.
         */
        fun sendReplyForKey(context: Context, sbnKey: String, replyText: String): Result<String> {
            val trimmed = replyText.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("Reply text is blank"))
            }
            val cached = replyActions[sbnKey]
                ?: return Result.failure(IllegalStateException("Reply action expired or unavailable"))
            return runCatching {
                val intent = Intent()
                val bundle = Bundle()
                for (ri in cached.remoteInputs) {
                    bundle.putCharSequence(ri.resultKey, trimmed)
                }
                RemoteInput.addResultsToIntent(cached.remoteInputs, intent, bundle)
                cached.pendingIntent.send(context, 0, intent)
                "Sent reply to ${cached.senderLabel}"
            }
        }

        fun activeReplyKeys(): List<String> = replyActions.keys.toList()

        private fun ensureScamChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val channel = NotificationChannel(
                    SCAM_CHANNEL_ID,
                    "Scam Shield Alerts",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Local warnings when suspicious payment, OTP, or phishing text appears."
                }
                nm.createNotificationChannel(channel)
            }
        }

        private fun postScamWarningNotification(context: Context, sender: String, appPackage: String) {
            runCatching {
                ensureScamChannel(context)
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val notif = NotificationCompat.Builder(context, SCAM_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setContentTitle("Possible scam message detected")
                    .setContentText("From $sender ($appPackage). Never share OTPs, PINs, or send money without verifying.")
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .build()
                nm.notify((System.currentTimeMillis() and 0x7FFF_FFFF).toInt(), notif)
            }
        }
    }
}
