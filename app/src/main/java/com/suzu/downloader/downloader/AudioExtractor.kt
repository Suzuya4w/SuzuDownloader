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
}
