package com.suzu.downloader.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadHistoryItemTest {

    @Test
    fun isMissingPhysicalFile_completedWithEmptyMediaUri_returnsTrue() {
        val item = DownloadHistoryItem(
            id = 1L,
            fileName = "restored_video.mp4",
            platform = SupportedPlatform.TIKTOK,
            status = "COMPLETED",
            mediaUri = "",
            sourceUrl = "https://www.tiktok.com/@user/video/123"
        )
        assertTrue(item.isMissingPhysicalFile)

        val itemNullUri = item.copy(mediaUri = null)
        assertTrue(itemNullUri.isMissingPhysicalFile)

        val itemBlankUri = item.copy(mediaUri = "   ")
        assertTrue(itemBlankUri.isMissingPhysicalFile)
    }

    @Test
    fun isMissingPhysicalFile_completedWithValidMediaUri_returnsFalse() {
        val item = DownloadHistoryItem(
            id = 1L,
            fileName = "video.mp4",
            platform = SupportedPlatform.TIKTOK,
            status = "COMPLETED",
            mediaUri = "content://media/external/video/media/12345",
            sourceUrl = "https://www.tiktok.com/@user/video/123"
        )
        assertFalse(item.isMissingPhysicalFile)
    }

    @Test
    fun isMissingPhysicalFile_notCompleted_returnsFalse() {
        val failedItem = DownloadHistoryItem(
            id = 2L,
            fileName = "failed.mp4",
            platform = SupportedPlatform.INSTAGRAM,
            status = "FAILED",
            mediaUri = "",
            sourceUrl = "https://instagram.com/p/123"
        )
        assertFalse(failedItem.isMissingPhysicalFile)

        val pausedItem = failedItem.copy(status = "PAUSED")
        assertFalse(pausedItem.isMissingPhysicalFile)
    }

    @Test
    fun mediaTypeCategory_resolvesCorrectly() {
        val videoItem = DownloadHistoryItem(
            id = 1L,
            fileName = "clip.mp4",
            platform = SupportedPlatform.TIKTOK,
            isVideo = true
        )
        assertEquals(MediaTypeCategory.VIDEO, videoItem.mediaTypeCategory)

        val audioItem = DownloadHistoryItem(
            id = 2L,
            fileName = "song.mp3",
            platform = SupportedPlatform.YOUTUBE,
            isVideo = false
        )
        assertEquals(MediaTypeCategory.AUDIO, audioItem.mediaTypeCategory)

        val imageItem = DownloadHistoryItem(
            id = 3L,
            fileName = "photo.jpg",
            platform = SupportedPlatform.INSTAGRAM,
            isVideo = false
        )
        assertEquals(MediaTypeCategory.IMAGE, imageItem.mediaTypeCategory)
    }
}
