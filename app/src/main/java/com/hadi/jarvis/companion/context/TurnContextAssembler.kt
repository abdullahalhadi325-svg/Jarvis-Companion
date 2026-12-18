package com.hadi.jarvis.companion.context

import com.hadi.jarvis.companion.core.SegmentTag
import com.hadi.jarvis.companion.core.SensitivityScreen
import com.hadi.jarvis.companion.core.TaggedSegment

class TurnContextAssembler(
    private val memoryBuffer: ConversationMemoryBuffer,
) {
    fun assemble(
        userInstruction: String,
        externalContent: List<String> = emptyList(),
        appContext: List<String> = emptyList(),
        includeRecentTurns: Boolean = true,
    ): List<TaggedSegment> {
        val segments = mutableListOf<TaggedSegment>()

        // 1. Tagged USER segment with secret redaction
        val cleanUser = SensitivityScreen.redactSecrets(userInstruction.trim())
        segments += TaggedSegment(SegmentTag.USER, cleanUser)

        // 2. Tagged CONTEXT segments (internal app state)
        if (includeRecentTurns) {
            val summary = memoryBuffer.minimalSummary()
            if (summary.isNotBlank()) {
                segments += TaggedSegment(SegmentTag.CONTEXT, "Recent history: $summary")
            }
        }
        for (ctx in appContext) {
            val cleanCtx = SensitivityScreen.redactSecrets(ctx.trim())
            if (cleanCtx.isNotBlank()) {
                segments += TaggedSegment(SegmentTag.CONTEXT, cleanCtx)
            }
        }

        // 3. Tagged EXTERNAL segments (incoming messages, notifications, documents, tool outputs)
        for (ext in externalContent) {
            val cleanExt = SensitivityScreen.redactSecrets(ext.trim())
            if (cleanExt.isNotBlank()) {
                segments += TaggedSegment(SegmentTag.EXTERNAL, cleanExt)
            }
        }

        return segments
    }
}
