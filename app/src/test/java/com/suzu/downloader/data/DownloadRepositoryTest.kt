package com.suzu.downloader.data

import com.suzu.downloader.data.local.dao.DownloadHistoryDao
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.SupportedPlatform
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

    override suspend fun getAllHistoryList(): List<DownloadHistoryEntity> = items.toList()

    override suspend fun countByFileName(fileName: String): Int = items.count { it.fileName == fileName }

    override suspend fun insert(item: DownloadHistoryEntity): Long {
        items.removeAll { it.id == item.id }
        items.add(item)
        flow.value = items.sortedByDescending { it.timestamp }
        return item.id
    }

    override suspend fun deleteById(id: Long): Int {
        val removed = items.removeAll { it.id == id }
        flow.value = items.sortedByDescending { it.timestamp }
        return if (removed) 1 else 0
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
    fun entityAndModelMappers_convertAccurately() {
        val entity = DownloadHistoryEntity(
            id = 5L,
            fileName = "video.mp4",
            platform = "TikTok",
            thumbnailUri = "https://thumb.url",
            mediaUri = "content://media/5",
            isVideo = true,
            timestamp = 12345L,
        )

        val item = entity.toHistoryItem()
        assertEquals(5L, item.id)
        assertEquals("video.mp4", item.fileName)
        assertEquals(SupportedPlatform.TIKTOK, item.platform)
        assertEquals("https://thumb.url", item.thumbnailUri)
        assertEquals("content://media/5", item.mediaUri)
        assertTrue(item.isVideo)
        assertEquals(12345L, item.timestamp)

        val convertedBack = item.toEntity()
        assertEquals(entity.id, convertedBack.id)
        assertEquals(entity.fileName, convertedBack.fileName)
        assertEquals(entity.thumbnailUri, convertedBack.thumbnailUri)
        assertEquals(entity.mediaUri, convertedBack.mediaUri)
        assertEquals(entity.isVideo, convertedBack.isVideo)
        assertEquals(entity.timestamp, convertedBack.timestamp)
    }

    @Test
    fun supportedPlatform_fromString_parsesKnownAndUnknown() {
        assertEquals(SupportedPlatform.INSTAGRAM, SupportedPlatform.fromString("Instagram"))
        assertEquals(SupportedPlatform.INSTAGRAM, SupportedPlatform.fromString("INSTAGRAM"))
        assertEquals(SupportedPlatform.TIKTOK, SupportedPlatform.fromString("TikTok"))
        assertEquals(SupportedPlatform.X, SupportedPlatform.fromString("X"))
        assertEquals(SupportedPlatform.DIRECT_LINK, SupportedPlatform.fromString("Direct"))
        assertEquals(SupportedPlatform.DIRECT_LINK, SupportedPlatform.fromString("DIRECT_LINK"))
        assertEquals(SupportedPlatform.UNKNOWN, SupportedPlatform.fromString("unknown_plat"))
    }
}
