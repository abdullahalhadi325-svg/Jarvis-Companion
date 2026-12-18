package com.hadi.jarvis.companion.document

import com.hadi.jarvis.companion.core.SensitivityScreen

data class PaperCropRegion(
    val leftFrac: Float,
    val topFrac: Float,
    val rightFrac: Float,
    val bottomFrac: Float,
) {
    fun isValid(): Boolean =
        leftFrac in 0f..1f && topFrac in 0f..1f &&
            rightFrac in 0f..1f && bottomFrac in 0f..1f &&
            rightFrac > leftFrac && bottomFrac > topFrac
}

data class PaperIntakeItem(
    val id: String,
    val isImage: Boolean,
    val sharedText: String? = null,
    val crop: PaperCropRegion? = null,
    val retainImageByOwnerChoice: Boolean = false,
)

data class ExtractedFactCandidate(
    val kind: String, // AMOUNT | DATE | PHONE
    val value: String,
    val sourceExcerpt: String,
    val confirmedByOwner: Boolean = false,
)

sealed class PaperReadResult {
    data class NotInstalled(
        val statusUi: String,
        val languageDataStatus: String,
        val captionBn: String,
    ) : PaperReadResult()

    data class TextReady(
        val text: String,
        val summary: String,
        val candidates: List<ExtractedFactCandidate>,
    ) : PaperReadResult()
}

interface PaperOcrEngine {
    val isInstalled: Boolean
    val statusLabel: String
    val languageDataStatus: String
    fun readImage(item: PaperIntakeItem): PaperReadResult
}

/**
 * Binding L3.6 decision: NO OCR dependency installed in Mega Packet 3.
 * Never fabricates text or summaries from images.
 */
class NotInstalledPaperOcrEngine : PaperOcrEngine {
    override val isInstalled: Boolean = false
    override val statusLabel: String = STATUS_NOT_INSTALLED
    override val languageDataStatus: String = LANG_NOT_DOWNLOADED

    override fun readImage(item: PaperIntakeItem): PaperReadResult {
        return PaperReadResult.NotInstalled(
            statusUi = STATUS_NOT_INSTALLED,
            languageDataStatus = LANG_NOT_DOWNLOADED,
            captionBn = "ওসিআর ইঞ্জিন এখনো ইনস্টল করা হয়নি। ছবিটি পড়া সম্ভব নয়।",
        )
    }

    companion object {
        const val STATUS_NOT_INSTALLED = "OCR engine not installed yet"
        const val LANG_NOT_DOWNLOADED = "Language data: not downloaded"
    }
}

/**
 * L3.6 Paper intelligence pipeline.
 * - Image reads and image summaries honestly fail with NotInstalled (zero fabricated text).
 * - Supplied/shared text summarization works via local LLM callback (never SLM).
 * - Extracted dates/amounts/phones require owner confirmation before saving.
 * - Images are NOT retained by default.
 */
class PaperReaderEngine(
    private val ocrEngine: PaperOcrEngine = NotInstalledPaperOcrEngine(),
    private val localSummarizer: ((String) -> String)? = null,
) {
    private val retainedIds = mutableSetOf<String>()

    fun statusLine(): String = ocrEngine.statusLabel
    fun languageStatusLine(): String = ocrEngine.languageDataStatus

    fun read(item: PaperIntakeItem): PaperReadResult {
        if (item.isImage) {
            if (item.retainImageByOwnerChoice) retainedIds += item.id
            return ocrEngine.readImage(item)
        }
        val raw = item.sharedText.orEmpty().trim()
        if (raw.isEmpty()) {
            return PaperReadResult.NotInstalled(
                statusUi = "No text supplied",
                languageDataStatus = ocrEngine.languageDataStatus,
                captionBn = "কোনো লেখা দেওয়া হয়নি।",
            )
        }
        return summarizeSuppliedText(raw)
    }

    fun summarizeSuppliedText(text: String): PaperReadResult {
        val safe = SensitivityScreen.redactSecrets(text.trim())
        val summary = localSummarizer?.invoke(safe) ?: safe.take(200)
        val candidates = extractFacts(safe)
        return PaperReadResult.TextReady(
            text = safe,
            summary = summary,
            candidates = candidates,
        )
    }

    fun isImageRetained(id: String): Boolean = id in retainedIds

    fun confirmedFactsOnly(candidates: List<ExtractedFactCandidate>): List<ExtractedFactCandidate> =
        candidates.filter { it.confirmedByOwner }

    private fun extractFacts(text: String): List<ExtractedFactCandidate> {
        val out = mutableListOf<ExtractedFactCandidate>()
        AMOUNT_REGEX.findAll(text).forEach { m ->
            out += ExtractedFactCandidate("AMOUNT", m.value, excerptAround(text, m.range))
        }
        DATE_REGEX.findAll(text).forEach { m ->
            out += ExtractedFactCandidate("DATE", m.value, excerptAround(text, m.range))
        }
        PHONE_REGEX.findAll(text).forEach { m ->
            out += ExtractedFactCandidate("PHONE", m.value, excerptAround(text, m.range))
        }
        return out
    }

    private fun excerptAround(text: String, range: IntRange): String {
        val start = (range.first - 12).coerceAtLeast(0)
        val end = (range.last + 13).coerceAtMost(text.length)
        return text.substring(start, end).trim()
    }

    companion object {
        private val AMOUNT_REGEX = Regex("""\b\d+(?:[.,]\d+)?\s*(?:BDT|TK|Taka|taka|টাকা)\b""")
        private val DATE_REGEX = Regex("""\b\d{1,2}[/-]\d{1,2}[/-]\d{2,4}\b""")
        private val PHONE_REGEX = Regex("""\b01[3-9]\d{8}\b""")
    }
}
