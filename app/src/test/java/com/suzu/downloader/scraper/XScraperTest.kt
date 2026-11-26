package com.suzu.downloader.scraper

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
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
}
