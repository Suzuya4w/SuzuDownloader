package com.suzu.downloader.sniffer

import androidx.media3.common.MimeTypes
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * Hasil normalisasi file subtitle eksternal ke UTF-8 bersih.
 */
data class NormalizedSubtitleResult(
    val utf8Text: String,
    val detectedCharset: String,
    val wasConverted: Boolean,
    val mimeType: String,
    val extension: String,
)

/**
 * Mendeteksi encoding (UTF-8, UTF-8 BOM, UTF-16LE/BE, UTF-32, Shift-JIS, Windows-1252)
 * lalu menormalisasi subtitle eksternal ke UTF-8 dengan line-ending `\n` agar Media3
 * tidak menampilkan karakter rusak/mojibake.
 */
object SubtitleEncodingNormalizer {

    const val MAX_SUBTITLE_BYTES: Int = 16 * 1024 * 1024 // 16 MB guard

    private val CHARSET_UTF16_LE: Charset = Charsets.UTF_16LE
    private val CHARSET_UTF16_BE: Charset = Charsets.UTF_16BE
    private val CHARSET_WINDOWS_1252: Charset = runCatching { Charset.forName("windows-1252") }
        .getOrElse { Charsets.ISO_8859_1 }
    private val CHARSET_SHIFT_JIS: Charset? = runCatching { Charset.forName("Shift_JIS") }.getOrNull()
    private val CHARSET_UTF32_LE: Charset? = runCatching { Charset.forName("UTF-32LE") }.getOrNull()
    private val CHARSET_UTF32_BE: Charset? = runCatching { Charset.forName("UTF-32BE") }.getOrNull()

    fun normalize(rawBytes: ByteArray, fileNameHint: String? = null): NormalizedSubtitleResult {
        if (rawBytes.isEmpty()) {
            val (mime, ext) = detectFormat(fileNameHint, "")
            return NormalizedSubtitleResult(
                utf8Text = "",
                detectedCharset = "UTF-8",
                wasConverted = false,
                mimeType = mime,
                extension = ext,
            )
        }

        val (decoded, charsetName, converted) = decodeToText(rawBytes)
        val cleaned = decoded
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")

        val (mime, ext) = detectFormat(fileNameHint, cleaned)
        return NormalizedSubtitleResult(
            utf8Text = cleaned,
            detectedCharset = charsetName,
            wasConverted = converted,
            mimeType = mime,
            extension = ext,
        )
    }

