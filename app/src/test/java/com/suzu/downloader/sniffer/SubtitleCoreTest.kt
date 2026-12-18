package com.suzu.downloader.sniffer

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import com.suzu.downloader.data.repository.PersistedVideoSubtitle
import com.suzu.downloader.data.repository.VideoSubtitleRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class SubtitleCoreTest {

    @Test
    fun normalize_plainUtf8_normalizesLineEndingsWithoutFlaggingConversion() {
        val raw = "1\r\n00:00:01,000 --> 00:00:03,000\r\nHalo dunia!\r\n"
        val result = SubtitleEncodingNormalizer.normalize(raw.toByteArray(Charsets.UTF_8), "ep01.srt")

        assertEquals("1\n00:00:01,000 --> 00:00:03,000\nHalo dunia!\n", result.utf8Text)
        assertEquals("UTF-8", result.detectedCharset)
        assertFalse(result.wasConverted)
        assertEquals(MimeTypes.APPLICATION_SUBRIP, result.mimeType)
        assertEquals("srt", result.extension)
    }

    @Test
    fun normalize_utf8Bom_stripsBomCleanly() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val body = "WEBVTT\n\n00:00.000 --> 00:02.000\nSelamat datang".toByteArray(Charsets.UTF_8)
        val result = SubtitleEncodingNormalizer.normalize(bom + body, "ep01.vtt")

        assertTrue(result.utf8Text.startsWith("WEBVTT"))
        assertFalse(result.utf8Text.startsWith("\uFEFF"))
        assertEquals("UTF-8-BOM", result.detectedCharset)
        assertEquals(MimeTypes.TEXT_VTT, result.mimeType)
    }

    @Test
    fun normalize_utf16LeWithBom_convertsToUtf8() {
        val text = "1\r\n00:00:01,000 --> 00:00:04,000\r\nHalo Indonesia — café"
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val bytes = bom + text.toByteArray(Charsets.UTF_16LE)

        val result = SubtitleEncodingNormalizer.normalize(bytes, "movie.srt")

        assertEquals("1\n00:00:01,000 --> 00:00:04,000\nHalo Indonesia — café", result.utf8Text)
        assertEquals("UTF-16LE", result.detectedCharset)
        assertTrue(result.wasConverted)
    }

    @Test
    fun normalize_utf16BeWithBom_convertsToUtf8() {
        val text = "1\n00:00:01,000 --> 00:00:04,000\nSubtitle UTF-16BE"
        val bom = byteArrayOf(0xFE.toByte(), 0xFF.toByte())
        val bytes = bom + text.toByteArray(Charsets.UTF_16BE)

        val result = SubtitleEncodingNormalizer.normalize(bytes, "movie.srt")

        assertEquals(text, result.utf8Text)
        assertEquals("UTF-16BE", result.detectedCharset)
        assertTrue(result.wasConverted)
    }

    @Test
    fun normalize_bomlessUtf16Le_detectedHeuristically() {
        val text = "1\n00:00:01,000 --> 00:00:04,000\nHello without BOM"
        val bytes = text.toByteArray(Charsets.UTF_16LE)

        val result = SubtitleEncodingNormalizer.normalize(bytes, "nobom.srt")

        assertEquals(text, result.utf8Text)
        assertEquals("UTF-16LE", result.detectedCharset)
        assertTrue(result.wasConverted)
    }

    @Test
    fun normalize_shiftJisAnimeSubtitle_convertsToUtf8() {
        val sjis = Charset.forName("Shift_JIS")
        val text = "[Script Info]\nTitle: アニメ字幕テスト\nDialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,こんにちは世界"
        val bytes = text.toByteArray(sjis)

        val result = SubtitleEncodingNormalizer.normalize(bytes, "anime.ass")

        assertEquals(text, result.utf8Text)
        assertEquals("Shift_JIS", result.detectedCharset)
        assertTrue(result.wasConverted)
        assertEquals(MimeTypes.TEXT_SSA, result.mimeType)
        assertEquals("ass", result.extension)
    }

    @Test
    fun normalize_windows1252_preservesCurlyQuotesAndAccents() {
        val cp1252 = Charset.forName("windows-1252")
        val text = "1\n00:00:01,000 --> 00:00:03,000\n\u201CHalo\u201D \u2014 caf\u00E9"
        val bytes = text.toByteArray(cp1252)

        val result = SubtitleEncodingNormalizer.normalize(bytes, "legacy.srt")

        assertEquals(text, result.utf8Text)
        assertEquals("Windows-1252", result.detectedCharset)
        assertTrue(result.wasConverted)
    }

    @Test
    fun normalize_unknownExtension_sniffsContentFormat() {
        val vtt = SubtitleEncodingNormalizer.normalize(
            "WEBVTT\n\n00:01.000 --> 00:02.000\nHi".toByteArray(),
            "download_sub.txt",
        )
        assertEquals(MimeTypes.TEXT_VTT, vtt.mimeType)
        assertEquals("vtt", vtt.extension)

        val ass = SubtitleEncodingNormalizer.normalize(
            "[Script Info]\nScriptType: v4.00+\nDialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,Hi".toByteArray(),
            null,
        )
        assertEquals(MimeTypes.TEXT_SSA, ass.mimeType)
        assertEquals("ass", ass.extension)
    }

    @Test
    fun delayRenderer_positiveAndNegativeDelay_adjustsPositionProperly() {
        val offsetUs = 1_000_000_000L
        val posUs = offsetUs + 10_000_000L // 10.0s into media

        // +500 ms delay -> subtitle appears 500ms LATER -> read cues from 9.5s
        assertEquals(
            offsetUs + 9_500_000L,
            SubtitleDelayTextRenderer.computeAdjustedPositionUs(posUs, offsetUs, delayMs = 500L),
        )

        // -500 ms delay -> subtitle appears 500ms EARLIER -> read cues from 10.5s
        assertEquals(
            offsetUs + 10_500_000L,
            SubtitleDelayTextRenderer.computeAdjustedPositionUs(posUs, offsetUs, delayMs = -500L),
        )

        // Zero delay -> untouched
        assertEquals(
            posUs,
            SubtitleDelayTextRenderer.computeAdjustedPositionUs(posUs, offsetUs, delayMs = 0L),
        )
    }

    @Test
    fun delayRenderer_clampsFloorAtStreamOffset_andUnshiftsAtFinalEnd() {
        val offsetUs = 500_000_000L
        val nearStartPosUs = offsetUs + 200_000L // 0.2s into media

        // +2000ms delay at 0.2s must clamp cleanly at streamOffsetUs, never below it
        assertEquals(
            offsetUs,
            SubtitleDelayTextRenderer.computeAdjustedPositionUs(nearStartPosUs, offsetUs, delayMs = 2_000L),
        )

        // At end of final period (duration = 60s), return unshifted position so episode ends cleanly
        val periodEndUs = offsetUs + 60_000_000L
        assertEquals(
            periodEndUs + 10_000L,
            SubtitleDelayTextRenderer.computeAdjustedPositionUs(
                positionUs = periodEndUs + 10_000L,
                streamOffsetUs = offsetUs,
                delayMs = 5_000L,
                isCurrentStreamFinal = true,
                periodEndRendererPosUs = periodEndUs,
            ),
        )

        // Unset streamOffsetUs floors at 0L
        assertEquals(
            0L,
            SubtitleDelayTextRenderer.computeAdjustedPositionUs(
                positionUs = 100_000L,
                streamOffsetUs = C.TIME_UNSET,
                delayMs = 1_000L,
            ),
        )
    }

    @Test
    fun subtitleRepository_clampDelayAndUpsertPruneBehaveCorrectly() {
        assertEquals(VideoSubtitleRepository.MAX_DELAY_MS, VideoSubtitleRepository.clampDelayMs(99_000L))
        assertEquals(VideoSubtitleRepository.MIN_DELAY_MS, VideoSubtitleRepository.clampDelayMs(-99_000L))
        assertEquals(-400L, VideoSubtitleRepository.clampDelayMs(-400L))

        val now = 10_000_000L
        val existing = listOf(
            PersistedVideoSubtitle("k1", "/a.srt", "a.srt", MimeTypes.APPLICATION_SUBRIP, 100L, now - 5_000L),
            PersistedVideoSubtitle("k2", null, null, null, 0L, now - 1_000L), // empty -> pruned
            PersistedVideoSubtitle("k3", "/c.srt", "c.srt", MimeTypes.APPLICATION_SUBRIP, 0L, now - VideoSubtitleRepository.ENTRY_TTL_MS - 1L), // expired -> pruned
        )
        val incoming = PersistedVideoSubtitle("k1", "/a2.srt", "a2.srt", MimeTypes.APPLICATION_SUBRIP, -200L, now)

        val pruned = VideoSubtitleRepository.upsertAndPrune(existing, incoming, nowMs = now)
        assertEquals(1, pruned.size)
        assertEquals("k1", pruned[0].key)
        assertEquals("/a2.srt", pruned[0].localFilePath)
        assertEquals(-200L, pruned[0].delayMs)
    }
}
