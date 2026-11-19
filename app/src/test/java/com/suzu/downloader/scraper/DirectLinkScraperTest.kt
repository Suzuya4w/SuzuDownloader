package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.SupportedPlatform
import kotlinx.coroutines.runBlocking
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
    fun scraperFactory_returnsCorrectScraperInstance() {
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.INSTAGRAM) is InstagramScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.FACEBOOK) is FacebookScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.TIKTOK) is TikTokScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.X) is XScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.YOUTUBE) is YouTubeScraper)
        assertTrue(ScraperFactory.getScraper(SupportedPlatform.DIRECT_LINK) is DirectLinkScraper)

        assertTrue(ScraperFactory.getScraperForUrl("https://instagram.com/reel/123") is InstagramScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://facebook.com/reel/123") is FacebookScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://tiktok.com/@user/video/123") is TikTokScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://x.com/user/status/123") is XScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ") is YouTubeScraper)
        assertTrue(ScraperFactory.getScraperForUrl("https://example.com/file.zip") is DirectLinkScraper)
    }
}
