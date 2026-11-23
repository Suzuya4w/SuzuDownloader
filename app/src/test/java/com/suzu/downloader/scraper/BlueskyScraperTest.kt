package com.suzu.downloader.scraper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlueskyScraperTest {

    private val scraper = BlueskyScraper()

    @Test
    fun parseThreadResponse_videoEmbed_extractsHlsPlaylist() {
        val json = """
            {
                "thread": {
                    "${'$'}type": "app.bsky.feed.defs#threadViewPost",
                    "post": {
                        "uri": "at://alice.bsky.social/app.bsky.feed.post/3lb5dsvyzk22e",
                        "cid": "bafyreia...",
                        "embed": {
                            "${'$'}type": "app.bsky.embed.video#view",
                            "cid": "bafkreib...",
                            "playlist": "https://video.bsky.app/watch/did%3Aplc%3A123/playlist.m3u8",
                            "thumbnail": "https://video.bsky.app/watch/did%3Aplc%3A123/thumbnail.jpg",
                            "alt": "A cool clip"
                        }
                    }
                }
            }
        """.trimIndent()

        val item = scraper.parseThreadResponse(json, "3lb5dsvyzk22e")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("https://video.bsky.app/watch/did%3Aplc%3A123/playlist.m3u8", item.downloadUrls.first())
        assertEquals("https://video.bsky.app/watch/did%3Aplc%3A123/thumbnail.jpg", item.thumbnailUri)
        assertEquals("Bluesky", item.sourcePlatform)
        assertFalse(item.isCarousel)

        assertTrue(item.formatOptions.any { it.id == "bsky_video_best" && it.ext == "mp4" })
        assertTrue(item.formatOptions.any { it.id == "bsky_audio" && it.ext == "m4a" })
    }

    @Test
    fun parseThreadResponse_recordWithMediaVideo_extractsVideo() {
        val json = """
            {
                "thread": {
                    "${'$'}type": "app.bsky.feed.defs#threadViewPost",
                    "post": {
                        "uri": "at://alice.bsky.social/app.bsky.feed.post/record_with_media",
                        "embed": {
                            "${'$'}type": "app.bsky.embed.recordWithMedia#view",
                            "media": {
                                "${'$'}type": "app.bsky.embed.video#view",
                                "playlist": "https://video.bsky.app/watch/nested/playlist.m3u8",
                                "thumbnail": "https://video.bsky.app/watch/nested/thumbnail.jpg"
                            }
                        }
                    }
                }
            }
        """.trimIndent()

        val item = scraper.parseThreadResponse(json, "record_with_media")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("https://video.bsky.app/watch/nested/playlist.m3u8", item.downloadUrls.first())
    }

    @Test
    fun parseThreadResponse_multipleImagesEmbed_extractsAsCarousel() {
        val json = """
            {
                "thread": {
                    "${'$'}type": "app.bsky.feed.defs#threadViewPost",
                    "post": {
                        "uri": "at://alice.bsky.social/app.bsky.feed.post/multi_img",
                        "embed": {
                            "${'$'}type": "app.bsky.embed.images#view",
                            "images": [
                                {
                                    "thumb": "https://cdn.bsky.app/img/feed_thumbnail/plain/photo1_thumb.jpg",
                                    "fullsize": "https://cdn.bsky.app/img/feed_fullsize/plain/photo1_full.jpg"
                                },
                                {
                                    "thumb": "https://cdn.bsky.app/img/feed_thumbnail/plain/photo2_thumb.jpg",
                                    "fullsize": "https://cdn.bsky.app/img/feed_fullsize/plain/photo2_full.jpg"
                                }
                            ]
                        }
                    }
                }
            }
        """.trimIndent()

        val item = scraper.parseThreadResponse(json, "multi_img")
        assertNotNull(item)
        item!!

        assertTrue(item.isCarousel)
        assertFalse(item.isVideo)
        assertEquals(2, item.downloadUrls.size)
        assertEquals("https://cdn.bsky.app/img/feed_fullsize/plain/photo1_full.jpg", item.downloadUrls[0])
        assertEquals("https://cdn.bsky.app/img/feed_fullsize/plain/photo2_full.jpg", item.downloadUrls[1])
        assertTrue(item.formatOptions.any { it.id == "bsky_carousel" })
    }

    @Test
    fun parseThreadResponse_singleImageEmbed_extractsSingleImage() {
        val json = """
            {
                "thread": {
                    "${'$'}type": "app.bsky.feed.defs#threadViewPost",
                    "post": {
                        "uri": "at://alice.bsky.social/app.bsky.feed.post/single_img",
                        "embed": {
                            "${'$'}type": "app.bsky.embed.images#view",
                            "images": [
                                {
                                    "thumb": "https://cdn.bsky.app/img/feed_thumbnail/plain/single_thumb.jpg",
                                    "fullsize": "https://cdn.bsky.app/img/feed_fullsize/plain/single_full.jpg"
                                }
                            ]
                        }
                    }
                }
            }
        """.trimIndent()

        val item = scraper.parseThreadResponse(json, "single_img")
        assertNotNull(item)
        item!!

        assertFalse(item.isCarousel)
        assertFalse(item.isVideo)
        assertEquals(1, item.downloadUrls.size)
        assertEquals("https://cdn.bsky.app/img/feed_fullsize/plain/single_full.jpg", item.downloadUrls.first())
        assertTrue(item.formatOptions.any { it.id == "bsky_photo" })
    }

    @Test
    fun parseHtmlFallback_openGraphTags_extractsMedia() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta property="og:video" content="https://video.bsky.app/watch/fallback/playlist.m3u8" />
                <meta property="og:image" content="https://video.bsky.app/watch/fallback/thumb.jpg" />
            </head>
            <body></body>
            </html>
        """.trimIndent()

        val item = scraper.parseHtmlFallback(html, "fallback_test")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("https://video.bsky.app/watch/fallback/playlist.m3u8", item.downloadUrls.first())
        assertEquals("Bluesky", item.sourcePlatform)
    }
}
