package com.suzu.downloader.sniffer

import android.content.Context
import android.net.Uri
import com.suzu.downloader.data.model.MediaChapter
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Ekstraktor metadata Chapter bawaan untuk kontainer MKV/WebM (EBML `Chapters` / `SeekHead`)
 * maupun MP4/M4V/M4A (atom `moov/udta/chpl`).
 * Mendukung file lokal (`file://`, `content://`) maupun stream HTTP Range / ZIP-RAR lokal.
 */
object MediaChapterParser {

    private const val MAX_CACHE_ENTRIES = 64
    private val chapterCache = ConcurrentHashMap<String, List<MediaChapter>>()

    fun clearCache() {
        chapterCache.clear()
    }

    suspend fun extractChapters(
        context: Context,
        mediaUri: String,
        headers: Map<String, String> = emptyMap(),
        durationHintMs: Long = 0L,
        forceRefresh: Boolean = false,
    ): List<MediaChapter> = withContext(Dispatchers.IO) {
        val cleanUri = mediaUri.trim()
        if (cleanUri.isEmpty()) return@withContext emptyList()
        val cacheKey = "$cleanUri|$durationHintMs"
        if (!forceRefresh) {
            chapterCache[cacheKey]?.let { return@withContext it }
        }

        val parsed = runCatching {
            openReader(context, cleanUri, headers)?.use { reader ->
                val totalSize = reader.size()
                if (totalSize < 32L) return@use emptyList()
                val magic = reader.readAt(0L, 12) ?: return@use emptyList()
                val rawChapters = when {
                    isEbmlHeader(magic) -> parseMkvChapters(reader, totalSize)
                    isMp4Header(magic) -> parseMp4Chapters(reader, totalSize)
                    else -> emptyList()
                }
                finalizeChapters(rawChapters, durationHintMs)
            } ?: emptyList()
        }.getOrDefault(emptyList())

        if (chapterCache.size >= MAX_CACHE_ENTRIES) {
            chapterCache.clear()
        }
        chapterCache[cacheKey] = parsed
        parsed
    }

    private fun finalizeChapters(
        raw: List<MediaChapter>,
        durationHintMs: Long,
    ): List<MediaChapter> {
        if (raw.isEmpty()) return emptyList()
        val sorted = raw
            .filter { it.startMs >= 0L }
            .sortedBy { it.startMs }
            .distinctBy { it.startMs / 500L }
        if (sorted.isEmpty()) return emptyList()

        return sorted.mapIndexed { idx, ch ->
            val nextStart = sorted.getOrNull(idx + 1)?.startMs
            val resolvedEnd = when {
                ch.endMs != null && ch.endMs > ch.startMs -> ch.endMs
                nextStart != null && nextStart > ch.startMs -> nextStart
                durationHintMs > ch.startMs -> durationHintMs
                else -> null
            }
            val cleanTitle = ch.title.trim().ifBlank { "Chapter ${idx + 1}" }
            ch.copy(
                index = idx,
                title = cleanTitle,
                endMs = resolvedEnd,
            )
        }
    }

    private fun isEbmlHeader(head: ByteArray): Boolean {
        return head.size >= 4 &&
            (head[0].toInt() and 0xFF) == 0x1A &&
            (head[1].toInt() and 0xFF) == 0x45 &&
            (head[2].toInt() and 0xFF) == 0xDF &&
            (head[3].toInt() and 0xFF) == 0xA3
    }

    private fun isMp4Header(head: ByteArray): Boolean {
        if (head.size < 8) return false
        val boxType = String(head, 4, 4, StandardCharsets.US_ASCII)
        return boxType == "ftyp" || boxType == "moov" || boxType == "mdat" || boxType == "free"
    }

    // =========================================================================
    // 1. MATROSKA / WEBM CHAPTER PARSER (EBML)
    // =========================================================================

    private const val ID_EBML = 0x1A45DFA3L
    private const val ID_SEGMENT = 0x18538067L
    private const val ID_SEEK_HEAD = 0x114D9B74L
    private const val ID_SEEK = 0x4DBBL
    private const val ID_SEEK_ID = 0x53ABL
    private const val ID_SEEK_POSITION = 0x53ACL
    private const val ID_CLUSTER = 0x1F43B675L
    private const val ID_CHAPTERS = 0x1043A770L
    private const val ID_EDITION_ENTRY = 0x45B9L
    private const val ID_CHAPTER_ATOM = 0xB6L
    private const val ID_CHAPTER_TIME_START = 0x91L
    private const val ID_CHAPTER_TIME_END = 0x92L
    private const val ID_CHAPTER_FLAG_HIDDEN = 0x98L
    private const val ID_CHAPTER_DISPLAY = 0x80L
    private const val ID_CHAP_STRING = 0x85L

