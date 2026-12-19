package com.hadi.jarvis.companion.speech

import java.io.File
import java.net.HttpURLConnection
import java.net.URI

internal object PiperTokensHelper {
    private const val KNOWN_BN_PIPER_CONFIG_URL =
        "https://huggingface.co/rhasspy/piper-voices/resolve/main/bn/bn_BD/google/medium/bn_BD-google-medium.onnx.json"

    fun ensureTokensFile(ttsDir: File, ttsModelFile: File): File {
        val existingTokens = ttsDir.walkTopDown()
            .maxDepth(3)
            .firstOrNull { it.isFile && it.name == "tokens.txt" && it.length() > 0L }
        if (existingTokens != null) {
            return existingTokens
        }

        val existingConfigJson = ttsDir.walkTopDown()
            .maxDepth(3)
            .firstOrNull { it.isFile && it.name.endsWith(".onnx.json", ignoreCase = true) && it.length() > 0L }
        if (existingConfigJson != null) {
            return writeTokensFromConfigJson(
                configJsonText = existingConfigJson.readText(Charsets.UTF_8),
                targetDir = ttsModelFile.parentFile ?: ttsDir,
            )
        }

        val sourceUrlFile = File(ttsDir, ".source_url")
        val configUrl = when {
            sourceUrlFile.isFile -> {
                val base = sourceUrlFile.readText(Charsets.UTF_8).trim()
                if (base.isNotEmpty()) "$base.json" else null
            }
            ttsModelFile.name == "bn_BD-google-medium.onnx" -> KNOWN_BN_PIPER_CONFIG_URL
            else -> null
        } ?: throw IllegalStateException(
            "Missing Piper tokens.txt and no .onnx.json config or source URL found in ${ttsDir.name}",
        )

        return fetchAndCacheTokens(ttsDir, ttsModelFile, configUrl)
    }

    /**
     * Offline-safe resolver used during TTS preflight/playback: NEVER performs
     * network I/O. Uses an existing non-empty tokens.txt or converts a local
     * .onnx.json config file if present.
     */
    fun ensureLocalTokensFileOnly(ttsDir: File, ttsModelFile: File): File {
        val existingTokens = ttsDir.walkTopDown()
            .maxDepth(3)
            .firstOrNull { it.isFile && it.name == "tokens.txt" && it.length() > 0L }
        if (existingTokens != null) {
            return existingTokens
        }

        val existingConfigJson = ttsDir.walkTopDown()
            .maxDepth(3)
            .firstOrNull { it.isFile && it.name.endsWith(".onnx.json", ignoreCase = true) && it.length() > 0L }
        if (existingConfigJson != null) {
            return writeTokensFromConfigJson(
                configJsonText = existingConfigJson.readText(Charsets.UTF_8),
                targetDir = ttsModelFile.parentFile ?: ttsDir,
            )
        }

        throw IllegalStateException(
            "Missing Piper tokens.txt and .onnx.json in ${ttsDir.name} — tap Verify while online or re-download.",
        )
    }

