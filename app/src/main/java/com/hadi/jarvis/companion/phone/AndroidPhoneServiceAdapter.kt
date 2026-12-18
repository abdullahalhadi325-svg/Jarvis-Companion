package com.hadi.jarvis.companion.phone

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Production Android implementation of [PhoneServiceAdapter].
 */
class AndroidPhoneServiceAdapter(
    context: Context,
) : PhoneServiceAdapter {

    private val appContext = context.applicationContext
    private val torchCameraId: String? by lazy { findFlashCameraId() }

    private val torchLock = Any()
    private val knownTorchState = AtomicReference<Boolean?>(null)
    private var torchWaiter: CountDownLatch? = null
    private var torchExpectedState: Boolean? = null
    private val torchCallbackRegistered = AtomicBoolean(false)
    private var torchHandlerThread: HandlerThread? = null

    override fun currentWallClock(): WallClockReading {
        val now: ZonedDateTime = Instant.now().atZone(ZoneId.systemDefault())
        return WallClockReading(
            year = now.year,
            monthOneBased = now.monthValue,
            dayOfMonth = now.dayOfMonth,
            dayOfWeek = now.dayOfWeek,
            hour24 = now.hour,
            minute = now.minute,
        )
    }

    override fun readBatteryPercentage(): BatteryReading {
        val stickyIntent = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        if (stickyIntent != null) {
            val level = stickyIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = stickyIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) {
                val pct = (level * 100) / scale
                return BatteryReading.Available(pct)
            }
        }

        val batteryManager = appContext.getSystemService(BatteryManager::class.java)
            ?: return BatteryReading.Unavailable("BatteryManager unavailable")
        val capacity = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return if (capacity != Int.MIN_VALUE) {
            BatteryReading.Available(capacity)
        } else {
            BatteryReading.Unavailable("Battery capacity unavailable")
        }
    }

    override fun hasTorchHardware(): Boolean {
        val hasFeature = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
        return hasFeature && torchCameraId != null
    }

    override fun setTorchEnabled(enabled: Boolean): TorchCommandResult {
        val cameraId = torchCameraId
        if (!hasTorchHardware() || cameraId == null) {
            return TorchCommandResult.NoHardware("Device has no camera flash hardware")
        }
        val cameraManager = appContext.getSystemService(CameraManager::class.java)
            ?: return TorchCommandResult.Failed("CameraManager unavailable")

        ensureTorchCallbackRegistered(cameraManager, cameraId)

        val latch = CountDownLatch(1)
        synchronized(torchLock) {
            torchExpectedState = enabled
            torchWaiter = latch
        }

        return try {
            cameraManager.setTorchMode(cameraId, enabled)
            TorchCommandResult.Dispatched
        } catch (t: Throwable) {
            synchronized(torchLock) {
                if (torchWaiter === latch) {
                    torchWaiter = null
                    torchExpectedState = null
                }
            }
            TorchCommandResult.Failed(t.message ?: t::class.java.simpleName)
        }
    }

    override fun readTorchState(expected: Boolean?): TorchStateReading {
        val cameraId = torchCameraId
            ?: return TorchStateReading.Unknown("No flash camera id")
        val cameraManager = appContext.getSystemService(CameraManager::class.java)
            ?: return TorchStateReading.Unknown("CameraManager unavailable")

        ensureTorchCallbackRegistered(cameraManager, cameraId)

        val latchToAwait = synchronized(torchLock) {
            val current = knownTorchState.get()
            if (current != null && (expected == null || current == expected)) {
                return TorchStateReading.Known(current)
            }
            if (torchWaiter != null && (expected == null || torchExpectedState == expected)) {
                torchWaiter
            } else {
                CountDownLatch(1).also { newLatch ->
                    torchExpectedState = expected
                    torchWaiter = newLatch
                }
            }
        }

        runCatching {
            latchToAwait?.await(TORCH_CALLBACK_SETTLE_WAIT_MS, TimeUnit.MILLISECONDS)
        }

        val state = knownTorchState.get()
        return if (state != null) {
            TorchStateReading.Known(state)
        } else {
            TorchStateReading.Unknown("Torch callback state did not report")
        }
    }

    override fun readMediaVolume(): VolumeReading {
        val audioManager = appContext.getSystemService(AudioManager::class.java)
            ?: return VolumeReading.Unavailable("AudioManager unavailable")
        if (audioManager.isVolumeFixed) {
            return VolumeReading.Unavailable("Media volume is fixed by device")
        }
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) {
            return VolumeReading.Unavailable("Media volume stream unavailable")
        }
        val min = audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(0)
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return VolumeReading.Available(
            VolumeState(
                current = current,
                max = max,
                min = min,
            ),
        )
    }

    override fun setMediaVolume(level: Int): VolumeSetResult {
        val audioManager = appContext.getSystemService(AudioManager::class.java)
            ?: return VolumeSetResult.Failed("AudioManager unavailable")
        if (audioManager.isVolumeFixed) {
            return VolumeSetResult.Failed("Media volume is fixed by device")
        }
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val min = audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(0)
        if (max <= 0) {
            return VolumeSetResult.Failed("Media volume stream unavailable")
        }
        val clamped = level.coerceIn(min, max)
        return try {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0)
            VolumeSetResult.Applied
        } catch (t: Throwable) {
            VolumeSetResult.Failed(t.message ?: t::class.java.simpleName)
        }
    }

    override fun isDeviceLocked(): Boolean {
        val keyguardManager = appContext.getSystemService(KeyguardManager::class.java)
        return keyguardManager?.isKeyguardLocked == true
    }

    override fun resolveLauncherApp(appKey: String): AppResolutionResult {
        val pm = appContext.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        val candidates = resolveInfos.mapNotNull { info ->
            val activityInfo = info.activityInfo ?: return@mapNotNull null
            val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault("")
            LauncherAppCandidate(
                packageName = activityInfo.packageName,
                activityName = activityInfo.name,
                label = label,
            )
        }

        return LauncherAppMatcher.resolve(appKey, candidates)
    }

    override fun launchApp(candidate: LauncherAppCandidate): AppLaunchResult {
        val intent = if (candidate.activityName.isNotBlank()) {
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = ComponentName(candidate.packageName, candidate.activityName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
        } else {
            appContext.packageManager.getLaunchIntentForPackage(candidate.packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
        } ?: return AppLaunchResult.Failed("Launch intent unavailable for ${candidate.packageName}")

        return try {
            appContext.startActivity(intent)
            AppLaunchResult.Dispatched
        } catch (t: Throwable) {
            AppLaunchResult.Failed(t.message ?: t::class.java.simpleName)
        }
    }

    override fun registerUnlockListener(onUnlocked: () -> Unit): AutoCloseable {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_USER_PRESENT) {
                    onUnlocked()
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        return AutoCloseable {
            runCatching { appContext.unregisterReceiver(receiver) }
        }
    }

    private fun findFlashCameraId(): String? {
        val cameraManager = appContext.getSystemService(CameraManager::class.java) ?: return null
        val ids = runCatching { cameraManager.cameraIdList }.getOrNull() ?: return null
        var fallbackFlashId: String? = null
        for (id in ids) {
            val chars = runCatching { cameraManager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            if (!hasFlash) continue
            val lensFacing = chars.get(CameraCharacteristics.LENS_FACING)
            if (lensFacing == CameraCharacteristics.LENS_FACING_BACK) {
                return id
            }
            if (fallbackFlashId == null) {
                fallbackFlashId = id
            }
        }
        return fallbackFlashId
    }

    private fun ensureTorchCallbackRegistered(
        cameraManager: CameraManager,
        targetCameraId: String,
    ) {
        if (!torchCallbackRegistered.compareAndSet(false, true)) {
            return
        }
        val handlerThread = HandlerThread("jarvis-torch-callback").apply { start() }
        torchHandlerThread = handlerThread
        val handler = Handler(handlerThread.looper)

        val callback = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                if (cameraId != targetCameraId) return
                knownTorchState.set(enabled)
                synchronized(torchLock) {
                    val expected = torchExpectedState
                    if (expected == null || expected == enabled) {
                        torchWaiter?.countDown()
                        torchWaiter = null
                        torchExpectedState = null
                    }
                }
            }

            override fun onTorchModeUnavailable(cameraId: String) {
                if (cameraId != targetCameraId) return
                knownTorchState.set(null)
                synchronized(torchLock) {
                    torchWaiter?.countDown()
                    torchWaiter = null
                    torchExpectedState = null
                }
            }
        }

        try {
            cameraManager.registerTorchCallback(callback, handler)
        } catch (_: Throwable) {
            torchCallbackRegistered.set(false)
            handlerThread.quitSafely()
            torchHandlerThread = null
        }
    }

    companion object {
        private const val TORCH_CALLBACK_SETTLE_WAIT_MS = 400L
    }
}