    private fun parseMkvChapters(reader: RandomByteReader, totalSize: Long): List<MediaChapter> {
        val head = reader.readAt(0L, 64) ?: return emptyList()
        val ebmlId = MkvProgressiveClusterIndex.readVintId(head, 0) ?: return emptyList()
        if (ebmlId.first != ID_EBML) return emptyList()
        val ebmlSize = MkvProgressiveClusterIndex.readVintSize(head, ebmlId.second) ?: return emptyList()
        if (ebmlSize.first < 0L) return emptyList()

        val segOffset = ebmlSize.second.toLong() + ebmlSize.first
        val segHead = reader.readAt(segOffset, 24) ?: return emptyList()
        val segId = MkvProgressiveClusterIndex.readVintId(segHead, 0) ?: return emptyList()
        if (segId.first != ID_SEGMENT) return emptyList()
        val segSize = MkvProgressiveClusterIndex.readVintSize(segHead, segId.second) ?: return emptyList()

        val segDataStart = segOffset + segSize.second.toLong()
        val segDataEnd = if (segSize.first > 0L) {
            minOf(totalSize, segDataStart + segSize.first)
        } else {
            totalSize
        }

        var cursor = segDataStart
        var chaptersRelOffsetFromSeekHead: Long? = null
        var steps = 0

        while (cursor + 8L <= segDataEnd && steps < 256) {
            steps++
            val hdr = reader.readAt(cursor, 16) ?: break
            val idRes = MkvProgressiveClusterIndex.readVintId(hdr, 0) ?: break
            val szRes = MkvProgressiveClusterIndex.readVintSize(hdr, idRes.second) ?: break
            val eid = idRes.first
            val esz = szRes.first
            val dataStart = cursor + szRes.second.toLong()

            if (eid == ID_CHAPTERS && esz > 0L && esz <= 2 * 1024 * 1024L) {
                val payload = reader.readAt(dataStart, esz.toInt()) ?: return emptyList()
                return parseChaptersElement(payload)
            }

            if (eid == ID_SEEK_HEAD && esz > 0L && esz <= 256 * 1024L) {
                val seekBytes = reader.readAt(dataStart, esz.toInt())
                if (seekBytes != null) {
                    val found = findChaptersOffsetInSeekHead(seekBytes)
                    if (found != null && found >= 0L) {
                        chaptersRelOffsetFromSeekHead = found
                    }
                }
            }

            if (eid == ID_CLUSTER || esz < 0L) {
                break
            }
            cursor = dataStart + esz
        }

        // Jika blok Chapters berada di akhir file dan direferensikan oleh SeekHead:
        val targetRel = chaptersRelOffsetFromSeekHead ?: return emptyList()
        val chaptersAbsOffset = segDataStart + targetRel
        if (chaptersAbsOffset + 8L <= segDataEnd) {
            val hdr = reader.readAt(chaptersAbsOffset, 16) ?: return emptyList()
            val idRes = MkvProgressiveClusterIndex.readVintId(hdr, 0) ?: return emptyList()
            val szRes = MkvProgressiveClusterIndex.readVintSize(hdr, idRes.second) ?: return emptyList()
            if (idRes.first == ID_CHAPTERS && szRes.first > 0L && szRes.first <= 2 * 1024 * 1024L) {
                val payload = reader.readAt(chaptersAbsOffset + szRes.second.toLong(), szRes.first.toInt())
                    ?: return emptyList()
                return parseChaptersElement(payload)
            }
        }
        return emptyList()
    }

