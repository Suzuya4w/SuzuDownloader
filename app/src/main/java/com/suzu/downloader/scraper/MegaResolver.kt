package com.suzu.downloader.scraper

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.sniffer.LocalZipStreamServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Resolver anonim untuk tautan publik MEGA (`mega.nz/file/<ID>#<KEY>` & format legacy `mega.nz/#!<ID>!<KEY>`).
 *
 * Menggunakan JSON-RPC API publik MEGA (`g.api.mega.co.nz/cs`), mendekripsi metadata nama berkas
 * (AES-128-CBC), lalu mendaftarkan berkas ke [LocalZipStreamServer] untuk dekripsi on-the-fly
 * AES-128-CTR yang mendukung HTTP Range seek (langsung bisa di-stream di ExoPlayer, diunduh,
 * maupun dibaca isi arsip `.zip`/`.rar`-nya tanpa mengunduh keseluruhan file).
 */
class MegaResolver(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) {

    data class ParsedMegaLink(
        val fileId: String,
        val encodedKey: String,
        val aesKey: ByteArray,
        val nonce: ByteArray,
    )

    data class ResolvedMegaFile(
        val fileId: String,
        val fileName: String,
        val fileSize: Long,
        val cdnUrl: String,
        val aesKey: ByteArray,
        val nonce: ByteArray,
    )

