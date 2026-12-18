package com.hadi.jarvis.companion.speech

import java.io.File

sealed class KwsEngineEvent {
    data class ModelLoaded(val coldLoad: Boolean, val loadTimeMs: Double) : KwsEngineEvent()
    data class KeywordDetected(val keyword: String, val monotonicMs: Double) : KwsEngineEvent()
    data class Stopped(val reason: String? = null) : KwsEngineEvent()
    data class Failed(val reason: String) : KwsEngineEvent()
}

sealed class VadSttEngineEvent {
    data class ModelsLoaded(
        val vadCold: Boolean,
        val vadLoadMs: Double,
        val sttCold: Boolean,
        val sttLoadMs: Double,
    ) : VadSttEngineEvent()

    data class SpeechStarted(val monotonicMs: Double) : VadSttEngineEvent()
    data class FirstPartial(val monotonicMs: Double) : VadSttEngineEvent()
    data class PartialTranscript(val text: String) : VadSttEngineEvent()
    data class VadEndOfSpeech(val monotonicMs: Double) : VadSttEngineEvent()
    data class FinalTranscript(val text: String, val monotonicMs: Double) : VadSttEngineEvent()
    data class Stopped(val reason: String? = null) : VadSttEngineEvent()
    data class Failed(val reason: String) : VadSttEngineEvent()
}

sealed class TtsEngineEvent {
    data class ModelLoaded(val coldLoad: Boolean, val loadTimeMs: Double) : TtsEngineEvent()
    data class FirstAudioOutput(val timeFromTapMs: Double, val sampleRateHz: Int) : TtsEngineEvent()
    data class Completed(val totalSamples: Int) : TtsEngineEvent()
    data class Stopped(val reason: String? = null) : TtsEngineEvent()
    data class Failed(val reason: String) : TtsEngineEvent()
}

internal interface SpeechSpikeEngine {
    suspend fun startKws(
        modelDir: File,
        onEvent: (KwsEngineEvent) -> Unit,
    )

    suspend fun stopKws()

    suspend fun startVadStt(
        vadDir: File,
        sttDir: File,
        minSilenceDurationSec: Float,
        onEvent: (VadSttEngineEvent) -> Unit,
    )

    suspend fun stopVadStt()

    suspend fun speakTts(
        ttsDir: File,
        espeakDataDir: File,
        text: String,
        onEvent: (TtsEngineEvent) -> Unit,
    )

    suspend fun stopTts()

    fun releaseAll()
}