    private fun findChaptersOffsetInSeekHead(data: ByteArray): Long? {
        var pos = 0
        while (pos < data.size) {
            val idRes = MkvProgressiveClusterIndex.readVintId(data, pos) ?: break
            val szRes = MkvProgressiveClusterIndex.readVintSize(data, idRes.second) ?: break
            val esz = szRes.first
            val p2 = szRes.second
            if (esz < 0L || p2 + esz > data.size) break
            if (idRes.first == ID_SEEK) {
                val end = (p2 + esz).toInt()
                var sub = p2
                var seekIdVal: Long? = null
                var seekPosVal: Long? = null
                while (sub < end) {
                    val sId = MkvProgressiveClusterIndex.readVintId(data, sub, end) ?: break
                    val sSz = MkvProgressiveClusterIndex.readVintSize(data, sId.second, end) ?: break
                    val subEsz = sSz.first
                    val subStart = sSz.second
                    if (subEsz < 0L || subStart + subEsz > end) break
                    if (sId.first == ID_SEEK_ID && subEsz in 1L..8L) {
                        seekIdVal = MkvProgressiveClusterIndex.readUnsignedInt(data, subStart, subEsz.toInt())
                    } else if (sId.first == ID_SEEK_POSITION && subEsz in 1L..8L) {
                        seekPosVal = MkvProgressiveClusterIndex.readUnsignedInt(data, subStart, subEsz.toInt())
                    }
                    sub = (subStart + subEsz).toInt()
                }
                if (seekIdVal == ID_CHAPTERS && seekPosVal != null) {
                    return seekPosVal
                }
            }
            pos = (p2 + esz).toInt()
        }
        return null
    }

    private fun parseChaptersElement(data: ByteArray): List<MediaChapter> {
        val result = mutableListOf<MediaChapter>()
        var pos = 0
        while (pos < data.size) {
            val idRes = MkvProgressiveClusterIndex.readVintId(data, pos) ?: break
            val szRes = MkvProgressiveClusterIndex.readVintSize(data, idRes.second) ?: break
            val esz = szRes.first
            val p2 = szRes.second
            if (esz < 0L || p2 + esz > data.size) break
            if (idRes.first == ID_EDITION_ENTRY) {
                parseEditionEntry(data, p2, (p2 + esz).toInt(), result)
                if (result.isNotEmpty()) break
            }
            pos = (p2 + esz).toInt()
        }
        return result
    }

    private fun parseEditionEntry(
        data: ByteArray,
        start: Int,
        end: Int,
        out: MutableList<MediaChapter>,
    ) {
        var pos = start
        while (pos < end) {
            val idRes = MkvProgressiveClusterIndex.readVintId(data, pos, end) ?: break
            val szRes = MkvProgressiveClusterIndex.readVintSize(data, idRes.second, end) ?: break
            val esz = szRes.first
            val p2 = szRes.second
            if (esz < 0L || p2 + esz > end) break
            if (idRes.first == ID_CHAPTER_ATOM) {
                parseChapterAtom(data, p2, (p2 + esz).toInt())?.let { out.add(it) }
            }
            pos = (p2 + esz).toInt()
        }
    }

    private fun parseChapterAtom(data: ByteArray, start: Int, end: Int): MediaChapter? {
        var pos = start
        var startNs: Long? = null
        var endNs: Long? = null
        var isHidden = false
        var title = ""

        while (pos < end) {
            val idRes = MkvProgressiveClusterIndex.readVintId(data, pos, end) ?: break
            val szRes = MkvProgressiveClusterIndex.readVintSize(data, idRes.second, end) ?: break
            val esz = szRes.first
            val p2 = szRes.second
            if (esz < 0L || p2 + esz > end) break
            val childEnd = (p2 + esz).toInt()
            when (idRes.first) {
                ID_CHAPTER_TIME_START -> {
                    if (esz in 1L..8L) {
                        startNs = MkvProgressiveClusterIndex.readUnsignedInt(data, p2, esz.toInt())
                    }
                }
                ID_CHAPTER_TIME_END -> {
                    if (esz in 1L..8L) {
                        endNs = MkvProgressiveClusterIndex.readUnsignedInt(data, p2, esz.toInt())
                    }
                }
                ID_CHAPTER_FLAG_HIDDEN -> {
                    if (esz in 1L..8L) {
                        val flag = MkvProgressiveClusterIndex.readUnsignedInt(data, p2, esz.toInt()) ?: 0L
                        isHidden = flag == 1L
                    }
                }
                ID_CHAPTER_DISPLAY -> {
                    if (title.isBlank()) {
                        title = parseChapterDisplay(data, p2, childEnd)
                    }
                }
            }
            pos = childEnd
        }

        if (isHidden || startNs == null) return null
        return MediaChapter(
            index = 0,
            title = title,
            startMs = (startNs / 1_000_000L).coerceAtLeast(0L),
            endMs = endNs?.let { (it / 1_000_000L).coerceAtLeast(0L) },
        )
    }

