package com.suzu.downloader.data

import com.suzu.downloader.data.local.dao.DownloadHistoryDao
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.data.model.getFileSizeBytes
import com.suzu.downloader.data.model.toEntity
import com.suzu.downloader.data.model.toHistoryItem
import com.suzu.downloader.data.repository.DownloadRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FakeDownloadHistoryDao : DownloadHistoryDao {
    private val items = mutableListOf<DownloadHistoryEntity>()
    private val flow = MutableStateFlow<List<DownloadHistoryEntity>>(emptyList())

    override fun getAllHistory(): Flow<List<DownloadHistoryEntity>> = flow

    override suspend fun getAllHistoryList(): List<DownloadHistoryEntity> = items.filter { !it.isVault }

    override fun getVaultHistory(): Flow<List<DownloadHistoryEntity>> {
        return MutableStateFlow(items.filter { it.status in listOf("COMPLETED", "FAILED") && it.isVault }.sortedByDescending { it.timestamp })
    }

    override suspend fun getVaultHistoryList(): List<DownloadHistoryEntity> {
        return items.filter { it.status in listOf("COMPLETED", "FAILED") && it.isVault }.sortedByDescending { it.timestamp }
    }

    override suspend fun updateVaultStatus(id: Long, isVault: Boolean): Int {
        val index = items.indexOfFirst { it.id == id }
        if (index != -1) {
            items[index] = items[index].copy(isVault = isVault)
            flow.value = items.filter { !it.isVault }.sortedByDescending { it.timestamp }
            return 1
        }
        return 0
    }

    override suspend fun updateMediaUriAndVault(id: Long, mediaUri: String, isVault: Boolean): Int {
        val index = items.indexOfFirst { it.id == id }
        if (index != -1) {
            items[index] = items[index].copy(mediaUri = mediaUri, isVault = isVault)
            flow.value = items.filter { !it.isVault }.sortedByDescending { it.timestamp }
            return 1
        }
        return 0
    }

    override fun getPausedDownloads(): Flow<List<DownloadHistoryEntity>> {
        return MutableStateFlow(items.filter { it.status == "PAUSED" })
    }

    override suspend fun getPausedDownloadsList(): List<DownloadHistoryEntity> {
        return items.filter { it.status == "PAUSED" }
    }

    override suspend fun getCompletedBySourceUrl(sourceUrl: String): List<DownloadHistoryEntity> {
        return items.filter { it.sourceUrl == sourceUrl && it.status == "COMPLETED" }.sortedBy { it.id }
    }

    override suspend fun countByFileName(fileName: String): Int = items.count { it.fileName == fileName }

    override suspend fun insert(item: DownloadHistoryEntity): Long {
        items.removeAll { it.id == item.id }
        items.add(item)
        flow.value = items.sortedByDescending { it.timestamp }
        return item.id
    }

    override suspend fun insertAll(items: List<DownloadHistoryEntity>): List<Long> {
        val ids = items.map { it.id }
        this.items.removeAll { it.id in ids }
        this.items.addAll(items)
        flow.value = this.items.sortedByDescending { it.timestamp }
        return ids
    }

    override suspend fun deleteById(id: Long): Int {
        val removed = items.removeAll { it.id == id }
        flow.value = items.sortedByDescending { it.timestamp }
        return if (removed) 1 else 0
    }

    override suspend fun deletePausedOrFailed(fileName: String, sourceUrl: String?): Int {
        val countBefore = items.size
        items.removeAll {
            (it.status == "PAUSED" || it.status == "FAILED") &&
                (it.fileName == fileName || (!sourceUrl.isNullOrEmpty() && it.sourceUrl == sourceUrl))
        }
        flow.value = items.sortedByDescending { it.timestamp }
        return countBefore - items.size
    }

    override fun getActiveQueueFlow(): Flow<List<DownloadHistoryEntity>> {
        return MutableStateFlow(items.filter { it.status in listOf("QUEUED", "RUNNING", "SCHEDULED", "PAUSED") }.sortedBy { it.timestamp })
    }

    override suspend fun getActiveQueueList(): List<DownloadHistoryEntity> {
        return items.filter { it.status in listOf("QUEUED", "RUNNING", "SCHEDULED", "PAUSED") }.sortedBy { it.timestamp }
    }

    override suspend fun getTasksByStatus(status: String): List<DownloadHistoryEntity> {
        return items.filter { it.status == status }.sortedBy { it.timestamp }
    }

    override suspend fun countByStatus(status: String): Int {
        return items.count { it.status == status }
    }

    override suspend fun getOldestQueuedTasks(limit: Int): List<DownloadHistoryEntity> {
        return items.filter { it.status == "QUEUED" }.sortedBy { it.timestamp }.take(limit)
    }

    override suspend fun getScheduledTasksDue(now: Long): List<DownloadHistoryEntity> {
        return items.filter { it.status == "SCHEDULED" && it.scheduledTime != null && it.scheduledTime!! <= now }.sortedBy { it.timestamp }
    }

    override suspend fun activateScheduledTasks(now: Long): Int {
        var count = 0
        items.forEachIndexed { index, entity ->
            if (entity.status == "SCHEDULED" && entity.scheduledTime != null && entity.scheduledTime!! <= now) {
                items[index] = entity.copy(status = "QUEUED")
                count++
            }
        }
        flow.value = items.sortedByDescending { it.timestamp }
        return count
    }

    override suspend fun updateStatus(id: Long, status: String): Int {
        val index = items.indexOfFirst { it.id == id }
        if (index != -1) {
            items[index] = items[index].copy(status = status)
            flow.value = items.sortedByDescending { it.timestamp }
            return 1
        }
        return 0
    }

    override suspend fun markFailed(id: Long, errorMessage: String?): Int {
        val index = items.indexOfFirst { it.id == id }
        if (index != -1) {
            items[index] = items[index].copy(
                status = "FAILED",
                errorMessage = errorMessage ?: items[index].errorMessage,
            )
            flow.value = items.sortedByDescending { it.timestamp }
            return 1
        }
        return 0
    }

    override suspend fun updateRunning(id: Long, workId: String): Int {
        val index = items.indexOfFirst { it.id == id }
        if (index != -1) {
            items[index] = items[index].copy(status = "RUNNING", workId = workId)
            flow.value = items.sortedByDescending { it.timestamp }
            return 1
        }
        return 0
    }

    override suspend fun updateProgress(id: Long, downloadedBytes: Long, totalBytes: Long): Int {
        val index = items.indexOfFirst { it.id == id }
        if (index != -1) {
            items[index] = items[index].copy(downloadedBytes = downloadedBytes, totalBytes = totalBytes)
            flow.value = items.sortedByDescending { it.timestamp }
            return 1
        }
        return 0
    }

    override suspend fun updateTimestamp(id: Long, timestamp: Long): Int {
        val index = items.indexOfFirst { it.id == id }
        if (index != -1) {
            items[index] = items[index].copy(timestamp = timestamp)
            flow.value = items.sortedByDescending { it.timestamp }
            return 1
        }
        return 0
    }

    override suspend fun updateDirectMediaUrl(id: Long, directMediaUrl: String): Int {
        val index = items.indexOfFirst { it.id == id }
        if (index != -1) {
            items[index] = items[index].copy(directMediaUrl = directMediaUrl)
            flow.value = items.sortedByDescending { it.timestamp }
            return 1
        }
        return 0
    }

    override suspend fun updateMediaUrls(id: Long, directMediaUrl: String, audioUrl: String?): Int {
        val index = items.indexOfFirst { it.id == id }
        if (index != -1) {
            items[index] = items[index].copy(directMediaUrl = directMediaUrl, audioUrl = audioUrl)
            flow.value = items.sortedByDescending { it.timestamp }
            return 1
        }
        return 0
    }

    override suspend fun getById(id: Long): DownloadHistoryEntity? {
        return items.find { it.id == id }
    }

    override suspend fun getByWorkId(workId: String): DownloadHistoryEntity? {
        return items.find { it.workId == workId }
    }

    override suspend fun clearCompletedHistory(): Int {
        val before = items.size
        items.removeAll { it.status in listOf("COMPLETED", "FAILED") }
        flow.value = items.sortedByDescending { it.timestamp }
        return before - items.size
    }

    override suspend fun clearAll(): Int {
        val count = items.size
        items.clear()
        flow.value = emptyList()
        return count
    }
}

