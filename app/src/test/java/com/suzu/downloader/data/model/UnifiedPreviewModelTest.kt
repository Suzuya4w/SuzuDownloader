package com.suzu.downloader.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedPreviewModelTest {

    @Test
    fun testUnifiedPreviewSheetState_summaryCalculations() {
        val opt1 = MediaFormatOption(
            id = "opt_1080p",
            label = "1080p Full HD",
            downloadUrl = "https://example.com/1080.mp4",
            isVideo = true,
            fileSizeEstimate = 50_000_000L,
        )
        val opt2 = MediaFormatOption(
            id = "opt_720p",
            label = "720p HD",
            downloadUrl = "https://example.com/720.mp4",
            isVideo = true,
            fileSizeEstimate = 25_000_000L,
        )
        val opt3 = MediaFormatOption(
            id = "opt_audio",
            label = "Audio MP3",
            downloadUrl = "https://example.com/audio.mp3",
            isVideo = false,
            fileSizeEstimate = 5_000_000L,
        )

        val item1 = PreviewItemState(
            sourceUrl = "https://youtube.com/watch?v=123",
            platform = SupportedPlatform.YOUTUBE,
            title = "Video YouTube 1",
            formatOptions = listOf(opt1, opt2),
            selectedFormat = opt1,
            isSelected = true,
        )

        val item2 = PreviewItemState(
            sourceUrl = "https://facebook.com/video/456",
            platform = SupportedPlatform.FACEBOOK,
            title = "Video FB 2",
            formatOptions = listOf(opt2),
            selectedFormat = opt2,
            isSelected = true,
        )

        val item3 = PreviewItemState(
            sourceUrl = "https://example.com/sample.apk",
            platform = SupportedPlatform.DIRECT_LINK,
            title = "SampleApp.apk",
            formatOptions = listOf(opt3),
            selectedFormat = opt3,
            isSelected = false, // unselected
        )

        val sheetState = UnifiedPreviewSheetState(
            items = listOf(item1, item2, item3),
            isScheduleMode = true,
        )

        assertTrue(sheetState.isScheduleMode)
        assertEquals(3, sheetState.items.size)
        assertEquals(2, sheetState.selectedCount)
        assertEquals(75_000_000L, sheetState.totalEstimatedBytes)
    }

    @Test
    fun testUnifiedPreviewSheetState_toggleSelection() {
        val opt = MediaFormatOption(
            id = "1",
            label = "Default",
            downloadUrl = "https://example.com/file",
            fileSizeEstimate = 10_000_000L,
        )
        val item = PreviewItemState(
            sourceUrl = "https://example.com",
            platform = SupportedPlatform.DIRECT_LINK,
            title = "Test File",
            formatOptions = listOf(opt),
            selectedFormat = opt,
            isSelected = true,
        )

        val state = UnifiedPreviewSheetState(items = listOf(item), isScheduleMode = false)
        assertFalse(state.isScheduleMode)
        assertEquals(1, state.selectedCount)

        val unselectedItem = item.copy(isSelected = false)
        val updatedState = state.copy(items = listOf(unselectedItem))
        assertEquals(0, updatedState.selectedCount)
        assertEquals(0L, updatedState.totalEstimatedBytes)
    }

    @Test
    fun deferredYouTubeItem_isStreamableWithoutExposingRawWatchUrlInSniffedItem() {
        val deferredOpt = MediaFormatOption(
            id = "deferred_auto",
            label = "Video Kualitas Terbaik (MP4)",
            downloadUrl = "",
            isVideo = true,
            qualityLabel = "Terbaik",
            ext = "mp4",
        )
        val item = PreviewItemState(
            sourceUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            platform = SupportedPlatform.YOUTUBE,
            title = "Rick Astley - Never Gonna Give You Up",
            formatOptions = listOf(deferredOpt),
            selectedFormat = deferredOpt,
            isVideo = true,
        )

        assertTrue(item.isStreamable)
        assertFalse(item.hasResolvedStreamUrl)
        assertEquals(null, item.toSniffedMediaItem())
    }
}