    companion object {
        private const val MEGA_API_URL = "https://g.api.mega.co.nz/cs"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val requestSeq = AtomicLong(System.currentTimeMillis() and 0x7FFFFFFFL)

        private val MEGA_MODERN_FILE_REGEX = Regex(
            """https?://(?:www\.)?mega\.(?:nz|co\.nz)/file/([a-zA-Z0-9_-]{6,})#([a-zA-Z0-9_-]{40,})""",
            RegexOption.IGNORE_CASE,
        )
        private val MEGA_LEGACY_FILE_REGEX = Regex(
            """https?://(?:www\.)?mega\.(?:nz|co\.nz)/#!([a-zA-Z0-9_-]{6,})!([a-zA-Z0-9_-]{40,})""",
            RegexOption.IGNORE_CASE,
        )

        fun isMegaFileUrl(url: String): Boolean {
            val trimmed = url.trim()
            return MEGA_MODERN_FILE_REGEX.containsMatchIn(trimmed) ||
                MEGA_LEGACY_FILE_REGEX.containsMatchIn(trimmed)
        }

        fun decodeBase64Url(input: String): ByteArray {
            val clean = input.trim().replace('-', '+').replace('_', '/')
            val padLen = (4 - (clean.length % 4)) % 4
            val padded = clean + "=".repeat(padLen)
            return Base64.getDecoder().decode(padded)
        }

        fun parseMegaFileUrl(url: String): ParsedMegaLink? {
            val trimmed = url.trim()
            val match = MEGA_MODERN_FILE_REGEX.find(trimmed)
                ?: MEGA_LEGACY_FILE_REGEX.find(trimmed)
                ?: return null
            val fileId = match.groupValues[1]
            val encodedKey = match.groupValues[2]
            val rawKey = try {
                decodeBase64Url(encodedKey)
            } catch (_: Exception) {
                return null
            }
            if (rawKey.size < 32) return null

            // Kunci AES-128 MEGA: XOR 16 byte pertama dengan 16 byte terakhir
            val aesKey = ByteArray(16) { i ->
                (rawKey[i].toInt() xor rawKey[i + 16].toInt()).toByte()
            }
            // Nonce 8 byte untuk CTR berada pada byte 16..23
            val nonce = rawKey.copyOfRange(16, 24)
            return ParsedMegaLink(
                fileId = fileId,
                encodedKey = encodedKey,
                aesKey = aesKey,
                nonce = nonce,
            )
        }

        /**
         * Membangun IV 16-byte AES-128-CTR MEGA untuk blok ke-[blockIndex] (1 blok = 16 byte):
         * 8 byte nonce + 8 byte counter big-endian.
         */
        fun buildCtrIv(nonce: ByteArray, blockIndex: Long): ByteArray {
            require(nonce.size == 8) { "MEGA nonce must be 8 bytes" }
            val iv = ByteArray(16)
            System.arraycopy(nonce, 0, iv, 0, 8)
            ByteBuffer.wrap(iv, 8, 8).order(ByteOrder.BIG_ENDIAN).putLong(blockIndex)
            return iv
        }

        /**
         * Mendekripsi atribut metadata `at` dari respons API MEGA (AES-128-CBC dengan IV nol).
         * Hasil plaintext berbentuk `MEGA{"n":"nama_berkas.mp4",...}\0\0`.
         */
        fun decryptAttributesName(encryptedAtBase64Url: String, aesKey: ByteArray): String? {
            if (encryptedAtBase64Url.isBlank() || aesKey.size != 16) return null
            return try {
                val cipherBytes = decodeBase64Url(encryptedAtBase64Url)
                if (cipherBytes.isEmpty() || cipherBytes.size % 16 != 0) return null
                val cipher = Cipher.getInstance("AES/CBC/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(ByteArray(16)))
                val plain = cipher.doFinal(cipherBytes)
                val text = String(plain, Charsets.UTF_8).trimEnd('\u0000')
                if (!text.startsWith("MEGA")) return null
                val jsonPart = text.removePrefix("MEGA").trim()
                val obj = JSONObject(jsonPart)
                obj.optString("n").takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
        }
    }

    fun resolveMegaFile(url: String): ResolvedMegaFile {
        val parsed = parseMegaFileUrl(url)
            ?: throw IllegalArgumentException(AppStrings.get(R.string.err_mega_invalid_link, "Invalid MEGA link or missing decryption key (#KEY)"))

        val payload = JSONArray().put(
            JSONObject().apply {
                put("a", "g")
                put("g", 1)
                put("p", parsed.fileId)
            }
        ).toString()

        val apiReq = Request.Builder()
            .url("$MEGA_API_URL?id=${requestSeq.incrementAndGet()}")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", FileHosterResolver.DESKTOP_UA)
            .build()

        val bodyText = client.newCall(apiReq).execute().use { resp ->
            if (resp.code == 509) {
                throw FileHosterResolver.PrivateOrQuotaException("Batas kuota transfer MEGA tercapai (HTTP 509)")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("MEGA API HTTP ${resp.code}")
            }
            resp.body?.string().orEmpty()
        }

        val arr = try {
            JSONArray(bodyText)
        } catch (_: Exception) {
            val code = bodyText.trim().toIntOrNull()
            if (code != null && code < 0) {
                throw mapMegaErrorCode(code)
            }
            throw IllegalStateException(AppStrings.get(R.string.err_mega_invalid_response, "Invalid MEGA API response"))
        }

        if (arr.length() == 0) {
            throw IllegalStateException(AppStrings.get(R.string.err_mega_empty_response, "Empty MEGA API response"))
        }

        val first = arr.get(0)
        if (first is Number) {
            throw mapMegaErrorCode(first.toInt())
        }

        val obj = arr.optJSONObject(0)
            ?: throw IllegalStateException(AppStrings.get(R.string.err_mega_metadata_not_found, "MEGA file metadata not found"))

        val fileSize = obj.optLong("s", -1L)
        val cdnUrl = obj.optString("g", "").trim()
        val encryptedAt = obj.optString("at", "").trim()
        if (cdnUrl.isBlank() || fileSize <= 0L) {
            throw IllegalStateException(AppStrings.get(R.string.err_mega_cdn_unavailable, "MEGA CDN download link unavailable"))
        }

        val decryptedName = decryptAttributesName(encryptedAt, parsed.aesKey)
            ?: "mega_${parsed.fileId}.bin"
        val cleanName = DirectLinkScraper.sanitizeFileName(decryptedName).ifBlank { "mega_${parsed.fileId}.bin" }

        return ResolvedMegaFile(
            fileId = parsed.fileId,
            fileName = cleanName,
            fileSize = fileSize,
            cdnUrl = cdnUrl,
            aesKey = parsed.aesKey,
            nonce = parsed.nonce,
        )
    }

    fun resolveAsMediaItem(url: String, registerLocalProxy: Boolean = true): MediaItem {
        val resolved = resolveMegaFile(url)
        val effectiveUrl = if (registerLocalProxy) {
            LocalZipStreamServer.registerRemoteMegaEntry(
                megaCdnUrl = resolved.cdnUrl,
                fileName = resolved.fileName,
                fileSize = resolved.fileSize,
                aesKey = resolved.aesKey,
                nonce = resolved.nonce,
            )
        } else {
            resolved.cdnUrl
        }

        val isVid = FileHosterResolver.inferIsVideo(resolved.fileName)
        val ext = FileHosterResolver.inferExtension(resolved.fileName, fallbackIsVideo = isVid)
        return MediaItem(
            title = resolved.fileName,
            downloadUrls = listOf(effectiveUrl),
            isVideo = isVid,
            sourcePlatform = "DirectLink",
            formatOptions = listOf(
                MediaFormatOption(
                    id = "mega_decrypted",
                    label = if (isVid) "Video ($ext)" else AppStrings.get(R.string.format_file_ext, "File (%s)", ext),
                    downloadUrl = effectiveUrl,
                    isVideo = isVid,
                    fileSizeEstimate = resolved.fileSize,
                    ext = ext,
                )
            ),
            sourceUrl = url,
        )
    }

    private fun mapMegaErrorCode(code: Int): Exception {
        return when (code) {
            -9, -11 -> IllegalStateException(AppStrings.get(R.string.err_mega_file_not_found, "MEGA file not found or has been deleted (%d)", code))
            -16, -18, -17 -> FileHosterResolver.PrivateOrQuotaException(
                AppStrings.get(R.string.err_mega_quota_exceeded, "MEGA file is blocked or exceeded temporary transfer quota (%d)", code)
            )
            -3 -> IllegalStateException(AppStrings.get(R.string.err_mega_server_busy, "MEGA server is busy, please try again shortly (%d)", code))
            else -> IllegalStateException("MEGA mengembalikan galat kode $code")
        }
    }
}
