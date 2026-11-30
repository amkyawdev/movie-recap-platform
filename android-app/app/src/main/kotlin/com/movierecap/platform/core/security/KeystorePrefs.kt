package com.movierecap.platform.core.security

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
 * Android-Keystore-backed encrypted storage for secrets the user supplies at
 * runtime (e.g. a Hugging Face token, a provider API key).
 *
 * Tradeoff vs. server-side vault: this keeps the secret on-device only, in an
 * AES-GCM record whose key material never leaves the Android Keystore. That is
 * far better than plaintext/DataStore, but a device compromise still trumps an
 * (unavailable here) server-side proxy that never ships the token to the app.
 * Provider credentials should prefer the worker/backend vault when available;
 * this class is the local fallback for BYO-key providers.
 */
class KeystorePrefs(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun put(key: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        val blob = Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
        prefs.edit().putString(key, blob).apply()
    }

    fun get(key: String): String? {
        val blob = prefs.getString(key, null) ?: return null
        return runCatching {
            val raw = Base64.decode(blob, Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, IV_SIZE)
            val ct = raw.copyOfRange(IV_SIZE, raw.size)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ct), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    fun has(key: String): Boolean = prefs.contains(key)

    private fun secretKey(): SecretKey {
        val existing = (KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) })
            .getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        const val PREFS_NAME = "secure_app_secrets"

        // Secret keys exposed to the app. Provider credentials should prefer a
        // server-side vault; these are the local (device-only) fallback.
        const val HF_TOKEN = "hf_token"
        const val ELEVENLABS_API_KEY = "elevenlabs_api_key"
        const val OPENAI_API_KEY = "openai_api_key"
        const val GEMINI_API_KEY = "gemini_api_key"

        private const val KEY_ALIAS = "movierecap_secrets"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val IV_SIZE = 12
        private const val TAG_BITS = 128
    }
}