package com.suzu.downloader.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Helper enkripsi simetris AES-256-GCM berbasis AndroidKeyStore untuk melindungi
 * kredensial sensitif (cookie sesi dan password proxy) yang tersimpan lokal.
 *
 * Mendukung migrasi transparan: nilai plaintext lama (tanpa prefix "enc:v1:")
 * tetap terbaca saat pembaruan aplikasi dan ditandai untuk dienkripsi ulang.
 */
object SecureCryptoHelper {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "suzu_credentials_aes_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val ENC_PREFIX = "enc:v1:"
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128

    data class DecryptResult(
        val plaintext: String,
        val needsMigration: Boolean,
    )

    fun isEncrypted(value: String?): Boolean = value?.startsWith(ENC_PREFIX) == true

    private fun getOrCreateSecretKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Mengenkripsi plaintext ke format "enc:v1:<base64(iv + ciphertext)>".
     * Jika Keystore tidak tersedia (mis. lingkungan JVM test), mengembalikan input apa adanya.
     */
    fun encrypt(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        if (isEncrypted(plaintext)) return plaintext
        val key = getOrCreateSecretKey() ?: return plaintext
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val encryptedBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + encryptedBytes.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encryptedBytes, 0, combined, iv.size, encryptedBytes.size)
            ENC_PREFIX + Base64.getEncoder().encodeToString(combined)
        } catch (_: Throwable) {
            plaintext
        }
    }

    /**
     * Mendekripsi nilai tersimpan.
     * - Jika nilai belum berprefix "enc:v1:", dianggap plaintext lama dan mengembalikan needsMigration = true.
     * - Jika dekripsi gagal karena kunci tidak cocok/korup, mengembalikan string kosong tanpa crash.
     */
    fun decrypt(storedValue: String?): DecryptResult {
        if (storedValue.isNullOrEmpty()) return DecryptResult("", needsMigration = false)
        if (!isEncrypted(storedValue)) {
            return DecryptResult(storedValue, needsMigration = true)
        }
        val key = getOrCreateSecretKey() ?: return DecryptResult("", needsMigration = false)
        return try {
            val payload = storedValue.removePrefix(ENC_PREFIX)
            val combined = Base64.getDecoder().decode(payload)
            if (combined.size <= GCM_IV_LENGTH_BYTES) {
                return DecryptResult("", needsMigration = false)
            }
            val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
            val cipherBytes = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            val plainBytes = cipher.doFinal(cipherBytes)
            DecryptResult(String(plainBytes, Charsets.UTF_8), needsMigration = false)
        } catch (_: Throwable) {
            DecryptResult("", needsMigration = false)
        }
    }
}
