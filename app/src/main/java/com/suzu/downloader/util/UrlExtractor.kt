package com.suzu.downloader.util

/**
 * Utilitas ekstraksi dan sanitasi URL untuk mendukung input multi-link (batch).
 * Mampu mengekstrak tautan dari teks bebas (pesan WhatsApp, caption sosmed, baris baru),
 * membersihkan karakter tanda baca liar di ujung URL, serta membuang duplikasi.
 */
object UrlExtractor {

    private val URL_REGEX = Regex(
        """https?://[a-zA-Z0-9][-a-zA-Z0-9+&@#/%?=~_|!:,.;]*[a-zA-Z0-9+&@#/%=~_|]""",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_PUNCTUATION = charArrayOf(
        '.', ',', ';', ':', '!', '?', ')', ']', '}', '>', '\'', '"', '`', '»', '”', '’'
    )

    /**
     * Mengekstrak seluruh URL valid dari sebuah blok teks.
     */
    fun extractUrls(text: String): List<String> {
        if (text.isBlank()) return emptyList()

        val results = mutableListOf<String>()
        val matches = URL_REGEX.findAll(text)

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

            if (url.isNotBlank() && (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))) {
                results.add(url)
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
