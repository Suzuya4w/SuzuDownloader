package com.suzu.downloader.sniffer

import android.content.Context
import android.util.Log
import com.suzu.downloader.data.repository.VideoSubtitleRepository
import com.suzu.downloader.scraper.RemoteRarReader
import com.suzu.downloader.scraper.RemoteZipReader
import com.suzu.downloader.ui.viewer.MediaSlide
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.Inflater

/**
 * Mencocokkan dan mengekstrak file subtitle sidecar (.srt, .ass, .ssa, .vtt, .ttml)
 * yang berada di dalam arsip ZIP atau RAR bersama file videonya.
 */
object ArchiveSubtitleMatcher {

    private const val TAG = "ArchiveSubMatcher"
    const val MAX_SIDECAR_SUBTITLE_BYTES: Int = 2 * 1024 * 1024 // 2 MB

    private val SUB_EXTENSIONS = setOf("srt", "ass", "ssa", "vtt", "ttml", "dfxp")
    private val LANG_SUFFIX_REGEX = Regex(
        """[._\-\s](?:id|ind|indo|indonesia|indonesian|en|eng|english|ms|msa|may|malay|ja|jpn|jp|ko|kor|zh|chi|zho|chs|cht|ar|ara|es|spa|fr|fre|fra|de|ger|deu|hi|sdh|forced|cc)$""",
        RegexOption.IGNORE_CASE,
    )

    fun isSubtitleFileName(fileName: String): Boolean {
        val clean = fileName.replace('\\', '/').trim()
        if (clean.isBlank()) return false
        if (clean.contains("__MACOSX/", ignoreCase = true)) return false
        val base = clean.substringAfterLast('/')
        if (base.startsWith("._")) return false
        val ext = base.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in SUB_EXTENSIONS
    }

