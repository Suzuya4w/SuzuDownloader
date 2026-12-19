package com.suzu.downloader.sniffer

import com.suzu.downloader.ui.browser.SnifferMediaTypeFilter
import com.suzu.downloader.ui.browser.matchesSnifferTypeFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SniffedSubtitleHelperTest {

    @Test
    fun `isCandidateSubtitleUrl accepts valid subtitle files and rejects storyboards and HLS segments`() {
        assertTrue(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/subs/indonesian.vtt"))
        assertTrue(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/subs/ep01_en.srt?token=abc"))
        assertTrue(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/subs/movie.ass"))
        assertTrue(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/subs/dialog.ssa"))
        assertTrue(WebMediaSniffer.isCandidateMediaUrl("https://cdn.example.com/subs/id.vtt"))

        // Reject thumbnail / storyboard VTTs
        assertFalse(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/thumbs/sprite.vtt"))
        assertFalse(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/video/thumbnails.vtt"))
        assertFalse(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/video/storyboard_0.vtt"))
        assertFalse(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/video/chapters.vtt"))
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://cdn.example.com/thumbs/sprite.vtt"))

        // Reject HLS segmented WebVTT chunks
        assertFalse(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/hls/seg_001.vtt"))
        assertFalse(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/hls/chunk-12.vtt"))
        assertFalse(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/hls/00001.vtt"))
        assertFalse(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/hls/12.vtt"))

        // Reject blob / data / non-subtitle
        assertFalse(SniffedSubtitleHelper.isCandidateSubtitleUrl("blob:https://example.com/sub.vtt"))
        assertFalse(SniffedSubtitleHelper.isCandidateSubtitleUrl("https://cdn.example.com/video/movie.mp4"))
    }

    @Test
    fun `extractLanguageLabel detects language from html attributes, query params, and filename`() {
        assertEquals(
            "Indonesian",
            SniffedSubtitleHelper.extractLanguageLabel(
                url = "https://cdn.example.com/tracks/1.vtt",
                htmlLabel = "Bahasa Indonesia",
                htmlSrcLang = "id",
            )
        )
        assertEquals(
            "English",
            SniffedSubtitleHelper.extractLanguageLabel(
                url = "https://cdn.example.com/tracks/1.vtt",
                htmlSrcLang = "en-US",
            )
        )
        assertEquals(
            "Japanese",
            SniffedSubtitleHelper.extractLanguageLabel(
                url = "https://cdn.example.com/sub?lang=ja",
            )
        )
        assertEquals(
            "Indonesian",
            SniffedSubtitleHelper.extractLanguageLabel(
                url = "https://cdn.example.com/subs/anime_ep01_id.srt",
            )
        )
        assertEquals(
            "Korean",
            SniffedSubtitleHelper.extractLanguageLabel(
                url = "https://cdn.example.com/subs/korean.vtt",
            )
        )
    }

    @Test
    fun `pickBestSubtitleForVideo prefers same page and preferred language and ignores unrelated domains`() {
        val video = SniffedMediaItem(
            id = "v1",
            url = "https://stream.cdn.com/ep01/master.m3u8",
            title = "Anime Episode 01",
            pageUrl = "https://watch.example.com/anime/ep-01",
            isHls = true,
            isVideo = true,
        )
        val subEnSamePage = SniffedMediaItem(
            id = "s1",
            url = "https://sub.cdn.com/ep01_en.vtt",
            title = "Anime Episode 01 [English].vtt",
            pageUrl = "https://watch.example.com/anime/ep-01",
            isVideo = false,
            isSubtitle = true,
            subtitleLanguage = "English",
        )
        val subIdSamePage = SniffedMediaItem(
            id = "s2",
            url = "https://sub.cdn.com/ep01_id.srt",
            title = "Anime Episode 01 [Indonesian].srt",
            pageUrl = "https://watch.example.com/anime/ep-01",
            isVideo = false,
            isSubtitle = true,
            subtitleLanguage = "Indonesian",
        )
        val subOtherSite = SniffedMediaItem(
            id = "s3",
            url = "https://other.site.net/movie_id.srt",
            title = "Other Movie [Indonesian].srt",
            pageUrl = "https://other.site.net/watch/999",
            isVideo = false,
            isSubtitle = true,
            subtitleLanguage = "Indonesian",
        )

        val picked = SniffedSubtitleHelper.pickBestSubtitleForVideo(
            videoItem = video,
            allItems = listOf(video, subEnSamePage, subIdSamePage, subOtherSite),
            preferredLanguageLabels = listOf("Indonesian", "English"),
        )
        assertNotNull(picked)
        assertEquals("s2", picked!!.id)

        // When only unrelated site subtitle exists, return null
        val none = SniffedSubtitleHelper.pickBestSubtitleForVideo(
            videoItem = video,
            allItems = listOf(video, subOtherSite),
        )
        assertNull(none)
    }

    @Test
    fun `isLikelyValidSubtitlePayload accepts vtt srt ass and rejects html error pages`() {
        assertTrue(SniffedSubtitleHelper.isLikelyValidSubtitlePayload("WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nHalo".toByteArray()))
        assertTrue(SniffedSubtitleHelper.isLikelyValidSubtitlePayload("1\n00:00:01,000 --> 00:00:03,000\nHello".toByteArray()))
        assertTrue(SniffedSubtitleHelper.isLikelyValidSubtitlePayload("[Script Info]\nTitle: Ep 1\nDialogue: 0,0:00:01.00,0:00:03.00".toByteArray()))
        assertFalse(SniffedSubtitleHelper.isLikelyValidSubtitlePayload("<!DOCTYPE html><html><body>403 Forbidden</body></html>".toByteArray()))
        assertFalse(SniffedSubtitleHelper.isLikelyValidSubtitlePayload("{\"error\":\"unauthorized\"}".toByteArray()))
    }

    @Test
    fun `sniffer type filter isolates subtitle items cleanly`() {
        val sub = SniffedMediaItem(
            id = "sub1",
            url = "https://cdn.example.com/id.vtt",
            mimeType = "text/vtt",
            title = "Episode 1 [Indonesian].vtt",
            pageUrl = "https://watch.example.com/ep1",
            isVideo = false,
            isSubtitle = true,
            subtitleLanguage = "Indonesian",
        )
        assertEquals("VTT", sub.displayExt)
        assertTrue(matchesSnifferTypeFilter(sub, SnifferMediaTypeFilter.ALL))
        assertTrue(matchesSnifferTypeFilter(sub, SnifferMediaTypeFilter.SUBTITLE))
        assertFalse(matchesSnifferTypeFilter(sub, SnifferMediaTypeFilter.VIDEO))
        assertFalse(matchesSnifferTypeFilter(sub, SnifferMediaTypeFilter.AUDIO))
        assertFalse(matchesSnifferTypeFilter(sub, SnifferMediaTypeFilter.ARCHIVE))
    }

    @Test
    fun `reportDirectSubtitleUrl captures track and respects deletion cooldown`() {
        val sniffer = WebMediaSniffer()
        val sub = sniffer.reportDirectSubtitleUrl(
            url = "https://cdn.example.com/subs/id.vtt",
            pageUrl = "https://watch.example.com/ep1",
            pageTitle = "Episode 1",
            htmlLabel = "Indonesia",
            htmlSrcLang = "id",
        )
        assertNotNull(sub)
        assertTrue(sub!!.isSubtitle)
        assertEquals("Indonesian", sub.subtitleLanguage)
        assertEquals("VTT", sub.displayExt)

        // Duplicate ignored
        assertNull(
            sniffer.reportDirectSubtitleUrl(
                url = "https://cdn.example.com/subs/id.vtt?token=new",
                pageUrl = "https://watch.example.com/ep1",
                pageTitle = "Episode 1",
            )
        )

        // Respects deletion tombstone cooldown
        sniffer.removeItem(sub)
        assertNull(
            sniffer.reportDirectSubtitleUrl(
                url = "https://cdn.example.com/subs/id.vtt",
                pageUrl = "https://watch.example.com/ep1",
                pageTitle = "Episode 1",
            )
        )
    }
}
