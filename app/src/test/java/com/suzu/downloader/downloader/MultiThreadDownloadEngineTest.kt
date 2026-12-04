package com.suzu.downloader.downloader

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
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
    fun resolveThreadBudget_fileHostingAndCustomPort_returnsMaxOneThread() {
        val mp4UploadUrl = "https://a6.mp4upload.com:183/d/w2x5plflz3b4quuoh/video.mp4"
        assertEquals(1, engine.resolveThreadBudget(mp4UploadUrl))

        val customPortUrl = "https://example.com:8080/stream/video.mp4"
        assertEquals(1, engine.resolveThreadBudget(customPortUrl))

        val krakenUrl = "https://krakenfiles.com/view/abc/file.html"
        assertEquals(1, engine.resolveThreadBudget(krakenUrl))
    }

    @Test
    fun sanitizeHeaders_removesClashingHeaders() {
        val input = mapOf(
            "User-Agent" to "Mozilla/5.0",
            "Referer" to "https://example.com",
            "Range" to "bytes=0-",
            "range" to "bytes=0-",
            "If-Range" to "xyz",
            "If-None-Match" to "etag",
            "Host" to "example.com",
            "Accept-Encoding" to "gzip",
            "Custom-Auth" to "Bearer 123",
        )
        val sanitized = MultiThreadDownloadEngine.sanitizeHeaders(input)
        assertEquals(3, sanitized.size)
        assertEquals("Mozilla/5.0", sanitized["User-Agent"])
        assertEquals("https://example.com", sanitized["Referer"])
        assertEquals("Bearer 123", sanitized["Custom-Auth"])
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
    fun resolveMinChunkSize_youtubeSmallAudio_splitsAcrossParallelChunks() {
        val ytUrl = "https://rr3---sn-example.googlevideo.com/videoplayback?expire=1700000000"
        val minChunk = engine.resolveMinChunkSize(ytUrl)
        assertEquals(MultiThreadDownloadEngine.YOUTUBE_MIN_CHUNK_SIZE, minChunk)

        // 3.2 MB YouTube audio harus tetap terpecah menjadi 4 chunk paralel
        val chunks = engine.calculateChunks(3_200_000L, 4, minChunk)
        assertEquals(4, chunks.size)
        assertEquals(0L, chunks.first().first)
        assertEquals(3_199_999L, chunks.last().second)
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

    @Test
    fun download_onExpiredUrl403_triggersOnRefreshUrlCallback() {
        kotlinx.coroutines.runBlocking {
            val oldUrl = "https://cdn.example.com/expired_video.mp4"
            val freshUrl = "https://cdn.example.com/fresh_video.mp4"
            val sampleData = "SuzuDownloader_Sample_Video_Content_Data_Stream_12345678901234567890".toByteArray(Charsets.UTF_8)

            val mockClient = okhttp3.OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    if (req.url.toString() == oldUrl) {
                        okhttp3.Response.Builder()
                            .request(req)
                            .protocol(okhttp3.Protocol.HTTP_1_1)
                            .code(403)
                            .message("Forbidden - Token Expired")
                            .body("".toResponseBody())
                            .build()
                    } else {
                        okhttp3.Response.Builder()
                            .request(req)
                            .protocol(okhttp3.Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Length", sampleData.size.toString())
                            .header("Accept-Ranges", "bytes")
                            .body(sampleData.toResponseBody("video/mp4".toMediaType()))
                            .build()
                    }
                }
                .build()

            val tempFolder = java.nio.file.Files.createTempDirectory("suzu_refresh_test").toFile()
            val destFile = java.io.File(tempFolder, "output.mp4")

            val customEngine = MultiThreadDownloadEngine(client = mockClient)
            var refreshedCount = 0

            val result = customEngine.download(
                url = oldUrl,
                destinationFile = destFile,
                onRefreshUrl = { expUrl ->
                    assertEquals(oldUrl, expUrl)
                    refreshedCount++
                    freshUrl
                }
            )

            assertTrue(result.success)
            assertEquals(1, refreshedCount)
            assertEquals(sampleData.size.toLong(), destFile.length())
            tempFolder.deleteRecursively()
        }
    }

    @Test(expected = ExpiredUrlException::class)
    fun download_onExpiredUrl410_throwsExpiredUrlExceptionWhenNoRefresh() {
        kotlinx.coroutines.runBlocking {
            val expiredUrl = "https://cdn.example.com/expired_video.mp4"
            val mockClient = okhttp3.OkHttpClient.Builder()
                .addInterceptor { chain ->
                    okhttp3.Response.Builder()
                        .request(chain.request())
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(410)
                        .message("Gone - Expired")
                        .body("".toResponseBody())
                        .build()
                }
                .build()

            val tempFolder = java.nio.file.Files.createTempDirectory("suzu_expired_test").toFile()
            val destFile = java.io.File(tempFolder, "output.mp4")
            val customEngine = MultiThreadDownloadEngine(client = mockClient)

            try {
                customEngine.download(url = expiredUrl, destinationFile = destFile)
            } finally {
                tempFolder.deleteRecursively()
            }
        }
    }

    @Test(expected = NonRetryableDownloadException::class)
    fun download_unexpectedHtmlWhenAllowHtmlFalse_throwsNonRetryableException() {
        kotlinx.coroutines.runBlocking {
            val htmlBytes = "<!DOCTYPE html><html><body>Webpage</body></html>".toByteArray()
            val mockClient = okhttp3.OkHttpClient.Builder()
                .addInterceptor { chain ->
                    okhttp3.Response.Builder()
                        .request(chain.request())
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "text/html; charset=utf-8")
                        .header("Content-Length", htmlBytes.size.toString())
                        .body(htmlBytes.toResponseBody("text/html".toMediaType()))
                        .build()
                }
                .build()

            val tempFolder = java.nio.file.Files.createTempDirectory("suzu_html_reject_test").toFile()
            val destFile = java.io.File(tempFolder, "article.bin")
            val customEngine = MultiThreadDownloadEngine(client = mockClient)

            try {
                customEngine.download(url = "https://example.com/article", destinationFile = destFile, allowHtml = false)
            } finally {
                tempFolder.deleteRecursively()
            }
        }
    }

    @Test
    fun download_explicitHtmlWhenAllowHtmlTrue_savesHtmlFileSuccessfully() {
        kotlinx.coroutines.runBlocking {
            val htmlBytes = "<!DOCTYPE html><html><body><h1>Saved Page</h1></body></html>".toByteArray()
            val mockClient = okhttp3.OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    if (req.method.equals("HEAD", ignoreCase = true)) {
                        okhttp3.Response.Builder()
                            .request(req)
                            .protocol(okhttp3.Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Type", "text/html")
                            .header("Content-Length", htmlBytes.size.toString())
                            .body("".toResponseBody())
                            .build()
                    } else {
                        okhttp3.Response.Builder()
                            .request(req)
                            .protocol(okhttp3.Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Type", "text/html; charset=utf-8")
                            .header("Content-Length", htmlBytes.size.toString())
                            .body(htmlBytes.toResponseBody("text/html".toMediaType()))
                            .build()
                    }
                }
                .build()

            val tempFolder = java.nio.file.Files.createTempDirectory("suzu_html_allow_test").toFile()
            val destFile = java.io.File(tempFolder, "saved_page.html")
            val customEngine = MultiThreadDownloadEngine(client = mockClient)

            try {
                val result = customEngine.download(
                    url = "https://example.com/saved_page.html",
                    destinationFile = destFile,
                    allowHtml = true,
                )
                assertTrue(result.success)
                assertEquals(htmlBytes.size.toLong(), destFile.length())
                assertTrue(destFile.readText().contains("Saved Page"))
            } finally {
                tempFolder.deleteRecursively()
            }
        }
    }
}