class DownloadRepositoryTest {

    private lateinit var dao: FakeDownloadHistoryDao
    private lateinit var repository: DownloadRepository

    @Before
    fun setUp() {
        dao = FakeDownloadHistoryDao()
        repository = DownloadRepository(dao)
    }

    @Test
    fun insertAndGetAllHistory_emitsSortedList() = runBlocking {
        val entity1 = DownloadHistoryEntity(
            id = 1L,
            fileName = "reel.mp4",
            platform = "Instagram",
            thumbnailUri = null,
            mediaUri = "content://media/1",
            isVideo = true,
            timestamp = 1000L,
        )
        val entity2 = DownloadHistoryEntity(
            id = 2L,
            fileName = "photo.jpg",
            platform = "X",
            thumbnailUri = null,
            mediaUri = "content://media/2",
            isVideo = false,
            timestamp = 2000L,
        )

        repository.insert(entity1)
        repository.insert(entity2)

        val history = repository.getAllHistory().first()
        assertEquals(2, history.size)
        assertEquals(2L, history[0].id)
        assertEquals(1L, history[1].id)
    }

    @Test
    fun deleteById_removesTargetItem() = runBlocking {
        val entity = DownloadHistoryEntity(
            id = 10L,
            fileName = "tiktok.mp4",
            platform = "TikTok",
            thumbnailUri = null,
            mediaUri = "content://media/10",
            isVideo = true,
            timestamp = 1500L,
        )

        repository.insert(entity)
        assertEquals(1, repository.getAllHistory().first().size)

        val deleted = repository.deleteById(10L)
        assertEquals(1, deleted)
        assertTrue(repository.getAllHistory().first().isEmpty())
    }

