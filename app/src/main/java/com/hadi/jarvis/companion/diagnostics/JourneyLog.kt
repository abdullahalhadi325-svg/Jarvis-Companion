package com.hadi.jarvis.companion.diagnostics

import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

enum class JourneyEventType(val wire: String) {
    DETECTED("detected"),
    DETECTION_OUTCOME("detection_outcome"),
    MISSED("missed"),
    FALSE_WAKE("false_wake"),
    SUPPRESSED_WHILE_NOT_READY("suppressed_while_not_ready"),
    SERVICE_STARTED("service_started"),
    SERVICE_STOPPED("service_stopped"),
    SERVICE_DIED("service_died"),
    BATTERY_START("battery_start"),
    BATTERY_END("battery_end"),
    THRESHOLD_CHANGED("threshold_changed"),
    ENVIRONMENT_CHANGED("environment_changed"),
    SESSION_STARTED("session_started"),
    ;

    companion object {
        fun fromWire(value: String): JourneyEventType? =
            entries.firstOrNull { it.wire == value }
    }
}

enum class WakeSessionMode(val wire: String, val label: String) {
    DETECTION_50("detection_50", "Detection 50-call"),
    FALSE_WAKE_WATCH("false_wake_watch", "False-wake watch"),
    BATTERY_RUN("battery_run", "Battery run"),
    THRESHOLD_TUNING("threshold_tuning", "Threshold tuning"),
    ;

    companion object {
        fun fromWire(value: String): WakeSessionMode? =
            entries.firstOrNull { it.wire == value }
    }
}

enum class WakeEnvironment(
    val wire: String,
    val label: String,
    val targetCount: Int,
    val includedInGate: Boolean,
) {
    QUIET_NEAR("quiet-near", "quiet-near (~0.5 m)", 15, true),
    QUIET_1M("quiet-1m", "quiet-1m", 15, true),
    FAR("far", "far (2-3 m)", 10, true),
    NOISY("noisy", "noisy (fan/TV/talk)", 10, true),
    POCKET("pocket", "pocket (excluded)", 0, false),
    ;

    companion object {
        val gateEnvironments: List<WakeEnvironment> =
            entries.filter { it.includedInGate }

        fun fromWire(value: String): WakeEnvironment? =
            entries.firstOrNull { it.wire == value }
    }
}

enum class ColdWarm(val wire: String) {
    COLD("cold"),
    WARM("warm"),
    ;

    companion object {
        fun fromWire(value: String): ColdWarm? =
            entries.firstOrNull { it.wire == value }
    }
}

enum class BatteryRunKind(val wire: String, val label: String) {
    LISTENING_ON("listening_on", "listening-on"),
    LISTENING_OFF("listening_off", "listening-off (baseline)"),
    ;

    companion object {
        fun fromWire(value: String): BatteryRunKind? =
            entries.firstOrNull { it.wire == value }
    }
}

/**
 * Append-only measurement event stored in JSONL.
 * Strictly contains NO audio and NO transcripts.
 */
data class JourneyRecord(
    val eventType: JourneyEventType,
    val monotonicNs: Long,
    val sessionMode: WakeSessionMode? = null,
    val sessionId: String? = null,
    val environment: WakeEnvironment? = null,
    val threshold: Float? = null,
    val score: Float? = null,
    val coldWarm: ColdWarm? = null,
    val tKwsCallbackNs: Long? = null,
    val tOrbFirstFrameNs: Long? = null,
    val tListeningReadyNs: Long? = null,
    val orbShown: Boolean? = null,
    val orbNotShownReason: String? = null,
    val screenOn: Boolean? = null,
    val charging: Boolean? = null,
    val batteryPercent: Float? = null,
    val batteryTempC: Float? = null,
    val chargeCounterUah: Long? = null,
    val thermalStatus: String? = null,
    val modelLoadMs: Double? = null,
    val batteryRunKind: BatteryRunKind? = null,
    val nearMissLabel: Boolean? = null,
    val note: String? = null,
) {
    fun toJsonLine(): String = JourneyRecordCodec.encode(this)

    companion object {
        fun fromJsonLine(line: String): JourneyRecord? = JourneyRecordCodec.decode(line)
    }
}

