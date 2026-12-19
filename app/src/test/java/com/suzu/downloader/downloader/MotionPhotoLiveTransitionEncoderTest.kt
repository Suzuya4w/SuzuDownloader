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
    fun computeTransitionProgress_shortClipClampsTransitionTo70Percent() {
        val clipDur = 1_000_000L // 1.0s -> max 70% = 700ms (starts at 300ms)
        assertEquals(0f, MotionPhotoLiveTransitionEncoder.computeTransitionProgress(250_000L, clipDur, 2_000_000L), 1e-4f)
        assertEquals(0.5f, MotionPhotoLiveTransitionEncoder.computeTransitionProgress(650_000L, clipDur, 2_000_000L), 1e-3f)
        assertEquals(1f, MotionPhotoLiveTransitionEncoder.computeTransitionProgress(1_000_000L, clipDur, 2_000_000L), 1e-4f)
    }

    @Test
    fun computeHoldFrameCount_scalesWithHoldDurationAndFps() {
        val step30fps = 33_333L
        assertEquals(15, MotionPhotoLiveTransitionEncoder.computeHoldFrameCount(500_000L, step30fps))
        assertEquals(30, MotionPhotoLiveTransitionEncoder.computeHoldFrameCount(1_000_000L, step30fps))
        assertEquals(3, MotionPhotoLiveTransitionEncoder.computeHoldFrameCount(0L, step30fps))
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

    @Test
    fun computeCenterCropRect_preservesAspectRatioWithoutStretching() {
        // 4:3 photo (4000x3000) into 9:16 portrait video (1080x1920) -> crops sides symmetrically
        val rect = MotionPhotoLiveTransitionEncoder.computeCenterCropRect(4000, 3000, 1080, 1920)
        assertEquals(0, rect[1])
        assertEquals(3000, rect[3])
        assertEquals(1688, rect[2]) // 3000 * 9/16 = 1687.5 -> 1688
        assertEquals((4000 - 1688) / 2, rect[0])

        // Tall 9:16 photo into 16:9 landscape video -> crops top & bottom symmetrically
        val rect2 = MotionPhotoLiveTransitionEncoder.computeCenterCropRect(1080, 1920, 1920, 1080)
        assertEquals(0, rect2[0])
        assertEquals(1080, rect2[2])
        assertEquals(608, rect2[3]) // 1080 * 9/16 = 607.5 -> 608
        assertEquals((1920 - 608) / 2, rect2[1])
    }

    @Test
    fun computeLaplacianSharpness_scoresSharpEdgesMuchHigherThanBlurryFlatFrame() {
        val w = 16
        val h = 16
        // Flat / blurry frame: smooth gradient
        val blurry = IntArray(w * h) { idx -> 120 + (idx % w) }
        // Crisp frame: high-contrast checkerboard edges
        val sharp = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if ((x + y) % 2 == 0) 240 else 20
        }
        val blurScore = QuickMediaConverter.computeLaplacianSharpness(blurry, w, h)
        val sharpScore = QuickMediaConverter.computeLaplacianSharpness(sharp, w, h)
        assert(sharpScore > blurScore * 100.0) { "Expected sharp ($sharpScore) >> blurry ($blurScore)" }
    }

    @Test
    fun adaptiveUnsharpMask_enhancesEdgesWhileLeavingSmoothGradientsClean() {
        val w = 12
        val h = 12
        // Soft step edge: left half = 80, right half = 180
        val stepPixels = IntArray(w * h) { idx ->
            val x = idx % w
            val v = if (x < w / 2) 80 else 180
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val sharpened = QuickMediaConverter.applyAdaptiveUnsharpMask(
            srcPixels = stepPixels,
            width = w,
            height = h,
            amount = CoverSharpenLevel.MEDIUM.amount,
            noiseThreshold = CoverSharpenLevel.MEDIUM.noiseThreshold,
        )
        // Pixel right on the bright side of the edge (x = 6, y = 6) should pop brighter than 180
        val brightEdgeR = (sharpened[6 * w + 6] shr 16) and 0xFF
        val darkEdgeR = (sharpened[6 * w + 5] shr 16) and 0xFF
        assert(brightEdgeR > 180) { "Expected bright edge > 180, got $brightEdgeR" }
        assert(darkEdgeR < 80) { "Expected dark edge < 80, got $darkEdgeR" }

        // Smooth low-contrast gradient (diff <= 1) must stay 100% untouched (zero noise amplification)
        val smooth = IntArray(w * h) { idx ->
            val v = 100 + (idx % w)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val smoothOut = QuickMediaConverter.applyAdaptiveUnsharpMask(
            srcPixels = smooth,
            width = w,
            height = h,
            amount = CoverSharpenLevel.STRONG.amount,
            noiseThreshold = CoverSharpenLevel.STRONG.noiseThreshold,
        )
        assertEquals(smooth.toList(), smoothOut.toList())
    }
}
