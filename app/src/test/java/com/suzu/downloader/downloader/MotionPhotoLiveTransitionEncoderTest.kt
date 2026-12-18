package com.suzu.downloader.downloader

import org.junit.Assert.assertEquals
import org.junit.Test

class MotionPhotoLiveTransitionEncoderTest {

    @Test
    fun computeTransitionProgress_rampsSmoothlyOnlyInFinalWindow() {
        val clipDur = 3_000_000L // 3.0s
        val transDur = 420_000L  // 0.42s (starts at 2.58s)

        assertEquals(0f, MotionPhotoLiveTransitionEncoder.computeTransitionProgress(0L, clipDur, transDur), 1e-4f)
        assertEquals(0f, MotionPhotoLiveTransitionEncoder.computeTransitionProgress(2_580_000L, clipDur, transDur), 1e-4f)
        assertEquals(0.5f, MotionPhotoLiveTransitionEncoder.computeTransitionProgress(2_790_000L, clipDur, transDur), 1e-3f)
        assertEquals(1f, MotionPhotoLiveTransitionEncoder.computeTransitionProgress(3_000_000L, clipDur, transDur), 1e-4f)
        assertEquals(1f, MotionPhotoLiveTransitionEncoder.computeTransitionProgress(3_200_000L, clipDur, transDur), 1e-4f)
    }

    @Test
    fun computeTransitionProgress_shortClipClampsTransitionToHalfDuration() {
        val clipDur = 600_000L // 0.6s -> effective transition = 300ms (starts at 300ms)
        assertEquals(0f, MotionPhotoLiveTransitionEncoder.computeTransitionProgress(250_000L, clipDur, 420_000L), 1e-4f)
        assertEquals(0.5f, MotionPhotoLiveTransitionEncoder.computeTransitionProgress(450_000L, clipDur, 420_000L), 1e-3f)
        assertEquals(1f, MotionPhotoLiveTransitionEncoder.computeTransitionProgress(600_000L, clipDur, 420_000L), 1e-4f)
    }

    @Test
    fun computeInverseCoverRotation_alignsUprightRetrieverBitmapToRawDecoderBuffer() {
        // Portrait phone video: raw H.264 is 1920x1080 with rotation=90 -> retriever returns 1080x1920 upright
        assertEquals(
            270,
            MotionPhotoLiveTransitionEncoder.computeInverseCoverRotationDegrees(
                videoRotationDegrees = 90,
                coverWidth = 1080,
                coverHeight = 1920,
                rawVideoWidth = 1920,
                rawVideoHeight = 1080,
            ),
        )
        // rotation=270 -> inverse is 90
        assertEquals(
            90,
            MotionPhotoLiveTransitionEncoder.computeInverseCoverRotationDegrees(
                videoRotationDegrees = 270,
                coverWidth = 1080,
                coverHeight = 1920,
                rawVideoWidth = 1920,
                rawVideoHeight = 1080,
            ),
        )
        // Rare OEM retriever returning unrotated 1920x1080 -> must NOT double-rotate!
        assertEquals(
            0,
            MotionPhotoLiveTransitionEncoder.computeInverseCoverRotationDegrees(
                videoRotationDegrees = 90,
                coverWidth = 1920,
                coverHeight = 1080,
                rawVideoWidth = 1920,
                rawVideoHeight = 1080,
            ),
        )
        // Landscape 0 deg -> 0, upside-down 180 -> 180
        assertEquals(0, MotionPhotoLiveTransitionEncoder.computeInverseCoverRotationDegrees(0, 1920, 1080, 1920, 1080))
        assertEquals(180, MotionPhotoLiveTransitionEncoder.computeInverseCoverRotationDegrees(180, 1920, 1080, 1920, 1080))
    }

    @Test
    fun computeEvenEncodeDimensions_capsMaxDimAndProducesEvenNumbers() {
        assertEquals(1920 to 1080, MotionPhotoLiveTransitionEncoder.computeEvenEncodeDimensions(1920, 1080))
        assertEquals(1920 to 1080, MotionPhotoLiveTransitionEncoder.computeEvenEncodeDimensions(3840, 2160))
        val (w, h) = MotionPhotoLiveTransitionEncoder.computeEvenEncodeDimensions(1081, 1921)
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)
    }
}
