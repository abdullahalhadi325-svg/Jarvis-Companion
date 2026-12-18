package com.hadi.jarvis.companion.online

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.hadi.jarvis.companion.core.OnlineProvider
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface KeyCipherEngine {
    fun encrypt(alias: String, plaintextBytes: ByteArray): Pair<ByteArray, ByteArray>
    fun decrypt(alias: String, iv: ByteArray, ciphertext: ByteArray): ByteArray
    fun deleteAlias(alias: String)
}

class AndroidKeyStoreCipherEngine : KeyCipherEngine {
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun getOrCreateKey(alias: String): SecretKey {
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore",
        )
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    override fun encrypt(alias: String, plaintextBytes: ByteArray): Pair<ByteArray, ByteArray> {
        val secretKey = getOrCreateKey(alias)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintextBytes)
        return Pair(iv, ciphertext)
    }

    override fun decrypt(alias: String, iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val secretKey = (keyStore.getKey(alias, null) as? SecretKey)
            ?: error("KeyStore alias '$alias' not found")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(128, iv)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
        return cipher.doFinal(ciphertext)
    }

    override fun deleteAlias(alias: String) {
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
    }
}

class OnlineKeyVault(
    private val preferences: SharedPreferences,
    private val cipherEngine: KeyCipherEngine = AndroidKeyStoreCipherEngine(),
) {
    constructor(context: Context, cipherEngine: KeyCipherEngine = AndroidKeyStoreCipherEngine()) :
        this(context.getSharedPreferences("jarvis_online_vault", Context.MODE_PRIVATE), cipherEngine)

    private fun aliasFor(provider: OnlineProvider): String = "jarvis_vault_${provider.name.lowercase()}"
    private fun prefKeyIv(provider: OnlineProvider): String = "iv_${provider.name.lowercase()}"
    private fun prefKeyCiphertext(provider: OnlineProvider): String = "ct_${provider.name.lowercase()}"
    private fun prefKeyLast4(provider: OnlineProvider): String = "l4_${provider.name.lowercase()}"

    fun saveKey(provider: OnlineProvider, keyChars: CharArray): Boolean {
        if (keyChars.isEmpty()) return false
        val alias = aliasFor(provider)

        // Convert CharArray to ByteArray using UTF-8 without creating a permanent String
        val byteBuffer = StandardCharsets.UTF_8.encode(CharBuffer.wrap(keyChars))
        val plaintextBytes = ByteArray(byteBuffer.remaining())
        byteBuffer.get(plaintextBytes)

        val last4 = if (keyChars.size >= 4) {
            String(keyChars, keyChars.size - 4, 4)
        } else {
            String(keyChars)
        }

        return try {
            val (iv, ciphertext) = cipherEngine.encrypt(alias, plaintextBytes)
            val ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val ctBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)

            preferences.edit()
                .putString(prefKeyIv(provider), ivBase64)
                .putString(prefKeyCiphertext(provider), ctBase64)
                .putString(prefKeyLast4(provider), last4)
                .apply()
            true
        } catch (_: Throwable) {
            false
        } finally {
            Arrays.fill(plaintextBytes, 0.toByte())
        }
    }

    fun hasKey(provider: OnlineProvider): Boolean {
        val iv = preferences.getString(prefKeyIv(provider), null)
        val ct = preferences.getString(prefKeyCiphertext(provider), null)
        return !iv.isNullOrBlank() && !ct.isNullOrBlank()
    }

    fun getLast4(provider: OnlineProvider): String? {
        if (!hasKey(provider)) return null
        return preferences.getString(prefKeyLast4(provider), null)
    }

    fun deleteKey(provider: OnlineProvider) {
        val alias = aliasFor(provider)
        try {
            cipherEngine.deleteAlias(alias)
        } catch (_: Throwable) {
        }
        preferences.edit()
            .remove(prefKeyIv(provider))
            .remove(prefKeyCiphertext(provider))
            .remove(prefKeyLast4(provider))
            .apply()
    }

    fun <T> useKey(provider: OnlineProvider, block: (CharArray) -> T): T? {
        val ivBase64 = preferences.getString(prefKeyIv(provider), null) ?: return null
        val ctBase64 = preferences.getString(prefKeyCiphertext(provider), null) ?: return null

        val iv = try {
            Base64.decode(ivBase64, Base64.NO_WRAP)
        } catch (_: Throwable) {
            return null
        }
        val ct = try {
            Base64.decode(ctBase64, Base64.NO_WRAP)
        } catch (_: Throwable) {
            return null
        }

        val alias = aliasFor(provider)
        val plaintextBytes = try {
            cipherEngine.decrypt(alias, iv, ct)
        } catch (_: Throwable) {
            return null
        }

        val charBuffer = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(plaintextBytes))
        val keyChars = CharArray(charBuffer.remaining())
        charBuffer.get(keyChars)

        return try {
            block(keyChars)
        } finally {
            Arrays.fill(plaintextBytes, 0.toByte())
            Arrays.fill(keyChars, '0')
        }
    }
}
