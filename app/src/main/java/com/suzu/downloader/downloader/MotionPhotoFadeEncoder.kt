package com.suzu.downloader.downloader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * Encoder GPU native (OpenGL ES 2.0 + `MediaCodec`, 0 MB library eksternal) untuk mode
 * **Dynamic Photo / Akhiran Foto Statis** pada konversi *Video ➔ Motion Photo*:
 *
 * 1. Memutar klip video pada rentang `[startMs .. startMs + durationMs]` dengan akselerasi GPU.
 * 2. Pada ~500 ms terakhir klip bergerak, melakukan **smoothstep crossfade (dissolve)** langsung
 *    menuju foto statis utama (Key Photo) di fragment shader.
 * 3. Menahan foto statis utama secara tajam selama `holdDurationMs` (`0.5s` / `1s` / `1.5s` / `2s`),
 *    sekaligus memudarkan audio secara halus ke hening agar saat diputar ulang di TikTok, Google
 *    Photos, maupun Suzu Viewer terasa seperti *Dynamic Photo* asli (bukan video loop patah).
 */
object MotionPhotoFadeEncoder {

    const val DEFAULT_FADE_DURATION_MS = 500L
    const val DEFAULT_HOLD_DURATION_MS = 1_000L
    private const val HOLD_FPS = 15
    private const val HOLD_FRAME_STEP_US = 1_000_000L / HOLD_FPS
    private const val FALLBACK_DISSOLVE_FPS = 24
    private const val FALLBACK_DISSOLVE_STEP_US = 1_000_000L / FALLBACK_DISSOLVE_FPS
    private const val VIDEO_BITRATE_1080 = 6_000_000
    private const val VIDEO_BITRATE_720 = 3_500_000
    private const val VIDEO_IFRAME_INTERVAL_SEC = 1
    private const val AAC_BITRATE = 160_000
    private const val EGL_RECORDABLE_ANDROID = 0x3142

    /** Kurva Hermite smoothstep `3t² - 2t³` untuk transisi dissolve yang organik. */
    fun smoothstep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /**
     * Menghitung faktor blend `[0f = 100% video .. 1f = 100% foto statis]` pada stempel waktu
     * relatif [relPtsUs] terhadap panjang klip bergerak [motionDurationUs].
     */
    fun computeFadeBlend(
        relPtsUs: Long,
        motionDurationUs: Long,
        fadeDurationUs: Long,
    ): Float {
        if (fadeDurationUs <= 0L || motionDurationUs <= 0L) return 0f
        val safeFade = minOf(fadeDurationUs, motionDurationUs)
        val fadeStart = (motionDurationUs - safeFade).coerceAtLeast(0L)
        if (relPtsUs <= fadeStart) return 0f
        val progress = (relPtsUs - fadeStart).toFloat() / safeFade.toFloat()
        return smoothstep(progress)
    }

    /**
     * Menghitung gain volume audio `[1f .. 0f]` yang memudar halus ke hening pada akhir klip
     * bergerak sebelum memasuki fase tahan foto statis.
     */
    fun computeAudioFadeGain(
        relPtsUs: Long,
        motionDurationUs: Long,
        fadeDurationUs: Long,
    ): Float {
        if (fadeDurationUs <= 0L || motionDurationUs <= 0L) return 1f
        val safeFade = minOf(fadeDurationUs, motionDurationUs)
        val fadeStart = (motionDurationUs - safeFade).coerceAtLeast(0L)
        if (relPtsUs <= fadeStart) return 1f
        if (relPtsUs >= motionDurationUs) return 0f
        val progress = ((relPtsUs - fadeStart).toFloat() / safeFade.toFloat()).coerceIn(0f, 1f)
        return (1f - progress).coerceIn(0f, 1f)
    }

    /**
     * Menerapkan fade-out linear langsung ke sampel PCM 16-bit signed little-endian agar audio
     * berakhir halus tanpa bunyi klik/pop.
     */
    fun applyPcm16Fade(
        pcmBytes: ByteArray,
        length: Int,
        frameStartPtsUs: Long,
        sampleRate: Int,
        channelCount: Int,
        motionDurationUs: Long,
        fadeDurationUs: Long,
    ) {
        if (length < 2 || sampleRate <= 0 || channelCount <= 0 || fadeDurationUs <= 0L) return
        val bytesPerFrame = channelCount * 2
        val frameCount = length / bytesPerFrame
        if (frameCount <= 0) return

        val safeFade = minOf(fadeDurationUs, motionDurationUs)
        val fadeStart = (motionDurationUs - safeFade).coerceAtLeast(0L)
        val frameEndPtsUs = frameStartPtsUs + (frameCount * 1_000_000L) / sampleRate
        if (frameEndPtsUs <= fadeStart) return

        for (frame in 0 until frameCount) {
            val samplePtsUs = frameStartPtsUs + (frame * 1_000_000L) / sampleRate
            val gain = computeAudioFadeGain(samplePtsUs, motionDurationUs, safeFade)
            if (gain >= 0.999f) continue
            val frameOffset = frame * bytesPerFrame
            for (ch in 0 until channelCount) {
                val idx = frameOffset + ch * 2
                if (idx + 1 >= length) break
                val lo = pcmBytes[idx].toInt() and 0xFF
                val hi = pcmBytes[idx + 1].toInt()
                val sample = (hi shl 8) or lo
                val scaled = (sample * gain).roundToInt().coerceIn(-32768, 32767)
                pcmBytes[idx] = (scaled and 0xFF).toByte()
                pcmBytes[idx + 1] = ((scaled ushr 8) and 0xFF).toByte()
            }
        }
    }

