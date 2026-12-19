package com.hadi.jarvis.companion.ui

import android.net.Uri
import kotlinx.coroutines.flow.StateFlow

sealed class SpikeModelStatus {
    data object NotDownloaded : SpikeModelStatus()
    data class Downloading(val bytesRead: Long, val totalBytes: Long?) : SpikeModelStatus()
    data object Verifying : SpikeModelStatus()
    data class VerifyingProgress(val progress: Float) : SpikeModelStatus()
    data object Extracting : SpikeModelStatus()
    data class ReadyVerified(val sha256: String) : SpikeModelStatus()
    data class ReadyUnverified(val sha256: String) : SpikeModelStatus()
    data class Failed(val reason: String) : SpikeModelStatus()
}

data class SpikeModelEntryUi(
    val id: String,
    val kind: String,
    val license: String,
    val source: String,
    val hasExpectedSha256: Boolean,
    val status: SpikeModelStatus,
    val sizeBytes: Long? = null,
    val isActive: Boolean = false,
    val isActivating: Boolean = false,
    val isTesting: Boolean = false,
    val testNote: String? = null,
    val testFailed: Boolean = false,
)

data class SpeechSpikeUiState(
    val models: List<SpikeModelEntryUi> = emptyList(),
    val manifestError: String? = null,
    val kwsRunning: Boolean = false,
    val kwsCount: Int = 0,
    val kwsLastDetection: String? = null,
    val kwsError: String? = null,
    val vadSilenceSec: Float = 0.6f,
    val vadSttRunning: Boolean = false,
    val partialTranscript: String = "",
    val finalTranscript: String = "",
    val vadSttError: String? = null,
    val ttsInputText: String = DEFAULT_BENGALI_TTS_SAMPLE,
    val ttsSpeaking: Boolean = false,
    val ttsLastLatencyMs: Double? = null,
    val ttsError: String? = null,
    val logLines: List<String> = emptyList(),
) {
    companion object {
        const val DEFAULT_BENGALI_TTS_SAMPLE = "হ্যালো, আমি জার্ভিস। আজ আপনাকে কীভাবে সাহায্য করতে পারি?"
    }
}

interface SpeechSpikeHost {
    val state: StateFlow<SpeechSpikeUiState>

    fun downloadModel(id: String)
    fun importModel(id: String, uri: Uri)
    fun activateModel(id: String) {}
    fun verifyModel(id: String) {}
    fun cancelModelTask(id: String) {}
    fun deleteModel(id: String) {}
    fun testModel(id: String) {}
    fun downloadCustomModel(targetId: String, url: String, expectedSha256: String?) {}
    fun startKws()
    fun stopKws()
    fun selectVadSilence(seconds: Float)
    fun startVadStt()
    fun stopVadStt()
    fun updateTtsText(text: String)
    fun speakTts()
    fun stopTts()
    fun logMessage(tag: String, message: String)
    fun clearLog()
    fun formattedLogText(): String
    fun onScreenExited()
}

interface SpeechSpikeHostProvider {
    val speechSpikeHost: SpeechSpikeHost
}

