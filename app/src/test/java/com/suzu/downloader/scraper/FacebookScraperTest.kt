package com.suzu.downloader.scraper

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FacebookScraperTest {

    private val scraper = FacebookScraper()

    @Test
    fun parseHtml_withUserProvidedFacebookReelHtml_extractsDirectMp4VideoUrl() {
        val sampleHtml = """
            <!DOCTYPE html><html lang="id"><head>
            <meta property="og:type" content="video.other" />
            <meta property="og:title" content="New Fed incoming" />
            <meta property="og:url" content="https://www.facebook.com/reel/2324165538124881/" />
            <meta property="og:image" content="https://scontent-sin6-1.xx.fbcdn.net/v/t51.82787-15/thumb.jpg" />
            <meta property="og:video" content="https://video-sin2-1.xx.fbcdn.net/o1/v/t2/f2/m367/sample_video.mp4?_nc_cat=111&amp;tag=progressive" />
            <meta property="og:video:url" content="https://video-sin2-1.xx.fbcdn.net/o1/v/t2/f2/m367/sample_video.mp4" />
            <meta property="og:video:type" content="video/mp4" />
            </head><body></body></html>
        """.trimIndent()

        val url = "https://www.facebook.com/reel/2324165538124881/"
        val result = scraper.parseHtml(sampleHtml, url)

        assertTrue("Ekstraksi HTML Facebook harus sukses", result.isSuccess)
        val mediaItem = result.getOrThrow()

        assertTrue("Media harus berupa video", mediaItem.isVideo)
        assertEquals("Facebook", mediaItem.sourcePlatform)
        assertEquals(1, mediaItem.downloadUrls.size)

        val directVideoUrl = mediaItem.downloadUrls.first()
        assertTrue("URL unduhan harus berupa direct video fbcdn", directVideoUrl.contains("video-sin2-1.xx.fbcdn.net"))
        assertTrue("URL unduhan harus berupa file .mp4", directVideoUrl.contains(".mp4"))

        assertNotNull("Thumbnail harus diekstrak", mediaItem.thumbnailUri)
        assertTrue(mediaItem.thumbnailUri!!.contains("thumb.jpg"))

        assertTrue("Nama file harus berakhiran .mp4", mediaItem.title.endsWith(".mp4"))
        assertTrue("Nama file harus memuat prefix Suzu_FB", mediaItem.title.startsWith("Suzu_FB_"))
    }

    @Test
    fun parseHtml_withEmbeddedJsonVideoUrls_extractsHdVideo() {
        val sampleHtml = """
            <!DOCTYPE html><html><head><title>Facebook Post</title></head><body>
            <script>
            var config = {"browser_native_hd_url":"https:\/\/video-sin2-1.xx.fbcdn.net\/v\/hd_video.mp4?tag=123"};
            </script>
            </body></html>
        """.trimIndent()

        val url = "https://www.facebook.com/watch/?v=987654321"
        val result = scraper.parseHtml(sampleHtml, url)

        assertTrue(result.isSuccess)
        val mediaItem = result.getOrThrow()
        assertEquals("https://video-sin2-1.xx.fbcdn.net/v/hd_video.mp4?tag=123", mediaItem.downloadUrls.first())
    }

    @Test
    fun parseHtml_withLookasideCrawlerUrl_rejectsCorruptRedirectUrl() {
        val sampleHtml = """
            <!DOCTYPE html><html><head><title>Lookaside Test</title></head><body>
            <script>
            var config = {"browser_native_hd_url":"https:\/\/lookaside.fbsbx.com\/lookaside\/crawler\/media\/?media_id=2324165538124881"};
            </script>
            </body></html>
        """.trimIndent()

        val url = "https://www.facebook.com/reel/2324165538124881"
        val result = scraper.parseHtml(sampleHtml, url)

        assertTrue("Harus menolak lookaside crawler redirect URL yang menyebabkan 302 bytes corrupt", result.isFailure)
    }

    @Test
    fun parseHtml_withDesktopJson_prefersHdOverSdAndExtractsFbcdn() {
        val sampleHtml = """
            <!DOCTYPE html><html><head><title>3 comments | lucky lucky | Aha</title></head><body>
            <script>
            var config = {
                "browser_native_hd_url": "https:\/\/video.fjog3-1.fna.fbcdn.net\/o1\/v\/t2\/f2\/m367\/hd_video.mp4?tag=hd",
                "browser_native_sd_url": "https:\/\/video.fjog3-1.fna.fbcdn.net\/o1\/v\/t2\/f2\/m367\/sd_video.mp4?tag=sd"
            };
            </script>
            </body></html>
        """.trimIndent()

        val url = "https://www.facebook.com/reel/1795051749818"
        val result = scraper.parseHtml(sampleHtml, url)

        assertTrue(result.isSuccess)
        val mediaItem = result.getOrThrow()
        assertEquals("https://video.fjog3-1.fna.fbcdn.net/o1/v/t2/f2/m367/hd_video.mp4?tag=hd", mediaItem.downloadUrls.first())
        assertTrue(mediaItem.title.contains("1795051749818"))
        assertTrue(mediaItem.title.contains("lucky_lucky"))

        // Verifikasi formatOptions (HD, SD, dan Audio)
        assertEquals(3, mediaItem.formatOptions.size)
        assertEquals("fb_hd", mediaItem.formatOptions[0].id)
        assertEquals("fb_sd", mediaItem.formatOptions[1].id)
        assertEquals("fb_audio", mediaItem.formatOptions[2].id)
    }

    @Test
    fun extract_withCookieProvider_sendsCookieToBrowserUaAndOmitsOnCrawler() = runBlocking {
        val recorded = mutableListOf<Pair<String?, String?>>()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val ua = req.header("User-Agent")
                recorded.add(ua to req.header("Cookie"))
                val body = if (ua == FacebookScraper.CRAWLER_USER_AGENT) {
                    """<html><head><meta property="og:video" content="https://video.fbcdn.net/v/ok.mp4" /></head></html>"""
                } else {
                    "<html><body>No direct video</body></html>"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody())
                    .build()
            }
            .build()

        val authedScraper = FacebookScraper(
            client = mockClient,
            cookieProvider = { "c_user=100001; xs=secret_xs" },
        )
        val result = authedScraper.extract("https://www.facebook.com/reel/2324165538124881/")
        assertTrue(result.isSuccess)
        assertEquals(3, recorded.size)
        assertEquals("c_user=100001; xs=secret_xs", recorded[0].second)
        assertEquals("c_user=100001; xs=secret_xs", recorded[1].second)
        assertNull(recorded[2].second)
    }
}
