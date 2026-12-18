package com.suzu.downloader.downloader

import android.graphics.Bitmap
import android.graphics.Matrix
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
import android.util.Log
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/**
 * Encoder GPU (MediaCodec Decoder -> OpenGL ES 2.0 Dual-Texture Shader -> MediaCodec H.264 Encoder)
 * untuk "memanggang" (bake) efek transisi akhir ala iPhone Live Photo / Motion Photo flagship
 * langsung ke dalam klip `.mp4`:
 *
 * - Pada 380–450 ms terakhir klip, video diberi efek blur halus (Gaussian 9-tap berbentuk kurva lonceng)
 *   dan di-blend langsung menuju `uCoverTexture` (`GL_TEXTURE1`) menggunakan `mix(blurredVideo, coverColor, t)`.
 * - `gl_FragColor.a` selalu `1.0`, dan `GL_TEXTURE1` wajib memakai `GL_LINEAR` + `GL_CLAMP_TO_EDGE`
 *   sehingga tekstur NPOT (mis. 1080x1920) tidak pernah dianggap incomplete/hitam oleh OpenGL ES 2.0.
 * - Menambahkan beberapa frame penahan (hold frames) pada `uProgress = 1.0` di akhir klip
 *   sehingga frame terakhir MP4 identik dengan `cover.jpg` statis.
 */
object MotionPhotoLiveTransitionEncoder {

    private const val TAG = "MotionLiveEncoder"
    private const val EGL_RECORDABLE_ANDROID = 0x3142
    private const val DEFAULT_TRANSITION_DURATION_US = 420_000L
    private const val HOLD_FRAMES_COUNT = 4
    private const val MAX_ENCODE_DIM = 1920
    private const val CODEC_TIMEOUT_US = 10_000L

    data class EncodeResult(
        val success: Boolean,
        val actualStartUs: Long = 0L,
        val encodedDurationUs: Long = 0L,
    )

