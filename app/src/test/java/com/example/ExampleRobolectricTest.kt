package com.example

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AiProvider
import com.example.data.model.KeySlot
import com.example.data.security.ApiKeyVault
import com.example.data.security.EncryptedPayload
import com.example.data.security.VaultCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36]) // Keep pinned to 36; Robolectric 4.16.1 does not support API 37
class ExampleRobolectricTest {

    private fun fakeCrypto(onDelete: () -> Unit = {}): VaultCrypto = object : VaultCrypto {
        override fun encrypt(plainText: String): EncryptedPayload {
            val encoded = Base64.encodeToString(plainText.reversed().toByteArray(), Base64.NO_WRAP)
            return EncryptedPayload(ivBase64 = "ZmFrZS1pdg==", cipherBase64 = encoded)
        }

        override fun decrypt(payload: EncryptedPayload): String? {
            return runCatching {
                String(Base64.decode(payload.cipherBase64, Base64.NO_WRAP)).reversed()
            }.getOrNull()
        }

        override fun deleteKey() = onDelete()
    }

    @Test
    fun `app_name is ClipperKit`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("ClipperKit", context.getString(R.string.app_name))
    }

    @Test
    fun `api key vault encrypts on save, masks preview, and wipes cleanly on clear`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_vault_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        var deleteCalled = false
        val vault = ApiKeyVault(prefs, fakeCrypto { deleteCalled = true })
        assertFalse(vault.hasKey(AiProvider.GEMINI, KeySlot.PRIMARY))
        assertFalse(vault.isVerified(AiProvider.GEMINI, KeySlot.PRIMARY))

        val sampleSecret = "AIzaSYNTHETIC_TEST_TOKEN_9xQ"
        vault.saveKey(sampleSecret, isVerified = true, provider = AiProvider.GEMINI, slot = KeySlot.PRIMARY)

        assertTrue(vault.hasKey(AiProvider.GEMINI, KeySlot.PRIMARY))
        assertTrue(vault.isVerified(AiProvider.GEMINI, KeySlot.PRIMARY))
        assertEquals(sampleSecret, vault.loadKey(AiProvider.GEMINI, KeySlot.PRIMARY))
        assertEquals("AIza...9xQ", vault.getMaskedPreview(AiProvider.GEMINI, KeySlot.PRIMARY))
        assertFalse(prefs.all.values.any { it.toString().contains(sampleSecret) })

        vault.clearKey(AiProvider.GEMINI, KeySlot.PRIMARY)
        assertFalse(vault.hasKey(AiProvider.GEMINI, KeySlot.PRIMARY))
        assertNull(vault.loadKey(AiProvider.GEMINI, KeySlot.PRIMARY))
        assertNull(vault.getMaskedPreview(AiProvider.GEMINI, KeySlot.PRIMARY))
        assertTrue(deleteCalled)
    }

    @Test
    fun `api key vault keeps separate slots and alternate free providers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_multi_vault_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val vault = ApiKeyVault(prefs, fakeCrypto())
        vault.saveKey("AIzaPRIMARY_KEY_111", true, AiProvider.GEMINI, KeySlot.PRIMARY)
        vault.saveKey("AIzaBACKUP_KEY_222", true, AiProvider.GEMINI, KeySlot.BACKUP)
        vault.saveKey("sk-or-v1-FREEKEY_333", true, AiProvider.OPENROUTER, KeySlot.PRIMARY)

        assertTrue(vault.hasBackupKey(AiProvider.GEMINI, KeySlot.PRIMARY))
        assertEquals("AIzaBACKUP_KEY_222", vault.loadKey(AiProvider.GEMINI, KeySlot.BACKUP))

        val alt = vault.findAlternateFreeProvider(AiProvider.GEMINI)
        assertNotNull(alt)
        assertEquals(AiProvider.OPENROUTER, alt?.first)
        assertEquals(KeySlot.PRIMARY, alt?.second)

        // Removing primary Gemini key should NOT delete backup or OpenRouter
        vault.clearKey(AiProvider.GEMINI, KeySlot.PRIMARY)
        assertFalse(vault.hasKey(AiProvider.GEMINI, KeySlot.PRIMARY))
        assertTrue(vault.hasKey(AiProvider.GEMINI, KeySlot.BACKUP))
        assertTrue(vault.hasKey(AiProvider.OPENROUTER, KeySlot.PRIMARY))
    }
}
