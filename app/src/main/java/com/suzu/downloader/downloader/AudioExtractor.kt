package com.suzu.downloader.downloader

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Komponen native Android untuk mengekstraksi track audio dari video (MP4/MKV)
 * menjadi file audio (.m4a / .ogg) secara lossless tanpa re-encoding dan tanpa library eksternal.
 */
object AudioExtractor {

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
                return Result.failure(IOException("Tidak ditemukan track audio dalam file video."))
            }

            extractor.selectTrack(audioTrackIndex)

            // Pilih container muxer yang tepat sesuai codec audio
            val muxerFormat = when {
                audioMime.equals("audio/opus", ignoreCase = true) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG
                }
                else -> {
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                }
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

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) {
                    break
                }
                bufferInfo.presentationTimeUs = extractor.sampleTime
                bufferInfo.flags = extractor.sampleFlags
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
     * Menggabungkan file video murni (DASH/video-only) dan file audio murni (M4A/AAC)
     * menjadi satu file MP4 utuh secara native dan lossless menggunakan MediaMuxer Android.
     */
    fun muxVideoAndAudio(sourceVideo: File, sourceAudio: File, outputFile: File): Result<File> {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        return try {
            videoExtractor.setDataSource(sourceVideo.absolutePath)
            audioExtractor.setDataSource(sourceAudio.absolutePath)

            var videoTrackIdx = -1
            var audioTrackIdx = -1
            var videoFormat: MediaFormat? = null
            var audioFormat: MediaFormat? = null

            for (i in 0 until videoExtractor.trackCount) {
                val format = videoExtractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrackIdx = i
                    videoFormat = format
                    break
                }
            }

            for (i in 0 until audioExtractor.trackCount) {
                val format = audioExtractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    audioFormat = format
                    break
                }
            }

            if (videoTrackIdx == -1 || videoFormat == null) {
                return Result.failure(IOException("Track video tidak ditemukan."))
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxerVideoTrack = muxer.addTrack(videoFormat)
            val muxerAudioTrack = if (audioTrackIdx != -1 && audioFormat != null) {
                muxer.addTrack(audioFormat)
            } else -1

            muxer.start()

            // 1. Copy Video Samples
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

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = videoExtractor.readSampleData(videoBuffer, 0)
                if (bufferInfo.size < 0) break
                bufferInfo.presentationTimeUs = videoExtractor.sampleTime
                bufferInfo.flags = videoExtractor.sampleFlags
                muxer.writeSampleData(muxerVideoTrack, videoBuffer, bufferInfo)
                videoExtractor.advance()
            }

            // 2. Copy Audio Samples (jika ada)
            if (muxerAudioTrack != -1 && audioTrackIdx != -1 && audioFormat != null) {
                audioExtractor.selectTrack(audioTrackIdx)
                val maxAudioBufferSize = try {
                    if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxOf(64 * 1024, audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    } else 256 * 1024
                } catch (_: Exception) {
                    256 * 1024
                }
                val audioBuffer = ByteBuffer.allocate(maxAudioBufferSize)
                while (true) {
                    bufferInfo.offset = 0
                    bufferInfo.size = audioExtractor.readSampleData(audioBuffer, 0)
                    if (bufferInfo.size < 0) break
                    bufferInfo.presentationTimeUs = audioExtractor.sampleTime
                    bufferInfo.flags = audioExtractor.sampleFlags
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
            try { muxer?.release() } catch (_: Exception) {}
            try { videoExtractor.release() } catch (_: Exception) {}
            try { audioExtractor.release() } catch (_: Exception) {}
        }
    }
}
