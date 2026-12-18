package com.suzu.downloader.scraper

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pembaca struktur arsip RAR4 dan RAR5 jarak jauh (via HTTP Range dengan read-ahead buffer)
 * maupun lokal tanpa mengunduh keseluruhan arsip.
 *
 * Mendukung streaming langsung untuk entry yang disimpan dengan metode **Store** (`-m0`):
 * - RAR4: block type `0x74`, method `0x30`
 * - RAR5: block type `2`, compression method `0` (dengan pembacaan field `vint` dan flag kondisional `0x0001`/`0x0002`)
 */
object RemoteRarReader {

    private val RAR5_SIGNATURE = byteArrayOf(
        0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00,
    )
    private val RAR4_SIGNATURE = byteArrayOf(
        0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00,
    )

    private const val RAR4_MAIN_HEAD = 0x73
    private const val RAR4_FILE_HEAD = 0x74
    private const val RAR4_NEWSUB_HEAD = 0x7A
    private const val RAR4_ENDARC_HEAD = 0x7B

    private const val RAR4_FLAG_SPLIT_BEFORE = 0x0001
    private const val RAR4_FLAG_SPLIT_AFTER = 0x0002
    private const val RAR4_FLAG_PASSWORD = 0x0004
    private const val RAR4_FLAG_SOLID = 0x0010
    private const val RAR4_FLAG_DIR_MASK = 0x00E0
    private const val RAR4_FLAG_LARGE = 0x0100
    private const val RAR4_FLAG_UNICODE = 0x0200
    private const val RAR4_FLAG_ADD_SIZE = 0x8000
    private const val RAR4_MHD_PASSWORD = 0x0080
    private const val RAR4_METHOD_STORE = 0x30

    private const val RAR5_HEAD_FILE = 2L
    private const val RAR5_HEAD_CRYPT = 4L
    private const val RAR5_HEAD_ENDARC = 5L

    private const val RAR5_HFL_EXTRA = 0x0001L
    private const val RAR5_HFL_DATA = 0x0002L
    private const val RAR5_HFL_SPLIT_BEFORE = 0x0008L
    private const val RAR5_HFL_SPLIT_AFTER = 0x0010L

    private const val RAR5_FFL_DIRECTORY = 0x0001L
    private const val RAR5_FFL_TIME = 0x0002L
    private const val RAR5_FFL_CRC32 = 0x0004L
    private const val RAR5_FFL_UNP_UNKNOWN = 0x0008L

    private const val RAR5_EXTRA_CRYPT = 1L
    private const val MAX_RAR5_HEADER_BYTES = 2 * 1024 * 1024L
    const val DEFAULT_READ_AHEAD_BYTES = 64 * 1024

    enum class UnsupportedReason {
        INVALID_FORMAT,
        ENCRYPTED_HEADERS,
        ENCRYPTED_DATA,
        COMPRESSED_UNSUPPORTED,
        SPLIT_ARCHIVE,
        EMPTY_OR_NO_MEDIA,
    }

    class UnsupportedRarException(
        message: String,
        val reason: UnsupportedReason,
    ) : IllegalStateException(message)

    enum class RarVersion {
        RAR4,
        RAR5,
    }

    data class RemoteRarEntry(
        val fileName: String,
        val version: RarVersion,
        val compressionMethod: Int,
        val isStoredUncompressed: Boolean,
        val packedSize: Long,
        val unpackedSize: Long,
        val headerOffset: Long,
        val dataOffset: Long,
        val isDirectory: Boolean,
        val isEncrypted: Boolean = false,
        val isSplit: Boolean = false,
        val isSolid: Boolean = false,
    ) {
        val displayName: String
            get() = fileName.substringAfterLast('/').ifBlank { fileName }

        val isStreamable: Boolean
            get() = !isDirectory &&
                isStoredUncompressed &&
                !isSolid &&
                !isEncrypted &&
                !isSplit &&
                dataOffset > 0L &&
                packedSize > 0L

        val requiresNativeDecompression: Boolean
            get() = !isDirectory &&
                !isEncrypted &&
                !isSplit &&
                (!isStoredUncompressed || isSolid)
    }

