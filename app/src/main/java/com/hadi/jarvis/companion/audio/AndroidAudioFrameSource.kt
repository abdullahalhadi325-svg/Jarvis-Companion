package com.hadi.jarvis.companion.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Per-capture-session coordinator ensuring:
 * 1. Each capture thread checks its own [isRunning] token, so a subsequent start()
 *    can never revive a timed-out old thread.
 * 2. Native recorder/effect resources are released exactly once, and ONLY after the
 *    capture thread has exited (either on join completion or in the thread's finally block
 *    if join timed out), never while read() may still be executing.
 */
internal class CaptureSessionHandle(
    private val releaseAction: () -> Unit,
) {
    private val running = AtomicBoolean(true)
    private val released = AtomicBoolean(false)

    fun isRunning(): Boolean = running.get()

    fun stopAndAwaitJoin(stopAndJoin: () -> Boolean) {
        running.set(false)
        val threadExited = stopAndJoin()
        if (threadExited) {
            releaseOnce()
        }
    }

    fun onCaptureThreadExited() {
        running.set(false)
        releaseOnce()
    }

    private fun releaseOnce() {
        if (released.compareAndSet(false, true)) {
            releaseAction()
        }
    }
}

class AndroidAudioFrameSource(
    private val appContext: Context,
) : AudioFrameSource {

    private val lock = Any()
    private var activeSession: CaptureSessionHandle? = null
    private var audioRecord: AudioRecord? = null
    private var captureThread: Thread? = null

    override fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    override fun start(
        onFrame: (ShortArray) -> Unit,
        onFailure: (String) -> Unit,
    ): AudioStartResult {
        if (!hasRecordPermission()) {
            return AudioStartResult.Failed(
                reasonBn = REASON_NO_PERMISSION_BN,
                detail = "permission_denied",
            )
        }

        synchronized(lock) {
            if (activeSession?.isRunning() == true || audioRecord != null) {
                return AudioStartResult.Failed(
                    reasonBn = REASON_ALREADY_RUNNING_BN,
                    detail = "already_running",
                )
            }

            val audioManager = appContext.getSystemService(AudioManager::class.java)
            if (audioManager?.mode == AudioManager.MODE_IN_CALL) {
                return AudioStartResult.Failed(
                    reasonBn = REASON_MIC_BUSY_BN,
                    detail = "mic_busy_in_call",
                )
            }

            val minBufferBytes = AudioRecord.getMinBufferSize(
                AudioRecorderConfig.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBufferBytes <= 0) {
                return AudioStartResult.Failed(
                    reasonBn = REASON_INIT_FAILED_BN,
                    detail = "invalid_min_buffer_size_$minBufferBytes",
                )
            }

            val frameBytes = AudioRecorderConfig.SAMPLES_PER_FRAME * 2
            val bufferBytes = maxOf(minBufferBytes, frameBytes * 8)

            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    AudioRecorderConfig.SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes,
                )
            } catch (_: SecurityException) {
                return AudioStartResult.Failed(
                    reasonBn = REASON_NO_PERMISSION_BN,
                    detail = "security_exception",
                )
            } catch (e: Throwable) {
                return AudioStartResult.Failed(
                    reasonBn = REASON_INIT_FAILED_BN,
                    detail = "create_exception_${e::class.java.simpleName}",
                )
            }

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { record.release() }
                return AudioStartResult.Failed(
                    reasonBn = REASON_INIT_FAILED_BN,
                    detail = "not_initialized",
                )
            }

            val sessionId = record.audioSessionId
            val (createdAec, aecStatus) = attachAec(sessionId)
            val (createdNs, nsStatus) = attachNs(sessionId)
            val (createdAgc, agcStatus) = attachAgc(sessionId)

            try {
                record.startRecording()
            } catch (e: Throwable) {
                runCatching { createdAec?.release() }
                runCatching { createdNs?.release() }
                runCatching { createdAgc?.release() }
                runCatching { record.release() }
                return AudioStartResult.Failed(
                    reasonBn = REASON_MIC_BUSY_BN,
                    detail = "start_recording_exception_${e::class.java.simpleName}",
                )
            }

            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                runCatching { record.stop() }
                runCatching { createdAec?.release() }
                runCatching { createdNs?.release() }
                runCatching { createdAgc?.release() }
                runCatching { record.release() }
                return AudioStartResult.Failed(
                    reasonBn = REASON_MIC_BUSY_BN,
                    detail = "not_recording_state",
                )
            }

            val session = CaptureSessionHandle {
                runCatching { createdAec?.release() }
                runCatching { createdNs?.release() }
                runCatching { createdAgc?.release() }
                runCatching { record.release() }
            }

            audioRecord = record
            activeSession = session

            val thread = Thread(
                {
                    try {
                        runCaptureLoop(session, record, onFrame, onFailure)
                    } finally {
                        session.onCaptureThreadExited()
                    }
                },
                "JarvisAudioCapture",
            ).apply {
                priority = Thread.NORM_PRIORITY + 1
                start()
            }
            captureThread = thread

            return AudioStartResult.Started(
                AudioEffectsStatus(
                    aecStatus = aecStatus,
                    nsStatus = nsStatus,
                    agcStatus = agcStatus,
                ),
            )
        }
    }

    override fun stop() {
        val threadToJoin: Thread?
        val recordToStop: AudioRecord?
        val sessionToStop: CaptureSessionHandle?

        synchronized(lock) {
            sessionToStop = activeSession
            activeSession = null
            recordToStop = audioRecord
            audioRecord = null
            threadToJoin = captureThread
            captureThread = null
        }

        if (sessionToStop != null) {
            sessionToStop.stopAndAwaitJoin {
                runCatching {
                    if (recordToStop?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        recordToStop.stop()
                    }
                }
                if (threadToJoin != null && threadToJoin != Thread.currentThread()) {
                    runCatching { threadToJoin.join(500L) }
                    !threadToJoin.isAlive
                } else {
                    true
                }
            }
        } else {
            runCatching {
                if (recordToStop?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recordToStop.stop()
                }
            }
            if (threadToJoin == null || !threadToJoin.isAlive) {
                runCatching { recordToStop?.release() }
            }
        }
    }

    private fun runCaptureLoop(
        session: CaptureSessionHandle,
        record: AudioRecord,
        onFrame: (ShortArray) -> Unit,
        onFailure: (String) -> Unit,
    ) {
        val frame = ShortArray(AudioRecorderConfig.SAMPLES_PER_FRAME)
        var offset = 0
        while (session.isRunning()) {
            val read = try {
                record.read(frame, offset, frame.size - offset)
            } catch (_: Throwable) {
                if (session.isRunning()) {
                    onFailure(REASON_READ_FAILED_BN)
                }
                break
            }
            if (!session.isRunning()) {
                break
            }
            if (read < 0) {
                onFailure(REASON_READ_FAILED_BN)
                break
            }
            if (read == 0) {
                continue
            }
            offset += read
            if (offset == frame.size) {
                if (session.isRunning()) {
                    onFrame(frame.copyOf())
                }
                offset = 0
            }
        }
    }

    private fun attachAec(sessionId: Int): Pair<AcousticEchoCanceler?, EffectStatus> {
        if (!AcousticEchoCanceler.isAvailable()) {
            return null to EffectStatus.UNAVAILABLE
        }
        return runCatching {
            val effect = AcousticEchoCanceler.create(sessionId)
            if (effect == null) {
                null to EffectStatus.UNAVAILABLE
            } else {
                effect.enabled = true
                val status = if (effect.enabled) EffectStatus.ON else EffectStatus.OFF
                effect to status
            }
        }.getOrElse {
            null to EffectStatus.UNAVAILABLE
        }
    }

    private fun attachNs(sessionId: Int): Pair<NoiseSuppressor?, EffectStatus> {
        if (!NoiseSuppressor.isAvailable()) {
            return null to EffectStatus.UNAVAILABLE
        }
        return runCatching {
            val effect = NoiseSuppressor.create(sessionId)
            if (effect == null) {
                null to EffectStatus.UNAVAILABLE
            } else {
                effect.enabled = true
                val status = if (effect.enabled) EffectStatus.ON else EffectStatus.OFF
                effect to status
            }
        }.getOrElse {
            null to EffectStatus.UNAVAILABLE
        }
    }

    private fun attachAgc(sessionId: Int): Pair<AutomaticGainControl?, EffectStatus> {
        if (!AutomaticGainControl.isAvailable()) {
            return null to EffectStatus.UNAVAILABLE
        }
        return runCatching {
            val effect = AutomaticGainControl.create(sessionId)
            if (effect == null) {
                null to EffectStatus.UNAVAILABLE
            } else {
                effect.enabled = true
                val status = if (effect.enabled) EffectStatus.ON else EffectStatus.OFF
                effect to status
            }
        }.getOrElse {
            null to EffectStatus.UNAVAILABLE
        }
    }

    companion object {
        const val REASON_NO_PERMISSION_BN = "মাইক্রোফোনের অনুমতি নেই।"
        const val REASON_ALREADY_RUNNING_BN = "মাইক্রোফোন আগেই চালু আছে।"
        const val REASON_MIC_BUSY_BN = "মাইক্রোফোন এখন ব্যস্ত বা ব্যবহার করা যাচ্ছে না।"
        const val REASON_INIT_FAILED_BN = "মাইক্রোফোন চালু করা যায়নি।"
        const val REASON_READ_FAILED_BN = "মাইক্রোফোন থেকে অডিও পড়া বন্ধ হয়ে গেছে।"
    }
}
