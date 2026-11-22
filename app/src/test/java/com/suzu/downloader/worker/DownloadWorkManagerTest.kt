package com.suzu.downloader.worker

import androidx.work.workDataOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadWorkManagerTest {

    @Test
    fun downloadWorkerKeys_maintainContract() {
        assertEquals("key_target_url", DownloadWorker.KEY_URL)
        assertEquals("key_media_title", DownloadWorker.KEY_TITLE)
        assertEquals("key_progress", DownloadWorker.KEY_PROGRESS)
        assertEquals("key_status", DownloadWorker.KEY_STATUS)
        assertEquals("key_speed", DownloadWorker.KEY_SPEED)
        assertEquals("key_media_uri", DownloadWorker.KEY_MEDIA_URI)
        assertEquals("key_error", DownloadWorker.KEY_ERROR)
        assertEquals("key_task_id", DownloadWorker.KEY_TASK_ID)
        assertEquals("suzu_download_task", DownloadWorker.TAG_DOWNLOAD)
    }

    @Test
    fun workData_packsAndUnpacksCorrectly() {
        val testUrl = "https://www.instagram.com/reel/C8Abc123/"
        val data = workDataOf(
            DownloadWorker.KEY_URL to testUrl,
            DownloadWorker.KEY_PROGRESS to 50,
            DownloadWorker.KEY_STATUS to "Mengunduh...",
        )

        assertEquals(testUrl, data.getString(DownloadWorker.KEY_URL))
        assertEquals(50, data.getInt(DownloadWorker.KEY_PROGRESS, 0))
        assertEquals("Mengunduh...", data.getString(DownloadWorker.KEY_STATUS))
        assertNull(data.getString(DownloadWorker.KEY_ERROR))
    }
}
