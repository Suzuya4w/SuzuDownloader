package com.suzu.downloader.sniffer

import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Indeks Cluster Matroska/EBML inkremental untuk progressive seeking pada file `.mkv`/`.webm`
 * yang masih dalam proses dekompresi RAR (baik di cache lokal HP maupun via PC Relay).
 *
 * Memindai elemen top-level di dalam `Segment` secara struktural (melewati `Tracks`,
 * `Attachments`, dan payload video/audio tanpa membaca isinya) sehingga nol false-positive
 * dan overhead I/O sangat minimal (~16 KB untuk seluruh video 600 MB).
 */
class MkvProgressiveClusterIndex {

    data class ClusterPoint(
        val timeUs: Long,
        val byteOffset: Long,
    )

    private val rwLock = ReentrantReadWriteLock()
    private val timesUs = ArrayList<Long>(512)
    private val offsets = ArrayList<Long>(512)

    private var notMkv = false
    private var stopped = false
    private var inSegment = false
    private var nextOffset = 0L
    private var timecodeScaleNs = 1_000_000L

    @Volatile
    private var remoteSupported = false

    fun markRemoteSupported(supported: Boolean) {
        remoteSupported = supported
    }

    fun isSupported(): Boolean = rwLock.read {
        (!notMkv && (inSegment || timesUs.isNotEmpty())) || remoteSupported
    }

    fun clusterCount(): Int = rwLock.read { timesUs.size }

    fun maxIndexedTimeUs(): Long = rwLock.read {
        if (timesUs.isEmpty()) -1L else timesUs[timesUs.size - 1]
    }

    /**
     * Memasukkan daftar Cluster baru dari PC Relay (`(timeMs, byteOffset)`).
     */
    fun appendClustersMs(pairs: List<Pair<Long, Long>>) {
        if (pairs.isEmpty()) return
        rwLock.write {
            remoteSupported = true
            for ((timeMs, byteOff) in pairs) {
                if (timeMs < 0L || byteOff < 0L) continue
                val timeUs = timeMs * 1000L
                val lastOff = if (offsets.isEmpty()) -1L else offsets[offsets.size - 1]
                if (byteOff > lastOff) {
                    timesUs.add(timeUs)
                    offsets.add(byteOff)
                }
            }
        }
    }

