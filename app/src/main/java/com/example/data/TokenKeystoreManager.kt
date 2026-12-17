package com.example.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts and decrypts an optional Hugging Face token using Android Keystore (AES-256-GCM).
 * The token is never logged and only sent over HTTPS directly to huggingface.co.
 */
class TokenKeystoreManager(
    private val preferences: WordlyPreferences,
) {
    private val keyStoreAlias = "wordly_hf_token_aes_key"
    private val androidKeyStore = "AndroidKeyStore"
    private val transformation = "AES/GCM/NoPadding"

    @Volatile
    private var tokenCacheLoaded = false

    @Volatile
    private var cachedToken: String? = null

    suspend fun saveToken(rawToken: String) = withContext(Dispatchers.IO) {
        val trimmed = rawToken.trim()
        if (trimmed.isEmpty()) {
            cachedToken = null
            tokenCacheLoaded = true
            preferences.clearEncryptedHfToken()
            return@withContext
        }
        val key = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(transformation)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        cachedToken = trimmed
        tokenCacheLoaded = true
        preferences.saveEncryptedHfToken(encoded)
    }

    suspend fun loadToken(): String? {
        if (tokenCacheLoaded) return cachedToken
        return withContext(Dispatchers.IO) {
            val encoded = preferences.getEncryptedHfTokenOnce()
            if (encoded == null) {
                cachedToken = null
                tokenCacheLoaded = true
                return@withContext null
            }
            val parts = encoded.split(":", limit = 2)
            if (parts.size != 2) {
                cachedToken = null
                tokenCacheLoaded = true
                return@withContext null
            }
            val decoded = runCatching {
                val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
                val key = getOrCreateSecretKey()
                val cipher = Cipher.getInstance(transformation)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            }.getOrNull()
            cachedToken = decoded
            tokenCacheLoaded = true
            decoded
        }
    }

    suspend fun hasToken(): Boolean = preferences.getEncryptedHfTokenOnce() != null

    suspend fun clearToken() {
        cachedToken = null
        tokenCacheLoaded = true
        preferences.clearEncryptedHfToken()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(androidKeyStore).apply { load(null) }
        val existing = keyStore.getKey(keyStoreAlias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, androidKeyStore)
        val spec = KeyGenParameterSpec.Builder(
            keyStoreAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}
