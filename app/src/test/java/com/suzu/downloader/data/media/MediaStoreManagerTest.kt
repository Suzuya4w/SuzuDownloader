package com.suzu.downloader.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaStoreManagerTest {

    @Test
    fun resolveRelativeSubDir_withoutGroupByPlatform_returnsDefaultSubdirs() {
        assertEquals(
            "Movies/SuzuDownloader",
            MediaStoreManager.resolveRelativeSubDir("video.mp4", isVideo = true, platform = "TikTok", groupByPlatform = false)
        )
        assertEquals(
            "Pictures/SuzuDownloader",
            MediaStoreManager.resolveRelativeSubDir("photo.jpg", isVideo = false, platform = "Instagram", groupByPlatform = false)
        )
        assertEquals(
            "Music/SuzuDownloader",
            MediaStoreManager.resolveRelativeSubDir("audio.mp3", isVideo = false, platform = "YouTube", groupByPlatform = false)
        )
        assertEquals(
            "Download/SuzuDownloader",
            MediaStoreManager.resolveRelativeSubDir("document.pdf", isVideo = false, platform = "Direct", groupByPlatform = false)
        )
    }

    @Test
    fun resolveRelativeSubDir_withGroupByPlatform_appendsSanitizedPlatformName() {
        assertEquals(
            "Movies/SuzuDownloader/TikTok",
            MediaStoreManager.resolveRelativeSubDir("video.mp4", isVideo = true, platform = "TikTok", groupByPlatform = true)
        )
        assertEquals(
            "Pictures/SuzuDownloader/Instagram",
            MediaStoreManager.resolveRelativeSubDir("photo.png", isVideo = false, platform = "Instagram", groupByPlatform = true)
        )
        assertEquals(
            "Music/SuzuDownloader/YouTube",
            MediaStoreManager.resolveRelativeSubDir("song.m4a", isVideo = false, platform = "YouTube", groupByPlatform = true)
        )
        assertEquals(
            "Movies/SuzuDownloader/XTwitter",
            MediaStoreManager.resolveRelativeSubDir("clip.mp4", isVideo = true, platform = "X / Twitter", groupByPlatform = true)
        )
    }

    @Test
    fun resolveRelativeSubDir_withGroupByPlatform_blankPlatformFallsBackToBaseDir() {
        assertEquals(
            "Movies/SuzuDownloader",
            MediaStoreManager.resolveRelativeSubDir("video.mp4", isVideo = true, platform = null, groupByPlatform = true)
        )
        assertEquals(
            "Movies/SuzuDownloader",
            MediaStoreManager.resolveRelativeSubDir("video.mp4", isVideo = true, platform = "   ", groupByPlatform = true)
        )
    }

    @Test
    fun columnDescription_matchesExpectedMediaProviderColumn() {
        assertEquals("description", MediaStoreManager.COLUMN_DESCRIPTION)
    }

    @Test
    fun supportsDescriptionColumn_onlyEnabledForVideoAndImage() {
        assertTrue(MediaStoreManager.supportsDescriptionColumn(isAudio = false, isArchiveOrDoc = false, isVideo = true, isImage = false))
        assertTrue(MediaStoreManager.supportsDescriptionColumn(isAudio = false, isArchiveOrDoc = false, isVideo = false, isImage = true))
        assertFalse(MediaStoreManager.supportsDescriptionColumn(isAudio = true, isArchiveOrDoc = false, isVideo = false, isImage = false))
        assertFalse(MediaStoreManager.supportsDescriptionColumn(isAudio = false, isArchiveOrDoc = true, isVideo = false, isImage = false))
        assertFalse(MediaStoreManager.supportsDescriptionColumn(isAudio = false, isArchiveOrDoc = false, isVideo = false, isImage = false))
    }

    @Test
    fun descriptionPrefixExtraction_extractsUrlCorrectly() {
        val sampleUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        val columnValue = "suzu_url:$sampleUrl"
        assertTrue(columnValue.startsWith("suzu_url:"))
        val extracted = columnValue.removePrefix("suzu_url:").trim()
        assertEquals(sampleUrl, extracted)
    }
}
