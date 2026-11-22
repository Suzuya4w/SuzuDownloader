package com.suzu.downloader.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlExtractorTest {

    @Test
    fun extractUrls_emptyOrBlank_returnsEmptyList() {
        assertTrue(UrlExtractor.extractUrls("").isEmpty())
        assertTrue(UrlExtractor.extractUrls("   \n\t  ").isEmpty())
        assertTrue(UrlExtractor.extractUrls("halo ini pesan tanpa link apapun").isEmpty())
    }

    @Test
    fun extractUrls_singleUrl_cleansTrailingPunctuation() {
        val input = "Coba cek reel ini: https://www.instagram.com/reel/C8xyz123/, keren kan?!"
        val urls = UrlExtractor.extractUrls(input)
        assertEquals(1, urls.size)
        assertEquals("https://www.instagram.com/reel/C8xyz123/", urls[0])
    }

    @Test
    fun extractUrls_multiLineBatch_extractsAndDeduplicates() {
        val input = """
            https://www.instagram.com/p/C9abc1/
            https://vt.tiktok.com/ZS123456/
            https://x.com/user/status/123456789
            https://www.instagram.com/p/C9abc1/
        """.trimIndent()

        val urls = UrlExtractor.extractUrls(input)
        assertEquals(3, urls.size)
        assertEquals("https://www.instagram.com/p/C9abc1/", urls[0])
        assertEquals("https://vt.tiktok.com/ZS123456/", urls[1])
        assertEquals("https://x.com/user/status/123456789", urls[2])
    }

    @Test
    fun extractUrls_messyWhatsAppText_extractsAllValidUrls() {
        val input = """
            Bro tolong downloadin video ini:
            1. (https://www.facebook.com/watch/?v=1015)
            2. https://pinterest.com/pin/123456/!
            3. "https://reddit.com/r/funny/comments/abc/funny_cat/"
            Thanks bro!
        """.trimIndent()

        val urls = UrlExtractor.extractUrls(input)
        assertEquals(3, urls.size)
        assertEquals("https://www.facebook.com/watch/?v=1015", urls[0])
        assertEquals("https://pinterest.com/pin/123456/", urls[1])
        assertEquals("https://reddit.com/r/funny/comments/abc/funny_cat/", urls[2])
    }

    @Test
    fun extractUrls_gluedUrlsWithoutSpaces_splitsAndExtractsBoth() {
        // Kasus persis seperti screenshot pengguna
        val input = "https://www.facebook.com/share/r/1Fv66Qshza/https://www.facebook.com/share/r/1ETq46nbKm/"
        val urls = UrlExtractor.extractUrls(input)
        assertEquals(2, urls.size)
        assertEquals("https://www.facebook.com/share/r/1Fv66Qshza/", urls[0])
        assertEquals("https://www.facebook.com/share/r/1ETq46nbKm/", urls[1])
    }

    @Test
    fun extractUrls_urlsWithoutProtocol_prependsHttps() {
        val input = "Cek www.facebook.com/share/r/1Fv66Qshza/ dan youtu.be/dQw4w9WgXcQ serta ouo.io/12345"
        val urls = UrlExtractor.extractUrls(input)
        assertEquals(3, urls.size)
        assertEquals("https://www.facebook.com/share/r/1Fv66Qshza/", urls[0])
        assertEquals("https://youtu.be/dQw4w9WgXcQ", urls[1])
        assertEquals("https://ouo.io/12345", urls[2])
    }

    @Test
    fun extractUrls_streamingAndWebDomainsWithoutHttps_extractedCorrectly() {
        val input = "streamtape.com/v/abcd123/video.mp4 dan doodstream.com/d/xyz890"
        val urls = UrlExtractor.extractUrls(input)
        assertEquals(2, urls.size)
        assertEquals("https://streamtape.com/v/abcd123/video.mp4", urls[0])
        assertEquals("https://doodstream.com/d/xyz890", urls[1])
    }

    @Test
    fun extractUrls_gluedUrlWithWww_splitsCorrectly() {
        val input = "https://example.com/item/123/www.instagram.com/reel/abc456"
        val urls = UrlExtractor.extractUrls(input)
        assertEquals(2, urls.size)
        assertEquals("https://example.com/item/123/", urls[0])
        assertEquals("https://www.instagram.com/reel/abc456", urls[1])
    }

    @Test
    fun extractUrls_redirectQueryParameter_notSplit() {
        val input = "https://example.com/login?redirect=https://example.com/dashboard"
        val urls = UrlExtractor.extractUrls(input)
        assertEquals(1, urls.size)
        assertEquals("https://example.com/login?redirect=https://example.com/dashboard", urls[0])
    }

    @Test
    fun countUrls_returnsCorrectCount() {
        val input = "Link 1: https://a.com, Link 2: https://b.com"
        assertEquals(2, UrlExtractor.countUrls(input))
    }
}
