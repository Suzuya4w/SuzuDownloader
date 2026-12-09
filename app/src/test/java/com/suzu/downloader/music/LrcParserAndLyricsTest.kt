package com.suzu.downloader.music

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserAndLyricsTest {

    @Test
    fun `parse handles standard timestamps multi-timestamps and offset tag`() {
        val raw = """
            [ti:Sample Song]
            [ar:Sample Artist]
            [offset:500]
            [00:02.50]First line
            [00:10.00][00:45.125]Chorus line
            [00:15.00]
            [00:20:00]Colon millis line
        """.trimIndent()

        val lines = LrcParser.parse(raw)
        assertEquals(4, lines.size)
        // Standar LRC: [offset:+500] memajukan lirik 500ms lebih awal -> 2500 - 500 = 2000
        assertEquals(2000L, lines[0].timeMs)
        assertEquals("First line", lines[0].text)

        assertEquals(9500L, lines[1].timeMs)
        assertEquals("Chorus line", lines[1].text)

        assertEquals(19500L, lines[2].timeMs)
        assertEquals("Colon millis line", lines[2].text)

        // 45125 - 500 offset = 44625
        assertEquals(44625L, lines[3].timeMs)
        assertEquals("Chorus line", lines[3].text)
    }

    @Test
    fun `findActiveLineIndex resolves current lyric with offset`() {
        val lines = listOf(
            LyricLine(5_000L, "Line 1"),
            LyricLine(12_000L, "Line 2"),
            LyricLine(20_000L, "Line 3"),
        )

        assertEquals(-1, LrcParser.findActiveLineIndex(lines, 2_000L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 5_000L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 11_500L))
        // Dengan offset +1000ms, posisi 11.5s sudah masuk ke Line 2 (12.0s)
        assertEquals(1, LrcParser.findActiveLineIndex(lines, 11_500L, offsetMs = 1_000L))
        assertEquals(2, LrcParser.findActiveLineIndex(lines, 30_000L))
    }

    @Test
    fun `cleanTrackQuery strips YouTube Topic suffix and Official Audio noise`() {
        val cleaned = LrcParser.cleanTrackQuery(
            rawTitle = "YOASOBI - Idol (Official Music Video) [HD]",
            rawArtist = "YOASOBI - Topic",
        )
        assertEquals("YOASOBI", cleaned.artist)
        assertEquals("Idol", cleaned.title)

        val noArtist = LrcParser.cleanTrackQuery(
            rawTitle = "Tulus - Hati-Hati di Jalan (Official Audio) feat. Someone",
            rawArtist = "",
        )
        assertEquals("Tulus", noArtist.artist)
        assertEquals("Hati-Hati di Jalan", noArtist.title)

        val localFile = LrcParser.cleanTrackQuery(
            rawTitle = "Aimer - Zankyosanka.mp3",
            rawArtist = "",
        )
        assertEquals("Aimer", localFile.artist)
        assertEquals("Zankyosanka", localFile.title)
    }

    @Test
    fun `selectBestLrclibSearchResult prefers synced lyrics matching title and duration`() {
        val arr = JSONArray(
            """
            [
              {
                "trackName": "Idol (Cover)",
                "artistName": "Random Cover",
                "duration": 210,
                "plainLyrics": "plain only"
              },
              {
                "trackName": "Idol",
                "artistName": "YOASOBI",
                "duration": 213,
                "syncedLyrics": "[00:01.00]Muteki no egao de\n[00:05.00]Arasu media",
                "plainLyrics": "Muteki no egao de"
              }
            ]
            """.trimIndent()
        )

        val picked = LrcParser.selectBestLrclibSearchResult(
            jsonArray = arr,
            queryTitle = "Idol",
            queryArtist = "YOASOBI",
            durationSec = 213,
        )
        assertNotNull(picked)
        assertTrue(picked!!.isSynced)
        assertEquals("YOASOBI", picked.matchedArtist)
        assertEquals(2, picked.lines.size)

        val empty = LrcParser.selectBestLrclibSearchResult(JSONArray("[]"), "Idol", "YOASOBI", 213)
        assertNull(empty)
    }

    @Test
    fun `evaluateSyncWarning flags remix and duration mismatch against official lyrics`() {
        val officialLyrics = TrackLyrics(
            lines = listOf(LyricLine(1_000L, "We're the crowd")),
            plainText = "We're the crowd",
            isSynced = true,
            matchedTitle = "Paparazzi",
            matchedArtist = "Lady Gaga",
            matchedDurationSec = 208,
        )

        assertEquals(
            LyricsSyncWarning.REMIX_OR_ALTERNATE_VERSION,
            LrcParser.evaluateSyncWarning(
                rawTrackTitle = "Paparazzi (Dubstep Remix)",
                rawTrackArtist = "Alximo",
                trackDurationSec = 215,
                lyrics = officialLyrics,
            ),
        )

        assertEquals(
            LyricsSyncWarning.DURATION_MISMATCH,
            LrcParser.evaluateSyncWarning(
                rawTrackTitle = "Paparazzi",
                rawTrackArtist = "Lady Gaga",
                trackDurationSec = 280,
                lyrics = officialLyrics,
            ),
        )

        assertNull(
            LrcParser.evaluateSyncWarning(
                rawTrackTitle = "Paparazzi",
                rawTrackArtist = "Lady Gaga",
                trackDurationSec = 210,
                lyrics = officialLyrics,
            ),
        )

        // Selisih 15 detik sudah cukup memicu DURATION_MISMATCH
        assertEquals(
            LyricsSyncWarning.DURATION_MISMATCH,
            LrcParser.evaluateSyncWarning(
                rawTrackTitle = "Paparazzi",
                rawTrackArtist = "Lady Gaga",
                trackDurationSec = 223,
                lyrics = officialLyrics,
            ),
        )
    }

    @Test
    fun `rankLrclibSearchResults returns multiple versions prioritizing exact duration match`() {
        val arr = JSONArray(
            """
            [
              {
                "id": 101,
                "trackName": "Idol",
                "artistName": "YOASOBI",
                "albumName": "Idol (MV Edit)",
                "duration": 227,
                "syncedLyrics": "[00:14.00]Muteki no egao de"
              },
              {
                "id": 102,
                "trackName": "Idol",
                "artistName": "YOASOBI",
                "albumName": "THE BOOK 3",
                "duration": 213,
                "syncedLyrics": "[00:01.00]Muteki no egao de"
              }
            ]
            """.trimIndent()
        )

        val ranked = LrcParser.rankLrclibSearchResults(
            jsonArray = arr,
            queryTitle = "Idol",
            queryArtist = "YOASOBI",
            durationSec = 213,
        )
        assertEquals(2, ranked.size)
        assertEquals("102", ranked[0].candidateId)
        assertEquals("THE BOOK 3", ranked[0].matchedAlbum)
        assertEquals("101", ranked[1].candidateId)
    }

    @Test
    fun `extractVariantFallbackQuery strips Nightcore prefix and reuploader channel`() {
        val nightcoreSingle = LrcParser.extractVariantFallbackQuery(
            rawTitle = "Nightcore - Phoenix (Lyrics)",
            rawArtist = "Nightcore Zodiac",
        )
        assertNotNull(nightcoreSingle)
        assertEquals("Phoenix", nightcoreSingle!!.title)
        assertEquals("", nightcoreSingle.artist)
        assertTrue(LrcParser.isSpeedAlteredVariant("Nightcore - Phoenix (Lyrics)", "Nightcore Zodiac"))

        val nightcoreWithArtist = LrcParser.extractVariantFallbackQuery(
            rawTitle = "Nightcore - Fall Out Boy - Centuries (Lyrics)",
            rawArtist = "Nightcore Channel",
        )
        assertNotNull(nightcoreWithArtist)
        assertEquals("Centuries", nightcoreWithArtist!!.title)
        assertEquals("Fall Out Boy", nightcoreWithArtist.artist)
    }
}