    private fun decodeToText(bytes: ByteArray): Triple<String, String, Boolean> {
        // 1. Cek BOM secara berurutan (4-byte dulu sebelum 2-byte karena UTF-32LE diawali FF FE)
        if (bytes.size >= 4) {
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() &&
                bytes[2] == 0x00.toByte() && bytes[3] == 0x00.toByte() && CHARSET_UTF32_LE != null
            ) {
                return Triple(String(bytes, 4, bytes.size - 4, CHARSET_UTF32_LE), "UTF-32LE", true)
            }
            if (bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() &&
                bytes[2] == 0xFE.toByte() && bytes[3] == 0xFF.toByte() && CHARSET_UTF32_BE != null
            ) {
                return Triple(String(bytes, 4, bytes.size - 4, CHARSET_UTF32_BE), "UTF-32BE", true)
            }
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return Triple(String(bytes, 3, bytes.size - 3, Charsets.UTF_8), "UTF-8-BOM", false)
        }
        if (bytes.size >= 2) {
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return Triple(String(bytes, 2, bytes.size - 2, CHARSET_UTF16_LE), "UTF-16LE", true)
            }
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return Triple(String(bytes, 2, bytes.size - 2, CHARSET_UTF16_BE), "UTF-16BE", true)
            }
        }

        // 2. Heuristik UTF-16 tanpa BOM (distribusi byte null pada indeks genap/ganjil)
        detectBomlessUtf16(bytes)?.let { (charset, name) ->
            return Triple(String(bytes, charset), name, true)
        }

        // 3. Validasi UTF-8 ketat
        decodeStrict(bytes, Charsets.UTF_8)?.let { utf8 ->
            return Triple(utf8, "UTF-8", false)
        }

        // 4. Cek Shift-JIS (sering muncul pada fansub .ass/.srt Jepang lama)
        if (CHARSET_SHIFT_JIS != null && isLikelyShiftJis(bytes)) {
            decodeStrict(bytes, CHARSET_SHIFT_JIS)?.let { sjis ->
                return Triple(sjis, "Shift_JIS", true)
            }
        }

        // 5. Fallback Windows-1252 (superset ISO-8859-1, aman untuk teks Latin/Indonesia/Inggris)
        return Triple(String(bytes, CHARSET_WINDOWS_1252), "Windows-1252", true)
    }

    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? {
        return try {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun detectBomlessUtf16(bytes: ByteArray): Pair<Charset, String>? {
        val sampleLen = minOf(bytes.size, 4096) and 0xFFFFFFFE.toInt()
        if (sampleLen < 8) return null
        val pairs = sampleLen / 2
        var evenNulls = 0
        var oddNulls = 0
        var i = 0
        while (i < sampleLen) {
            if (bytes[i] == 0.toByte()) evenNulls++
            if (bytes[i + 1] == 0.toByte()) oddNulls++
            i += 2
        }
        val evenRatio = evenNulls.toFloat() / pairs
        val oddRatio = oddNulls.toFloat() / pairs
        return when {
            oddRatio >= 0.30f && evenRatio <= 0.05f -> CHARSET_UTF16_LE to "UTF-16LE"
            evenRatio >= 0.30f && oddRatio <= 0.05f -> CHARSET_UTF16_BE to "UTF-16BE"
            else -> null
        }
    }

    private fun isLikelyShiftJis(bytes: ByteArray): Boolean {
        val sampleLen = minOf(bytes.size, 8192)
        var validPairs = 0
        var highBytes = 0
        var invalidHighBytes = 0
        var i = 0
        while (i < sampleLen) {
            val b = bytes[i].toInt() and 0xFF
            when {
                b <= 0x7F -> i++
                b in 0xA1..0xDF -> {
                    // Half-width katakana
                    highBytes++
                    i++
                }
                (b in 0x81..0x9F || b in 0xE0..0xFC) && i + 1 < sampleLen -> {
                    val b2 = bytes[i + 1].toInt() and 0xFF
                    if ((b2 in 0x40..0x7E) || (b2 in 0x80..0xFC)) {
                        validPairs++
                        highBytes += 2
                        i += 2
                    } else {
                        invalidHighBytes++
                        i++
                    }
                }
                else -> {
                    invalidHighBytes++
                    i++
                }
            }
        }
        return validPairs >= 2 && invalidHighBytes == 0 && highBytes >= 4
    }

    fun detectFormat(fileNameHint: String?, text: String): Pair<String, String> {
        val cleanName = fileNameHint
            ?.substringBefore('?')
            ?.substringBefore('#')
            ?.trim()
            ?.lowercase(Locale.US)
            .orEmpty()

        when {
            cleanName.endsWith(".vtt") -> return MimeTypes.TEXT_VTT to "vtt"
            cleanName.endsWith(".ass") -> return MimeTypes.TEXT_SSA to "ass"
            cleanName.endsWith(".ssa") -> return MimeTypes.TEXT_SSA to "ssa"
            cleanName.endsWith(".ttml") || cleanName.endsWith(".dfxp") -> return MimeTypes.APPLICATION_TTML to "ttml"
            cleanName.endsWith(".srt") -> return MimeTypes.APPLICATION_SUBRIP to "srt"
        }

        val head = text.trimStart().take(1024)
        return when {
            head.startsWith("WEBVTT", ignoreCase = true) -> MimeTypes.TEXT_VTT to "vtt"
            head.contains("[Script Info]", ignoreCase = true) ||
                head.contains("\nDialogue:", ignoreCase = true) ||
                head.startsWith("Dialogue:", ignoreCase = true) -> MimeTypes.TEXT_SSA to "ass"
            head.contains("<tt", ignoreCase = true) &&
                (head.contains("ttml", ignoreCase = true) || head.contains("<body", ignoreCase = true)) ->
                MimeTypes.APPLICATION_TTML to "ttml"
            else -> MimeTypes.APPLICATION_SUBRIP to "srt"
        }
    }
}
