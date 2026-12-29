package com.example.data.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.model.AiProvider
import com.example.data.model.KeySlot
import com.example.data.model.KeySlotSummary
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

    init {
        migrateLegacySingleKeyIfPresent()
    }

    private fun migrateLegacySingleKeyIfPresent() {
        val legacyIv = prefs.getString(LEGACY_PREF_IV, null)
        val legacyCipher = prefs.getString(LEGACY_PREF_CIPHER, null)
        if (legacyIv != null && legacyCipher != null && !hasKey(AiProvider.GEMINI, KeySlot.PRIMARY)) {
            val legacyVerified = prefs.getBoolean(LEGACY_PREF_VERIFIED, false)
            val legacyMasked = prefs.getString(LEGACY_PREF_MASKED, null)
            prefs.edit()
                .putString(ivKey(AiProvider.GEMINI, KeySlot.PRIMARY), legacyIv)
                .putString(cipherKey(AiProvider.GEMINI, KeySlot.PRIMARY), legacyCipher)
                .putBoolean(verifiedKey(AiProvider.GEMINI, KeySlot.PRIMARY), legacyVerified)
                .putString(maskedKey(AiProvider.GEMINI, KeySlot.PRIMARY), legacyMasked)
                .remove(LEGACY_PREF_IV)
                .remove(LEGACY_PREF_CIPHER)
                .remove(LEGACY_PREF_VERIFIED)
                .remove(LEGACY_PREF_MASKED)
                .apply()
        }
    }

    fun saveKey(
        rawKey: String,
        isVerified: Boolean,
        provider: AiProvider = AiProvider.GEMINI,
        slot: KeySlot = KeySlot.PRIMARY,
    ) {
        val cleaned = rawKey.trim()
        require(cleaned.isNotEmpty()) { "API key tidak boleh kosong" }
        val payload = crypto.encrypt(cleaned)
        prefs.edit()
            .putString(ivKey(provider, slot), payload.ivBase64)
            .putString(cipherKey(provider, slot), payload.cipherBase64)
            .putBoolean(verifiedKey(provider, slot), isVerified)
            .putString(maskedKey(provider, slot), maskKey(cleaned))
            .apply()
    }

    fun loadKey(
        provider: AiProvider = AiProvider.GEMINI,
        slot: KeySlot = KeySlot.PRIMARY,
    ): String? {
        val iv = prefs.getString(ivKey(provider, slot), null) ?: return null
        val cipher = prefs.getString(cipherKey(provider, slot), null) ?: return null
        val decrypted = crypto.decrypt(EncryptedPayload(iv, cipher))
        if (decrypted.isNullOrBlank()) {
            clearKey(provider, slot)
            return null
        }
        return decrypted
    }

    fun hasKey(
        provider: AiProvider = AiProvider.GEMINI,
        slot: KeySlot = KeySlot.PRIMARY,
    ): Boolean = prefs.contains(ivKey(provider, slot)) && prefs.contains(cipherKey(provider, slot))

    fun isVerified(
        provider: AiProvider = AiProvider.GEMINI,
        slot: KeySlot = KeySlot.PRIMARY,
    ): Boolean = hasKey(provider, slot) && prefs.getBoolean(verifiedKey(provider, slot), false)

    fun setVerified(
        verified: Boolean,
        provider: AiProvider = AiProvider.GEMINI,
        slot: KeySlot = KeySlot.PRIMARY,
    ) {
        if (!hasKey(provider, slot)) return
        prefs.edit().putBoolean(verifiedKey(provider, slot), verified).apply()
    }

    fun getMaskedPreview(
        provider: AiProvider = AiProvider.GEMINI,
        slot: KeySlot = KeySlot.PRIMARY,
    ): String? = if (hasKey(provider, slot)) prefs.getString(maskedKey(provider, slot), null) else null

    fun clearKey(
        provider: AiProvider = AiProvider.GEMINI,
        slot: KeySlot = KeySlot.PRIMARY,
    ) {
        prefs.edit()
            .remove(ivKey(provider, slot))
            .remove(cipherKey(provider, slot))
            .remove(verifiedKey(provider, slot))
            .remove(maskedKey(provider, slot))
            .apply()

        // Only remove the Keystore master key when no encrypted keys remain in any slot.
        val anyRemaining = AiProvider.entries.any { p ->
            KeySlot.entries.any { s -> hasKey(p, s) }
        }
        if (!anyRemaining) {
            crypto.deleteKey()
        }
    }

    fun allSlotSummaries(): List<KeySlotSummary> =
        AiProvider.entries.flatMap { provider ->
            KeySlot.entries.map { slot ->
                KeySlotSummary(
                    provider = provider,
                    slot = slot,
                    hasKey = hasKey(provider, slot),
                    maskedPreview = getMaskedPreview(provider, slot),
                    isVerified = isVerified(provider, slot),
                )
            }
        }

    fun hasBackupKey(provider: AiProvider, activeSlot: KeySlot): Boolean =
        hasKey(provider, activeSlot.other())

    fun findAlternateFreeProvider(excludeProvider: AiProvider): Pair<AiProvider, KeySlot>? {
        for (provider in AiProvider.entries) {
            if (provider == excludeProvider || !provider.isFreeTier) continue
            for (slot in KeySlot.entries) {
                if (hasKey(provider, slot)) return provider to slot
            }
        }
        return null
    }

    private fun prefix(provider: AiProvider, slot: KeySlot) = "slot_${provider.id}_${slot.id}"
    private fun ivKey(provider: AiProvider, slot: KeySlot) = "${prefix(provider, slot)}_iv"
    private fun cipherKey(provider: AiProvider, slot: KeySlot) = "${prefix(provider, slot)}_cipher"
    private fun verifiedKey(provider: AiProvider, slot: KeySlot) = "${prefix(provider, slot)}_verified"
    private fun maskedKey(provider: AiProvider, slot: KeySlot) = "${prefix(provider, slot)}_masked"

    companion object {
        const val PREFS_NAME = "clipperkit_secure_vault"
        private const val LEGACY_PREF_IV = "key_iv"
        private const val LEGACY_PREF_CIPHER = "key_cipher"
        private const val LEGACY_PREF_VERIFIED = "key_verified"
        private const val LEGACY_PREF_MASKED = "key_masked"

        fun create(context: Context): ApiKeyVault {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return ApiKeyVault(prefs)
        }

        fun maskKey(raw: String): String {
            val clean = raw.trim()
            if (clean.length <= 7) return "••••"
            return "${clean.take(4)}...${clean.takeLast(3)}"
        }
    }
}
