package com.suzu.downloader.scraper

import com.suzu.downloader.sniffer.LocalZipStreamServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Files

class RemoteRarReaderTest {

    private class CountingRangeSource(
        private val delegate: RemoteZipReader.RangeSource,
    ) : RemoteZipReader.RangeSource {
        var readCalls = 0
            private set

        override suspend fun totalSize(): Long = delegate.totalSize()

        override suspend fun readRange(start: Long, endInclusive: Long): ByteArray {
            readCalls++
            return delegate.readRange(start, endInclusive)
        }
    }

    private fun writeVint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (true) {
            val part = (v and 0x7FL).toInt()
            v = v ushr 7
            if (v == 0L) {
                out.write(part)
                break
            } else {
                out.write(part or 0x80)
            }
        }
    }

    private fun writeUInt16LE(out: ByteArrayOutputStream, value: Int) {
        val buf = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(value.toShort())
        out.write(buf.array())
    }

    private fun writeUInt32LE(out: ByteArrayOutputStream, value: Long) {
        val buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value.toInt())
        out.write(buf.array())
    }

    private fun buildSyntheticRar4(
        entries: List<Triple<String, Int, ByteArray>>,
        mainFlags: Int = 0,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        // RAR4 signature
        out.write(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00))

        // Main Archive Header (0x73, size 13)
        writeUInt16LE(out, 0x0000) // CRC
        out.write(0x73)
        writeUInt16LE(out, mainFlags)
        writeUInt16LE(out, 13)
        writeUInt16LE(out, 0) // HighPosAv
        writeUInt32LE(out, 0) // PosAv

        for ((name, method, payload) in entries) {
            val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
            val headSize = 32 + nameBytes.size
            writeUInt16LE(out, 0x0000) // HEAD_CRC
            out.write(0x74) // FILE_HEAD
            writeUInt16LE(out, 0x8000) // HEAD_FLAGS (ADD_SIZE present)
            writeUInt16LE(out, headSize)
            writeUInt32LE(out, payload.size.toLong()) // PACK_SIZE
            writeUInt32LE(out, payload.size.toLong()) // UNP_SIZE
            out.write(0x03) // HOST_OS (Unix)
            writeUInt32LE(out, 0x12345678L) // FILE_CRC
            writeUInt32LE(out, 0L) // FTIME
            out.write(29) // UNP_VER
            out.write(method) // METHOD (0x30 = Store)
            writeUInt16LE(out, nameBytes.size) // NAME_SIZE
            writeUInt32LE(out, 0L) // ATTR
            out.write(nameBytes)
            out.write(payload)
        }

        // End of Archive (0x7B, size 7)
        writeUInt16LE(out, 0x0000)
        out.write(0x7B)
        writeUInt16LE(out, 0x4000)
        writeUInt16LE(out, 7)

        return out.toByteArray()
    }

    private fun buildRar5Block(
        headerType: Long,
        headerFlags: Long,
        extraArea: ByteArray = ByteArray(0),
        dataArea: ByteArray = ByteArray(0),
        bodyBuilder: (ByteArrayOutputStream) -> Unit,
    ): ByteArray {
        val body = ByteArrayOutputStream()
        writeVint(body, headerType)
        writeVint(body, headerFlags)
        if ((headerFlags and 0x0001L) != 0L) {
            writeVint(body, extraArea.size.toLong())
        }
        if ((headerFlags and 0x0002L) != 0L) {
            writeVint(body, dataArea.size.toLong())
        }
        bodyBuilder(body)
        if ((headerFlags and 0x0001L) != 0L) {
            body.write(extraArea)
        }
        val headerContent = body.toByteArray()

        val block = ByteArrayOutputStream()
        writeUInt32LE(block, 0xAABBCCDDL) // dummy CRC32
        writeVint(block, headerContent.size.toLong())
        block.write(headerContent)
        if ((headerFlags and 0x0002L) != 0L) {
            block.write(dataArea)
        }
        return block.toByteArray()
    }

    private fun buildSyntheticRar5FileHeader(
        name: String,
        method: Int,
        payload: ByteArray,
        includeTimeAndCrc: Boolean = false,
        extraArea: ByteArray = ByteArray(0),
        isDirectory: Boolean = false,
    ): ByteArray {
        var headerFlags = 0L
        if (extraArea.isNotEmpty()) headerFlags = headerFlags or 0x0001L
        if (!isDirectory) headerFlags = headerFlags or 0x0002L

        var fileFlags = 0L
        if (isDirectory) fileFlags = fileFlags or 0x0001L
        if (includeTimeAndCrc) fileFlags = fileFlags or 0x0002L or 0x0004L

        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        val compInfo = ((method.toLong() and 0x07L) shl 7)

        return buildRar5Block(
            headerType = 2L,
            headerFlags = headerFlags,
            extraArea = extraArea,
            dataArea = if (isDirectory) ByteArray(0) else payload,
        ) { body ->
            writeVint(body, fileFlags)
            writeVint(body, if (isDirectory) 0L else payload.size.toLong()) // unpackedSize
            writeVint(body, 0x20L) // attributes
            if (includeTimeAndCrc) {
                writeUInt32LE(body, 1700000000L) // mtime
                writeUInt32LE(body, 0xDEADBEEFL) // data CRC32
            }
            writeVint(body, compInfo)
            writeVint(body, 0L) // HostOS
            writeVint(body, nameBytes.size.toLong())
            body.write(nameBytes)
        }
    }

    private fun buildSyntheticRar5(blocks: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        // RAR5 signature
        out.write(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00))
        // Main header (type 1, flags 0)
        out.write(
            buildRar5Block(headerType = 1L, headerFlags = 0L) { body ->
                writeVint(body, 0L) // archive flags
            }
        )
        blocks.forEach { out.write(it) }
        // End of archive (type 5, flags 0)
        out.write(
            buildRar5Block(headerType = 5L, headerFlags = 0L) { body ->
                writeVint(body, 0L)
            }
        )
        return out.toByteArray()
    }

    @Test
    fun parseRar4_storeMethod0x30_extractsCorrectOffsetsAndNaturalOrder() = runBlocking {
        val ep1 = ByteArray(1024) { (it and 0xFF).toByte() }
        val ep2 = ByteArray(2048) { ((it * 3) and 0xFF).toByte() }
        val ep10 = ByteArray(512) { ((it * 5) and 0xFF).toByte() }

        val rarBytes = buildSyntheticRar4(
            entries = listOf(
                "__MACOSX/._Ep 01.mp4" to 0x30 to byteArrayOf(1, 2, 3),
                "Season 1/Ep 10.mp4" to 0x30 to ep10,
                "Season 1/readme.txt" to 0x30 to "hello".toByteArray(),
                "Season 1/Ep 2.mkv" to 0x30 to ep2,
                "Season 1/Ep 1.mp4" to 0x30 to ep1,
            ).map { (pair, bytes) -> Triple(pair.first, pair.second, bytes) }
        )

        val entries = RemoteRarReader.listStreamableMediaEntries(
            RemoteZipReader.ByteArrayRangeSource(rarBytes)
        )
        assertEquals(3, entries.size)
        assertEquals("Ep 1.mp4", entries[0].displayName)
        assertEquals("Ep 2.mkv", entries[1].displayName)
        assertEquals("Ep 10.mp4", entries[2].displayName)
        assertTrue(entries.all { it.version == RemoteRarReader.RarVersion.RAR4 && it.isStoredUncompressed })

        assertTrue(
            rarBytes.copyOfRange(
                entries[0].dataOffset.toInt(),
                (entries[0].dataOffset + entries[0].packedSize).toInt(),
            ).contentEquals(ep1)
        )
        assertTrue(
            rarBytes.copyOfRange(
                entries[1].dataOffset.toInt(),
                (entries[1].dataOffset + entries[1].packedSize).toInt(),
            ).contentEquals(ep2)
        )
    }

    @Test
    fun parseRar5_storeMethod0WithConditionalFlagsAndVint_extractsCorrectOffsets() = runBlocking {
        val payloadA = ByteArray(1500) { ((it + 11) and 0xFF).toByte() }
        val payloadB = ByteArray(2200) { ((it + 37) and 0xFF).toByte() }

        // Extra record dummy (non-encryption type 3, 2 bytes payload) untuk menguji flag 0x0001
        val dummyExtra = ByteArrayOutputStream().apply {
            writeVint(this, 3L) // record size = type(1) + 2 bytes payload
            writeVint(this, 3L) // record type = 3 (non-crypt)
            write(byteArrayOf(0x01, 0x02))
        }.toByteArray()

        val rar5Bytes = buildSyntheticRar5(
            listOf(
                buildSyntheticRar5FileHeader(
                    name = "Anime/",
                    method = 0,
                    payload = ByteArray(0),
                    isDirectory = true,
                ),
                buildSyntheticRar5FileHeader(
                    name = "Anime/Ep 02.mp4",
                    method = 0,
                    payload = payloadB,
                    includeTimeAndCrc = true,
                    extraArea = dummyExtra,
                ),
                buildSyntheticRar5FileHeader(
                    name = "Anime/Ep 01.mkv",
                    method = 0,
                    payload = payloadA,
                    includeTimeAndCrc = false,
                    extraArea = ByteArray(0),
                ),
            )
        )

        val entries = RemoteRarReader.listStreamableMediaEntries(
            RemoteZipReader.ByteArrayRangeSource(rar5Bytes)
        )
        assertEquals(2, entries.size)
        assertEquals("Ep 01.mkv", entries[0].displayName)
        assertEquals("Ep 02.mp4", entries[1].displayName)
        assertTrue(entries.all { it.version == RemoteRarReader.RarVersion.RAR5 && it.isStoredUncompressed })

        assertTrue(
            rar5Bytes.copyOfRange(
                entries[0].dataOffset.toInt(),
                (entries[0].dataOffset + entries[0].packedSize).toInt(),
            ).contentEquals(payloadA)
        )
        assertTrue(
            rar5Bytes.copyOfRange(
                entries[1].dataOffset.toInt(),
                (entries[1].dataOffset + entries[1].packedSize).toInt(),
            ).contentEquals(payloadB)
        )
    }

    @Test
    fun readAheadBuffer_batchesMultipleSmallRar5HeadersIntoMinimalRangeCalls() = runBlocking {
        val blocks = (1..20).map { idx ->
            buildSyntheticRar5FileHeader(
                name = "Ep %02d.mp4".format(idx),
                method = 0,
                payload = ByteArray(128) { idx.toByte() },
            )
        }
        val rar5Bytes = buildSyntheticRar5(blocks)
        val countingSource = CountingRangeSource(RemoteZipReader.ByteArrayRangeSource(rar5Bytes))

        val entries = RemoteRarReader.listStreamableMediaEntries(
            source = countingSource,
            readAheadBytes = 64 * 1024,
        )
        assertEquals(20, entries.size)
        // Seluruh arsip < 64 KB sehingga cukup 1 HTTP Range call meski ada 20 file + main + endarc!
        assertEquals(1, countingSource.readCalls)
    }

    @Test
    fun compressedAndEncryptedRars_throwSpecificUnsupportedRarExceptions() = runBlocking {
        val compressedRar4 = buildSyntheticRar4(
            entries = listOf(Triple("Video.mp4", 0x33, ByteArray(128)))
        )
        try {
            RemoteRarReader.listStreamableMediaEntries(RemoteZipReader.ByteArrayRangeSource(compressedRar4))
            fail("Expected UnsupportedRarException for compressed RAR4")
        } catch (e: RemoteRarReader.UnsupportedRarException) {
            assertEquals(RemoteRarReader.UnsupportedReason.COMPRESSED_UNSUPPORTED, e.reason)
        }

        val compressedRar5 = buildSyntheticRar5(
            listOf(buildSyntheticRar5FileHeader("Video.mp4", method = 3, payload = ByteArray(128)))
        )
        try {
            RemoteRarReader.listStreamableMediaEntries(RemoteZipReader.ByteArrayRangeSource(compressedRar5))
            fail("Expected UnsupportedRarException for compressed RAR5")
        } catch (e: RemoteRarReader.UnsupportedRarException) {
            assertEquals(RemoteRarReader.UnsupportedReason.COMPRESSED_UNSUPPORTED, e.reason)
        }

        // RAR5 file encryption extra record (type 1)
        val cryptExtra = ByteArrayOutputStream().apply {
            writeVint(this, 3L)
            writeVint(this, 1L) // FHEXTRA_CRYPT
            write(byteArrayOf(0x00, 0x00))
        }.toByteArray()
        val encryptedRar5 = buildSyntheticRar5(
            listOf(
                buildSyntheticRar5FileHeader(
                    name = "Secret.mp4",
                    method = 0,
                    payload = ByteArray(64),
                    extraArea = cryptExtra,
                )
            )
        )
        try {
            RemoteRarReader.listStreamableMediaEntries(RemoteZipReader.ByteArrayRangeSource(encryptedRar5))
            fail("Expected UnsupportedRarException for encrypted RAR5")
        } catch (e: RemoteRarReader.UnsupportedRarException) {
            assertEquals(RemoteRarReader.UnsupportedReason.ENCRYPTED_DATA, e.reason)
        }
    }

    @Test
    fun localZipStreamServer_streamsRar5StoreWithHttp206RangeSupport() = runBlocking {
        val videoPayload = ByteArray(4096) { ((it * 13 + 5) and 0xFF).toByte() }
        val rar5Bytes = buildSyntheticRar5(
            listOf(
                buildSyntheticRar5FileHeader(
                    name = "Movie.mp4",
                    method = 0,
                    payload = videoPayload,
                    includeTimeAndCrc = true,
                )
            )
        )

        val tempRar = Files.createTempFile("test_rar5_store_", ".rar").toFile()
        try {
            tempRar.writeBytes(rar5Bytes)
            val entries = RemoteRarReader.listStreamableMediaEntries(
                RemoteZipReader.LocalFileRangeSource(tempRar)
            )
            assertEquals(1, entries.size)

            val streamUrl = LocalZipStreamServer.registerLocalRarEntry(tempRar, entries[0])
            val conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=250-499")
            }
            assertEquals(206, conn.responseCode)
            val slice = conn.inputStream.readBytes()
            assertEquals(250, slice.size)
            assertTrue(videoPayload.copyOfRange(250, 500).contentEquals(slice))
        } finally {
            tempRar.delete()
        }
    }

    @Test
    fun playableEntries_keepsStorePrimaryAndAllowsCompressedOnlyWithNativeFallback() = runBlocking {
        val rar5Compressed = buildSyntheticRar5(
            listOf(
                buildSyntheticRar5FileHeader(
                    name = "StoreEp.mp4",
                    method = 0,
                    payload = ByteArray(128),
                ),
                buildSyntheticRar5FileHeader(
                    name = "CompressedEp.mp4",
                    method = 3,
                    payload = ByteArray(128),
                ),
            )
        )

        val entriesWithNative = RemoteRarReader.listPlayableMediaEntries(
            source = RemoteZipReader.ByteArrayRangeSource(rar5Compressed),
            nativeFallbackAvailable = true,
        )
        assertEquals(2, entriesWithNative.size)
        val compressed = entriesWithNative.first { it.displayName == "CompressedEp.mp4" }
        val store = entriesWithNative.first { it.displayName == "StoreEp.mp4" }
        assertTrue(store.isStreamable)
        assertTrue(!store.requiresNativeDecompression)
        assertTrue(!compressed.isStreamable)
        assertTrue(compressed.requiresNativeDecompression)

        val onlyCompressed = buildSyntheticRar5(
            listOf(buildSyntheticRar5FileHeader("CompressedOnly.mp4", method = 3, payload = ByteArray(64)))
        )
        try {
            RemoteRarReader.listPlayableMediaEntries(
                source = RemoteZipReader.ByteArrayRangeSource(onlyCompressed),
                nativeFallbackAvailable = false,
            )
            fail("Expected UnsupportedRarException when native fallback is unavailable")
        } catch (e: RemoteRarReader.UnsupportedRarException) {
            assertEquals(RemoteRarReader.UnsupportedReason.COMPRESSED_UNSUPPORTED, e.reason)
        }
    }

    @Test
    fun rarRollingStreamValidation_rejectsHttp200OnSeekAndHtmlResponses() {
        // HTTP 206 dengan offset cocok -> valid (null error)
        assertEquals(
            null,
            com.suzu.downloader.sniffer.RarRollingStreamSession.validateRangeHttpResponse(
                code = 206,
                requestedStart = 650_000_000L,
                contentType = "application/octet-stream",
                contentRangeHeader = "bytes 650000000-1300000000/9000000000",
            ),
        )
        // HTTP 200 untuk startPos == 0 -> valid
        assertEquals(
            null,
            com.suzu.downloader.sniffer.RarRollingStreamSession.validateRangeHttpResponse(
                code = 200,
                requestedStart = 0L,
                contentType = "application/x-rar-compressed",
                contentRangeHeader = null,
            ),
        )
        // HTTP 200 saat startPos > 0 -> WAJIB ditolak agar byte-0 tidak disuapkan sebagai offset 650 MB (ARCHIVE_ERROR)
        val err200OnRange = com.suzu.downloader.sniffer.RarRollingStreamSession.validateRangeHttpResponse(
            code = 200,
            requestedStart = 650_000_000L,
            contentType = "application/octet-stream",
            contentRangeHeader = null,
        )
        assertTrue(err200OnRange != null && err200OnRange.contains("HTTP 200"))

        // Respons HTML generik (link kedaluwarsa) -> WAJIB ditolak
        val errHtml = com.suzu.downloader.sniffer.RarRollingStreamSession.validateRangeHttpResponse(
            code = 200,
            requestedStart = 0L,
            contentType = "text/html; charset=utf-8",
            contentRangeHeader = null,
        )
        assertTrue(errHtml != null && errHtml.contains("HTML"))

        // Respons HTML Google Drive Quota exceeded -> pesan spesifik kuota habis
        val errQuota = com.suzu.downloader.sniffer.RarRollingStreamSession.validateRangeHttpResponse(
            code = 200,
            requestedStart = 650_000_000L,
            contentType = "text/html; charset=utf-8",
            contentRangeHeader = null,
            htmlBodySnippet = "<html><title>Google Drive - Quota exceeded</title><body>Too many users have viewed or downloaded this file recently.</body></html>",
        )
        assertTrue(errQuota != null && errQuota.contains("quota exceeded", ignoreCase = true))

        // Respons HTML login Google Drive -> pesan spesifik privat/login
        val errPrivate = com.suzu.downloader.sniffer.RarRollingStreamSession.validateRangeHttpResponse(
            code = 200,
            requestedStart = 0L,
            contentType = "text/html; charset=utf-8",
            contentRangeHeader = null,
            htmlBodySnippet = "<html><body>Sign in</body></html>",
            finalUrl = "https://accounts.google.com/ServiceLogin",
        )
        assertTrue(errPrivate != null && errPrivate.contains("privat", ignoreCase = true))

        // Respons HTML rate-limit Google Drive (/sorry/) -> pesan spesifik rate limit
        val errRateLimit = com.suzu.downloader.sniffer.RarRollingStreamSession.validateRangeHttpResponse(
            code = 429,
            requestedStart = 0L,
            contentType = "text/html; charset=utf-8",
            contentRangeHeader = null,
            htmlBodySnippet = "<html><body>Our systems have detected unusual traffic from your computer network.</body></html>",
            finalUrl = "https://www.google.com/sorry/index",
        )
        assertTrue(errRateLimit != null && (errRateLimit.contains("rate limit", ignoreCase = true) || errRateLimit.contains("rate-limit", ignoreCase = true)))

        // Offset Content-Range tidak cocok -> ditolak
        val errMismatch = com.suzu.downloader.sniffer.RarRollingStreamSession.validateRangeHttpResponse(
            code = 206,
            requestedStart = 650_000_000L,
            contentType = "application/octet-stream",
            contentRangeHeader = "bytes 0-650000000/9000000000",
        )
        assertTrue(errMismatch != null && errMismatch.contains("offset", ignoreCase = true))

        // Ekstraksi token dari URI proxy lokal
        assertEquals(
            "abc123def456",
            LocalZipStreamServer.extractTokenFromLocalUri("http://127.0.0.1:45678/rar-cache/abc123def456/Mabotai%20BD%20-%2001.mkv"),
        )
    }
}