    @Test
    fun clearAll_emptiesRepository() = runBlocking {
        repository.insert(
            DownloadHistoryEntity(
                id = 1L,
                fileName = "a.mp4",
                platform = "Direct",
                thumbnailUri = null,
                mediaUri = "content://media/1",
                isVideo = true,
                timestamp = 100L,
            )
        )
        repository.insert(
            DownloadHistoryEntity(
                id = 2L,
                fileName = "b.mp4",
                platform = "Direct",
                thumbnailUri = null,
                mediaUri = "content://media/2",
                isVideo = true,
                timestamp = 200L,
            )
        )

        val clearedCount = repository.clearAll()
        assertEquals(2, clearedCount)
        assertTrue(repository.getAllHistory().first().isEmpty())
    }

    @Test
    fun getPausedDownloads_returnsOnlyPausedItems() = runBlocking {
        repository.insert(
            DownloadHistoryEntity(
                id = 1L,
                fileName = "active.mp4",
                platform = "Direct",
                thumbnailUri = null,
                mediaUri = "content://media/1",
                isVideo = true,
                timestamp = 100L,
                status = "COMPLETED"
            )
        )
        repository.insert(
            DownloadHistoryEntity(
                id = 2L,
                fileName = "paused.mp4",
                platform = "Direct",
                thumbnailUri = null,
                mediaUri = "",
                isVideo = true,
                timestamp = 200L,
                status = "PAUSED",
                sourceUrl = "https://example.com/paused.mp4"
            )
        )

        val paused = repository.getPausedDownloads().first()
        assertEquals(1, paused.size)
        assertEquals("paused.mp4", paused[0].fileName)
        assertEquals("PAUSED", paused[0].status)

        val pausedList = repository.getPausedDownloadsList()
        assertEquals(1, pausedList.size)
        assertEquals(2L, pausedList[0].id)
    }

    @Test
    fun deletePausedOrFailed_deletesMatchingItems() = runBlocking {
        repository.insert(
            DownloadHistoryEntity(
                id = 1L,
                fileName = "fail1.mp4",
                platform = "Direct",
                thumbnailUri = null,
                mediaUri = "",
                isVideo = true,
                timestamp = 100L,
                status = "FAILED",
                sourceUrl = "https://example.com/fail1.mp4"
            )
        )
        repository.insert(
            DownloadHistoryEntity(
                id = 2L,
                fileName = "keep.mp4",
                platform = "Direct",
                thumbnailUri = null,
                mediaUri = "content://media/2",
                isVideo = true,
                timestamp = 200L,
                status = "COMPLETED"
            )
        )

        val deleted = repository.deletePausedOrFailed("fail1.mp4", null)
        assertEquals(1, deleted)

        val pausedOrFailed = repository.getPausedDownloadsList()
        assertTrue(pausedOrFailed.isEmpty())
    }

