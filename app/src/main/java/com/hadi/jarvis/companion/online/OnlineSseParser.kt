package com.hadi.jarvis.companion.online

import com.hadi.jarvis.companion.core.OnlineProvider
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject

sealed class ParsedSseChunk {
    data class TextDelta(val text: String) : ParsedSseChunk()
    data class ToolCallProposal(
        val callId: String,
        val functionName: String,
        val argumentsJson: String,
    ) : ParsedSseChunk()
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

    // Accumulator for tool calls across chunks (OpenAI streaming splits tool arguments)
    private val toolCallAccumulator = mutableMapOf<Int, MutableToolCall>()

    private data class MutableToolCall(
        var id: String = "",
        var name: String = "",
        val argsBuilder: StringBuilder = StringBuilder(),
    )

    fun processBytes(bytes: ByteArray, length: Int): List<ParsedSseChunk> {
        rawByteStream.write(bytes, 0, length)
        val allBytes = rawByteStream.toByteArray()

        // Decode decodable characters into lineBuffer, keeping incomplete multi-byte suffix in rawByteStream
        val byteBuf = ByteBuffer.wrap(allBytes)
        val charBuf = java.nio.CharBuffer.allocate(allBytes.size + 16)

        val result = decoder.decode(byteBuf, charBuf, false)
        charBuf.flip()
        lineBuffer.append(charBuf)

        // Keep remaining undecoded bytes
        val remaining = byteBuf.remaining()
        rawByteStream.reset()
        if (remaining > 0) {
            val unread = ByteArray(remaining)
            byteBuf.get(unread)
            rawByteStream.write(unread)
        }

        val chunks = mutableListOf<ParsedSseChunk>()
        var newlineIdx = lineBuffer.indexOf('\n')
        while (newlineIdx >= 0) {
            val line = lineBuffer.substring(0, newlineIdx).trim()
            lineBuffer.delete(0, newlineIdx + 1)
            if (line.startsWith("data:")) {
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") {
                    chunks += ParsedSseChunk.StreamDone
                } else if (data.isNotEmpty()) {
                    parseDataPayload(data, chunks)
                }
            }
            newlineIdx = lineBuffer.indexOf('\n')
        }
        return chunks
    }

    fun finish(): List<ParsedSseChunk> {
        val chunks = mutableListOf<ParsedSseChunk>()
        // Flush any accumulated tool calls
        for ((_, call) in toolCallAccumulator) {
            if (call.name.isNotEmpty()) {
                chunks += ParsedSseChunk.ToolCallProposal(
                    callId = call.id.ifEmpty { "call_${System.currentTimeMillis()}" },
                    functionName = call.name,
                    argumentsJson = call.argsBuilder.toString(),
                )
            }
        }
        toolCallAccumulator.clear()
        chunks += ParsedSseChunk.StreamDone
        return chunks
    }

    private fun parseDataPayload(data: String, out: MutableList<ParsedSseChunk>) {
        try {
            val json = JSONObject(data)
            when (provider) {
                OnlineProvider.GEMINI -> parseGeminiJson(json, out)
                OnlineProvider.OPENROUTER, OnlineProvider.GROQ -> parseOpenAiJson(json, out)
            }
        } catch (_: Throwable) {
            // Malformed chunk ignored or partial
        }
    }

    private fun parseGeminiJson(json: JSONObject, out: MutableList<ParsedSseChunk>) {
        val candidates = json.optJSONArray("candidates") ?: return
        if (candidates.length() == 0) return
        val firstCandidate = candidates.getJSONObject(0)
        val content = firstCandidate.optJSONObject("content") ?: return
        val parts = content.optJSONArray("parts") ?: return

        for (i in 0 until parts.length()) {
            val part = parts.getJSONObject(i)
            val text = part.optString("text", "")
            if (text.isNotEmpty()) {
                out += ParsedSseChunk.TextDelta(text)
            }
            val funcCall = part.optJSONObject("functionCall")
            if (funcCall != null) {
                val name = funcCall.optString("name", "")
                val args = funcCall.optJSONObject("args")?.toString() ?: "{}"
                if (name.isNotEmpty()) {
                    out += ParsedSseChunk.ToolCallProposal(
                        callId = "gemini_call_${System.currentTimeMillis()}_$i",
                        functionName = name,
                        argumentsJson = args,
                    )
                }
            }
        }
    }

    private fun parseOpenAiJson(json: JSONObject, out: MutableList<ParsedSseChunk>) {
        val choices = json.optJSONArray("choices") ?: return
        if (choices.length() == 0) return
        val firstChoice = choices.getJSONObject(0)
        val delta = firstChoice.optJSONObject("delta") ?: return

        val text = delta.optString("content", "")
        if (text.isNotEmpty()) {
            out += ParsedSseChunk.TextDelta(text)
        }

        val toolCalls = delta.optJSONArray("tool_calls")
        if (toolCalls != null) {
            for (i in 0 until toolCalls.length()) {
                val tc = toolCalls.getJSONObject(i)
                val index = tc.optInt("index", i)
                val call = toolCallAccumulator.getOrPut(index) { MutableToolCall() }

                val id = tc.optString("id", "")
                if (id.isNotEmpty()) call.id = id

                val func = tc.optJSONObject("function")
                if (func != null) {
                    val name = func.optString("name", "")
                    if (name.isNotEmpty()) call.name = name

                    val argsChunk = func.optString("arguments", "")
                    if (argsChunk.isNotEmpty()) {
                        call.argsBuilder.append(argsChunk)
                    }
                }
            }
        }

        val finishReason = firstChoice.optString("finish_reason", "")
        if (finishReason == "tool_calls" || finishReason == "stop") {
            for ((_, call) in toolCallAccumulator) {
                if (call.name.isNotEmpty()) {
                    out += ParsedSseChunk.ToolCallProposal(
                        callId = call.id.ifEmpty { "call_${System.currentTimeMillis()}" },
                        functionName = call.name,
                        argumentsJson = call.argsBuilder.toString(),
                    )
                }
            }
            toolCallAccumulator.clear()
        }
    }
}