    private fun parseChapterDisplay(data: ByteArray, start: Int, end: Int): String {
        var pos = start
        while (pos < end) {
            val idRes = MkvProgressiveClusterIndex.readVintId(data, pos, end) ?: break
            val szRes = MkvProgressiveClusterIndex.readVintSize(data, idRes.second, end) ?: break
            val esz = szRes.first
            val p2 = szRes.second
            if (esz < 0L || p2 + esz > end) break
            if (idRes.first == ID_CHAP_STRING && esz > 0L) {
                return String(data, p2, esz.toInt(), StandardCharsets.UTF_8).trim()
            }
            pos = (p2 + esz).toInt()
        }
        return ""
    }

    // =========================================================================
    // 2. MP4 / M4V NERO CHAPTER PARSER (`moov/udta/chpl`)
    // =========================================================================

    private fun parseMp4Chapters(reader: RandomByteReader, totalSize: Long): List<MediaChapter> {
        val moovBounds = findMp4Box(reader, 0L, totalSize, "moov") ?: return emptyList()
        val udtaBounds = findMp4Box(reader, moovBounds.first, moovBounds.second, "udta") ?: return emptyList()
        val chplBounds = findMp4Box(reader, udtaBounds.first, udtaBounds.second, "chpl") ?: return emptyList()
        val payloadLen = (chplBounds.second - chplBounds.first).toInt()
        if (payloadLen < 9 || payloadLen > 1024 * 1024) return emptyList()

        val buf = reader.readAt(chplBounds.first, payloadLen) ?: return emptyList()
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.BIG_ENDIAN)
        val version = bb.get().toInt() and 0xFF
        bb.position(4) // lewati 3-byte flags
        val count = if (version == 1) {
            if (bb.remaining() < 5) return emptyList()
            bb.get() // reserved 1 byte
            bb.int
        } else {
            if (bb.remaining() < 1) return emptyList()
            bb.get().toInt() and 0xFF
        }
        if (count <= 0 || count > 2000) return emptyList()

