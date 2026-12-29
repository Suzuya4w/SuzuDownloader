package com.suzu.downloader.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadTelemetryTrackerTest {

    @Test
    fun lifecycle_recordsPeakHistoryChunksAndClears() {
        val taskId = 999123L
        DownloadTelemetryTracker.clear(taskId)
        DownloadTelemetryTracker.start(taskId = taskId, initialDownloaded = 0L, totalBytes = 10_000L)

        // First sample seeds history; second sample reliably updates peak
        DownloadTelemetryTracker.recordProgress(taskId, downloadedBytes = 1_000L, totalBytes = 10_000L, speedBytesPerSec = 1_000L)
        DownloadTelemetryTracker.recordProgress(taskId, downloadedBytes = 4_000L, totalBytes = 10_000L, speedBytesPerSec = 3_500L)
        DownloadTelemetryTracker.recordProgress(taskId, downloadedBytes = 6_000L, totalBytes = 10_000L, speedBytesPerSec = 2_000L)

        DownloadTelemetryTracker.recordChunks(
            taskId = taskId,
            chunkProgress = listOf(1f, 0.5f, 0.2f, 0.8f),
            isResumable = true,
            isResumed = true,
        )

        val snap = DownloadTelemetryTracker.get(taskId)
        assertNotNull(snap)
        snap!!
        assertEquals(2_000L, snap.currentSpeedBytesPerSec)
        assertEquals(3_500L, snap.peakSpeedBytesPerSec)
        assertEquals(3, snap.speedHistory.size)
        assertEquals(4, snap.chunkProgress.size)
        assertEquals(3, snap.activeThreads)
        assertTrue(snap.isMultiThreaded)
        assertTrue(snap.isResumable)
        assertTrue(snap.isResumed)

        DownloadTelemetryTracker.clear(taskId)
        assertNull(DownloadTelemetryTracker.get(taskId))
    }

    @Test
    fun historyBuffer_isCappedAt40Samples() {
        val taskId = 999124L
        DownloadTelemetryTracker.clear(taskId)
        DownloadTelemetryTracker.start(taskId = taskId, initialDownloaded = 0L, totalBytes = 100_000L)

        repeat(55) { i ->
            DownloadTelemetryTracker.recordProgress(
                taskId = taskId,
                downloadedBytes = (i + 1) * 1_000L,
                totalBytes = 100_000L,
                speedBytesPerSec = (i + 1) * 100L,
            )
        }

        val snap = DownloadTelemetryTracker.get(taskId)
        assertNotNull(snap)
        assertEquals(40, snap!!.speedHistory.size)
        assertEquals(5_500L, snap.speedHistory.last())
        DownloadTelemetryTracker.clear(taskId)
    }
}
