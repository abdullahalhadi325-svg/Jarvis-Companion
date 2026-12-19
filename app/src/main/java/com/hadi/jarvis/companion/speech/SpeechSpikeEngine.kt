package com.hadi.jarvis.companion.speech

import com.hadi.jarvis.companion.core.EngineId
import com.hadi.jarvis.companion.core.EngineOpResult
import com.hadi.jarvis.companion.core.PcmAudioStats
import java.io.File

sealed class KwsEngineEvent {
    data class ModelLoaded(val coldLoad: Boolean, val loadTimeMs: Double) : KwsEngineEvent()
    data class ListeningStarted(val coldLoad: Boolean, val loadTimeMs: Double) : KwsEngineEvent()
    data class KeywordDetected(
        val keyword: String,
        val monotonicMs: Double,
        val rawNanoTime: Long = 0L,
        val score: Float? = null,
        val scoreNote: String = SCORE_UNAVAILABLE_V1_13_8,
    ) : KwsEngineEvent()

    data class Stopped(val reason: String? = null) : KwsEngineEvent()
    data class Failed(val reason: String) : KwsEngineEvent()

    companion object {
        const val SCORE_UNAVAILABLE_V1_13_8 = "score: unavailable in v1.13.8 API"
        const val DEFAULT_KEYWORDS_THRESHOLD = 0.25f
    }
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
    data class Completed(
        val totalSamples: Int,
        val sampleRateHz: Int = 22_050,
        val peak: Float = 0f,
        val rms: Float = 0f,
    ) : TtsEngineEvent()
    data class Stopped(val reason: String? = null) : TtsEngineEvent()
    data class Failed(val reason: String) : TtsEngineEvent()
}

internal interface SpeechSpikeEngine {
    suspend fun startKws(
        modelDir: File,
        keywordsThreshold: Float = KwsEngineEvent.DEFAULT_KEYWORDS_THRESHOLD,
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

    fun isMicInUse(): Boolean

    fun releaseAll()

    suspend fun playTestTone(freqHz: Float = 440f, durationMs: Int = 600): EngineOpResult<PcmAudioStats> =
        EngineOpResult.Failed("Test tone not implemented")

    suspend fun testSttLoadAndDecode(sttDir: File, vadDir: File? = null): EngineOpResult<String> =
        EngineOpResult.Failed("STT self-test not implemented")

    suspend fun testKwsLoad(kwsDir: File, threshold: Float = KwsEngineEvent.DEFAULT_KEYWORDS_THRESHOLD): EngineOpResult<String> =
        EngineOpResult.Failed("KWS self-test not implemented")

    fun residentEngines(): Set<EngineId> = emptySet()

    fun releaseEngine(engineId: EngineId) {}
}
