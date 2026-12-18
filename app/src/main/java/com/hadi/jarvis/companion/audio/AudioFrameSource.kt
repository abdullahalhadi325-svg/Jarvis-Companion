package com.hadi.jarvis.companion.audio

/**
 * Pure data types and source abstraction for the single audio capture pipeline.
 * Unit tests inject a fake [AudioFrameSource] so no real microphone hardware is required.
 */
data class AudioFrame(
    val samples: ShortArray,
    val sequence: Long,
    val monotonicMs: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioFrame) return false
        return sequence == other.sequence &&
            monotonicMs == other.monotonicMs &&
            samples.contentEquals(other.samples)
    }

    override fun hashCode(): Int {
        var result = samples.contentHashCode()
        result = 31 * result + sequence.hashCode()
        result = 31 * result + monotonicMs.hashCode()
        return result
    }
}

enum class AudioEffectAvailability {
    ON,
    OFF,
    UNAVAILABLE,
}

data class AudioEffectsStatus(
    val echoCanceler: AudioEffectAvailability = AudioEffectAvailability.UNAVAILABLE,
    val noiseSuppressor: AudioEffectAvailability = AudioEffectAvailability.UNAVAILABLE,
)

enum class AudioSourceFailureKind {
    PERMISSION_DENIED,
    MIC_BUSY,
    INIT_FAILED,
    READ_FAILED,
}

sealed class AudioSourceOpenResult {
    data class Opened(val effectsStatus: AudioEffectsStatus) : AudioSourceOpenResult()
    data class Failed(val kind: AudioSourceFailureKind, val detail: String) : AudioSourceOpenResult()
}

interface AudioFrameSource {
    fun hasRecordPermission(): Boolean
    fun open(sampleRateHz: Int, channelCount: Int, samplesPerFrame: Int): AudioSourceOpenResult

    /**
     * Reads [outSamples.size] PCM16 samples into [outSamples].
     * Returns number of samples read, 0 on clean EOF, or negative on read failure.
     */
    fun readFrame(outSamples: ShortArray): Int

    fun close()
}

interface AudioFrameConsumer {
    val id: String
    fun onFrame(frame: AudioFrame)
    fun onDropped(totalDroppedForConsumer: Long) {}
}
