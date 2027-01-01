package com.suzu.downloader.downloader

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.roundToInt

enum class VideoTrimMode {
    /** Potong instan tanpa re-encode (lossless, keyframe terdekat). */
    FAST_LOSSLESS,
    /** Potong presisi milidetik dengan hardware re-encode (H.264). */
    EXACT_REENCODE,
}

enum class VideoCompressPreset(
    val maxShortSide: Int,
    val targetVideoBitrateBps: Int,
    val maxFps: Int,
    val fileSuffix: String,
) {
    HIGH_1080P(
        maxShortSide = 1080,
        targetVideoBitrateBps = 4_800_000,
        maxFps = 60,
        fileSuffix = "1080p",
    ),
    BALANCED_720P(
        maxShortSide = 720,
        targetVideoBitrateBps = 2_400_000,
        maxFps = 30,
        fileSuffix = "720p",
    ),
    SOCIAL_480P(
        maxShortSide = 480,
        targetVideoBitrateBps = 1_150_000,
        maxFps = 30,
        fileSuffix = "480p",
    ),
    COMPACT_360P(
        maxShortSide = 360,
        targetVideoBitrateBps = 650_000,
        maxFps = 24,
        fileSuffix = "360p",
    ),
}

/**
 * Mesin GPU hardware transcoder lokal (0 MB library eksternal) menggunakan
 * `MediaExtractor` -> `MediaCodec` Decoder -> OpenGL ES 2.0 Surface pass-through -> `MediaCodec` H.264 Encoder -> `MediaMuxer`.
 *
 * Digunakan untuk:
 * 1. **Video Compress** (downscale + optimasi bitrate & FPS + opsi hapus audio)
 * 2. **Exact Video Trim** (potong presisi milidetik tanpa melompat ke keyframe sebelumnya)
 */
object VideoTranscoder {

    private const val TAG = "VideoTranscoder"
    private const val EGL_RECORDABLE_ANDROID = 0x3142
    private const val CODEC_TIMEOUT_US = 10_000L
    private const val DEFAULT_AUDIO_BITRATE_BPS = 128_000

    data class TranscodeResult(
        val success: Boolean,
        val encodedDurationUs: Long = 0L,
        val outputWidth: Int = 0,
        val outputHeight: Int = 0,
        val audioPreserved: Boolean = true,
        val needsAudioTranscode: Boolean = false,
        val errorMessage: String? = null,
    )

    /**
     * Menghitung dimensi output genap (tidak pernah upscale) dengan batas sisi pendek [maxShortSide].
     * Contoh: 1080x1920 dengan maxShortSide=720 -> 720x1280; 1920x1080 -> 1280x720.
     */
    fun computeCompressedDimensions(
        rawW: Int,
        rawH: Int,
        maxShortSide: Int,
    ): Pair<Int, Int> {
        val safeW = rawW.coerceAtLeast(16)
        val safeH = rawH.coerceAtLeast(16)
        val shortSide = minOf(safeW, safeH)
        val scale = if (maxShortSide > 0 && shortSide > maxShortSide) {
            maxShortSide.toFloat() / shortSide.toFloat()
        } else {
            1f
        }
        val outW = alignEvenDimension((safeW * scale).roundToInt())
        val outH = alignEvenDimension((safeH * scale).roundToInt())
        return outW to outH
    }

    internal fun alignEvenDimension(value: Int): Int {
        val clamped = value.coerceAtLeast(16)
        // Gunakan kelipatan 2 (kebanyakan hardware AVC encoder mendukung kelipatan 2/4/16;
        // untuk dimensi >= 32, pembulatan ke kelipatan 2 paling dekat menjaga rasio aspek persis).
        return (clamped and -2).coerceAtLeast(16)
    }

