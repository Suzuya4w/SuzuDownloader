package com.suzu.downloader.data.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecureCryptoHelperTest {

    @Test
    fun isEncrypted_detectsPrefixCorrectly() {
        assertTrue(SecureCryptoHelper.isEncrypted("enc:v1:abc123"))
        assertFalse(SecureCryptoHelper.isEncrypted("sessionid=plain_cookie"))
        assertFalse(SecureCryptoHelper.isEncrypted(""))
        assertFalse(SecureCryptoHelper.isEncrypted(null))
    }

    @Test
    fun decrypt_legacyPlaintext_returnsPlaintextAndRequestsMigration() {
        val res = SecureCryptoHelper.decrypt("sessionid=legacy_123; ds_user_id=99")
        assertEquals("sessionid=legacy_123; ds_user_id=99", res.plaintext)
        assertTrue(res.needsMigration)
    }

    @Test
    fun decrypt_emptyOrNull_returnsEmptyWithoutMigration() {
        val emptyRes = SecureCryptoHelper.decrypt("")
        assertEquals("", emptyRes.plaintext)
        assertFalse(emptyRes.needsMigration)

        val nullRes = SecureCryptoHelper.decrypt(null)
        assertEquals("", nullRes.plaintext)
        assertFalse(nullRes.needsMigration)
    }

    @Test
    fun decrypt_corruptedEncryptedPayload_failsGracefullyWithoutCrash() {
        val res = SecureCryptoHelper.decrypt("enc:v1:not_valid_ciphertext")
        assertEquals("", res.plaintext)
        assertFalse(res.needsMigration)
    }
}