    fun fetchAndCacheTokens(ttsDir: File, ttsModelFile: File, configUrl: String): File {
        val configFile = File(ttsModelFile.parentFile ?: ttsDir, "${ttsModelFile.name}.json")
        val partFile = File(configFile.parentFile, "${configFile.name}.part")
        var conn: HttpURLConnection? = null
        try {
            if (partFile.exists()) partFile.delete()
            conn = openFollowingRedirects(configUrl)
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException(
                    "Failed to fetch Piper config from $configUrl: HTTP $code ${conn.responseMessage ?: ""}".trim(),
                )
            }
            val jsonText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            partFile.writeText(jsonText, Charsets.UTF_8)
            if (configFile.exists()) configFile.delete()
            if (!partFile.renameTo(configFile)) {
                partFile.copyTo(configFile, overwrite = true)
                partFile.delete()
            }
            return writeTokensFromConfigJson(
                configJsonText = jsonText,
                targetDir = ttsModelFile.parentFile ?: ttsDir,
            )
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        } finally {
            conn?.disconnect()
        }
    }

    fun writeTokensFromConfigJson(configJsonText: String, targetDir: File): File {
        val tokensContent = buildTokensTxtFromPiperJson(configJsonText)
        val tokensFile = File(targetDir, "tokens.txt")
        val partFile = File(targetDir, "tokens.txt.part")
        partFile.writeText(tokensContent, Charsets.UTF_8)
        if (tokensFile.exists()) tokensFile.delete()
        if (!partFile.renameTo(tokensFile)) {
            partFile.copyTo(tokensFile, overwrite = true)
            partFile.delete()
        }
        return tokensFile
    }

    fun buildTokensTxtFromPiperJson(configJsonText: String): String {
        val root = PiperJsonParser(configJsonText).parseValue() as? Map<*, *>
            ?: throw IllegalArgumentException("Piper config JSON root must be an object")
        val phonemeMap = root["phoneme_id_map"] as? Map<*, *>
            ?: throw IllegalArgumentException("Piper config JSON missing 'phoneme_id_map'")
        if (phonemeMap.isEmpty()) {
            throw IllegalArgumentException("Piper config JSON 'phoneme_id_map' is empty")
        }

        val lines = mutableListOf<String>()
        for ((rawSymbol, rawIds) in phonemeMap) {
            val symbol = rawSymbol as? String ?: continue
            val ids = rawIds as? List<*> ?: continue
            val firstId = (ids.firstOrNull() as? Number)?.toInt() ?: continue
            if (symbol.contains('\n') || symbol.contains('\r')) continue
            lines += "$symbol $firstId"
        }
        if (lines.isEmpty()) {
            throw IllegalArgumentException("No valid phoneme entries found in 'phoneme_id_map'")
        }
        return lines.joinToString(separator = "\n", postfix = "\n")
    }

    private fun openFollowingRedirects(url: String): HttpURLConnection {
        var current = url
        repeat(6) {
            val conn = (URI(current).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "JarvisCompanion-Android")
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("HTTP $code redirect missing Location header from $current")
                }
                current = URI(current).resolve(location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects while fetching $url")
    }
}

private class PiperJsonParser(private val input: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= input.length) throw IllegalArgumentException("Unexpected end of JSON")
        return when (val ch = input[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't', 'f' -> parseBoolean()
            'n' -> parseNull()
            '-', in '0'..'9' -> parseNumber()
            else -> throw IllegalArgumentException("Unexpected character '$ch' at position $pos")
        }
    }

    private fun parseObject(): Map<String, Any?> {
        expect('{')
        skipWhitespace()
        val result = linkedMapOf<String, Any?>()
        if (peek() == '}') {
            pos++
            return result
        }
        while (true) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            expect(':')
            val value = parseValue()
            result[key] = value
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return result
                }
                else -> throw IllegalArgumentException("Expected ',' or '}' at position $pos")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        expect('[')
        skipWhitespace()
        val result = mutableListOf<Any?>()
        if (peek() == ']') {
            pos++
            return result
        }
        while (true) {
            result += parseValue()
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return result
                }
                else -> throw IllegalArgumentException("Expected ',' or ']' at position $pos")
            }
        }
    }

    private fun parseString(): String {
        expect('"')
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= input.length) throw IllegalArgumentException("Unterminated escape")
                    when (val esc = input[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) throw IllegalArgumentException("Invalid unicode escape")
                            val code = input.substring(pos, pos + 4).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("Invalid escape '\\$esc'")
                    }
                }
                else -> sb.append(ch)
            }
        }
        throw IllegalArgumentException("Unterminated JSON string")
    }

    private fun parseBoolean(): Boolean = if (input.startsWith("true", pos)) {
        pos += 4
        true
    } else if (input.startsWith("false", pos)) {
        pos += 5
        false
    } else {
        throw IllegalArgumentException("Invalid boolean at position $pos")
    }

    private fun parseNull(): Any? {
        if (input.startsWith("null", pos)) {
            pos += 4
            return null
        }
        throw IllegalArgumentException("Invalid null at position $pos")
    }

    private fun parseNumber(): Number {
        val start = pos
        if (input[pos] == '-') pos++
        while (pos < input.length && input[pos] in '0'..'9') pos++
        var isDecimal = false
        if (pos < input.length && input[pos] == '.') {
            isDecimal = true
            pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
            isDecimal = true
            pos++
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        val raw = input.substring(start, pos)
        return if (isDecimal) raw.toDouble() else raw.toLong()
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos] in charArrayOf(' ', '\t', '\n', '\r')) {
            pos++
        }
    }

    private fun peek(): Char? = if (pos < input.length) input[pos] else null

    private fun expect(expected: Char) {
        if (pos >= input.length || input[pos] != expected) {
            throw IllegalArgumentException("Expected '$expected' at position $pos")
        }
        pos++
    }
}
