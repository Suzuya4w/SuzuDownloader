package com.suzu.downloader.scraper

import com.suzu.downloader.sniffer.LocalZipStreamServer
import com.suzu.downloader.util.ZipExtractorHelper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RemoteZipReaderTest {

    private fun buildZipBytes(entries: List<Pair<String, ByteArray>>, stored: Boolean): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, data) in entries) {
                val entry = ZipEntry(name)
                if (stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = data.size.toLong()
                    entry.compressedSize = data.size.toLong()
                    val crc = CRC32().apply { update(data) }.value
                    entry.crc = crc
                }
                zos.putNextEntry(entry)
                zos.write(data)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test
    fun listMediaEntries_storedAndDeflatedZips_parsesNaturallyAndSkipsMacOsx() = runBlocking {
        val dummyMp4 = ByteArray(1024) { (it % 127).toByte() }
        val zipBytes = buildZipBytes(
            entries = listOf(
                "__MACOSX/._Ep10.mp4" to byteArrayOf(1, 2, 3),
                "Anime/Ep 10.mp4" to dummyMp4,
                "Anime/readme.txt" to "hello".toByteArray(),
                "Anime/Ep 2.mkv" to dummyMp4,
                "Anime/Ep 1.mp4" to dummyMp4,
            ),
            stored = true,
        )

        val entries = RemoteZipReader.listMediaEntries(RemoteZipReader.ByteArrayRangeSource(zipBytes))
        assertEquals(3, entries.size)
        assertEquals("Ep 1.mp4", entries[0].displayName)
        assertEquals("Ep 2.mkv", entries[1].displayName)
        assertEquals("Ep 10.mp4", entries[2].displayName)
        assertTrue(entries.all { it.isStoredUncompressed })
        assertEquals(dummyMp4.size.toLong(), entries[0].uncompressedSize)
    }

    @Test
    fun localZipStreamServer_streamsStoredAndDeflatedEntriesWithRangeSupport() = runBlocking {
        val payload1 = ByteArray(4096) { (it * 7 and 0xFF).toByte() }
        val payload2 = "Episode2StreamPayloadContent_1234567890".repeat(50).toByteArray()

        val tempZipStored = Files.createTempFile("test_stored_", ".zip").toFile()
        val tempZipDeflated = Files.createTempFile("test_deflated_", ".zip").toFile()
        try {
            tempZipStored.writeBytes(buildZipBytes(listOf("Ep1.mp4" to payload1), stored = true))
            tempZipDeflated.writeBytes(buildZipBytes(listOf("Ep2.mp4" to payload2), stored = false))

            val storedEntries = RemoteZipReader.listMediaEntries(RemoteZipReader.LocalFileRangeSource(tempZipStored))
            assertEquals(1, storedEntries.size)
            val storedUrl = LocalZipStreamServer.registerLocalFileEntry(tempZipStored, storedEntries[0])

            val conn = (URL(storedUrl).openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=100-199")
            }
            assertEquals(206, conn.responseCode)
            val slice = conn.inputStream.readBytes()
            assertEquals(100, slice.size)
            assertTrue(payload1.copyOfRange(100, 200).contentEquals(slice))

            val deflatedEntries = RemoteZipReader.listMediaEntries(RemoteZipReader.LocalFileRangeSource(tempZipDeflated))
            assertEquals(1, deflatedEntries.size)
            assertTrue(deflatedEntries[0].isDeflated)
            val deflatedUrl = LocalZipStreamServer.registerLocalFileEntry(tempZipDeflated, deflatedEntries[0])
            val conn2 = URL(deflatedUrl).openConnection() as HttpURLConnection
            assertEquals(200, conn2.responseCode)
            val fullDeflated = conn2.inputStream.readBytes()
            assertTrue(payload2.contentEquals(fullDeflated))
        } finally {
            tempZipStored.delete()
            tempZipDeflated.delete()
        }
    }

    @Test
    fun zipExtractorHelper_extractsOnlyMediaFilesSafely() {
        val tempZip = Files.createTempFile("test_extract_", ".zip").toFile()
        val outDir = Files.createTempDirectory("test_extract_out_").toFile()
        try {
            val videoData = "fake-mp4-content".toByteArray()
            tempZip.writeBytes(
                buildZipBytes(
                    entries = listOf(
                        "Batch/Episode 02.mkv" to videoData,
                        "Batch/Episode 01.mp4" to videoData,
                        "Batch/notes.txt" to "ignore me".toByteArray(),
                        "__MACOSX/._Episode 01.mp4" to videoData,
                    ),
                    stored = false,
                )
            )
            val extracted = ZipExtractorHelper.extractMediaFromZip(tempZip, outDir)
            assertEquals(2, extracted.size)
            assertEquals("Episode 01.mp4", extracted[0].displayName)
            assertEquals("Episode 02.mkv", extracted[1].displayName)
            assertTrue(extracted.all { it.isVideo && it.file.exists() })
        } finally {
            tempZip.delete()
            outDir.deleteRecursively()
        }
    }
}