    @Test
    fun deletePausedOrFailed_preservesQueuedAndScheduledCarouselAndIgnoresEmptySourceUrl() = runBlocking {
        val carouselUrl = "https://www.instagram.com/p/carousel123/"
        repository.insert(
            DownloadHistoryEntity(
                id = 10L,
                fileName = "post_1.mp4",
                platform = "Instagram",
                thumbnailUri = null,
                mediaUri = "content://media/10",
                isVideo = true,
                timestamp = 100L,
                status = "COMPLETED",
                sourceUrl = carouselUrl,
            )
        )
        repository.insert(
            DownloadHistoryEntity(
                id = 11L,
                fileName = "post_2.mp4",
                platform = "Instagram",
                thumbnailUri = null,
                mediaUri = "",
                isVideo = true,
                timestamp = 101L,
                status = "QUEUED",
                sourceUrl = carouselUrl,
            )
        )
        repository.insert(
            DownloadHistoryEntity(
                id = 12L,
                fileName = "post_3.mp4",
                platform = "Instagram",
                thumbnailUri = null,
                mediaUri = "",
                isVideo = true,
                timestamp = 102L,
                status = "SCHEDULED",
                sourceUrl = carouselUrl,
            )
        )
        repository.insert(
            DownloadHistoryEntity(
                id = 13L,
                fileName = "unrelated_paused.mp4",
                platform = "Direct",
                thumbnailUri = null,
                mediaUri = "",
                isVideo = true,
                timestamp = 103L,
                status = "PAUSED",
                sourceUrl = "",
            )
        )

        val deletedForCarousel = repository.deletePausedOrFailed("post_1.mp4", carouselUrl)
        assertEquals(0, deletedForCarousel)

        val deletedForEmptySource = repository.deletePausedOrFailed("other_file.mp4", "")
        assertEquals(0, deletedForEmptySource)

        val activeQueue = repository.getActiveQueueList()
        assertEquals(3, activeQueue.size)
        assertTrue(activeQueue.any { it.id == 11L && it.status == "QUEUED" })
        assertTrue(activeQueue.any { it.id == 12L && it.status == "SCHEDULED" })
        assertTrue(activeQueue.any { it.id == 13L && it.status == "PAUSED" })
    }

    @Test
    fun entityAndModelMappers_convertAccurately() {
        val entity = DownloadHistoryEntity(
            id = 5L,
            fileName = "video.mp4",
            platform = "TikTok",
            thumbnailUri = "https://thumb.url",
            mediaUri = "content://media/5",
            isVideo = true,
            timestamp = 12345L,
            status = "FAILED",
            sourceUrl = "https://tiktok.com/123",
            errorMessage = "Connection error",
            isAudioOnly = false,
        )

        val item = entity.toHistoryItem()
        assertEquals(5L, item.id)
        assertEquals("video.mp4", item.fileName)
        assertEquals(SupportedPlatform.TIKTOK, item.platform)
        assertEquals("https://thumb.url", item.thumbnailUri)
        assertEquals("content://media/5", item.mediaUri)
        assertTrue(item.isVideo)
        assertEquals(12345L, item.timestamp)
        assertEquals("FAILED", item.status)
        assertEquals("https://tiktok.com/123", item.sourceUrl)
        assertEquals("Connection error", item.errorMessage)

        val convertedBack = item.toEntity()
        assertEquals(entity.id, convertedBack.id)
        assertEquals(entity.fileName, convertedBack.fileName)
        assertEquals(entity.thumbnailUri, convertedBack.thumbnailUri)
        assertEquals(entity.mediaUri, convertedBack.mediaUri)
        assertEquals(entity.isVideo, convertedBack.isVideo)
        assertEquals(entity.timestamp, convertedBack.timestamp)
        assertEquals(entity.status, convertedBack.status)
        assertEquals(entity.sourceUrl, convertedBack.sourceUrl)
        assertEquals(entity.errorMessage, convertedBack.errorMessage)
    }

    @Test
    fun supportedPlatform_fromString_parsesKnownAndUnknown() {
        assertEquals(SupportedPlatform.INSTAGRAM, SupportedPlatform.fromString("Instagram"))
        assertEquals(SupportedPlatform.INSTAGRAM, SupportedPlatform.fromString("INSTAGRAM"))
        assertEquals(SupportedPlatform.TIKTOK, SupportedPlatform.fromString("TikTok"))
        assertEquals(SupportedPlatform.X, SupportedPlatform.fromString("X"))
        assertEquals(SupportedPlatform.YOUTUBE, SupportedPlatform.fromString("YouTube"))
        assertEquals(SupportedPlatform.YOUTUBE, SupportedPlatform.fromString("YOUTUBE"))
        assertEquals(SupportedPlatform.DIRECT_LINK, SupportedPlatform.fromString("Direct"))
        assertEquals(SupportedPlatform.DIRECT_LINK, SupportedPlatform.fromString("DIRECT_LINK"))
        assertEquals(SupportedPlatform.UNKNOWN, SupportedPlatform.fromString("unknown_plat"))
    }

