package com.suzu.downloader.downloader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.AudioFormat
import android.media.ExifInterface
import java.nio.ByteOrder
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

enum class SlideshowAspectMode {
    AUTO,
    PORTRAIT_9_16,
    SQUARE_1_1,
    LANDSCAPE_16_9,
}

enum class SlideshowTransition {
    CROSSFADE,
    NONE,
}

data class SlideshowFrameBlend(
    val currentIndex: Int,
    val nextIndex: Int?,
    val nextAlpha: Float,
)

/**
 * Mesin native Android (0 MB library eksternal) untuk:
 * 1. **Potong Audio (`trimAudioToM4a`)** — remux lossless untuk M4A/AAC atau transkode-potong
 *    presisi ke AAC `.m4a` untuk MP3/Opus/Ogg/FLAC/WAV.
 * 2. **Foto Statis / Slideshow Banyak Foto + Potongan Lagu ➔ Video `.mp4`** — encode H.264
 *    via `MediaCodec` (`COLOR_FormatSurface` + `Canvas`, bebas bug stride YUV & bug shader GPU)
 *    dengan transisi crossfade halus antar foto lalu digabung trek audio via [AudioExtractor.muxVideoAndAudio].
 */
object PhotoMusicVideoEncoder {

    private const val VIDEO_FPS = 10
    private const val SLIDESHOW_FPS = 20
    private const val SLIDESHOW_TRANSITION_MS = 450L
    private const val VIDEO_BITRATE_1080 = 2_000_000
    private const val VIDEO_BITRATE_720 = 1_200_000
    private const val SLIDESHOW_BITRATE_HD = 3_500_000
    private const val SLIDESHOW_BITRATE_SD = 2_000_000
    private const val VIDEO_IFRAME_INTERVAL_SEC = 2
    private const val AAC_BITRATE = 160_000

    /**
     * Menghitung dimensi video kelipatan 16 yang mempertahankan rasio asli foto agar diterima
     * dengan bersih oleh seluruh encoder H.264 hardware/software Android.
     */
    fun computeEvenVideoDimensions(
        srcWidth: Int,
        srcHeight: Int,
        maxLongEdge: Int = 1080,
    ): Pair<Int, Int> {
        val safeW = srcWidth.coerceAtLeast(16)
        val safeH = srcHeight.coerceAtLeast(16)
        val clampedMax = (maxLongEdge / 16) * 16
        val longEdge = maxOf(safeW, safeH)
        val scale = if (longEdge > clampedMax) clampedMax.toFloat() / longEdge.toFloat() else 1f
        val targetW = (((safeW * scale).roundToInt() + 8) / 16 * 16).coerceIn(64, clampedMax)
        val targetH = (((safeH * scale).roundToInt() + 8) / 16 * 16).coerceIn(64, clampedMax)
        return targetW to targetH
    }

    /**
     * Menghitung dimensi kanvas slideshow kelipatan 16 sesuai preset rasio layar.
     */
    fun computeCanvasDimensions(
        firstWidth: Int,
        firstHeight: Int,
        aspectMode: SlideshowAspectMode,
        highQuality: Boolean = true,
    ): Pair<Int, Int> {
        return when (aspectMode) {
            SlideshowAspectMode.AUTO -> computeEvenVideoDimensions(
                firstWidth,
                firstHeight,
                maxLongEdge = if (highQuality) 1080 else 720,
            )
            SlideshowAspectMode.PORTRAIT_9_16 -> if (highQuality) 720 to 1280 else 576 to 1024
            SlideshowAspectMode.SQUARE_1_1 -> if (highQuality) 1024 to 1024 else 720 to 720
            SlideshowAspectMode.LANDSCAPE_16_9 -> if (highQuality) 1280 to 720 else 1024 to 576
        }
    }

    /**
     * Menghitung persegi panjang `center-fit` agar foto tampil utuh tanpa terpotong atau gepeng
     * di atas kanvas `(dstW × dstH)`.
     */
    fun computeCenterFitBounds(
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
    ): IntArray {
        val safeSrcW = srcW.coerceAtLeast(1).toFloat()
        val safeSrcH = srcH.coerceAtLeast(1).toFloat()
        val safeDstW = dstW.coerceAtLeast(1).toFloat()
        val safeDstH = dstH.coerceAtLeast(1).toFloat()
        val scale = minOf(safeDstW / safeSrcW, safeDstH / safeSrcH)
        val drawW = (safeSrcW * scale).roundToInt().coerceIn(1, dstW)
        val drawH = (safeSrcH * scale).roundToInt().coerceIn(1, dstH)
        val left = (dstW - drawW) / 2
        val top = (dstH - drawH) / 2
        return intArrayOf(left, top, left + drawW, top + drawH)
    }

