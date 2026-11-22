package com.suzu.downloader.util

/**
 * Utilitas ekstraksi dan sanitasi URL untuk mendukung input multi-link (batch).
 * Mampu mengekstrak tautan dari teks bebas (pesan WhatsApp, caption sosmed, baris baru),
 * memisahkan tautan yang menempel tanpa spasi (glued URLs), mendukung link tanpa awalan https://,
 * membersihkan karakter tanda baca liar di ujung URL, serta membuang duplikasi.
 */
object UrlExtractor {

    // 1. Regex untuk memisahkan tautan yang menempel langsung tanpa spasi atau baris baru
    // Contoh: ".../1Fv66Qshza/https://..." atau ".../xyz/www.instagram.com/..."
    // Mengabaikan karakter '=', '&', '?', dan '.' serta '://' agar tidak memotong parameter query redirect atau subdomain
    private val GLUED_URL_REGEX = Regex(
        """(?<=[^=\s&?])(?=https?://)|(?<!://)(?<=[^=\s&?.])(?=www\.)""",
        RegexOption.IGNORE_CASE
    )

    // 2. Regex komprehensif untuk mengekstrak URL:
    // - URL berprotokol eksplisit: https:// atau http://
    // - URL dengan awalan www.
    // - Domain medsos & shortener populer tanpa protokol (ouo.io/..., fb.watch/..., youtu.be/..., dll.)
    // - Domain web umum dengan TLD valid yang memiliki path (streamtape.com/v/..., doodstream.com/d/...)
    private val URL_REGEX = Regex(
        """\b(?:https?://[a-zA-Z0-9][-a-zA-Z0-9+&@#/%?=~_|!:,.;]*[a-zA-Z0-9+&@#/%=~_|]|www\.[a-zA-Z0-9][-a-zA-Z0-9+&@#/%?=~_|!:,.;]*[a-zA-Z0-9+&@#/%=~_|]|(?:facebook\.com|fb\.watch|fb\.com|instagram\.com|instagr\.am|tiktok\.com|douyin\.com|twitter\.com|x\.com|youtube\.com|youtu\.be|reddit\.com|redd\.it|pinterest\.[a-z.]+|pin\.it|ouo\.io|ouo\.press|bit\.ly|tinyurl\.com|s\.id|t\.co)(?:/[-a-zA-Z0-9+&@#/%?=~_|!:,.;]*[a-zA-Z0-9+&@#/%=~_|])?|[a-zA-Z0-9][-a-zA-Z0-9]*\.(?:com|org|net|io|me|tv|co|id|app|xyz|site|online|store|tech|info|pro|ly|be|it|to|is|cc|gg|top|vip)/[-a-zA-Z0-9+&@#/%?=~_|!:,.;]*[a-zA-Z0-9+&@#/%=~_|])""",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_PUNCTUATION = charArrayOf(
        '.', ',', ';', ':', '!', '?', ')', ']', '}', '>', '\'', '"', '`', '»', '”', '’'
    )

    /**
     * Mengekstrak seluruh URL valid dari sebuah blok teks.
     * Otomatis memisahkan link yang menempel dan menormalkan link tanpa protokol ke https://.
     */
    fun extractUrls(text: String): List<String> {
        if (text.isBlank()) return emptyList()

        // Pra-proses: pisahkan tautan yang menempel tanpa spasi/baris baru
        val sanitizedText = text.replace(GLUED_URL_REGEX, " ")

        val results = mutableListOf<String>()
        val matches = URL_REGEX.findAll(sanitizedText)

        for (match in matches) {
            var url = match.value.trim()

            // Bersihkan tanda baca di ujung URL (misal: "https://example.com/item,")
            while (url.isNotEmpty() && url.last() in TRAILING_PUNCTUATION) {
                // Pertahankan kurung tutup jika URL memiliki kurung buka berpasangan (misal Wikipedia)
                if (url.last() == ')' && url.count { it == '(' } >= url.count { it == ')' }) {
                    break
                }
                url = url.substring(0, url.length - 1)
            }

            if (url.isNotBlank()) {
                // Normalisasi URL yang tidak diawali protokol menjadi https://
                val normalizedUrl = if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                    url
                } else {
                    "https://$url"
                }
                results.add(normalizedUrl)
            }
        }

        return results.distinct()
    }

    /**
     * Menghitung jumlah URL valid dalam teks secara instan.
     */
    fun countUrls(text: String): Int {
        return extractUrls(text).size
    }
}
