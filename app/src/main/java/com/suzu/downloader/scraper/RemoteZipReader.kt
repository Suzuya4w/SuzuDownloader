package com.suzu.downloader.scraper

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pembaca struktur arsip ZIP jarak jauh (melalui HTTP Range) maupun lokal tanpa mengunduh seluruh file.
 * Membaca End of Central Directory (EOCD / ZIP64), Central Directory, serta Local File Header
 * untuk mendapatkan offset data mentah setiap berkas di dalam ZIP.
 */
object RemoteZipReader {

    private const val EOCD_SIG = 0x06054b50
    private const val ZIP64_EOCD_LOCATOR_SIG = 0x07064b50
    private const val ZIP64_EOCD_SIG = 0x06064b50
    private const val CD_HEADER_SIG = 0x02014b50
    private const val LOCAL_FILE_HEADER_SIG = 0x04034b50
    private const val MAX_TAIL_BYTES = 65557L // 65535 max comment + 22 bytes EOCD

    data class RemoteZipEntry(
        val fileName: String,
        val compressionMethod: Int, // 0 = STORE, 8 = DEFLATE
        val compressedSize: Long,
        val uncompressedSize: Long,
        val localHeaderOffset: Long,
        val dataOffset: Long,
        val isDirectory: Boolean,
    ) {
        val displayName: String
            get() = fileName.substringAfterLast('/').ifBlank { fileName }

        val isStoredUncompressed: Boolean
            get() = compressionMethod == 0

        val isDeflated: Boolean
            get() = compressionMethod == 8
    }

    interface RangeSource {
        suspend fun totalSize(): Long
        suspend fun readRange(start: Long, endInclusive: Long): ByteArray
    }

    class HttpRangeSource(
        private val client: OkHttpClient = NetworkClientProvider.defaultClient,
        private val url: String,
        private val headers: Map<String, String> = emptyMap(),
        knownTotalSize: Long = -1L,
    ) : RangeSource {
        @Volatile
        private var cachedTotalSize: Long = knownTotalSize

        private fun applyHeaders(builder: Request.Builder) {
            var hasUa = false
            headers.forEach { (k, v) ->
                if (!k.equals("Range", ignoreCase = true) && !k.equals("Accept-Encoding", ignoreCase = true)) {
                    if (k.equals("User-Agent", ignoreCase = true)) hasUa = true
                    builder.header(k, v)
                }
            }
            if (!hasUa) {
                builder.header("User-Agent", FileHosterResolver.DESKTOP_UA)
            }
        }

        override suspend fun totalSize(): Long = withContext(Dispatchers.IO) {
            if (cachedTotalSize > 0L) return@withContext cachedTotalSize

            // 1. Coba HEAD terlebih dahulu
            val headBuilder = Request.Builder().url(url).head()
            applyHeaders(headBuilder)
            try {
                client.newCall(headBuilder.build()).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val len = resp.header("Content-Length")?.toLongOrNull()
                        if (len != null && len > 22L) {
                            cachedTotalSize = len
                            return@withContext len
                        }
                    }
                }
            } catch (_: Exception) {}

