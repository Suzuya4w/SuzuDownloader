package com.suzu.downloader.downloader

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import android.media.MediaMetadataRetriever
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Komponen native Android untuk mengekstraksi track audio dan menggabungkan video DASH + audio.
 * Dilengkapi dengan transkoder ringan native (MediaCodec) dan proteksi fallback untuk menangani
 * format non-AAC (seperti Opus / Vorbis dari stream WebM YouTube DASH) ke AAC standar MP4 tanpa library eksternal (0 KB overhead).
 */
object AudioExtractor {

    /**
     * Memetakan bitmask flag sampel dari [MediaExtractor] (`SAMPLE_FLAG_*`) ke flag
     * [MediaCodec.BufferInfo] (`BUFFER_FLAG_*`) yang valid untuk [MediaMuxer].
     */
    fun mapExtractorFlagsToBufferFlags(sampleFlags: Int): Int {
        var flags = 0
        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
        }
        return flags
    }

    /**
     * Memeriksa apakah MIME audio merupakan stream Opus.
     */
    fun isOpusMime(mime: String?): Boolean {
        if (mime.isNullOrBlank()) return false
        val lower = mime.lowercase()
        return lower == "audio/opus" || lower == "audio/x-opus"
    }

    /**
     * Memeriksa apakah nama file target merupakan kontainer Ogg/Opus (.ogg / .opus).
     */
    fun isOggOpusTarget(fileName: String?): Boolean {
        if (fileName.isNullOrBlank()) return false
        val lower = fileName.lowercase()
        return lower.endsWith(".ogg") || lower.endsWith(".opus")
    }

    /**
     * Memeriksa apakah remux langsung lossless Opus -> Ogg (tanpa transkode AAC) didukung.
     */
    fun canRemuxOpusToOgg(
        audioMime: String?,
        targetFileName: String?,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean {
        return sdkInt >= Build.VERSION_CODES.Q &&
            isOpusMime(audioMime) &&
            isOggOpusTarget(targetFileName)
    }

    /**
     * Memeriksa apakah MIME audio didukung secara langsung oleh MediaMuxer container MPEG-4 native Android.
     */
    fun isSupportedMp4AudioMime(mime: String?): Boolean {
        if (mime.isNullOrBlank()) return false
        val lower = mime.lowercase()
        return lower == MediaFormat.MIMETYPE_AUDIO_AAC ||
                lower == "audio/aac" ||
                lower == MediaFormat.MIMETYPE_AUDIO_AMR_NB ||
                lower == MediaFormat.MIMETYPE_AUDIO_AMR_WB
    }

    /**
     * Membaca informasi track audio dari file media secara cepat tanpa membuka stream video.
     */
    fun getAudioTrackInfo(file: File): Pair<Int, MediaFormat?> {
        val ext = MediaExtractor()
        return try {
            ext.setDataSource(file.absolutePath)
            var trackIdx = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until ext.trackCount) {
                val format = ext.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIdx = i
                    trackFormat = format
                    break
                }
            }
            trackIdx to trackFormat
        } catch (_: Exception) {
            -1 to null
        } finally {
            try { ext.release() } catch (_: Exception) {}
        }
    }

    /**
     * Melakukan transkoding track audio non-AAC (misalnya Opus atau Vorbis dari stream WebM YouTube)
     * menjadi AAC (M4A) murni menggunakan MediaCodec decoder + encoder native Android.
     * Tidak membutuhkan library eksternal (0 KB overhead).
     */
    fun transcodeAudioToAac(sourceAudio: File, outputAacFile: File): Result<File> {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        return try {
            extractor.setDataSource(sourceAudio.absolutePath)
            var audioTrackIdx = -1
            var inputFormat: MediaFormat? = null
            var inputMime = ""

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    inputFormat = format
                    inputMime = mime
                    break
                }
            }

            if (audioTrackIdx == -1 || inputFormat == null) {
                return Result.failure(IOException(AppStrings.get(R.string.err_audio_no_track_transcode, "No audio track found to transcode.")))
            }

            extractor.selectTrack(audioTrackIdx)

            val inputSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 48000
            val inputChannelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2

            // Opus di Android MediaCodec selalu didekode ke 48 kHz PCM
            val targetSampleRate = if (inputMime.contains("opus", ignoreCase = true)) {
                48000
            } else if (inputSampleRate > 0) {
                inputSampleRate
            } else {
                44100
            }
            val targetChannels = inputChannelCount.coerceIn(1, 2)

            // 1. Inisialisasi Decoder sesuai format sumber (Opus, Vorbis, dll)
            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            // 2. Inisialisasi Encoder AAC (audio/mp4a-latm) standar Android
            val aacFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                targetSampleRate,
                targetChannels
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            // 3. Inisialisasi Muxer MPEG-4
            muxer = MediaMuxer(outputAacFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerTrackIndex = -1

            val timeoutUs = 2500L
            val bufferInfo = MediaCodec.BufferInfo()
            var extractorSawEos = false
            var decoderSawEos = false
            var encoderSawEos = false
            var idleCount = 0
            val maxIdleIterations = 4000 // Watchdog ~10 detik jika tidak ada aktivitas

            fun drainEncoder(): Boolean {
                val enc = encoder ?: return false
                val mux = muxer ?: return false
                var didWork = false
                while (true) {
                    val encoderStatus = enc.dequeueOutputBuffer(bufferInfo, timeoutUs)
                    if (encoderStatus >= 0) {
                        didWork = true
                        val encodedBuffer = enc.getOutputBuffer(encoderStatus)
                        if (encodedBuffer != null) {
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                bufferInfo.size = 0
                            }
                            if (bufferInfo.size > 0 && muxerStarted) {
                                encodedBuffer.position(bufferInfo.offset)
                                encodedBuffer.limit(bufferInfo.offset + bufferInfo.size)
                                mux.writeSampleData(muxerTrackIndex, encodedBuffer, bufferInfo)
                            }
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderSawEos = true
                            }
                        }
                        enc.releaseOutputBuffer(encoderStatus, false)
                    } else if (encoderStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        didWork = true
                        if (!muxerStarted) {
                            val newFormat = enc.outputFormat
                            muxerTrackIndex = mux.addTrack(newFormat)
                            mux.start()
                            muxerStarted = true
                        }
                    } else {
                        break
                    }
                }
                return didWork
            }

            while (!encoderSawEos && idleCount < maxIdleIterations) {
                var activity = false

                // A. Baca sampel dari Extractor dan masukkan ke Decoder
                if (!extractorSawEos) {
                    val inIdx = decoder.dequeueInputBuffer(timeoutUs)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(
                                    inIdx, 0, 0, 0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                extractorSawEos = true
                            } else {
                                decoder.queueInputBuffer(
                                    inIdx, 0, sampleSize,
                                    extractor.sampleTime.coerceAtLeast(0L),
                                    mapExtractorFlagsToBufferFlags(extractor.sampleFlags)
                                )
                                extractor.advance()
                            }
                            activity = true
                        }
                    }
                }

                // B. Ambil PCM hasil decoding dari Decoder dan masukkan ke Encoder
                if (!decoderSawEos) {
                    val decStatus = decoder.dequeueOutputBuffer(bufferInfo, timeoutUs)
                    if (decStatus >= 0) {
                        activity = true
                        val decodedBuf = decoder.getOutputBuffer(decStatus)
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                        if (bufferInfo.size > 0 && decodedBuf != null) {
                            var bytesLeft = bufferInfo.size
                            decodedBuf.position(bufferInfo.offset)
                            decodedBuf.limit(bufferInfo.offset + bufferInfo.size)

                            while (bytesLeft > 0) {
                                val encInIdx = encoder.dequeueInputBuffer(timeoutUs)
                                if (encInIdx >= 0) {
                                    val encInBuf = encoder.getInputBuffer(encInIdx)
                                    if (encInBuf != null) {
                                        encInBuf.clear()
                                        val toCopy = minOf(bytesLeft, encInBuf.remaining())
                                        val oldLimit = decodedBuf.limit()
                                        decodedBuf.limit(decodedBuf.position() + toCopy)
                                        encInBuf.put(decodedBuf)
                                        decodedBuf.limit(oldLimit)

                                        bytesLeft -= toCopy
                                        val flags = if (bytesLeft == 0 && isEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                                        encoder.queueInputBuffer(
                                            encInIdx, 0, toCopy, bufferInfo.presentationTimeUs, flags
                                        )
                                    }
                                } else {
                                    drainEncoder()
                                }
                            }
                        } else if (isEos) {
                            var eosQueued = false
                            while (!eosQueued) {
                                val encInIdx = encoder.dequeueInputBuffer(timeoutUs)
                                if (encInIdx >= 0) {
                                    encoder.queueInputBuffer(
                                        encInIdx, 0, 0, bufferInfo.presentationTimeUs,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    eosQueued = true
                                } else {
                                    drainEncoder()
                                }
                            }
                        }

                        decoder.releaseOutputBuffer(decStatus, false)
                        if (isEos) {
                            decoderSawEos = true
                        }
                    } else if (decStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        activity = true
                    }
                }

                // C. Draining Encoder ke Muxer
                if (drainEncoder()) {
                    activity = true
                }

                if (activity) {
                    idleCount = 0
                } else {
                    idleCount++
                }
            }

            if (muxerStarted) {
                try {
                    muxer.stop()
                } catch (_: Exception) {}
            }
            if (!muxerStarted || !encoderSawEos || !outputAacFile.exists() || outputAacFile.length() == 0L) {
                outputAacFile.delete()
                Result.failure(
                    IOException("Transkoding audio ke AAC tidak selesai atau berkas hasil kosong.")
                )
            } else {
                Result.success(outputAacFile)
            }
        } catch (e: Exception) {
            outputAacFile.delete()
            Result.failure(e)
        } finally {
            try { encoder?.stop() } catch (_: Exception) {}
            try { encoder?.release() } catch (_: Exception) {}
            try { decoder?.stop() } catch (_: Exception) {}
            try { decoder?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    /**
     * Mengekstraksi track audio dari video (MP4/MKV) menjadi file audio (.m4a / .ogg).
     * Jika format audio bukan AAC (misal Opus) dan output diarahkan ke .m4a,
     * otomatis menggunakan transkoder ringan native untuk kompatibilitas penuh.
     */
    fun extractAudio(sourceVideo: File, outputAudio: File): Result<File> {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        return try {
            extractor.setDataSource(sourceVideo.absolutePath)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            var audioMime = ""

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    audioMime = mime
                    break
                }
            }

            if (audioTrackIndex == -1 || audioFormat == null) {
                return Result.failure(IOException(AppStrings.get(R.string.err_audio_no_track_in_video, "No audio track found in the video file.")))
            }

            val canRemuxOgg = canRemuxOpusToOgg(audioMime, outputAudio.name)

            // Jika codec audio bukan format yang didukung container MP4/M4A native
            if (!isSupportedMp4AudioMime(audioMime)) {
                if (canRemuxOgg) {
                    // Gunakan container OGG lossless langsung di Android 10+ (.opus / .ogg)
                } else {
                    // Transkode ke AAC (.m4a) native secara otomatis
                    extractor.release()
                    return transcodeAudioToAac(sourceVideo, outputAudio)
                }
            }

            extractor.selectTrack(audioTrackIndex)

            // Pilih container muxer yang tepat sesuai codec audio
            val muxerFormat = when {
                canRemuxOgg -> MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG
                else -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }

            muxer = MediaMuxer(outputAudio.absolutePath, muxerFormat)
            val muxerTrackIndex = muxer.addTrack(audioFormat)
            muxer.start()

            val maxBufferSize = try {
                if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    maxOf(64 * 1024, audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                } else {
                    128 * 1024
                }
            } catch (_: Exception) {
                128 * 1024
            }

            val buffer = ByteBuffer.allocate(maxBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()
            var lastPtsUs = -1L

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) {
                    break
                }
                val rawPtsUs = extractor.sampleTime
                val safePtsUs = when {
                    rawPtsUs < 0L -> if (lastPtsUs >= 0L) lastPtsUs + 1L else 0L
                    lastPtsUs >= 0L && rawPtsUs < lastPtsUs -> lastPtsUs + 1L
                    else -> rawPtsUs
                }
                lastPtsUs = safePtsUs
                bufferInfo.presentationTimeUs = safePtsUs
                bufferInfo.flags = mapExtractorFlagsToBufferFlags(extractor.sampleFlags)
                muxer.writeSampleData(muxerTrackIndex, buffer, bufferInfo)
                extractor.advance()
            }

            muxer.stop()
            Result.success(outputAudio)
        } catch (e: Exception) {
            outputAudio.delete()
            Result.failure(e)
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {}
            try {
                extractor.release()
            } catch (_: Exception) {}
        }
    }

    /**
     * Menggabungkan file video murni (DASH/video-only) dan file audio murni (M4A/AAC/Opus/WebM)
     * menjadi satu file MP4 utuh secara native menggunakan MediaMuxer Android.
     * Dilengkapi dengan transkoder ringan dan proteksi fallback jika audio berupa Opus/Vorbis.
     */
    fun muxVideoAndAudio(
        sourceVideo: File,
        sourceAudio: File,
        outputFile: File,
        failOnAudioError: Boolean = false,
        maxAudioDurationUs: Long = -1L,
    ): Result<File> {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var tempTranscodedAudio: File? = null

        return try {
            videoExtractor.setDataSource(sourceVideo.absolutePath)

            var videoTrackIdx = -1
            var videoFormat: MediaFormat? = null

            for (i in 0 until videoExtractor.trackCount) {
                val format = videoExtractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrackIdx = i
                    videoFormat = format
                    break
                }
            }

            if (videoTrackIdx == -1 || videoFormat == null) {
                return Result.failure(IOException(AppStrings.get(R.string.err_video_no_track_found, "No video track found.")))
            }

            // Baca rotasi video agar video vertikal tidak miring setelah remux
            val rawVideoRotation = if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                runCatching { videoFormat.getInteger(MediaFormat.KEY_ROTATION) }.getOrNull()
            } else {
                null
            } ?: run {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(sourceVideo.absolutePath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                        ?.toIntOrNull()
                } catch (_: Exception) {
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            } ?: 0
            val videoRotation = ((rawVideoRotation % 360) + 360) % 360

            // Periksa track audio awal
            val (initialAudioTrackIdx, initialAudioFormat) = getAudioTrackInfo(sourceAudio)
            if (failOnAudioError && (initialAudioTrackIdx == -1 || initialAudioFormat == null)) {
                return Result.failure(IOException("Berkas audio pilihan tidak memiliki trek audio yang valid."))
            }
            var effectiveAudioFile: File? = if (initialAudioTrackIdx != -1) sourceAudio else null

            if (effectiveAudioFile != null && initialAudioFormat != null) {
                val audioMime = initialAudioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
                if (!isSupportedMp4AudioMime(audioMime)) {
                    // Transkode audio (Opus/Vorbis -> AAC) agar kompatibel dengan MediaMuxer MP4
                    val tempAac = File(
                        sourceAudio.parentFile ?: outputFile.parentFile,
                        "suzu_transcoded_${System.currentTimeMillis()}.m4a"
                    )
                    val transcodeRes = transcodeAudioToAac(sourceAudio, tempAac)
                    if (transcodeRes.isSuccess && tempAac.exists() && tempAac.length() > 0L) {
                        tempTranscodedAudio = tempAac
                        effectiveAudioFile = tempAac
                    } else {
                        tempAac.delete()
                        if (failOnAudioError) {
                            return Result.failure(
                                transcodeRes.exceptionOrNull()
                                    ?: IOException("Gagal mengonversi audio pilihan ke AAC.")
                            )
                        }
                        effectiveAudioFile = null
                    }
                }
            }

            var audioTrackIdx = -1
            var audioFormat: MediaFormat? = null
            if (effectiveAudioFile != null) {
                try {
                    audioExtractor.setDataSource(effectiveAudioFile.absolutePath)
                    for (i in 0 until audioExtractor.trackCount) {
                        val format = audioExtractor.getTrackFormat(i)
                        val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("audio/")) {
                            audioTrackIdx = i
                            audioFormat = format
                            break
                        }
                    }
                } catch (e: Exception) {
                    if (failOnAudioError) {
                        return Result.failure(IOException("Gagal membaca berkas audio pilihan: ${e.message}", e))
                    }
                    audioTrackIdx = -1
                    audioFormat = null
                }
            }
            if (failOnAudioError && (audioTrackIdx == -1 || audioFormat == null)) {
                return Result.failure(IOException("Trek audio tidak dapat dibaca untuk digabungkan."))
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (videoRotation in setOf(0, 90, 180, 270)) {
                muxer.setOrientationHint(videoRotation)
            }
            val muxerVideoTrack = muxer.addTrack(videoFormat)
            var muxerAudioTrack = -1

            if (audioTrackIdx != -1 && audioFormat != null) {
                try {
                    muxerAudioTrack = muxer.addTrack(audioFormat)
                } catch (e: Exception) {
                    if (failOnAudioError) {
                        throw IOException("Format audio tidak didukung oleh MP4: ${e.message}", e)
                    }
                    muxerAudioTrack = -1
                }
            }

            muxer.start()

            // 1. Salin Sampel Video
            videoExtractor.selectTrack(videoTrackIdx)
            val maxVideoBufferSize = try {
                if (videoFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    maxOf(256 * 1024, videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                } else 1024 * 1024
            } catch (_: Exception) {
                1024 * 1024
            }
            val videoBuffer = ByteBuffer.allocate(maxVideoBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()
            var maxVideoPtsUs = 0L
            var wroteVideoSample = false

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = videoExtractor.readSampleData(videoBuffer, 0)
                if (bufferInfo.size < 0) break
                val rawPtsUs = videoExtractor.sampleTime
                val safePtsUs = if (rawPtsUs < 0L) {
                    if (wroteVideoSample) maxVideoPtsUs + 1L else 0L
                } else {
                    rawPtsUs
                }
                if (safePtsUs > maxVideoPtsUs) maxVideoPtsUs = safePtsUs
                wroteVideoSample = true
                bufferInfo.presentationTimeUs = safePtsUs
                bufferInfo.flags = mapExtractorFlagsToBufferFlags(videoExtractor.sampleFlags)
                muxer.writeSampleData(muxerVideoTrack, videoBuffer, bufferInfo)
                videoExtractor.advance()
            }

            // 2. Salin Sampel Audio (jika ada dan didukung)
            if (muxerAudioTrack != -1 && audioTrackIdx != -1 && audioFormat != null) {
                val audioDurationUs = try {
                    if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                        audioFormat.getLong(MediaFormat.KEY_DURATION)
                    } else 0L
                } catch (_: Exception) {
                    0L
                }
                val shouldTrimAudioToVideo = when {
                    maxAudioDurationUs > 0L -> true
                    maxVideoPtsUs > 0L && (audioDurationUs == 0L || audioDurationUs > maxVideoPtsUs + 2_000_000L) -> true
                    else -> false
                }
                val maxAllowedAudioPtsUs = when {
                    maxAudioDurationUs > 0L -> if (maxVideoPtsUs > 0L) minOf(maxAudioDurationUs, maxVideoPtsUs) else maxAudioDurationUs
                    else -> maxVideoPtsUs + 200_000L
                }

                audioExtractor.selectTrack(audioTrackIdx)
                val maxAudioBufferSize = try {
                    if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxOf(64 * 1024, audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    } else 256 * 1024
                } catch (_: Exception) {
                    256 * 1024
                }
                val audioBuffer = ByteBuffer.allocate(maxAudioBufferSize)
                var lastAudioPtsUs = -1L
                while (true) {
                    bufferInfo.offset = 0
                    bufferInfo.size = audioExtractor.readSampleData(audioBuffer, 0)
                    if (bufferInfo.size < 0) break
                    val rawAudioPtsUs = audioExtractor.sampleTime
                    if (rawAudioPtsUs >= 0L && shouldTrimAudioToVideo && rawAudioPtsUs > maxAllowedAudioPtsUs) {
                        break
                    }
                    val safeAudioPtsUs = when {
                        rawAudioPtsUs < 0L -> if (lastAudioPtsUs >= 0L) lastAudioPtsUs + 1L else 0L
                        lastAudioPtsUs >= 0L && rawAudioPtsUs <= lastAudioPtsUs -> lastAudioPtsUs + 1L
                        else -> rawAudioPtsUs
                    }
                    if (shouldTrimAudioToVideo && safeAudioPtsUs > maxAllowedAudioPtsUs) {
                        break
                    }
                    lastAudioPtsUs = safeAudioPtsUs
                    bufferInfo.presentationTimeUs = safeAudioPtsUs
                    bufferInfo.flags = mapExtractorFlagsToBufferFlags(audioExtractor.sampleFlags)
                    muxer.writeSampleData(muxerAudioTrack, audioBuffer, bufferInfo)
                    audioExtractor.advance()
                }
            }

            muxer.stop()
            Result.success(outputFile)
        } catch (e: Exception) {
            outputFile.delete()
            Result.failure(e)
        } finally {
            tempTranscodedAudio?.delete()
            try { muxer?.release() } catch (_: Exception) {}
            try { videoExtractor.release() } catch (_: Exception) {}
            try { audioExtractor.release() } catch (_: Exception) {}
        }
    }
}