        val chapters = mutableListOf<MediaChapter>()
        for (i in 0 until count) {
            if (bb.remaining() < 9) break
            val start100Ns = bb.long
            val titleLen = bb.get().toInt() and 0xFF
            if (bb.remaining() < titleLen) break
            val titleBytes = ByteArray(titleLen)
            bb.get(titleBytes)
            val title = String(titleBytes, StandardCharsets.UTF_8).trim()
            chapters.add(
                MediaChapter(
                    index = i,
                    title = title,
                    startMs = (start100Ns / 10_000L).coerceAtLeast(0L),
                )
            )
        }
        return chapters
    }

    private fun findMp4Box(
        reader: RandomByteReader,
        start: Long,
        end: Long,
        targetType: String,
    ): Pair<Long, Long>? {
        var cursor = start
        var steps = 0
        while (cursor + 8L <= end && steps < 512) {
            steps++
            val hdr = reader.readAt(cursor, 16) ?: break
            if (hdr.size < 8) break
            val bb = ByteBuffer.wrap(hdr).order(ByteOrder.BIG_ENDIAN)
            val size32 = bb.int.toLong() and 0xFFFFFFFFL
            val typeBytes = ByteArray(4)
            bb.get(typeBytes)
            val type = String(typeBytes, StandardCharsets.US_ASCII)
            val (boxSize, headerLen) = when (size32) {
                0L -> (end - cursor) to 8L
                1L -> {
                    if (hdr.size < 16) break
                    bb.long to 16L
                }
                else -> size32 to 8L
            }
            if (boxSize < headerLen || cursor + boxSize > end) break
            if (type == targetType) {
                return (cursor + headerLen) to (cursor + boxSize)
            }
            cursor += boxSize
        }
        return null
    }

    // =========================================================================
    // 3. RANDOM BYTE READER (LOCAL FILE, CONTENT URI, & HTTP RANGE)
    // =========================================================================

    private interface RandomByteReader : Closeable {
        fun size(): Long
        fun readAt(offset: Long, length: Int): ByteArray?
    }

    private fun openReader(
        context: Context,
        uriString: String,
        headers: Map<String, String>,
    ): RandomByteReader? {
        val uri = Uri.parse(uriString)
        val scheme = uri.scheme?.lowercase().orEmpty()
        return when {
            scheme == "file" -> {
                val file = File(uri.path.orEmpty())
                if (file.exists() && file.canRead()) FileByteReader(file) else null
            }
            scheme.isEmpty() && uriString.startsWith("/") -> {
                val file = File(uriString)
                if (file.exists() && file.canRead()) FileByteReader(file) else null
            }
            scheme == "content" -> ContentUriByteReader.open(context, uri)
            scheme == "http" || scheme == "https" -> HttpRangeByteReader.open(uriString, headers)
            else -> null
        }
    }

    private class FileByteReader(file: File) : RandomByteReader {
        private val raf = RandomAccessFile(file, "r")
        override fun size(): Long = raf.length()
        override fun readAt(offset: Long, length: Int): ByteArray? {
            if (offset < 0L || length <= 0 || offset >= raf.length()) return null
            val toRead = minOf(length.toLong(), raf.length() - offset).toInt()
            val out = ByteArray(toRead)
            raf.seek(offset)
            raf.readFully(out)
            return out
        }
        override fun close() = raf.close()
    }

    private class ContentUriByteReader(
        private val pfd: android.os.ParcelFileDescriptor,
        private val fis: FileInputStream,
    ) : RandomByteReader {
        private val channel = fis.channel
        override fun size(): Long = runCatching { channel.size() }.getOrDefault(-1L)
        override fun readAt(offset: Long, length: Int): ByteArray? {
            val total = size()
            if (offset < 0L || length <= 0 || (total in 0L..offset)) return null
            val toRead = if (total > 0L) minOf(length.toLong(), total - offset).toInt() else length
            val buf = ByteBuffer.allocate(toRead)
            var readTotal = 0
            while (readTotal < toRead) {
                val n = channel.read(buf, offset + readTotal)
                if (n <= 0) break
                readTotal += n
            }
            if (readTotal <= 0) return null
            return if (readTotal == toRead) buf.array() else buf.array().copyOf(readTotal)
        }
        override fun close() {
            runCatching { fis.close() }
            runCatching { pfd.close() }
        }
        companion object {
            fun open(context: Context, uri: Uri): ContentUriByteReader? {
                return try {
                    val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
                    val fis = FileInputStream(pfd.fileDescriptor)
                    ContentUriByteReader(pfd, fis)
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    private class HttpRangeByteReader(
        private val url: String,
        private val headers: Map<String, String>,
        private val contentLength: Long,
        private val headCache: ByteArray,
    ) : RandomByteReader {
        private val client = NetworkClientProvider.defaultClient.newBuilder()
            .callTimeout(6, TimeUnit.SECONDS)
            .build()

        override fun size(): Long = contentLength

        override fun readAt(offset: Long, length: Int): ByteArray? {
            if (offset < 0L || length <= 0) return null
            if (offset + length <= headCache.size) {
                return headCache.copyOfRange(offset.toInt(), (offset + length).toInt())
            }
            if (contentLength > 0L && offset >= contentLength) return null
            val endByte = if (contentLength > 0L) {
                minOf(contentLength - 1L, offset + length - 1L)
            } else {
                offset + length - 1L
            }
            val req = Request.Builder()
                .url(url)
                .header("Range", "bytes=$offset-$endByte")
                .apply {
                    headers.forEach { (k, v) ->
                        if (!k.equals("Range", ignoreCase = true)) header(k, v)
                    }
                }
                .build()
            return try {
                client.newCall(req).execute().use { resp ->
                    if (resp.code != 206 && resp.code != 200) return null
                    val bytes = resp.body?.bytes() ?: return null
                    if (resp.code == 200) {
                        if (offset >= bytes.size) return null
                        val sliceEnd = minOf(bytes.size, (offset + length).toInt())
                        bytes.copyOfRange(offset.toInt(), sliceEnd)
                    } else {
                        bytes
                    }
                }
            } catch (_: Exception) {
                null
            }
        }

        override fun close() = Unit

        companion object {
            fun open(url: String, headers: Map<String, String>): HttpRangeByteReader? {
                val client = NetworkClientProvider.defaultClient.newBuilder()
                    .callTimeout(6, TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder()
                    .url(url)
                    .header("Range", "bytes=0-65535")
                    .apply {
                        headers.forEach { (k, v) ->
                            if (!k.equals("Range", ignoreCase = true)) header(k, v)
                        }
                    }
                    .build()
                return try {
                    client.newCall(req).execute().use { resp ->
                        if (resp.code != 206 && resp.code != 200) return null
                        val raw = resp.body?.bytes() ?: return null
                        if (raw.size < 32) return null
                        val contentRange = resp.header("Content-Range")
                        val total = contentRange?.substringAfterLast('/')?.toLongOrNull()
                            ?: if (resp.code == 200) raw.size.toLong() else -1L
                        val headCache = if (raw.size > 65536) raw.copyOf(65536) else raw
                        HttpRangeByteReader(
                            url = url,
                            headers = headers,
                            contentLength = total,
                            headCache = headCache,
                        )
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
}