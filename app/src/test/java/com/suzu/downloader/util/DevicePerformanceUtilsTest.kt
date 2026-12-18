package com.suzu.downloader.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DevicePerformanceUtilsTest {

    @Test
    fun detectTier_pocoM3_4gb_returnsLowEnd() {
        val tier = DevicePerformanceUtils.detectTierFromSignals(
            isLowRamDevice = false,
            totalMemBytes = 3_800_000_000L,
            socModel = "SM6115",
            board = "bengal",
            hardware = "qcom",
            sdkInt = 31,
            mediaPerformanceClass = 0,
        )
        assertEquals(MusicVisualPerformanceTier.LOW_END, tier)
    }

    @Test
    fun detectTier_pocoM3_6gb_returnsLowEndViaSocOrBoard() {
        val tierAndroid12 = DevicePerformanceUtils.detectTierFromSignals(
            isLowRamDevice = false,
            totalMemBytes = 5_800_000_000L,
            socModel = "SM6115",
            board = "bengal",
            hardware = "qcom",
            sdkInt = 31,
            mediaPerformanceClass = 0,
        )
        assertEquals(MusicVisualPerformanceTier.LOW_END, tierAndroid12)

        val tierAndroid11 = DevicePerformanceUtils.detectTierFromSignals(
            isLowRamDevice = false,
            totalMemBytes = 5_800_000_000L,
            socModel = "",
            board = "bengal",
            hardware = "qcom",
            sdkInt = 30,
            mediaPerformanceClass = 0,
        )
        assertEquals(MusicVisualPerformanceTier.LOW_END, tierAndroid11)
    }

    @Test
    fun detectTier_midrange6gbWithoutPerfClass_returnsBalanced() {
        val tier = DevicePerformanceUtils.detectTierFromSignals(
            isLowRamDevice = false,
            totalMemBytes = 5_900_000_000L,
            socModel = "SM7325",
            board = "lahaina",
            hardware = "qcom",
            sdkInt = 33,
            mediaPerformanceClass = 0,
        )
        assertEquals(MusicVisualPerformanceTier.BALANCED, tier)
    }

    @Test
    fun detectTier_flagship_returnsHigh() {
        val tier = DevicePerformanceUtils.detectTierFromSignals(
            isLowRamDevice = false,
            totalMemBytes = 12_000_000_000L,
            socModel = "SM8550",
            board = "kalama",
            hardware = "qcom",
            sdkInt = 34,
            mediaPerformanceClass = 33,
        )
        assertEquals(MusicVisualPerformanceTier.HIGH, tier)
    }

    @Test
    fun profileForTier_preservesFullEffectsOnHighAndOptimizesLowEnd() {
        val high = DevicePerformanceUtils.profileForTier(MusicVisualPerformanceTier.HIGH, sdkInt = 33)
        assertTrue(high.enableRealtimeBlur)
        assertFalse(high.pauseBackgroundAnimationsOnOverlay)
        assertEquals(0L, high.discRotationMinFrameIntervalNanos)
        assertTrue(high.enableAnimatedQueueBorderMotion)
        assertTrue(high.enableStyleMorphSizeTransform)

        val balanced = DevicePerformanceUtils.profileForTier(MusicVisualPerformanceTier.BALANCED, sdkInt = 33)
        assertFalse(balanced.enableRealtimeBlur)
        assertTrue(balanced.pauseBackgroundAnimationsOnOverlay)
        assertTrue(balanced.enableAnimatedQueueBorderMotion)
        assertFalse(balanced.enableStyleMorphSizeTransform)

        val lowEnd = DevicePerformanceUtils.profileForTier(MusicVisualPerformanceTier.LOW_END, sdkInt = 33)
        assertFalse(lowEnd.enableRealtimeBlur)
        assertTrue(lowEnd.pauseBackgroundAnimationsOnOverlay)
        assertFalse(lowEnd.enableAnimatedQueueBorderMotion)
        assertFalse(lowEnd.enableStyleMorphSizeTransform)
        assertTrue(lowEnd.discRotationMinFrameIntervalNanos >= 30_000_000L)
        assertTrue(lowEnd.spectrumMinFrameIntervalNanos >= 30_000_000L)
    }
}
