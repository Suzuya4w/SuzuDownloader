package com.suzu.downloader.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileNameFormatter {

    const val DEFAULT_TEMPLATE = "Suzu_{platform}_{title}_{timestamp}"
    const val PRESET_CLEAN = "{title}"
    const val PRESET_PLATFORM_TITLE = "{platform}_{title}"
    const val PRESET_AUTHOR_TITLE = "{author}_{title}"
    const val PRESET_TITLE_QUALITY = "{title}_{quality}"
    const val PRESET_DETAILED = "{platform}_{author}_{title}_{quality}"

    val AVAILABLE_PRESETS = listOf(
        DEFAULT_TEMPLATE,
        PRESET_CLEAN,
        PRESET_PLATFORM_TITLE,
        PRESET_AUTHOR_TITLE,
        PRESET_TITLE_QUALITY,
        PRESET_DETAILED,
    )

    private val ILLEGAL_CHARS_REGEX = Regex("""[\\/:*?"<>|\x00-\x1F]""")
    private val EMPTY_PARENS_REGEX = Regex("""\(\s*\)|\[\s*\]|\{\s*\}""")
    private val REPEATED_SEPARATORS_REGEX = Regex("""(\s*[-_]\s*){2,}""")
    private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")

    /**
     * Memformat nama file berdasarkan pola template pengguna, mengisi token dinamis,
     * membersihkan separator yatim (orphan separators), dan memvalidasi karakter ilegal sistem file.
     *
     * @param template Template penamaan (misal: "{author}_{title}_{quality}")
     * @param title Judul konten / file asli
     * @param platform Nama platform (YouTube, TikTok, dll.)
     * @param author Nama author / kreator (opsional)
     * @param quality Label kualitas (1080p, Audio, dll., opsional)
     * @param mediaId ID unik konten jika ada (opsional)
     * @param ext Ekstensi file tanpa titik (misal: "mp4", "mp3")
     * @param timestamp Waktu referensi (default System.currentTimeMillis())
     */
    fun format(
        template: String?,
        title: String,
        platform: String,
        author: String? = null,
        quality: String? = null,
        mediaId: String? = null,
        ext: String = "mp4",
        timestamp: Long = System.currentTimeMillis(),
    ): String {
        val effectiveTemplate = template?.trim()?.takeIf { it.isNotBlank() } ?: DEFAULT_TEMPLATE
        val templateHasSpaces = effectiveTemplate.contains(' ')

        val dateObj = Date(timestamp)
        val dateStr = SimpleDateFormat("yyyyMMdd", Locale.US).format(dateObj)
        val timeStr = SimpleDateFormat("HHmmss", Locale.US).format(dateObj)

        val cleanTitle = sanitizeTokenValue(title.substringBeforeLast('.'), templateHasSpaces)
        val cleanPlatform = sanitizeTokenValue(platform, templateHasSpaces)
        val cleanAuthor = sanitizeTokenValue(author.orEmpty(), templateHasSpaces)
        val cleanQuality = sanitizeTokenValue(quality.orEmpty(), templateHasSpaces)
        val cleanId = sanitizeTokenValue(mediaId.orEmpty(), templateHasSpaces)

        var result = effectiveTemplate
            .replace("{title}", cleanTitle, ignoreCase = true)
            .replace("{platform}", cleanPlatform, ignoreCase = true)
            .replace("{author}", cleanAuthor, ignoreCase = true)
            .replace("{uploader}", cleanAuthor, ignoreCase = true)
            .replace("{creator}", cleanAuthor, ignoreCase = true)
            .replace("{quality}", cleanQuality, ignoreCase = true)
            .replace("{id}", cleanId, ignoreCase = true)
            .replace("{date}", dateStr, ignoreCase = true)
            .replace("{time}", timeStr, ignoreCase = true)
            .replace("{timestamp}", timestamp.toString(), ignoreCase = true)

        // Bersihkan tanda kurung/siku kosong akibat token yang kosong (misal: "Title ()" -> "Title")
        result = EMPTY_PARENS_REGEX.replace(result, "")

        // Ganti karakter terlarang sistem file Android / FAT32
        result = ILLEGAL_CHARS_REGEX.replace(result, "_")

        // Runtuhkan separator berulang akibat token kosong (misal: " -  - " -> " - ", "__" -> "_")
        result = REPEATED_SEPARATORS_REGEX.replace(result) { match ->
            if (match.value.contains('-')) {
                if (templateHasSpaces) " - " else "-"
            } else {
                "_"
            }
        }

        if (templateHasSpaces) {
            result = MULTI_SPACE_REGEX.replace(result, " ")
        } else {
            result = result.replace(Regex("""\s+"""), "_")
            result = Regex("""_{2,}""").replace(result, "_")
        }

        // Bersihkan karakter pemisah di awal dan akhir string
        result = result.trim(' ', '_', '-', '.')

        // Batasi panjang nama file dasar (maks 120 karakter) agar aman dari batas MAX_PATH
        if (result.length > 120) {
            result = result.take(120).trimEnd(' ', '_', '-', '.')
        }

        // Fallback jika hasil kosong (misal karena seluruh karakter adalah karakter terlarang/spasi)
        if (result.isBlank()) {
            result = "Suzu_${cleanPlatform.ifBlank { "Download" }}_$timestamp"
        }

        val cleanExt = ext.trim().removePrefix(".").ifBlank { "mp4" }
        return "$result.$cleanExt"
    }

    private fun sanitizeTokenValue(value: String, templateHasSpaces: Boolean): String {
        val clean = ILLEGAL_CHARS_REGEX.replace(value.trim(), "_")
        return if (templateHasSpaces) {
            MULTI_SPACE_REGEX.replace(clean, " ")
        } else {
            clean.replace(Regex("""\s+"""), "_")
        }
    }
}