    /**
     * Pembaca ber-buffer (read-ahead) di atas [RemoteZipReader.RangeSource] agar pemindaian
     * berantai header RAR tidak melakukan banyak HTTP Range request berukuran kecil.
     */
    internal class BufferedRangeReader(
        private val source: RemoteZipReader.RangeSource,
        private val totalSize: Long,
        private val readAheadBytes: Int = DEFAULT_READ_AHEAD_BYTES,
    ) {
        private var windowStart: Long = -1L
        private var windowData: ByteArray = ByteArray(0)

        suspend fun readAt(offset: Long, length: Int): ByteArray {
            if (length <= 0 || offset < 0L || offset >= totalSize) return ByteArray(0)
            val actualLen = minOf(length.toLong(), totalSize - offset).toInt()
            if (actualLen <= 0) return ByteArray(0)

            val windowEnd = windowStart + windowData.size
            if (windowStart >= 0L && offset >= windowStart && (offset + actualLen) <= windowEnd) {
                val relStart = (offset - windowStart).toInt()
                return windowData.copyOfRange(relStart, relStart + actualLen)
            }

            val fetchLen = maxOf(readAheadBytes.toLong(), actualLen.toLong())
                .coerceAtMost(totalSize - offset)
            val endInclusive = offset + fetchLen - 1L
            val fetched = source.readRange(offset, endInclusive)
            windowStart = offset
            windowData = fetched

            if (fetched.isEmpty()) return ByteArray(0)
            val available = minOf(actualLen, fetched.size)
            return if (available == fetched.size) fetched else fetched.copyOfRange(0, available)
        }
    }

    suspend fun listRemoteMediaEntries(
        url: String,
        headers: Map<String, String> = emptyMap(),
        client: OkHttpClient = NetworkClientProvider.defaultClient,
        readAheadBytes: Int = DEFAULT_READ_AHEAD_BYTES,
    ): List<RemoteRarEntry> {
        val effectiveHeaders = if (headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
            headers
        } else {
            headers + ("User-Agent" to FileHosterResolver.DESKTOP_UA)
        }
        return listStreamableMediaEntries(
            source = RemoteZipReader.HttpRangeSource(client, url, effectiveHeaders),
            readAheadBytes = readAheadBytes,
        )
    }

    /**
     * Mengembalikan seluruh entry media yang dapat diputar:
     * - Jalur cepat Pure Kotlin untuk mode Store (`-m0`, non-solid)
     * - Jalur fallback native `libarchive` ([RarArchiveBridge]) jika tersedia untuk `-m1`–`-m5` / solid.
     */
    data class RarArchiveScanResult(
        val mediaEntries: List<RemoteRarEntry>,
        val subtitleEntries: List<RemoteRarEntry>,
    )

    suspend fun listRemotePlayableMediaEntries(
        url: String,
        headers: Map<String, String> = emptyMap(),
        client: OkHttpClient = NetworkClientProvider.defaultClient,
        readAheadBytes: Int = DEFAULT_READ_AHEAD_BYTES,
        knownTotalSize: Long = -1L,
    ): List<RemoteRarEntry> {
        return listRemotePlayableMediaAndSubtitleEntries(
            url = url,
            headers = headers,
            client = client,
            readAheadBytes = readAheadBytes,
            knownTotalSize = knownTotalSize,
        ).mediaEntries
    }

    suspend fun listRemotePlayableMediaAndSubtitleEntries(
        url: String,
        headers: Map<String, String> = emptyMap(),
        client: OkHttpClient = NetworkClientProvider.defaultClient,
        readAheadBytes: Int = DEFAULT_READ_AHEAD_BYTES,
        knownTotalSize: Long = -1L,
    ): RarArchiveScanResult {
        val effectiveHeaders = if (headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
            headers
        } else {
            headers + ("User-Agent" to FileHosterResolver.DESKTOP_UA)
        }
        return listPlayableMediaAndSubtitleEntries(
            source = RemoteZipReader.HttpRangeSource(client, url, effectiveHeaders, knownTotalSize),
            readAheadBytes = readAheadBytes,
        )
    }

