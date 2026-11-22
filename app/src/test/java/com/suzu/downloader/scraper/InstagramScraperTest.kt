package com.suzu.downloader.scraper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramScraperTest {

    private val scraper = InstagramScraper()

    @Test
    fun parseEmbedHtml_withSingleVideo_extractsVideoAndAudioOptions() {
        val sampleHtml = """
            <!DOCTYPE html><html><body>
            <video class="EmbeddedMediaVideo" src="https://instagram.com/videos/reel_123.mp4"></video>
            <img class="EmbeddedMediaImage" src="https://instagram.com/thumbs/thumb_123.jpg" />
            </body></html>
        """.trimIndent()

        val item = scraper.parseEmbedHtml(sampleHtml, "reel123")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals(1, item.downloadUrls.size)
        assertEquals("https://instagram.com/videos/reel_123.mp4", item.downloadUrls.first())
        assertEquals("Instagram", item.sourcePlatform)
        assertFalse(item.isCarousel)

        assertTrue(item.formatOptions.any { it.id == "ig_video" })
        assertTrue(item.formatOptions.any { it.id == "ig_audio" })
    }

    @Test
    fun parseEmbedHtml_withCarouselSidecarJson_extractsAllSlidesAndMarksCarousel() {
        val sampleHtml = """
            <!DOCTYPE html><html><body>
            <script>
            window.__additionalDataLoaded('/p/carousel123/', {"shortcode_media":{
                "__typename": "GraphSidecar",
                "edge_sidecar_to_children": {
                    "edges": [
                        {"node": {"is_video": false, "display_url": "https://instagram.com/photos/slide1.jpg"}},
                        {"node": {"is_video": false, "display_url": "https://instagram.com/photos/slide2.jpg"}},
                        {"node": {"is_video": true, "video_url": "https://instagram.com/videos/slide3.mp4", "display_url": "https://instagram.com/photos/slide3_thumb.jpg"}}
                    ]
                }
            }});
            </script>
            </body></html>
        """.trimIndent()

        val item = scraper.parseEmbedHtml(sampleHtml, "carousel123")
        assertNotNull(item)
        item!!

        assertEquals(3, item.downloadUrls.size)
        assertEquals("https://instagram.com/photos/slide1.jpg", item.downloadUrls[0])
        assertEquals("https://instagram.com/photos/slide2.jpg", item.downloadUrls[1])
        assertEquals("https://instagram.com/videos/slide3.mp4", item.downloadUrls[2])
        assertTrue("Harus ditandai sebagai carousel", item.isCarousel)
        assertTrue(item.formatOptions.any { it.id == "ig_all_slides" })
    }

    @Test
    fun parseEmbedHtml_withMultipleSlideImagesInDom_extractsAllDistinctImages() {
        val sampleHtml = """
            <!DOCTYPE html><html><body>
            <img class="EmbeddedMediaImage" src="https://instagram.com/photos/photo_a.jpg" />
            <img class="EmbeddedMediaImage" src="https://instagram.com/photos/photo_b.jpg" />
            <img class="Avatar" src="https://instagram.com/profiles/s150x150/avatar.jpg" />
            </body></html>
        """.trimIndent()

        val item = scraper.parseEmbedHtml(sampleHtml, "multi456")
        assertNotNull(item)
        item!!

        assertEquals(2, item.downloadUrls.size)
        assertEquals("https://instagram.com/photos/photo_a.jpg", item.downloadUrls[0])
        assertEquals("https://instagram.com/photos/photo_b.jpg", item.downloadUrls[1])
        assertTrue(item.isCarousel)
    }

    @Test
    fun parseInstagramApiResponse_itemsFormat_withVideo_extractsSuccessfully() {
        val json = """
            {
                "items": [
                    {
                        "pk": "12345678",
                        "media_type": 2,
                        "video_versions": [
                            {"url": "https://instagram.faal.net/video_1080p.mp4", "width": 1080, "height": 1920},
                            {"url": "https://instagram.faal.net/video_720p.mp4", "width": 720, "height": 1280}
                        ],
                        "image_versions2": {
                            "candidates": [
                                {"url": "https://instagram.faal.net/thumb.jpg", "width": 1080, "height": 1920}
                            ]
                        }
                    }
                ]
            }
        """.trimIndent()

        val item = scraper.parseInstagramApiResponse(json, "reel_private_1")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("https://instagram.faal.net/video_1080p.mp4", item.downloadUrls.first())
        assertEquals("https://instagram.faal.net/thumb.jpg", item.thumbnailUri)
        assertFalse(item.isCarousel)
    }

    @Test
    fun parseInstagramApiResponse_itemsFormat_withCarousel_extractsAllSlides() {
        val json = """
            {
                "items": [
                    {
                        "pk": "98765",
                        "media_type": 8,
                        "carousel_media": [
                            {
                                "image_versions2": {
                                    "candidates": [{"url": "https://instagram.faal.net/slide_1.jpg"}]
                                }
                            },
                            {
                                "video_versions": [{"url": "https://instagram.faal.net/slide_2.mp4"}],
                                "image_versions2": {
                                    "candidates": [{"url": "https://instagram.faal.net/slide_2_thumb.jpg"}]
                                }
                            }
                        ]
                    }
                ]
            }
        """.trimIndent()

        val item = scraper.parseInstagramApiResponse(json, "carousel_private")
        assertNotNull(item)
        item!!

        assertTrue(item.isCarousel)
        assertEquals(2, item.downloadUrls.size)
        assertEquals("https://instagram.faal.net/slide_1.jpg", item.downloadUrls[0])
        assertEquals("https://instagram.faal.net/slide_2.mp4", item.downloadUrls[1])
    }

    @Test
    fun parseInstagramApiResponse_graphqlFormat_extractsCorrectly() {
        val json = """
            {
                "graphql": {
                    "shortcode_media": {
                        "is_video": true,
                        "video_url": "https://instagram.faal.net/graphql_video.mp4",
                        "display_url": "https://instagram.faal.net/graphql_poster.jpg"
                    }
                }
            }
        """.trimIndent()

        val item = scraper.parseInstagramApiResponse(json, "graphql_shortcode")
        assertNotNull(item)
        item!!

        assertTrue(item.isVideo)
        assertEquals("https://instagram.faal.net/graphql_video.mp4", item.downloadUrls.first())
    }
}
