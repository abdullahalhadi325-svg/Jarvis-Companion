package com.hadi.jarvis.companion.audio

enum class EffectStatus {
    UNKNOWN,
    ON,
    OFF,
    UNAVAILABLE,
}

data class AudioEffectsStatus(
    val aecStatus: EffectStatus = EffectStatus.UNKNOWN,
    val nsStatus: EffectStatus = EffectStatus.UNKNOWN,
    val agcStatus: EffectStatus = EffectStatus.UNKNOWN,
)

sealed class AudioStartResult {
    data class Started(val effectsStatus: AudioEffectsStatus) : AudioStartResult()
    data class Failed(val reasonBn: String, val detail: String) : AudioStartResult()
}

interface AudioFrameSource {
    fun hasRecordPermission(): Boolean
    fun start(onFrame: (ShortArray) -> Unit, onFailure: (String) -> Unit): AudioStartResult
    fun stop()
}
