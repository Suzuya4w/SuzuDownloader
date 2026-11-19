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
}
