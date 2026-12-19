package com.hadi.jarvis.companion.models

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps model downloads alive while the app is backgrounded (EMUI kills
 * background processes aggressively). Reference-counted: the service stops
 * itself when the last download finishes. Downloads themselves still run in
 * the application scope and resume from the kept .part file if killed.
 */
class ModelDownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Model downloads", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        return builder
            .setContentTitle("Jarvis model download")
            .setContentText("Downloading in background — progress is kept if interrupted")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "jarvis_model_downloads"
        private const val NOTIFICATION_ID = 4201
        private val activeDownloads = AtomicInteger(0)

        fun acquire(context: Context) {
            if (activeDownloads.incrementAndGet() == 1) {
                runCatching {
                    val intent = Intent(context, ModelDownloadService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                }
            }
        }

        fun release(context: Context) {
            if (activeDownloads.decrementAndGet() <= 0) {
                activeDownloads.set(0)
                runCatching { context.stopService(Intent(context, ModelDownloadService::class.java)) }
            }
        }
    }
}
