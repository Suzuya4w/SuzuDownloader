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

class XScraperTest {

    private val scraper = XScraper()

    @Test
    fun parseGraphQlJson_withVideoVariants_extractsHighestBitrateAndAudio() {
        val graphQlJson = """
            {
              "data": {
                "tweetResult": {
                  "result": {
                    "__typename": "TweetWithVisibilityResults",
                    "tweet": {
                      "legacy": {
                        "extended_entities": {
                          "media": [
                            {
                              "type": "video",
                              "media_url_https": "https://pbs.twimg.com/ext_tw_video_thumb/1/pu/img/thumb.jpg",
                              "video_info": {
                                "variants": [
                                  {"content_type": "video/mp4", "bitrate": 832000, "url": "https://video.twimg.com/720p.mp4"},
                                  {"content_type": "video/mp4", "bitrate": 2176000, "url": "https://video.twimg.com/1080p.mp4"}
                                ]
                              }
                            }
                          ]
                        }
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val item = scraper.parseGraphQlJson(graphQlJson, "1789123456789012345")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("X", item.sourcePlatform)
        assertEquals("https://video.twimg.com/1080p.mp4", item.downloadUrls.first())
        assertEquals("https://pbs.twimg.com/ext_tw_video_thumb/1/pu/img/thumb.jpg", item.thumbnailUri)
        assertEquals(3, item.formatOptions.size)
    }

    @Test
    fun extract_whenSyndicationFails_usesAuthenticatedGraphQlWithCookieAndCsrf() = runBlocking {
        var capturedCookie: String? = null
        var capturedCsrf: String? = null

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val reqUrl = req.url.toString()
                if (reqUrl.contains("/i/api/graphql/")) {
                    capturedCookie = req.header("Cookie")
                    capturedCsrf = req.header("x-csrf-token")
                    val body = """
                        {
                          "data": {
                            "tweetResult": {
                              "result": {
                                "legacy": {
                                  "extended_entities": {
                                    "media": [
                                      {
                                        "type": "photo",
                                        "media_url_https": "https://pbs.twimg.com/media/nsfw_photo.jpg"
                                      }
                                    ]
                                  }
                                }
                              }
                            }
                          }
                        }
                    """.trimIndent()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody())
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody())
                        .build()
                }
            }
            .build()

        val authedScraper = XScraper(
            client = mockClient,
            cookieProvider = { "auth_token=tok_abc; ct0=csrf_xyz" },
        )

        val result = authedScraper.extract("https://x.com/user/status/1789123456789012345")
        assertTrue(result.isSuccess)
        assertEquals("https://pbs.twimg.com/media/nsfw_photo.jpg", result.getOrThrow().downloadUrls.first())
        assertEquals("auth_token=tok_abc; ct0=csrf_xyz", capturedCookie)
        assertEquals("csrf_xyz", capturedCsrf)
    }

    @Test
    fun parseFxTwitterJson_singleGif_returnsMp4WithoutAudioOption() {
        val json = """
            {
              "code": 200,
              "message": "OK",
              "tweet": {
                "id": "2137423367984816169",
                "author": { "screen_name": "kakaluv4ever" },
                "media": {
                  "all": [
                    {
                      "type": "gif",
                      "url": "https://video.twimg.com/tweet_video/HamnJT0aoAABnol.mp4",
                      "thumbnail_url": "https://pbs.twimg.com/tweet_video_thumb/HamnJT0aoAABnol.jpg",
                      "width": 1024,
                      "height": 1024,
                      "variants": [
                        { "url": "https://video.twimg.com/tweet_video/HamnJT0aoAABnol.mp4", "bitrate": 0, "content_type": "video/mp4" }
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val item = scraper.parseFxTwitterJson(json, "2137423367984816169")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertFalse(item.isCarousel)
        assertEquals("kakaluv4ever", item.author)
        assertEquals(listOf("https://video.twimg.com/tweet_video/HamnJT0aoAABnol.mp4"), item.downloadUrls)
        assertEquals(1, item.formatOptions.size)
        assertEquals("GIF MP4 (1024x1024)", item.formatOptions.first().label)
        assertEquals("GIF", item.formatOptions.first().qualityLabel)
    }

    @Test
    fun parseFxTwitterJson_multipleGifs_returnsAllUrlsAndBatchOption() {
        val json = """
            {
              "code": 200,
              "message": "OK",
              "tweet": {
                "id": "2137354091982409915",
                "author": { "screen_name": "saburera4649" },
                "media": {
                  "all": [
                    { "type": "gif", "url": "https://video.twimg.com/tweet_video/g1.mp4", "thumbnail_url": "https://pbs.twimg.com/tweet_video_thumb/g1.jpg", "width": 620, "height": 620 },
                    { "type": "gif", "url": "https://video.twimg.com/tweet_video/g2.mp4", "thumbnail_url": "https://pbs.twimg.com/tweet_video_thumb/g2.jpg", "width": 620, "height": 620 },
                    { "type": "gif", "url": "https://video.twimg.com/tweet_video/g3.mp4", "thumbnail_url": "https://pbs.twimg.com/tweet_video_thumb/g3.jpg", "width": 620, "height": 620 },
                    { "type": "gif", "url": "https://video.twimg.com/tweet_video/g4.mp4", "thumbnail_url": "https://pbs.twimg.com/tweet_video_thumb/g4.jpg", "width": 620, "height": 620 }
                  ]
                }
              }
            }
        """.trimIndent()

        val item = scraper.parseFxTwitterJson(json, "2137354091982409915")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertTrue(item.isCarousel)
        assertEquals(4, item.downloadUrls.size)
        assertEquals("https://video.twimg.com/tweet_video/g4.mp4", item.downloadUrls[3])
        val batchOpt = item.formatOptions.firstOrNull { it.id == "x_all_videos" }
        assertNotNull(batchOpt)
        assertEquals(4, batchOpt!!.batchUrls.size)
        assertEquals("4 GIF", batchOpt.qualityLabel)
        assertEquals(5, item.formatOptions.size)
    }

    @Test
    fun parseFxTwitterJson_videoWithHlsAndMultipleBitrates_selectsBestMp4AndAudio() {
        val json = """
            {
              "code": 200,
              "message": "OK",
              "tweet": {
                "id": "2137235039083729184",
                "author": { "screen_name": "RiamuGMD" },
                "media": {
                  "all": [
                    {
                      "type": "video",
                      "url": "https://video.twimg.com/amplify_video/1/vid/480x600/high.mp4?tag=29",
                      "thumbnail_url": "https://pbs.twimg.com/amplify_video_thumb/1/img/thumb.jpg",
                      "width": 480,
                      "height": 600,
                      "variants": [
                        { "url": "https://video.twimg.com/amplify_video/1/pl/master.m3u8?tag=29", "bitrate": 0, "content_type": "application/x-mpegURL" },
                        { "url": "https://video.twimg.com/amplify_video/1/vid/320x400/low.mp4?tag=29", "bitrate": 632000, "content_type": "video/mp4" },
                        { "url": "https://video.twimg.com/amplify_video/1/vid/480x600/high.mp4?tag=29", "bitrate": 950000, "content_type": "video/mp4" }
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val item = scraper.parseFxTwitterJson(json, "2137235039083729184")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertFalse(item.isCarousel)
        assertEquals(
            "https://video.twimg.com/amplify_video/1/vid/480x600/high.mp4?tag=29",
            item.downloadUrls.first()
        )
        assertEquals(3, item.formatOptions.size)
        assertTrue(item.formatOptions.any { it.id == "x_audio" })
    }

    @Test
    fun parseFxTwitterJson_multiplePhotos_returnsAllOrigUrlsAndBatchOption() {
        val json = """
            {
              "code": 200,
              "message": "OK",
              "tweet": {
                "id": "2137486822213345668",
                "author": { "screen_name": "DriedJellyf1sh" },
                "media": {
                  "all": [
                    { "type": "photo", "url": "https://pbs.twimg.com/media/p1.jpg?name=orig", "width": 2048, "height": 1294 },
                    { "type": "photo", "url": "https://pbs.twimg.com/media/p2.jpg?name=orig", "width": 1536, "height": 2048 },
                    { "type": "photo", "url": "https://pbs.twimg.com/media/p3.jpg?name=orig", "width": 1366, "height": 2048 },
                    { "type": "photo", "url": "https://pbs.twimg.com/media/p4.jpg?name=orig", "width": 1152, "height": 2048 }
                  ]
                }
              }
            }
        """.trimIndent()

        val item = scraper.parseFxTwitterJson(json, "2137486822213345668")
        assertNotNull(item)
        item!!

        assertFalse(item.isVideo)
        assertTrue(item.isCarousel)
        assertEquals(4, item.downloadUrls.size)
        assertEquals("https://pbs.twimg.com/media/p1.jpg?name=orig", item.downloadUrls.first())
        val batchOpt = item.formatOptions.firstOrNull { it.id == "x_all_photos" }
        assertNotNull(batchOpt)
        assertEquals(4, batchOpt!!.batchUrls.size)
        assertEquals("jpg", batchOpt.ext)
    }

    @Test
    fun extract_whenFxTwitterReturnsHtml_fallsBackToVxTwitter() = runBlocking {
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val reqUrl = req.url.toString()
                when {
                    reqUrl.contains("api.fxtwitter.com") -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("<!DOCTYPE html><html>error</html>".toResponseBody())
                        .build()

                    reqUrl.contains("api.vxtwitter.com") -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            """
                            {
                              "user_screen_name": "saburera4649",
                              "media_extended": [
                                {
                                  "type": "gif",
                                  "url": "https://video.twimg.com/tweet_video/Haln1YSaYAAz4QM.mp4",
                                  "thumbnail_url": "https://pbs.twimg.com/tweet_video_thumb/Haln1YSaYAAz4QM.jpg",
                                  "size": { "width": 620, "height": 620 }
                                }
                              ]
                            }
                            """.trimIndent().toResponseBody()
                        )
                        .build()

                    else -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Forbidden")
                        .body("".toResponseBody())
                        .build()
                }
            }
            .build()

        val fallbackScraper = XScraper(client = mockClient, cookieProvider = { null })
        val result = fallbackScraper.extract("https://x.com/saburera4649/status/2137354091982409915")
        assertTrue(result.isSuccess)
        val item = result.getOrThrow()
        assertTrue(item.isVideo)
        assertEquals("saburera4649", item.author)
        assertEquals("https://video.twimg.com/tweet_video/Haln1YSaYAAz4QM.mp4", item.downloadUrls.first())
        assertEquals("GIF", item.formatOptions.first().qualityLabel)
    }

    @Test
    fun parseFxTwitterJson_mixedVideoAndPhotos_keepsVideoPrimaryAndExposesPhotoOptions() {
        val json = """
            {
              "code": 200,
              "message": "OK",
              "tweet": {
                "id": "999",
                "media": {
                  "all": [
                    { "type": "gif", "url": "https://video.twimg.com/tweet_video/mix.mp4", "width": 480, "height": 480 },
                    { "type": "photo", "url": "https://pbs.twimg.com/media/mix1.jpg?name=orig", "width": 1000, "height": 1000 },
                    { "type": "photo", "url": "https://pbs.twimg.com/media/mix2.jpg?name=orig", "width": 1000, "height": 1000 }
                  ]
                }
              }
            }
        """.trimIndent()

        val item = scraper.parseFxTwitterJson(json, "999")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals(listOf("https://video.twimg.com/tweet_video/mix.mp4"), item.downloadUrls)
        assertTrue(item.formatOptions.any { it.id == "x_gif_0" })
        assertTrue(item.formatOptions.any { it.id == "x_all_photos" && it.batchUrls.size == 2 })
        assertTrue(item.formatOptions.any { it.id == "x_photo_1" })
        assertTrue(item.formatOptions.any { it.id == "x_photo_2" })
    }
}
