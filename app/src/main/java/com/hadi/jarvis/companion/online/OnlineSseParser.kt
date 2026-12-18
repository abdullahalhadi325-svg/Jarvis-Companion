package com.hadi.jarvis.companion.online

import com.hadi.jarvis.companion.core.OnlineProvider
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicLong
import com.hadi.jarvis.companion.core.SimpleJson

sealed class ParsedSseChunk {
    data class TextDelta(val text: String) : ParsedSseChunk()
    data class ToolCallProposal(
        val callId: String,
        val functionName: String,
        val argumentsJson: String,
    ) : ParsedSseChunk()
    data class MalformedStream(val reason: String) : ParsedSseChunk()
    data object StreamDone : ParsedSseChunk()
}

class OnlineSseParser(
    private val provider: OnlineProvider,
) {
    private val lineBuffer = StringBuilder()
    private val rawByteStream = ByteArrayOutputStream()
    private val decoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    private val callSeq = AtomicLong(0L)

    // Accumulator for tool calls across chunks (OpenAI streaming splits tool arguments)
    private val toolCallAccumulator = mutableMapOf<Int, MutableToolCall>()

    private data class MutableToolCall(
        var id: String = "",
        var name: String = "",
        val argsBuilder: StringBuilder = StringBuilder(),
    )

    fun processBytes(bytes: ByteArray, length: Int): List<ParsedSseChunk> {
        if (length <= 0) return emptyList()
        rawByteStream.write(bytes, 0, length)
        val allBytes = rawByteStream.toByteArray()

        // Decode valid UTF-8 characters into lineBuffer, keeping incomplete multi-byte suffix in rawByteStream
        val byteBuf = ByteBuffer.wrap(allBytes)
        val charBuf = CharBuffer.allocate(allBytes.size + 16)

        val result = decoder.decode(byteBuf, charBuf, false)
        charBuf.flip()
        lineBuffer.append(charBuf)

        val chunks = mutableListOf<ParsedSseChunk>()
        if (result.isError) {
            rawByteStream.reset()
            chunks += ParsedSseChunk.MalformedStream("Invalid UTF-8 byte sequence in stream")
            return chunks
        }

        // Keep remaining undecoded bytes (e.g., split multi-byte Bengali character)
        val remaining = byteBuf.remaining()
        rawByteStream.reset()
        if (remaining > 0) {
            val unread = ByteArray(remaining)
            byteBuf.get(unread)
            rawByteStream.write(unread)
        }

        var newlineIdx = lineBuffer.indexOf('\n')
        while (newlineIdx >= 0) {
            val line = lineBuffer.substring(0, newlineIdx).trim()
            lineBuffer.delete(0, newlineIdx + 1)
            processLine(line, chunks)
            newlineIdx = lineBuffer.indexOf('\n')
        }
        return chunks
    }

    fun finish(): List<ParsedSseChunk> {
        val chunks = mutableListOf<ParsedSseChunk>()
        if (rawByteStream.size() > 0) {
            val byteBuf = ByteBuffer.wrap(rawByteStream.toByteArray())
            val charBuf = CharBuffer.allocate(rawByteStream.size() + 16)
            val res = decoder.decode(byteBuf, charBuf, true)
            charBuf.flip()
            lineBuffer.append(charBuf)
            rawByteStream.reset()
            if (res.isError) {
                chunks += ParsedSseChunk.MalformedStream("Truncated UTF-8 sequence at end of stream")
            }
        }
        val leftover = lineBuffer.toString().trim()
        lineBuffer.clear()
        if (leftover.isNotEmpty()) {
            processLine(leftover, chunks)
        }

        for ((_, call) in toolCallAccumulator) {
            if (call.name.isNotEmpty()) {
                chunks += ParsedSseChunk.ToolCallProposal(
                    callId = call.id.ifEmpty { nextCallId("call") },
                    functionName = call.name,
                    argumentsJson = call.argsBuilder.toString(),
                )
            }
        }
        toolCallAccumulator.clear()
        chunks += ParsedSseChunk.StreamDone
        return chunks
    }

    private fun processLine(line: String, out: MutableList<ParsedSseChunk>) {
        if (!line.startsWith("data:")) return
        val data = line.removePrefix("data:").trim()
        if (data == "[DONE]") {
            out += ParsedSseChunk.StreamDone
        } else if (data.isNotEmpty()) {
            parseDataPayload(data, out)
        }
    }

    private fun parseDataPayload(data: String, out: MutableList<ParsedSseChunk>) {
        try {
            val json = SimpleJson.parse(data) as? Map<*, *>
                ?: error("Top-level SSE JSON is not an object")
            when (provider) {
                OnlineProvider.GEMINI -> parseGeminiJson(json, out)
                OnlineProvider.OPENROUTER, OnlineProvider.GROQ -> parseOpenAiJson(json, out)
            }
        } catch (t: Throwable) {
            out += ParsedSseChunk.MalformedStream("Malformed SSE JSON chunk: ${t.message ?: t::class.java.simpleName}")
        }
    }

    private fun parseGeminiJson(json: Map<*, *>, out: MutableList<ParsedSseChunk>) {
        val candidates = json["candidates"] as? List<*> ?: return
        if (candidates.isEmpty()) return
        val firstCandidate = candidates[0] as? Map<*, *> ?: return
        val content = firstCandidate["content"] as? Map<*, *> ?: return
        val parts = content["parts"] as? List<*> ?: return

        for (partAny in parts) {
            val part = partAny as? Map<*, *> ?: continue
            val text = part["text"] as? String ?: ""
            if (text.isNotEmpty()) {
                out += ParsedSseChunk.TextDelta(text)
            }
            val funcCall = part["functionCall"] as? Map<*, *>
            if (funcCall != null) {
                val name = funcCall["name"] as? String ?: ""
                val argsRaw = funcCall["args"]
                val argsJson = when (argsRaw) {
                    null -> "{}"
                    is Map<*, *> -> SimpleJson.stringify(argsRaw)
                    else -> {
                        out += ParsedSseChunk.MalformedStream("Gemini functionCall args is not a JSON object")
                        return
                    }
                }
                if (name.isNotEmpty()) {
                    out += ParsedSseChunk.ToolCallProposal(
                        callId = nextCallId("gemini_call"),
                        functionName = name,
                        argumentsJson = argsJson,
                    )
                }
            }
        }
    }

    private fun parseOpenAiJson(json: Map<*, *>, out: MutableList<ParsedSseChunk>) {
        val choices = json["choices"] as? List<*> ?: return
        if (choices.isEmpty()) return
        val firstChoice = choices[0] as? Map<*, *> ?: return
        val delta = firstChoice["delta"] as? Map<*, *>

        if (delta != null) {
            val text = delta["content"] as? String ?: ""
            if (text.isNotEmpty()) {
                out += ParsedSseChunk.TextDelta(text)
            }

            val toolCalls = delta["tool_calls"] as? List<*>
            if (toolCalls != null) {
                for ((i, tcAny) in toolCalls.withIndex()) {
                    val tc = tcAny as? Map<*, *> ?: continue
                    val index = (tc["index"] as? Number)?.toInt() ?: i
                    val call = toolCallAccumulator.getOrPut(index) { MutableToolCall() }

                    val id = tc["id"] as? String ?: ""
                    if (id.isNotEmpty()) call.id = id

                    val func = tc["function"] as? Map<*, *>
                    if (func != null) {
                        val name = func["name"] as? String ?: ""
                        if (name.isNotEmpty()) call.name = name

                        val argsChunk = func["arguments"] as? String ?: ""
                        if (argsChunk.isNotEmpty()) {
                            call.argsBuilder.append(argsChunk)
                        }
                    }
                }
            }
        }

        val finishReason = firstChoice["finish_reason"] as? String ?: ""
        if (finishReason == "tool_calls" || finishReason == "stop") {
            for ((_, call) in toolCallAccumulator) {
                if (call.name.isNotEmpty()) {
                    out += ParsedSseChunk.ToolCallProposal(
                        callId = call.id.ifEmpty { nextCallId("call") },
                        functionName = call.name,
                        argumentsJson = call.argsBuilder.toString(),
                    )
                }
            }
            toolCallAccumulator.clear()
        }
    }

    private fun nextCallId(prefix: String): String =
        "${prefix}_${provider.name.lowercase()}_${callSeq.incrementAndGet()}"
}
