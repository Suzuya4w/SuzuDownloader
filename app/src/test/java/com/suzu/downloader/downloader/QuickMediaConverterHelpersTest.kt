package com.suzu.downloader.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickMediaConverterHelpersTest {

    @Test
    fun `parseTimestampInputToMs handles seconds, mm_ss, hh_mm_ss, and invalid inputs`() {
        assertEquals(0L, QuickMediaConverter.parseTimestampInputToMs("0"))
        assertEquals(45_000L, QuickMediaConverter.parseTimestampInputToMs("45"))
        assertEquals(45_500L, QuickMediaConverter.parseTimestampInputToMs("45.5"))
        assertEquals(45_500L, QuickMediaConverter.parseTimestampInputToMs("45,5"))
        assertEquals(83_000L, QuickMediaConverter.parseTimestampInputToMs("1:23"))
        assertEquals(83_000L, QuickMediaConverter.parseTimestampInputToMs("01:23"))
        assertEquals(3_723_000L, QuickMediaConverter.parseTimestampInputToMs("1:02:03"))

        assertNull(QuickMediaConverter.parseTimestampInputToMs(""))
        assertNull(QuickMediaConverter.parseTimestampInputToMs("-5"))
        assertNull(QuickMediaConverter.parseTimestampInputToMs("1:75"))
        assertNull(QuickMediaConverter.parseTimestampInputToMs("abc"))
        assertNull(QuickMediaConverter.parseTimestampInputToMs("1:2:3:4"))
    }

    @Test
    fun `extractFirstTikTokUrl extracts clean link from share captions and direct URLs`() {
        assertEquals(
            "https://vt.tiktok.com/ZSGPLbYQo/",
            QuickMediaConverter.extractFirstTikTokUrl("Cek sound ini https://vt.tiktok.com/ZSGPLbYQo/ #fyp"),
        )
        assertEquals(
            "https://www.tiktok.com/music/original-sound-7123456789012345678",
            QuickMediaConverter.extractFirstTikTokUrl("https://www.tiktok.com/music/original-sound-7123456789012345678."),
        )
        assertNull(QuickMediaConverter.extractFirstTikTokUrl("lofi beats slowed reverb"))
        assertNull(QuickMediaConverter.extractFirstTikTokUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun `extractYouTubeVideoId parses standard, short, and YT Music URLs`() {
        assertEquals(
            "dQw4w9WgXcQ",
            QuickMediaConverter.extractYouTubeVideoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=123"),
        )
        assertEquals(
            "dQw4w9WgXcQ",
            QuickMediaConverter.extractYouTubeVideoId("https://youtu.be/dQw4w9WgXcQ?t=10"),
        )
        assertNull(QuickMediaConverter.extractYouTubeVideoId("https://vt.tiktok.com/ZSGPLbYQo/"))
    }
}
