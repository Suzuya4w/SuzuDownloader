package com.suzu.downloader.scraper

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileHosterResolverTest {

    @Test
    fun isSupportedFileHoster_recognizesMediaFireGoogleDrivePixelDrain() {
        assertTrue(FileHosterResolver.isSupportedFileHoster("https://www.mediafire.com/file/abc123/ep01.mp4/file"))
        assertTrue(FileHosterResolver.isSupportedFileHoster("https://www.mediafire.com/folder/xyz789/Anime"))
        assertTrue(FileHosterResolver.isSupportedFileHoster("https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz/view"))
        assertTrue(FileHosterResolver.isSupportedFileHoster("https://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOpQrStUvWxYz"))
        assertTrue(FileHosterResolver.isSupportedFileHoster("https://pixeldrain.com/u/abcd1234"))
        assertTrue(FileHosterResolver.isSupportedFileHoster("https://gofile.io/d/AbCdEf"))
        assertTrue(FileHosterResolver.isSupportedFileHoster("https://buzzheavier.com/abcd1234ef"))
        assertTrue(FileHosterResolver.isSupportedFileHoster("https://mega.nz/file/AbCdEf12#AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        assertFalse(FileHosterResolver.isSupportedFileHoster("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun isFolderUrl_detectsFoldersAccurately() {
        assertTrue(FileHosterResolver.isFolderUrl("https://www.mediafire.com/folder/xyz789/Anime"))
        assertTrue(FileHosterResolver.isFolderUrl("https://drive.google.com/drive/u/0/folders/1AbCdEfGhIjKlMnOpQrStUvWxYz"))
        assertTrue(FileHosterResolver.isFolderUrl("https://pixeldrain.com/l/album123"))
        assertTrue(FileHosterResolver.isFolderUrl("https://gofile.io/d/AbCdEf"))
        assertFalse(FileHosterResolver.isFolderUrl("https://www.mediafire.com/file/abc123/ep01.mp4/file"))
        assertFalse(FileHosterResolver.isFolderUrl("https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz/view"))
    }

    @Test
    fun isArchiveNameOrUrl_identifiesArchiveFormats() {
        assertTrue(FileHosterResolver.isArchiveNameOrUrl("Anime_Batch_01-12.zip"))
        assertTrue(FileHosterResolver.isArchiveNameOrUrl("https://download.mediafire.com/xyz/Anime_Batch.rar?token=1"))
        assertTrue(FileHosterResolver.isArchiveNameOrUrl("Batch.7z"))
        assertFalse(FileHosterResolver.isArchiveNameOrUrl("Episode_01_720p.mp4"))
        assertFalse(FileHosterResolver.isArchiveNameOrUrl("Episode_02.mkv"))
    }

    @Test
    fun resolveSingleFile_mediaFireHtml_extractsDirectVideoUrlAndTitle() = runBlocking {
        val html = """
            <html>
              <head><meta property="og:title" content="Anime_Ep_01_720p.mp4"/></head>
              <body>
                <div class="dl-btn-label" title="Anime_Ep_01_720p.mp4">Anime_Ep_01_720p.mp4</div>
                <a id="downloadButton" href="https://download1234.mediafire.com/abcdef/Anime_Ep_01_720p.mp4">Download</a>
              </body>
            </html>
        """.trimIndent()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/html; charset=utf-8")
                    .body(html.toResponseBody())
                    .build()
            }
            .build()

        val resolver = FileHosterResolver(mockClient)
        val result = resolver.resolveSingleFile("https://www.mediafire.com/file/abc123/Anime_Ep_01_720p.mp4/file")

        assertTrue(result.isSuccess)
        val media = result.getOrThrow()
        assertEquals("Anime_Ep_01_720p.mp4", media.title)
        assertTrue(media.isVideo)
        assertEquals("https://download1234.mediafire.com/abcdef/Anime_Ep_01_720p.mp4", media.downloadUrls.first())
    }

    @Test
    fun expandFolderIfNeeded_mediaFireFolder_parsesJsonFiles() = runBlocking {
        val json = """
            {
              "response": {
                "folder_content": {
                  "files": [
                    {
                      "quickkey": "key001",
                      "filename": "Ep01.mp4",
                      "size": "104857600",
                      "links": { "normal_download": "https://www.mediafire.com/file/key001/Ep01.mp4/file" }
                    },
                    {
                      "quickkey": "key002",
                      "filename": "Ep02.mkv",
                      "size": "125829120",
                      "links": { "normal_download": "https://www.mediafire.com/file/key002/Ep02.mkv/file" }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body(json.toResponseBody())
                    .build()
            }
            .build()

        val resolver = FileHosterResolver(mockClient)
        val entries = resolver.expandFolderIfNeeded("https://www.mediafire.com/folder/myfolder123/AnimeBatch")

        assertEquals(2, entries?.size)
        assertEquals("Ep01.mp4", entries?.get(0)?.title)
        assertEquals("https://www.mediafire.com/file/key001/Ep01.mp4/file", entries?.get(0)?.url)
        assertEquals(104857600L, entries?.get(0)?.sizeBytes)
        assertEquals("Ep02.mkv", entries?.get(1)?.title)
    }

    @Test
    fun resolveSingleFile_googleDrivePublicVideo_bypassesConfirmFormAndExtractsMetadata() = runBlocking {
        val viewHtml = """
            <html>
              <head><meta property="og:title" content="Episode_03_1080p.mp4 - Google Drive"/></head>
              <body></body>
            </html>
        """.trimIndent()
        val confirmHtml = """
            <html>
              <body>
                <form id="download-form" action="https://drive.usercontent.google.com/download" method="get">
                  <input type="hidden" name="id" value="1AbCdEfGhIjKlMnOpQrStUvWxYz"/>
                  <input type="hidden" name="export" value="download"/>
                  <input type="hidden" name="confirm" value="t"/>
                  <input type="hidden" name="uuid" value="uuid-123"/>
                </form>
              </body>
            </html>
        """.trimIndent()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val reqUrl = chain.request().url.toString()
                val body = if (reqUrl.contains("drive.usercontent.google.com")) confirmHtml else viewHtml
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/html; charset=utf-8")
                    .body(body.toResponseBody())
                    .build()
            }
            .build()

        val resolver = FileHosterResolver(mockClient)
        val result = resolver.resolveSingleFile("https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz/view")

        assertTrue(result.isSuccess)
        val media = result.getOrThrow()
        assertEquals("Episode_03_1080p.mp4", media.title)
        assertTrue(media.isVideo)
        assertTrue(media.downloadUrls.first().contains("uuid=uuid-123"))
        assertEquals("https://drive.google.com/thumbnail?id=1AbCdEfGhIjKlMnOpQrStUvWxYz&sz=w640", media.thumbnailUri)
    }

    @Test
    fun resolveSingleFile_googleDriveQuotaExceeded_detectsQuotaUsingOpenEndedRange() = runBlocking {
        val quotaHtml = """
            <html>
              <head><title>Google Drive - Quota exceeded</title></head>
              <body>Sorry, you can&#39;t view or download this file at this time. Too many users have viewed or downloaded this file recently.</body>
            </html>
        """.trimIndent()

        var seenRangeHeader: String? = null
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val reqUrl = chain.request().url.toString()
                if (reqUrl.contains("drive.usercontent.google.com")) {
                    val range = chain.request().header("Range")
                    seenRangeHeader = range
                    // Simulasi perilaku nyata Google Drive: bytes=0-0 lolos 206, bytes=0- balas HTML Quota exceeded
                    if (range == "bytes=0-0") {
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(206)
                            .message("Partial Content")
                            .header("Content-Type", "application/octet-stream")
                            .header("Content-Range", "bytes 0-0/7523562843")
                            .header("Content-Disposition", "attachment; filename=\"Anime_Batch.rar\"")
                            .body(byteArrayOf(0x52).toResponseBody())
                            .build()
                    } else {
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Type", "text/html; charset=utf-8")
                            .body(quotaHtml.toResponseBody())
                            .build()
                    }
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "text/html; charset=utf-8")
                        .body("<html><head><title>Anime_Batch.rar - Google Drive</title></head></html>".toResponseBody())
                        .build()
                }
            }
            .build()

        val resolver = FileHosterResolver(mockClient)
        val result = resolver.resolveSingleFile(
            "https://drive.usercontent.google.com/download?id=1t44KV5BqhFlP-2C-kdzZE5QqBwuBmRJQ&export=download&confirm=t&uuid=abc"
        )

        assertEquals("bytes=0-", seenRangeHeader)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is FileHosterResolver.PrivateOrQuotaException)
    }

    @Test
    fun resolveSingleFile_googleDriveHealthyArchive_extractsFilenameAndSizeFromOpenEndedRange() = runBlocking {
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val reqUrl = chain.request().url.toString()
                if (reqUrl.contains("drive.usercontent.google.com")) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .header("Content-Type", "application/octet-stream")
                        .header("Content-Range", "bytes 0-7523562842/7523562843")
                        .header("Content-Disposition", "attachment; filename=\"Anime_Batch.rar\"")
                        .body(ByteArray(16).toResponseBody())
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "text/html; charset=utf-8")
                        .body("<html><head><title>Google Drive</title></head></html>".toResponseBody())
                        .build()
                }
            }
            .build()

        val resolver = FileHosterResolver(mockClient)
        val result = resolver.resolveSingleFile(
            "https://drive.usercontent.google.com/download?id=1fbZ9Lr88h7j0_vreUS9bywLdnyUvH4JM&export=download"
        )

        assertTrue(result.isSuccess)
        val media = result.getOrThrow()
        assertEquals("Anime_Batch.rar", media.title)
        assertEquals(7523562843L, media.formatOptions.first().fileSizeEstimate)
    }

    @Test
    fun expandFolderIfNeeded_googleDrivePublicFolder_parsesFlipEntries() = runBlocking {
        val folderHtml = """
            <html>
              <body>
                <div class="flip-entry" id="entry-1AbCdEfGhIj01"><div class="flip-entry-title">Ep 02.mp4</div></div>
                <div class="flip-entry" id="entry-1AbCdEfGhIj00"><div class="flip-entry-title">Ep 01.mp4</div></div>
              </body>
            </html>
        """.trimIndent()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/html; charset=utf-8")
                    .body(folderHtml.toResponseBody())
                    .build()
            }
            .build()

        val resolver = FileHosterResolver(mockClient)
        val entries = resolver.expandFolderIfNeeded("https://drive.google.com/drive/folders/1FolderId123456")

        assertEquals(2, entries?.size)
        assertEquals("Ep 01.mp4", entries?.get(0)?.title)
        assertEquals("https://drive.google.com/file/d/1AbCdEfGhIj00/view", entries?.get(0)?.url)
        assertEquals("Ep 02.mp4", entries?.get(1)?.title)
    }

    @Test
    fun resolveSingleFile_gofileFolder_extractsFilesAndGuestCookieHeader() = runBlocking {
        val accountJson = """{"status":"ok","data":{"token":"guest_tok_123"}}"""
        val contentJson = """
            {
              "status": "ok",
              "data": {
                "children": {
                  "c1": {
                    "type": "file",
                    "name": "Anime_Ep_01.mp4",
                    "size": 98765432,
                    "link": "https://store1.gofile.io/download/web/c1/Anime_Ep_01.mp4"
                  }
                }
              }
            }
        """.trimIndent()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val reqUrl = chain.request().url.toString()
                val body = if (reqUrl.contains("/accounts")) accountJson else contentJson
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body(body.toResponseBody())
                    .build()
            }
            .build()

        val resolver = FileHosterResolver(mockClient)
        val result = resolver.resolveSingleFile("https://gofile.io/d/GoFileId1")

        assertTrue(result.isSuccess)
        val media = result.getOrThrow()
        assertEquals("Anime_Ep_01.mp4", media.title)
        assertTrue(media.isVideo)
        assertEquals("https://store1.gofile.io/download/web/c1/Anime_Ep_01.mp4", media.downloadUrls.first())
        assertTrue(media.customHeaders["Cookie"]?.contains("accountToken=") == true)
    }

    @Test
    fun resolveSingleFile_buzzheavier_extractsHxRedirectUrlAndTitle() = runBlocking {
        val pageHtml = """
            <html>
              <head><title>Episode_05_1080p.mkv - Buzzheavier</title></head>
              <body><span class="text-2xl">Episode_05_1080p.mkv</span></body>
            </html>
        """.trimIndent()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val reqUrl = chain.request().url.toString()
                if (reqUrl.endsWith("/download")) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("HX-Redirect", "https://dl9.buzzheavier.com/dl/Episode_05_1080p.mkv")
                        .body("".toResponseBody())
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "text/html; charset=utf-8")
                        .body(pageHtml.toResponseBody())
                        .build()
                }
            }
            .build()

        val resolver = FileHosterResolver(mockClient)
        val result = resolver.resolveSingleFile("https://buzzheavier.com/abc12345")

        assertTrue(result.isSuccess)
        val media = result.getOrThrow()
        assertEquals("Episode_05_1080p.mkv", media.title)
        assertTrue(media.isVideo)
        assertEquals("https://dl9.buzzheavier.com/dl/Episode_05_1080p.mkv", media.downloadUrls.first())
    }
}