    /**
     * Menentukan slide aktif & bobot crossfade smoothstep untuk frame [frameIdx] dari [totalFrames].
     */
    fun computeSlideshowFramePlan(
        frameIdx: Int,
        totalFrames: Int,
        slideCount: Int,
        transitionFrames: Int,
    ): SlideshowFrameBlend {
        if (slideCount <= 1 || totalFrames <= 0) {
            return SlideshowFrameBlend(currentIndex = 0, nextIndex = null, nextAlpha = 0f)
        }
        val clampedFrame = frameIdx.coerceIn(0, totalFrames - 1)
        val framesPerSlide = totalFrames.toFloat() / slideCount.toFloat()
        val rawSlide = (clampedFrame / framesPerSlide).toInt().coerceIn(0, slideCount - 1)
        val slideEndFrame = ((rawSlide + 1) * framesPerSlide).roundToInt().coerceAtMost(totalFrames)
        val effectiveTrans = transitionFrames.coerceIn(0, (framesPerSlide * 0.4f).toInt())

        if (rawSlide >= slideCount - 1 || effectiveTrans <= 0) {
            return SlideshowFrameBlend(currentIndex = rawSlide, nextIndex = null, nextAlpha = 0f)
        }
        val transStart = slideEndFrame - effectiveTrans
        if (clampedFrame < transStart) {
            return SlideshowFrameBlend(currentIndex = rawSlide, nextIndex = null, nextAlpha = 0f)
        }
        val t = ((clampedFrame - transStart + 1).toFloat() / (effectiveTrans + 1).toFloat()).coerceIn(0f, 1f)
        val smoothAlpha = t * t * (3f - 2f * t)
        return SlideshowFrameBlend(
            currentIndex = rawSlide,
            nextIndex = rawSlide + 1,
            nextAlpha = smoothAlpha,
        )
    }

    /**
     * Memotong berkas audio pada rentang `[startMs .. startMs + durationMs]` menjadi berkas `.m4a` (AAC)
     * yang kompatibel dengan seluruh pemutar Android, WhatsApp, Instagram, dan TikTok.
     */
    suspend fun trimAudioToM4a(
        sourceAudio: File,
        outputM4a: File,
        startMs: Long,
        durationMs: Long,
        onProgress: (Float) -> Unit = {},
    ): Result<File> {
        val safeStartUs = startMs.coerceAtLeast(0L) * 1000L
        val safeDurationUs = durationMs.coerceAtLeast(1_000L) * 1000L
        val endUs = safeStartUs + safeDurationUs

        val (trackIdx, fmt) = AudioExtractor.getAudioTrackInfo(sourceAudio)
        if (trackIdx == -1 || fmt == null) {
            return Result.failure(IOException("No audio track found in source file"))
        }
        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()

        // Jalur cepat lossless jika sudah AAC/M4A
        if (AudioExtractor.isSupportedMp4AudioMime(mime)) {
            val fastRes = remuxTrimMp4Audio(sourceAudio, outputM4a, safeStartUs, endUs, onProgress)
            if (fastRes.isSuccess && outputM4a.exists() && outputM4a.length() > 512L) {
                return fastRes
            }
            outputM4a.delete()
        }

        // Jalur universal (MP3, Opus, Ogg, FLAC, WAV, dsb.): decode -> filter rentang -> encode AAC
        return transcodeTrimAudioToAac(sourceAudio, outputM4a, safeStartUs, endUs, onProgress)
    }

    /**
     * Menggabungkan 1 foto statis + potongan audio `[audioStartMs .. audioStartMs + durationMs]`
     * menjadi berkas video `.mp4` (H.264 + AAC).
     */
    suspend fun composePhotoAndAudioToMp4(
        imageFile: File,
        sourceAudio: File,
        outputMp4: File,
        workDir: File,
        audioStartMs: Long,
        durationMs: Long,
        onProgress: (Float) -> Unit = {},
    ): Result<File> {
        val trimmedAudio = File(workDir, "trimmed_music.m4a")
        val silentVideo = File(workDir, "photo_video_only.mp4")
        return try {
            onProgress(0.05f)
            trimAudioToM4a(
                sourceAudio = sourceAudio,
                outputM4a = trimmedAudio,
                startMs = audioStartMs,
                durationMs = durationMs,
                onProgress = { p -> onProgress(0.05f + p * 0.35f) },
            ).getOrThrow()

            coroutineContext.ensureActive()
            // Baca durasi aktual hasil potongan audio agar video pas (tidak lebih panjang dari lagu)
            val actualAudioDurMs = probeFileDurationMs(trimmedAudio)
                .takeIf { it >= 1_000L } ?: durationMs.coerceAtLeast(1_500L)

            encodeStaticPhotoToMp4(
                imageFile = imageFile,
                outputVideoMp4 = silentVideo,
                durationMs = actualAudioDurMs,
                onProgress = { p -> onProgress(0.40f + p * 0.48f) },
            ).getOrThrow()

            coroutineContext.ensureActive()
            onProgress(0.90f)
            val muxRes = AudioExtractor.muxVideoAndAudio(silentVideo, trimmedAudio, outputMp4)
            muxRes.getOrThrow()
            onProgress(1f)
            Result.success(outputMp4)
        } catch (e: Exception) {
            outputMp4.delete()
            Result.failure(e)
        } finally {
            trimmedAudio.delete()
            silentVideo.delete()
        }
    }

