package com.hadi.jarvis.companion.ui

enum class ModelActionKind {
    NONE,
    DOWNLOAD,
    RETRY,
}

enum class ModelRowTone {
    NEUTRAL,
    ACTIVE,
    VERIFIED,
    UNVERIFIED,
    ERROR,
}

data class ModelRowPresentation(
    val id: String,
    val displayName: String,
    val roleLabel: String,
    val sizeLabel: String?,
    val stateLabel: String,
    val tone: ModelRowTone,
    val isBusy: Boolean,
    val determinateProgress: Float?,
    val actionLabel: String?,
    val actionKind: ModelActionKind,
    val showImportAction: Boolean,
    val isReady: Boolean = false,
    val isActive: Boolean = false,
    val showVerifyAction: Boolean = false,
    val isActivating: Boolean = false,
    val isTesting: Boolean = false,
    val testNote: String? = null,
    val testFailed: Boolean = false,
)

object ModelsPresentation {

    fun displayNameFor(entry: SpikeModelEntryUi): String = when (entry.id) {
        "kws-gigaspeech" -> "Wake Word (Jarvis)"
        "vad-silero" -> "Voice Detection (Silero)"
        "stt-bn-zipformer" -> "Bangla Speech Recognition"
        "tts-bn-piper" -> "Bangla Voice (Piper)"
        "tts-espeak-data" -> "Pronunciation Data (eSpeak)"
        "qwen3-0.6b-q4_0" -> "SLM Router (Qwen3-0.6B Q4_0)"
        "qwen3-1.7b-q4_k_m" -> "Local LLM (Qwen3-1.7B Q4_K_M)"
        else -> entry.id
    }

    fun roleFor(kind: String): String = when (kind) {
        "kws" -> "Wake word"
        "vad" -> "Voice detection"
        "stt" -> "Bangla listening"
        "tts" -> "Bangla speaking"
        "tts-data" -> "Speech phoneme data"
        "slm-router" -> "SLM routing only"
        "local-llm" -> "Offline conversation & summaries"
        else -> kind
    }

    fun buildRow(entry: SpikeModelEntryUi): ModelRowPresentation {
        val displayName = displayNameFor(entry)
        val role = roleFor(entry.kind)
        val sizeLabel = entry.sizeBytes?.let(HomePresentation::formatBytes)

        return when (val status = entry.status) {
            SpikeModelStatus.NotDownloaded -> ModelRowPresentation(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeLabel = sizeLabel,
                stateLabel = "Not downloaded",
                tone = ModelRowTone.NEUTRAL,
                isBusy = false,
                determinateProgress = null,
                actionLabel = "Download",
                actionKind = ModelActionKind.DOWNLOAD,
                showImportAction = true,
            )

            is SpikeModelStatus.Downloading -> {
                val readText = HomePresentation.formatBytes(status.bytesRead)
                val total = status.totalBytes?.takeIf { it > 0L }
                val progress = total?.let { (status.bytesRead.toFloat() / it.toFloat()).coerceIn(0f, 1f) }
                val stateText = if (total != null) {
                    "Downloading · $readText / ${HomePresentation.formatBytes(total)}"
                } else {
                    "Downloading · $readText"
                }
                ModelRowPresentation(
                    id = entry.id,
                    displayName = displayName,
                    roleLabel = role,
                    sizeLabel = sizeLabel,
                    stateLabel = stateText,
                    tone = ModelRowTone.ACTIVE,
                    isBusy = true,
                    determinateProgress = progress,
                    actionLabel = null,
                    actionKind = ModelActionKind.NONE,
                    showImportAction = false,
                )
            }

            SpikeModelStatus.Verifying -> ModelRowPresentation(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeLabel = sizeLabel,
                stateLabel = "Verifying…",
                tone = ModelRowTone.ACTIVE,
                isBusy = true,
                determinateProgress = null,
                actionLabel = null,
                actionKind = ModelActionKind.NONE,
                showImportAction = false,
            )

            is SpikeModelStatus.VerifyingProgress -> {
                val pct = (status.progress.coerceIn(0f, 1f) * 100f).toInt()
                ModelRowPresentation(
                    id = entry.id,
                    displayName = displayName,
                    roleLabel = role,
                    sizeLabel = sizeLabel,
                    stateLabel = "Verifying · $pct%",
                    tone = ModelRowTone.ACTIVE,
                    isBusy = true,
                    determinateProgress = status.progress.coerceIn(0f, 1f),
                    actionLabel = null,
                    actionKind = ModelActionKind.NONE,
                    showImportAction = false,
                )
            }

            SpikeModelStatus.Extracting -> ModelRowPresentation(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeLabel = sizeLabel,
                stateLabel = "Extracting",
                tone = ModelRowTone.ACTIVE,
                isBusy = true,
                determinateProgress = null,
                actionLabel = null,
                actionKind = ModelActionKind.NONE,
                showImportAction = false,
            )

            is SpikeModelStatus.ReadyVerified -> ModelRowPresentation(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeLabel = sizeLabel,
                stateLabel = when {
                    entry.isActivating -> "Activating…"
                    entry.isTesting -> "Testing…"
                    entry.isActive -> "Active — loads on first use · verified"
                    else -> "Ready (verified)"
                },
                tone = ModelRowTone.VERIFIED,
                isBusy = entry.isActivating || entry.isTesting,
                determinateProgress = null,
                actionLabel = null,
                actionKind = ModelActionKind.NONE,
                showImportAction = false,
                isReady = true,
                isActive = entry.isActive,
                showVerifyAction = false,
                isActivating = entry.isActivating,
                isTesting = entry.isTesting,
                testNote = entry.testNote,
                testFailed = entry.testFailed,
            )

            is SpikeModelStatus.ReadyUnverified -> ModelRowPresentation(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeLabel = sizeLabel,
                stateLabel = when {
                    entry.isActivating -> "Activating…"
                    entry.isTesting -> "Testing…"
                    entry.isActive && !entry.hasExpectedSha256 -> "Active — loads on first use · no pinned hash"
                    entry.isActive -> "Active — loads on first use · unverified"
                    !entry.hasExpectedSha256 -> "Ready (no pinned hash)"
                    else -> "Ready (unverified)"
                },
                tone = ModelRowTone.UNVERIFIED,
                isBusy = entry.isActivating || entry.isTesting,
                determinateProgress = null,
                actionLabel = null,
                actionKind = ModelActionKind.NONE,
                showImportAction = true,
                isReady = true,
                isActive = entry.isActive,
                showVerifyAction = true,
                isActivating = entry.isActivating,
                isTesting = entry.isTesting,
                testNote = entry.testNote,
                testFailed = entry.testFailed,
            )

            is SpikeModelStatus.Failed -> ModelRowPresentation(
                id = entry.id,
                displayName = displayName,
                roleLabel = role,
                sizeLabel = sizeLabel,
                stateLabel = "Failed: ${status.reason}",
                tone = ModelRowTone.ERROR,
                isBusy = false,
                determinateProgress = null,
                actionLabel = "Retry",
                actionKind = ModelActionKind.RETRY,
                showImportAction = true,
                testNote = entry.testNote,
                testFailed = true,
            )
        }
    }
}