    /**
     * Menghitung progres transisi `[0.0 .. 1.0]` pada posisi `relPtsUs` terhadap durasi total klip.
     */
    fun computeTransitionProgress(
        relPtsUs: Long,
        clipDurationUs: Long,
        transitionDurationUs: Long = DEFAULT_TRANSITION_DURATION_US,
    ): Float {
        if (clipDurationUs <= 0L) return 0f
        val effTransUs = transitionDurationUs.coerceIn(150_000L, (clipDurationUs / 2L).coerceAtLeast(150_000L))
        val transStartUs = (clipDurationUs - effTransUs).coerceAtLeast(0L)
        if (relPtsUs <= transStartUs) return 0f
        return ((relPtsUs - transStartUs).toFloat() / effTransUs.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Menghitung sudut rotasi balik agar Bitmap cover (yang sudah berorientasi upright display)
     * sejajar dengan frame mentah decoder sebelum `MediaMuxer.setOrientationHint`.
     */
    internal fun computeInverseCoverRotationDegrees(
        videoRotationDegrees: Int,
        coverWidth: Int,
        coverHeight: Int,
        rawVideoWidth: Int,
        rawVideoHeight: Int,
    ): Int {
        val normRot = ((videoRotationDegrees % 360) + 360) % 360
        if (normRot == 0) return 0
        if (normRot == 180) return 180
        val coverIsLandscape = coverWidth > coverHeight
        val rawIsLandscape = rawVideoWidth > rawVideoHeight
        // Jika dimensi sama (mis. persegi) atau orientasi cover berbeda dengan raw (normal pada Android retriever),
        // putar balik sebesar (360 - normRot) agar cocok 1:1 dengan buffer decoder mentah.
        return if (coverWidth == coverHeight || coverIsLandscape != rawIsLandscape) {
            (360 - normRot) % 360
        } else {
            0
        }
    }

    /**
     * Menghitung dimensi encode genap dengan batas maksimum [maxDim] sambil mempertahankan rasio aspek.
     */
    internal fun computeEvenEncodeDimensions(rawW: Int, rawH: Int, maxDim: Int = MAX_ENCODE_DIM): Pair<Int, Int> {
        val safeW = rawW.coerceAtLeast(16)
        val safeH = rawH.coerceAtLeast(16)
        val maxSide = maxOf(safeW, safeH)
        val scale = if (maxSide > maxDim) maxDim.toFloat() / maxSide.toFloat() else 1f
        val w = ((safeW * scale).roundToInt() and -2).coerceAtLeast(16)
        val h = ((safeH * scale).roundToInt() and -2).coerceAtLeast(16)
        return w to h
    }

    fun encodeWithCoverTransition(
        sourceVideo: File,
        coverBitmapDisplay: Bitmap,
        outputMp4: File,
        startUs: Long,
        endUs: Long,
        transitionDurationUs: Long = DEFAULT_TRANSITION_DURATION_US,
        onProgress: (Float) -> Unit = {},
    ): EncodeResult {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var eglSurface: EglInputSurface? = null
        var glRenderer: LiveTransitionGlRenderer? = null
        var surfaceTexture: SurfaceTexture? = null
        var decoderSurface: Surface? = null
        var frameThread: HandlerThread? = null
        var alignedCoverBitmap: Bitmap? = null

        try {
            videoExtractor.setDataSource(sourceVideo.absolutePath)
            var videoTrackIdx = -1
            var videoFormat: MediaFormat? = null
            var audioTrackIdx = -1
            var audioFormat: MediaFormat? = null

            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (videoTrackIdx < 0 && mime.startsWith("video/")) {
                    videoTrackIdx = i
                    videoFormat = fmt
                } else if (audioTrackIdx < 0 && mime.startsWith("audio/") && AudioExtractor.isSupportedMp4AudioMime(mime)) {
                    audioTrackIdx = i
                    audioFormat = fmt
                }
            }
            if (videoTrackIdx < 0 || videoFormat == null) {
                return EncodeResult(false)
            }
            videoExtractor.selectTrack(videoTrackIdx)

            val rawW = videoFormat.getInteger(MediaFormat.KEY_WIDTH)
            val rawH = videoFormat.getInteger(MediaFormat.KEY_HEIGHT)
            val srcDurationUs = if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) {
                videoFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val videoRotation = resolveVideoRotation(sourceVideo, videoFormat)
            val fps = runCatching {
                if (videoFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    videoFormat.getInteger(MediaFormat.KEY_FRAME_RATE)
                } else 30
            }.getOrDefault(30).coerceIn(15, 60)

            val (encW, encH) = computeEvenEncodeDimensions(rawW, rawH)
            val bitrate = (encW.toLong() * encH.toLong() * 6L).coerceIn(2_500_000L, 14_000_000L).toInt()
            val safeStartUs = startUs.coerceAtLeast(0L)
            val safeEndUs = when {
                endUs > safeStartUs + 300_000L -> if (srcDurationUs > 0L) minOf(endUs, srcDurationUs) else endUs
                srcDurationUs > safeStartUs + 300_000L -> srcDurationUs
                else -> safeStartUs + 3_000_000L
            }
            val expectedSpanUs = (safeEndUs - safeStartUs).coerceAtLeast(500_000L)

            // Siapkan cover bitmap agar rotasi, ukuran, & format ARGB_8888 100% cocok dengan frame decoder
            alignedCoverBitmap = prepareAlignedCoverBitmap(
                coverDisplay = coverBitmapDisplay,
                videoRotation = videoRotation,
                rawW = rawW,
                rawH = rawH,
                targetW = encW,
                targetH = encH,
            )

            // 1. Konfigurasi H.264 Hardware Encoder
            val encFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val encoderInputSurface = encoder.createInputSurface()
            encoder.start()

            // 2. Buat EGL Context di thread aktif SEBELUM upload tekstur & kompilasi shader!
            eglSurface = EglInputSurface(encoderInputSurface)
            eglSurface.makeCurrent()

            glRenderer = LiveTransitionGlRenderer(alignedCoverBitmap)
            val videoTexId = glRenderer.videoTextureId

            // 3. Siapkan SurfaceTexture + HandlerThread khusus agar OnFrameAvailable tidak pernah deadlock
            frameThread = HandlerThread("SuzuMotionGlFrame").apply { start() }
            val frameHandler = Handler(frameThread.looper)
            val frameSync = FrameSyncObject()
            surfaceTexture = SurfaceTexture(videoTexId).apply {
                setDefaultBufferSize(encW, encH)
                setOnFrameAvailableListener({ frameSync.onFrameAvailable() }, frameHandler)
            }
            decoderSurface = Surface(surfaceTexture)

            // 4. Konfigurasi Video Decoder menuju SurfaceTexture
            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME) ?: return EncodeResult(false)
            decoder = MediaCodec.createDecoderByType(videoMime)
            decoder.configure(videoFormat, decoderSurface, null, 0)
            decoder.start()

            // 5. Siapkan MediaMuxer + Audio Extractor opsional
            muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (videoRotation in setOf(0, 90, 180, 270)) {
                muxer.setOrientationHint(videoRotation)
            }
            var muxerAudioTrack = -1
            if (audioTrackIdx >= 0 && audioFormat != null) {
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
            var lastRenderedRelPtsUs = 0L
            var renderedFrames = 0

            fun drainEncoder(endOfStream: Boolean) {
                val enc = encoder ?: return
                val mx = muxer ?: return
                if (endOfStream) {
                    enc.signalEndOfInputStream()
                }
                val eosDeadlineMs = if (endOfStream) System.currentTimeMillis() + 4000L else 0L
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
                            if (outBuf != null && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0 && muxerStarted) {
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
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = videoExtractor.readSampleData(inBuf, 0)
                        val sampleTime = videoExtractor.sampleTime
                        if (sampleSize < 0 || sampleTime > safeEndUs + 250_000L) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTime.coerceAtLeast(0L), 0)
                            videoExtractor.advance()
                        }
                    }
                }

                val outIdx = decoder.dequeueOutputBuffer(decInfo, CODEC_TIMEOUT_US)
                if (outIdx >= 0) {
                    val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val ptsUs = decInfo.presentationTimeUs
                    val shouldRender = decInfo.size > 0 && ptsUs >= safeStartUs && ptsUs <= safeEndUs

                    if (shouldRender) {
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
                            val dynamicSpanUs = (safeEndUs - firstRenderedPtsUs).coerceAtLeast(500_000L)
                            val progress = computeTransitionProgress(
                                relPtsUs = relPtsUs,
                                clipDurationUs = dynamicSpanUs,
                                transitionDurationUs = transitionDurationUs,
                            )

                            glRenderer.drawFrame(stMatrix, progress, encW, encH)
                            eglSurface.setPresentationTime(relPtsUs * 1000L)
                            eglSurface.swapBuffers()

                            lastRenderedRelPtsUs = relPtsUs
                            renderedFrames++
                            onProgress((relPtsUs.toFloat() / expectedSpanUs.toFloat()).coerceIn(0f, 0.88f))
                            drainEncoder(endOfStream = false)
                        }
                    } else {
                        decoder.releaseOutputBuffer(outIdx, false)
                    }

                    if (isEos || ptsUs >= safeEndUs) {
                        decoderDone = true
                    }
                } else {
                    drainEncoder(endOfStream = false)
                }
            }

            if (renderedFrames == 0) {
                return EncodeResult(false)
            }

            // Render beberapa hold-frame cover statis (uProgress = 1.0f) di ujung klip agar
            // frame terakhir MP4 100% tajam dan identik dengan cover.jpg!
            val frameStepUs = (1_000_000L / fps).coerceIn(16_667L, 50_000L)
            for (h in 1..HOLD_FRAMES_COUNT) {
                val holdPtsUs = lastRenderedRelPtsUs + (h * frameStepUs)
                glRenderer.drawFrame(stMatrix, 1.0f, encW, encH)
                eglSurface.setPresentationTime(holdPtsUs * 1000L)
                eglSurface.swapBuffers()
                drainEncoder(endOfStream = false)
            }
            val finalVideoDurationUs = lastRenderedRelPtsUs + (HOLD_FRAMES_COUNT * frameStepUs)

            if (!encoderDone) {
                drainEncoder(endOfStream = true)
            }
            onProgress(0.94f)

            // 6. Salin trek audio lossless pada rentang yang sama
            val actualStart = firstRenderedPtsUs ?: safeStartUs
            if (muxerStarted && muxerAudioTrack >= 0) {
                copyAudioTrackLossless(
                    audioExtractor = audioExtractor,
                    muxer = muxer,
                    muxerAudioTrack = muxerAudioTrack,
                    startUs = actualStart,
                    endUs = actualStart + finalVideoDurationUs,
                )
            }

            if (muxerStarted) {
                muxer.stop()
            }
            onProgress(1f)

            val ok = muxerStarted && outputMp4.exists() && outputMp4.length() > 1024L
            return EncodeResult(
                success = ok,
                actualStartUs = actualStart,
                encodedDurationUs = finalVideoDurationUs,
            )
        } catch (e: Exception) {
            Log.w(TAG, "GPU Live Photo transition encode gagal, fallback ke lossless: ${e.message}")
            runCatching { outputMp4.delete() }
            return EncodeResult(false)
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
            runCatching { alignedCoverBitmap?.recycle() }
        }
    }

    private fun copyAudioTrackLossless(
        audioExtractor: MediaExtractor,
        muxer: MediaMuxer,
        muxerAudioTrack: Int,
        startUs: Long,
        endUs: Long,
    ) {
        try {
            if (startUs > 0L) {
                audioExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }
            val buf = ByteBuffer.allocate(256 * 1024)
            val info = MediaCodec.BufferInfo()
            var lastWrittenPts = -1L
            while (true) {
                val size = audioExtractor.readSampleData(buf, 0)
                if (size < 0) break
                val rawPts = audioExtractor.sampleTime
                if (rawPts > endUs) break
                if (rawPts >= startUs) {
                    val shifted = (rawPts - startUs).coerceAtLeast(0L)
                    val monoPts = if (shifted <= lastWrittenPts) lastWrittenPts + 1L else shifted
                    lastWrittenPts = monoPts
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = monoPts
                    info.flags = AudioExtractor.mapExtractorFlagsToBufferFlags(audioExtractor.sampleFlags)
                    muxer.writeSampleData(muxerAudioTrack, buf, info)
                }
                if (!audioExtractor.advance()) break
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menyalin audio lossless ke klip Live Photo: ${e.message}")
        }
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

    private fun prepareAlignedCoverBitmap(
        coverDisplay: Bitmap,
        videoRotation: Int,
        rawW: Int,
        rawH: Int,
        targetW: Int,
        targetH: Int,
    ): Bitmap {
        val invRot = computeInverseCoverRotationDegrees(
            videoRotationDegrees = videoRotation,
            coverWidth = coverDisplay.width,
            coverHeight = coverDisplay.height,
            rawVideoWidth = rawW,
            rawVideoHeight = rawH,
        )
        val rotated = if (invRot != 0) {
            val matrix = Matrix().apply { postRotate(invRot.toFloat()) }
            Bitmap.createBitmap(coverDisplay, 0, 0, coverDisplay.width, coverDisplay.height, matrix, true)
        } else {
            coverDisplay
        }
        val scaled = if (rotated.width != targetW || rotated.height != targetH) {
            Bitmap.createScaledBitmap(rotated, targetW, targetH, true).also {
                if (rotated !== coverDisplay) rotated.recycle()
            }
        } else {
            rotated
        }
        return if (scaled.config == Bitmap.Config.ARGB_8888 && scaled !== coverDisplay) {
            scaled
        } else {
            val copy = scaled.copy(Bitmap.Config.ARGB_8888, false)
            if (scaled !== coverDisplay) scaled.recycle()
            copy
        }
    }

    private class FrameSyncObject {
        private val lock = Object()
        private var available = false

        fun reset() {
            synchronized(lock) {
                available = false
            }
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

    private class LiveTransitionGlRenderer(coverBitmapArgb: Bitmap) {
        val videoTextureId: Int
        private val coverTextureId: Int
        private val program: Int
        private val aPositionLoc: Int
        private val aTexCoordLoc: Int
        private val uSTMatrixLoc: Int
        private val uVideoTexLoc: Int
        private val uCoverTexLoc: Int
        private val uProgressLoc: Int
        private val uTexelSizeLoc: Int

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
            uCoverTexLoc = GLES20.glGetUniformLocation(program, "uCoverTexture")
            uProgressLoc = GLES20.glGetUniformLocation(program, "uProgress")
            uTexelSizeLoc = GLES20.glGetUniformLocation(program, "uTexelSize")

            val textures = IntArray(2)
            GLES20.glGenTextures(2, textures, 0)
            videoTextureId = textures[0]
            coverTextureId = textures[1]

            // GL_TEXTURE0: Video stream dari SurfaceTexture (samplerExternalOES)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTextureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            // GL_TEXTURE1: Cover frame statis (sampler2D) — WAJIB GL_LINEAR + GL_CLAMP_TO_EDGE agar NPOT tidak pernah hitam!
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, coverTextureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, coverBitmapArgb, 0)

            val glErr = GLES20.glGetError()
            if (glErr != GLES20.GL_NO_ERROR) {
                throw RuntimeException("OpenGL error uploading cover texture: 0x${Integer.toHexString(glErr)}")
            }
        }

        fun drawFrame(stMatrix: FloatArray, progress: Float, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(program)

            // Bind kedua tekstur secara eksplisit di tiap frame
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTextureId)
            GLES20.glUniform1i(uVideoTexLoc, 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, coverTextureId)
            GLES20.glUniform1i(uCoverTexLoc, 1)

            GLES20.glUniformMatrix4fv(uSTMatrixLoc, 1, false, stMatrix, 0)
            GLES20.glUniform1f(uProgressLoc, progress.coerceIn(0f, 1f))
            GLES20.glUniform2f(uTexelSizeLoc, 1f / width.coerceAtLeast(1), 1f / height.coerceAtLeast(1))

            quadVertices.position(0)
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 4 * 4, quadVertices)
            GLES20.glEnableVertexAttribArray(aPositionLoc)

            quadVertices.position(2)
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 4 * 4, quadVertices)
            GLES20.glEnableVertexAttribArray(aTexCoordLoc)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        fun release() {
            GLES20.glDeleteTextures(2, intArrayOf(videoTextureId, coverTextureId), 0)
            GLES20.glDeleteProgram(program)
        }

        companion object {
            // (x, y, u, v) fullscreen triangle strip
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
                varying vec2 vVideoTexCoord;
                varying vec2 vCoverTexCoord;
                void main() {
                    gl_Position = aPosition;
                    vVideoTexCoord = (uSTMatrix * vec4(aTexCoord.x, aTexCoord.y, 0.0, 1.0)).xy;
                    vCoverTexCoord = vec2(aTexCoord.x, 1.0 - aTexCoord.y);
                }
            """

            private const val FRAGMENT_SHADER = """
                #extension GL_OES_EGL_image_external : require
                precision mediump float;
                uniform samplerExternalOES uVideoTexture;
                uniform sampler2D uCoverTexture;
                uniform float uProgress;
                uniform vec2 uTexelSize;
                varying vec2 vVideoTexCoord;
                varying vec2 vCoverTexCoord;
                void main() {
                    vec4 coverColor = texture2D(uCoverTexture, vCoverTexCoord);
                    if (uProgress <= 0.001) {
                        gl_FragColor = vec4(texture2D(uVideoTexture, vVideoTexCoord).rgb, 1.0);
                        return;
                    }
                    if (uProgress >= 0.999) {
                        gl_FragColor = vec4(coverColor.rgb, 1.0);
                        return;
                    }
                    float t = uProgress * uProgress * (3.0 - 2.0 * uProgress);
                    float blurRadius = sin(t * 3.14159265) * 4.5;
                    vec2 stepUv = uTexelSize * blurRadius;

                    vec3 vid = texture2D(uVideoTexture, vVideoTexCoord).rgb * 0.25;
                    vid += texture2D(uVideoTexture, vVideoTexCoord + vec2(stepUv.x, 0.0)).rgb * 0.125;
                    vid += texture2D(uVideoTexture, vVideoTexCoord - vec2(stepUv.x, 0.0)).rgb * 0.125;
                    vid += texture2D(uVideoTexture, vVideoTexCoord + vec2(0.0, stepUv.y)).rgb * 0.125;
                    vid += texture2D(uVideoTexture, vVideoTexCoord - vec2(0.0, stepUv.y)).rgb * 0.125;
                    vid += texture2D(uVideoTexture, vVideoTexCoord + vec2(stepUv.x, stepUv.y)).rgb * 0.0625;
                    vid += texture2D(uVideoTexture, vVideoTexCoord + vec2(-stepUv.x, stepUv.y)).rgb * 0.0625;
                    vid += texture2D(uVideoTexture, vVideoTexCoord + vec2(stepUv.x, -stepUv.y)).rgb * 0.0625;
                    vid += texture2D(uVideoTexture, vVideoTexCoord + vec2(-stepUv.x, -stepUv.y)).rgb * 0.0625;

                    vec3 blended = mix(vid, coverColor.rgb, t);
                    gl_FragColor = vec4(blended, 1.0);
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
