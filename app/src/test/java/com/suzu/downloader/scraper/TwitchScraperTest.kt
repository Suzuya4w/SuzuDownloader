package com.suzu.downloader.scraper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwitchScraperTest {

    private val scraper = TwitchScraper()

    @Test
    fun extractSlug_extractsFromClipsDomainAndChannelPath() {
        assertEquals("AwkwardHelplessWolverine", scraper.extractSlug("https://clips.twitch.tv/AwkwardHelplessWolverine"))
        assertEquals("AwkwardHelplessWolverine", scraper.extractSlug("https://clips.twitch.tv/AwkwardHelplessWolverine?tt_medium=redt"))
        assertEquals("FunnyMoments123", scraper.extractSlug("https://www.twitch.tv/shroud/clip/FunnyMoments123"))
        assertEquals("ClutchPlay456", scraper.extractSlug("https://twitch.tv/tarik/clip/ClutchPlay456?filter=clips"))
    }

    @Test
    fun parseGqlClipResponse_extractsQualitiesWithTokensAndAudio() {
        val json = """
            {
                "data": {
                    "clip": {
                        "id": "12345",
                        "title": "Insane Ace 1v5",
                        "thumbnailURL": "https://clips-media.twitch.tv/preview-480x272.jpg",
                        "broadcaster": {
                            "displayName": "Tarik"
                        },
                        "playbackAccessToken": {
                            "signature": "sig12345abc",
                            "value": "{\"authorization\":\"token_xyz\"}"
                        },
                        "videoQualities": [
                            {
                                "frameRate": 60.0,
                                "quality": "1080",
                                "sourceURL": "https://production.assets.clips.twitchcdn.net/1080p60.mp4"
                            },
                            {
                                "frameRate": 30.0,
                                "quality": "720",
                                "sourceURL": "https://production.assets.clips.twitchcdn.net/720p30.mp4"
                            }
                        ]
                    }
                }
            }
        """.trimIndent()

        val item = scraper.parseGqlClipResponse(json, "InsaneAce")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("Twitch", item.sourcePlatform)
        assertEquals("https://clips-media.twitch.tv/preview-480x272.jpg", item.thumbnailUri)
        assertFalse(item.isCarousel)

        // Verifikasi token & signature tersemat di URL download
        val bestUrl = item.downloadUrls.first()
        assertTrue(bestUrl.startsWith("https://production.assets.clips.twitchcdn.net/1080p60.mp4"))
        assertTrue(bestUrl.contains("sig=sig12345abc"))
        assertTrue(bestUrl.contains("token=%7B%22authorization%22%3A%22token_xyz%22%7D"))

        // Opsi format harus mencakup 1080p60, 720p, dan audio saja
        assertTrue(item.formatOptions.any { it.id == "twitch_video_1080" && it.qualityLabel == "1080p60" })
        assertTrue(item.formatOptions.any { it.id == "twitch_video_720" && it.qualityLabel == "720p" })
        assertTrue(item.formatOptions.any { it.id == "twitch_audio" && it.ext == "m4a" })
    }

    @Test
    fun parseGqlClipResponse_invalidOrEmpty_returnsNull() {
        assertEquals(null, scraper.parseGqlClipResponse("{}", "test"))
        assertEquals(null, scraper.parseGqlClipResponse("""{"data": {"clip": null}}""", "test"))
    }
}
