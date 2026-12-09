package com.suzu.downloader.data.repository

import com.suzu.downloader.ui.viewer.MediaSlide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPlaybackPositionRepositoryTest {

    @Test
    fun buildTrackKey_ignoresTokenQueryParamsForStreamsAndIsolatesEpisodes() {
        val ep1FirstSniff = MediaSlide(
            id = 1L,
            fileName = "Episode 1.m3u8",
            mediaUri = "https://cdn.example.com/v1/ep1.m3u8?token=abc123&exp=111",
            isVideo = true,
            sourceUrl = "https://anime.example.com/watch/ep-1?ref=home",
        )
        val ep1SecondSniff = MediaSlide(
            id = 2L,
            fileName = "Episode 1.m3u8",
            mediaUri = "https://cdn.example.com/v1/ep1.m3u8?token=xyz999&exp=999",
            isVideo = true,
            sourceUrl = "https://anime.example.com/watch/ep-1",
        )
        val ep2 = MediaSlide(
            id = 3L,
            fileName = "Episode 2.m3u8",
            mediaUri = "https://cdn.example.com/v1/ep2.m3u8?token=xyz999",
            isVideo = true,
            sourceUrl = "https://anime.example.com/watch/ep-2",
        )

        val k1 = VideoPlaybackPositionRepository.buildTrackKey(ep1FirstSniff, isStreaming = true)
        val k1Refreshed = VideoPlaybackPositionRepository.buildTrackKey(ep1SecondSniff, isStreaming = true)
        val k2 = VideoPlaybackPositionRepository.buildTrackKey(ep2, isStreaming = true)

        assertEquals(k1, k1Refreshed)
        assertNotEquals(k1, k2)
    }

    @Test
    fun isNearEnd_detectsTailMarginAndPercentage() {
        assertFalse(VideoPlaybackPositionRepository.isNearEnd(60_000L, 1_200_000L))
        assertTrue(VideoPlaybackPositionRepository.isNearEnd(1_188_000L, 1_200_000L))
        assertTrue(VideoPlaybackPositionRepository.isNearEnd(93_000L, 100_000L))
    }

    @Test
    fun upsertAndPrune_enforcesMinPositionDedupeTtlAndCap() {
        val now = 1_000_000_000L
        val existing = listOf(
            VideoResumeEntry("k1", 45_000L, 500_000L, now - 10_000L),
            VideoResumeEntry("expired", 90_000L, 500_000L, now - VideoPlaybackPositionRepository.ENTRY_TTL_MS - 1_000L),
        )
        val incomingShort = VideoResumeEntry("k2", 2_000L, 500_000L, now)
        val incomingValid = VideoResumeEntry("k1", 120_000L, 500_000L, now)

        val afterShort = VideoPlaybackPositionRepository.upsertAndPrune(existing, incomingShort, nowMs = now)
        assertEquals(1, afterShort.size)
        assertEquals("k1", afterShort[0].key)

        val afterValid = VideoPlaybackPositionRepository.upsertAndPrune(afterShort, incomingValid, nowMs = now)
        assertEquals(1, afterValid.size)
        assertEquals(120_000L, afterValid[0].positionMs)
    }
}
