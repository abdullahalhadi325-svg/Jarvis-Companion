package com.hadi.jarvis.companion.models

import android.content.Context

data class ModelManifestEntry(
    val id: String,
    val kind: String,
    val url: String,
    val sizeBytes: Long?,
    val sha256: String?,
    val license: String,
    val source: String,
)

object ModelManifestLoader {
    const val DEFAULT_ASSET_NAME = "model_manifest.json"

    fun loadFromAssets(
        context: Context,
        assetName: String = DEFAULT_ASSET_NAME,
    ): List<ModelManifestEntry> {
        val json = context.assets.open(assetName).bufferedReader().use { it.readText() }
        return parse(json)
    }

    fun parse(jsonText: String): List<ModelManifestEntry> {
        val root = MinimalJsonParser(jsonText).parseValue()
        require(root is List<*>) { "Manifest root must be a JSON array" }
        return root.mapIndexed { index, item ->
            require(item is Map<*, *>) { "Manifest item at index $index must be a JSON object" }
            ModelManifestEntry(
                id = item.requireNonBlankString("id", index),
                kind = item.requireNonBlankString("kind", index),
                url = item.requireNonBlankString("url", index),
                sizeBytes = item.optionalLong("sizeBytes", index),
                sha256 = item.optionalSha256("sha256", index),
                license = item.requireNonBlankString("license", index),
                source = item.requireNonBlankString("source", index),
            )
        }
    }

    private fun Map<*, *>.requireNonBlankString(key: String, index: Int): String {
        val value = this[key] as? String
            ?: throw IllegalArgumentException("Missing or non-string '$key' at index $index")
        require(value.isNotBlank()) { "Blank '$key' at index $index" }
        return value
    }

    private fun Map<*, *>.optionalLong(key: String, index: Int): Long? {
        val raw = this[key] ?: return null
        return when (raw) {
            is Number -> raw.toLong().also {
                require(it >= 0L) { "Negative '$key' at index $index" }
            }
            else -> throw IllegalArgumentException("Invalid '$key' type at index $index")
        }
    }

    private fun Map<*, *>.optionalSha256(key: String, index: Int): String? {
        val raw = this[key] ?: return null
        val hex = raw as? String
            ?: throw IllegalArgumentException("Non-string '$key' at index $index")
        val normalized = hex.trim().lowercase()
        require(normalized.length == 64 && normalized.all { it in '0'..'9' || it in 'a'..'f' }) {
            "Invalid sha256 hex at index $index"
        }
        return normalized
    }
}

private class MinimalJsonParser(private val input: String) {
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

    private fun parseBoolean(): Boolean {
        return if (input.startsWith("true", pos)) {
            pos += 4
            true
        } else if (input.startsWith("false", pos)) {
            pos += 5
            false
        } else {
            throw IllegalArgumentException("Invalid boolean at position $pos")
        }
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
