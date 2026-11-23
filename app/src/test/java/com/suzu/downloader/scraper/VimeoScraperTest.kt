package com.suzu.downloader.scraper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VimeoScraperTest {

    private val scraper = VimeoScraper()

    @Test
    fun extractVideoId_extractsFromVariousVimeoUrls() {
        assertEquals("76979871", scraper.extractVideoId("https://vimeo.com/76979871"))
        assertEquals("76979871", scraper.extractVideoId("https://player.vimeo.com/video/76979871"))
        assertEquals("12345678", scraper.extractVideoId("https://vimeo.com/channels/staffpicks/12345678"))
        assertEquals("98765432", scraper.extractVideoId("https://vimeo.com/groups/motion/videos/98765432"))
    }

    @Test
    fun parseConfigResponse_withProgressiveMp4_extractsAllQualities() {
        val json = """
            {
                "video": {
                    "id": 76979871,
                    "title": "The New Normal",
                    "thumbs": {
                        "base": "https://i.vimeocdn.com/video/thumb_base",
                        "640": "https://i.vimeocdn.com/video/thumb_640",
                        "1280": "https://i.vimeocdn.com/video/thumb_1280"
                    }
                },
                "request": {
                    "files": {
                        "progressive": [
                            {
                                "quality": "1080p",
                                "height": 1080,
                                "width": 1920,
                                "mime": "video/mp4",
                                "url": "https://vod-progressive.akamaized.net/1080p.mp4"
                            },
                            {
                                "quality": "720p",
                                "height": 720,
                                "width": 1280,
                                "mime": "video/mp4",
                                "url": "https://vod-progressive.akamaized.net/720p.mp4"
                            }
                        ]
                    }
                }
            }
        """.trimIndent()

        val item = scraper.parseConfigResponse(json, "76979871")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("Vimeo", item.sourcePlatform)
        assertEquals("https://i.vimeocdn.com/video/thumb_1280", item.thumbnailUri)
        assertEquals("https://vod-progressive.akamaized.net/1080p.mp4", item.downloadUrls.first())
        assertFalse(item.isCarousel)

        assertTrue(item.formatOptions.any { it.id == "vimeo_mp4_1080p" })
        assertTrue(item.formatOptions.any { it.id == "vimeo_mp4_720p" })
        assertTrue(item.formatOptions.any { it.id == "vimeo_audio" && it.ext == "m4a" })
    }

    @Test
    fun parseConfigResponse_hlsFallback_extractsHlsStream() {
        val json = """
            {
                "video": {
                    "id": 998877,
                    "title": "HLS Only Film",
                    "thumbs": {"base": "https://i.vimeocdn.com/video/base"}
                },
                "request": {
                    "files": {
                        "progressive": [],
                        "hls": {
                            "default_cdn": "akfire",
                            "cdns": {
                                "akfire": {
                                    "avc_url": "https://vod-adaptive-ak.akamaized.net/playlist.m3u8"
                                }
                            }
                        }
                    }
                }
            }
        """.trimIndent()

        val item = scraper.parseConfigResponse(json, "998877")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("https://vod-adaptive-ak.akamaized.net/playlist.m3u8", item.downloadUrls.first())
        assertTrue(item.formatOptions.any { it.id == "vimeo_hls" })
    }

    @Test
    fun parseConfigResponse_dashFallback_extractsDashMpd() {
        val json = """
            {
                "video": {
                    "id": 554433,
                    "title": "DASH Only Film"
                },
                "request": {
                    "files": {
                        "progressive": [],
                        "dash": {
                            "default_cdn": "akfire",
                            "cdns": {
                                "akfire": {
                                    "url": "https://vod-adaptive-ak.akamaized.net/manifest.mpd"
                                }
                            }
                        }
                    }
                }
            }
        """.trimIndent()

        val item = scraper.parseConfigResponse(json, "554433")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("https://vod-adaptive-ak.akamaized.net/manifest.mpd", item.downloadUrls.first())
        assertTrue(item.formatOptions.any { it.id == "vimeo_dash" })
    }
}
