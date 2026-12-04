package com.suzu.downloader.orchestrator

import com.suzu.downloader.data.FakeDownloadHistoryDao
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QueueOrchestratorTest {

    private lateinit var dao: FakeDownloadHistoryDao

    @Before
    fun setUp() {
        dao = FakeDownloadHistoryDao()
    }

    @Test
    fun queueSlotCalculation_honorsMaxConcurrency() = runBlocking {
        val maxConcurrent = 2

        // Seed 1 RUNNING, 4 QUEUED
        dao.insert(
            DownloadHistoryEntity(
                id = 1L,
                fileName = "task1.mp4",
                platform = "Instagram",
                thumbnailUri = null,
                mediaUri = "",
                isVideo = true,
                timestamp = 1000L,
                status = "RUNNING",
            )
        )
        for (i in 2L..5L) {
            dao.insert(
                DownloadHistoryEntity(
                    id = i,
                    fileName = "task$i.mp4",
                    platform = "Instagram",
                    thumbnailUri = null,
                    mediaUri = "",
                    isVideo = true,
                    timestamp = 1000L + i * 100,
                    status = "QUEUED",
                )
            )
        }

        val runningCount = dao.countByStatus("RUNNING")
        assertEquals(1, runningCount)

        val availableSlots = (maxConcurrent - runningCount).coerceAtLeast(0)
        assertEquals(1, availableSlots)

        val nextTasks = dao.getOldestQueuedTasks(availableSlots)
        assertEquals(1, nextTasks.size)
        assertEquals(2L, nextTasks.first().id) // FIFO: task 2 is oldest queued

        // Dispatch task 2
        dao.updateRunning(nextTasks.first().id, "work-uuid-2")

        assertEquals(2, dao.countByStatus("RUNNING"))
        val remainingQueued = dao.getTasksByStatus("QUEUED")
        assertEquals(3, remainingQueued.size)
    }

    @Test
    fun scheduledTasks_activateWhenDue() = runBlocking {
        val now = 10_000L

        // Task scheduled in past (due)
        dao.insert(
            DownloadHistoryEntity(
                id = 10L,
                fileName = "night_download.mp4",
                platform = "TikTok",
                thumbnailUri = null,
                mediaUri = "",
                isVideo = true,
                timestamp = 5000L,
                status = "SCHEDULED",
                scheduledTime = 8000L,
            )
        )

        // Task scheduled in future (not due yet)
        dao.insert(
            DownloadHistoryEntity(
                id = 11L,
                fileName = "future_download.mp4",
                platform = "YouTube",
                thumbnailUri = null,
                mediaUri = "",
                isVideo = true,
                timestamp = 5000L,
                status = "SCHEDULED",
                scheduledTime = 15000L,
            )
        )

        val dueTasks = dao.getScheduledTasksDue(now)
        assertEquals(1, dueTasks.size)
        assertEquals(10L, dueTasks.first().id)

        val activated = dao.activateScheduledTasks(now)
        assertEquals(1, activated)

        val task10 = dao.getById(10L)
        assertNotNull(task10)
        assertEquals("QUEUED", task10?.status)

        val task11 = dao.getById(11L)
        assertNotNull(task11)
        assertEquals("SCHEDULED", task11?.status)
    }

    @Test
    fun carouselChildEntries_shareParentTaskIdAndQueueSeparately() = runBlocking {
        // Parent task ID 100
        val parentId = 100L

        // Split carousel into 3 child items
        for (i in 1..3) {
            dao.insert(
                DownloadHistoryEntity(
                    id = parentId + i,
                    fileName = "carousel_slide_$i.jpg",
                    platform = "Instagram",
                    thumbnailUri = null,
                    mediaUri = "",
                    isVideo = false,
                    timestamp = 2000L + i,
                    status = "QUEUED",
                    parentTaskId = parentId,
                )
            )
        }

        val queuedItems = dao.getTasksByStatus("QUEUED")
        assertEquals(3, queuedItems.size)
        assertTrue(queuedItems.all { it.parentTaskId == parentId })

        // Concurrency limit 2 takes only 2 slides first
        val slotsToTake = 2
        val batchToRun = dao.getOldestQueuedTasks(slotsToTake)
        assertEquals(2, batchToRun.size)
        assertEquals(101L, batchToRun[0].id)
        assertEquals(102L, batchToRun[1].id)
    }

    @Test
    fun queueReordering_moveUpAndDown_updatesOrderCorrectly() = runBlocking {
        // Seed 4 QUEUED tasks: IDs 10, 20, 30, 40
        for (i in 1..4) {
            val id = (i * 10).toLong()
            dao.insert(
                DownloadHistoryEntity(
                    id = id,
                    fileName = "task$id.mp4",
                    platform = "Direct",
                    thumbnailUri = null,
                    mediaUri = "",
                    isVideo = true,
                    timestamp = 1000L + (i * 100L),
                    status = "QUEUED",
                )
            )
        }

        // Initial order: [10, 20, 30, 40]
        var queued = dao.getTasksByStatus("QUEUED")
        assertEquals(listOf(10L, 20L, 30L, 40L), queued.map { it.id })

        // 1. Move task 30 UP 1 position -> order should become [10, 30, 20, 40]
        QueueOrchestrator.moveQueuedTaskUpInternal(dao, 30L)
        queued = dao.getTasksByStatus("QUEUED")
        assertEquals(listOf(10L, 30L, 20L, 40L), queued.map { it.id })

        // 2. Move task 10 DOWN 1 position -> order should become [30, 10, 20, 40]
        QueueOrchestrator.moveQueuedTaskDownInternal(dao, 10L)
        queued = dao.getTasksByStatus("QUEUED")
        assertEquals(listOf(30L, 10L, 20L, 40L), queued.map { it.id })

        // 3. Move task 40 directly to position index 1 (nomor 2 dalam antrean) -> order should become [30, 40, 10, 20]
        QueueOrchestrator.reorderQueuedTasks(dao, 40L, targetIndex = 1)
        queued = dao.getTasksByStatus("QUEUED")
        assertEquals(listOf(30L, 40L, 10L, 20L), queued.map { it.id })

        // 4. Verify getOldestQueuedTasks picks top 2 in the newly ordered queue
        val nextSlots = dao.getOldestQueuedTasks(2)
        assertEquals(2, nextSlots.size)
        assertEquals(30L, nextSlots[0].id)
        assertEquals(40L, nextSlots[1].id)
    }

    @Test
    fun resolveInputCustomTitle_ignoresGeneratedBatchPlaceholders() {
        val batchPlaceholder = DownloadHistoryEntity(
            fileName = "Download_1796352595920_1",
            platform = "Facebook",
            thumbnailUri = null,
            mediaUri = "",
            isVideo = false,
            timestamp = 1000L,
            status = "QUEUED",
            customTitle = null,
        )
        assertNull(QueueOrchestrator.resolveInputCustomTitle(batchPlaceholder))

        val explicitTitle = batchPlaceholder.copy(customTitle = "Custom_Audio_Title.m4a")
        assertEquals("Custom_Audio_Title.m4a", QueueOrchestrator.resolveInputCustomTitle(explicitTitle))
    }

    @Test
    fun markFailed_persistsStatusAndErrorMessage() = runBlocking {
        dao.insert(
            DownloadHistoryEntity(
                id = 77L,
                fileName = "Suzu_FB_20K_views.m4a",
                platform = "Facebook",
                thumbnailUri = null,
                mediaUri = "",
                isVideo = false,
                timestamp = 1000L,
                status = "RUNNING",
            )
        )

        dao.markFailed(77L, "Gagal menyimpan file ke penyimpanan perangkat")
        val updated = dao.getById(77L)
        assertEquals("FAILED", updated?.status)
        assertEquals("Gagal menyimpan file ke penyimpanan perangkat", updated?.errorMessage)
    }
}
