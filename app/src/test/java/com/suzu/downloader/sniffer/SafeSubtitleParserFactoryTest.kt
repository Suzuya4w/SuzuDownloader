package com.suzu.downloader.sniffer

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class SafeSubtitleParserFactoryTest {

    @Test
    fun safeSubtitleParser_swallowsIllegalStateExceptionFromMalformedZeroDurationAssPacket() {
        val throwingDelegate = object : SubtitleParser.Factory {
            override fun supportsFormat(format: Format): Boolean = true
            override fun getCueReplacementBehavior(format: Format): Int =
                Format.CUE_REPLACEMENT_BEHAVIOR_MERGE
            override fun create(format: Format): SubtitleParser = object : SubtitleParser {
                override fun parse(
                    data: ByteArray,
                    offset: Int,
                    length: Int,
                    outputOptions: SubtitleParser.OutputOptions,
                    output: androidx.media3.common.util.Consumer<CuesWithTiming>,
                ) {
                    // Simulasi bug Media3 1.5.1 SsaParser pada paket ASS tanpa BlockDuration
                    throw IllegalStateException()
                }

                override fun getCueReplacementBehavior(): Int =
                    Format.CUE_REPLACEMENT_BEHAVIOR_MERGE
            }
        }

        val factory = SafeSubtitleParserFactory(throwingDelegate)
        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.TEXT_SSA)
            .build()
        assertTrue(factory.supportsFormat(format))

        val parser = factory.create(format)
        val sampleBytes = "Dialogue: 0:00:00:00,0:00:00:00,Default,,0,0,0,,Test".toByteArray(StandardCharsets.UTF_8)
        val emitted = mutableListOf<CuesWithTiming>()
        // Tidak boleh melempar IllegalStateException keluar ke ExoPlayer Loader
        parser.parse(sampleBytes, 0, sampleBytes.size, SubtitleParser.OutputOptions.allCues()) {
            emitted.add(it)
        }
        assertTrue(emitted.isEmpty())
    }
}
