package com.hadi.jarvis.companion.online

import com.hadi.jarvis.companion.core.OnlineProvider
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.charset.StandardCharsets

data class ProviderHttpResponse(
    val statusCode: Int,
    val statusMessage: String?,
    val retryAfterSeconds: Long?,
    val inputStream: InputStream?,
    val errorBody: String?,
    val disconnect: () -> Unit,
)

interface ProviderTransportEngine {
    fun sendRequest(
        provider: OnlineProvider,
        modelId: String,
        authKeyChars: CharArray,
        requestBodyJson: String,
        connectTimeoutMs: Int = 5_000,
        readTimeoutMs: Int = 15_000,
    ): ProviderHttpResponse
}

class DefaultHttpProviderTransport : ProviderTransportEngine {

    override fun sendRequest(
        provider: OnlineProvider,
        modelId: String,
        authKeyChars: CharArray,
        requestBodyJson: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): ProviderHttpResponse {
        val url = when (provider) {
            OnlineProvider.GEMINI ->
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:streamGenerateContent?alt=sse"

            OnlineProvider.OPENROUTER ->
                "https://openrouter.ai/api/v1/chat/completions"

            OnlineProvider.GROQ ->
                "https://api.groq.com/openai/v1/chat/completions"
        }

        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            doInput = true
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "text/event-stream")

            // Auth headers: never in query string or logged body
            val keyString = String(authKeyChars)
            when (provider) {
                OnlineProvider.GEMINI -> {
                    setRequestProperty("x-goog-api-key", keyString)
                }

                OnlineProvider.OPENROUTER -> {
                    setRequestProperty("Authorization", "Bearer $keyString")
                    setRequestProperty("HTTP-Referer", "https://github.com/abdullahalhadi325-svg/Jarvis-Companion")
                    setRequestProperty("X-Title", "Jarvis Companion")
                }

                OnlineProvider.GROQ -> {
                    setRequestProperty("Authorization", "Bearer $keyString")
                }
            }
        }

        // Send payload
        val bytes = requestBodyJson.toByteArray(StandardCharsets.UTF_8)
        conn.outputStream.use { it.write(bytes) }

        val code = conn.responseCode
        val msg = conn.responseMessage
        val retryAfterHeader = conn.getHeaderField("Retry-After")?.toLongOrNull()

        return if (code in 200..299) {
            ProviderHttpResponse(
                statusCode = code,
                statusMessage = msg,
                retryAfterSeconds = retryAfterHeader,
                inputStream = conn.inputStream,
                errorBody = null,
                disconnect = { conn.disconnect() },
            )
        } else {
            val err = try {
                conn.errorStream?.bufferedReader()?.use { it.readText() }
            } catch (_: Throwable) {
                null
            }
            conn.disconnect()
            ProviderHttpResponse(
                statusCode = code,
                statusMessage = msg,
                retryAfterSeconds = retryAfterHeader,
                inputStream = null,
                errorBody = err,
                disconnect = {},
            )
        }
    }
}