    /**
     * Koordinat UV untuk `GL_TRIANGLE_STRIP` `[BL, BR, TL, TR]` agar frame video mentah (yang
     * sudah dipaksa `KEY_ROTATION = 0` di decoder) diputar searah jarum jam sebesar
     * [rotationDegrees] (`0`/`90`/`180`/`270`) sehingga sejajar 1:1 dengan Key Photo tegak.
     */
    fun computeVideoQuadUvs(rotationDegrees: Int): FloatArray {
        val norm = ((rotationDegrees % 360) + 360) % 360
        return when (norm) {
            90 -> floatArrayOf(
                1f, 0f, // Screen BL -> Raw BR
                1f, 1f, // Screen BR -> Raw TR
                0f, 0f, // Screen TL -> Raw BL
                0f, 1f, // Screen TR -> Raw TL
            )
            180 -> floatArrayOf(
                1f, 1f, // Screen BL -> Raw TR
                0f, 1f, // Screen BR -> Raw TL
                1f, 0f, // Screen TL -> Raw BR
                0f, 0f, // Screen TR -> Raw BL
            )
            270 -> floatArrayOf(
                0f, 1f, // Screen BL -> Raw TL
                0f, 0f, // Screen BR -> Raw BL
                1f, 1f, // Screen TL -> Raw TR
                1f, 0f, // Screen TR -> Raw BR
            )
            else -> floatArrayOf(
                0f, 0f, // Screen BL -> Raw BL
                1f, 0f, // Screen BR -> Raw BR
                0f, 1f, // Screen TL -> Raw TL
                1f, 1f, // Screen TR -> Raw TR
            )
        }
    }

    /**
     * Menghasilkan klip `.mp4` (H.264 + audio AAC fade-out opsional) dengan crossfade halus menuju
     * [coverImageFile] lalu tahan statis selama [holdDurationMs].
     */
    suspend fun encodeVideoWithStillPhotoEnding(
        sourceVideo: File,
        coverImageFile: File,
        outputMp4: File,
        workDir: File,
        startMs: Long,
        durationMs: Long,
        fadeDurationMs: Long = DEFAULT_FADE_DURATION_MS,
        holdDurationMs: Long = DEFAULT_HOLD_DURATION_MS,
        onProgress: (Float) -> Unit = {},
    ): Result<File> {
        val safeStartUs = startMs.coerceAtLeast(0L) * 1000L
        val safeDurUs = durationMs.coerceAtLeast(1_500L) * 1000L
        val safeFadeUs = fadeDurationMs.coerceIn(200L, minOf(1_000L, durationMs / 2L)) * 1000L
        val safeHoldUs = holdDurationMs.coerceIn(300L, 3_000L) * 1000L

        val videoOnlyFile = File(workDir, "motion_fade_video.mp4")
        val fadedAudioFile = File(workDir, "motion_fade_audio.m4a")

        return try {
            onProgress(0.05f)
            val meta = probeVideoMeta(sourceVideo)
                ?: return Result.failure(IOException("Unable to read source video metadata"))

            val actualMotionSpanUs = encodeVideoTrackWithFallback(
                sourceVideo = sourceVideo,
                coverImageFile = coverImageFile,
                outputVideoMp4 = videoOnlyFile,
                meta = meta,
                startUs = safeStartUs,
                clipDurationUs = safeDurUs,
                fadeDurationUs = safeFadeUs,
                holdDurationUs = safeHoldUs,
                onProgress = { p -> onProgress(0.05f + p * 0.72f) },
            ).getOrThrow()

            coroutineContext.ensureActive()
            onProgress(0.80f)

            val hasAudio = AudioExtractor.getAudioTrackInfo(sourceVideo).first != -1
            if (hasAudio && actualMotionSpanUs > 200_000L) {
                val audioOk = transcodeFadeOutAudioToM4a(
                    sourceVideo = sourceVideo,
                    outputM4a = fadedAudioFile,
                    startUs = safeStartUs,
                    motionDurationUs = actualMotionSpanUs,
                    fadeDurationUs = safeFadeUs,
                ).isSuccess && fadedAudioFile.exists() && fadedAudioFile.length() > 512L

                onProgress(0.92f)
                if (audioOk) {
                    val muxRes = AudioExtractor.muxVideoAndAudio(videoOnlyFile, fadedAudioFile, outputMp4)
                    if (muxRes.isSuccess && outputMp4.exists() && outputMp4.length() > 1024L) {
                        onProgress(1f)
                        return Result.success(outputMp4)
                    }
                    outputMp4.delete()
                }
            }

            // Fallback bersih tanpa audio jika video sumber memang bisu atau audio gagal dimux
            videoOnlyFile.copyTo(outputMp4, overwrite = true)
            onProgress(1f)
            Result.success(outputMp4)
        } catch (e: Exception) {
            outputMp4.delete()
            Result.failure(e)
        } finally {
            videoOnlyFile.delete()
            fadedAudioFile.delete()
        }
    }

