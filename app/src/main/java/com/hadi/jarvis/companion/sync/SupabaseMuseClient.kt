package com.hadi.jarvis.companion.sync

import com.hadi.jarvis.companion.core.SimpleJson
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MusePairingConfig(
    val endpointUrl: String,
    val deviceId: String,
    val deviceToken: String,
    val pairedAtMs: Long,
)

data class MuseRemoteCommand(
    val commandId: String,
    val tool: String,
    val params: Map<String, String>,
    val issuedAtMs: Long,
)

sealed class MuseSyncResult<out T> {
    data class Ok<T>(val value: T) : MuseSyncResult<T>()
    data class NotPaired(val message: String = "Not paired to Supabase/Muse backend") : MuseSyncResult<Nothing>()
    data class Error(val message: String) : MuseSyncResult<Nothing>()
}

/**
 * Pure Kotlin validation & payload builder for Supabase jarvis-backend / Edge Function jarvis-api.
 * Enforces zero hardcoded URLs/tokens and strictly rejects malformed commands.
 */
object MuseCommandFence {
    private val RED_MARKERS = listOf(
        "delete", "remove", "wipe", "payment", "pay", "money", "transfer", "bkash", "nagad", "send_sms", "call",
    )

    fun requiresOwnerTapApproval(toolName: String): Boolean {
        val lower = toolName.lowercase()
        return RED_MARKERS.any { lower.contains(it) }
    }

    fun isValidEndpointUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.startsWith("https://", ignoreCase = true) && trimmed.length >= 12 && !trimmed.contains(' ')
    }

    fun parseCommandJson(rawJson: String): MuseRemoteCommand? {
        val obj = runCatching { SimpleJson.parseObject(rawJson) }.getOrNull() ?: return null
        val id = obj["command_id"]?.toString()?.trim().orEmpty()
        val tool = obj["tool"]?.toString()?.trim().orEmpty()
        if (id.isBlank() || tool.isBlank()) return null
        val rawParams = obj["params"] as? Map<*, *>
        val params = buildMap<String, String> {
            rawParams?.forEach { (k, v) ->
                if (k != null && v != null) put(k.toString(), v.toString())
            }
        }
        val issuedAt = (obj["issued_at_ms"] as? Number)?.toLong() ?: System.currentTimeMillis()
        return MuseRemoteCommand(
            commandId = id,
            tool = tool,
            params = params,
            issuedAtMs = issuedAt,
        )
    }

    fun buildHeartbeatPayload(
        deviceId: String,
        batteryPct: Int,
        freeMb: Long,
        activeBrain: String,
        appVersion: String,
    ): String {
        return SimpleJson.stringify(
            linkedMapOf<String, Any?>(
                "action" to "heartbeat",
                "device_id" to deviceId,
                "battery_pct" to batteryPct,
                "free_mb" to freeMb,
                "active_brain" to activeBrain,
                "app_version" to appVersion,
                "timestamp_ms" to System.currentTimeMillis(),
            ),
        )
    }
}

/**
 * Optional Supabase/Muse oversight client using plain HttpURLConnection.
 * Zero hardcoded URLs, API keys, or tokens — everything is provided by the owner during pairing.
 * Remote commands are NEVER auto-executed directly; callers must route them through ToolExecutor fences.
 */
class SupabaseMuseClient {

    suspend fun pairWithCode(
        endpointUrl: String,
        pairingCode: String,
        deviceLabel: String,
    ): MuseSyncResult<MusePairingConfig> = withContext(Dispatchers.IO) {
        val cleanUrl = endpointUrl.trim().trimEnd('/')
        val cleanCode = pairingCode.trim()
        if (!MuseCommandFence.isValidEndpointUrl(cleanUrl)) {
            return@withContext MuseSyncResult.Error("Endpoint URL must start with https://")
        }
        if (cleanCode.length < 4) {
            return@withContext MuseSyncResult.Error("Pairing code is too short")
        }
        val payload = SimpleJson.stringify(
            linkedMapOf<String, Any?>(
                "action" to "pair",
                "pairing_code" to cleanCode,
                "device_label" to deviceLabel.ifBlank { "Jarvis Android" },
            ),
        )
        postJson(cleanUrl, token = null, body = payload).let { res ->
            when (res) {
                is MuseSyncResult.Error -> res
                is MuseSyncResult.NotPaired -> res
                is MuseSyncResult.Ok -> {
                    val obj = runCatching { SimpleJson.parseObject(res.value) }.getOrNull()
                        ?: return@withContext MuseSyncResult.Error("Invalid pairing response JSON")
                    val deviceId = obj["device_id"]?.toString()?.trim().orEmpty()
                    val deviceToken = obj["device_token"]?.toString()?.trim().orEmpty()
                    if (deviceId.isBlank() || deviceToken.isBlank()) {
                        return@withContext MuseSyncResult.Error("Backend did not return device_id and device_token")
                    }
                    MuseSyncResult.Ok(
                        MusePairingConfig(
                            endpointUrl = cleanUrl,
                            deviceId = deviceId,
                            deviceToken = deviceToken,
                            pairedAtMs = System.currentTimeMillis(),
                        ),
                    )
                }
            }
        }
    }