    /**
     * Memilih satu path subtitle terbaik untuk [videoEntryPath] dari daftar [subtitlePaths]
     * di dalam arsip yang sama. Mengembalikan null jika tidak ada kecocokan yang kuat.
     */
    fun matchBestSidecarSubtitle(
        videoEntryPath: String,
        subtitlePaths: List<String>,
    ): String? {
        if (subtitlePaths.isEmpty()) return null

        val normVideo = videoEntryPath.replace('\\', '/').trim()
        val videoDir = parentDir(normVideo)
        val videoBase = normVideo.substringAfterLast('/')
        val videoStem = stripExtension(videoBase).lowercase(Locale.US)
        val videoParsed = OnlineSubtitleSearchClient.parseMediaQueryFromFileName(videoBase)

        var bestPath: String? = null
        var bestScore = 0

        for (rawSub in subtitlePaths) {
            val normSub = rawSub.replace('\\', '/').trim()
            val subDir = parentDir(normSub)
            val subBase = normSub.substringAfterLast('/')
            val rawSubStem = stripExtension(subBase).lowercase(Locale.US)
            val strippedSubStem = stripLanguageSuffixes(rawSubStem)

            val sameDir = subDir.equals(videoDir, ignoreCase = true)
            val isChildSubsDir = !sameDir &&
                subDir.startsWith(if (videoDir.isEmpty()) "" else "$videoDir/", ignoreCase = true) &&
                subDir.substringAfterLast('/').lowercase(Locale.US) in setOf("sub", "subs", "subtitle", "subtitles")

            var score = 0
            when {
                rawSubStem == videoStem || strippedSubStem == videoStem -> {
                    score += when {
                        sameDir -> 100
                        isChildSubsDir -> 90
                        else -> 75
                    }
                }
                rawSubStem.startsWith(videoStem) && rawSubStem.length > videoStem.length &&
                    rawSubStem[videoStem.length] in charArrayOf('.', '_', '-', ' ', '[', '(') -> {
                    score += if (sameDir || isChildSubsDir) 90 else 70
                }
                videoStem.startsWith(strippedSubStem) && strippedSubStem.length >= 6 -> {
                    score += if (sameDir || isChildSubsDir) 72 else 55
                }
                else -> {
                    // Fallback berbasis nomor episode (Season + Episode)
                    val subParsed = OnlineSubtitleSearchClient.parseMediaQueryFromFileName(subBase)
                    if (videoParsed.episode != null &&
                        subParsed.episode == videoParsed.episode &&
                        (videoParsed.season ?: 1) == (subParsed.season ?: 1)
                    ) {
                        score += when {
                            sameDir -> 62
                            isChildSubsDir -> 58
                            else -> 50
                        }
                    }
                }
            }

            if (score < 50) continue

            // Prioritas bahasa (Indonesia > Inggris > Melayu > lainnya)
            score += languageBonus(rawSubStem)

            // Sedikit preferensi format standar .ass / .srt
            val ext = subBase.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext == "ass" || ext == "srt") score += 2

            if (score > bestScore) {
                bestScore = score
                bestPath = rawSub
            }
        }
        return bestPath
    }

    /**
     * Mengekstrak isi byte satu entri subtitle kecil dari arsip ZIP (mendukung Store & Deflate).
     */
    suspend fun extractZipEntryBytes(
        source: RemoteZipReader.RangeSource,
        entry: RemoteZipReader.RemoteZipEntry,
        maxBytes: Int = MAX_SIDECAR_SUBTITLE_BYTES,
    ): ByteArray? {
        if (entry.isDirectory) return null
        if (entry.compressionMethod != 0 && entry.compressionMethod != 8) return null
        if (entry.compressedSize <= 0L || entry.compressedSize > maxBytes.toLong()) return null
        if (entry.uncompressedSize > maxBytes.toLong()) return null

        return try {
            val lfh = source.readRange(entry.localHeaderOffset, entry.localHeaderOffset + 29L)
            if (lfh.size < 30) return null
            val lfhBuf = ByteBuffer.wrap(lfh).order(ByteOrder.LITTLE_ENDIAN)
            val nameLen = lfhBuf.getShort(26).toInt() and 0xFFFF
            val extraLen = lfhBuf.getShort(28).toInt() and 0xFFFF
            val actualDataOffset = entry.localHeaderOffset + 30L + nameLen + extraLen
            val packed = source.readRange(actualDataOffset, actualDataOffset + entry.compressedSize - 1L)
            if (entry.compressionMethod == 0) {
                packed
            } else {
                inflateRawDeflate(packed, maxBytes)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal ekstrak subtitle ZIP (${entry.displayName}): ${e.message}")
            null
        }
    }

    /**
     * Mengekstrak isi byte satu entri subtitle Store (-m0) dari arsip RAR.
     */
    suspend fun extractStoredRarEntryBytes(
        source: RemoteZipReader.RangeSource,
        entry: RemoteRarReader.RemoteRarEntry,
        maxBytes: Int = MAX_SIDECAR_SUBTITLE_BYTES,
    ): ByteArray? {
        if (!entry.isStreamable) return null
        if (entry.packedSize <= 0L || entry.packedSize > maxBytes.toLong()) return null
        return try {
            source.readRange(entry.dataOffset, entry.dataOffset + entry.packedSize - 1L)
        } catch (e: Exception) {
            Log.w(TAG, "Gagal ekstrak subtitle RAR (${entry.displayName}): ${e.message}")
            null
        }
    }

    /**
     * Menyimpan sidecar subtitle yang cocok ke [VideoSubtitleRepository] hanya jika video tersebut
     * belum memiliki subtitle eksternal yang dipasang secara manual oleh user.
     */
    fun persistSidecarIfAbsent(
        context: Context,
        slide: MediaSlide,
        isStreaming: Boolean,
        subtitleBytes: ByteArray,
        subtitleDisplayName: String,
    ): Boolean {
        val existing = VideoSubtitleRepository.getSavedSubtitle(context, slide, isStreaming)
        if (!existing?.localFilePath.isNullOrBlank()) {
            return false
        }
        val outcome = VideoSubtitleRepository.saveNormalizedExternalSubtitleBytes(
            context = context,
            slide = slide,
            isStreaming = isStreaming,
            rawBytes = subtitleBytes,
            displayName = subtitleDisplayName,
        )
        return outcome != null
    }

    internal fun inflateRawDeflate(packed: ByteArray, maxBytes: Int = MAX_SIDECAR_SUBTITLE_BYTES): ByteArray? {
        val inflater = Inflater(true)
        return try {
            inflater.setInput(packed)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    total += n
                    if (total > maxBytes) return null
                    out.write(buf, 0, n)
                }
            }
            out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun parentDir(normPath: String): String {
        val idx = normPath.lastIndexOf('/')
        return if (idx >= 0) normPath.substring(0, idx) else ""
    }

    private fun stripExtension(baseName: String): String {
        val dot = baseName.lastIndexOf('.')
        return if (dot > 0) baseName.substring(0, dot) else baseName
    }

    private fun stripLanguageSuffixes(stem: String): String {
        var cur = stem.trim()
        repeat(3) {
            val next = LANG_SUFFIX_REGEX.replace(cur, "").trim()
            if (next == cur || next.isBlank()) return cur
            cur = next
        }
        return cur
    }

    private fun languageBonus(lowerStem: String): Int {
        val tokens = lowerStem.split(Regex("""[^a-z0-9]+""")).filter { it.isNotBlank() }
        val lastTwo = tokens.takeLast(2).toSet()
        return when {
            lastTwo.any { it in setOf("id", "ind", "indo", "indonesia", "indonesian") } -> 15
            lastTwo.any { it in setOf("en", "eng", "english") } -> 8
            lastTwo.any { it in setOf("ms", "msa", "may", "malay", "melayu") } -> 6
            else -> 0
        }
    }
}