/**
 * Append-only JSONL persistence in app-private storage so 2-3 hour runs survive process death.
 */
class JourneyLog(
    filesDir: File,
) {
    private val lock = Any()
    private val logDir = File(filesDir, "wake_journey").apply { mkdirs() }
    val logFile = File(logDir, "journey_log.jsonl")

    fun append(record: JourneyRecord) {
        synchronized(lock) {
            logDir.mkdirs()
            val line = record.toJsonLine() + "\n"
            FileOutputStream(logFile, true).use { fos ->
                fos.write(line.toByteArray(StandardCharsets.UTF_8))
                fos.flush()
                runCatching { fos.fd.sync() }
            }
        }
    }

    fun readAll(): List<JourneyRecord> = synchronized(lock) {
        if (!logFile.isFile) return emptyList()
        logFile.readLines(StandardCharsets.UTF_8)
            .mapNotNull { raw ->
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) null else JourneyRecord.fromJsonLine(trimmed)
            }
    }

    fun clear() {
        synchronized(lock) {
            if (logFile.exists()) {
                logFile.delete()
            }
        }
    }
}

internal object JourneyRecordCodec {

    fun encode(r: JourneyRecord): String {
        val sb = StringBuilder(256)
        sb.append('{')
        var first = true
        fun addKey(key: String) {
            if (!first) sb.append(',')
            first = false
            appendJsonString(sb, key)
            sb.append(':')
        }
        fun addString(key: String, value: String?) {
            addKey(key)
            if (value == null) sb.append("null") else appendJsonString(sb, value)
        }
        fun addLong(key: String, value: Long?) {
            addKey(key)
            sb.append(value?.toString() ?: "null")
        }
        fun addFloat(key: String, value: Float?) {
            addKey(key)
            sb.append(if (value != null && value.isFinite()) value.toString() else "null")
        }
        fun addDouble(key: String, value: Double?) {
            addKey(key)
            sb.append(if (value != null && value.isFinite()) value.toString() else "null")
        }
        fun addBool(key: String, value: Boolean?) {
            addKey(key)
            sb.append(value?.toString() ?: "null")
        }

        addString("event_type", r.eventType.wire)
        addLong("monotonic_ns", r.monotonicNs)
        addString("session_mode", r.sessionMode?.wire)
        addString("session_id", r.sessionId)
        addString("environment", r.environment?.wire)
        addFloat("threshold", r.threshold)
        addFloat("score", r.score)
        addString("cold_warm", r.coldWarm?.wire)
        addLong("t_kws_callback", r.tKwsCallbackNs)
        addLong("t_orb_first_frame", r.tOrbFirstFrameNs)
        addLong("t_listening_ready", r.tListeningReadyNs)
        addBool("orb_shown", r.orbShown)
        addString("orb_not_shown_reason", r.orbNotShownReason)
        addBool("screen_on", r.screenOn)
        addBool("charging", r.charging)
        addFloat("battery_percent", r.batteryPercent)
        addFloat("battery_temp_c", r.batteryTempC)
        addLong("charge_counter_uah", r.chargeCounterUah)
        addString("thermal_status", r.thermalStatus)
        addDouble("model_load_ms", r.modelLoadMs)
        addString("battery_run_kind", r.batteryRunKind?.wire)
        addBool("near_miss_label", r.nearMissLabel)
        addString("note", r.note)

        sb.append('}')
        return sb.toString()
    }

