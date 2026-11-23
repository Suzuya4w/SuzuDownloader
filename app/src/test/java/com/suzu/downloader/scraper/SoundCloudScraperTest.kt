package com.suzu.downloader.scraper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundCloudScraperTest {

    private val scraper = SoundCloudScraper()

    @Test
    fun parseHydrationJson_progressiveMp3_extractsTrackData() {
        val json = """
            [
                {
                    "hydratable": "sound",
                    "data": {
                        "title": "Summer Vibes",
                        "id": 1234567,
                        "artwork_url": "https://i1.sndcdn.com/artworks-123-large.jpg",
                        "user": {
                            "username": "Producer_Pro"
                        },
                        "media": {
                            "transcodings": [
                                {
                                    "url": "https://api-v2.soundcloud.com/media/soundcloud:tracks:123/stream/progressive",
                                    "preset": "mp3_0_1",
                                    "format": {
                                        "protocol": "progressive",
                                        "mime_type": "audio/mpeg"
                                    }
                                },
                                {
                                    "url": "https://api-v2.soundcloud.com/media/soundcloud:tracks:123/stream/hls",
                                    "preset": "opus_0_0",
                                    "format": {
                                        "protocol": "hls",
                                        "mime_type": "audio/ogg; codecs=\"opus\""
                                    }
                                }
                            ]
                        }
                    }
                }
            ]
        """.trimIndent()

        val trackData = scraper.parseHydrationJson(json)
        assertNotNull(trackData)
        trackData!!

        assertEquals("Summer Vibes", trackData.title)
        assertEquals("Producer_Pro", trackData.artist)
        assertEquals("https://i1.sndcdn.com/artworks-123-large.jpg", trackData.artworkUrl)
        assertEquals(2, trackData.transcodings.size)

        val prog = trackData.transcodings.first { it.protocol == "progressive" }
        assertEquals("https://api-v2.soundcloud.com/media/soundcloud:tracks:123/stream/progressive", prog.url)
    }

    @Test
    fun parseHydrationJson_hlsOnly_extractsHlsTranscoding() {
        val json = """
            [
                {
                    "hydratable": "sound",
                    "data": {
                        "title": "Acoustic Session",
                        "id": 987654,
                        "user": {"username": "Singer"},
                        "media": {
                            "transcodings": [
                                {
                                    "url": "https://api-v2.soundcloud.com/media/soundcloud:tracks:987/stream/hls",
                                    "preset": "aac_160k",
                                    "format": {
                                        "protocol": "hls",
                                        "mime_type": "audio/mp4"
                                    }
                                }
                            ]
                        }
                    }
                }
            ]
        """.trimIndent()

        val trackData = scraper.parseHydrationJson(json)
        assertNotNull(trackData)
        trackData!!

        assertEquals("Acoustic Session", trackData.title)
        assertEquals(1, trackData.transcodings.size)
        assertEquals("hls", trackData.transcodings.first().protocol)
    }

    @Test
    fun extractClientIdFromJs_matchesStandardSoundCloudBundlePattern() {
        val jsSnippet = """
            !function(e){var t={};function r(n){...}client_id:"a1b2c3d4e5f678901234567890abcdef",env:"production"
        """.trimIndent()

        val clientId = scraper.extractClientIdFromJs(jsSnippet)
        assertEquals("a1b2c3d4e5f678901234567890abcdef", clientId)
    }

    @Test
    fun extractClientIdFromJs_matchesColonSpaceQuotesPattern() {
        val jsSnippet = """
            define("config",{client_id: "99887766554433221100aabbccddeeff",baseUrl:"https://api.soundcloud.com"})
        """.trimIndent()

        val clientId = scraper.extractClientIdFromJs(jsSnippet)
        assertEquals("99887766554433221100aabbccddeeff", clientId)
    }

    @Test
    fun parseTranscodingResponse_extractsStreamCdnUrl() {
        val json = """
            {"url": "https://cf-media.sndcdn.com/stream/xyz123?token=abc"}
        """.trimIndent()

        val streamUrl = scraper.parseTranscodingResponse(json)
        assertEquals("https://cf-media.sndcdn.com/stream/xyz123?token=abc", streamUrl)
    }

    @Test
    fun parseHydration_emptyOrInvalid_returnsNull() {
        assertNull(scraper.parseHydration(""))
        assertNull(scraper.parseHydration("<html><body>No hydration here</body></html>"))
    }
}
