package com.suzu.downloader.sniffer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

class MkvProgressiveClusterIndexTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun encodeVintSize(value: Long): ByteArray {
        return when {
            value < 0x7FL -> byteArrayOf((0x80L or value).toByte())
            value < 0x3FFFL -> byteArrayOf(
                (0x40L or (value shr 8)).toByte(),
                (value and 0xFFL).toByte(),
            )
            else -> byteArrayOf(
                (0x20L or (value shr 16)).toByte(),
                ((value shr 8) and 0xFFL).toByte(),
                (value and 0xFFL).toByte(),
            )
        }
    }

    private fun ebmlElement(idBytes: ByteArray, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(idBytes)
        out.write(encodeVintSize(body.size.toLong()))
        out.write(body)
        return out.toByteArray()
    }

    private fun uintBytes(value: Long, len: Int): ByteArray {
        val out = ByteArray(len)
        for (i in 0 until len) {
            out[len - 1 - i] = ((value shr (i * 8)) and 0xFFL).toByte()
        }
        return out
    }

    private fun buildSyntheticMkv(
        timecodeScaleNs: Long = 1_000_000L,
        clusterTimes: List<Long>,
        payloadBytesPerCluster: Int = 64,
    ): Pair<ByteArray, List<Long>> {
        val out = ByteArrayOutputStream()
        // 1. EBML Header (0x1A45DFA3)
        val ebmlBody = ByteArray(8) { 0x42 }
        out.write(ebmlElement(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), ebmlBody))

        // 2. Segment (0x18538067) with unknown size (0x01FFFFFFFFFFFFFF)
        out.write(byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67))
        out.write(byteArrayOf(0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))

        // 3. Info (0x1549A966) containing TimecodeScale (0x2AD7B1)
        val tsElem = ebmlElement(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), uintBytes(timecodeScaleNs, 4))
        out.write(ebmlElement(byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66), tsElem))

        // 4. Attachments (0x1941A469) — simulasi font besar yang berisi pola byte palsu mirip ID Cluster
        val fakeFont = ByteArray(128) { 0x11 }
        fakeFont[20] = 0x1F
        fakeFont[21] = 0x43
        fakeFont[22] = 0xB6.toByte()
        fakeFont[23] = 0x75
        out.write(ebmlElement(byteArrayOf(0x19, 0x41, 0xA4.toByte(), 0x69), fakeFont))

        // 5. Clusters (0x1F43B675)
        val offsets = mutableListOf<Long>()
        for ((idx, tc) in clusterTimes.withIndex()) {
            offsets.add(out.size().toLong())
            val clusterBody = ByteArrayOutputStream()
            // Tambahkan Position (0xA7) sebelum Timecode pada cluster ganjil untuk uji multi-child walk
            if (idx % 2 == 1) {
                clusterBody.write(ebmlElement(byteArrayOf(0xA7.toByte()), uintBytes(offsets.last(), 4)))
            }
            clusterBody.write(ebmlElement(byteArrayOf(0xE7.toByte()), uintBytes(tc, 4)))
            // SimpleBlock dummy (0xA3)
            clusterBody.write(ebmlElement(byteArrayOf(0xA3.toByte()), ByteArray(payloadBytesPerCluster) { (idx + 1).toByte() }))
            out.write(ebmlElement(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75), clusterBody.toByteArray()))
        }

        return out.toByteArray() to offsets
    }

    @Test
    fun scanFileUpTo_indexesClustersIncrementallyAndIgnoresAttachmentsFalsePositives() {
        val (mkvBytes, expectedOffsets) = buildSyntheticMkv(
            timecodeScaleNs = 1_000_000L,
            clusterTimes = listOf(0L, 5000L, 10000L, 15000L),
            payloadBytesPerCluster = 80,
        )
        val file: File = tempFolder.newFile("ep01.mkv")
        file.writeBytes(mkvBytes)

        val index = MkvProgressiveClusterIndex()

        // Tahap 1: baru sampai Cluster #1 (offset[2] belum tercapai)
        val partialLimit = expectedOffsets[2] - 4L
        index.scanFileUpTo(file, partialLimit)
        assertTrue(index.isSupported())
        assertEquals(2, index.clusterCount())
        assertEquals(5_000_000L, index.maxIndexedTimeUs())

        // Tahap 2: seluruh file selesai ditulis
        index.scanFileUpTo(file, mkvBytes.size.toLong())
        assertEquals(4, index.clusterCount())
        assertEquals(15_000_000L, index.maxIndexedTimeUs())

        // Binary search tepat di antara Cluster 1 (5s) dan Cluster 2 (10s)
        val between = index.findSeekPoints(7_500_000L)
        assertNotNull(between)
        assertEquals(5_000_000L, between?.first?.timeUs)
        assertEquals(expectedOffsets[1], between?.first?.byteOffset)
        assertEquals(10_000_000L, between?.second?.timeUs)
        assertEquals(expectedOffsets[2], between?.second?.byteOffset)

        // Target melampaui batas buffer -> clamp ke cluster terakhir terindeks
        val beyond = index.findSeekPoints(99_000_000L)
        assertEquals(15_000_000L, beyond?.first?.timeUs)
        assertEquals(expectedOffsets[3], beyond?.first?.byteOffset)
    }

    @Test
    fun scanFileUpTo_rejectsNonMkvFilesCleanly() {
        val file = tempFolder.newFile("video.mp4")
        file.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x20, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()) + ByteArray(128))
        val index = MkvProgressiveClusterIndex()
        index.scanFileUpTo(file, file.length())
        assertFalse(index.isSupported())
        assertEquals(0, index.clusterCount())
        assertNull(index.findSeekPoints(5_000_000L))
    }
}
