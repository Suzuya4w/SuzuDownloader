package com.suzu.downloader.downloader

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong
import java.util.regex.Pattern
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Mesin pengunduh dan remuxer native untuk streaming playlist HLS (.m3u8).
 *
 * Menerapkan spesifikasi HLS (RFC 8216) & best practices Android SDK:
 * 1. Mendukung deteksi trek audio terpisah (#EXT-X-MEDIA:TYPE=AUDIO) & muxing otomatis via AudioExtractor.
 * 2. Mendukung fMP4 (#EXT-X-MAP / init.mp4) untuk segmen .m4s.
 * 3. Menjaga kontinuitas timestamp (PTS monotonic) saat remuxing ke MP4 via MediaMuxer.
 * 4. Mendukung dekripsi AES-128 (#EXT-X-KEY) dengan IV default 128-bit big-endian sequence number.
 * 5. Mendukung resolusi URL relatif & pemotongan rentang biner (#EXT-X-BYTERANGE).
 * 6. Unduhan paralel terbatas via Semaphore(5) dan pembersihan folder staging otomatis di blok finally.
 */
class HlsDownloadEngine(
    private val client: OkHttpClient = NetworkClientProvider.downloadClient,
    private val cacheDir: File? = null,
) {

    data class HlsSegment(
        val sequenceNumber: Long,
        val url: String,
        val durationSec: Double,
        val byteRangeLength: Long? = null,
        val byteRangeOffset: Long? = null,
        val keyUrl: String? = null,
        val keyIv: ByteArray? = null,
    )

    data class HlsMediaPlaylist(
        val segments: List<HlsSegment>,
        val initSegmentUrl: String? = null,
        val initByteRangeLength: Long? = null,
        val initByteRangeOffset: Long? = null,
        val targetDurationSec: Double = 6.0,
        val isFmp4: Boolean = false,
    )

    data class HlsVariantStream(
        val url: String,
        val bandwidth: Long,
        val resolution: String? = null,
        val audioGroupId: String? = null,
    )

    data class HlsMasterPlaylist(
        val variants: List<HlsVariantStream>,
        val audioPlaylists: Map<String, String>, // Group-ID -> Audio Playlist URL
    )

    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        private val URI_REGEX = Pattern.compile("URI=\"([^\"]+)\"")
        private val GROUP_ID_REGEX = Pattern.compile("GROUP-ID=\"([^\"]+)\"")
        private val BANDWIDTH_REGEX = Pattern.compile("BANDWIDTH=(\\d+)")
        private val RESOLUTION_REGEX = Pattern.compile("RESOLUTION=(\\d+x\\d+)")
        private val AUDIO_ATTR_REGEX = Pattern.compile("AUDIO=\"([^\"]+)\"")
        private val BYTERANGE_REGEX = Pattern.compile("#EXT-X-BYTERANGE:(\\d+)(?:@(\\d+))?")
        private val KEY_METHOD_REGEX = Pattern.compile("METHOD=([A-Z0-9-]+)")
        private val IV_REGEX = Pattern.compile("IV=0[xX]([0-9a-fA-F]+)")

        /**
         * Menghitung nilai IV default 128-bit big-endian dari nomor urut segmen sesuai spesifikasi RFC 8216.
         */
        fun computeDefaultIv(sequenceNumber: Long): ByteArray {
            val buffer = ByteBuffer.allocate(16)
            buffer.putLong(0L) // 64 bit pertama = 0
            buffer.putLong(sequenceNumber) // 64 bit terakhir = sequence number (big-endian)
            return buffer.array()
        }

        /**
         * Mem-parsing string heksadesimal IV menjadi ByteArray 16-byte.
         */
        fun parseHexIv(hexString: String): ByteArray {
            val clean = hexString.removePrefix("0x").removePrefix("0X")
            val bytes = ByteArray(16)
            val len = minOf(16, clean.length / 2)
            for (i in 0 until len) {
                val index = i * 2
                bytes[i] = clean.substring(index, index + 2).toInt(16).toByte()
            }
            return bytes
        }

        /**
         * Menyelesaikan URL relatif terhadap URL dasar playlist.
         */
        fun resolveUrl(baseUrl: String, pathOrUrl: String): String {
            val trimmed = pathOrUrl.trim()
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                return trimmed
            }
            return try {
                URI(baseUrl).resolve(trimmed).toString()
            } catch (_: Exception) {
                val base = baseUrl.substringBeforeLast('/')
                "$base/$trimmed"
            }
        }

        /**
         * Mendekripsi potongan data segmen terenkripsi AES-128.
         */
        fun decryptAes128(encryptedData: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
            val cipher = try {
                Cipher.getInstance("AES/CBC/PKCS7Padding")
            } catch (_: Exception) {
                Cipher.getInstance("AES/CBC/PKCS5Padding")
            }
            val keySpec = SecretKeySpec(key, "AES")
            val ivSpec = IvParameterSpec(iv)
            cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
            return cipher.doFinal(encryptedData)
        }

        fun cleanupStaging(destinationFile: File, cacheDir: File? = null) {
            SegmentCheckpointHelper.cleanupStagingDir(destinationFile, cacheDir, "hls")
        }
    }

    /**
     * Mengunduh playlist HLS (.m3u8), mendekripsi segmen jika terenkripsi,
     * dan menggabungkannya menjadi file .mp4 yang valid di galeri.
     */
    suspend fun download(
        url: String,
        destinationFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit = { _, _, _ -> },
        onRefreshUrl: (suspend (expiredUrl: String) -> String?)? = null,
        headers: Map<String, String>? = null,
    ): Result<File> = withContext(Dispatchers.IO) {
        val stagingDir = SegmentCheckpointHelper.resolveStagingDir(destinationFile, cacheDir, "hls").apply { mkdirs() }

        var currentPlaylistUrl = url
        var refreshAttempts = 0
        val maxRefreshAttempts = 3
        var shouldPreserveStaging = false

        try {
            while (true) {
                try {
                    // 1. Unduh teks playlist awal
                    val playlistText = fetchText(currentPlaylistUrl, headers)
                    val isMaster = playlistText.contains("#EXT-X-STREAM-INF")

                    val (mediaPlaylistUrl, separateAudioUrl) = if (isMaster) {
                        val master = parseMasterPlaylist(playlistText, currentPlaylistUrl)
                        val bestVariant = selectBestVariant(master)
                            ?: throw IOException(AppStrings.get(R.string.err_hls_no_variant, "No video stream variant found in HLS Master Playlist."))
                        val audioUrl = if (!bestVariant.audioGroupId.isNullOrBlank()) {
                            master.audioPlaylists[bestVariant.audioGroupId]
                        } else null
                        bestVariant.url to audioUrl
                    } else {
                        currentPlaylistUrl to null
                    }

                    // 2. Unduh dan parse Media Playlist Video
                    val videoMediaPlaylistText = if (mediaPlaylistUrl == currentPlaylistUrl) playlistText else fetchText(mediaPlaylistUrl, headers)
                    val videoMediaPlaylist = parseMediaPlaylist(videoMediaPlaylistText, mediaPlaylistUrl)

                    if (videoMediaPlaylist.segments.isEmpty()) {
                        throw IOException(AppStrings.get(R.string.err_hls_no_segments, "HLS media playlist contains no video segments."))
                    }

                    // 3. Unduh segmen video ke folder staging
                    val videoDir = File(stagingDir, "video")
                    val rawVideoCombined = downloadAndCombineSegments(
                        playlist = videoMediaPlaylist,
                        targetDir = videoDir,
                        trackKey = "video_${videoMediaPlaylist.segments.size}",
                        progressPrefix = 0L,
                        totalProgressTarget = if (separateAudioUrl != null) 80 else 100,
                        onProgress = onProgress,
                        headers = headers,
                    )

                    // 4. Jika ada track audio terpisah (#EXT-X-MEDIA:TYPE=AUDIO)
                    if (!separateAudioUrl.isNullOrBlank()) {
                        val audioDir = File(stagingDir, "audio")
                        val audioMediaPlaylistText = fetchText(separateAudioUrl, headers)
                        val audioMediaPlaylist = parseMediaPlaylist(audioMediaPlaylistText, separateAudioUrl)

                        if (audioMediaPlaylist.segments.isNotEmpty()) {
                            val rawAudioCombined = downloadAndCombineSegments(
                                playlist = audioMediaPlaylist,
                                targetDir = audioDir,
                                trackKey = "audio_${audioMediaPlaylist.segments.size}",
                                progressPrefix = 80L,
                                totalProgressTarget = 100,
                                onProgress = onProgress,
                                headers = headers,
                            )

                            // Gabungkan stream video dan audio terpisah menggunakan AudioExtractor
                            val muxResult = AudioExtractor.muxVideoAndAudio(
                                sourceVideo = rawVideoCombined,
                                sourceAudio = rawAudioCombined,
                                outputFile = destinationFile,
                            )

                            if (muxResult.isSuccess && destinationFile.exists() && destinationFile.length() > 0) {
                                return@withContext Result.success(destinationFile)
                            } else {
                                throw IOException(
                                    AppStrings.get(R.string.err_hls_mux_failed, "Failed to merge HLS video and audio tracks."),
                                    muxResult.exceptionOrNull(),
                                )
                            }
                        }
                    }

                    // 5. Jika video berupa TS, remux ke MP4 standar untuk MediaStore
                    if (!videoMediaPlaylist.isFmp4) {
                        val remuxResult = remuxTsToMp4(rawVideoCombined, destinationFile)
                        if (remuxResult.isSuccess) {
                            return@withContext Result.success(destinationFile)
                        }
                    }

                    // Fallback: Jika fMP4 sudah utuh atau remuxing tidak diperlukan
                    if (rawVideoCombined.exists() && rawVideoCombined.length() > 0) {
                        rawVideoCombined.copyTo(destinationFile, overwrite = true)
                        return@withContext Result.success(destinationFile)
                    } else {
                        return@withContext Result.failure(IOException(AppStrings.get(R.string.err_hls_assemble_failed, "Failed to assemble media file from HLS stream.")))
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    shouldPreserveStaging = true
                    throw e
                } catch (e: ExpiredUrlException) {
                    if (onRefreshUrl != null && refreshAttempts < maxRefreshAttempts) {
                        refreshAttempts++
                        val newUrl = onRefreshUrl(e.expiredUrl ?: currentPlaylistUrl)
                        if (!newUrl.isNullOrBlank() && newUrl != currentPlaylistUrl) {
                            currentPlaylistUrl = newUrl
                            continue
                        }
                    }
                    destinationFile.delete()
                    return@withContext Result.failure(e)
                } catch (e: IOException) {
                    shouldPreserveStaging = true
                    return@withContext Result.failure(e)
                } catch (e: Exception) {
                    destinationFile.delete()
                    return@withContext Result.failure(e)
                }
            }
        } finally {
            if (!shouldPreserveStaging) {
                stagingDir.deleteRecursively()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }

    /**
     * Mem-parsing Master Playlist HLS (#EXTM3U) untuk mengekstrak varian stream & trek audio.
     */
    fun parseMasterPlaylist(content: String, masterUrl: String): HlsMasterPlaylist {
        val variants = mutableListOf<HlsVariantStream>()
        val audioPlaylists = mutableMapOf<String, String>()

        val lines = content.lines()
        var pendingBandwidth: Long? = null
        var pendingResolution: String? = null
        var pendingAudioGroup: String? = null

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#EXT-X-MEDIA:TYPE=AUDIO", ignoreCase = true)) {
                val groupMatcher = GROUP_ID_REGEX.matcher(trimmed)
                val uriMatcher = URI_REGEX.matcher(trimmed)
                if (groupMatcher.find() && uriMatcher.find()) {
                    val groupId = groupMatcher.group(1)
                    val rawUri = uriMatcher.group(1)
                    if (!groupId.isNullOrBlank() && !rawUri.isNullOrBlank()) {
                        audioPlaylists[groupId] = resolveUrl(masterUrl, rawUri)
                    }
                }
            } else if (trimmed.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                val bwMatcher = BANDWIDTH_REGEX.matcher(trimmed)
                val resMatcher = RESOLUTION_REGEX.matcher(trimmed)
                val audioMatcher = AUDIO_ATTR_REGEX.matcher(trimmed)

                pendingBandwidth = if (bwMatcher.find()) bwMatcher.group(1)?.toLongOrNull() else 0L
                pendingResolution = if (resMatcher.find()) resMatcher.group(1) else null
                pendingAudioGroup = if (audioMatcher.find()) audioMatcher.group(1) else null
            } else if (!trimmed.startsWith("#") && trimmed.isNotBlank() && pendingBandwidth != null) {
                val resolvedStreamUrl = resolveUrl(masterUrl, trimmed)
                variants.add(
                    HlsVariantStream(
                        url = resolvedStreamUrl,
                        bandwidth = pendingBandwidth,
                        resolution = pendingResolution,
                        audioGroupId = pendingAudioGroup,
                    )
                )
                pendingBandwidth = null
                pendingResolution = null
                pendingAudioGroup = null
            }
        }

        return HlsMasterPlaylist(variants, audioPlaylists)
    }

    /**
     * Memilih varian stream video dengan bandwidth tertinggi.
     */
    fun selectBestVariant(master: HlsMasterPlaylist): HlsVariantStream? {
        if (master.variants.isEmpty()) return null
        return master.variants.maxByOrNull { it.bandwidth } ?: master.variants.first()
    }

    /**
     * Mem-parsing Media Playlist HLS (#EXTINF) untuk mengekstrak segmen, inisialisasi fMP4, dan kunci AES-128.
     */
    fun parseMediaPlaylist(content: String, playlistUrl: String): HlsMediaPlaylist {
        val segments = mutableListOf<HlsSegment>()
        var mediaSequence = 0L
        var targetDuration = 6.0
        var initSegmentUrl: String? = null
        var initByteRangeLength: Long? = null
        var initByteRangeOffset: Long? = null
        var isFmp4 = false

        var currentKeyUrl: String? = null
        var currentKeyIv: ByteArray? = null

        var nextDuration = 0.0
        var nextByteRangeLength: Long? = null
        var nextByteRangeOffset: Long? = null
        var currentByteRangeOffset = 0L

        val lines = content.lines()
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isBlank()) continue

            when {
                trimmed.startsWith("#EXT-X-TARGETDURATION:", ignoreCase = true) -> {
                    targetDuration = trimmed.substringAfter(':').trim().toDoubleOrNull() ?: 6.0
                }
                trimmed.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                    mediaSequence = trimmed.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                trimmed.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
                    isFmp4 = true
                    val uriMatcher = URI_REGEX.matcher(trimmed)
                    if (uriMatcher.find()) {
                        val rawMapUri = uriMatcher.group(1)
                        if (!rawMapUri.isNullOrBlank()) {
                            initSegmentUrl = resolveUrl(playlistUrl, rawMapUri)
                        }
                    }
                    val brMatcher = BYTERANGE_REGEX.matcher(trimmed)
                    if (brMatcher.find()) {
                        initByteRangeLength = brMatcher.group(1)?.toLongOrNull()
                        initByteRangeOffset = brMatcher.group(2)?.toLongOrNull() ?: 0L
                    }
                }
                trimmed.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                    val methodMatcher = KEY_METHOD_REGEX.matcher(trimmed)
                    val method = if (methodMatcher.find()) methodMatcher.group(1) else "NONE"
                    if (method.equals("NONE", ignoreCase = true)) {
                        currentKeyUrl = null
                        currentKeyIv = null
                    } else if (method.equals("AES-128", ignoreCase = true)) {
                        val uriMatcher = URI_REGEX.matcher(trimmed)
                        if (uriMatcher.find()) {
                            val rawKeyUri = uriMatcher.group(1)
                            if (!rawKeyUri.isNullOrBlank()) {
                                currentKeyUrl = resolveUrl(playlistUrl, rawKeyUri)
                            }
                        }
                        val ivMatcher = IV_REGEX.matcher(trimmed)
                        currentKeyIv = if (ivMatcher.find()) {
                            val hexIv = ivMatcher.group(1)
                            if (!hexIv.isNullOrBlank()) parseHexIv(hexIv) else null
                        } else null
                    }
                }
                trimmed.startsWith("#EXT-X-BYTERANGE:", ignoreCase = true) -> {
                    val brMatcher = BYTERANGE_REGEX.matcher(trimmed)
                    if (brMatcher.find()) {
                        nextByteRangeLength = brMatcher.group(1)?.toLongOrNull()
                        nextByteRangeOffset = brMatcher.group(2)?.toLongOrNull() ?: currentByteRangeOffset
                    }
                }
                trimmed.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val durStr = trimmed.substringAfter(':').substringBefore(',')
                    nextDuration = durStr.toDoubleOrNull() ?: targetDuration
                }
                !trimmed.startsWith("#") -> {
                    val segUrl = resolveUrl(playlistUrl, trimmed)
                    if (segUrl.contains(".m4s", ignoreCase = true) || segUrl.contains(".mp4", ignoreCase = true)) {
                        isFmp4 = true
                    }
                    val segIv = currentKeyIv ?: if (currentKeyUrl != null) computeDefaultIv(mediaSequence) else null

                    segments.add(
                        HlsSegment(
                            sequenceNumber = mediaSequence,
                            url = segUrl,
                            durationSec = nextDuration,
                            byteRangeLength = nextByteRangeLength,
                            byteRangeOffset = nextByteRangeOffset,
                            keyUrl = currentKeyUrl,
                            keyIv = segIv,
                        )
                    )

                    currentByteRangeOffset = (nextByteRangeOffset ?: currentByteRangeOffset) + (nextByteRangeLength ?: 0L)
                    nextByteRangeLength = null
                    nextByteRangeOffset = null
                    mediaSequence++
                }
            }
        }

        return HlsMediaPlaylist(
            segments = segments,
            initSegmentUrl = initSegmentUrl,
            initByteRangeLength = initByteRangeLength,
            initByteRangeOffset = initByteRangeOffset,
            targetDurationSec = targetDuration,
            isFmp4 = isFmp4,
        )
    }

    /**
     * Mengunduh potongan segmen secara paralel terbatas (Semaphore = 5),
     * mendekripsi dengan AES-128 jika perlu, dan menggabungkannya ke berkas tunggal.
     */
    private suspend fun downloadAndCombineSegments(
        playlist: HlsMediaPlaylist,
        targetDir: File,
        trackKey: String,
        progressPrefix: Long,
        totalProgressTarget: Int,
        onProgress: (bytesRead: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit,
        headers: Map<String, String>? = null,
    ): File = coroutineScope {
        SegmentCheckpointHelper.prepareTrackCheckpoint(targetDir, trackKey, playlist.segments.size)
        val keyCache = mutableMapOf<String, ByteArray>()

        // 1. Ambil seluruh kunci enkripsi unik jika ada
        val uniqueKeyUrls = playlist.segments.mapNotNull { it.keyUrl }.distinct()
        for (kUrl in uniqueKeyUrls) {
            val keyBytes = fetchBytes(kUrl, headers)
            keyCache[kUrl] = keyBytes
        }

        // 2. Ambil berkas inisialisasi fMP4 (init.mp4) jika ada
        var initBytes: ByteArray? = null
        if (playlist.isFmp4 && !playlist.initSegmentUrl.isNullOrBlank()) {
            initBytes = fetchBytesWithByteRange(
                url = playlist.initSegmentUrl,
                length = playlist.initByteRangeLength,
                offset = playlist.initByteRangeOffset,
                headers = headers,
            )
        }

        // 3. Unduh seluruh segmen secara paralel terbatas
        val semaphore = Semaphore(5)
        val downloadedCount = AtomicLong(0)
        val totalSegments = playlist.segments.size
        val totalBytesDownloaded = AtomicLong(0)
        var lastTimeMs = System.currentTimeMillis()
        var lastBytesCount = 0L

        playlist.segments.mapIndexed { index, seg ->
            async(Dispatchers.IO) {
                coroutineContext.ensureActive()
                val segFile = File(targetDir, "seg_%05d.tmp".format(index))
                if (segFile.exists() && segFile.length() > 0) {
                    val existingBytes = segFile.length()
                    downloadedCount.incrementAndGet()
                    totalBytesDownloaded.addAndGet(existingBytes)
                    return@async
                }

                semaphore.withPermit {
                    val rawBytes = fetchBytesWithByteRange(
                        url = seg.url,
                        length = seg.byteRangeLength,
                        offset = seg.byteRangeOffset,
                        headers = headers,
                    )

                    val finalBytes = if (seg.keyUrl != null) {
                        val key = keyCache[seg.keyUrl]
                            ?: throw IOException(AppStrings.get(R.string.err_hls_aes_key_missing, "AES-128 key unavailable for segment %d.", index))
                        val iv = seg.keyIv ?: computeDefaultIv(seg.sequenceNumber)
                        decryptAes128(rawBytes, key, iv)
                    } else {
                        rawBytes
                    }

                    SegmentCheckpointHelper.writeBytesAtomically(segFile, finalBytes)

                    val count = downloadedCount.incrementAndGet()
                    val curBytes = totalBytesDownloaded.addAndGet(finalBytes.size.toLong())

                    val now = System.currentTimeMillis()
                    if (now - lastTimeMs >= 500L || count == totalSegments.toLong()) {
                        val diffTimeSec = maxOf(0.1, (now - lastTimeMs) / 1000.0)
                        val diffBytes = curBytes - lastBytesCount
                        val speed = (diffBytes / diffTimeSec).toLong()
                        lastTimeMs = now
                        lastBytesCount = curBytes

                        val estimatedTotalBytes = if (count > 0) (curBytes * totalSegments) / count else curBytes
                        onProgress(curBytes, estimatedTotalBytes, speed)
                    }
                }
            }
        }.awaitAll()

        // 4. Gabungkan potongan segmen ke dalam satu berkas tunggal secara berurutan
        val ext = if (playlist.isFmp4) "mp4" else "ts"
        val combinedFile = File(targetDir, "combined_stream.$ext")

        FileOutputStream(combinedFile).use { out ->
            if (initBytes != null && initBytes.isNotEmpty()) {
                out.write(initBytes)
            }
            for (i in 0 until totalSegments) {
                val segFile = File(targetDir, "seg_%05d.tmp".format(i))
                if (segFile.exists()) {
                    segFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                    segFile.delete()
                }
            }
            out.flush()
        }

        combinedFile
    }

    /**
     * Me-remux kontainer gabungan MPEG-TS (.ts) menjadi kontainer MP4 standar (.mp4)
     * secara native menggunakan MediaExtractor dan MediaMuxer dengan timestamp monotonik.
     */
    fun remuxTsToMp4(tsFile: File, outputFile: File): Result<File> {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        return try {
            extractor.setDataSource(tsFile.absolutePath)
            var videoTrackIdx = -1
            var audioTrackIdx = -1
            var videoFormat: MediaFormat? = null
            var audioFormat: MediaFormat? = null

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && videoTrackIdx == -1) {
                    videoTrackIdx = i
                    videoFormat = format
                } else if (mime.startsWith("audio/") && audioTrackIdx == -1) {
                    audioTrackIdx = i
                    audioFormat = format
                }
            }

            if (videoTrackIdx == -1 && audioTrackIdx == -1) {
                return Result.failure(IOException(AppStrings.get(R.string.err_hls_no_ts_tracks, "No video or audio track found in TS stream.")))
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerVideoTrack = -1
            var muxerAudioTrack = -1

            if (videoTrackIdx != -1 && videoFormat != null) {
                muxerVideoTrack = muxer.addTrack(videoFormat)
            }

            if (audioTrackIdx != -1 && audioFormat != null) {
                val mime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
                if (AudioExtractor.isSupportedMp4AudioMime(mime)) {
                    try {
                        muxerAudioTrack = muxer.addTrack(audioFormat)
                    } catch (_: Exception) {}
                }
            }

            muxer.start()

            if (videoTrackIdx != -1) extractor.selectTrack(videoTrackIdx)
            if (audioTrackIdx != -1 && muxerAudioTrack != -1) extractor.selectTrack(audioTrackIdx)

            val maxBufferSize = 1024 * 1024
            val buffer = ByteBuffer.allocate(maxBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()

            var baseTimeUs = -1L
            var lastVideoTimeUs = -1L
            var lastAudioTimeUs = -1L

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break

                val sampleTrack = extractor.sampleTrackIndex
                val targetMuxerTrack = if (sampleTrack == videoTrackIdx) {
                    muxerVideoTrack
                } else if (sampleTrack == audioTrackIdx) {
                    muxerAudioTrack
                } else -1

                if (targetMuxerTrack != -1) {
                    val rawTimeUs = extractor.sampleTime
                    if (baseTimeUs < 0L && rawTimeUs >= 0L) {
                        baseTimeUs = rawTimeUs
                    }
                    var sampleTimeUs = if (baseTimeUs >= 0L) {
                        (rawTimeUs - baseTimeUs).coerceAtLeast(0L)
                    } else {
                        rawTimeUs.coerceAtLeast(0L)
                    }
                    val sampleFlags = extractor.sampleFlags

                    // Aturan 3: Menjaga kontinuitas timestamp (PTS monotonic)
                    if (sampleTrack == videoTrackIdx) {
                        if (sampleTimeUs <= lastVideoTimeUs) {
                            sampleTimeUs = lastVideoTimeUs + 1000L
                        }
                        lastVideoTimeUs = sampleTimeUs
                    } else {
                        if (sampleTimeUs <= lastAudioTimeUs) {
                            sampleTimeUs = lastAudioTimeUs + 1000L
                        }
                        lastAudioTimeUs = sampleTimeUs
                    }

                    bufferInfo.presentationTimeUs = sampleTimeUs
                    bufferInfo.flags = AudioExtractor.mapExtractorFlagsToBufferFlags(sampleFlags)
                    muxer.writeSampleData(targetMuxerTrack, buffer, bufferInfo)
                }

                extractor.advance()
            }

            muxer.stop()
            Result.success(outputFile)
        } catch (e: Exception) {
            outputFile.delete()
            Result.failure(e)
        } finally {
            try { muxer?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    private fun fetchText(url: String, headers: Map<String, String>? = null): String {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", headers?.get("User-Agent") ?: DEFAULT_USER_AGENT)
        headers?.forEach { (k, v) ->
            if (!k.equals("User-Agent", ignoreCase = true)) {
                reqBuilder.header(k, v)
            }
        }
        val req = reqBuilder.build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 403 || resp.code == 410) {
                throw ExpiredUrlException(resp.code, "Teks playlist HLS kadaluwarsa (HTTP ${resp.code})", url)
            }
            if (!resp.isSuccessful) {
                throw IOException(AppStrings.get(R.string.err_hls_playlist_download_failed, "Failed to download HLS playlist (HTTP %d): %s", resp.code, url))
            }
            return resp.body?.string().orEmpty()
        }
    }

    private suspend fun fetchBytes(url: String, headers: Map<String, String>? = null): ByteArray {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", headers?.get("User-Agent") ?: DEFAULT_USER_AGENT)
        headers?.forEach { (k, v) ->
            if (!k.equals("User-Agent", ignoreCase = true)) {
                reqBuilder.header(k, v)
            }
        }
        val req = reqBuilder.build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 403 || resp.code == 410) {
                throw ExpiredUrlException(resp.code, "Biner HLS kadaluwarsa (HTTP ${resp.code})", url)
            }
            if (!resp.isSuccessful) {
                throw IOException(AppStrings.get(R.string.err_hls_binary_download_failed, "Failed to download HLS binary data (HTTP %d): %s", resp.code, url))
            }
            val body = resp.body ?: throw IOException(AppStrings.get(R.string.err_hls_binary_empty, "Empty HLS binary data: %s", url))
            val output = java.io.ByteArrayOutputStream(65536)
            body.byteStream().use { input ->
                val buffer = ByteArray(16384)
                var bytesRead: Int
                while (input.read(buffer).also { bytesRead = it } != -1) {
                    coroutineContext.ensureActive()
                    BandwidthLimiter.global.acquire(bytesRead)
                    output.write(buffer, 0, bytesRead)
                }
            }
            return output.toByteArray()
        }
    }

    private suspend fun fetchBytesWithByteRange(
        url: String,
        length: Long?,
        offset: Long?,
        headers: Map<String, String>? = null,
    ): ByteArray {
        val reqBuilder = Request.Builder().url(url)
        if (length != null && length > 0L) {
            val start = offset ?: 0L
            val end = start + length - 1L
            reqBuilder.header("Range", "bytes=$start-$end")
        }
        reqBuilder.header("User-Agent", headers?.get("User-Agent") ?: DEFAULT_USER_AGENT)
        headers?.forEach { (k, v) ->
            if (!k.equals("User-Agent", ignoreCase = true) && !k.equals("Range", ignoreCase = true)) {
                reqBuilder.header(k, v)
            }
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 403 || resp.code == 410) {
                throw ExpiredUrlException(resp.code, "Segmen HLS kadaluwarsa (HTTP ${resp.code})", url)
            }
            if (!resp.isSuccessful) {
                throw IOException(AppStrings.get(R.string.err_hls_segment_download_failed, "Failed to download HLS segment (HTTP %d): %s", resp.code, url))
            }
            val body = resp.body ?: throw IOException(AppStrings.get(R.string.err_hls_segment_empty, "Empty HLS segment: %s", url))
            val output = java.io.ByteArrayOutputStream(length?.toInt()?.coerceAtLeast(1024) ?: 65536)
            body.byteStream().use { input ->
                val buffer = ByteArray(16384)
                var bytesRead: Int
                while (input.read(buffer).also { bytesRead = it } != -1) {
                    coroutineContext.ensureActive()
                    BandwidthLimiter.global.acquire(bytesRead)
                    output.write(buffer, 0, bytesRead)
                }
            }
            return output.toByteArray()
        }
    }
}