    suspend fun listPlayableMediaEntries(
        source: RemoteZipReader.RangeSource,
        readAheadBytes: Int = DEFAULT_READ_AHEAD_BYTES,
        nativeFallbackAvailable: Boolean = RarArchiveBridge.isAvailable(),
    ): List<RemoteRarEntry> {
        return listPlayableMediaAndSubtitleEntries(
            source = source,
            readAheadBytes = readAheadBytes,
            nativeFallbackAvailable = nativeFallbackAvailable,
        ).mediaEntries
    }

    suspend fun listPlayableMediaAndSubtitleEntries(
        source: RemoteZipReader.RangeSource,
        readAheadBytes: Int = DEFAULT_READ_AHEAD_BYTES,
        nativeFallbackAvailable: Boolean = RarArchiveBridge.isAvailable(),
    ): RarArchiveScanResult = withContext(Dispatchers.IO) {
        val allEntries = listAllEntries(source, readAheadBytes)
        val subtitleEntries = allEntries.filter { entry ->
            !entry.isDirectory &&
                entry.isStreamable &&
                com.suzu.downloader.sniffer.ArchiveSubtitleMatcher.isSubtitleFileName(entry.fileName)
        }
        val mediaEntries = allEntries.filter { entry ->
            !entry.isDirectory &&
                !entry.fileName.contains("__MACOSX/", ignoreCase = true) &&
                !entry.displayName.startsWith("._") &&
                (FileHosterResolver.inferIsVideo(entry.displayName) || isAudioFile(entry.displayName))
        }

        if (mediaEntries.isEmpty()) {
            return@withContext RarArchiveScanResult(emptyList(), subtitleEntries)
        }

        val playable = mediaEntries.filter { entry ->
            entry.isStreamable || (nativeFallbackAvailable && entry.requiresNativeDecompression)
        }
        if (playable.isNotEmpty()) {
            return@withContext RarArchiveScanResult(
                mediaEntries = playable.sortedWith(
                    RemoteZipReader.naturalStringComparator { it.displayName }
                ),
                subtitleEntries = subtitleEntries,
            )
        }

        when {
            mediaEntries.any { it.isEncrypted } -> {
                throw UnsupportedRarException(
                    AppStrings.get(R.string.err_rar_encrypted, "Encrypted/password-protected RAR archives cannot be streamed directly."),
                    UnsupportedReason.ENCRYPTED_DATA,
                )
            }
            mediaEntries.any { it.isSplit } -> {
                throw UnsupportedRarException(
                    AppStrings.get(R.string.err_rar_multipart, "Multi-part (split) RAR archives do not support direct streaming."),
                    UnsupportedReason.SPLIT_ARCHIVE,
                )
            }
            else -> {
                throw UnsupportedRarException(
                    AppStrings.get(R.string.err_rar_compressed_no_seek, "Compressed RAR archives (-m1..-m5) do not support instant-seek streaming. Please download the file first."),
                    UnsupportedReason.COMPRESSED_UNSUPPORTED,
                )
            }
        }
    }

    suspend fun listStreamableMediaEntries(
        source: RemoteZipReader.RangeSource,
        readAheadBytes: Int = DEFAULT_READ_AHEAD_BYTES,
    ): List<RemoteRarEntry> = withContext(Dispatchers.IO) {
        val allEntries = listAllEntries(source, readAheadBytes)
        val mediaEntries = allEntries.filter { entry ->
            !entry.isDirectory &&
                !entry.fileName.contains("__MACOSX/", ignoreCase = true) &&
                !entry.displayName.startsWith("._") &&
                (FileHosterResolver.inferIsVideo(entry.displayName) || isAudioFile(entry.displayName))
        }

        if (mediaEntries.isEmpty()) {
            return@withContext emptyList()
        }

        val streamable = mediaEntries.filter { it.isStreamable }
        if (streamable.isNotEmpty()) {
            return@withContext streamable.sortedWith(
                RemoteZipReader.naturalStringComparator { it.displayName }
            )
        }

        when {
            mediaEntries.any { it.isEncrypted } -> {
                throw UnsupportedRarException(
                    AppStrings.get(R.string.err_rar_encrypted, "Encrypted/password-protected RAR archives cannot be streamed directly."),
                    UnsupportedReason.ENCRYPTED_DATA,
                )
            }
            mediaEntries.any { it.isSplit } -> {
                throw UnsupportedRarException(
                    AppStrings.get(R.string.err_rar_multipart, "Multi-part (split) RAR archives do not support direct streaming."),
                    UnsupportedReason.SPLIT_ARCHIVE,
                )
            }
            else -> {
                throw UnsupportedRarException(
                    AppStrings.get(R.string.err_rar_compressed_no_seek, "Compressed RAR archives (-m1..-m5) do not support instant-seek streaming. Please download the file first."),
                    UnsupportedReason.COMPRESSED_UNSUPPORTED,
                )
            }
        }
    }

