package com.suzu.downloader.scraper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DailymotionScraperTest {

    private val scraper = DailymotionScraper()

    @Test
    fun extractVideoId_extractsFromDaiLyAndStandardUrl() {
        assertEquals("x8abcd", scraper.extractVideoId("https://dai.ly/x8abcd"))
        assertEquals("x8abcd", scraper.extractVideoId("https://www.dailymotion.com/video/x8abcd"))
        assertEquals("x8abcd", scraper.extractVideoId("https://dailymotion.com/video/x8abcd?playlist=x123"))
    }

    @Test
    fun parseMetadataResponse_hlsAndResolutions_extractsFormatOptions() {
        val json = """
            {
                "id": "x8abcd",
                "title": "Amazing Documentary",
                "poster_url": "https://s1.dmcdn.net/v/poster_large.jpg",
                "posters": {
                    "1080": "https://s1.dmcdn.net/v/poster_1080.jpg",
                    "720": "https://s1.dmcdn.net/v/poster_720.jpg"
                },
                "qualities": {
                    "auto": [
                        {
                            "type": "application/x-mpegURL",
                            "url": "https://proxy-01.dailymotion.com/sec(abc)/video/x8abcd.m3u8"
                        }
                    ],
                    "1080": [
                        {
                            "type": "video/mp4",
                            "url": "https://proxy-01.dailymotion.com/sec(abc)/video/x8abcd_1080.mp4"
                        }
                    ],
                    "720": [
                        {
                            "type": "video/mp4",
                            "url": "https://proxy-01.dailymotion.com/sec(abc)/video/x8abcd_720.mp4"
                        }
                    ]
                }
            }
        """.trimIndent()

        val item = scraper.parseMetadataResponse(json, "x8abcd")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("Dailymotion", item.sourcePlatform)
        assertEquals("https://s1.dmcdn.net/v/poster_large.jpg", item.thumbnailUri)
        assertFalse(item.isCarousel)

        assertTrue(item.formatOptions.any { it.id == "dm_hls_auto" && it.downloadUrl.endsWith(".m3u8") })
        assertTrue(item.formatOptions.any { it.id == "dm_video_1080" })
        assertTrue(item.formatOptions.any { it.id == "dm_video_720" })
        assertTrue(item.formatOptions.any { it.id == "dm_audio" && it.ext == "m4a" })
    }

    @Test
    fun parseMetadataResponse_emptyQualities_returnsNull() {
        assertEquals(null, scraper.parseMetadataResponse("{}", "test"))
        assertEquals(null, scraper.parseMetadataResponse("""{"title":"test","qualities":{}}""", "test"))
    }
}
