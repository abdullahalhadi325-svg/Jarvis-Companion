package com.hadi.jarvis.companion.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hardware AudioRecord frame source owned exclusively by the audio package.
 * Reads real RECORD_AUDIO permission and real AEC/NS hardware availability.
 */
class AndroidAudioFrameSource(
    private val context: Context,
) : AudioFrameSource {

    private val lock = Any()
    private val closedFlag = AtomicBoolean(true)
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    override fun hasRecordPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun open(
        sampleRateHz: Int,
        channelCount: Int,
        samplesPerFrame: Int,
    ): AudioSourceOpenResult {
        if (!hasRecordPermission()) {
            return AudioSourceOpenResult.Failed(
                kind = AudioSourceFailureKind.PERMISSION_DENIED,
                detail = "RECORD_AUDIO not granted",
            )
        }

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION) {
            return AudioSourceOpenResult.Failed(
                kind = AudioSourceFailureKind.MIC_BUSY,
                detail = "AudioManager mode=$mode",
            )
        }

        val channelConfig = if (channelCount == 1) {
            AudioFormat.CHANNEL_IN_MONO
        } else {
            AudioFormat.CHANNEL_IN_STEREO
        }
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRateHz,
            channelConfig,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            return AudioSourceOpenResult.Failed(
                kind = AudioSourceFailureKind.INIT_FAILED,
                detail = "getMinBufferSize=$minBuf",
            )
        }
        val bufferSizeBytes = maxOf(minBuf, samplesPerFrame * 2 * 8)

        synchronized(lock) {
            releaseLocked()
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRateHz,
                    channelConfig,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSizeBytes,
                )
            } catch (sec: SecurityException) {
                return AudioSourceOpenResult.Failed(
                    kind = AudioSourceFailureKind.PERMISSION_DENIED,
                    detail = sec.message ?: "SecurityException",
                )
            } catch (t: Throwable) {
                return AudioSourceOpenResult.Failed(
                    kind = AudioSourceFailureKind.INIT_FAILED,
                    detail = t.message ?: "AudioRecord ctor failed",
                )
            }

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { record.release() }
                return AudioSourceOpenResult.Failed(
                    kind = AudioSourceFailureKind.INIT_FAILED,
                    detail = "AudioRecord uninitialized",
                )
            }

            val aecStatus = setupAecLocked(record.audioSessionId)
            val nsStatus = setupNsLocked(record.audioSessionId)

            try {
                record.startRecording()
            } catch (t: Throwable) {
                releaseLocked()
                runCatching { record.release() }
                return AudioSourceOpenResult.Failed(
                    kind = AudioSourceFailureKind.MIC_BUSY,
                    detail = t.message ?: "startRecording threw",
                )
            }

            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                releaseLocked()
                runCatching { record.release() }
                return AudioSourceOpenResult.Failed(
                    kind = AudioSourceFailureKind.MIC_BUSY,
                    detail = "AudioRecord did not enter RECORDSTATE_RECORDING",
                )
            }

            audioRecord = record
            closedFlag.set(false)
            return AudioSourceOpenResult.Opened(
                AudioEffectsStatus(
                    echoCanceler = aecStatus,
                    noiseSuppressor = nsStatus,
                ),
            )
        }
    }

    override fun readFrame(outSamples: ShortArray): Int {
        val record = audioRecord ?: return -1
        if (closedFlag.get()) return 0
        var offset = 0
        while (offset < outSamples.size && !closedFlag.get()) {
            val read = record.read(
                outSamples,
                offset,
                outSamples.size - offset,
                AudioRecord.READ_BLOCKING,
            )
            if (read > 0) {
                offset += read
            } else if (read == 0) {
                return 0
            } else {
                return read
            }
        }
        return offset
    }

    override fun close() {
        closedFlag.set(true)
        synchronized(lock) {
            releaseLocked()
        }
    }

    private fun setupAecLocked(sessionId: Int): AudioEffectAvailability {
        if (!AcousticEchoCanceler.isAvailable()) {
            return AudioEffectAvailability.UNAVAILABLE
        }
        return try {
            val aec = AcousticEchoCanceler.create(sessionId)
            if (aec == null) {
                AudioEffectAvailability.UNAVAILABLE
            } else {
                echoCanceler = aec
                aec.enabled = true
                if (aec.enabled) AudioEffectAvailability.ON else AudioEffectAvailability.OFF
            }
        } catch (_: Throwable) {
            AudioEffectAvailability.UNAVAILABLE
        }
    }

    private fun setupNsLocked(sessionId: Int): AudioEffectAvailability {
        if (!NoiseSuppressor.isAvailable()) {
            return AudioEffectAvailability.UNAVAILABLE
        }
        return try {
            val ns = NoiseSuppressor.create(sessionId)
            if (ns == null) {
                AudioEffectAvailability.UNAVAILABLE
            } else {
                noiseSuppressor = ns
                ns.enabled = true
                if (ns.enabled) AudioEffectAvailability.ON else AudioEffectAvailability.OFF
            }
        } catch (_: Throwable) {
            AudioEffectAvailability.UNAVAILABLE
        }
    }

    private fun releaseLocked() {
        echoCanceler?.let { runCatching { it.release() } }
        echoCanceler = null
        noiseSuppressor?.let { runCatching { it.release() } }
        noiseSuppressor = null
        audioRecord?.let { rec ->
            runCatching {
                if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    rec.stop()
                }
            }
            runCatching { rec.release() }
        }
        audioRecord = null
    }
}
