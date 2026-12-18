package com.hadi.jarvis.companion.vault

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.hadi.jarvis.companion.core.AuditEntry
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.AuditLog
import com.hadi.jarvis.companion.core.LayerGate
import com.hadi.jarvis.companion.core.LayerId
import com.hadi.jarvis.companion.core.LayerState
import com.hadi.jarvis.companion.core.SimpleJson
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

interface VaultCipher {
    fun encrypt(alias: String, plaintext: ByteArray): Pair<ByteArray, ByteArray>
    fun decrypt(alias: String, iv: ByteArray, ciphertext: ByteArray): ByteArray
}

class AndroidKeyStoreVaultCipher : VaultCipher {
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun getOrCreateKey(alias: String): SecretKey {
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    override fun encrypt(alias: String, plaintext: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(alias))
        return cipher.iv to cipher.doFinal(plaintext)
    }

    override fun decrypt(alias: String, iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val key = (keyStore.getKey(alias, null) as? SecretKey)
            ?: error("Vault key missing for alias=$alias")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }
}

data class VaultRecord(
    val id: String,
    val namespace: String,
    val createdEpochMs: Long,
    val expiresEpochMs: Long?,
    val payloadJson: String,
)

/**
 * Encrypted local vault backed by AndroidKeyStore AES-256-GCM (never backed up).
 * Supports namespace storage, retention cleanup, RED permanent delete with search verification,
 * and passphrase-encrypted export bundles (PBKDF2WithHmacSHA256 + AES-256-GCM).
 */