    private data class SourceVideoMeta(
        val rawWidth: Int,
        val rawHeight: Int,
        val rotationDegrees: Int,
        val durationUs: Long,
    )

    private fun probeVideoMeta(sourceVideo: File): SourceVideoMeta? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(sourceVideo.absolutePath)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            if (w <= 0 || h <= 0) null else SourceVideoMeta(w, h, rot, durMs * 1000L)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private suspend fun encodeVideoTrackWithFallback(
        sourceVideo: File,
        coverImageFile: File,
        outputVideoMp4: File,
        meta: SourceVideoMeta,
        startUs: Long,
        clipDurationUs: Long,
        fadeDurationUs: Long,
        holdDurationUs: Long,
        onProgress: (Float) -> Unit,
    ): Result<Long> {
        val rotNorm = ((meta.rotationDegrees % 360) + 360) % 360
        val displayW = if (rotNorm == 90 || rotNorm == 270) meta.rawHeight else meta.rawWidth
        val displayH = if (rotNorm == 90 || rotNorm == 270) meta.rawWidth else meta.rawHeight

        val (w1080, h1080) = PhotoMusicVideoEncoder.computeEvenVideoDimensions(displayW, displayH, 1080)
        val firstTry = runCatching {
            encodeVideoTrack(
                sourceVideo = sourceVideo,
                coverImageFile = coverImageFile,
                outputVideoMp4 = outputVideoMp4,
                outWidth = w1080,
                outHeight = h1080,
                bitrate = VIDEO_BITRATE_1080,
                rotationDegrees = rotNorm,
                sourceDurationUs = meta.durationUs,
                startUs = startUs,
                clipDurationUs = clipDurationUs,
                fadeDurationUs = fadeDurationUs,
                holdDurationUs = holdDurationUs,
                onProgress = onProgress,
            )
        }
        if (firstTry.isSuccess && outputVideoMp4.exists() && outputVideoMp4.length() > 1024L) {
            return firstTry
        }
        outputVideoMp4.delete()

        val (w720, h720) = PhotoMusicVideoEncoder.computeEvenVideoDimensions(displayW, displayH, 720)
        return runCatching {
            encodeVideoTrack(
                sourceVideo = sourceVideo,
                coverImageFile = coverImageFile,
                outputVideoMp4 = outputVideoMp4,
                outWidth = w720,
                outHeight = h720,
                bitrate = VIDEO_BITRATE_720,
                rotationDegrees = rotNorm,
                sourceDurationUs = meta.durationUs,
                startUs = startUs,
                clipDurationUs = clipDurationUs,
                fadeDurationUs = fadeDurationUs,
                holdDurationUs = holdDurationUs,
                onProgress = onProgress,
            )
        }
    }

    private suspend fun encodeVideoTrack(
        sourceVideo: File,
        coverImageFile: File,
        outputVideoMp4: File,
        outWidth: Int,
        outHeight: Int,
        bitrate: Int,
        rotationDegrees: Int,
        sourceDurationUs: Long,
        startUs: Long,
        clipDurationUs: Long,
        fadeDurationUs: Long,
        holdDurationUs: Long,
        onProgress: (Float) -> Unit,
    ): Long {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var muxerVideoTrack = -1
        var renderer: GlFadeSurfaceRenderer? = null
        var coverBitmap: Bitmap? = null

        try {
            extractor.setDataSource(sourceVideo.absolutePath)
            var videoTrackIdx = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrackIdx = i
                    inputFormat = f
                    break
                }
            }
            if (videoTrackIdx == -1 || inputFormat == null) {
                throw IOException("No video track found in source")
            }
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("Missing video MIME type")

            // Decode Key Photo tegak sesuai dimensi output agar tekstur GPU tajam & ringan
            coverBitmap = decodeScaledCoverBitmap(coverImageFile, outWidth, outHeight)
                ?: throw IOException("Unable to decode cover JPEG")

            val effectiveClipDurUs = if (sourceDurationUs > 0L) {
                minOf(clipDurationUs, (sourceDurationUs - startUs).coerceAtLeast(500_000L))
            } else {
                clipDurationUs
            }
            val endUs = startUs + effectiveClipDurUs
            val totalExpectedUs = (effectiveClipDurUs + holdDurationUs).coerceAtLeast(1L)

