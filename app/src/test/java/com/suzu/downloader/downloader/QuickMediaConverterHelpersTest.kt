package com.suzu.downloader.downloader

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickMediaConverterHelpersTest {

    @Test
    fun `parseTimestampInputToMs handles seconds, mm_ss, hh_mm_ss, and invalid inputs`() {
        assertEquals(0L, QuickMediaConverter.parseTimestampInputToMs("0"))
        assertEquals(45_000L, QuickMediaConverter.parseTimestampInputToMs("45"))
        assertEquals(45_500L, QuickMediaConverter.parseTimestampInputToMs("45.5"))
        assertEquals(45_500L, QuickMediaConverter.parseTimestampInputToMs("45,5"))
        assertEquals(83_000L, QuickMediaConverter.parseTimestampInputToMs("1:23"))
        assertEquals(83_000L, QuickMediaConverter.parseTimestampInputToMs("01:23"))
        assertEquals(3_723_000L, QuickMediaConverter.parseTimestampInputToMs("1:02:03"))

        assertNull(QuickMediaConverter.parseTimestampInputToMs(""))
        assertNull(QuickMediaConverter.parseTimestampInputToMs("-5"))
        assertNull(QuickMediaConverter.parseTimestampInputToMs("1:75"))
        assertNull(QuickMediaConverter.parseTimestampInputToMs("abc"))
        assertNull(QuickMediaConverter.parseTimestampInputToMs("1:2:3:4"))
    }

    @Test
    fun `extractFirstTikTokUrl extracts clean link from share captions and direct URLs`() {
        assertEquals(
            "https://vt.tiktok.com/ZSGPLbYQo/",
            QuickMediaConverter.extractFirstTikTokUrl("Cek sound ini https://vt.tiktok.com/ZSGPLbYQo/ #fyp"),
        )
        assertEquals(
            "https://www.tiktok.com/music/original-sound-7123456789012345678",
            QuickMediaConverter.extractFirstTikTokUrl("https://www.tiktok.com/music/original-sound-7123456789012345678."),
        )
        assertNull(QuickMediaConverter.extractFirstTikTokUrl("lofi beats slowed reverb"))
        assertNull(QuickMediaConverter.extractFirstTikTokUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun `extractYouTubeVideoId parses standard, short, and YT Music URLs`() {
        assertEquals(
            "dQw4w9WgXcQ",
            QuickMediaConverter.extractYouTubeVideoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=123"),
        )
        assertEquals(
            "dQw4w9WgXcQ",
            QuickMediaConverter.extractYouTubeVideoId("https://youtu.be/dQw4w9WgXcQ?t=10"),
        )
        assertNull(QuickMediaConverter.extractYouTubeVideoId("https://vt.tiktok.com/ZSGPLbYQo/"))
    }

    @Test
    fun `slideshow canvas dimensions stay multiples of 16 for all aspect presets`() {
        val portrait = PhotoMusicVideoEncoder.computeCanvasDimensions(1000, 500, SlideshowAspectMode.PORTRAIT_9_16, true)
        assertEquals(720 to 1280, portrait)
        assertEquals(0, portrait.first % 16)
        assertEquals(0, portrait.second % 16)

        val square = PhotoMusicVideoEncoder.computeCanvasDimensions(1000, 500, SlideshowAspectMode.SQUARE_1_1, true)
        assertEquals(1024 to 1024, square)

        val landscape = PhotoMusicVideoEncoder.computeCanvasDimensions(500, 1000, SlideshowAspectMode.LANDSCAPE_16_9, true)
        assertEquals(1280 to 720, landscape)
    }

    @Test
    fun `computeCenterFitBounds preserves aspect ratio centered in canvas`() {
        // Landscape photo (1600x800) inside square canvas (1000x1000) -> 1000x500 centered vertically (top=250, bottom=750)
        assertArrayEquals(
            intArrayOf(0, 250, 1000, 750),
            PhotoMusicVideoEncoder.computeCenterFitBounds(1600, 800, 1000, 1000),
        )
        // Portrait photo (500x1000) inside landscape canvas (1000x500) -> 250x500 centered horizontally (left=375, right=625)
        assertArrayEquals(
            intArrayOf(375, 0, 625, 500),
            PhotoMusicVideoEncoder.computeCenterFitBounds(500, 1000, 1000, 500),
        )
    }

    @Test
    fun `computeSlideshowFramePlan divides slides evenly and eases crossfade only between adjacent slides`() {
        // 3 slides across 60 frames (20 frames/slide), 4 transition frames
        val midSlide0 = PhotoMusicVideoEncoder.computeSlideshowFramePlan(5, totalFrames = 60, slideCount = 3, transitionFrames = 4)
        assertEquals(0, midSlide0.currentIndex)
        assertNull(midSlide0.nextIndex)
        assertEquals(0f, midSlide0.nextAlpha, 1e-6f)

        val trans0to1 = PhotoMusicVideoEncoder.computeSlideshowFramePlan(18, totalFrames = 60, slideCount = 3, transitionFrames = 4)
        assertEquals(0, trans0to1.currentIndex)
        assertEquals(1, trans0to1.nextIndex)
        assertTrue(trans0to1.nextAlpha > 0f && trans0to1.nextAlpha < 1f)

        // Last slide should never fade into a non-existent next slide
        val endLastSlide = PhotoMusicVideoEncoder.computeSlideshowFramePlan(59, totalFrames = 60, slideCount = 3, transitionFrames = 4)
        assertEquals(2, endLastSlide.currentIndex)
        assertNull(endLastSlide.nextIndex)
        assertEquals(0f, endLastSlide.nextAlpha, 1e-6f)
    }
}