            // 2. Fallback: GET bytes=0-0 untuk membaca Content-Range
            val rangeBuilder = Request.Builder().url(url).get().header("Range", "bytes=0-0")
            applyHeaders(rangeBuilder)
            client.newCall(rangeBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    throw IllegalStateException(AppStrings.get(R.string.err_zip_http_size_failed, "HTTP %d while reading archive size", resp.code))
                }
                val cr = resp.header("Content-Range")
                val total = cr?.substringAfterLast('/')?.toLongOrNull()
                    ?: resp.header("Content-Length")?.toLongOrNull()
                    ?: throw IllegalStateException(AppStrings.get(R.string.err_zip_no_content_length, "Server did not return archive file size"))
                cachedTotalSize = total
                total
            }
        }

        override suspend fun readRange(start: Long, endInclusive: Long): ByteArray = withContext(Dispatchers.IO) {
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
                .header("Range", "bytes=$start-$endInclusive")
            applyHeaders(reqBuilder)
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code != 206 && !resp.isSuccessful) {
                    throw IllegalStateException("Server menolak HTTP Range (HTTP ${resp.code})")
                }
                if (resp.code != 206 && start > 0L) {
                    throw IllegalStateException(AppStrings.get(R.string.err_zip_no_range_support, "Server does not support HTTP Range requests"))
                }
                resp.body?.bytes() ?: ByteArray(0)
            }
        }
    }

    class LocalFileRangeSource(private val file: File) : RangeSource {
        override suspend fun totalSize(): Long = file.length()
        override suspend fun readRange(start: Long, endInclusive: Long): ByteArray = withContext(Dispatchers.IO) {
            val len = (endInclusive - start + 1).toInt().coerceAtLeast(0)
            val buf = ByteArray(len)
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                raf.readFully(buf)
            }
            buf
        }
    }

    class ByteArrayRangeSource(private val bytes: ByteArray) : RangeSource {
        override suspend fun totalSize(): Long = bytes.size.toLong()
        override suspend fun readRange(start: Long, endInclusive: Long): ByteArray {
            val s = start.toInt().coerceIn(0, bytes.size)
            val e = (endInclusive + 1).toInt().coerceIn(s, bytes.size)
            return bytes.copyOfRange(s, e)
        }
    }

    data class ZipArchiveScanResult(
        val mediaEntries: List<RemoteZipEntry>,
        val subtitleEntries: List<RemoteZipEntry>,
    )

    suspend fun listRemoteMediaEntries(
        url: String,
        headers: Map<String, String> = emptyMap(),
        client: OkHttpClient = NetworkClientProvider.defaultClient,
        knownTotalSize: Long = -1L,
    ): List<RemoteZipEntry> {
        return listMediaEntries(HttpRangeSource(client, url, headers, knownTotalSize))
    }

    suspend fun listRemoteMediaAndSubtitleEntries(
        url: String,
        headers: Map<String, String> = emptyMap(),
        client: OkHttpClient = NetworkClientProvider.defaultClient,
        knownTotalSize: Long = -1L,
    ): ZipArchiveScanResult {
        return listMediaAndSubtitleEntries(HttpRangeSource(client, url, headers, knownTotalSize))
    }

    suspend fun listMediaEntries(source: RangeSource): List<RemoteZipEntry> = withContext(Dispatchers.IO) {
        listMediaAndSubtitleEntries(source).mediaEntries
    }

    suspend fun listMediaAndSubtitleEntries(source: RangeSource): ZipArchiveScanResult = withContext(Dispatchers.IO) {
        val total = source.totalSize()
        if (total < 22L) {
            throw IllegalStateException(AppStrings.get(R.string.err_zip_too_small, "Invalid ZIP file (file size too small)"))
        }

        val tailStart = (total - MAX_TAIL_BYTES).coerceAtLeast(0L)
        val tailBytes = source.readRange(tailStart, total - 1L)
        val eocdOffsetInTail = findSignatureBackwards(tailBytes, EOCD_SIG)
        if (eocdOffsetInTail < 0) {
            throw IllegalStateException(AppStrings.get(R.string.err_zip_no_eocd, "ZIP signature (EOCD) not found"))
        }

        val buf = ByteBuffer.wrap(tailBytes).order(ByteOrder.LITTLE_ENDIAN)
        var cdSize = (buf.getInt(eocdOffsetInTail + 12).toLong() and 0xFFFFFFFFL)
        var cdOffset = (buf.getInt(eocdOffsetInTail + 16).toLong() and 0xFFFFFFFFL)

        if (cdOffset == 0xFFFFFFFFL || cdSize == 0xFFFFFFFFL) {
            val locOffset = eocdOffsetInTail - 20
            if (locOffset >= 0 && buf.getInt(locOffset) == ZIP64_EOCD_LOCATOR_SIG) {
                val zip64EocdOffset = buf.getLong(locOffset + 8)
                val zip64Bytes = source.readRange(zip64EocdOffset, zip64EocdOffset + 55L)
                val zBuf = ByteBuffer.wrap(zip64Bytes).order(ByteOrder.LITTLE_ENDIAN)
                if (zBuf.getInt(0) == ZIP64_EOCD_SIG) {
                    cdSize = zBuf.getLong(40)
                    cdOffset = zBuf.getLong(48)
                }
            }
        }

        if (cdSize <= 0L || cdOffset < 0L || cdOffset + cdSize > total) {
            throw IllegalStateException(AppStrings.get(R.string.err_zip_invalid_cd, "Invalid ZIP Central Directory"))
        }

        val cdBytes = if (cdOffset >= tailStart && (cdOffset + cdSize) <= total) {
            val relStart = (cdOffset - tailStart).toInt()
            val relEnd = relStart + cdSize.toInt()
            tailBytes.copyOfRange(relStart, relEnd)
        } else {
            source.readRange(cdOffset, cdOffset + cdSize - 1L)
        }

        val rawEntries = parseCentralDirectory(cdBytes)

        val subtitleEntries = rawEntries.filter { entry ->
            !entry.isDirectory &&
                (entry.compressionMethod == 0 || entry.compressionMethod == 8) &&
                com.suzu.downloader.sniffer.ArchiveSubtitleMatcher.isSubtitleFileName(entry.fileName)
        }

        val mediaCandidates = rawEntries.filter { entry ->
            !entry.isDirectory &&
                !entry.fileName.contains("__MACOSX/", ignoreCase = true) &&
                !entry.displayName.startsWith("._") &&
                (entry.compressionMethod == 0 || entry.compressionMethod == 8) &&
                (FileHosterResolver.inferIsVideo(entry.displayName) || isAudioFile(entry.displayName))
        }

        val resolvedEntries = mutableListOf<RemoteZipEntry>()
        for (raw in mediaCandidates) {
            val lfhStart = raw.localHeaderOffset
            val lfhBytes = if (lfhStart >= tailStart && lfhStart + 30L <= total) {
                val rel = (lfhStart - tailStart).toInt()
                tailBytes.copyOfRange(rel, rel + 30)
            } else {
                source.readRange(lfhStart, lfhStart + 29L)
            }
            if (lfhBytes.size >= 30) {
                val lfhBuf = ByteBuffer.wrap(lfhBytes).order(ByteOrder.LITTLE_ENDIAN)
                if (lfhBuf.getInt(0) == LOCAL_FILE_HEADER_SIG) {
                    val lfhNameLen = lfhBuf.getShort(26).toInt() and 0xFFFF
                    val lfhExtraLen = lfhBuf.getShort(28).toInt() and 0xFFFF
                    val exactDataOffset = lfhStart + 30L + lfhNameLen + lfhExtraLen
                    resolvedEntries.add(raw.copy(dataOffset = exactDataOffset))
                    continue
                }
            }
            resolvedEntries.add(raw)
        }

        ZipArchiveScanResult(
            mediaEntries = resolvedEntries.sortedWith(naturalFileComparator()),
            subtitleEntries = subtitleEntries,
        )
    }

    suspend fun listAllEntries(source: RangeSource): List<RemoteZipEntry> = withContext(Dispatchers.IO) {
        val total = source.totalSize()
        if (total < 22L) {
            throw IllegalStateException(AppStrings.get(R.string.err_zip_too_small, "Invalid ZIP file (file size too small)"))
        }

        val tailStart = (total - MAX_TAIL_BYTES).coerceAtLeast(0L)
        val tailBytes = source.readRange(tailStart, total - 1L)
        val eocdOffsetInTail = findSignatureBackwards(tailBytes, EOCD_SIG)
        if (eocdOffsetInTail < 0) {
            throw IllegalStateException(AppStrings.get(R.string.err_zip_no_eocd, "ZIP signature (EOCD) not found"))
        }

        val buf = ByteBuffer.wrap(tailBytes).order(ByteOrder.LITTLE_ENDIAN)
        var cdSize = (buf.getInt(eocdOffsetInTail + 12).toLong() and 0xFFFFFFFFL)
        var cdOffset = (buf.getInt(eocdOffsetInTail + 16).toLong() and 0xFFFFFFFFL)

        // Cek apakah menggunakan format ZIP64
        if (cdOffset == 0xFFFFFFFFL || cdSize == 0xFFFFFFFFL) {
            val locOffset = eocdOffsetInTail - 20
            if (locOffset >= 0 && buf.getInt(locOffset) == ZIP64_EOCD_LOCATOR_SIG) {
                val zip64EocdOffset = buf.getLong(locOffset + 8)
                val zip64Bytes = source.readRange(zip64EocdOffset, zip64EocdOffset + 55L)
                val zBuf = ByteBuffer.wrap(zip64Bytes).order(ByteOrder.LITTLE_ENDIAN)
                if (zBuf.getInt(0) == ZIP64_EOCD_SIG) {
                    cdSize = zBuf.getLong(40)
                    cdOffset = zBuf.getLong(48)
                }
            }
        }

        if (cdSize <= 0L || cdOffset < 0L || cdOffset + cdSize > total) {
            throw IllegalStateException(AppStrings.get(R.string.err_zip_invalid_cd, "Invalid ZIP Central Directory"))
        }

        val cdBytes = if (cdOffset >= tailStart && (cdOffset + cdSize) <= total) {
            val relStart = (cdOffset - tailStart).toInt()
            val relEnd = relStart + cdSize.toInt()
            tailBytes.copyOfRange(relStart, relEnd)
        } else {
            source.readRange(cdOffset, cdOffset + cdSize - 1L)
        }

        val rawEntries = parseCentralDirectory(cdBytes)

        // Filter kandidat media dulu sebelum probe Local File Header agar hemat request HTTP
        val mediaCandidates = rawEntries.filter { entry ->
            !entry.isDirectory &&
                !entry.fileName.contains("__MACOSX/", ignoreCase = true) &&
                !entry.displayName.startsWith("._") &&
                (FileHosterResolver.inferIsVideo(entry.displayName) || isAudioFile(entry.displayName))
        }

        val resolvedEntries = mutableListOf<RemoteZipEntry>()
        for (raw in mediaCandidates) {
            val lfhStart = raw.localHeaderOffset
            val lfhBytes = if (lfhStart >= tailStart && lfhStart + 30L <= total) {
                val rel = (lfhStart - tailStart).toInt()
                tailBytes.copyOfRange(rel, rel + 30)
            } else {
                source.readRange(lfhStart, (lfhStart + 29L).coerceAtMost(total - 1L))
            }
            if (lfhBytes.size >= 30) {
                val lfhBuf = ByteBuffer.wrap(lfhBytes).order(ByteOrder.LITTLE_ENDIAN)
                if (lfhBuf.getInt(0) == LOCAL_FILE_HEADER_SIG) {
                    val nameLen = lfhBuf.getShort(26).toInt() and 0xFFFF
                    val extraLen = lfhBuf.getShort(28).toInt() and 0xFFFF
                    val dataOffset = lfhStart + 30L + nameLen + extraLen
                    resolvedEntries.add(raw.copy(dataOffset = dataOffset))
                    continue
                }
            }
            resolvedEntries.add(raw)
        }
        resolvedEntries
    }

    private fun parseCentralDirectory(cdBytes: ByteArray): List<RemoteZipEntry> {
        val entries = mutableListOf<RemoteZipEntry>()
        val buf = ByteBuffer.wrap(cdBytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 0

        while (pos + 46 <= cdBytes.size) {
            if (buf.getInt(pos) != CD_HEADER_SIG) break
            val flags = buf.getShort(pos + 8).toInt() and 0xFFFF
            val method = buf.getShort(pos + 10).toInt() and 0xFFFF
            var compressedSize = buf.getInt(pos + 20).toLong() and 0xFFFFFFFFL
            var uncompressedSize = buf.getInt(pos + 24).toLong() and 0xFFFFFFFFL
            val fileNameLen = buf.getShort(pos + 28).toInt() and 0xFFFF
            val extraLen = buf.getShort(pos + 30).toInt() and 0xFFFF
            val commentLen = buf.getShort(pos + 32).toInt() and 0xFFFF
            var localHeaderOffset = buf.getInt(pos + 42).toLong() and 0xFFFFFFFFL

            val nameStart = pos + 46
            if (nameStart + fileNameLen > cdBytes.size) break
            val charset = if ((flags and 0x0800) != 0) StandardCharsets.UTF_8 else StandardCharsets.ISO_8859_1
            val fileName = String(cdBytes, nameStart, fileNameLen, charset)

            // Cek extra field ZIP64 (header ID 0x0001)
            val extraStart = nameStart + fileNameLen
            val extraEnd = (extraStart + extraLen).coerceAtMost(cdBytes.size)
            var ePos = extraStart
            while (ePos + 4 <= extraEnd) {
                val tag = buf.getShort(ePos).toInt() and 0xFFFF
                val size = buf.getShort(ePos + 2).toInt() and 0xFFFF
                if (tag == 0x0001 && ePos + 4 + size <= extraEnd) {
                    var zPos = ePos + 4
                    if (uncompressedSize == 0xFFFFFFFFL && zPos + 8 <= ePos + 4 + size) {
                        uncompressedSize = buf.getLong(zPos)
                        zPos += 8
                    }
                    if (compressedSize == 0xFFFFFFFFL && zPos + 8 <= ePos + 4 + size) {
                        compressedSize = buf.getLong(zPos)
                        zPos += 8
                    }
                    if (localHeaderOffset == 0xFFFFFFFFL && zPos + 8 <= ePos + 4 + size) {
                        localHeaderOffset = buf.getLong(zPos)
                    }
                    break
                }
                ePos += 4 + size
            }

            entries.add(
                RemoteZipEntry(
                    fileName = fileName,
                    compressionMethod = method,
                    compressedSize = compressedSize,
                    uncompressedSize = uncompressedSize,
                    localHeaderOffset = localHeaderOffset,
                    dataOffset = localHeaderOffset + 30L + fileNameLen,
                    isDirectory = fileName.endsWith("/"),
                )
            )
            pos = nameStart + fileNameLen + extraLen + commentLen
        }
        return entries
    }

    private fun findSignatureBackwards(bytes: ByteArray, sig: Int): Int {
        if (bytes.size < 22) return -1
        val b0 = (sig and 0xFF).toByte()
        val b1 = ((sig ushr 8) and 0xFF).toByte()
        val b2 = ((sig ushr 16) and 0xFF).toByte()
        val b3 = ((sig ushr 24) and 0xFF).toByte()
        for (i in bytes.size - 22 downTo 0) {
            if (bytes[i] == b0 && bytes[i + 1] == b1 && bytes[i + 2] == b2 && bytes[i + 3] == b3) {
                return i
            }
        }
        return -1
    }

    private fun isAudioFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus")
    }

    fun naturalFileComparator(): Comparator<RemoteZipEntry> {
        return naturalStringComparator { it.displayName }
    }

    fun <T> naturalStringComparator(selector: (T) -> String): Comparator<T> {
        val chunkRegex = Regex("""(\d+|\D+)""")
        return Comparator { a, b ->
            val chunksA = chunkRegex.findAll(selector(a).lowercase()).map { it.value }.toList()
            val chunksB = chunkRegex.findAll(selector(b).lowercase()).map { it.value }.toList()
            val count = minOf(chunksA.size, chunksB.size)
            for (i in 0 until count) {
                val ca = chunksA[i]
                val cb = chunksB[i]
                val na = ca.toLongOrNull()
                val nb = cb.toLongOrNull()
                val cmp = if (na != null && nb != null) na.compareTo(nb) else ca.compareTo(cb)
                if (cmp != 0) return@Comparator cmp
            }
            chunksA.size.compareTo(chunksB.size)
        }
    }
}
