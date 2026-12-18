package com.hadi.jarvis.companion.audio

// README: single recorder pipeline
class AudioRecorderConfig(
    val sampleRateHz: Int = 16_000,
    val channelCount: Int = 1,
) {
    init {
        require(sampleRateHz > 0) { "sampleRateHz must be positive" }
        require(channelCount > 0) { "channelCount must be positive" }
    }

    fun samplesPerFrame(frameDurationMs: Int): Int {
        require(frameDurationMs > 0) { "frameDurationMs must be positive" }
        return (sampleRateHz * channelCount * frameDurationMs) / 1_000
    }
}