    suspend fun sendHeartbeat(
        config: MusePairingConfig?,
        batteryPct: Int,
        freeMb: Long,
        activeBrain: String,
        appVersion: String,
    ): MuseSyncResult<String> = withContext(Dispatchers.IO) {
        if (config == null) return@withContext MuseSyncResult.NotPaired()
        val payload = MuseCommandFence.buildHeartbeatPayload(
            deviceId = config.deviceId,
            batteryPct = batteryPct,
            freeMb = freeMb,
            activeBrain = activeBrain,
            appVersion = appVersion,
        )
        postJson(config.endpointUrl, config.deviceToken, payload)
    }

    suspend fun uploadReport(
        config: MusePairingConfig?,
        reportText: String,
    ): MuseSyncResult<String> = withContext(Dispatchers.IO) {
        if (config == null) return@withContext MuseSyncResult.NotPaired()
        val payload = SimpleJson.stringify(
            linkedMapOf<String, Any?>(
                "action" to "report",
                "device_id" to config.deviceId,
                "report" to reportText.take(16_000),
                "timestamp_ms" to System.currentTimeMillis(),
            ),
        )
        postJson(config.endpointUrl, config.deviceToken, payload)
    }

    suspend fun pollCommands(
        config: MusePairingConfig?,
    ): MuseSyncResult<List<MuseRemoteCommand>> = withContext(Dispatchers.IO) {
        if (config == null) return@withContext MuseSyncResult.NotPaired()
        val payload = SimpleJson.stringify(
            linkedMapOf<String, Any?>(
                "action" to "poll_commands",
                "device_id" to config.deviceId,
            ),
        )
        when (val res = postJson(config.endpointUrl, config.deviceToken, payload)) {
            is MuseSyncResult.Error -> res
            is MuseSyncResult.NotPaired -> res
            is MuseSyncResult.Ok -> {
                val obj = runCatching { SimpleJson.parseObject(res.value) }.getOrNull()
                    ?: return@withContext MuseSyncResult.Ok(emptyList())
                val list = obj["commands"] as? List<*> ?: return@withContext MuseSyncResult.Ok(emptyList())
                val parsed = list.mapNotNull { item ->
                    val map = item as? Map<*, *> ?: return@mapNotNull null
                    val id = map["command_id"]?.toString()?.trim().orEmpty()
                    val tool = map["tool"]?.toString()?.trim().orEmpty()
                    if (id.isBlank() || tool.isBlank()) return@mapNotNull null
                    val paramsMap = (map["params"] as? Map<*, *>)?.entries
                        ?.filter { it.key != null && it.value != null }
                        ?.associate { it.key.toString() to it.value.toString() }
                        ?: emptyMap()
                    MuseRemoteCommand(
                        commandId = id,
                        tool = tool,
                        params = paramsMap,
                        issuedAtMs = (map["issued_at_ms"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    )
                }
                MuseSyncResult.Ok(parsed)
            }
        }
    }

    private fun postJson(
        endpointUrl: String,
        token: String?,
        body: String,
    ): MuseSyncResult<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URI(endpointUrl).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 12_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("User-Agent", "JarvisCompanion-Android")
                if (!token.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code in 200..299) {
                MuseSyncResult.Ok(responseText)
            } else {
                MuseSyncResult.Error("HTTP $code: ${responseText.take(180)}")
            }
        } catch (t: Throwable) {
            MuseSyncResult.Error(t.message ?: t::class.java.simpleName)
        } finally {
            conn?.disconnect()
        }
    }
}
