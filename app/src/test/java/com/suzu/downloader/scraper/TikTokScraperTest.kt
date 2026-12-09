package com.suzu.downloader.scraper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokScraperTest {

    private val scraper = TikTokScraper()

    @Test
    fun parseTikWmJson_withHdVideo_prefersHdPlayOverPlay() {
        val json = """
            {
                "code": 0,
                "msg": "success",
                "data": {
                    "id": "7106594312292453678",
                    "title": "Cool Video",
                    "cover": "https://p16-sign.tiktokcdn.com/cover.jpg",
                    "play": "https://tikwm.com/video/media/play_sd.mp4",
                    "hdplay": "https://tikwm.com/video/media/play_hd.mp4",
                    "wmplay": "https://tikwm.com/video/media/play_wm.mp4"
                }
            }
        """.trimIndent()

        val result = scraper.parseTikWmJson(json, "https://www.tiktok.com/@user/video/7106594312292453678")
        assertTrue(result.isSuccess)
        val item = result.getOrThrow()

        assertTrue("Item harus berupa video", item.isVideo)
        assertEquals("https://tikwm.com/video/media/play_hd.mp4", item.downloadUrls.first())
        assertEquals("TikTok", item.sourcePlatform)
        assertTrue(item.title.endsWith(".mp4"))
        assertTrue(item.formatOptions.any { it.id == "tiktok_hd" })
        assertTrue(item.formatOptions.any { it.id == "tiktok_sd" })
    }

    @Test
    fun parseTikWmJson_withPhotoSlideshow_extractsImagesArrayAndMarksNotVideo() {
        val json = """
            {
                "code": 0,
                "msg": "success",
                "data": {
                    "id": "7421987654321098765",
                    "title": "Photo Dump",
                    "cover": "https://p16-sign.tiktokcdn.com/thumb.jpg",
                    "play": "https://tikwm.com/video/media/dummy_black_video.mp4",
                    "images": [
                        "https://p16-sign.tiktokcdn.com/photo_1.jpg",
                        "https://p16-sign.tiktokcdn.com/photo_2.jpg",
                        "https://p16-sign.tiktokcdn.com/photo_3.jpg"
                    ]
                }
            }
        """.trimIndent()

        val result = scraper.parseTikWmJson(json, "https://www.tiktok.com/@user/photo/7421987654321098765")
        assertTrue(result.isSuccess)
        val item = result.getOrThrow()

        assertFalse("Slideshow harus berupa foto, bukan video", item.isVideo)
        assertEquals(3, item.downloadUrls.size)
        assertEquals("https://p16-sign.tiktokcdn.com/photo_1.jpg", item.downloadUrls[0])
        assertEquals("https://p16-sign.tiktokcdn.com/photo_2.jpg", item.downloadUrls[1])
        assertEquals("https://p16-sign.tiktokcdn.com/photo_3.jpg", item.downloadUrls[2])
        assertTrue("Judul harus berekstensi .jpg", item.title.endsWith(".jpg"))
        assertTrue("Judul harus memuat kata Photo", item.title.contains("Photo"))
        assertTrue("Harus ditandai sebagai carousel", item.isCarousel)
        assertTrue(item.formatOptions.any { it.id == "tiktok_all_photos" })
        assertTrue(item.formatOptions.any { it.id == "tiktok_photo_1" })
        assertTrue(item.formatOptions.any { it.id == "tiktok_photo_2" })
        assertTrue(item.formatOptions.any { it.id == "tiktok_photo_3" })
        assertTrue(item.formatOptions.any { it.id == "tiktok_dynamic_video" })
    }

    @Test
    fun parseTikWmJson_withoutHdPlay_fallsBackToPlay() {
        val json = """
            {
                "code": 0,
                "msg": "success",
                "data": {
                    "id": "7106594312292453678",
                    "title": "Standard Video",
                    "cover": "https://p16-sign.tiktokcdn.com/cover.jpg",
                    "play": "https://tikwm.com/video/media/play_sd.mp4"
                }
            }
        """.trimIndent()

        val result = scraper.parseTikWmJson(json, "https://www.tiktok.com/@user/video/7106594312292453678")
        assertTrue(result.isSuccess)
        val item = result.getOrThrow()

        assertTrue(item.isVideo)
        assertEquals("https://tikwm.com/video/media/play_sd.mp4", item.downloadUrls.first())
    }

    @Test
    fun parseSsstikHtml_withAudioLinks_extractsMp3Successfully() {
        val sampleHtml = """
            <div class="result_overlay">
                <a href="https://tikcdn.io/ssstik/m/proxy.mp3" class="download_link music">Download MP3</a>
                <a href="https://sf16.tiktokcdn-us.com/obj/ies-music-aiso/7142393882486033178.mp3" class="download_link music_direct">Download MP3 [2]</a>
            </div>
        """.trimIndent()

        val result = scraper.parseSsstikHtml(sampleHtml, "https://www.tiktok.com/music/original-sound-7142393838903102234")
        assertTrue(result.isSuccess)
        val item = result.getOrThrow()

        assertFalse("Item musik harus isVideo=false", item.isVideo)
        assertEquals("https://sf16.tiktokcdn-us.com/obj/ies-music-aiso/7142393882486033178.mp3", item.downloadUrls.first())
        assertEquals("https://sf16.tiktokcdn-us.com/obj/ies-music-aiso/7142393882486033178.mp3", item.audioUrl)
        assertTrue(item.title.endsWith(".mp3"))
        assertTrue(item.title.contains("7142393838903102234"))
    }

    @Test
    fun parseTikMateJson_withHdToken_prefersHdDownloadUrl() {
        val json = """
            {
                "success": true,
                "id": "7106594312292453675",
                "token": "token_regular",
                "hd_token": "token_hd_quality",
                "cover": "https://p16-sign.tiktokcdn.com/cover.jpg",
                "desc": "Check out frogs!"
            }
        """.trimIndent()

        val result = scraper.parseTikMateJson(json, "https://www.tiktok.com/@tiktok/video/7106594312292453675")
        assertTrue(result.isSuccess)
        val item = result.getOrThrow()

        assertTrue(item.isVideo)
        assertEquals("https://tikmate.app/download/token_hd_quality/7106594312292453675.mp4?hd=1", item.downloadUrls.first())
        assertEquals("https://p16-sign.tiktokcdn.com/cover.jpg", item.thumbnailUri)
        assertEquals("TikTok", item.sourcePlatform)
        assertTrue(item.title.endsWith(".mp4"))
    }

    @Test
    fun parseTikMateJson_withoutHdToken_usesRegularToken() {
        val json = """
            {
                "success": true,
                "id": "7106594312292453675",
                "token": "token_regular_only",
                "cover": "https://p16-sign.tiktokcdn.com/cover.jpg"
            }
        """.trimIndent()

        val result = scraper.parseTikMateJson(json, "https://www.tiktok.com/@tiktok/video/7106594312292453675")
        assertTrue(result.isSuccess)
        val item = result.getOrThrow()

        assertTrue(item.isVideo)
        assertEquals("https://tikmate.app/download/token_regular_only/7106594312292453675.mp4", item.downloadUrls.first())
    }

    @Test
    fun parseTikMateJson_whenSuccessFalse_returnsFailure() {
        val json = """
            {
                "success": false,
                "message": "Video not found"
            }
        """.trimIndent()

        val result = scraper.parseTikMateJson(json, "https://www.tiktok.com/@tiktok/video/7106594312292453675")
        assertTrue(result.isFailure)
    }

    @Test
    fun parseHtml_rehydrationJsonFallback_extractsPlayAddr() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head></head>
            <body>
            <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
                {"video":{"playAddr":"https:\/\/v16.tiktokcdn.com\/video\/private_123.mp4"}}
            </script>
            </body>
            </html>
        """.trimIndent()

        val result = scraper.parseHtml(html, "https://www.tiktok.com/@user/video/7106594312292453675")
        assertTrue(result.isSuccess)
        assertEquals("https://v16.tiktokcdn.com/video/private_123.mp4", result.getOrThrow().downloadUrls.first())
    }

    @Test
    fun extract_tier4HtmlFallback_sendsCookieWhenAvailable() = kotlinx.coroutines.runBlocking {
        var recordedTikTokCookie: String? = null
        val mockClient = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val reqUrl = req.url.toString()
                if (reqUrl.contains("tiktok.com/@user/video/")) {
                    recordedTikTokCookie = req.header("Cookie")
                    okhttp3.Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            """<html><head><meta property="og:video" content="https://v16.tiktokcdn.com/ok.mp4" /></head></html>"""
                                .let { okhttp3.ResponseBody.Companion.run { it.toResponseBody() } }
                        )
                        .build()
                } else {
                    okhttp3.Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(503)
                        .message("Unavailable")
                        .body(okhttp3.ResponseBody.Companion.run { "".toResponseBody() })
                        .build()
                }
            }
            .build()

        val authedScraper = TikTokScraper(
            client = mockClient,
            cookieProvider = { "sessionid=tt_sess_xyz" },
        )
        val result = authedScraper.extract("https://www.tiktok.com/@user/video/7106594312292453675")
        assertTrue(result.isSuccess)
        assertEquals("sessionid=tt_sess_xyz", recordedTikTokCookie)
    }

    @Test
    fun parseTikWmAudioMetadata_extractsMusicInfoAndFullTrackQuery() {
        val json = """
            {
                "code": 0,
                "msg": "success",
                "data": {
                    "id": "7312345678901234567",
                    "title": "POV driving at night #rock",
                    "cover": "https://p16-sign.tiktokcdn.com/video_cover.jpg",
                    "duration": 29,
                    "music": "https://sf16-ies-music.tiktokcdn.com/fallback.mp3",
                    "music_info": {
                        "id": "7142393882486033178",
                        "title": "Just Pretend",
                        "play": "https://sf16-ies-music.tiktokcdn.com/just_pretend.mp3",
                        "cover": "https://p16-sign.tiktokcdn.com/music_cover.jpg",
                        "author": "Bad Omens",
                        "original": false,
                        "duration": 35,
                        "album": "THE DEATH OF PEACE OF MIND"
                    }
                }
            }
        """.trimIndent()

        val result = scraper.parseTikWmAudioMetadata(json, "https://www.tiktok.com/@user/video/7312345678901234567")
        assertTrue(result.isSuccess)
        val meta = result.getOrThrow()
        assertEquals("Just Pretend", meta.title)
        assertEquals("Bad Omens", meta.artist)
        assertEquals("THE DEATH OF PEACE OF MIND", meta.album)
        assertEquals(35, meta.durationSec)
        assertEquals("https://sf16-ies-music.tiktokcdn.com/just_pretend.mp3", meta.audioStreamUrl)
        assertEquals("https://p16-sign.tiktokcdn.com/music_cover.jpg", meta.thumbnailUrl)
        assertEquals("Bad Omens - Just Pretend", meta.fullTrackQuery)
        assertFalse(meta.isOriginalSound)
    }
}
