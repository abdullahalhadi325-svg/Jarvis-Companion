package com.hadi.jarvis.companion

import android.content.SharedPreferences
import com.hadi.jarvis.companion.core.AuditEntry
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.LayerId
import com.hadi.jarvis.companion.orb.OrbEnvelope
import com.hadi.jarvis.companion.vault.PersistentAuditLog
import com.hadi.jarvis.companion.vault.SharedPrefsLayerGate
import com.hadi.jarvis.companion.vault.VaultCipher
import com.hadi.jarvis.companion.vault.VaultRecord
import com.hadi.jarvis.companion.vault.VaultStore
import com.hadi.jarvis.companion.wizard.PermissionWizardCatalog
import com.hadi.jarvis.companion.wizard.WizardStepId
import com.hadi.jarvis.companion.wizard.WizardStepStatus
import com.hadi.jarvis.companion.wizard.WizardSystemStateReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class L30FoundationsTest {

    private class MemoryPrefs : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            @Suppress("UNCHECKED_CAST") (data[key] as? MutableSet<String>) ?: defValues
        override fun getInt(key: String, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removes = mutableSetOf<String>()
            private var clear = false
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { removes += k }
            override fun clear() = apply { clear = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clear) data.clear()
                removes.forEach { data.remove(it) }
                pending.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
            }
        }
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    private class FakeVaultCipher : VaultCipher {
        override fun encrypt(alias: String, plaintext: ByteArray): Pair<ByteArray, ByteArray> {
            val iv = ByteArray(12) { 7 }
            val ct = plaintext.map { (it.toInt() xor 0x3C).toByte() }.toByteArray()
            return iv to ct
        }
        override fun decrypt(alias: String, iv: ByteArray, ciphertext: ByteArray): ByteArray =
            ciphertext.map { (it.toInt() xor 0x3C).toByte() }.toByteArray()
    }

    @Test
    fun `orb envelope hits 80pct attack quickly, stays within scale and glow caps, and stops immediately`() {
        val env = OrbEnvelope()
        // Silence stays zero below noise floor
        val quiet = env.step(0.01f, 1.0 / 60.0)
        assertEquals(0f, quiet.level, 0.0001f)

        // Attack over 40ms (2 frames @ 50Hz / ~2.4 frames @ 60Hz)
        var s = env.step(0.95f, 0.020)
        s = env.step(0.95f, 0.020)
        assertTrue("Expected fast attack >=0.75 in 40ms, got ${s.level}", s.level >= 0.75f)
        assertTrue("Scale peak must stay in 1.00..1.10x", s.scaleMultiplier <= 1.10f)
        assertTrue("Glow peak must stay in 1.00..1.60x", s.glowMultiplier <= 1.60f)

        // Release settles smoothly toward zero within 350ms
        repeat(20) { s = env.step(0f, 0.016) }
        assertTrue("Expected release settle near zero, got ${s.level}", s.level < 0.05f)

        // Stop immediate drops instantaneously
        env.step(1f, 0.05)
        val stopped = env.stopImmediate()
        assertEquals(0f, stopped.level, 0f)
        assertEquals(1f, stopped.scaleMultiplier, 0f)
        assertEquals(1f, stopped.glowMultiplier, 0f)
    }

    @Test
    fun `vault encrypts, enforces RED delete with search check, prunes expiry, and passphrase export roundtrips`() {
        var now = 1_000_000L
        val vault = VaultStore(MemoryPrefs(), FakeVaultCipher(), wallClockMs = { now })

        val rec = VaultRecord("r1", "ledger", now, now + 5_000L, "{\"note\":\"lunch\",\"amount\":150}")
        assertTrue(vault.put(rec))
        assertNotNull(vault.get("r1"))
        assertEquals(1, vault.search("ledger", "lunch").size)

        // Unconfirmed delete refused
        assertFalse(vault.deletePermanently("r1", confirmedTap = false))
        assertNotNull(vault.get("r1"))

        // Passphrase export & import into fresh vault
        val pass = "strong-test-pass".toCharArray()
        val bundle = vault.exportEncrypted(pass)
        assertNotNull(bundle)
        assertTrue("Passphrase array must be zeroed", pass.all { it == '\u0000' })

        val targetVault = VaultStore(MemoryPrefs(), FakeVaultCipher(), wallClockMs = { now })
        val wrongPass = "wrong-pass".toCharArray()
        assertEquals(-1, targetVault.importEncrypted(bundle!!, wrongPass))

        val goodPass = "strong-test-pass".toCharArray()
        assertEquals(1, targetVault.importEncrypted(bundle, goodPass))
        assertEquals(1, targetVault.search("ledger", "lunch").size)

        // Confirmed delete removes record and search returns empty
        assertTrue(vault.deletePermanently("r1", confirmedTap = true))
        assertNull(vault.get("r1"))
        assertTrue(vault.search("ledger", "lunch").isEmpty())

        // Expiry cleanup works
        now += 10_000L
        assertEquals(1, targetVault.cleanupExpired())
        assertNull(targetVault.get("r1"))
    }

    @Test
    fun `layer gate defaults OFF, blocks unavailable layers, and writes audit entries`() {
        val log = PersistentAuditLog(MemoryPrefs())
        val gate = SharedPrefsLayerGate(
            preferences = MemoryPrefs(),
            availabilityProvider = { id ->
                if (id == LayerId.REMOTE_CONTROL) false to "Needs sign-in" else true to null
            },
            auditLog = log,
        )

        gate.all().forEach { assertFalse("All layers default OFF", it.enabled) }
        gate.setEnabled(LayerId.REMOTE_CONTROL, true)
        assertFalse(gate.state(LayerId.REMOTE_CONTROL).enabled)
        assertFalse(gate.state(LayerId.REMOTE_CONTROL).available)

        gate.setEnabled(LayerId.PRAYER, true)
        assertTrue(gate.state(LayerId.PRAYER).enabled)
        assertEquals(2, log.recent(10, AuditKind.LAYER_CHANGE).size)
    }

    @Test
    fun `permission wizard includes Huawei guide and Android 13 restricted settings only when relevant`() {
        val huaweiReader = object : WizardSystemStateReader {
            override fun readStatus(stepId: WizardStepId) = WizardStepStatus.DENIED
            override fun isHuaweiOrHonorDevice() = true
            override fun sdkInt() = 33
        }
        val huaweiIds = PermissionWizardCatalog.evaluate(huaweiReader).map { it.definition.id }
        assertTrue(WizardStepId.HUAWEI_APP_LAUNCH in huaweiIds)
        assertTrue(WizardStepId.ANDROID_13_RESTRICTED in huaweiIds)

        val api29Reader = object : WizardSystemStateReader {
            override fun readStatus(stepId: WizardStepId) = WizardStepStatus.GRANTED
            override fun isHuaweiOrHonorDevice() = false
            override fun sdkInt() = 29
        }
        val api29Ids = PermissionWizardCatalog.evaluate(api29Reader).map { it.definition.id }
        assertFalse(WizardStepId.HUAWEI_APP_LAUNCH in api29Ids)
        assertFalse(WizardStepId.ANDROID_13_RESTRICTED in api29Ids)
    }
}