    suspend fun listAllEntries(
        source: RemoteZipReader.RangeSource,
        readAheadBytes: Int = DEFAULT_READ_AHEAD_BYTES,
    ): List<RemoteRarEntry> = withContext(Dispatchers.IO) {
        val total = source.totalSize()
        if (total < 16L) {
            throw UnsupportedRarException(
                AppStrings.get(R.string.err_rar_too_small, "Invalid RAR file (file size too small)."),
                UnsupportedReason.INVALID_FORMAT,
            )
        }

        val reader = BufferedRangeReader(source, total, readAheadBytes)
        val sig = reader.readAt(0L, 8)
        when {
            sig.size >= 8 && sig.copyOfRange(0, 8).contentEquals(RAR5_SIGNATURE) -> {
                parseRar5(reader, total)
            }
            sig.size >= 7 && sig.copyOfRange(0, 7).contentEquals(RAR4_SIGNATURE) -> {
                parseRar4(reader, total)
            }
            else -> {
                throw UnsupportedRarException(
                    AppStrings.get(R.string.err_rar_no_signature, "RAR4/RAR5 archive signature not found."),
                    UnsupportedReason.INVALID_FORMAT,
                )
            }
        }
    }

    private suspend fun parseRar4(
        reader: BufferedRangeReader,
        totalSize: Long,
    ): List<RemoteRarEntry> {
        val entries = mutableListOf<RemoteRarEntry>()
        var offset = RAR4_SIGNATURE.size.toLong()

        while (offset + 7L <= totalSize) {
            val base = reader.readAt(offset, 7)
            if (base.size < 7) break

            val baseBuf = ByteBuffer.wrap(base).order(ByteOrder.LITTLE_ENDIAN)
            val headType = base[2].toInt() and 0xFF
            val headFlags = baseBuf.getShort(3).toInt() and 0xFFFF
            val headSize = baseBuf.getShort(5).toInt() and 0xFFFF

            if (headSize < 7 || offset + headSize > totalSize) break
            if (headType == RAR4_ENDARC_HEAD) break

            if (headType == RAR4_MAIN_HEAD) {
                if ((headFlags and RAR4_MHD_PASSWORD) != 0) {
                    throw UnsupportedRarException(
                        AppStrings.get(R.string.err_rar4_header_encrypted, "RAR4 archive header is encrypted (-hp); file list cannot be read."),
                        UnsupportedReason.ENCRYPTED_HEADERS,
                    )
                }
                val addSize = if ((headFlags and RAR4_FLAG_ADD_SIZE) != 0 && headSize >= 11) {
                    val addBytes = reader.readAt(offset + 7L, 4)
                    if (addBytes.size < 4) break
                    readUInt32LE(addBytes, 0)
                } else {
                    0L
                }
                offset += headSize.toLong() + addSize
                continue
            }

            if (headType == RAR4_FILE_HEAD) {
                val hdr = reader.readAt(offset, headSize)
                if (hdr.size < 32) break
                val hBuf = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)

                val packLow = hBuf.getInt(7).toLong() and 0xFFFFFFFFL
                val unpLow = hBuf.getInt(11).toLong() and 0xFFFFFFFFL
                val method = hdr[25].toInt() and 0xFF
                val nameSize = hBuf.getShort(26).toInt() and 0xFFFF
                val isLarge = (headFlags and RAR4_FLAG_LARGE) != 0

                var packSize = packLow
                var unpSize = unpLow
                var nameOffset = 32
                if (isLarge) {
                    if (hdr.size < 40) break
                    val highPack = hBuf.getInt(32).toLong() and 0xFFFFFFFFL
                    val highUnp = hBuf.getInt(36).toLong() and 0xFFFFFFFFL
                    packSize = packLow or (highPack shl 32)
                    unpSize = unpLow or (highUnp shl 32)
                    nameOffset = 40
                }

                val availableNameBytes = (hdr.size - nameOffset).coerceAtLeast(0)
                val actualNameLen = minOf(nameSize, availableNameBytes)
                val rawNameBytes = if (actualNameLen > 0) {
                    hdr.copyOfRange(nameOffset, nameOffset + actualNameLen)
                } else {
                    ByteArray(0)
                }

                val fileName = decodeRar4FileName(
                    bytes = rawNameBytes,
                    isUnicode = (headFlags and RAR4_FLAG_UNICODE) != 0,
                ).replace('\\', '/')

                val isDirectory = (headFlags and RAR4_FLAG_DIR_MASK) == RAR4_FLAG_DIR_MASK
                val isEncrypted = (headFlags and RAR4_FLAG_PASSWORD) != 0
                val isSplit = (headFlags and (RAR4_FLAG_SPLIT_BEFORE or RAR4_FLAG_SPLIT_AFTER)) != 0
                val isSolid = (headFlags and RAR4_FLAG_SOLID) != 0
                val isStored = method == RAR4_METHOD_STORE
                val dataOffset = offset + headSize.toLong()

                if (!isDirectory && fileName.isNotBlank()) {
                    entries.add(
                        RemoteRarEntry(
                            fileName = fileName,
                            version = RarVersion.RAR4,
                            compressionMethod = method,
                            isStoredUncompressed = isStored,
                            packedSize = packSize,
                            unpackedSize = unpSize,
                            headerOffset = offset,
                            dataOffset = dataOffset,
                            isDirectory = false,
                            isEncrypted = isEncrypted,
                            isSplit = isSplit,
                            isSolid = isSolid,
                        )
                    )
                }

                offset = dataOffset + packSize
                continue
            }

            // Blok lain (subblock, recovery, dll.)
            val hasAddSize = (headFlags and RAR4_FLAG_ADD_SIZE) != 0 || headType == RAR4_NEWSUB_HEAD
            val addSize = if (hasAddSize && headSize >= 11) {
                val addBytes = reader.readAt(offset + 7L, 4)
                if (addBytes.size < 4) break
                readUInt32LE(addBytes, 0)
            } else {
                0L
            }
            offset += headSize.toLong() + addSize
        }

