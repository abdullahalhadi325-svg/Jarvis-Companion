package com.hadi.jarvis.companion.speech

// README: sherpa-onnx wake/STT/TTS
class SpeechPipelineProfile(
    val wakeWordEnabled: Boolean = false,
    val sttEnabled: Boolean = false,
    val ttsEnabled: Boolean = false,
) {
    enum class Capability {
        WAKE,
        STT,
        TTS,
    }

    fun enabledCapabilities(): Set<Capability> = buildSet {
        if (wakeWordEnabled) add(Capability.WAKE)
        if (sttEnabled) add(Capability.STT)
        if (ttsEnabled) add(Capability.TTS)
    }
}
