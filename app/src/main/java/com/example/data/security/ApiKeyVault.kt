package com.example.data.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class EncryptedPayload(
    val ivBase64: String,
    val cipherBase64: String,
)

interface VaultCrypto {
    fun encrypt(plainText: String): EncryptedPayload
    fun decrypt(payload: EncryptedPayload): String?
    fun deleteKey()
}

class AndroidKeystoreVaultCrypto(
    private val keyAlias: String = KEY_ALIAS,
) : VaultCrypto {

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    override fun encrypt(plainText: String): EncryptedPayload {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        return EncryptedPayload(
            ivBase64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
            cipherBase64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
        )
    }

    override fun decrypt(payload: EncryptedPayload): String? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val key = keyStore.getKey(keyAlias, null) as? SecretKey ?: return null
            val iv = Base64.decode(payload.ivBase64, Base64.NO_WRAP)
            val cipherBytes = Base64.decode(payload.cipherBase64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    override fun deleteKey() {
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        const val KEY_ALIAS = "clipperkit_gemini_key_v1"
    }
}

class ApiKeyVault(
    private val prefs: SharedPreferences,
    private val crypto: VaultCrypto = AndroidKeystoreVaultCrypto(),
) {

    fun saveKey(rawKey: String, isVerified: Boolean) {
        val cleaned = rawKey.trim()
        require(cleaned.isNotEmpty()) { "API key tidak boleh kosong" }
        val payload = crypto.encrypt(cleaned)
        prefs.edit()
            .putString(PREF_IV, payload.ivBase64)
            .putString(PREF_CIPHER, payload.cipherBase64)
            .putBoolean(PREF_VERIFIED, isVerified)
            .putString(PREF_MASKED_PREVIEW, maskKey(cleaned))
            .apply()
    }

    fun loadKey(): String? {
        val iv = prefs.getString(PREF_IV, null) ?: return null
        val cipher = prefs.getString(PREF_CIPHER, null) ?: return null
        val decrypted = crypto.decrypt(EncryptedPayload(iv, cipher))
        if (decrypted.isNullOrBlank()) {
            // Stored ciphertext can no longer be decrypted (e.g. keystore reset); wipe cleanly.
            clearKey()
            return null
        }
        return decrypted
    }

    fun hasKey(): Boolean =
        prefs.contains(PREF_IV) && prefs.contains(PREF_CIPHER)

    fun isVerified(): Boolean =
        hasKey() && prefs.getBoolean(PREF_VERIFIED, false)

    fun setVerified(verified: Boolean) {
        if (!hasKey()) return
        prefs.edit().putBoolean(PREF_VERIFIED, verified).apply()
    }

    fun getMaskedPreview(): String? =
        if (hasKey()) prefs.getString(PREF_MASKED_PREVIEW, null) else null

    fun clearKey() {
        prefs.edit().clear().apply()
        crypto.deleteKey()
    }

    companion object {
        const val PREFS_NAME = "clipperkit_secure_vault"
        private const val PREF_IV = "key_iv"
        private const val PREF_CIPHER = "key_cipher"
        private const val PREF_VERIFIED = "key_verified"
        private const val PREF_MASKED_PREVIEW = "key_masked"

        fun create(context: Context): ApiKeyVault {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return ApiKeyVault(prefs)
        }

        fun maskKey(raw: String): String {
            val clean = raw.trim()
            if (clean.length <= 8) return "••••"
            return "${clean.take(4)}••••${clean.takeLast(4)}"
        }
    }
}
