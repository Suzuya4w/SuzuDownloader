package com.suzu.downloader.scraper

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class PinterestScraperTest {

    private val scraper = PinterestScraper()

    @Test
    fun extractPinId_validUrls_extractsPinId() {
        assertEquals("1234567890", PinterestScraper.extractPinId("https://www.pinterest.com/pin/1234567890/"))
        assertEquals("987654321", PinterestScraper.extractPinId("https://pinterest.co.uk/pin/987654321/"))
    }

    @Test
    fun parsePwsDataJson_originalImage_extractsHighResImage() {
        val mockJson = JSONObject("""
        {
            "props": {
                "initialReduxState": {
                    "pins": {
                        "12345": {
                            "title": "Minimalist Architecture",
                            "images": {
                                "736x": {"url": "https://i.pinimg.com/736x/ab/cd/ef/abcdef.jpg"},
                                "orig": {"url": "https://i.pinimg.com/originals/ab/cd/ef/abcdef.jpg"}
                            }
                        }
                    }
                }
            }
        }
        """.trimIndent())

        val item = scraper.parsePwsDataJson(mockJson, "12345", "https://pinterest.com/pin/12345/")
        assertNotNull(item)
        item!!

        assertEquals("Suzu_Pinterest_Minimalist_Architecture_12345.jpg", item.title)
        assertFalse(item.isVideo)
        assertEquals("Pinterest", item.sourcePlatform)
        assertEquals("https://i.pinimg.com/originals/ab/cd/ef/abcdef.jpg", item.downloadUrls.first())
    }

    @Test
    fun parsePwsDataJson_progressiveMp4Video_extractsVideo() {
        val mockJson = JSONObject("""
        {
            "props": {
                "initialReduxState": {
                    "pins": {
                        "67890": {
                            "title": "Satisfying Pottery Making",
                            "videos": {
                                "video_list": {
                                    "V_720P": {
                                        "url": "https://v.pinimg.com/videos/mc/720p/12/34/56/123456.mp4"
                                    }
                                }
                            },
                            "images": {
                                "orig": {"url": "https://i.pinimg.com/originals/thumb.jpg"}
                            }
                        }
                    }
                }
            }
        }
        """.trimIndent())

        val item = scraper.parsePwsDataJson(mockJson, "67890", "https://pinterest.com/pin/67890/")
        assertNotNull(item)
        item!!

        assertEquals("Suzu_Pinterest_Satisfying_Pottery_Making_67890.mp4", item.title)
        assertTrue(item.isVideo)
        assertEquals("Pinterest", item.sourcePlatform)
        assertEquals("https://v.pinimg.com/videos/mc/720p/12/34/56/123456.mp4", item.downloadUrls.first())
    }

    @Test
    fun parsePwsDataJson_hlsVideo_extractsHlsStream() {
        val mockJson = JSONObject("""
        {
            "props": {
                "initialReduxState": {
                    "pins": {
                        "11223": {
                            "title": "HLS Only Video",
                            "videos": {
                                "video_list": {
                                    "V_HLSV4": {
                                        "url": "https://v.pinimg.com/videos/mc/hls/123.m3u8"
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        """.trimIndent())

        val item = scraper.parsePwsDataJson(mockJson, "11223", "https://pinterest.com/pin/11223/")
        assertNotNull(item)
        item!!

        assertEquals("Suzu_Pinterest_HLS_Only_Video_11223.mp4", item.title)
        assertTrue(item.isVideo)
        assertEquals("Pinterest", item.sourcePlatform)
        assertEquals("https://v.pinimg.com/videos/mc/hls/123.m3u8", item.downloadUrls.first())
    }

    @Test
    fun parsePinterestHtml_openGraphFallback_convertsToOriginals() {
        val mockHtml = """
        <!DOCTYPE html>
        <html>
        <head>
            <meta property="og:title" content="Sunset over Lake" />
            <meta property="og:image" content="https://i.pinimg.com/736x/11/22/33/sunset.jpg" />
        </head>
        <body></body>
        </html>
        """.trimIndent()

        val item = scraper.parsePinterestHtml(mockHtml, "https://pinterest.com/pin/998877/")
        assertEquals("Suzu_Pinterest_Sunset_over_Lake_998877.jpg", item.title)
        assertFalse(item.isVideo)
        assertEquals("https://i.pinimg.com/originals/11/22/33/sunset.jpg", item.downloadUrls.first())
    }
}