    fun decode(line: String): JourneyRecord? {
        val map = runCatching { parseFlatJsonObject(line) }.getOrNull() ?: return null
        val typeWire = map["event_type"] as? String ?: return null
        val eventType = JourneyEventType.fromWire(typeWire) ?: return null
        val monoNs = (map["monotonic_ns"] as? Number)?.toLong() ?: return null

        return JourneyRecord(
            eventType = eventType,
            monotonicNs = monoNs,
            sessionMode = (map["session_mode"] as? String)?.let(WakeSessionMode::fromWire),
            sessionId = map["session_id"] as? String,
            environment = (map["environment"] as? String)?.let(WakeEnvironment::fromWire),
            threshold = (map["threshold"] as? Number)?.toFloat(),
            score = (map["score"] as? Number)?.toFloat(),
            coldWarm = (map["cold_warm"] as? String)?.let(ColdWarm::fromWire),
            tKwsCallbackNs = (map["t_kws_callback"] as? Number)?.toLong(),
            tOrbFirstFrameNs = (map["t_orb_first_frame"] as? Number)?.toLong(),
            tListeningReadyNs = (map["t_listening_ready"] as? Number)?.toLong(),
            orbShown = map["orb_shown"] as? Boolean,
            orbNotShownReason = map["orb_not_shown_reason"] as? String,
            screenOn = map["screen_on"] as? Boolean,
            charging = map["charging"] as? Boolean,
            batteryPercent = (map["battery_percent"] as? Number)?.toFloat(),
            batteryTempC = (map["battery_temp_c"] as? Number)?.toFloat(),
            chargeCounterUah = (map["charge_counter_uah"] as? Number)?.toLong(),
            thermalStatus = map["thermal_status"] as? String,
            modelLoadMs = (map["model_load_ms"] as? Number)?.toDouble(),
            batteryRunKind = (map["battery_run_kind"] as? String)?.let(BatteryRunKind::fromWire),
            nearMissLabel = map["near_miss_label"] as? Boolean,
            note = map["note"] as? String,
        )
    }

    private fun appendJsonString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    private fun parseFlatJsonObject(input: String): Map<String, Any?> {
        val result = LinkedHashMap<String, Any?>()
        var idx = skipWs(input, 0)
        if (idx >= input.length || input[idx] != '{') throw IllegalArgumentException("Expected '{'")
        idx = skipWs(input, idx + 1)
        if (idx < input.length && input[idx] == '}') return result

        while (idx < input.length) {
            val (key, afterKey) = parseJsonString(input, idx)
            idx = skipWs(input, afterKey)
            if (idx >= input.length || input[idx] != ':') throw IllegalArgumentException("Expected ':'")
            idx = skipWs(input, idx + 1)
            val (value, afterVal) = parseJsonValue(input, idx)
            result[key] = value
            idx = skipWs(input, afterVal)
            if (idx < input.length && input[idx] == ',') {
                idx = skipWs(input, idx + 1)
                continue
            }
            if (idx < input.length && input[idx] == '}') {
                return result
            }
            throw IllegalArgumentException("Expected ',' or '}'")
        }
        throw IllegalArgumentException("Unterminated JSON object")
    }

    private fun skipWs(s: String, start: Int): Int {
        var i = start
        while (i < s.length && s[i].isWhitespace()) i++
        return i
    }

    private fun parseJsonString(s: String, start: Int): Pair<String, Int> {
        if (start >= s.length || s[start] != '"') throw IllegalArgumentException("Expected string")
        val sb = StringBuilder()
        var i = start + 1
        while (i < s.length) {
            val c = s[i]
            if (c == '"') return sb.toString() to (i + 1)
            if (c == '\\') {
                i++
                if (i >= s.length) throw IllegalArgumentException("Dangling escape")
                when (val esc = s[i]) {
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    '/' -> sb.append('/')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'u' -> {
                        if (i + 4 >= s.length) throw IllegalArgumentException("Short unicode escape")
                        val code = s.substring(i + 1, i + 5).toInt(16)
                        sb.append(code.toChar())
                        i += 4
                    }
                    else -> sb.append(esc)
                }
            } else {
                sb.append(c)
            }
            i++
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun parseJsonValue(s: String, start: Int): Pair<Any?, Int> {
        if (start >= s.length) throw IllegalArgumentException("Unexpected end")
        return when {
            s[start] == '"' -> parseJsonString(s, start)
            s.startsWith("null", start) -> null to (start + 4)
            s.startsWith("true", start) -> true to (start + 4)
            s.startsWith("false", start) -> false to (start + 5)
            else -> {
                var i = start
                while (i < s.length && s[i] != ',' && s[i] != '}' && !s[i].isWhitespace()) i++
                val token = s.substring(start, i)
                val num: Number = if (token.contains('.') || token.contains('e') || token.contains('E')) {
                    token.toDouble()
                } else {
                    token.toLong()
                }
                num to i
            }
        }
    }
}