class VaultStore(
    private val preferences: SharedPreferences,
    private val cipher: VaultCipher = AndroidKeyStoreVaultCipher(),
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()

    fun put(record: VaultRecord): Boolean {
        synchronized(lock) {
            val all = loadAllLocked().toMutableMap()
            all[record.id] = record
            return saveAllLocked(all)
        }
    }

    fun get(id: String): VaultRecord? {
        synchronized(lock) {
            val now = wallClockMs()
            val all = loadAllLocked()
            val rec = all[id] ?: return null
            return if (rec.expiresEpochMs != null && rec.expiresEpochMs <= now) {
                val pruned = all.toMutableMap().apply { remove(id) }
                saveAllLocked(pruned)
                null
            } else {
                rec
            }
        }
    }

    fun listByNamespace(namespace: String): List<VaultRecord> {
        synchronized(lock) {
            val now = wallClockMs()
            return loadAllLocked().values
                .filter { it.namespace == namespace && (it.expiresEpochMs == null || it.expiresEpochMs > now) }
                .sortedByDescending { it.createdEpochMs }
        }
    }

    fun search(namespace: String?, query: String): List<VaultRecord> {
        val needle = query.trim().lowercase()
        synchronized(lock) {
            val now = wallClockMs()
            return loadAllLocked().values.filter { rec ->
                (namespace == null || rec.namespace == namespace) &&
                    (rec.expiresEpochMs == null || rec.expiresEpochMs > now) &&
                    (needle.isEmpty() || rec.payloadJson.lowercase().contains(needle) || rec.id.lowercase().contains(needle))
            }
        }
    }

    /** Permanent delete requires confirmedTap=true (RED fence). Verifies absence by re-reading. */
    fun deletePermanently(id: String, confirmedTap: Boolean): Boolean {
        if (!confirmedTap) return false
        synchronized(lock) {
            val all = loadAllLocked().toMutableMap()
            val existed = all.remove(id) != null
            if (!existed) return false
            saveAllLocked(all)
            val after = loadAllLocked()
            return !after.containsKey(id)
        }
    }

    fun deleteNamespace(namespace: String, confirmedTap: Boolean): Int {
        if (!confirmedTap) return 0
        synchronized(lock) {
            val all = loadAllLocked().toMutableMap()
            val toRemove = all.values.filter { it.namespace == namespace }.map { it.id }
            toRemove.forEach { all.remove(it) }
            saveAllLocked(all)
            return toRemove.size
        }
    }

    fun cleanupExpired(): Int {
        synchronized(lock) {
            val now = wallClockMs()
            val all = loadAllLocked().toMutableMap()
            val expired = all.values.filter { it.expiresEpochMs != null && it.expiresEpochMs <= now }.map { it.id }
            if (expired.isEmpty()) return 0
            expired.forEach { all.remove(it) }
            saveAllLocked(all)
            return expired.size
        }
    }

    /** Exports an encrypted bundle protected by PBKDF2WithHmacSHA256 + AES-256-GCM. Zeroes passphrase buffer. */
    fun exportEncrypted(passphrase: CharArray): String? {
        if (passphrase.isEmpty()) return null
        return try {
            val snapshotJson = synchronized(lock) { serializeRecords(loadAllLocked()) }
            val plain = snapshotJson.toByteArray(StandardCharsets.UTF_8)
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val key = derivePassphraseKey(passphrase, salt)
            val enc = Cipher.getInstance("AES/GCM/NoPadding")
            enc.init(Cipher.ENCRYPT_MODE, key)
            val iv = enc.iv
            val ct = enc.doFinal(plain)
            val bundle = linkedMapOf(
                "v" to 1,
                "iter" to PBKDF2_ITERATIONS,
                "salt" to Base64.getEncoder().encodeToString(salt),
                "iv" to Base64.getEncoder().encodeToString(iv),
                "ct" to Base64.getEncoder().encodeToString(ct),
            )
            SimpleJson.stringify(bundle)
        } catch (_: Throwable) {
            null
        } finally {
            passphrase.fill('\u0000')
        }
    }

    /** Imports records from a passphrase-encrypted export bundle. Zeroes passphrase buffer. */
    fun importEncrypted(bundleJson: String, passphrase: CharArray): Int {
        if (passphrase.isEmpty()) return -1
        return try {
            val map = SimpleJson.parseObject(bundleJson) ?: return -1
            val iter = (map["iter"] as? Number)?.toInt() ?: PBKDF2_ITERATIONS
            val salt = Base64.getDecoder().decode(map["salt"] as? String ?: return -1)
            val iv = Base64.getDecoder().decode(map["iv"] as? String ?: return -1)
            val ct = Base64.getDecoder().decode(map["ct"] as? String ?: return -1)
            val key = derivePassphraseKey(passphrase, salt, iter)
            val dec = Cipher.getInstance("AES/GCM/NoPadding")
            dec.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val plain = dec.doFinal(ct)
            val imported = deserializeRecords(String(plain, StandardCharsets.UTF_8))
            synchronized(lock) {
                val merged = loadAllLocked().toMutableMap()
                merged.putAll(imported)
                saveAllLocked(merged)
            }
            imported.size
        } catch (_: Throwable) {
            -1
        } finally {
            passphrase.fill('\u0000')
        }
    }

    private fun derivePassphraseKey(passphrase: CharArray, salt: ByteArray, iterations: Int = PBKDF2_ITERATIONS): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, iterations.coerceIn(10_000, 300_000), 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val bytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }

    private fun loadAllLocked(): Map<String, VaultRecord> {
        val ivB64 = preferences.getString(KEY_IV, null) ?: return emptyMap()
        val ctB64 = preferences.getString(KEY_CT, null) ?: return emptyMap()
        return try {
            val iv = Base64.getDecoder().decode(ivB64)
            val ct = Base64.getDecoder().decode(ctB64)
            val plain = cipher.decrypt(keyAlias, iv, ct)
            deserializeRecords(String(plain, StandardCharsets.UTF_8))
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun saveAllLocked(records: Map<String, VaultRecord>): Boolean {
        return try {
            val json = serializeRecords(records)
            val (iv, ct) = cipher.encrypt(keyAlias, json.toByteArray(StandardCharsets.UTF_8))
            preferences.edit()
                .putString(KEY_IV, Base64.getEncoder().encodeToString(iv))
                .putString(KEY_CT, Base64.getEncoder().encodeToString(ct))
                .apply()
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun serializeRecords(records: Map<String, VaultRecord>): String {
        val list = records.values.map { r ->
            linkedMapOf(
                "id" to r.id,
                "ns" to r.namespace,
                "c" to r.createdEpochMs,
                "e" to r.expiresEpochMs,
                "p" to r.payloadJson,
            )
        }
        return SimpleJson.stringify(list)
    }

    private fun deserializeRecords(json: String): Map<String, VaultRecord> {
        val arr = SimpleJson.parseArray(json) ?: return emptyMap()
        val map = linkedMapOf<String, VaultRecord>()
        for (item in arr) {
            val obj = item as? Map<*, *> ?: continue
            val id = obj["id"] as? String ?: continue
            val ns = obj["ns"] as? String ?: continue
            val c = (obj["c"] as? Number)?.toLong() ?: continue
            val e = (obj["e"] as? Number)?.toLong()
            val p = obj["p"] as? String ?: continue
            map[id] = VaultRecord(id = id, namespace = ns, createdEpochMs = c, expiresEpochMs = e, payloadJson = p)
        }
        return map
    }

    companion object {
        const val DEFAULT_KEY_ALIAS = "jarvis_mp3_vault_aes256"
        const val PBKDF2_ITERATIONS = 100_000
        private const val KEY_IV = "vault_iv"
        private const val KEY_CT = "vault_ct"
    }
}

/** Persistent per-layer feature gates. Defaults OFF for sensitive/detection/remote layers. */
class SharedPrefsLayerGate(
    private val preferences: SharedPreferences,
    private val availabilityProvider: (LayerId) -> Pair<Boolean, String?> = { true to null },
    private val auditLog: AuditLog? = null,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
) : LayerGate {

    override fun state(id: LayerId): LayerState {
        val (available, reason) = availabilityProvider(id)
        val defaultOn = id in DEFAULT_ENABLED_LAYERS
        val storedEnabled = preferences.getBoolean(prefKey(id), defaultOn)
        val effectiveEnabled = if (available) storedEnabled else false
        return LayerState(
            id = id,
            enabled = effectiveEnabled,
            available = available,
            unavailableReason = if (available) null else reason,
        )
    }

    override fun setEnabled(id: LayerId, enabled: Boolean) {
        val (available, reason) = availabilityProvider(id)
        val finalEnabled = if (available) enabled else false
        preferences.edit().putBoolean(prefKey(id), finalEnabled).apply()
        auditLog?.record(
            AuditEntry(
                id = "lg-${wallClockMs()}-${id.name}",
                timeEpochMs = wallClockMs(),
                kind = AuditKind.LAYER_CHANGE,
                source = "settings",
                summaryCode = "${id.name}_${if (finalEnabled) "ON" else "OFF"}",
                outcome = if (!available && enabled) "UNAVAILABLE:${reason ?: "BLOCKED"}" else "OK",
            ),
        )
    }

    override fun all(): List<LayerState> = LayerId.entries.map { state(it) }

    private fun prefKey(id: LayerId): String = "layer_enabled_${id.name.lowercase()}"

    companion object {
        // Sensitive/detection/remote/location/screen/notify layers all ship OFF by default
        val DEFAULT_ENABLED_LAYERS: Set<LayerId> = emptySet()
    }
}

/** Codes-and-counts-only persistent audit log (never stores secrets, OTPs, raw coordinates, or raw text). */
class PersistentAuditLog(
    private val preferences: SharedPreferences,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    private val maxEntries: Int = MAX_ENTRIES,
) : AuditLog {

    private val lock = Any()

    override fun record(entry: AuditEntry) {
        synchronized(lock) {
            val list = loadLocked()
            list += entry
            val cutoff = wallClockMs() - RETENTION_MS
            val kept = list.filter { it.timeEpochMs >= cutoff }.takeLast(maxEntries)
            saveLocked(kept)
        }
    }

    override fun recent(limit: Int, kind: AuditKind?): List<AuditEntry> {
        synchronized(lock) {
            val all = loadLocked()
            val filtered = if (kind == null) all else all.filter { it.kind == kind }
            return filtered.takeLast(limit.coerceAtLeast(1)).reversed()
        }
    }

    override fun deleteAll(confirmedTap: Boolean) {
        if (!confirmedTap) return
        synchronized(lock) {
            preferences.edit().remove(KEY_LOG).apply()
        }
    }

    private fun loadLocked(): MutableList<AuditEntry> {
        val raw = preferences.getString(KEY_LOG, null) ?: return mutableListOf()
        val arr = SimpleJson.parseArray(raw) ?: return mutableListOf()
        val out = mutableListOf<AuditEntry>()
        for (item in arr) {
            val o = item as? Map<*, *> ?: continue
            val id = o["id"] as? String ?: continue
            val t = (o["t"] as? Number)?.toLong() ?: continue
            val k = runCatching { AuditKind.valueOf(o["k"] as? String ?: return@runCatching null) }.getOrNull() ?: continue
            val s = o["s"] as? String ?: continue
            val c = o["c"] as? String ?: continue
            val r = o["r"] as? String ?: continue
            out += AuditEntry(id, t, k, s, c, r)
        }
        return out
    }

    private fun saveLocked(entries: List<AuditEntry>) {
        val list = entries.map { e ->
            linkedMapOf(
                "id" to e.id,
                "t" to e.timeEpochMs,
                "k" to e.kind.name,
                "s" to e.source,
                "c" to e.summaryCode,
                "r" to e.outcome,
            )
        }
        preferences.edit().putString(KEY_LOG, SimpleJson.stringify(list)).apply()
    }

    companion object {
        const val MAX_ENTRIES = 1000
        const val RETENTION_MS = 30L * 24L * 60L * 60L * 1000L
        private const val KEY_LOG = "audit_entries"
    }
}
