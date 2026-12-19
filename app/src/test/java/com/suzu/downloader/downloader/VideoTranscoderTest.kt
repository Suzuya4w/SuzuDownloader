package com.suzu.downloader.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTranscoderTest {

    @Test
    fun `computeCompressedDimensions downscales portrait and landscape by short side and keeps even dimensions`() {
        // Landscape 1080p -> 720p
        assertEquals(1280 to 720, VideoTranscoder.computeCompressedDimensions(1920, 1080, 720))
        // Portrait 1080p -> 720p
        assertEquals(720 to 1280, VideoTranscoder.computeCompressedDimensions(1080, 1920, 720))
        // Landscape 4K -> 1080p
        assertEquals(1920 to 1080, VideoTranscoder.computeCompressedDimensions(3840, 2160, 1080))
        // Portrait 1080p -> 480p (short side = 480, long side = 854 even)
        val (w480, h480) = VideoTranscoder.computeCompressedDimensions(1080, 1920, 480)
        assertEquals(480, w480)
        assertEquals(0, h480 % 2)
        assertTrue(h480 in 852..854)
    }

    @Test
    fun `computeCompressedDimensions never upscales small videos`() {
        assertEquals(640 to 360, VideoTranscoder.computeCompressedDimensions(640, 360, 720))
        assertEquals(480 to 854, VideoTranscoder.computeCompressedDimensions(480, 854, 1080))
        // Odd dimensions are aligned to even without upscaling
        assertEquals(480 to 852, VideoTranscoder.computeCompressedDimensions(481, 853, 1080))
    }

    @Test
    fun `computeTargetVideoBitrate respects preset hierarchy and caps below low source bitrate`() {
        val high = VideoTranscoder.computeTargetVideoBitrate(1920, 1080, VideoCompressPreset.HIGH_1080P, 15_000_000)
        val balanced = VideoTranscoder.computeTargetVideoBitrate(1280, 720, VideoCompressPreset.BALANCED_720P, 15_000_000)
        val social = VideoTranscoder.computeTargetVideoBitrate(854, 480, VideoCompressPreset.SOCIAL_480P, 15_000_000)
        val compact = VideoTranscoder.computeTargetVideoBitrate(640, 360, VideoCompressPreset.COMPACT_360P, 15_000_000)

        assertTrue(high > balanced)
        assertTrue(balanced > social)
        assertTrue(social > compact)

        // Low-bitrate source should not be inflated above source bitrate
        val lowSrcCap = VideoTranscoder.computeTargetVideoBitrate(1280, 720, VideoCompressPreset.BALANCED_720P, 1_000_000)
        assertTrue("Expected $lowSrcCap < 1_000_000", lowSrcCap < 1_000_000)
        assertTrue("Expected $lowSrcCap >= 300_000", lowSrcCap >= 300_000)
    }

    @Test
    fun `estimateCompressedFileSizeBytes shrinks when stripping audio or picking smaller preset`() {
        val durMs = 60_000L
        val withAudio720 = VideoTranscoder.estimateCompressedFileSizeBytes(
            durationMs = durMs,
            srcWidth = 1920,
            srcHeight = 1080,
            sourceBitrateBps = 10_000_000,
            preset = VideoCompressPreset.BALANCED_720P,
            stripAudio = false,
        )
        val muted720 = VideoTranscoder.estimateCompressedFileSizeBytes(
            durationMs = durMs,
            srcWidth = 1920,
            srcHeight = 1080,
            sourceBitrateBps = 10_000_000,
            preset = VideoCompressPreset.BALANCED_720P,
            stripAudio = true,
        )
        val withAudio480 = VideoTranscoder.estimateCompressedFileSizeBytes(
            durationMs = durMs,
            srcWidth = 1920,
            srcHeight = 1080,
            sourceBitrateBps = 10_000_000,
            preset = VideoCompressPreset.SOCIAL_480P,
            stripAudio = false,
        )

        assertTrue(withAudio720 > muted720)
        assertTrue(withAudio720 > withAudio480)
        assertEquals(0L, VideoTranscoder.estimateCompressedFileSizeBytes(0L, 1920, 1080, 10_000_000, VideoCompressPreset.BALANCED_720P, false))
    }

    @Test
    fun `normalizeTrimRange clamps out of bounds and enforces minimum clip span`() {
        assertEquals(5_000L to 15_000L, VideoTranscoder.normalizeTrimRange(5_000L, 15_000L, 30_000L))
        assertEquals(0L to 30_000L, VideoTranscoder.normalizeTrimRange(-2_000L, 99_000L, 30_000L))
        // Start too close to end enforces minDurationMs = 1000
        assertEquals(29_000L to 30_000L, VideoTranscoder.normalizeTrimRange(29_800L, 30_000L, 30_000L))
        // End before start expands to start + minDurationMs
        assertEquals(10_000L to 11_000L, VideoTranscoder.normalizeTrimRange(10_000L, 8_000L, 30_000L))
    }
}