    /**
     * Menggabungkan banyak foto (`imageFiles`, 2–25 foto) + potongan audio menjadi 1 video
     * slideshow `.mp4` (H.264 + AAC) dengan durasi per foto dibagi rata mengikuti panjang lagu,
     * transisi crossfade halus berbasis `Canvas`, serta hemat RAM (hanya menyimpan 1–2 bitmap aktif).
     */
    suspend fun composeSlideshowAndAudioToMp4(
        imageFiles: List<File>,
        sourceAudio: File,
        outputMp4: File,
        workDir: File,
        audioStartMs: Long,
        durationMs: Long,
        aspectMode: SlideshowAspectMode = SlideshowAspectMode.AUTO,
        transition: SlideshowTransition = SlideshowTransition.CROSSFADE,
        onProgress: (Float) -> Unit = {},
    ): Result<File> {
        if (imageFiles.isEmpty()) {
            return Result.failure(IOException("No images provided for slideshow"))
        }
        if (imageFiles.size == 1) {
            return composePhotoAndAudioToMp4(
                imageFile = imageFiles.first(),
                sourceAudio = sourceAudio,
                outputMp4 = outputMp4,
                workDir = workDir,
                audioStartMs = audioStartMs,
                durationMs = durationMs,
                onProgress = onProgress,
            )
        }

        val trimmedAudio = File(workDir, "slideshow_music.m4a")
        val silentVideo = File(workDir, "slideshow_video_only.mp4")
        return try {
            onProgress(0.05f)
            trimAudioToM4a(
                sourceAudio = sourceAudio,
                outputM4a = trimmedAudio,
                startMs = audioStartMs,
                durationMs = durationMs,
                onProgress = { p -> onProgress(0.05f + p * 0.25f) },
            ).getOrThrow()

            coroutineContext.ensureActive()
            val actualAudioDurMs = probeFileDurationMs(trimmedAudio)
                .takeIf { it >= 1_000L } ?: durationMs.coerceAtLeast(2_000L)

            encodeSlideshowPhotosToMp4(
                imageFiles = imageFiles,
                outputVideoMp4 = silentVideo,
                durationMs = actualAudioDurMs,
                aspectMode = aspectMode,
                transition = transition,
                onProgress = { p -> onProgress(0.30f + p * 0.58f) },
            ).getOrThrow()

            coroutineContext.ensureActive()
            onProgress(0.90f)
            AudioExtractor.muxVideoAndAudio(silentVideo, trimmedAudio, outputMp4).getOrThrow()
            onProgress(1f)
            Result.success(outputMp4)
        } catch (e: Exception) {
            outputMp4.delete()
            Result.failure(e)
        } finally {
            trimmedAudio.delete()
            silentVideo.delete()
        }
    }

