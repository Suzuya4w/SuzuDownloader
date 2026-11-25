package com.suzu.downloader.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPlaylistStoreTest {

    @Test
    fun setAndConsumePendingPlaylist_returnsSlidesOnceThenClears() {
        val store = LocalPlaylistStore()
        val slides = listOf(
            MediaSlide(id = 1L, fileName = "ep1.mp4", mediaUri = "content://1", isVideo = true),
            MediaSlide(id = 2L, fileName = "ep2.mp4", mediaUri = "content://2", isVideo = true),
        )

        store.setPendingPlaylist(slides)
        val consumed = store.consumePendingPlaylist()
        assertEquals(2, consumed.size)
        assertEquals("ep1.mp4", consumed[0].fileName)

        val secondConsume = store.consumePendingPlaylist()
        assertTrue(secondConsume.isEmpty())
    }
}
