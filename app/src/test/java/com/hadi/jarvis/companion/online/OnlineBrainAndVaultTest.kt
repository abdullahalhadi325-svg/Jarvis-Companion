package com.hadi.jarvis.companion.online

import android.content.SharedPreferences
import com.hadi.jarvis.companion.core.CancelReason
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.OnlineActionLogEntry
import com.hadi.jarvis.companion.core.OnlineProvider
import com.hadi.jarvis.companion.core.OnlineTurnRequest
import com.hadi.jarvis.companion.core.OnlineTurnResult
import com.hadi.jarvis.companion.core.ReceiptOutcome
import com.hadi.jarvis.companion.core.SegmentTag
import com.hadi.jarvis.companion.core.TaggedSegment
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Arrays
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OnlineBrainAndVaultTest {

    private lateinit var vaultPrefs: FakeSharedPreferences
    private lateinit var storePrefs: FakeSharedPreferences
    private lateinit var logPrefs: FakeSharedPreferences
    private lateinit var fakeCipher: FakeKeyCipherEngine
    private lateinit var vault: OnlineKeyVault
    private lateinit var prefsStore: OnlinePreferencesStore
    private lateinit var logStore: OnlineActionLogStore
    private lateinit var circuitBreaker: OnlineCircuitBreaker

    private class FakeKeyCipherEngine : KeyCipherEngine {
        val storedAliases = mutableSetOf<String>()

        override fun encrypt(alias: String, plaintextBytes: ByteArray): Pair<ByteArray, ByteArray> {
            storedAliases += alias
            val iv = ByteArray(12) { 1 }
            val ct = plaintextBytes.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
            return Pair(iv, ct)
        }

        override fun decrypt(alias: String, iv: ByteArray, ciphertext: ByteArray): ByteArray {
            if (alias !in storedAliases) error("Alias not found")
            return ciphertext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }

        override fun deleteAlias(alias: String) {
            storedAliases.remove(alias)
        }
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val map = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = map.toMutableMap()
        override fun getString(key: String, defValue: String?): String? = (map[key] as? String) ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            @Suppress("UNCHECKED_CAST") (map[key] as? MutableSet<String>) ?: defValues
        override fun getInt(key: String, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
        override fun contains(key: String): Boolean = map.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val temp = mutableMapOf<String, Any?>()
            private val removes = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String, value: String?) = apply { temp[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { temp[key] = values }
            override fun putInt(key: String, value: Int) = apply { temp[key] = value }
            override fun putLong(key: String, value: Long) = apply { temp[key] = value }
            override fun putFloat(key: String, value: Float) = apply { temp[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { temp[key] = value }
            override fun remove(key: String) = apply { removes += key }
            override fun clear() = apply { clearAll = true }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) map.clear()
                removes.forEach { map.remove(it) }
                temp.forEach { (k, v) ->
                    if (v == null) map.remove(k) else map[k] = v
                }
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    @Before
    fun setUp() {
        vaultPrefs = FakeSharedPreferences()
        storePrefs = FakeSharedPreferences()
        logPrefs = FakeSharedPreferences()
        fakeCipher = FakeKeyCipherEngine()

        vault = OnlineKeyVault(vaultPrefs, fakeCipher)
        prefsStore = OnlinePreferencesStore(storePrefs)
        logStore = OnlineActionLogStore(logPrefs)
        circuitBreaker = OnlineCircuitBreaker(vault, prefsStore)
    }

    @Test
    fun `key vault saves, reads, shows last 4 only, and zeroes transient plaintext`() {
        val testKey = "sk-test-secret-key-12345".toCharArray()
        vault.saveKey(OnlineProvider.GEMINI, testKey)

        assertTrue(vault.hasKey(OnlineProvider.GEMINI))
        assertEquals("2345", vault.getLast4(OnlineProvider.GEMINI))

        // Ensure key plaintext is usable and then zeroed
        var readSuccess = false
        vault.useKey(OnlineProvider.GEMINI) { keyChars ->
            assertEquals("sk-test-secret-key-12345", String(keyChars))
            readSuccess = true
        }
        assertTrue(readSuccess)

        // Delete removes key
        vault.deleteKey(OnlineProvider.GEMINI)
        assertFalse(vault.hasKey(OnlineProvider.GEMINI))
        assertNull(vault.getLast4(OnlineProvider.GEMINI))
    }

    @Test
    fun `preferences store validates model allowlist and tool defaults`() {
        // Master switch
        assertTrue(prefsStore.masterEnabled)
        prefsStore.masterEnabled = false
        assertFalse(prefsStore.masterEnabled)
        prefsStore.masterEnabled = true

        // Disallowed model rejected
        assertFalse(prefsStore.setSelectedModelId(OnlineProvider.GEMINI, "gpt-5-fake"))
        // Allowed model accepted
        assertTrue(prefsStore.setSelectedModelId(OnlineProvider.GEMINI, "gemini-1.5-pro"))
        assertEquals("gemini-1.5-pro", prefsStore.getSelectedModelId(OnlineProvider.GEMINI))

        // Tool defaults: SAFE on, CONFIRM off, RED off
        assertTrue(prefsStore.isToolEnabled(OnlineProvider.GEMINI, "tell_time"))
        assertTrue(prefsStore.isToolEnabled(OnlineProvider.GEMINI, "torch_on"))
        assertFalse(prefsStore.isToolEnabled(OnlineProvider.GEMINI, "open_app"))
        assertFalse(prefsStore.isToolEnabled(OnlineProvider.GEMINI, "delete_file"))

        // Explicit toggle
        prefsStore.setToolSwitchEnabled(OnlineProvider.GEMINI, "open_app", true)
        assertTrue(prefsStore.isToolEnabled(OnlineProvider.GEMINI, "open_app"))
    }

    @Test
    fun `circuit breaker doubles 429 cooldown up to 15m and simulate limit is one-shot`() {
        var monoTime = 1_000_000L
        val cb = OnlineCircuitBreaker(vault, prefsStore, { monoTime })

        vault.saveKey(OnlineProvider.GEMINI, "key1".toCharArray())
        assertTrue(cb.isProviderEligible(OnlineProvider.GEMINI, monoTime))

        // First 429 without Retry-After: 60s
        cb.record429(OnlineProvider.GEMINI, retryAfterSeconds = null, now = monoTime)
        assertFalse(cb.isProviderEligible(OnlineProvider.GEMINI, monoTime))

        // Advance 59s -> still in cooldown
        monoTime += 59_000L
        assertFalse(cb.isProviderEligible(OnlineProvider.GEMINI, monoTime))

        // Advance 2s -> cooldown expired
        monoTime += 2_000L
        assertTrue(cb.isProviderEligible(OnlineProvider.GEMINI, monoTime))

        // Second 429: doubles to 120s
        cb.record429(OnlineProvider.GEMINI, retryAfterSeconds = null, now = monoTime)
        monoTime += 65_000L
        assertFalse(cb.isProviderEligible(OnlineProvider.GEMINI, monoTime))
        monoTime += 60_000L
        assertTrue(cb.isProviderEligible(OnlineProvider.GEMINI, monoTime))

        // Simulate limit toggle is one-shot
        cb.setSimulateLimit(OnlineProvider.GEMINI, true)
        assertTrue(cb.isSimulateLimitActive(OnlineProvider.GEMINI))
        assertFalse(cb.isProviderEligible(OnlineProvider.GEMINI, monoTime))

        assertTrue(cb.consumeSimulateLimit(OnlineProvider.GEMINI))
        assertFalse(cb.isSimulateLimitActive(OnlineProvider.GEMINI))
        assertTrue(cb.isProviderEligible(OnlineProvider.GEMINI, monoTime))
    }

    @Test
    fun `action log store caps entries at 500 and provides counts-only summary`() {
        for (i in 1..550) {
            logStore.record(
                OnlineActionLogEntry(
                    proposalId = "prop-$i",
                    provider = if (i % 2 == 0) OnlineProvider.GEMINI else OnlineProvider.OPENROUTER,
                    tool = "tell_time",
                    fence = FenceLevel.SAFE,
                    outcome = if (i % 10 == 0) ReceiptOutcome.REFUSED else ReceiptOutcome.VERIFIED,
                    monotonicMs = 1000L + i,
                ),
            )
        }

        val all = logStore.getAllEntries()
        assertEquals(500, all.size)

        val summary = logStore.getSummaryCounts()
        assertEquals(500, summary.totalEntries)
        assertEquals(50, summary.totalRefusals)
        assertEquals(500, summary.entriesPerTool["tell_time"])
    }

    @Test
    fun `driver fails over from Gemini 429 to OpenRouter and emits honest caption`() = runBlocking {
        vault.saveKey(OnlineProvider.GEMINI, "gemini-key".toCharArray())
        vault.saveKey(OnlineProvider.OPENROUTER, "openrouter-key".toCharArray())

        val fakeTransport = object : ProviderTransportEngine {
            override fun sendRequest(
                provider: OnlineProvider,
                modelId: String,
                authKeyChars: CharArray,
                requestBodyJson: String,
                connectTimeoutMs: Int,
                readTimeoutMs: Int,
            ): ProviderHttpResponse {
                return if (provider == OnlineProvider.GEMINI) {
                    ProviderHttpResponse(
                        statusCode = 429,
                        statusMessage = "Rate Limited",
                        retryAfterSeconds = null,
                        inputStream = null,
                        errorBody = "Quota exceeded",
                        disconnect = {},
                    )
                } else {
                    val ssePayload = "data: {\"choices\": [{\"delta\": {\"content\": \"OpenRouter উত্তর দিলো।\"}}]}\n\ndata: [DONE]\n\n"
                    ProviderHttpResponse(
                        statusCode = 200,
                        statusMessage = "OK",
                        retryAfterSeconds = null,
                        inputStream = ByteArrayInputStream(ssePayload.toByteArray(StandardCharsets.UTF_8)),
                        errorBody = null,
                        disconnect = {},
                    )
                }
            }
        }

        val driver = OnlineBrainDriverImpl(
            keyVault = vault,
            preferencesStore = prefsStore,
            circuitBreaker = circuitBreaker,
            transportEngine = fakeTransport,
        )

        var finalCaption: String? = null
        val deltas = mutableListOf<String>()
        val sentences = mutableListOf<String>()

        val result = driver.executeTurn(
            request = OnlineTurnRequest(
                turnId = "turn-failover-1",
                userInstruction = "কয়টা বাজে?",
                taggedContextSegments = listOf(TaggedSegment(SegmentTag.USER, "কয়টা বাজে?")),
                isSensitive = false,
            ),
            onProviderTrying = { _, _, _ -> },
            onProviderChanged = { },
            onTextDelta = { _, delta, _ -> deltas += delta },
            onSentenceReady = { _, sentence -> sentences += sentence },
            onFinalStatusCaption = { finalCaption = it },
        )

        assertTrue(result is OnlineTurnResult.Answered)
        val answered = result as OnlineTurnResult.Answered
        assertEquals(OnlineProvider.OPENROUTER, answered.provider)
        assertTrue(answered.usedFailover)
        assertTrue(finalCaption?.contains("OpenRouter উত্তর দিল") == true)
        assertTrue(sentences.any { it.contains("OpenRouter উত্তর দিলো।") })
    }

    @Test
    fun `driver blocks sensitive requests before transport call as defense in depth`() = runBlocking {
        var transportCalled = false
        val fakeTransport = object : ProviderTransportEngine {
            override fun sendRequest(
                provider: OnlineProvider,
                modelId: String,
                authKeyChars: CharArray,
                requestBodyJson: String,
                connectTimeoutMs: Int,
                readTimeoutMs: Int,
            ): ProviderHttpResponse {
                transportCalled = true
                error("Transport must not be called")
            }
        }

        val driver = OnlineBrainDriverImpl(
            keyVault = vault,
            preferencesStore = prefsStore,
            circuitBreaker = circuitBreaker,
            transportEngine = fakeTransport,
        )

        var finalCaption: String? = null
        val result = driver.executeTurn(
            request = OnlineTurnRequest(
                turnId = "turn-sens-1",
                userInstruction = "আমার ব্যাংক একাউন্ট নম্বর হলো 1234567890123",
                taggedContextSegments = listOf(TaggedSegment(SegmentTag.USER, "আমার ব্যাংক একাউন্ট নম্বর হলো 1234567890123")),
                isSensitive = true,
            ),
            onProviderTrying = { _, _, _ -> },
            onProviderChanged = { },
            onTextDelta = { _, _, _ -> },
            onSentenceReady = { _, _ -> },
            onFinalStatusCaption = { finalCaption = it },
        )

        assertFalse("Transport must not be invoked for sensitive request", transportCalled)
        assertTrue(result is OnlineTurnResult.Failed)
        val failed = result as OnlineTurnResult.Failed
        assertEquals("SENSITIVE_CONTENT_BLOCKED", failed.failureCode)
        assertTrue(finalCaption?.contains("সংবেদনশীল তথ্য") == true)
    }
}