    /**
     * Mencari pasangan titik Cluster `(prevOrEqual, nextOrSame)` untuk target [targetTimeUs].
     * Mengembalikan `null` bila belum ada Cluster terindeks sama sekali.
     */
    fun findSeekPoints(targetTimeUs: Long): Pair<ClusterPoint, ClusterPoint>? = rwLock.read {
        val size = timesUs.size
        if (size == 0) return null
        if (targetTimeUs <= timesUs[0]) {
            val first = ClusterPoint(timesUs[0], offsets[0])
            return first to first
        }
        val lastIdx = size - 1
        if (targetTimeUs >= timesUs[lastIdx]) {
            val last = ClusterPoint(timesUs[lastIdx], offsets[lastIdx])
            return last to last
        }

        // Binary search: cari indeks terbesar dengan timesUs[idx] <= targetTimeUs
        var low = 0
        var high = lastIdx
        while (low <= high) {
            val mid = (low + high) ushr 1
            val midTime = timesUs[mid]
            if (midTime <= targetTimeUs) {
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        val floorIdx = high.coerceIn(0, lastIdx)
        val first = ClusterPoint(timesUs[floorIdx], offsets[floorIdx])
        val second = if (floorIdx + 1 <= lastIdx && timesUs[floorIdx] < targetTimeUs) {
            ClusterPoint(timesUs[floorIdx + 1], offsets[floorIdx + 1])
        } else {
            first
        }
        first to second
    }

    /**
     * Memindai elemen EBML baru dari file lokal [file] hingga batas [availableBytes].
     */
    fun scanFileUpTo(file: File, availableBytes: Long) {
        if (availableBytes < 16L || !file.exists()) return
        rwLock.write {
            if (notMkv || stopped) return
            try {
                RandomAccessFile(file, "r").use { raf ->
                    val safeAvail = minOf(availableBytes, raf.length())
                    if (safeAvail < 16L) return

                    if (!inSegment) {
                        if (safeAvail < 64L) return
                        val headLen = minOf(128L, safeAvail).toInt()
                        val head = ByteArray(headLen)
                        raf.seek(0L)
                        raf.readFully(head)

                        val ebmlId = readVintId(head, 0)
                        if (ebmlId == null || ebmlId.first != ID_EBML) {
                            notMkv = true
                            return
                        }
                        val ebmlSize = readVintSize(head, ebmlId.second)
                        if (ebmlSize == null || ebmlSize.first < 0L) {
                            notMkv = true
                            return
                        }
                        val segOff = ebmlSize.second.toLong() + ebmlSize.first
                        if (segOff + 12L > safeAvail) return

                        val segHeadLen = minOf(16L, safeAvail - segOff).toInt()
                        val segHead = ByteArray(segHeadLen)
                        raf.seek(segOff)
                        raf.readFully(segHead)

                        val segId = readVintId(segHead, 0)
                        if (segId == null || segId.first != ID_SEGMENT) {
                            notMkv = true
                            return
                        }
                        val segSize = readVintSize(segHead, segId.second)
                        if (segSize == null) {
                            notMkv = true
                            return
                        }
                        nextOffset = segOff + segSize.second.toLong()
                        inSegment = true
                    }

                    val hdrBuf = ByteArray(128)
                    var steps = 0
                    while (nextOffset + 12L <= safeAvail && steps < 4096) {
                        steps++
                        val toRead = minOf(hdrBuf.size.toLong(), safeAvail - nextOffset).toInt()
                        if (toRead < 4) break
                        raf.seek(nextOffset)
                        raf.readFully(hdrBuf, 0, toRead)

                        val idRes = readVintId(hdrBuf, 0, toRead) ?: run {
                            stopped = true
                            break
                        }
                        val eid = idRes.first
                        val p1 = idRes.second
                        val szRes = readVintSize(hdrBuf, p1, toRead) ?: break
                        val esz = szRes.first
                        val p2 = szRes.second
                        val dataStart = nextOffset + p2.toLong()

                        if (eid == ID_INFO) {
                            if (esz < 0L) {
                                stopped = true
                                break
                            }
                            if (dataStart + esz > safeAvail) break
                            if (esz <= 65536L) {
                                val infoData = ByteArray(esz.toInt())
                                raf.seek(dataStart)
                                raf.readFully(infoData)
                                parseInfoChildren(infoData)
                            }
                            nextOffset = dataStart + esz
                            continue
                        }

                        if (eid == ID_CLUSTER) {
                            val maxProbe = if (esz >= 0L) minOf(96L, esz).toInt() else 96
                            val availInCluster = safeAvail - dataStart
                            if (availInCluster < 4L) break
                            val probeLen = minOf(maxProbe.toLong(), availInCluster).toInt()
                            val probe = if (p2 + probeLen <= toRead) {
                                hdrBuf.copyOfRange(p2, p2 + probeLen)
                            } else {
                                ByteArray(probeLen).also {
                                    raf.seek(dataStart)
                                    raf.readFully(it)
                                }
                            }
                            val tc = extractClusterTimecode(probe)
                            if (tc == null && availInCluster < maxProbe.toLong()) {
                                // Tunggu lebih banyak byte Cluster sebelum menyerah mencari Timecode
                                break
                            }
                            if (tc != null) {
                                val timeUs = (tc * timecodeScaleNs) / 1000L
                                val lastOff = if (offsets.isEmpty()) -1L else offsets[offsets.size - 1]
                                if (nextOffset > lastOff) {
                                    timesUs.add(timeUs)
                                    offsets.add(nextOffset)
                                }
                            }
                            if (esz < 0L) {
                                stopped = true
                                break
                            }
                            nextOffset = dataStart + esz
                            continue
                        }

                        if (esz < 0L) {
                            stopped = true
                            break
                        }
                        nextOffset = dataStart + esz
                    }
                }
            } catch (_: Exception) {
                // Abaikan error baca parsial saat producer masih menulis
            }
        }
    }

    private fun parseInfoChildren(data: ByteArray) {
        var pos = 0
        val len = data.size
        while (pos < len) {
            val idRes = readVintId(data, pos, len) ?: break
            val eid = idRes.first
            val szRes = readVintSize(data, idRes.second, len) ?: break
            val esz = szRes.first
            val p2 = szRes.second
            if (esz < 0L || p2 + esz > len) break
            if (eid == ID_TIMECODE_SCALE && esz in 1L..8L) {
                val scale = readUnsignedInt(data, p2, esz.toInt())
                if (scale != null && scale > 0L) {
                    timecodeScaleNs = scale
                }
            }
            pos = (p2 + esz).toInt()
        }
    }

    private fun extractClusterTimecode(data: ByteArray): Long? {
        var pos = 0
        val len = data.size
        for (i in 0 until 8) {
            if (pos >= len) break
            val idRes = readVintId(data, pos, len) ?: break
            val eid = idRes.first
            val szRes = readVintSize(data, idRes.second, len) ?: break
            val esz = szRes.first
            val p2 = szRes.second
            if (eid == ID_TIMECODE) {
                if (esz in 0L..8L && p2 + esz <= len) {
                    return readUnsignedInt(data, p2, esz.toInt())
                }
                return null
            }
            if (esz < 0L || p2 + esz > len) break
            pos = (p2 + esz).toInt()
        }
        return null
    }

    companion object {
        private const val ID_EBML = 0x1A45DFA3L
        private const val ID_SEGMENT = 0x18538067L
        private const val ID_INFO = 0x1549A966L
        private const val ID_TIMECODE_SCALE = 0x2AD7B1L
        private const val ID_CLUSTER = 0x1F43B675L
        private const val ID_TIMECODE = 0xE7L

        internal fun readVintId(buf: ByteArray, pos: Int, limit: Int = buf.size): Pair<Long, Int>? {
            if (pos >= limit) return null
            val b0 = buf[pos].toInt() and 0xFF
            if (b0 == 0) return null
            var mask = 0x80
            var length = 1
            while (length <= 4 && (b0 and mask) == 0) {
                mask = mask ushr 1
                length++
            }
            if (length > 4 || pos + length > limit) return null
            var value = 0L
            for (i in 0 until length) {
                value = (value shl 8) or (buf[pos + i].toLong() and 0xFFL)
            }
            return value to (pos + length)
        }

        internal fun readVintSize(buf: ByteArray, pos: Int, limit: Int = buf.size): Pair<Long, Int>? {
            if (pos >= limit) return null
            val b0 = buf[pos].toInt() and 0xFF
            if (b0 == 0) return null
            var mask = 0x80
            var length = 1
            while (length <= 8 && (b0 and mask) == 0) {
                mask = mask ushr 1
                length++
            }
            if (length > 8 || pos + length > limit) return null
            var value = (b0 and (mask - 1)).toLong()
            for (i in 1 until length) {
                value = (value shl 8) or (buf[pos + i].toLong() and 0xFFL)
            }
            val unknownVal = (1L shl (7 * length)) - 1L
            if (value == unknownVal) {
                return -1L to (pos + length)
            }
            return value to (pos + length)
        }

        internal fun readUnsignedInt(buf: ByteArray, pos: Int, size: Int): Long? {
            if (size < 0 || size > 8 || pos + size > buf.size) return null
            var value = 0L
            for (i in 0 until size) {
                value = (value shl 8) or (buf[pos + i].toLong() and 0xFFL)
            }
            return value
        }
    }
}
