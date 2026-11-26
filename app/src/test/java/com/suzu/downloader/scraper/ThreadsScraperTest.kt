package com.suzu.downloader.scraper

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadsScraperTest {

    private val scraper = ThreadsScraper()

    @Test
    fun parseHtml_openGraphVideo_extractsVideoAndAudio() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta property="og:video" content="https://scontent.cdninstagram.com/o1/v/t2/f2/m86/threads_video.mp4" />
                <meta property="og:image" content="https://scontent.cdninstagram.com/o1/v/t2/f2/m86/threads_thumb.jpg" />
                <meta property="og:title" content="User on Threads" />
            </head>
            <body></body>
            </html>
        """.trimIndent()

        val item = scraper.parseHtml(html, "C_xyz123")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("https://scontent.cdninstagram.com/o1/v/t2/f2/m86/threads_video.mp4", item.downloadUrls.first())
        assertEquals("https://scontent.cdninstagram.com/o1/v/t2/f2/m86/threads_thumb.jpg", item.thumbnailUri)
        assertEquals("Threads", item.sourcePlatform)
        assertFalse(item.isCarousel)

        assertTrue(item.formatOptions.any { it.id == "threads_video_best" })
        assertTrue(item.formatOptions.any { it.id == "threads_audio" })
    }

    @Test
    fun parseHtml_openGraphImage_extractsImageOption() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta property="og:image" content="https://scontent.cdninstagram.com/o1/v/t2/f2/m86/threads_image.jpg" />
                <meta property="og:title" content="Photo on Threads" />
            </head>
            <body></body>
            </html>
        """.trimIndent()

        val item = scraper.parseHtml(html, "C_img456")
        assertNotNull(item)
        item!!

        assertFalse(item.isVideo)
        assertEquals("https://scontent.cdninstagram.com/o1/v/t2/f2/m86/threads_image.jpg", item.downloadUrls.first())
        assertFalse(item.isCarousel)
        assertTrue(item.formatOptions.any { it.id == "threads_image" })
    }

    @Test
    fun parseHtml_relayJsonWithCarousel_extractsAllSlides() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head></head>
            <body>
            <script type="application/json" data-sjs>
            {
                "require": [
                    ["RelayPrefetchedStreamCache", "next", [], [
                        "key",
                        {
                            "data": {
                                "data": {
                                    "containing_thread": {
                                        "thread_items": [
                                            {
                                                "post": {
                                                    "carousel_media": [
                                                        {
                                                            "image_versions2": {
                                                                "candidates": [{"url": "https://threads.net/slide_1.jpg"}]
                                                            }
                                                        },
                                                        {
                                                            "video_versions": [
                                                                {"url": "https://threads.net/slide_2.mp4"}
                                                            ],
                                                            "image_versions2": {
                                                                "candidates": [{"url": "https://threads.net/slide_2_thumb.jpg"}]
                                                            }
                                                        }
                                                    ]
                                                }
                                            }
                                        ]
                                    }
                                }
                            }
                        }
                    ]]
                ]
            }
            </script>
            </body>
            </html>
        """.trimIndent()

        val item = scraper.parseHtml(html, "carousel_test")
        assertNotNull(item)
        item!!

        assertTrue(item.isCarousel)
        assertEquals(2, item.downloadUrls.size)
        assertEquals("https://threads.net/slide_1.jpg", item.downloadUrls[0])
        assertEquals("https://threads.net/slide_2.mp4", item.downloadUrls[1])
        assertEquals("Threads", item.sourcePlatform)
        assertTrue(item.formatOptions.any { it.id == "threads_carousel" })
    }

    @Test
    fun parseHtml_relayJsonWithSingleVideo_extractsBestVideo() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head></head>
            <body>
            <script type="application/json" data-sjs>
            {
                "post": {
                    "video_versions": [
                        {"url": "https://threads.net/video_1080p.mp4", "width": 1080},
                        {"url": "https://threads.net/video_720p.mp4", "width": 720}
                    ],
                    "image_versions2": {
                        "candidates": [{"url": "https://threads.net/thumb.jpg"}]
                    }
                }
            }
            </script>
            </body>
            </html>
        """.trimIndent()

        val item = scraper.parseHtml(html, "video_test")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("https://threads.net/video_1080p.mp4", item.downloadUrls.first())
        assertEquals("https://threads.net/thumb.jpg", item.thumbnailUri)
        assertFalse(item.isCarousel)
    }

    @Test
    fun parseHtml_emptyHtml_returnsNull() {
        val item = scraper.parseHtml("", "empty")
        assertEquals(null, item)
    }

    @Test
    fun extract_withCookieProvider_usesAuthenticatedRequestFirst() = runBlocking {
        val recordedCookies = mutableListOf<String?>()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                recordedCookies.add(req.header("Cookie"))
                val html = """
                    <html><head>
                        <meta property="og:video" content="https://scontent.cdninstagram.com/threads_auth.mp4" />
                    </head></html>
                """.trimIndent()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(html.toResponseBody())
                    .build()
            }
            .build()

        val authedScraper = ThreadsScraper(
            client = mockClient,
            cookieProvider = { "sessionid=threads_sess_123; ds_user_id=42" },
        )
        val result = authedScraper.extract("https://www.threads.net/@user/post/C_xyz123")
        assertTrue(result.isSuccess)
        assertEquals("https://scontent.cdninstagram.com/threads_auth.mp4", result.getOrThrow().downloadUrls.first())
        assertEquals(listOf("sessionid=threads_sess_123; ds_user_id=42"), recordedCookies)
    }
}