        return entries
    }

    private suspend fun parseRar5(
        reader: BufferedRangeReader,
        totalSize: Long,
    ): List<RemoteRarEntry> {
        val entries = mutableListOf<RemoteRarEntry>()
        var offset = RAR5_SIGNATURE.size.toLong()

        while (offset + 6L <= totalSize) {
            // 4 byte HeadCRC32 + maksimal 10 byte vint HeaderSize
            val prefix = reader.readAt(offset, 14)
            if (prefix.size < 5) break

            val headerSizeVint = readVint(prefix, 4) ?: break
            val headerSize = headerSizeVint.value
            val headerStartOffset = offset + 4L + headerSizeVint.bytesRead.toLong()

            if (headerSize <= 0L || headerSize > MAX_RAR5_HEADER_BYTES || headerStartOffset + headerSize > totalSize) {
                break
            }

            val headerBytes = reader.readAt(headerStartOffset, headerSize.toInt())
            if (headerBytes.size < headerSize.toInt()) break

            var pos = 0
            val typeVint = readVint(headerBytes, pos) ?: break
            pos += typeVint.bytesRead
            val headerType = typeVint.value

            val flagsVint = readVint(headerBytes, pos) ?: break
            pos += flagsVint.bytesRead
            val headerFlags = flagsVint.value

            var extraSize = 0L
            if ((headerFlags and RAR5_HFL_EXTRA) != 0L) {
                val extraVint = readVint(headerBytes, pos) ?: break
                pos += extraVint.bytesRead
                extraSize = extraVint.value
            }

            var dataSize = 0L
            if ((headerFlags and RAR5_HFL_DATA) != 0L) {
                val dataVint = readVint(headerBytes, pos) ?: break
                pos += dataVint.bytesRead
                dataSize = dataVint.value
            }

            val dataOffset = headerStartOffset + headerSize
            val nextBlockOffset = dataOffset + dataSize

            if (headerType == RAR5_HEAD_CRYPT) {
                throw UnsupportedRarException(
                    AppStrings.get(R.string.err_rar5_header_encrypted, "RAR5 archive header is encrypted (-hp); file list cannot be read."),
                    UnsupportedReason.ENCRYPTED_HEADERS,
                )
            }

            if (headerType == RAR5_HEAD_ENDARC) {
                break
            }

            if (headerType == RAR5_HEAD_FILE) {
                val extraStart = (headerBytes.size - extraSize.toInt()).coerceIn(pos, headerBytes.size)
                val fileFlagsVint = readVint(headerBytes, pos, extraStart)
                val unpSizeVint = fileFlagsVint?.let {
                    pos += it.bytesRead
                    readVint(headerBytes, pos, extraStart)
                }
                val attrVint = unpSizeVint?.let {
                    pos += it.bytesRead
                    readVint(headerBytes, pos, extraStart)
                }

                if (fileFlagsVint != null && unpSizeVint != null && attrVint != null) {
                    pos += attrVint.bytesRead
                    val fileFlags = fileFlagsVint.value
                    val unpSize = if ((fileFlags and RAR5_FFL_UNP_UNKNOWN) != 0L) 0L else unpSizeVint.value

                    if ((fileFlags and RAR5_FFL_TIME) != 0L) {
                        pos += 4
                    }
                    if ((fileFlags and RAR5_FFL_CRC32) != 0L) {
                        pos += 4
                    }

                    val compVint = readVint(headerBytes, pos, extraStart)
                    val hostVint = compVint?.let {
                        pos += it.bytesRead
                        readVint(headerBytes, pos, extraStart)
                    }
                    val nameLenVint = hostVint?.let {
                        pos += it.bytesRead
                        readVint(headerBytes, pos, extraStart)
                    }

                    if (compVint != null && hostVint != null && nameLenVint != null) {
                        pos += nameLenVint.bytesRead
                        val nameLen = nameLenVint.value.toInt().coerceAtLeast(0)
                        val safeNameLen = minOf(nameLen, (extraStart - pos).coerceAtLeast(0))
                        val fileName = String(headerBytes, pos, safeNameLen, StandardCharsets.UTF_8)
                            .replace('\\', '/')

                        val compInfo = compVint.value
                        val method = ((compInfo ushr 7) and 0x07L).toInt()
                        val isSolid = (compInfo and 0x40L) != 0L
                        val isDirectory = (fileFlags and RAR5_FFL_DIRECTORY) != 0L
                        val isSplit = (headerFlags and (RAR5_HFL_SPLIT_BEFORE or RAR5_HFL_SPLIT_AFTER)) != 0L
                        val isEncrypted = hasRar5EncryptionExtraRecord(headerBytes, extraStart, headerBytes.size)
                        val isStored = method == 0

                        if (!isDirectory && fileName.isNotBlank()) {
                            entries.add(
                                RemoteRarEntry(
                                    fileName = fileName,
                                    version = RarVersion.RAR5,
                                    compressionMethod = method,
                                    isStoredUncompressed = isStored,
                                    packedSize = dataSize,
                                    unpackedSize = unpSize,
                                    headerOffset = offset,
                                    dataOffset = dataOffset,
                                    isDirectory = false,
                                    isEncrypted = isEncrypted,
                                    isSplit = isSplit,
                                    isSolid = isSolid,
                                )
                            )
                        }
                    }
                }
            }

            if (nextBlockOffset <= offset || nextBlockOffset > totalSize) break
            offset = nextBlockOffset
        }

        return entries
    }

    private fun hasRar5EncryptionExtraRecord(
        headerBytes: ByteArray,
        extraStart: Int,
        extraEnd: Int,
    ): Boolean {
        var pos = extraStart
        while (pos < extraEnd) {
            val recSizeVint = readVint(headerBytes, pos, extraEnd) ?: break
            pos += recSizeVint.bytesRead
            val recSize = recSizeVint.value.toInt()
            if (recSize <= 0 || pos + recSize > extraEnd) break
            val recEnd = pos + recSize
            val recTypeVint = readVint(headerBytes, pos, recEnd) ?: break
            if (recTypeVint.value == RAR5_EXTRA_CRYPT) {
                return true
            }
            pos = recEnd
        }
        return false
    }

    private data class VintResult(
        val value: Long,
        val bytesRead: Int,
    )

    private fun readVint(
        bytes: ByteArray,
        startPos: Int,
        limit: Int = bytes.size,
    ): VintResult? {
        var result = 0L
        var shift = 0
        var idx = startPos
        while (idx < limit && shift <= 63) {
            val b = bytes[idx].toInt() and 0xFF
            result = result or ((b.toLong() and 0x7FL) shl shift)
            idx++
            if ((b and 0x80) == 0) {
                return VintResult(value = result, bytesRead = idx - startPos)
            }
            shift += 7
        }
        return null
    }

    private fun readUInt32LE(bytes: ByteArray, offset: Int): Long {
        return (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
    }

    private fun decodeRar4FileName(bytes: ByteArray, isUnicode: Boolean): String {
        if (bytes.isEmpty()) return ""
        if (!isUnicode) {
            return String(bytes, StandardCharsets.UTF_8)
        }
        val nullIndex = bytes.indexOf(0.toByte())
        if (nullIndex < 0) {
            return String(bytes, StandardCharsets.UTF_8)
        }
        if (nullIndex + 1 >= bytes.size) {
            return String(bytes, 0, nullIndex, StandardCharsets.UTF_8)
        }

        // Dekoder Unicode ringkas RAR4 (ASCII name + \0 + encoded UTF-16)
        val ascii = bytes.copyOfRange(0, nullIndex)
        val enc = bytes.copyOfRange(nullIndex + 1, bytes.size)
        return try {
            val out = ByteArrayOutputStream()
            var encPos = 0
            var decPos = 0
            val highByte = (enc[encPos++].toInt() and 0xFF)
            var flags = 0
            var flagBits = 0
            while (encPos < enc.size) {
                if (flagBits == 0) {
                    flags = enc[encPos++].toInt() and 0xFF
                    flagBits = 8
                }
                val mode = (flags ushr 6) and 0x03
                flags = (flags shl 2) and 0xFF
                flagBits -= 2
                when (mode) {
                    0 -> {
                        if (encPos >= enc.size) break
                        val lo = enc[encPos++].toInt() and 0xFF
                        out.write(lo)
                        out.write(0)
                        decPos++
                    }
                    1 -> {
                        if (encPos >= enc.size) break
                        val lo = enc[encPos++].toInt() and 0xFF
                        out.write(lo)
                        out.write(highByte)
                        decPos++
                    }
                    2 -> {
                        if (encPos + 1 >= enc.size) break
                        val lo = enc[encPos++].toInt() and 0xFF
                        val hi = enc[encPos++].toInt() and 0xFF
                        out.write(lo)
                        out.write(hi)
                        decPos++
                    }
                    3 -> {
                        if (encPos >= enc.size) break
                        var length = enc[encPos++].toInt() and 0xFF
                        if ((length and 0x80) != 0) {
                            if (encPos >= enc.size) break
                            val correction = enc[encPos++].toInt() and 0xFF
                            length = (length and 0x7F) + 2
                            for (k in 0 until length) {
                                val srcChar = if (decPos < ascii.size) (ascii[decPos].toInt() and 0xFF) else 0
                                val ch = (srcChar + correction) and 0xFF
                                out.write(ch)
                                out.write(highByte)
                                decPos++
                            }
                        } else {
                            length += 2
                            for (k in 0 until length) {
                                val srcChar = if (decPos < ascii.size) (ascii[decPos].toInt() and 0xFF) else 0
                                out.write(srcChar)
                                out.write(0)
                                decPos++
                            }
                        }
                    }
                }
            }
            val decoded = String(out.toByteArray(), StandardCharsets.UTF_16LE)
            decoded.ifBlank { String(ascii, StandardCharsets.UTF_8) }
        } catch (_: Exception) {
            String(ascii, StandardCharsets.UTF_8)
        }
    }

    private fun isAudioFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus")
    }
}
