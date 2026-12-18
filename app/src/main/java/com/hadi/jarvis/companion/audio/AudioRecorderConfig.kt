package com.hadi.jarvis.companion.audio

// README: single recorder pipeline
class AudioRecorderConfig(
    val sampleRateHz: Int = SAMPLE_RATE_HZ,
    val channelCount: Int = CHANNEL_COUNT,
) {
    init {
        require(sampleRateHz > 0) { "sampleRateHz must be positive" }
        require(channelCount > 0) { "channelCount must be positive" }
    }

    fun samplesPerFrame(frameDurationMs: Int = FRAME_DURATION_MS): Int {
        require(frameDurationMs > 0) { "frameDurationMs must be positive" }
        return (sampleRateHz * channelCount * frameDurationMs) / 1_000
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val CHANNEL_COUNT = 1
        const val FRAME_DURATION_MS = 20
        const val SAMPLES_PER_FRAME = 320
        const val RING_BUFFER_DURATION_MS = 2_000
        const val RING_BUFFER_FRAMES = RING_BUFFER_DURATION_MS / FRAME_DURATION_MS // 100
        const val PRE_ROLL_DURATION_MS = 500
        const val PRE_ROLL_FRAMES = PRE_ROLL_DURATION_MS / FRAME_DURATION_MS // 25
        const val CONSUMER_QUEUE_CAPACITY = 50
        const val MAX_VOICE_LEVEL_EVENTS_PER_SEC = 20
        const val VOICE_LEVEL_MIN_INTERVAL_MS = 1_000L / MAX_VOICE_LEVEL_EVENTS_PER_SEC // 50 ms
    }
}
