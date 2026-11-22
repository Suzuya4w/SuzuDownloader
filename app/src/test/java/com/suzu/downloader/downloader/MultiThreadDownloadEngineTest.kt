package com.suzu.downloader.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MultiThreadDownloadEngineTest {

    private lateinit var engine: MultiThreadDownloadEngine

    @Before
    fun setUp() {
        engine = MultiThreadDownloadEngine()
    }

    @Test
    fun resolveThreadBudget_socialCdn_returnsMaxOneThread() {
        val socialUrl = "https://instagram.fsub1-1.fna.fbcdn.net/v/t51/video.mp4"
        val budget = engine.resolveThreadBudget(socialUrl)
        assertEquals(MultiThreadDownloadEngine.MAX_SOCIAL_THREADS, budget)
        assertEquals(1, budget)
    }

    @Test
    fun resolveThreadBudget_youtubeCdn_returnsMaxDirectThreads() {
        val youtubeUrl = "https://rr1---sn-4g5ednss.googlevideo.com/videoplayback?expire=123"
        val budget = engine.resolveThreadBudget(youtubeUrl)
        assertEquals(MultiThreadDownloadEngine.MAX_DIRECT_THREADS, budget)
        assertEquals(4, budget)
    }

    @Test
    fun resolveThreadBudget_directHosting_returnsMaxDirectThreads() {
        val directUrl = "https://example.com/downloads/file.zip"
        val budget = engine.resolveThreadBudget(directUrl)
        assertEquals(MultiThreadDownloadEngine.MAX_DIRECT_THREADS, budget)
        assertEquals(4, budget)
    }

    @Test
    fun calculateChunks_zeroOrNegativeSize_returnsEmptyList() {
        assertTrue(engine.calculateChunks(0L, 4).isEmpty())
        assertTrue(engine.calculateChunks(-100L, 4).isEmpty())
    }

    @Test
    fun calculateChunks_smallerThanMinChunkSize_returnsSingleChunk() {
        val totalBytes = 1024 * 1024 * 1L // 1 MB (di bawah 2 MB)
        val chunks = engine.calculateChunks(totalBytes, 4, minChunkSize = 2 * 1024 * 1024L)

        assertEquals(1, chunks.size)
        assertEquals(0L, chunks[0].first)
        assertEquals(totalBytes - 1L, chunks[0].second)
    }

    @Test
    fun calculateChunks_tenMegabytesWithFourThreads_dividesSeamlessly() {
        val totalBytes = 10 * 1024 * 1024L // 10 MB
        val threadBudget = 4
        val minChunkSize = 2 * 1024 * 1024L // 2 MB

        val chunks = engine.calculateChunks(totalBytes, threadBudget, minChunkSize)

        assertEquals(4, chunks.size)
        // Pastikan awal dari 0
        assertEquals(0L, chunks.first().first)
        // Pastikan akhir tepat di totalBytes - 1
        assertEquals(totalBytes - 1L, chunks.last().second)

        // Pastikan setiap segmen saling bersambung tanpa celah (gapless) dan tanpa tumpang-tindih (non-overlapping)
        for (i in 0 until chunks.size - 1) {
            assertEquals(
                "Chunk $i dan chunk ${i + 1} harus bersambung sempurna",
                chunks[i].second + 1L,
                chunks[i + 1].first
            )
        }
    }

    @Test
    fun calculateChunks_fiveMegabytesWithFourThreads_capsAtTwoChunks() {
        val totalBytes = 5 * 1024 * 1024L // 5 MB
        val threadBudget = 4
        val minChunkSize = 2 * 1024 * 1024L // 2 MB

        // 5 MB / 2 MB = max 2 chunks eligible
        val chunks = engine.calculateChunks(totalBytes, threadBudget, minChunkSize)

        assertEquals(2, chunks.size)
        assertEquals(0L, chunks.first().first)
        assertEquals(totalBytes - 1L, chunks.last().second)
        assertEquals(chunks[0].second + 1L, chunks[1].first)
    }

    @Test
    fun resumeMetadata_saveAndLoad_roundtripsCorrectly() {
        val tempFolder = java.nio.file.Files.createTempDirectory("suzu_test").toFile()
        val dummyDest = java.io.File(tempFolder, "video.mp4")
        val metaFile = MultiThreadDownloadEngine.getMetaFile(dummyDest)

        val metadata = MultiThreadDownloadEngine.ResumeMetadata(
            url = "https://example.com/file.zip",
            totalBytes = 10000000L,
            chunks = listOf(
                MultiThreadDownloadEngine.ChunkRecord(index = 0, start = 0, end = 4999999, downloaded = 2500000),
                MultiThreadDownloadEngine.ChunkRecord(index = 1, start = 5000000, end = 9999999, downloaded = 1000000),
            )
        )

        metadata.saveToFile(metaFile)
        assertTrue(metaFile.exists())

        val loaded = MultiThreadDownloadEngine.ResumeMetadata.loadFromFile(metaFile)
        org.junit.Assert.assertNotNull(loaded)
        assertEquals(metadata.url, loaded!!.url)
        assertEquals(metadata.totalBytes, loaded.totalBytes)
        assertEquals(2, loaded.chunks.size)
        assertEquals(2500000L, loaded.chunks[0].downloaded)
        assertEquals(1000000L, loaded.chunks[1].downloaded)

        MultiThreadDownloadEngine.cleanupResumeMeta(dummyDest)
        org.junit.Assert.assertFalse(metaFile.exists())
        tempFolder.deleteRecursively()
    }
}