    private suspend fun remuxTrimMp4Audio(
        sourceAudio: File,
        outputM4a: File,
        startUs: Long,
        endUs: Long,
        onProgress: (Float) -> Unit,
    ): Result<File> {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(sourceAudio.absolutePath)
            var audioIdx = -1
            var audioFmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioIdx = i
                    audioFmt = f
                    break
                }
            }
            if (audioIdx == -1 || audioFmt == null) {
                return Result.failure(IOException("No audio track found"))
            }

            extractor.selectTrack(audioIdx)
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            muxer = MediaMuxer(outputM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstTrack = muxer.addTrack(audioFmt)
            muxer.start()

            val maxBuf = runCatching {
                if (audioFmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    maxOf(64 * 1024, audioFmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                } else 128 * 1024
            }.getOrDefault(128 * 1024)

            val buffer = ByteBuffer.allocate(maxBuf)
            val info = MediaCodec.BufferInfo()
            var basePtsUs = -1L
            var lastPtsUs = -1L
            var lastRawPtsUs = -1L
            var written = 0
            val totalSpanUs = (endUs - startUs).coerceAtLeast(1L)

            while (true) {
                coroutineContext.ensureActive()
                if (extractor.sampleTrackIndex < 0) break
                info.offset = 0
                info.size = extractor.readSampleData(buffer, 0)
                if (info.size < 0) break
                val rawPtsUs = extractor.sampleTime
                val ptsUs = if (rawPtsUs < 0L) 0L else rawPtsUs
                if (ptsUs > endUs) break
                lastRawPtsUs = ptsUs
                if (basePtsUs < 0L) basePtsUs = ptsUs
                val shifted = (ptsUs - basePtsUs).coerceAtLeast(0L)
                val safePts = if (lastPtsUs >= 0L && shifted <= lastPtsUs) lastPtsUs + 1L else shifted
                lastPtsUs = safePts
                info.presentationTimeUs = safePts
                info.flags = AudioExtractor.mapExtractorFlagsToBufferFlags(extractor.sampleFlags)
                muxer.writeSampleData(dstTrack, buffer, info)
                written++
                if (written % 32 == 0) {
                    onProgress((safePts.toFloat() / totalSpanUs.toFloat()).coerceIn(0f, 0.98f))
                }
                if (!extractor.advance()) break
            }
            muxer.stop()
            if (written == 0 || lastPtsUs < 200_000L || (startUs > 0L && lastRawPtsUs < startUs - 200_000L)) {
                outputM4a.delete()
                Result.failure(IOException("Start offset is past the end of audio"))
            } else {
                onProgress(1f)
                Result.success(outputM4a)
            }
        } catch (e: Exception) {
            outputM4a.delete()
            Result.failure(e)
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun transcodeTrimAudioToAac(
        sourceAudio: File,
        outputM4a: File,
        startUs: Long,
        endUs: Long,
        onProgress: (Float) -> Unit,
    ): Result<File> {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null

        return try {
            extractor.setDataSource(sourceAudio.absolutePath)
            var audioIdx = -1
            var inputFmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioIdx = i
                    inputFmt = f
                    break
                }
            }
            if (audioIdx == -1 || inputFmt == null) {
                return Result.failure(IOException("No audio track found"))
            }
            extractor.selectTrack(audioIdx)
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val inputMime = inputFmt.getString(MediaFormat.KEY_MIME)!!
            val sampleRate = if (inputFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            val channelCount = if (inputFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            } else 2

            decoder = MediaCodec.createDecoderByType(inputMime).apply {
                configure(inputFmt, null, null, 0)
                start()
            }

            val encFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channelCount).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AAC_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 256 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(encFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            muxer = MediaMuxer(outputM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerTrack = -1
            var muxerStarted = false

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            val timeoutUs = 10_000L
            var extractorEos = false
            var decoderEos = false
            var encoderEos = false
            var pcmSampleRate = sampleRate
            var pcmChannels = if (inputFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else channelCount
            var pcmBytesPerSample = 2
            var downmixBuf = ByteBuffer.allocate(0).order(ByteOrder.LITTLE_ENDIAN)

            var basePcmPtsUs = -1L
            var lastEncPtsUs = -1L
            var idleCount = 0
            val totalSpanUs = (endUs - startUs).coerceAtLeast(1L)

            fun drainEncoder(): Boolean {
                var didWork = false
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, 0L)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            muxerTrack = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        didWork = true
                    } else if (outIdx >= 0) {
                        didWork = true
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isConfig && encInfo.size > 0 && outBuf != null && muxerStarted) {
                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            val safePts = if (lastEncPtsUs >= 0L && encInfo.presentationTimeUs <= lastEncPtsUs) {
                                lastEncPtsUs + 1L
                            } else {
                                encInfo.presentationTimeUs.coerceAtLeast(0L)
                            }
                            lastEncPtsUs = safePts
                            encInfo.presentationTimeUs = safePts
                            muxer.writeSampleData(muxerTrack, outBuf, encInfo)
                            onProgress((safePts.toFloat() / totalSpanUs.toFloat()).coerceIn(0f, 0.98f))
                        }
                        val isEos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        encoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            encoderEos = true
                            break
                        }
                    } else {
                        break
                    }
                }
                return didWork
            }

            while (!encoderEos && idleCount < 2500) {
                coroutineContext.ensureActive()
                var activity = false

                if (!extractorEos) {
                    val inIdx = decoder.dequeueInputBuffer(timeoutUs)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            val sampleTime = extractor.sampleTime
                            if (sampleSize < 0 || sampleTime > endUs + 250_000L) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                extractorEos = true
                            } else {
                                decoder.queueInputBuffer(
                                    inIdx,
                                    0,
                                    sampleSize,
                                    sampleTime.coerceAtLeast(0L),
                                    AudioExtractor.mapExtractorFlagsToBufferFlags(extractor.sampleFlags),
                                )
                                extractor.advance()
                            }
                            activity = true
                        }
                    }
                }

                if (!decoderEos) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, timeoutUs)
                    if (outIdx >= 0) {
                        activity = true
                        val decBuf = decoder.getOutputBuffer(outIdx)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val ptsUs = decInfo.presentationTimeUs
                        val inRange = ptsUs >= startUs && ptsUs <= endUs

                        if (decInfo.size > 0 && decBuf != null && inRange) {
                            if (basePcmPtsUs < 0L) basePcmPtsUs = ptsUs
                            val rebasedPtsUs = (ptsUs - basePcmPtsUs).coerceAtLeast(0L)
                            decBuf.position(decInfo.offset)
                            decBuf.limit(decInfo.offset + decInfo.size)

                            // Downmix >2ch (mis. 5.1) ke stereo bila PCM 16-bit agar suara tidak lambat/rusak
                            val pcmSrc: ByteBuffer
                            val outChannelsForPts: Int
                            if (pcmChannels > 2 && channelCount == 2 && pcmBytesPerSample == 2) {
                                val frameCount = decBuf.remaining() / (pcmChannels * 2)
                                val neededBytes = frameCount * 4
                                if (downmixBuf.capacity() < neededBytes) {
                                    downmixBuf = ByteBuffer.allocate(neededBytes).order(ByteOrder.LITTLE_ENDIAN)
                                }
                                downmixBuf.clear()
                                downmixPcm16ToStereo(decBuf.slice().order(ByteOrder.LITTLE_ENDIAN), pcmChannels, frameCount, downmixBuf)
                                downmixBuf.flip()
                                pcmSrc = downmixBuf
                                outChannelsForPts = 2
                            } else {
                                pcmSrc = decBuf
                                outChannelsForPts = pcmChannels
                            }

                            val bytesPerSec = (pcmSampleRate.toLong() * outChannelsForPts.toLong() * pcmBytesPerSample.toLong())
                                .coerceAtLeast(1L)
                            var remaining = pcmSrc.remaining()
                            var copiedOffsetBytes = 0L
                            var waitLoops = 0

                            while (remaining > 0) {
                                coroutineContext.ensureActive()
                                val encInIdx = encoder.dequeueInputBuffer(timeoutUs)
                                if (encInIdx >= 0) {
                                    waitLoops = 0
                                    val encInBuf = encoder.getInputBuffer(encInIdx)
                                    if (encInBuf != null) {
                                        encInBuf.clear()
                                        val toCopy = minOf(remaining, encInBuf.remaining())
                                        val savedLimit = pcmSrc.limit()
                                        pcmSrc.limit(pcmSrc.position() + toCopy)
                                        encInBuf.put(pcmSrc)
                                        pcmSrc.limit(savedLimit)
                                        val chunkPtsUs = rebasedPtsUs + (copiedOffsetBytes * 1_000_000L) / bytesPerSec
                                        copiedOffsetBytes += toCopy.toLong()
                                        remaining -= toCopy
                                        val flags = if (remaining == 0 && isEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                                        encoder.queueInputBuffer(encInIdx, 0, toCopy, chunkPtsUs, flags)
                                    }
                                } else {
                                    drainEncoder()
                                    if (++waitLoops > 500) {
                                        throw IOException("Audio encoder input timed out")
                                    }
                                }
                            }
                        } else if (isEos || ptsUs > endUs) {
                            var eosSent = false
                            var eosWaitLoops = 0
                            while (!eosSent && eosWaitLoops <= 500) {
                                coroutineContext.ensureActive()
                                val encInIdx = encoder.dequeueInputBuffer(timeoutUs)
                                if (encInIdx >= 0) {
                                    encoder.queueInputBuffer(
                                        encInIdx, 0, 0,
                                        (lastEncPtsUs + 1L).coerceAtLeast(0L),
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                    )
                                    eosSent = true
                                } else {
                                    drainEncoder()
                                    eosWaitLoops++
                                }
                            }
                            decoder.releaseOutputBuffer(outIdx, false)
                            decoderEos = true
                            if (!eosSent) throw IOException("Audio encoder EOS timed out")
                            continue
                        }

                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) decoderEos = true
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFmt = decoder.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            pcmSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            pcmChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmBytesPerSample = when (outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                                AudioFormat.ENCODING_PCM_8BIT -> 1
                                AudioFormat.ENCODING_PCM_FLOAT -> 4
                                else -> 2
                            }
                        }
                        activity = true
                    }
                }

                if (drainEncoder()) activity = true
                idleCount = if (activity) 0 else idleCount + 1
            }

            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            if (encoderEos && lastEncPtsUs >= 100_000L && outputM4a.exists() && outputM4a.length() > 512L) {
                onProgress(1f)
                Result.success(outputM4a)
            } else {
                outputM4a.delete()
                Result.failure(IOException(if (!encoderEos) "Audio transcode did not finish" else "Trimmed audio output is empty"))
            }
        } catch (e: Exception) {
            outputM4a.delete()
            Result.failure(e)
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun encodeSlideshowPhotosToMp4(
        imageFiles: List<File>,
        outputVideoMp4: File,
        durationMs: Long,
        aspectMode: SlideshowAspectMode,
        transition: SlideshowTransition,
        onProgress: (Float) -> Unit,
    ): Result<File> {
        val firstBmp = decodeOrientedBitmap(imageFiles.first(), maxLongEdge = 1080)
            ?: return Result.failure(IOException("Unable to decode first slideshow photo"))
        val firstW = firstBmp.width
        val firstH = firstBmp.height
        firstBmp.recycle()

        val (hdW, hdH) = computeCanvasDimensions(firstW, firstH, aspectMode, highQuality = true)
        val resHd = runSlideshowSurfaceEncode(
            imageFiles = imageFiles,
            outputVideoMp4 = outputVideoMp4,
            durationMs = durationMs,
            videoW = hdW,
            videoH = hdH,
            bitrate = SLIDESHOW_BITRATE_HD,
            transition = transition,
            onProgress = onProgress,
        )
        if (resHd.isSuccess) return resHd

        outputVideoMp4.delete()
        val (sdW, sdH) = computeCanvasDimensions(firstW, firstH, aspectMode, highQuality = false)
        return runSlideshowSurfaceEncode(
            imageFiles = imageFiles,
            outputVideoMp4 = outputVideoMp4,
            durationMs = durationMs,
            videoW = sdW,
            videoH = sdH,
            bitrate = SLIDESHOW_BITRATE_SD,
            transition = transition,
            onProgress = onProgress,
        )
    }

    private suspend fun runSlideshowSurfaceEncode(
        imageFiles: List<File>,
        outputVideoMp4: File,
        durationMs: Long,
        videoW: Int,
        videoH: Int,
        bitrate: Int,
        transition: SlideshowTransition,
        onProgress: (Float) -> Unit,
    ): Result<File> {
        val fps = SLIDESHOW_FPS
        val frameDurationUs = 1_000_000L / fps
        val totalFrames = ((durationMs.coerceAtLeast(1_500L) * fps) / 1000L)
            .toInt()
            .coerceIn(fps, 180 * fps)
        val transitionFrames = if (transition == SlideshowTransition.CROSSFADE) {
            ((SLIDESHOW_TRANSITION_MS * fps) / 1000L).toInt().coerceAtLeast(2)
        } else {
            0
        }
        val maxDecodeEdge = maxOf(videoW, videoH)

        var encoder: MediaCodec? = null
        var inputSurface: android.view.Surface? = null
        var muxer: MediaMuxer? = null

        // Cache hemat RAM: hanya memegang maksimal 2 slide aktif (slide saat ini + slide berikut)
        var cachedIdxA = -1
        var cachedBmpA: Bitmap? = null
        var cachedIdxB = -1
        var cachedBmpB: Bitmap? = null

        fun getSlideBitmap(idx: Int): Bitmap? {
            if (idx == cachedIdxA && cachedBmpA != null) return cachedBmpA
            if (idx == cachedIdxB && cachedBmpB != null) return cachedBmpB
            val decoded = decodeOrientedBitmap(imageFiles[idx], maxLongEdge = maxDecodeEdge) ?: return null
            if (cachedIdxA < idx && cachedIdxB < idx) {
                if (cachedIdxA <= cachedIdxB) {
                    cachedBmpA?.recycle()
                    cachedIdxA = idx
                    cachedBmpA = decoded
                } else {
                    cachedBmpB?.recycle()
                    cachedIdxB = idx
                    cachedBmpB = decoded
                }
            } else {
                cachedBmpB?.recycle()
                cachedIdxB = idx
                cachedBmpB = decoded
            }
            return decoded
        }

        return try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, videoW, videoH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, VIDEO_IFRAME_INTERVAL_SEC)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                } else {
                    setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
                }
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                inputSurface = createInputSurface()
                start()
            }

            muxer = MediaMuxer(outputVideoMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerTrack = -1
            var muxerStarted = false
            val bufferInfo = MediaCodec.BufferInfo()
            var encodedFrames = 0
            val opaquePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val alphaPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val drawRect = Rect()

            fun drain(endOfStream: Boolean) {
                val timeoutUs = if (endOfStream) 10_000L else 0L
                var emptyPolls = 0
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, timeoutUs)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!endOfStream) break
                        emptyPolls++
                        if (emptyPolls > 500) break
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            muxerTrack = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    } else if (outIdx >= 0) {
                        emptyPolls = 0
                        val encodedData = encoder.getOutputBuffer(outIdx)
                        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isConfig && bufferInfo.size > 0 && encodedData != null && muxerStarted) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            bufferInfo.presentationTimeUs = encodedFrames.toLong() * frameDurationUs
                            muxer.writeSampleData(muxerTrack, encodedData, bufferInfo)
                            encodedFrames++
                        }
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        encoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) break
                    }
                }
            }

            val surface = inputSurface ?: throw IOException("Encoder input surface unavailable")
            for (frameIdx in 0 until totalFrames) {
                coroutineContext.ensureActive()
                val plan = computeSlideshowFramePlan(
                    frameIdx = frameIdx,
                    totalFrames = totalFrames,
                    slideCount = imageFiles.size,
                    transitionFrames = transitionFrames,
                )
                val currBmp = getSlideBitmap(plan.currentIndex)
                val nextBmp = plan.nextIndex?.let { getSlideBitmap(it) }

                val canvas: Canvas = surface.lockCanvas(null)
                try {
                    canvas.drawColor(Color.BLACK)
                    val blending = nextBmp != null && plan.nextAlpha > 0.005f
                    val currBounds = currBmp?.let { computeCenterFitBounds(it.width, it.height, videoW, videoH) }
                    val nextBounds = if (blending) {
                        computeCenterFitBounds(nextBmp!!.width, nextBmp.height, videoW, videoH)
                    } else null
                    val sameBounds = currBounds != null && nextBounds != null &&
                        currBounds[0] == nextBounds[0] && currBounds[1] == nextBounds[1] &&
                        currBounds[2] == nextBounds[2] && currBounds[3] == nextBounds[3]

                    if (currBmp != null && currBounds != null) {
                        drawRect.set(currBounds[0], currBounds[1], currBounds[2], currBounds[3])
                        if (blending && !sameBounds) {
                            alphaPaint.alpha = ((1f - plan.nextAlpha) * 255f).roundToInt().coerceIn(0, 255)
                            canvas.drawBitmap(currBmp, null, drawRect, alphaPaint)
                        } else {
                            canvas.drawBitmap(currBmp, null, drawRect, opaquePaint)
                        }
                    }
                    if (blending && nextBmp != null && nextBounds != null) {
                        drawRect.set(nextBounds[0], nextBounds[1], nextBounds[2], nextBounds[3])
                        alphaPaint.alpha = (plan.nextAlpha * 255f).roundToInt().coerceIn(0, 255)
                        canvas.drawBitmap(nextBmp, null, drawRect, alphaPaint)
                    }
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                drain(endOfStream = false)
                if (frameIdx % 6 == 0 || frameIdx == totalFrames - 1) {
                    onProgress((frameIdx + 1).toFloat() / totalFrames.toFloat())
                }
            }

            encoder.signalEndOfInputStream()
            drain(endOfStream = true)

            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            if (outputVideoMp4.exists() && outputVideoMp4.length() > 1024L) {
                Result.success(outputVideoMp4)
            } else {
                outputVideoMp4.delete()
                Result.failure(IOException("Encoded slideshow video is empty"))
            }
        } catch (e: Exception) {
            outputVideoMp4.delete()
            Result.failure(e)
        } finally {
            runCatching { cachedBmpA?.recycle() }
            runCatching { cachedBmpB?.recycle() }
            runCatching { inputSurface?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.release() }
        }
    }

    private suspend fun encodeStaticPhotoToMp4(
        imageFile: File,
        outputVideoMp4: File,
        durationMs: Long,
        onProgress: (Float) -> Unit,
    ): Result<File> {
        val rawBitmap = decodeOrientedBitmap(imageFile, maxLongEdge = 1080)
            ?: return Result.failure(IOException("Unable to decode source photo"))

        return try {
            val res1080 = runSurfaceVideoEncode(
                bitmap = rawBitmap,
                outputVideoMp4 = outputVideoMp4,
                durationMs = durationMs,
                maxLongEdge = 1080,
                bitrate = VIDEO_BITRATE_1080,
                onProgress = onProgress,
            )
            if (res1080.isSuccess) {
                res1080
            } else {
                // Fallback 720p jika encoder perangkat menolak 1080p
                outputVideoMp4.delete()
                runSurfaceVideoEncode(
                    bitmap = rawBitmap,
                    outputVideoMp4 = outputVideoMp4,
                    durationMs = durationMs,
                    maxLongEdge = 720,
                    bitrate = VIDEO_BITRATE_720,
                    onProgress = onProgress,
                )
            }
        } finally {
            rawBitmap.recycle()
        }
    }

    private suspend fun runSurfaceVideoEncode(
        bitmap: Bitmap,
        outputVideoMp4: File,
        durationMs: Long,
        maxLongEdge: Int,
        bitrate: Int,
        onProgress: (Float) -> Unit,
    ): Result<File> {
        val (videoW, videoH) = computeEvenVideoDimensions(bitmap.width, bitmap.height, maxLongEdge)
        val totalFrames = ((durationMs.coerceAtLeast(1_000L) * VIDEO_FPS) / 1000L).toInt().coerceIn(VIDEO_FPS, 60 * 5 * VIDEO_FPS)

        var encoder: MediaCodec? = null
        var inputSurface: android.view.Surface? = null
        var muxer: MediaMuxer? = null

        return try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, videoW, videoH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, VIDEO_IFRAME_INTERVAL_SEC)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                } else {
                    setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
                }
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                inputSurface = createInputSurface()
                start()
            }

            muxer = MediaMuxer(outputVideoMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerTrack = -1
            var muxerStarted = false
            val bufferInfo = MediaCodec.BufferInfo()
            var encodedFrames = 0
            val videoFrameDurationUs = 1_000_000L / VIDEO_FPS
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val dstRect = Rect(0, 0, videoW, videoH)

            fun drain(endOfStream: Boolean) {
                val timeoutUs = if (endOfStream) 10_000L else 0L
                var emptyPolls = 0
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, timeoutUs)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!endOfStream) break
                        emptyPolls++
                        if (emptyPolls > 500) break
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            muxerTrack = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    } else if (outIdx >= 0) {
                        emptyPolls = 0
                        val encodedData = encoder.getOutputBuffer(outIdx)
                        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isConfig && bufferInfo.size > 0 && encodedData != null && muxerStarted) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            bufferInfo.presentationTimeUs = encodedFrames.toLong() * videoFrameDurationUs
                            muxer.writeSampleData(muxerTrack, encodedData, bufferInfo)
                            encodedFrames++
                        }
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        encoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) break
                    }
                }
            }

            val surface = inputSurface ?: throw IOException("Encoder input surface unavailable")
            for (frameIdx in 0 until totalFrames) {
                coroutineContext.ensureActive()
                val canvas: Canvas = surface.lockCanvas(null)
                try {
                    canvas.drawColor(Color.BLACK)
                    canvas.drawBitmap(bitmap, null, dstRect, paint)
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                drain(endOfStream = false)
                if (frameIdx % 5 == 0 || frameIdx == totalFrames - 1) {
                    onProgress((frameIdx + 1).toFloat() / totalFrames.toFloat())
                }
            }

            encoder.signalEndOfInputStream()
            drain(endOfStream = true)

            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            if (outputVideoMp4.exists() && outputVideoMp4.length() > 1024L) {
                Result.success(outputVideoMp4)
            } else {
                outputVideoMp4.delete()
                Result.failure(IOException("Encoded video file is empty"))
            }
        } catch (e: Exception) {
            outputVideoMp4.delete()
            Result.failure(e)
        } finally {
            runCatching { inputSurface?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.release() }
        }
    }

    private fun decodeOrientedBitmap(imageFile: File, maxLongEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        val maxSide = maxOf(rawW, rawH)
        while (maxSide / (sampleSize * 2) >= maxLongEdge) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(imageFile.absolutePath, decodeOpts) ?: return null

        val orientation = runCatching {
            ExifInterface(imageFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return decoded
        }

        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun probeFileDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun downmixPcm16ToStereo(
        src: ByteBuffer,
        srcChannels: Int,
        frameCount: Int,
        dst: ByteBuffer,
    ) {
        for (f in 0 until frameCount) {
            val fl = src.short.toFloat()
            val fr = src.short.toFloat()
            var outL = fl
            var outR = fr
            if (srcChannels >= 6) {
                val fc = src.short.toFloat()
                src.short // skip LFE
                val bl = src.short.toFloat()
                val br = src.short.toFloat()
                outL = fl + 0.707f * fc + 0.5f * bl
                outR = fr + 0.707f * fc + 0.5f * br
                for (c in 6 until srcChannels) src.short
            } else {
                for (c in 2 until srcChannels) src.short
            }
            dst.putShort(outL.roundToInt().coerceIn(-32768, 32767).toShort())
            dst.putShort(outR.roundToInt().coerceIn(-32768, 32767).toShort())
        }
    }

}
