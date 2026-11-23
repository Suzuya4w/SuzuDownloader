package com.suzu.downloader.scraper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BandcampScraperTest {

    private val scraper = BandcampScraper()

    @Test
    fun parseTralbumJson_singleTrack_extractsMp3128Option() {
        val json = """
            {
                "current": {
                    "title": "Solar Wind",
                    "id": 123456,
                    "artist": "Stellar Drift"
                },
                "artist": "Stellar Drift",
                "art_id": 987654,
                "trackinfo": [
                    {
                        "title": "Solar Wind",
                        "track_num": 1,
                        "file": {
                            "mp3-128": "https://m4.bcbits.com/stream/solar_wind_128.mp3"
                        },
                        "duration": 215.4
                    }
                ]
            }
        """.trimIndent()

        val item = scraper.parseTralbumJson(json)
        assertNotNull(item)
        item!!

        assertFalse(item.isVideo)
        assertEquals("Bandcamp", item.sourcePlatform)
        assertEquals(1, item.downloadUrls.size)
        assertEquals("https://m4.bcbits.com/stream/solar_wind_128.mp3", item.downloadUrls.first())
        assertEquals("https://f4.bcbits.com/img/a0987654_10.jpg", item.thumbnailUri)
        assertFalse(item.isCarousel)

        assertTrue(item.formatOptions.any { it.id == "bc_mp3_128" && it.ext == "mp3" })
    }

    @Test
    fun parseTralbumJson_albumWithMultipleTracks_extractsAllStreamableTracks() {
        val json = """
            {
                "current": {
                    "title": "Nebula EP",
                    "id": 999999
                },
                "artist": "Cosmic Sound",
                "art_id": 112233,
                "trackinfo": [
                    {
                        "title": "Orbit",
                        "track_num": 1,
                        "file": {
                            "mp3-128": "https://m4.bcbits.com/stream/orbit.mp3"
                        }
                    },
                    {
                        "title": "Gravity (Buy to stream)",
                        "track_num": 2,
                        "file": null
                    },
                    {
                        "title": "Pulsar",
                        "track_num": 3,
                        "file": {
                            "mp3-128": "//m4.bcbits.com/stream/pulsar.mp3"
                        }
                    }
                ]
            }
        """.trimIndent()

        val item = scraper.parseTralbumJson(json)
        assertNotNull(item)
        item!!

        assertTrue(item.isCarousel)
        assertEquals(2, item.downloadUrls.size)
        assertEquals("https://m4.bcbits.com/stream/orbit.mp3", item.downloadUrls[0])
        assertEquals("https://m4.bcbits.com/stream/pulsar.mp3", item.downloadUrls[1])
        assertTrue(item.formatOptions.any { it.id == "bc_album_all" })
    }

    @Test
    fun parseTralbumJson_tracksWithoutStreamingFile_returnsNull() {
        val json = """
            {
                "current": {"title": "Private Track"},
                "artist": "Secret Artist",
                "trackinfo": [
                    {
                        "title": "No Stream Allowed",
                        "file": null
                    }
                ]
            }
        """.trimIndent()

        val item = scraper.parseTralbumJson(json)
        assertEquals(null, item)
    }

    @Test
    fun parseHtml_withDataTralbumAttribute_extractsSuccessfully() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta property="og:image" content="https://f4.bcbits.com/img/custom_art.jpg" />
            </head>
            <body>
                <script type="text/javascript" data-tralbum='{"artist":"Artist X","current":{"title":"Track A"},"trackinfo":[{"title":"Track A","file":{"mp3-128":"https://m4.bcbits.com/stream/track_a.mp3"}}]}'></script>
            </body>
            </html>
        """.trimIndent()

        val item = scraper.parseHtml(html)
        assertNotNull(item)
        item!!

        assertEquals("Bandcamp", item.sourcePlatform)
        assertEquals("https://m4.bcbits.com/stream/track_a.mp3", item.downloadUrls.first())
        assertEquals("https://f4.bcbits.com/img/custom_art.jpg", item.thumbnailUri)
    }
}