            // 1. Siapkan H.264 Hardware Encoder + Input Surface
            val encFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outWidth, outHeight).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, VIDEO_IFRAME_INTERVAL_SEC)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val encoderInputSurface = encoder.createInputSurface()
            encoder.start()

            // 2. Siapkan OpenGL ES 2.0 Surface Renderer (Encoder EGL + Decoder SurfaceTexture)
            renderer = GlFadeSurfaceRenderer(
                encoderSurface = encoderInputSurface,
                coverBitmap = coverBitmap,
                outWidth = outWidth,
                outHeight = outHeight,
                rotationDegrees = rotationDegrees,
            )

            // 3. Siapkan Decoder dengan KEY_ROTATION = 0 agar rotasi selalu konsisten via UV shader
            inputFormat.setInteger(MediaFormat.KEY_ROTATION, 0)
            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, renderer.decoderSurface, null, 0)
            decoder.start()

            extractor.selectTrack(videoTrackIdx)
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            muxer = MediaMuxer(outputVideoMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer.setOrientationHint(0)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()

            fun drainEncoder(endOfStream: Boolean) {
                val enc = encoder ?: return
                if (endOfStream) {
                    enc.signalEndOfInputStream()
                }
                while (true) {
                    val outIdx = enc.dequeueOutputBuffer(encInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerVideoTrack = muxer!!.addTrack(enc.outputFormat)
                                muxer!!.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = enc.getOutputBuffer(outIdx)
                            if (outBuf != null && encInfo.size > 0 &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                                muxerStarted && muxerVideoTrack != -1
                            ) {
                                outBuf.position(encInfo.offset)
                                outBuf.limit(encInfo.offset + encInfo.size)
                                muxer!!.writeSampleData(muxerVideoTrack, outBuf, encInfo)
                            }
                            val eos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            enc.releaseOutputBuffer(outIdx, false)
                            if (eos) break
                        }
                    }
                }
            }

            var extractorDone = false
            var extractorEofReached = false
            var decoderDone = false
            var firstRenderedPtsUs = -1L
            var lastVideoPtsUs = 0L
            var lastBlend = 0f
            var renderedFrames = 0
            var idleCount = 0

            // 4. Loop Decode Video -> Blend GPU -> Encode
            while (!decoderDone && idleCount < 3000) {
                coroutineContext.ensureActive()
                var didWork = false

                if (!extractorDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        if (extractorEofReached) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                            didWork = true
                        } else {
                            val inBuf = decoder.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                inBuf.clear()
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                val sampleTime = extractor.sampleTime
                                if (sampleSize < 0 || (sampleTime >= 0L && sampleTime > endUs + 500_000L)) {
                                    decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    extractorDone = true
                                } else {
                                    val safeTime = if (sampleTime < 0L) 0L else sampleTime
                                    decoder.queueInputBuffer(
                                        inIdx,
                                        0,
                                        sampleSize,
                                        safeTime,
                                        AudioExtractor.mapExtractorFlagsToBufferFlags(extractor.sampleFlags),
                                    )
                                    if (!extractor.advance()) {
                                        extractorEofReached = true
                                    }
                                }
                                didWork = true
                            }
                        }
                    }
                }

                val decStatus = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                when {
                    decStatus == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        // tunggu frame berikutnya
                    }
                    decStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        didWork = true
                    }
                    decStatus >= 0 -> {
                        didWork = true
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val rawPtsUs = decInfo.presentationTimeUs
                        val inWindow = decInfo.size > 0 && rawPtsUs >= startUs - 5_000L && rawPtsUs <= endUs
                        val pastEnd = decInfo.size > 0 && rawPtsUs > endUs

                        if (inWindow) {
                            renderer.prepareWaitForFrame()
                            decoder.releaseOutputBuffer(decStatus, true)
                            if (renderer.awaitNewFrame(2_500L)) {
                                if (firstRenderedPtsUs < 0L) firstRenderedPtsUs = rawPtsUs
                                val shifted = (rawPtsUs - firstRenderedPtsUs).coerceAtLeast(0L)
                                val relPtsUs = if (renderedFrames > 0 && shifted <= lastVideoPtsUs) {
                                    lastVideoPtsUs + 1_000L
                                } else {
                                    shifted
                                }
                                lastVideoPtsUs = relPtsUs
                                renderedFrames++

                                val blend = computeFadeBlend(relPtsUs, effectiveClipDurUs, fadeDurationUs)
                                lastBlend = blend
                                renderer.drawFrame(blend, relPtsUs)
                                drainEncoder(endOfStream = false)

                                if (renderedFrames % 8 == 0) {
                                    onProgress((relPtsUs.toFloat() / totalExpectedUs.toFloat()).coerceIn(0f, 0.85f))
                                }
                            }
                        } else {
                            decoder.releaseOutputBuffer(decStatus, false)
                            if (pastEnd) {
                                decoderDone = true
                            }
                        }

                        if (isEos) {
                            decoderDone = true
                        }
                    }
                }

                drainEncoder(endOfStream = false)
                idleCount = if (didWork) 0 else idleCount + 1
            }

            if (renderedFrames == 0) {
                throw IOException("No video frames decoded for Motion Photo fade")
            }

            var currentPtsUs = lastVideoPtsUs

            // 5. Jika video sumber sedikit lebih pendek dari estimasi sehingga belum selesai fade ke 1.0,
            // tambahkan dissolve halus penutup (~350 ms) dari frame terakhir ke Key Photo
            if (lastBlend < 0.99f) {
                val dissolveFrames = 8
                for (step in 1..dissolveFrames) {
                    coroutineContext.ensureActive()
                    val t = step.toFloat() / dissolveFrames.toFloat()
                    val blend = lastBlend + (1f - lastBlend) * smoothstep(t)
                    currentPtsUs += FALLBACK_DISSOLVE_STEP_US
                    renderer.drawFrame(blend, currentPtsUs)
                    drainEncoder(endOfStream = false)
                }
            }

            val actualMotionEndUs = currentPtsUs

            // 6. Tahan foto statis utama (100% Key Photo) selama holdDurationUs
            val holdFrames = (holdDurationUs / HOLD_FRAME_STEP_US).toInt().coerceAtLeast(4)
            for (i in 1..holdFrames) {
                coroutineContext.ensureActive()
                currentPtsUs += HOLD_FRAME_STEP_US
                renderer.drawFrame(blend = 1f, ptsUs = currentPtsUs)
                drainEncoder(endOfStream = false)
                if (i % 4 == 0) {
                    val holdFrac = i.toFloat() / holdFrames.toFloat()
                    onProgress((0.85f + holdFrac * 0.14f).coerceIn(0.85f, 0.99f))
                }
            }

            drainEncoder(endOfStream = true)
            if (muxerStarted) {
                muxer.stop()
            }
            onProgress(1f)
            return actualMotionEndUs
        } finally {
            runCatching { renderer?.release() }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            runCatching { coverBitmap?.recycle() }
        }
    }

    private fun decodeScaledCoverBitmap(coverFile: File, targetW: Int, targetH: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(coverFile.absolutePath, opts) ?: return null
        val argbRaw = if (raw.config == Bitmap.Config.ARGB_8888) {
            raw
        } else {
            val converted = raw.copy(Bitmap.Config.ARGB_8888, false)
            raw.recycle()
            converted ?: return null
        }
        if (argbRaw.width == targetW && argbRaw.height == targetH) return argbRaw
        val scaled = Bitmap.createScaledBitmap(argbRaw, targetW, targetH, true)
        if (scaled !== argbRaw) argbRaw.recycle()
        return if (scaled.config == Bitmap.Config.ARGB_8888) {
            scaled
        } else {
            val finalArgb = scaled.copy(Bitmap.Config.ARGB_8888, false)
            scaled.recycle()
            finalArgb
        }
    }

    /**
     * Memotong audio pada `[startUs .. startUs + motionDurationUs]` sambil menerapkan fade-out
     * halus pada [fadeDurationUs] terakhir lalu encode ke AAC `.m4a`.
     */
    private suspend fun transcodeFadeOutAudioToM4a(
        sourceVideo: File,
        outputM4a: File,
        startUs: Long,
        motionDurationUs: Long,
        fadeDurationUs: Long,
    ): Result<File> {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null

        return try {
            extractor.setDataSource(sourceVideo.absolutePath)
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
                return Result.failure(IOException("No audio track"))
            }

            val inputMime = inputFmt.getString(MediaFormat.KEY_MIME)
                ?: return Result.failure(IOException("Missing audio MIME"))
            val sampleRate = runCatching { inputFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(44100)
            val channelCount = runCatching { inputFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                .getOrDefault(2).coerceIn(1, 2)

            val endUs = startUs + motionDurationUs
            extractor.selectTrack(audioIdx)
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFmt, null, null, 0)
            decoder.start()

            val encFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channelCount).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AAC_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 256 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(encFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outputM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerTrack = -1
            var muxerStarted = false

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var extractorDone = false
            var extractorEofReached = false
            var decoderDone = false
            var encoderDone = false
            var eosSentToEnc = false
            var basePtsUs = -1L
            var lastEncPtsUs = -1L
            var totalSamplesWritten = 0L
            var idle = 0
            var pcmScratch = ByteArray(16 * 1024)

            fun drainEncoder(): Boolean {
                var worked = false
                while (true) {
                    val outIdx = encoder!!.dequeueOutputBuffer(encInfo, 2_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerTrack = muxer!!.addTrack(encoder!!.outputFormat)
                                muxer!!.start()
                                muxerStarted = true
                            }
                            worked = true
                        }
                        outIdx >= 0 -> {
                            worked = true
                            val outBuf = encoder!!.getOutputBuffer(outIdx)
                            if (outBuf != null && encInfo.size > 0 &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                                muxerStarted && muxerTrack != -1
                            ) {
                                outBuf.position(encInfo.offset)
                                outBuf.limit(encInfo.offset + encInfo.size)
                                val pts = if (lastEncPtsUs >= 0L && encInfo.presentationTimeUs <= lastEncPtsUs) {
                                    lastEncPtsUs + 1L
                                } else {
                                    encInfo.presentationTimeUs.coerceAtLeast(0L)
                                }
                                lastEncPtsUs = pts
                                encInfo.presentationTimeUs = pts
                                muxer!!.writeSampleData(muxerTrack, outBuf, encInfo)
                            }
                            val isEos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            encoder!!.releaseOutputBuffer(outIdx, false)
                            if (isEos) {
                                encoderDone = true
                                break
                            }
                        }
                        else -> break
                    }
                }
                return worked
            }

            fun queueEosToEncoder() {
                if (eosSentToEnc) return
                var tries = 0
                while (!eosSentToEnc && tries < 200) {
                    val encIn = encoder!!.dequeueInputBuffer(5_000L)
                    if (encIn >= 0) {
                        val pts = (totalSamplesWritten * 1_000_000L) / sampleRate
                        encoder!!.queueInputBuffer(encIn, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        eosSentToEnc = true
                    } else {
                        drainEncoder()
                        tries++
                    }
                }
            }

            while (!encoderDone && idle < 2000) {
                coroutineContext.ensureActive()
                var activity = false

                if (!extractorDone) {
                    val inIdx = decoder.dequeueInputBuffer(4_000L)
                    if (inIdx >= 0) {
                        if (extractorEofReached) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                            activity = true
                        } else {
                            val inBuf = decoder.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                inBuf.clear()
                                val sz = extractor.readSampleData(inBuf, 0)
                                val samplePts = extractor.sampleTime
                                if (sz < 0 || (samplePts >= 0L && samplePts > endUs + 200_000L)) {
                                    decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    extractorDone = true
                                } else {
                                    val safeSamplePts = if (samplePts < 0L) 0L else samplePts
                                    decoder.queueInputBuffer(
                                        inIdx,
                                        0,
                                        sz,
                                        safeSamplePts,
                                        AudioExtractor.mapExtractorFlagsToBufferFlags(extractor.sampleFlags),
                                    )
                                    if (!extractor.advance()) extractorEofReached = true
                                }
                                activity = true
                            }
                        }
                    }
                }

                if (!decoderDone) {
                    val decOut = decoder.dequeueOutputBuffer(decInfo, 4_000L)
                    if (decOut >= 0) {
                        activity = true
                        val outBuf = decoder.getOutputBuffer(decOut)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val ptsUs = decInfo.presentationTimeUs

                        if (decInfo.size > 0 && outBuf != null && ptsUs >= startUs - 30_000L && ptsUs <= endUs) {
                            if (basePtsUs < 0L) basePtsUs = ptsUs
                            val pcmLen = decInfo.size
                            if (pcmScratch.size < pcmLen) pcmScratch = ByteArray(pcmLen)
                            outBuf.position(decInfo.offset)
                            outBuf.limit(decInfo.offset + pcmLen)
                            outBuf.get(pcmScratch, 0, pcmLen)

                            val frameStartRelUs = (totalSamplesWritten * 1_000_000L) / sampleRate
                            applyPcm16Fade(
                                pcmBytes = pcmScratch,
                                length = pcmLen,
                                frameStartPtsUs = frameStartRelUs,
                                sampleRate = sampleRate,
                                channelCount = channelCount,
                                motionDurationUs = motionDurationUs,
                                fadeDurationUs = fadeDurationUs,
                            )

                            var offset = 0
                            var remaining = pcmLen
                            while (remaining > 0) {
                                val encIn = encoder.dequeueInputBuffer(5_000L)
                                if (encIn >= 0) {
                                    val encBuf = encoder.getInputBuffer(encIn)
                                    if (encBuf != null) {
                                        encBuf.clear()
                                        val toCopy = minOf(remaining, encBuf.remaining())
                                        encBuf.put(pcmScratch, offset, toCopy)
                                        val feedPtsUs = (totalSamplesWritten * 1_000_000L) / sampleRate
                                        val framesAdded = toCopy / (2 * channelCount)
                                        totalSamplesWritten += framesAdded
                                        offset += toCopy
                                        remaining -= toCopy
                                        encoder.queueInputBuffer(encIn, 0, toCopy, feedPtsUs, 0)
                                    }
                                } else {
                                    drainEncoder()
                                }
                            }
                        }

                        decoder.releaseOutputBuffer(decOut, false)
                        if (isEos || ptsUs > endUs) {
                            decoderDone = true
                            queueEosToEncoder()
                        }
                    } else if (decOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        activity = true
                    }
                }

                if (drainEncoder()) activity = true
                idle = if (activity) 0 else idle + 1
            }

            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            if (!outputM4a.exists() || outputM4a.length() <= 512L) {
                outputM4a.delete()
                Result.failure(IOException("Faded audio output empty"))
            } else {
                Result.success(outputM4a)
            }
        } catch (e: Exception) {
            outputM4a.delete()
            Result.failure(e)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Konteks EGL14 + OpenGL ES 2.0 khusus yang menggambar video (`GL_TEXTURE_EXTERNAL_OES`) dan
     * Key Photo (`GL_TEXTURE_2D`) lewat **2 pass shader terpisah (single-sampler per shader)**
     * dengan alpha-blending `GL_BLEND` agar 100% bebas bug driver Adreno/Mali saat menggabungkan
     * sampler OES + 2D dalam satu fragment shader.
     */
    private class GlFadeSurfaceRenderer(
        encoderSurface: Surface,
        coverBitmap: Bitmap,
        private val outWidth: Int,
        private val outHeight: Int,
        rotationDegrees: Int,
    ) {
        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var videoProgramId: Int = 0
        private var photoProgramId: Int = 0
        private var videoTextureId: Int = 0
        private var photoTextureId: Int = 0

        // Locations untuk Pass 1 (Video OES)
        private var vPosLoc = -1
        private var vTexCoordLoc = -1
        private var vStMatrixLoc = -1
        private var vTexLoc = -1

        // Locations untuk Pass 2 (Key Photo 2D + Alpha)
        private var pPosLoc = -1
        private var pTexCoordLoc = -1
        private var pTexLoc = -1
        private var pAlphaLoc = -1

        private val stMatrix = FloatArray(16)
        private val posBuffer: FloatBuffer
        private val videoUvBuffer: FloatBuffer
        private val photoUvBuffer: FloatBuffer

        private val frameThread = HandlerThread("SuzuMotionFadeGL").apply { start() }
        private val frameSyncLock = Object()
        @Volatile
        private var frameAvailable = false

        val surfaceTexture: SurfaceTexture
        val decoderSurface: Surface

        init {
            val quadPositions = floatArrayOf(
                -1f, -1f, // BL
                1f, -1f,  // BR
                -1f, 1f,  // TL
                1f, 1f,   // TR
            )
            // Bitmap diunggah top-down oleh GLUtils.texImage2D (v=0 adalah baris atas gambar)
            val photoUvs = floatArrayOf(
                0f, 1f, // BL
                1f, 1f, // BR
                0f, 0f, // TL
                1f, 0f, // TR
            )
            val videoUvs = computeVideoQuadUvs(rotationDegrees)

            posBuffer = toFloatBuffer(quadPositions)
            videoUvBuffer = toFloatBuffer(videoUvs)
            photoUvBuffer = toFloatBuffer(photoUvs)

            setupEgl(encoderSurface)
            setupGl(coverBitmap)

            surfaceTexture = SurfaceTexture(videoTextureId)
            surfaceTexture.setOnFrameAvailableListener(
                {
                    synchronized(frameSyncLock) {
                        frameAvailable = true
                        frameSyncLock.notifyAll()
                    }
                },
                Handler(frameThread.looper),
            )
            decoderSurface = Surface(surfaceTexture)
        }

        private fun toFloatBuffer(arr: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(arr.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply {
                    put(arr)
                    position(0)
                }

        private fun setupEgl(encoderSurface: Surface) {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw IOException("Unable to get EGL14 display")
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                throw IOException("Unable to initialize EGL14")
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
            if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, configs.size, numConfigs, 0) ||
                configs[0] == null
            ) {
                throw IOException("Unable to find RGB888+recordable EGL config")
            }

            val ctxAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE,
            )
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) throw IOException("Failed to create EGL2 context")

            val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], encoderSurface, surfaceAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) throw IOException("Failed to create EGL window surface")

            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                throw IOException("eglMakeCurrent failed")
            }
        }

        private fun linkProgram(vertexSrc: String, fragmentSrc: String): Int {
            val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
            val prog = GLES20.glCreateProgram()
            GLES20.glAttachShader(prog, vs)
            GLES20.glAttachShader(prog, fs)
            GLES20.glLinkProgram(prog)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            if (linkStatus[0] != GLES20.GL_TRUE) {
                val log = GLES20.glGetProgramInfoLog(prog)
                GLES20.glDeleteProgram(prog)
                throw IOException("GL link error: $log")
            }
            return prog
        }

        private fun setupGl(coverBitmap: Bitmap) {
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_CULL_FACE)

            videoProgramId = linkProgram(VIDEO_VERTEX_SHADER, VIDEO_FRAGMENT_SHADER)
            vPosLoc = GLES20.glGetAttribLocation(videoProgramId, "aPosition")
            vTexCoordLoc = GLES20.glGetAttribLocation(videoProgramId, "aTexCoord")
            vStMatrixLoc = GLES20.glGetUniformLocation(videoProgramId, "uSTMatrix")
            vTexLoc = GLES20.glGetUniformLocation(videoProgramId, "uTexture")

            photoProgramId = linkProgram(PHOTO_VERTEX_SHADER, PHOTO_FRAGMENT_SHADER)
            pPosLoc = GLES20.glGetAttribLocation(photoProgramId, "aPosition")
            pTexCoordLoc = GLES20.glGetAttribLocation(photoProgramId, "aTexCoord")
            pTexLoc = GLES20.glGetUniformLocation(photoProgramId, "uTexture")
            pAlphaLoc = GLES20.glGetUniformLocation(photoProgramId, "uAlpha")

            val textures = IntArray(2)
            GLES20.glGenTextures(2, textures, 0)
            videoTextureId = textures[0]
            photoTextureId = textures[1]

            // Setup tekstur 0: External OES untuk output MediaCodec decoder
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTextureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)

            // Setup tekstur 1: 2D RGBA untuk Key Photo statis (unbind OES dulu agar bersih di semua GPU)
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, photoTextureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, coverBitmap, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }

        private fun compileShader(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            val compiled = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
            if (compiled[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(shader)
                GLES20.glDeleteShader(shader)
                throw IOException("GL shader compile error: $log")
            }
            return shader
        }

        private fun ensureEglCurrent() {
            if (EGL14.eglGetCurrentContext() != eglContext ||
                EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW) != eglSurface
            ) {
                EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
            }
        }

        fun prepareWaitForFrame() {
            synchronized(frameSyncLock) {
                frameAvailable = false
            }
        }

        fun awaitNewFrame(timeoutMs: Long): Boolean {
            synchronized(frameSyncLock) {
                val deadline = System.currentTimeMillis() + timeoutMs
                while (!frameAvailable) {
                    val waitLeft = deadline - System.currentTimeMillis()
                    if (waitLeft <= 0L) return false
                    try {
                        frameSyncLock.wait(waitLeft)
                    } catch (_: InterruptedException) {
                        return false
                    }
                }
                frameAvailable = false
            }
            ensureEglCurrent()
            surfaceTexture.updateTexImage()
            surfaceTexture.getTransformMatrix(stMatrix)
            return true
        }

        fun drawFrame(blend: Float, ptsUs: Long) {
            ensureEglCurrent()
            val clampedBlend = blend.coerceIn(0f, 1f)

            GLES20.glViewport(0, 0, outWidth, outHeight)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

            // Pass 1: Gambar frame video OES secara penuh (selama belum 100% foto statis)
            if (clampedBlend < 0.999f) {
                GLES20.glDisable(GLES20.GL_BLEND)
                GLES20.glUseProgram(videoProgramId)

                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTextureId)
                GLES20.glUniform1i(vTexLoc, 0)
                GLES20.glUniformMatrix4fv(vStMatrixLoc, 1, false, stMatrix, 0)

                posBuffer.position(0)
                GLES20.glEnableVertexAttribArray(vPosLoc)
                GLES20.glVertexAttribPointer(vPosLoc, 2, GLES20.GL_FLOAT, false, 0, posBuffer)

                videoUvBuffer.position(0)
                GLES20.glEnableVertexAttribArray(vTexCoordLoc)
                GLES20.glVertexAttribPointer(vTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, videoUvBuffer)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                GLES20.glDisableVertexAttribArray(vPosLoc)
                GLES20.glDisableVertexAttribArray(vTexCoordLoc)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
            }

            // Pass 2: Overlay Key Photo 2D dengan alpha = clampedBlend (dissolve mulus ke foto)
            if (clampedBlend > 0.001f) {
                if (clampedBlend < 0.999f) {
                    GLES20.glEnable(GLES20.GL_BLEND)
                    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                } else {
                    GLES20.glDisable(GLES20.GL_BLEND)
                }

                GLES20.glUseProgram(photoProgramId)

                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, photoTextureId)
                GLES20.glUniform1i(pTexLoc, 0)
                GLES20.glUniform1f(pAlphaLoc, clampedBlend)

                posBuffer.position(0)
                GLES20.glEnableVertexAttribArray(pPosLoc)
                GLES20.glVertexAttribPointer(pPosLoc, 2, GLES20.GL_FLOAT, false, 0, posBuffer)

                photoUvBuffer.position(0)
                GLES20.glEnableVertexAttribArray(pTexCoordLoc)
                GLES20.glVertexAttribPointer(pTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, photoUvBuffer)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                GLES20.glDisableVertexAttribArray(pPosLoc)
                GLES20.glDisableVertexAttribArray(pTexCoordLoc)
                GLES20.glDisable(GLES20.GL_BLEND)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            }

            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsUs * 1000L)
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        }

        fun release() {
            runCatching { decoderSurface.release() }
            runCatching { surfaceTexture.release() }
            runCatching { frameThread.quitSafely() }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                runCatching {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                    EGL14.eglTerminate(eglDisplay)
                }
            }
            eglDisplay = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE
        }

        companion object {
            private const val VIDEO_VERTEX_SHADER = """
                uniform mat4 uSTMatrix;
                attribute vec4 aPosition;
                attribute vec4 aTexCoord;
                varying vec2 vTexCoord;
                void main() {
                    gl_Position = aPosition;
                    vTexCoord = (uSTMatrix * aTexCoord).xy;
                }
            """

            private const val VIDEO_FRAGMENT_SHADER = """
                #extension GL_OES_EGL_image_external : require
                precision mediump float;
                uniform samplerExternalOES uTexture;
                varying vec2 vTexCoord;
                void main() {
                    vec4 col = texture2D(uTexture, vTexCoord);
                    gl_FragColor = vec4(col.rgb, 1.0);
                }
            """

            private const val PHOTO_VERTEX_SHADER = """
                attribute vec4 aPosition;
                attribute vec2 aTexCoord;
                varying vec2 vTexCoord;
                void main() {
                    gl_Position = aPosition;
                    vTexCoord = aTexCoord;
                }
            """

            private const val PHOTO_FRAGMENT_SHADER = """
                precision mediump float;
                uniform sampler2D uTexture;
                uniform float uAlpha;
                varying vec2 vTexCoord;
                void main() {
                    vec4 col = texture2D(uTexture, vTexCoord);
                    gl_FragColor = vec4(col.rgb, uAlpha);
                }
            """
        }
    }
}