    /**
     * Menghitung bitrate video target untuk kompresi dengan mempertimbangkan dimensi hasil
     * dan bitrate sumber agar file kecil tidak pernah malah membesar.
     */
    fun computeTargetVideoBitrate(
        dstWidth: Int,
        dstHeight: Int,
        preset: VideoCompressPreset,
        sourceBitrateBps: Int = 0,
        sourceVideoMime: String? = null,
    ): Int {
        val refPixels = preset.maxShortSide.toLong() * ((preset.maxShortSide * 16L) / 9L)
        val dstPixels = dstWidth.coerceAtLeast(16).toLong() * dstHeight.coerceAtLeast(16).toLong()
        val pixelScale = (dstPixels.toDouble() / refPixels.coerceAtLeast(1L).toDouble())
            .coerceIn(0.45, 1.35)
        var target = (preset.targetVideoBitrateBps * pixelScale).roundToInt()

        val isAlreadyAvc = sourceVideoMime == null ||
            sourceVideoMime.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true)
        if (sourceBitrateBps > 0 && isAlreadyAvc) {
            // Estimasi bitrate video sumber (~88% total) agar file H.264 kecil tidak membengkak
            val estSourceVideoBps = (sourceBitrateBps * 0.88).roundToInt()
            val cappedBySource = (estSourceVideoBps * 0.90).roundToInt()
            if (cappedBySource > 0 && cappedBySource < target) {
                target = cappedBySource
            }
        }
        return target.coerceIn(300_000, 12_000_000)
    }

    /**
     * Menghitung bitrate tinggi untuk pemotongan frame-accurate agar kualitas visual tetap terjaga.
     */
    fun computeExactTrimBitrate(
        dstWidth: Int,
        dstHeight: Int,
        sourceBitrateBps: Int = 0,
    ): Int {
        if (sourceBitrateBps > 0) {
            return sourceBitrateBps.coerceIn(1_200_000, 16_000_000)
        }
        return (dstWidth.toLong() * dstHeight.toLong() * 6L)
            .coerceIn(2_000_000L, 14_000_000L)
            .toInt()
    }

    /**
     * Estimasi ukuran berkas MP4 hasil kompresi (dalam byte) sebelum proses dimulai.
     */
    fun estimateCompressedFileSizeBytes(
        durationMs: Long,
        srcWidth: Int,
        srcHeight: Int,
        sourceBitrateBps: Int,
        preset: VideoCompressPreset,
        stripAudio: Boolean,
        audioBitrateBps: Int = DEFAULT_AUDIO_BITRATE_BPS,
    ): Long {
        if (durationMs <= 0L) return 0L
        val (dstW, dstH) = if (srcWidth > 0 && srcHeight > 0) {
            computeCompressedDimensions(srcWidth, srcHeight, preset.maxShortSide)
        } else {
            val longSide = (preset.maxShortSide * 16) / 9
            longSide to preset.maxShortSide
        }
        val videoBps = computeTargetVideoBitrate(
            dstWidth = dstW,
            dstHeight = dstH,
            preset = preset,
            sourceBitrateBps = sourceBitrateBps,
        )
        val totalBps = videoBps.toLong() + if (stripAudio) 0L else audioBitrateBps.coerceAtLeast(0).toLong()
        val rawBytes = (totalBps * durationMs) / 8_000L
        // Tambahkan ~2% overhead MP4 container (moov/mdat atom)
        return (rawBytes * 1.02).toLong().coerceAtLeast(16_384L)
    }

    /**
     * Memvalidasi & menormalisasi rentang trim video `[startMs .. endMs]` terhadap [totalDurationMs].
     */
    fun normalizeTrimRange(
        startMs: Long,
        endMs: Long,
        totalDurationMs: Long,
        minDurationMs: Long = 1_000L,
    ): Pair<Long, Long> {
        val safeTotal = totalDurationMs.coerceAtLeast(0L)
        if (safeTotal <= 0L) {
            val s = startMs.coerceAtLeast(0L)
            val e = endMs.coerceAtLeast(s + minDurationMs)
            return s to e
        }
        val safeMin = minOf(minDurationMs.coerceAtLeast(500L), safeTotal)
        val clampedStart = startMs.coerceIn(0L, (safeTotal - safeMin).coerceAtLeast(0L))
        val clampedEnd = endMs.coerceIn((clampedStart + safeMin).coerceAtMost(safeTotal), safeTotal)
        return clampedStart to clampedEnd
    }

    /**
     * Menjalankan transcode video hardware GPU (kompresi dan/atau exact trim).
     *
     * @param sourceVideo File sumber lokal (`.mp4`, `.mkv`, `.webm`, dll yang didukung MediaExtractor)
     * @param outputMp4 File tujuan `.mp4`
     * @param startUs Awal pemotongan (mikrodetik), default `0L`
     * @param endUs Akhir pemotongan (mikrodetik), `<= 0L` berarti sampai akhir video
     * @param compressPreset Jika non-null, mengaktifkan kompresi downscale + bitrate/FPS preset;
     *   jika null, mempertahankan resolusi & kualitas tinggi (untuk exact trim).
     * @param stripAudio Jika true, audio tidak disalin ke file output (video bisu)
     * @param sourceBitrateBps Bitrate sumber opsional untuk batas atas bitrate kompresi
     */
    fun transcodeVideo(
        sourceVideo: File,
        outputMp4: File,
        startUs: Long = 0L,
        endUs: Long = -1L,
        compressPreset: VideoCompressPreset? = null,
        stripAudio: Boolean = false,
        sourceBitrateBps: Int = 0,
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {},
    ): TranscodeResult {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var eglSurface: EglInputSurface? = null
        var glRenderer: PassThroughGlRenderer? = null
        var surfaceTexture: SurfaceTexture? = null
        var decoderSurface: Surface? = null
        var frameThread: HandlerThread? = null

        try {
            videoExtractor.setDataSource(sourceVideo.absolutePath)
            var videoTrackIdx = -1
            var videoFormat: MediaFormat? = null
            var audioTrackIdx = -1
            var audioFormat: MediaFormat? = null
            var hasAnyAudioTrack = false
            var needsAudioTranscode = false

            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (videoTrackIdx < 0 && mime.startsWith("video/")) {
                    videoTrackIdx = i
                    videoFormat = fmt
                } else if (!stripAudio && mime.startsWith("audio/")) {
                    hasAnyAudioTrack = true
                    if (audioTrackIdx < 0 && AudioExtractor.isSupportedMp4AudioMime(mime)) {
                        audioTrackIdx = i
                        audioFormat = fmt
                        needsAudioTranscode = false
                    } else if (audioTrackIdx < 0) {
                        needsAudioTranscode = true
                    }
                }
            }

            if (videoTrackIdx < 0 || videoFormat == null) {
                return TranscodeResult(success = false, errorMessage = "No supported video track found")
            }
            videoExtractor.selectTrack(videoTrackIdx)

            val rawW = videoFormat.getInteger(MediaFormat.KEY_WIDTH)
            val rawH = videoFormat.getInteger(MediaFormat.KEY_HEIGHT)
            val srcDurationUs = if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) {
                videoFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                probeDurationUs(sourceVideo)
            }
            val videoRotation = resolveVideoRotation(sourceVideo, videoFormat)
            val videoMimeForBitrate = videoFormat.getString(MediaFormat.KEY_MIME)
            val srcFps = runCatching {
                when {
                    !videoFormat.containsKey(MediaFormat.KEY_FRAME_RATE) -> 30
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        videoFormat.getValueTypeForKey(MediaFormat.KEY_FRAME_RATE) == MediaFormat.TYPE_FLOAT ->
                        videoFormat.getFloat(MediaFormat.KEY_FRAME_RATE).roundToInt()
                    else -> videoFormat.getInteger(MediaFormat.KEY_FRAME_RATE)
                }
            }.getOrDefault(30).coerceIn(15, 60)

            val resolvedSourceBitrate = if (sourceBitrateBps > 0) {
                sourceBitrateBps
            } else {
                probeSourceBitrate(sourceVideo, srcDurationUs)
            }

            val (encW, encH) = if (compressPreset != null) {
                computeCompressedDimensions(rawW, rawH, compressPreset.maxShortSide)
            } else {
                alignEvenDimension(rawW) to alignEvenDimension(rawH)
            }
            val targetFps = if (compressPreset != null) {
                minOf(srcFps, compressPreset.maxFps).coerceIn(15, 60)
            } else {
                srcFps
            }
            val targetBitrate = if (compressPreset != null) {
                computeTargetVideoBitrate(
                    dstWidth = encW,
                    dstHeight = encH,
                    preset = compressPreset,
                    sourceBitrateBps = resolvedSourceBitrate,
                    sourceVideoMime = videoMimeForBitrate,
                )
            } else {
                computeExactTrimBitrate(
                    dstWidth = encW,
                    dstHeight = encH,
                    sourceBitrateBps = resolvedSourceBitrate,
                )
            }

            val safeStartUs = startUs.coerceAtLeast(0L)
            val hasExplicitEnd = endUs > safeStartUs + 200_000L
            val safeEndUs = when {
                hasExplicitEnd -> if (srcDurationUs > 0L) minOf(endUs, srcDurationUs) else endUs
                srcDurationUs > safeStartUs -> srcDurationUs
                else -> -1L
            }
            val expectedSpanUs = if (safeEndUs > safeStartUs) {
                (safeEndUs - safeStartUs).coerceAtLeast(500_000L)
            } else {
                srcDurationUs.coerceAtLeast(1_000_000L)
            }

            // 1. Konfigurasi H.264 Hardware Encoder (utamakan High Profile + VBR dengan fallback aman)
            val encFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, targetBitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, if (compressPreset != null) 2 else 1)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            val highConfigured = runCatching {
                val highFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, targetBitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, if (compressPreset != null) 2 else 1)
                    setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
                    setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                }
                encoder!!.configure(highFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }.isSuccess
            if (!highConfigured) {
                encoder.reset()
                encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            val encoderInputSurface = encoder.createInputSurface()
            encoder.start()

            // 2. EGL Context + OpenGL ES 2.0 Pass-Through Renderer
            eglSurface = EglInputSurface(encoderInputSurface)
            eglSurface.makeCurrent()
            glRenderer = PassThroughGlRenderer()

            // 3. SurfaceTexture + HandlerThread khusus
            frameThread = HandlerThread("SuzuVideoTranscodeGl").apply { start() }
            val frameHandler = Handler(frameThread.looper)
            val frameSync = FrameSyncObject()
            surfaceTexture = SurfaceTexture(glRenderer.videoTextureId).apply {
                setDefaultBufferSize(encW, encH)
                setOnFrameAvailableListener({ frameSync.onFrameAvailable() }, frameHandler)
            }
            decoderSurface = Surface(surfaceTexture)

            // 4. Video Decoder -> SurfaceTexture (reset KEY_ROTATION ke 0 agar tidak rotasi ganda)
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                videoFormat.setInteger(MediaFormat.KEY_ROTATION, 0)
            }
            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME)
                ?: return TranscodeResult(success = false, errorMessage = "Unsupported video MIME")
            decoder = MediaCodec.createDecoderByType(videoMime)
            decoder.configure(videoFormat, decoderSurface, null, 0)
            decoder.start()

            // 5. MediaMuxer + Audio Extractor opsional
            muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (videoRotation in setOf(0, 90, 180, 270)) {
                muxer.setOrientationHint(videoRotation)
            }
            var muxerAudioTrack = -1
            if (!stripAudio && audioTrackIdx >= 0 && audioFormat != null) {
                runCatching {
                    audioExtractor.setDataSource(sourceVideo.absolutePath)
                    audioExtractor.selectTrack(audioTrackIdx)
                    muxerAudioTrack = muxer.addTrack(audioFormat)
                }.onFailure {
                    muxerAudioTrack = -1
                }
            }

            if (safeStartUs > 0L) {
                videoExtractor.seekTo(safeStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val stMatrix = FloatArray(16)
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var muxerVideoTrack = -1
            var muxerStarted = false
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var firstRenderedPtsUs: Long? = null
            var lastRenderedSrcPtsUs = Long.MIN_VALUE
            var lastRenderedRelPtsUs = 0L
            var renderedFrames = 0

            var idlePolls = 0
            val decimateFrames = compressPreset != null && srcFps > targetFps + 4
            val minFrameIntervalUs = if (decimateFrames) {
                ((1_000_000.0 / targetFps.toDouble()) * 0.85).toLong()
            } else {
                0L
            }

            fun drainEncoder(endOfStream: Boolean) {
                val enc = encoder ?: return
                val mx = muxer ?: return
                if (endOfStream) {
                    enc.signalEndOfInputStream()
                }
                val eosDeadlineMs = if (endOfStream) System.currentTimeMillis() + 5000L else 0L
                while (true) {
                    val outIdx = enc.dequeueOutputBuffer(encInfo, if (endOfStream) CODEC_TIMEOUT_US else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream || System.currentTimeMillis() >= eosDeadlineMs) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerVideoTrack = mx.addTrack(enc.outputFormat)
                                mx.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = enc.getOutputBuffer(outIdx)
                            if (outBuf != null &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                                encInfo.size > 0 &&
                                muxerStarted
                            ) {
                                outBuf.position(encInfo.offset)
                                outBuf.limit(encInfo.offset + encInfo.size)
                                mx.writeSampleData(muxerVideoTrack, outBuf, encInfo)
                            }
                            val isEos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            enc.releaseOutputBuffer(outIdx, false)
                            if (isEos) {
                                encoderDone = true
                                break
                            }
                        }
                    }
                }
            }

            while (!decoderDone) {
                if (isCancelled()) {
                    runCatching { outputMp4.delete() }
                    return TranscodeResult(success = false, errorMessage = "Cancelled")
                }

                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = videoExtractor.readSampleData(inBuf, 0)
                        val sampleTime = videoExtractor.sampleTime
                        val pastEnd = hasExplicitEnd && safeEndUs > 0L && sampleTime > safeEndUs + 1_000_000L
                        if (sampleSize < 0 || pastEnd) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(
                                inIdx,
                                0,
                                sampleSize,
                                sampleTime.coerceAtLeast(0L),
                                AudioExtractor.mapExtractorFlagsToBufferFlags(videoExtractor.sampleFlags),
                            )
                            videoExtractor.advance()
                        }
                        idlePolls = 0
                    }
                }

                val outIdx = decoder.dequeueOutputBuffer(decInfo, CODEC_TIMEOUT_US)
                if (outIdx >= 0) {
                    idlePolls = 0
                    val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val ptsUs = decInfo.presentationTimeUs
                    val withinRange = decInfo.size > 0 &&
                        ptsUs >= safeStartUs &&
                        (!hasExplicitEnd || safeEndUs <= 0L || ptsUs <= safeEndUs)
                    val passesFpsGate = !decimateFrames ||
                        lastRenderedSrcPtsUs == Long.MIN_VALUE ||
                        (ptsUs - lastRenderedSrcPtsUs) >= minFrameIntervalUs

                    if (withinRange && passesFpsGate) {
                        frameSync.reset()
                        decoder.releaseOutputBuffer(outIdx, true)
                        if (frameSync.awaitNewImage(2500L)) {
                            surfaceTexture.updateTexImage()
                            surfaceTexture.getTransformMatrix(stMatrix)

                            if (firstRenderedPtsUs == null) {
                                firstRenderedPtsUs = ptsUs
                            }
                            val relPtsUs = (ptsUs - firstRenderedPtsUs).coerceAtLeast(
                                if (renderedFrames == 0) 0L else lastRenderedRelPtsUs + 1_000L
                            )
                            glRenderer.drawFrame(stMatrix, encW, encH)
                            eglSurface.setPresentationTime(relPtsUs * 1000L)
                            eglSurface.swapBuffers()

                            lastRenderedSrcPtsUs = ptsUs
                            lastRenderedRelPtsUs = relPtsUs
                            renderedFrames++
                            onProgress((relPtsUs.toFloat() / expectedSpanUs.toFloat()).coerceIn(0f, 0.90f))
                            drainEncoder(endOfStream = false)
                        }
                    } else {
                        decoder.releaseOutputBuffer(outIdx, false)
                    }

                    if (isEos || (hasExplicitEnd && safeEndUs > 0L && ptsUs >= safeEndUs)) {
                        decoderDone = true
                    }
                } else {
                    drainEncoder(endOfStream = false)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        idlePolls = 0
                    } else if (inputDone && ++idlePolls > 600) {
                        Log.w(TAG, "Decoder watchdog triggered after input EOS")
                        decoderDone = true
                    }
                }
            }

            if (renderedFrames == 0) {
                runCatching { outputMp4.delete() }
                return TranscodeResult(success = false, errorMessage = "No frames were transcoded")
            }

            if (!encoderDone) {
                drainEncoder(endOfStream = true)
            }
            onProgress(0.93f)

            val actualStart = firstRenderedPtsUs ?: safeStartUs
            val audioEndUs = if (hasExplicitEnd && safeEndUs > 0L) {
                minOf(safeEndUs, actualStart + lastRenderedRelPtsUs + 50_000L)
            } else {
                actualStart + lastRenderedRelPtsUs + 100_000L
            }
            var audioCopyOk = true
            if (muxerStarted && muxerAudioTrack >= 0 && !stripAudio) {
                audioCopyOk = copyAudioTrackLossless(
                    audioExtractor = audioExtractor,
                    muxer = muxer,
                    muxerAudioTrack = muxerAudioTrack,
                    audioFormat = audioFormat,
                    startUs = actualStart,
                    endUs = audioEndUs,
                    isCancelled = isCancelled,
                )
            }

            if (muxerStarted) {
                muxer.stop()
            }
            onProgress(1f)

            val ok = muxerStarted && outputMp4.exists() && outputMp4.length() > 1024L
            val audioPreserved = stripAudio || !hasAnyAudioTrack || (muxerAudioTrack >= 0 && audioCopyOk)
            val fallbackTranscodeNeeded = !stripAudio && hasAnyAudioTrack && (needsAudioTranscode || !audioCopyOk)
            return TranscodeResult(
                success = ok,
                encodedDurationUs = lastRenderedRelPtsUs,
                outputWidth = encW,
                outputHeight = encH,
                audioPreserved = audioPreserved,
                needsAudioTranscode = fallbackTranscodeNeeded,
                errorMessage = if (ok) null else "Output MP4 is empty",
            )
        } catch (e: Exception) {
            Log.w(TAG, "Video transcode failed: ${e.message}", e)
            runCatching { outputMp4.delete() }
            return TranscodeResult(success = false, errorMessage = e.localizedMessage ?: e.message)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            runCatching { decoderSurface?.release() }
            runCatching { surfaceTexture?.release() }
            runCatching { glRenderer?.release() }
            runCatching { eglSurface?.release() }
            runCatching { frameThread?.quitSafely() }
        }
    }

    private fun copyAudioTrackLossless(
        audioExtractor: MediaExtractor,
        muxer: MediaMuxer,
        muxerAudioTrack: Int,
        audioFormat: MediaFormat?,
        startUs: Long,
        endUs: Long,
        isCancelled: () -> Boolean,
    ): Boolean {
        return try {
            if (startUs > 0L) {
                audioExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }
            val maxBuf = runCatching {
                if (audioFormat != null && audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    maxOf(256 * 1024, audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                } else {
                    256 * 1024
                }
            }.getOrDefault(256 * 1024)
            val buf = ByteBuffer.allocate(maxBuf)
            val info = MediaCodec.BufferInfo()
            var lastWrittenPts = -1L
            var written = 0
            while (!isCancelled()) {
                val size = audioExtractor.readSampleData(buf, 0)
                if (size < 0) break
                val rawPts = audioExtractor.sampleTime
                if (endUs > 0L && rawPts > endUs) break
                if (rawPts >= startUs || (startUs == 0L && rawPts < 0L)) {
                    val safeRaw = if (rawPts < 0L) 0L else rawPts
                    val shifted = (safeRaw - startUs).coerceAtLeast(0L)
                    val monoPts = if (shifted <= lastWrittenPts) lastWrittenPts + 1L else shifted
                    lastWrittenPts = monoPts
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = monoPts
                    info.flags = AudioExtractor.mapExtractorFlagsToBufferFlags(audioExtractor.sampleFlags)
                    muxer.writeSampleData(muxerAudioTrack, buf, info)
                    written++
                }
                if (!audioExtractor.advance()) break
            }
            written > 0
        } catch (e: Exception) {
            Log.w(TAG, "Audio passthrough copy failed during transcode: ${e.message}")
            false
        }
    }

    private fun probeDurationUs(sourceVideo: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(sourceVideo.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            ms * 1000L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun probeSourceBitrate(sourceVideo: File, durationUs: Long): Int {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(sourceVideo.absolutePath)
            val metaBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()
            if (metaBitrate != null && metaBitrate > 0) return metaBitrate
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }
        val sizeBytes = sourceVideo.length()
        if (sizeBytes > 0L && durationUs > 500_000L) {
            return ((sizeBytes * 8_000_000L) / durationUs).toInt().coerceAtLeast(0)
        }
        return 0
    }

    private fun resolveVideoRotation(sourceVideo: File, videoFormat: MediaFormat): Int {
        if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
            val r = runCatching { videoFormat.getInteger(MediaFormat.KEY_ROTATION) }.getOrNull()
            if (r != null && r in setOf(0, 90, 180, 270)) return r
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(sourceVideo.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull()
                ?.takeIf { it in setOf(0, 90, 180, 270) }
                ?: 0
        } catch (_: Exception) {
            0
        } finally {
            runCatching { retriever.release() }
        }
    }

    private class FrameSyncObject {
        private val lock = Object()
        private var available = false

        fun reset() {
            synchronized(lock) { available = false }
        }

        fun onFrameAvailable() {
            synchronized(lock) {
                available = true
                lock.notifyAll()
            }
        }

        fun awaitNewImage(timeoutMs: Long): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            synchronized(lock) {
                while (!available) {
                    val remain = deadline - System.currentTimeMillis()
                    if (remain <= 0L) return false
                    try {
                        lock.wait(remain)
                    } catch (_: InterruptedException) {
                        return false
                    }
                }
                available = false
                return true
            }
        }
    }

    private class EglInputSurface(private val surface: Surface) {
        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

        init {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw RuntimeException("Unable to get EGL14 display")
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                throw RuntimeException("Unable to initialize EGL14")
            }
            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
                throw RuntimeException("Unable to find RGB8888 recordable EGL config")
            }
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) throw RuntimeException("Unable to create EGL2 context")
            val surfAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], surface, surfAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) throw RuntimeException("Unable to create EGL window surface")
        }

        fun makeCurrent() {
            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                throw RuntimeException("eglMakeCurrent failed")
            }
        }

        fun setPresentationTime(nsecs: Long) {
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, nsecs)
        }

        fun swapBuffers(): Boolean = EGL14.eglSwapBuffers(eglDisplay, eglSurface)

        fun release() {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglReleaseThread()
                EGL14.eglTerminate(eglDisplay)
            }
            surface.release()
            eglDisplay = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE
        }
    }

    private class PassThroughGlRenderer {
        val videoTextureId: Int
        private val program: Int
        private val aPositionLoc: Int
        private val aTexCoordLoc: Int
        private val uSTMatrixLoc: Int
        private val uVideoTexLoc: Int

        private val quadVertices: FloatBuffer = ByteBuffer.allocateDirect(QUAD_DATA.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(QUAD_DATA)
                position(0)
            }

        init {
            program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition")
            aTexCoordLoc = GLES20.glGetAttribLocation(program, "aTexCoord")
            uSTMatrixLoc = GLES20.glGetUniformLocation(program, "uSTMatrix")
            uVideoTexLoc = GLES20.glGetUniformLocation(program, "uVideoTexture")

            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            videoTextureId = textures[0]

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTextureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }

        fun drawFrame(stMatrix: FloatArray, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(program)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTextureId)
            GLES20.glUniform1i(uVideoTexLoc, 0)
            GLES20.glUniformMatrix4fv(uSTMatrixLoc, 1, false, stMatrix, 0)

            quadVertices.position(0)
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 4 * 4, quadVertices)
            GLES20.glEnableVertexAttribArray(aPositionLoc)

            quadVertices.position(2)
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 4 * 4, quadVertices)
            GLES20.glEnableVertexAttribArray(aTexCoordLoc)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        fun release() {
            GLES20.glDeleteTextures(1, intArrayOf(videoTextureId), 0)
            GLES20.glDeleteProgram(program)
        }

        companion object {
            private val QUAD_DATA = floatArrayOf(
                -1f, -1f, 0f, 0f,
                 1f, -1f, 1f, 0f,
                -1f,  1f, 0f, 1f,
                 1f,  1f, 1f, 1f,
            )

            private const val VERTEX_SHADER = """
                attribute vec4 aPosition;
                attribute vec2 aTexCoord;
                uniform mat4 uSTMatrix;
                varying vec2 vTexCoord;
                void main() {
                    gl_Position = aPosition;
                    vTexCoord = (uSTMatrix * vec4(aTexCoord.x, aTexCoord.y, 0.0, 1.0)).xy;
                }
            """

            private const val FRAGMENT_SHADER = """
                #extension GL_OES_EGL_image_external : require
                precision mediump float;
                uniform samplerExternalOES uVideoTexture;
                varying vec2 vTexCoord;
                void main() {
                    gl_FragColor = vec4(texture2D(uVideoTexture, vTexCoord).rgb, 1.0);
                }
            """

            private fun compileShader(type: Int, src: String): Int {
                val shader = GLES20.glCreateShader(type)
                GLES20.glShaderSource(shader, src)
                GLES20.glCompileShader(shader)
                val compiled = IntArray(1)
                GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
                if (compiled[0] == 0) {
                    val log = GLES20.glGetShaderInfoLog(shader)
                    GLES20.glDeleteShader(shader)
                    throw RuntimeException("Shader compile error: $log")
                }
                return shader
            }

            private fun buildProgram(vsSrc: String, fsSrc: String): Int {
                val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSrc)
                val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSrc)
                val prog = GLES20.glCreateProgram()
                GLES20.glAttachShader(prog, vs)
                GLES20.glAttachShader(prog, fs)
                GLES20.glLinkProgram(prog)
                val linked = IntArray(1)
                GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0)
                GLES20.glDeleteShader(vs)
                GLES20.glDeleteShader(fs)
                if (linked[0] == 0) {
                    val log = GLES20.glGetProgramInfoLog(prog)
                    GLES20.glDeleteProgram(prog)
                    throw RuntimeException("Program link error: $log")
                }
                return prog
            }
        }
    }
}
