package com.hstech.hsbrowser

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts sensitive local session state (bearer token, user info, cached profile credentials)
 * with an Android Keystore AES-GCM key and transparently migrates legacy plaintext entries.
 */
class SecureStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_V2, Context.MODE_PRIVATE)
    private val legacyPrefs = appContext.getSharedPreferences(PREFS_LEGACY, Context.MODE_PRIVATE)

    fun getString(key: String): String? {
        val stored = prefs.getString(key, null)
        if (stored != null) {
            return decrypt(stored) ?: run {
                prefs.edit().remove(key).apply()
                null
            }
        }
        val legacy = legacyPrefs.getString(key, null) ?: return null
        putString(key, legacy)
        legacyPrefs.edit().remove(key).apply()
        return legacy
    }

    fun putString(key: String, value: String?) {
        if (value == null) {
            remove(key)
            return
        }
        val encoded = encrypt(value)
        if (encoded != null) {
            prefs.edit().putString(key, encoded).apply()
        } else {
            prefs.edit().putString(key, PLAIN_PREFIX + value).apply()
        }
        if (legacyPrefs.contains(key)) {
            legacyPrefs.edit().remove(key).apply()
        }
    }

    fun remove(key: String) {
        prefs.edit().remove(key).apply()
        if (legacyPrefs.contains(key)) {
            legacyPrefs.edit().remove(key).apply()
        }
    }

    private fun encrypt(plain: String): String? = runCatching {
        val key = getOrCreateKey() ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val bodyB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        "$ENC_PREFIX$ivB64:$bodyB64"
    }.getOrNull()

    private fun decrypt(payload: String): String? {
        if (payload.startsWith(PLAIN_PREFIX)) {
            return payload.removePrefix(PLAIN_PREFIX)
        }
        if (!payload.startsWith(ENC_PREFIX)) return null
        return runCatching {
            val parts = payload.removePrefix(ENC_PREFIX).split(":", limit = 2)
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val body = Base64.decode(parts[1], Base64.NO_WRAP)
            val key = getOrCreateKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(body), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        generator.generateKey()
    }.getOrNull()

    companion object {
        private const val PREFS_V2 = "hs_auth_v2"
        private const val PREFS_LEGACY = "hs_auth"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "hs_browser_auth_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val ENC_PREFIX = "enc1:"
        private const val PLAIN_PREFIX = "raw:"
    }
}
