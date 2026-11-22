package com.suzu.downloader.scraper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RedditScraperTest {

    private val scraper = RedditScraper()

    @Test
    fun extractPostId_validUrls_extractsIdSuccessfully() {
        assertEquals("1abcde", RedditScraper.extractPostId("https://www.reddit.com/r/funny/comments/1abcde/funny_video/"))
        assertEquals("xyz123", RedditScraper.extractPostId("https://reddit.com/comments/xyz123/"))
    }

    @Test
    fun parseRedditJson_videoPost_extractsVideoAndAudio() {
        val mockJson = """
        [
            {
                "data": {
                    "children": [
                        {
                            "data": {
                                "id": "post123",
                                "title": "Epic Mountain Hike",
                                "is_video": true,
                                "thumbnail": "https://b.thumbs.redditmedia.com/thumb.jpg",
                                "secure_media": {
                                    "reddit_video": {
                                        "fallback_url": "https://v.redd.it/abc123xyz/DASH_720.mp4?source=fallback",
                                        "height": 720,
                                        "width": 1280,
                                        "has_audio": true
                                    }
                                }
                            }
                        }
                    ]
                }
            }
        ]
        """.trimIndent()

        val item = scraper.parseRedditJson(mockJson, "https://reddit.com/r/videos/comments/post123/")

        assertEquals("Suzu_Reddit_Epic_Mountain_Hike_post123.mp4", item.title)
        assertTrue(item.isVideo)
        assertEquals("Reddit", item.sourcePlatform)
        assertEquals("https://v.redd.it/abc123xyz/DASH_720.mp4?source=fallback", item.downloadUrls.first())
        assertNotNull(item.formatOptions)
        assertTrue(item.formatOptions.any { it.isVideo && it.qualityLabel == "720p" })
    }

    @Test
    fun parseRedditJson_singleImagePost_extractsImage() {
        val mockJson = """
        [
            {
                "data": {
                    "children": [
                        {
                            "data": {
                                "id": "img123",
                                "title": "Cute Cat Photo",
                                "is_video": false,
                                "url_overridden_by_dest": "https://i.redd.it/cute_cat.jpg",
                                "thumbnail": "https://b.thumbs.redditmedia.com/thumb.jpg"
                            }
                        }
                    ]
                }
            }
        ]
        """.trimIndent()

        val item = scraper.parseRedditJson(mockJson, "https://reddit.com/r/cats/comments/img123/")

        assertEquals("Suzu_Reddit_Cute_Cat_Photo_img123.jpg", item.title)
        assertFalse(item.isVideo)
        assertEquals("Reddit", item.sourcePlatform)
        assertEquals("https://i.redd.it/cute_cat.jpg", item.downloadUrls.first())
    }

    @Test
    fun parseRedditJson_galleryPost_extractsAllImages() {
        val mockJson = """
        [
            {
                "data": {
                    "children": [
                        {
                            "data": {
                                "id": "gal123",
                                "title": "Vacation Memories",
                                "is_gallery": true,
                                "gallery_data": {
                                    "items": [
                                        {"media_id": "item1"},
                                        {"media_id": "item2"}
                                    ]
                                },
                                "media_metadata": {
                                    "item1": {
                                        "s": {"u": "https://preview.redd.it/item1.jpg?width=1080&amp;format=pjpg&amp;auto=webp"}
                                    },
                                    "item2": {
                                        "s": {"u": "https://preview.redd.it/item2.jpg?width=1080&amp;format=pjpg&amp;auto=webp"}
                                    }
                                }
                            }
                        }
                    ]
                }
            }
        ]
        """.trimIndent()

        val item = scraper.parseRedditJson(mockJson, "https://reddit.com/r/pics/comments/gal123/")

        assertEquals(2, item.downloadUrls.size)
        assertFalse(item.isVideo)
        assertEquals("Reddit", item.sourcePlatform)
        assertEquals("https://preview.redd.it/item1.jpg?width=1080&format=pjpg&auto=webp", item.downloadUrls[0])
        assertEquals("https://preview.redd.it/item2.jpg?width=1080&format=pjpg&auto=webp", item.downloadUrls[1])
        assertNotNull(item.formatOptions)
        assertEquals("reddit_all_photos", item.formatOptions.first().id)
    }
}
