package com.suzu.downloader.util

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class ChecksumResult(
    val md5: String,
    val sha256: String,
)

object ChecksumUtils {

    const val BUFFER_SIZE = 65536 // 64 KB streaming buffer to prevent OOM on large files

    /**
     * Menghitung hash MD5 dan SHA-256 secara asinkron dalam satu lintasan pembacaan (single-pass streaming)
     * agar efisien dalam I/O disk dan tidak menyebabkan Out-of-Memory pada berkas besar (APK, ISO, ZIP).
     * Mendukung pembatalan instan (cancellation) jika sheet ditutup saat kalkulasi sedang berlangsung.
     */
    suspend fun calculateChecksums(
        context: Context,
        uriString: String,
        fileName: String? = null,
    ): Result<ChecksumResult> = withContext(Dispatchers.IO) {
        runCatching {
            var inputStream: InputStream? = null
            try {
                if (uriString.isNotBlank()) {
                    val uri = Uri.parse(uriString)
                    if (uri.scheme.equals("file", ignoreCase = true)) {
                        val file = File(uri.path.orEmpty())
                        if (file.exists() && file.length() > 0L) {
                            inputStream = FileInputStream(file)
                        }
                    } else if (uri.scheme.equals("content", ignoreCase = true)) {
                        inputStream = context.contentResolver.openInputStream(uri)
                    }
                }

                // Fallback pencarian berkas fisik jika URI awal berubah / pasca instal ulang
                if (inputStream == null && !fileName.isNullOrBlank()) {
                    val fallbackUri = com.suzu.downloader.data.media.MediaStoreManager(context)
                        .findMediaStoreUri(uriString, fileName)
                    if (fallbackUri != null) {
                        if (fallbackUri.scheme.equals("file", ignoreCase = true)) {
                            val f = File(fallbackUri.path.orEmpty())
                            if (f.exists()) inputStream = FileInputStream(f)
                        } else {
                            inputStream = context.contentResolver.openInputStream(fallbackUri)
                        }
                    }
                }

                val stream = inputStream ?: throw IllegalArgumentException(AppStrings.get(R.string.err_checksum_unreadable, "File cannot be accessed to compute hash."))

                val md5Digest = MessageDigest.getInstance("MD5")
                val sha256Digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(BUFFER_SIZE)
                var bytesRead: Int

                stream.use { s ->
                    while (s.read(buffer).also { bytesRead = it } != -1) {
                        // Memastikan pembacaan segera berhenti jika coroutine dibatalkan (misal sheet di-dismiss)
                        coroutineContext.ensureActive()
                        md5Digest.update(buffer, 0, bytesRead)
                        sha256Digest.update(buffer, 0, bytesRead)
                    }
                }

                val md5Hex = md5Digest.digest().joinToString("") { "%02x".format(it) }
                val sha256Hex = sha256Digest.digest().joinToString("") { "%02x".format(it) }

                ChecksumResult(
                    md5 = md5Hex,
                    sha256 = sha256Hex,
                )
            } finally {
                try {
                    inputStream?.close()
                } catch (_: Exception) {}
            }
        }
    }

    /**
     * Membersihkan dan menormalisasi teks hash yang ditempel pengguna:
     * - Menghilangkan spasi dan tanda hubung
     * - Mengubah ke huruf kecil (lowercase)
     * - Menghapus awalan seperti "sha256:", "sha-256:", "md5:", "sha1:"
     */
    fun normalizeHash(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim()
            .lowercase()
            .removePrefix("sha256:")
            .removePrefix("sha-256:")
            .removePrefix("md5:")
            .removePrefix("sha1:")
            .removePrefix("sha-1:")
            .replace(" ", "")
            .replace("-", "")
            .replace(":", "")
    }

    enum class VerificationStatus {
        EMPTY,
        MATCH_SHA256,
        MATCH_MD5,
        MISMATCH,
    }

    /**
     * Memverifikasi apakah hash yang ditempel pengguna cocok dengan SHA-256 atau MD5 berkas.
     */
    fun verify(inputHash: String?, checksum: ChecksumResult?): VerificationStatus {
        if (checksum == null) return VerificationStatus.EMPTY
        val cleanInput = normalizeHash(inputHash)
        if (cleanInput.isBlank()) return VerificationStatus.EMPTY
        return when {
            cleanInput.equals(checksum.sha256, ignoreCase = true) -> VerificationStatus.MATCH_SHA256
            cleanInput.equals(checksum.md5, ignoreCase = true) -> VerificationStatus.MATCH_MD5
            cleanInput.length >= 32 -> VerificationStatus.MISMATCH
            else -> VerificationStatus.EMPTY
        }
    }
}
