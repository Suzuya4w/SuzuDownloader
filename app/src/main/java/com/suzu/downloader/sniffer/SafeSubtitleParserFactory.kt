package com.suzu.downloader.sniffer

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser

/**
 * Pembungkus aman untuk [DefaultSubtitleParserFactory] Media3.
 *
 * Pada Media3 1.5.1, `SsaParser.parse()` melempar `IllegalStateException()` tanpa pesan
 * ketika menemui paket subtitle ASS/SSA fansub yang tidak memiliki `BlockDuration` (atau
 * `startTimeUs == endTimeUs`), yang dibungkus oleh `Loader` menjadi fatal error
 * `ERROR_CODE_IO_UNSPECIFIED: Unexpected IllegalStateException` dan memutus seluruh video.
 *
 * Factory ini menangkap exception per-paket subtitle sehingga baris subtitle yang cacat
 * cukup dilewati tanpa pernah mematikan pemutaran video.
 */
@OptIn(UnstableApi::class)
class SafeSubtitleParserFactory(
    private val delegate: SubtitleParser.Factory = DefaultSubtitleParserFactory(),
) : SubtitleParser.Factory {

    override fun supportsFormat(format: Format): Boolean = delegate.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int =
        delegate.getCueReplacementBehavior(format)

    override fun create(format: Format): SubtitleParser {
        val inner = delegate.create(format)
        return SafeSubtitleParser(inner, format.sampleMimeType ?: "subtitle")
    }

    private class SafeSubtitleParser(
        private val inner: SubtitleParser,
        private val mimeLabel: String,
    ) : SubtitleParser {

        override fun parse(
            data: ByteArray,
            offset: Int,
            length: Int,
            outputOptions: SubtitleParser.OutputOptions,
            output: Consumer<CuesWithTiming>,
        ) {
            try {
                inner.parse(data, offset, length, outputOptions, output)
            } catch (t: Throwable) {
                // Lewati paket subtitle rusak / berdurasi 0 agar video tetap berjalan mulus
                try {
                    Log.w("SafeSubtitleParser", "Skipping malformed $mimeLabel cue packet: ${t.javaClass.simpleName}")
                } catch (_: Throwable) {
                    // JVM unit test tanpa Android Log stub
                }
            }
        }

        override fun reset() {
            try {
                inner.reset()
            } catch (_: Throwable) {
            }
        }

        override fun getCueReplacementBehavior(): Int = inner.cueReplacementBehavior
    }
}
