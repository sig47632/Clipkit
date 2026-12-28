package com.example

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.data.security.ApiKeyVault
import com.example.data.security.EncryptedPayload
import com.example.data.security.VaultCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36]) // Keep pinned to 36; Robolectric 4.16.1 does not support API 37
class ExampleRobolectricTest {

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
        val fakeCrypto = object : VaultCrypto {
            override fun encrypt(plainText: String): EncryptedPayload {
                val encoded = Base64.encodeToString(plainText.reversed().toByteArray(), Base64.NO_WRAP)
                return EncryptedPayload(ivBase64 = "ZmFrZS1pdg==", cipherBase64 = encoded)
            }

            override fun decrypt(payload: EncryptedPayload): String? {
                return runCatching {
                    String(Base64.decode(payload.cipherBase64, Base64.NO_WRAP)).reversed()
                }.getOrNull()
            }

            override fun deleteKey() {
                deleteCalled = true
            }
        }

        val vault = ApiKeyVault(prefs, fakeCrypto)
        assertFalse(vault.hasKey())
        assertFalse(vault.isVerified())

        val sampleSecret = "SYNTHETIC_TEST_TOKEN_123456789"
        vault.saveKey(sampleSecret, isVerified = true)

        assertTrue(vault.hasKey())
        assertTrue(vault.isVerified())
        assertEquals(sampleSecret, vault.loadKey())
        assertEquals("SYNT••••6789", vault.getMaskedPreview())
        // Ensure plaintext secret is not stored in SharedPreferences values
        assertFalse(prefs.all.values.any { it.toString().contains(sampleSecret) })

        vault.clearKey()
        assertFalse(vault.hasKey())
        assertNull(vault.loadKey())
        assertNull(vault.getMaskedPreview())
        assertTrue(deleteCalled)
    }
}