    @Test
    fun getFileSizeBytes_withCachedTotalBytes_returnsDirectlyWithoutContext() {
        val item = DownloadHistoryItem(
            id = 100L,
            fileName = "cached_video.mp4",
            platform = SupportedPlatform.TIKTOK,
            thumbnailUri = null,
            mediaUri = "content://media/100",
            isVideo = true,
            timestamp = 1000L,
            totalBytes = 15_000_000L,
        )
        val size = item.getFileSizeBytes(null)
        assertEquals(15_000_000L, size)
    }

    @Test
    fun getFileSizeBytes_withNullMediaUriAndZeroTotalBytes_returnsZero() {
        val item = DownloadHistoryItem(
            id = 101L,
            fileName = "empty.mp4",
            platform = SupportedPlatform.DIRECT_LINK,
            thumbnailUri = null,
            mediaUri = null,
            isVideo = true,
            timestamp = 1000L,
            totalBytes = 0L,
        )
        val size = item.getFileSizeBytes(null)
        assertEquals(0L, size)
    }

    @Test
    fun getCompletedBySourceUrl_returnsOnlyMatchingCompletedEntities() = runBlocking {
        repository.insert(DownloadHistoryEntity(id = 1, fileName = "slide1.jpg", platform = "Instagram", mediaUri = "uri1", sourceUrl = "https://instagram.com/p/123", status = "COMPLETED"))
        repository.insert(DownloadHistoryEntity(id = 2, fileName = "slide2.jpg", platform = "Instagram", mediaUri = "uri2", sourceUrl = "https://instagram.com/p/123", status = "COMPLETED"))
        repository.insert(DownloadHistoryEntity(id = 3, fileName = "slide3.jpg", platform = "Instagram", mediaUri = "uri3", sourceUrl = "https://instagram.com/p/123", status = "FAILED"))
        repository.insert(DownloadHistoryEntity(id = 4, fileName = "other.jpg", platform = "TikTok", mediaUri = "uri4", sourceUrl = "https://tiktok.com/@user/1", status = "COMPLETED"))

        val results = repository.getCompletedBySourceUrl("https://instagram.com/p/123")
        assertEquals(2, results.size)
        assertEquals("slide1.jpg", results[0].fileName)
        assertEquals("slide2.jpg", results[1].fileName)
    }

    @Test
    fun vaultHistory_isolatedFromRegularHistory() = runBlocking {
        repository.insert(DownloadHistoryEntity(id = 1, fileName = "public.mp4", platform = "Instagram", mediaUri = "uri1", status = "COMPLETED", isVault = false))
        repository.insert(DownloadHistoryEntity(id = 2, fileName = "secret.mp4", platform = "Instagram", mediaUri = "uri2", status = "COMPLETED", isVault = true))

        val regularHistory = repository.getAllHistoryList()
        val vaultHistory = repository.getVaultHistoryList()

        assertEquals(1, regularHistory.size)
        assertEquals("public.mp4", regularHistory[0].fileName)
        assertFalse(regularHistory[0].isVault)

        assertEquals(1, vaultHistory.size)
        assertEquals("secret.mp4", vaultHistory[0].fileName)
        assertTrue(vaultHistory[0].isVault)
    }

    @Test
    fun updateVaultStatus_movesItemBetweenPublicAndVault() = runBlocking {
        repository.insert(DownloadHistoryEntity(id = 10, fileName = "video.mp4", platform = "TikTok", mediaUri = "uri10", status = "COMPLETED", isVault = false))

        repository.updateVaultStatus(10, true)
        var vaultList = repository.getVaultHistoryList()
        var publicList = repository.getAllHistoryList()
        assertEquals(1, vaultList.size)
        assertEquals(0, publicList.size)

        repository.updateVaultStatus(10, false)
        vaultList = repository.getVaultHistoryList()
        publicList = repository.getAllHistoryList()
        assertEquals(0, vaultList.size)
        assertEquals(1, publicList.size)
    }

    @Test
    fun insertAll_insertsBatchOrderedNewestFirst() = runBlocking {
        val oldest = DownloadHistoryEntity(id = 1, fileName = "old.mp4", platform = "Direct", mediaUri = "u1", timestamp = 1000L)
        val newest = DownloadHistoryEntity(id = 2, fileName = "new.mp4", platform = "Direct", mediaUri = "u2", timestamp = 9000L)
        repository.insertAll(listOf(oldest, newest))

        val emitted = repository.getAllHistory().first()
        assertEquals(2, emitted.size)
        assertEquals("new.mp4", emitted[0].fileName)
        assertEquals("old.mp4", emitted[1].fileName)
    }
}
