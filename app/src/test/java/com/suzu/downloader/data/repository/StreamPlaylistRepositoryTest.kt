package com.suzu.downloader.data.repository

import com.suzu.downloader.sniffer.SniffedMediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StreamPlaylistRepositoryTest {

    @Before
    fun setUp() {
        StreamPlaylistRepository.clearPlaylist()
    }

    @Test
    fun addAndRemoveItems_worksCorrectly() {
        val item1 = SniffedMediaItem(
            id = "id1",
            url = "https://example.com/video1.m3u8",
            title = "Video 1",
            pageUrl = "https://example.com/watch?v=1",
            isHls = true,
        )
        val item2 = SniffedMediaItem(
            id = "id2",
            url = "https://example.com/video2.mp4",
            title = "Video 2",
            pageUrl = "https://example.com/watch?v=2",
            isVideo = true,
        )

        assertTrue(StreamPlaylistRepository.addItem(item1))
        assertFalse(StreamPlaylistRepository.addItem(item1)) // Duplicate
        assertEquals(1, StreamPlaylistRepository.size())
        assertTrue(StreamPlaylistRepository.contains("https://example.com/video1.m3u8"))

        assertTrue(StreamPlaylistRepository.addItem(item2))
        assertEquals(2, StreamPlaylistRepository.size())

        StreamPlaylistRepository.removeItem("id1")
        assertEquals(1, StreamPlaylistRepository.size())
        assertFalse(StreamPlaylistRepository.contains("https://example.com/video1.m3u8"))
        assertTrue(StreamPlaylistRepository.contains("https://example.com/video2.mp4"))

        StreamPlaylistRepository.clearPlaylist()
        assertEquals(0, StreamPlaylistRepository.size())
    }
}
