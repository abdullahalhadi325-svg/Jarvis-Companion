package com.hadi.jarvis.companion.speech

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.hadi.jarvis.companion.R

/**
 * Microphone foreground service exclusively for user-started wake-word measurement.
 * Does not import orb, ui, or diagnostics; reports lifecycle and detections via the root-registered
 * [WakeListeningController].
 */
class WakeListeningService : Service() {

    private var controller: WakeListeningController? = null
    private var startingActive = false
    private var listeningActive = false
    private var cleanStopRequested = false

    private var activeStartToken = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        isRunning = true
        isRunning = true
        controller = (applicationContext as? WakeListeningControllerProvider)?.wakeListeningController
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ctrl = controller
        if (ctrl == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_STOP) {
            val targetGen = intent.getLongExtra(EXTRA_TARGET_GENERATION, -1L)
            if (targetGen > 0L && targetGen != activeStartToken && !startingActive && !listeningActive) {
                return START_NOT_STICKY
            }
            if (targetGen > 0L && activeStartToken > 0L && targetGen != activeStartToken) {
                return START_NOT_STICKY
            }
            val wasListening = listeningActive
            val wasStarting = startingActive
            cleanStopRequested = true
            startingActive = false
            listeningActive = false
            val genToStop = activeStartToken
            activeStartToken = 0L
            ctrl.stopKwsListening(expectedGeneration = genToStop) {
                if (wasListening) {
                    ctrl.reportServiceStoppedByUserFromPlatform("notification_or_user_stop", System.nanoTime())
                } else if (wasStarting) {
                    ctrl.reportServiceStoppedByUserFromPlatform("stopped_by_user_while_starting", System.nanoTime())
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        // Ignore duplicate Start intents while already starting or actively listening.
        if (startingActive || listeningActive || ctrl.isStarting || ctrl.isListening) {
            return START_NOT_STICKY
        }

        val hasMicPermission = checkSelfPermission(
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPermission) {
            val reason = "RECORD_AUDIO permission is not granted"
            ctrl.reportServiceStartError(reason)
            cleanStopRequested = true
            stopSelf()
            return START_NOT_STICKY
        }

        val threshold = intent?.getFloatExtra(EXTRA_THRESHOLD, KwsEngineEvent.DEFAULT_KEYWORDS_THRESHOLD)
            ?: KwsEngineEvent.DEFAULT_KEYWORDS_THRESHOLD

        val startingNotification = buildListeningNotification(NOTIFICATION_TEXT_STARTING)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    startingNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else {
                startForeground(NOTIFICATION_ID, startingNotification)
            }
        } catch (t: Throwable) {
            val reason = "Foreground microphone service blocked: ${t.message ?: t::class.java.simpleName}"
            ctrl.reportServiceStartError(reason)
            cleanStopRequested = true
            stopSelf()
            return START_NOT_STICKY
        }

        cleanStopRequested = false
        startingActive = true
        listeningActive = false
        ctrl.reportServiceStartingFromPlatform(System.nanoTime())
        activeStartToken = ctrl.currentWakeGeneration().let { if (it > 0L) it + 1L else 1L }

        ctrl.startKwsListening(
            threshold = threshold,
            onStarted = { result ->
                if (cleanStopRequested) {
                    startingActive = false
                    listeningActive = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@startKwsListening
                }
                result.onSuccess {
                    startingActive = false
                    listeningActive = true
                    activeStartToken = ctrl.currentWakeGeneration()
                    getSystemService(NotificationManager::class.java)
                        ?.notify(NOTIFICATION_ID, buildListeningNotification(NOTIFICATION_TEXT_LISTENING))
                }.onFailure { err ->
                    startingActive = false
                    listeningActive = false
                    activeStartToken = 0L
                    cleanStopRequested = true
                    ctrl.reportServiceStartError(err.message ?: "KWS start failed")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            },
            onRuntimeFailure = { reason ->
                if (cleanStopRequested) return@startKwsListening
                val wasListening = listeningActive
                startingActive = false
                listeningActive = false
                cleanStopRequested = true
                if (wasListening) {
                    ctrl.reportServiceDiedFromPlatform(reason, System.nanoTime())
                } else {
                    ctrl.reportServiceStartError(reason)
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            },
        )
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // Intentionally do not kill while listening unless OS stops the service; Activity destruction
        // alone should not stop listening when the user backgrounded or swiped the task if OS keeps FGS alive.
    }

    override fun onDestroy() {
        val ctrl = controller
        val wasListening = listeningActive
        val wasStarting = startingActive
        if ((wasListening || wasStarting) && !cleanStopRequested) {
            startingActive = false
            listeningActive = false
            ctrl?.stopKwsListening()
            if (wasListening) {
                ctrl?.reportServiceDiedFromPlatform("service_destroyed_while_listening", System.nanoTime())
            } else {
                ctrl?.reportServiceStartError("service_destroyed_while_starting")
            }
        }
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Jarvis Wake Listening",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Active while measuring wake word detection"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildListeningNotification(contentText: String): Notification {
        val stopIntent = Intent(this, WakeListeningService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopAction = Notification.Action.Builder(
            null,
            "Stop",
            stopPendingIntent,
        ).build()

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(stopAction)
            .build()
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var isRunning: Boolean = false
            private set

        const val ACTION_START = "com.hadi.jarvis.companion.speech.ACTION_WAKE_START"
        const val ACTION_STOP = "com.hadi.jarvis.companion.speech.ACTION_WAKE_STOP"
        const val EXTRA_THRESHOLD = "extra_threshold"
        const val EXTRA_TARGET_GENERATION = "extra_target_generation"
        const val NOTIFICATION_ID = 5006
        const val CHANNEL_ID = "jarvis_wake_listening"
        const val NOTIFICATION_TEXT_STARTING = "Starting…"
        const val NOTIFICATION_TEXT_LISTENING = "Jarvis is listening for the wake word"
        private const val REQUEST_CODE_STOP = 501

        fun start(context: Context, threshold: Float) {
            val intent = Intent(context, WakeListeningService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_THRESHOLD, threshold)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context, targetGeneration: Long = -1L) {
            val intent = Intent(context, WakeListeningService::class.java).apply {
                action = ACTION_STOP
                if (targetGeneration > 0L) {
                    putExtra(EXTRA_TARGET_GENERATION, targetGeneration)
                }
            }
            context.startService(intent)
        }
    }
}
