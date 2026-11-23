package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.SupportedPlatform
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectLinkScraperTest {

    private val scraper = DirectLinkScraper()

    @Test
    fun extract_videoUrl_extractsTitleAndVideoType() = runBlocking {
        val url = "https://example.com/media/sample_video.mp4?auth=xyz"
        val result = scraper.extract(url)

        assertTrue(result.isSuccess)
        val media = result.getOrThrow()
        assertEquals("sample_video.mp4", media.title)
        assertTrue(media.isVideo)
        assertEquals("DirectLink", media.sourcePlatform)
        assertEquals(listOf(url), media.downloadUrls)
    }

    @Test
    fun extract_documentUrl_extractsTitleAndNonVideoType() = runBlocking {
        val url = "https://archive.org/files/document_archive.zip"
        val result = scraper.extract(url)

        assertTrue(result.isSuccess)
        val media = result.getOrThrow()
        assertEquals("document_archive.zip", media.title)
        assertFalse(media.isVideo)
        assertEquals("DirectLink", media.sourcePlatform)
    }

    @Test
    fun extract_dashMpdUrl_extractsTitleAndVideoType() = runBlocking {
        val url = "https://example.com/streams/presentation.mpd"
        val result = scraper.extract(url)

        assertTrue(result.isSuccess)
        val media = result.getOrThrow()
        assertEquals("presentation.mp4", media.title)
        assertTrue(media.isVideo)
        assertEquals("DirectLink", media.sourcePlatform)
    }

    @Test
    fun parseContentDisposition_standardAndRfc5987_extractsAccurately() {
        assertEquals(
            "report_2026.pdf",
            DirectLinkScraper.parseContentDisposition("attachment; filename=\"report_2026.pdf\"")
        )

        assertEquals(
            "Quarterly Report 2026.xlsx",
            DirectLinkScraper.parseContentDisposition("attachment; filename=\"Quarterly Report 2026.xlsx\"")
        )

        assertEquals(
            "document test.pdf",
            DirectLinkScraper.parseContentDisposition("attachment; filename*=UTF-8''document%20test.pdf")
        )

        assertEquals(
            "priority.pdf",
            DirectLinkScraper.parseContentDisposition("attachment; filename=\"fallback.txt\"; filename*=UTF-8''priority.pdf")
        )

        assertEquals(
            "secret.txt",
            DirectLinkScraper.parseContentDisposition("attachment; filename=\"../../../../secret.txt\"")
        )
    }

    @Test
    fun detectExtensionFromContentType_knownMimes_returnsExtensions() {
        assertEquals("pdf", DirectLinkScraper.detectExtensionFromContentType("application/pdf"))
        assertEquals("mp4", DirectLinkScraper.detectExtensionFromContentType("video/mp4; charset=binary"))
        assertEquals("zip", DirectLinkScraper.detectExtensionFromContentType("application/zip"))
        assertEquals("mpd", DirectLinkScraper.detectExtensionFromContentType("application/dash+xml"))
        assertEquals("m3u8", DirectLinkScraper.detectExtensionFromContentType("application/vnd.apple.mpegurl"))
    }

    @Test
    fun extract_dynamicUrlWithContentDisposition_extractsFileNameFromHeader() {
        runBlocking {
            val mockClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Disposition", "attachment; filename=\"annual_report_2026.pdf\"")
                        .header("Content-Type", "application/pdf")
                        .body("".toResponseBody())
                        .build()
                }
                .build()

            val customScraper = DirectLinkScraper(client = mockClient)
            val result = customScraper.extract("https://example.com/download.php?id=8921")

            assertTrue(result.isSuccess)
            val media = result.getOrThrow()
            assertEquals("annual_report_2026.pdf", media.title)
            assertFalse(media.isVideo)
        }
    }

    @Test
    fun scraperFactory_returnsCorrectScraperInstance() {
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.INSTAGRAM) is InstagramScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.FACEBOOK) is FacebookScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.TIKTOK) is TikTokScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.X) is XScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.YOUTUBE) is YouTubeScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.THREADS) is ThreadsScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.BLUESKY) is BlueskyScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.SOUNDCLOUD) is SoundCloudScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.BANDCAMP) is BandcampScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.TWITCH) is TwitchScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.DAILYMOTION) is DailymotionScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.VIMEO) is VimeoScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.DIRECT_LINK) is DirectLinkScraper)

        assertTrue(ScraperFactory.getScraperForUrl("https://instagram.com/reel/123") is InstagramScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://facebook.com/reel/123") is FacebookScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://tiktok.com/@user/video/123") is TikTokScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://x.com/user/status/123") is XScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ") is YouTubeScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://www.threads.net/@user/post/C_xyz123") is ThreadsScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://bsky.app/profile/alice.bsky.social/post/3lb5") is BlueskyScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://soundcloud.com/artist/track") is SoundCloudScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://artist.bandcamp.com/track/song") is BandcampScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://clips.twitch.tv/AwkwardHelpless") is TwitchScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://www.dailymotion.com/video/x8abcd") is DailymotionScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://vimeo.com/76979871") is VimeoScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://example.com/file.zip") is DirectLinkScraper)
    }
}
