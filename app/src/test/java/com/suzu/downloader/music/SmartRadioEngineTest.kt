package com.suzu.downloader.music

import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.MusicSeed
import com.suzu.downloader.data.model.RadioCandidateTrack
import com.suzu.downloader.data.model.stripLeadingArtistFromTitle
import com.suzu.downloader.scraper.YouTubeScraper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartRadioEngineTest {

    @Test
    fun parseBulkInput_handlesSingleLineMultiLineAndPreservesCommaInTitle() {
        val singleLineNoSep = "linkn prk fant, bad omen jst prtend, 3 door down kriptonit"
        assertEquals(
            listOf("linkn prk fant", "bad omen jst prtend", "3 door down kriptonit"),
            SmartRadioEngine.parseBulkInput(singleLineNoSep),
        )

        val singleLineWithCommaInSongTitle = "Fall Out Boy - Dance, Dance"
        assertEquals(
            listOf("Fall Out Boy - Dance, Dance"),
            SmartRadioEngine.parseBulkInput(singleLineWithCommaInSongTitle),
        )

        val multiArtistTitleCommas = "Linkin Park - Faint, Muse - Hysteria; Bad Omens - Just Pretend"
        assertEquals(
            listOf("Linkin Park - Faint", "Muse - Hysteria", "Bad Omens - Just Pretend"),
            SmartRadioEngine.parseBulkInput(multiArtistTitleCommas),
        )

        val messyNumbered = """
            1. Suzu_YT_Bad_Omens_-_Like_A_Villain.opus
            2) Bring Me The Horizon - DArkSide (Official Video)
            • Breaking Benjamin - The Diary of Jane (3:20)
        """.trimIndent()
        assertEquals(
            listOf(
                "Bad Omens - Like A Villain",
                "Bring Me The Horizon - DArkSide",
                "Breaking Benjamin - The Diary of Jane",
            ),
            SmartRadioEngine.parseBulkInput(messyNumbered),
        )
    }

    @Test
    fun isJunkVersion_filtersNonStudioVariantsUnlessInSeed() {
        assertTrue(SmartRadioEngine.isJunkVersion("Dance, Dance (With Vocals Removed)"))
        assertTrue(SmartRadioEngine.isJunkVersion("Faint (Slowed + Reverb)"))
        assertTrue(SmartRadioEngine.isJunkVersion("Just Pretend (Live at Brixton)"))
        assertTrue(SmartRadioEngine.isJunkVersion("Throne [Nightcore]"))
        assertFalse(SmartRadioEngine.isJunkVersion("Like A Villain"))
        assertFalse(SmartRadioEngine.isJunkVersion("Faint (Live)", seedContext = "Faint Live"))
    }

    @Test
    fun curateCandidates_appliesMultiSeedBoostDislikedArtistsAndCooldown() {
        val seeds = listOf(
            MusicSeed("Bad Omens", "Just Pretend"),
            MusicSeed("Linkin Park", "The Emptiness Machine"),
        )
        val candidates = listOf(
            RadioCandidateTrack("Bring Me The Horizon", "Teardrops", 75.0, "ListenBrainz"),
            RadioCandidateTrack("Bring Me The Horizon", "Teardrops", 76.0, "DeezerRadio"),
            RadioCandidateTrack("Bring Me The Horizon", "Throne", 85.0, "ListenBrainz"),
            RadioCandidateTrack("Bring Me The Horizon", "Can You Feel My Heart", 84.0, "ListenBrainz"),
            RadioCandidateTrack("Fall Out Boy", "Dance, Dance", 99.0, "ListenBrainz"),
            RadioCandidateTrack("Spiritbox", "Circle With Me", 80.0, "ListenBrainz"),
            RadioCandidateTrack("Bad Omens", "Just Pretend", 99.0, "DeezerRadio"),
            RadioCandidateTrack("3 Doors Down", "Kryptonite", 78.0, "ListenBrainz"),
            RadioCandidateTrack("Evanescence", "Bring Me to Life", 77.0, "ListenBrainz"),
        )

        val curated = SmartRadioEngine.curateCandidates(
            seeds = seeds,
            candidates = candidates,
            dislikedArtists = setOf("Fall Out Boy"),
            limit = 6,
            artistCooldown = 2,
            maxPerArtist = 2,
        )

        // Seed sendiri dan artis yang diblokir harus tersaring
        assertFalse(curated.any { it.artist.equals("Fall Out Boy", ignoreCase = true) })
        assertFalse(curated.any { it.title.equals("Just Pretend", ignoreCase = true) })

        // Teardrops muncul di ListenBrainz + DeezerRadio -> skornya ter-boost jadi #1 (91.0)
        assertEquals("Teardrops", curated.first().title)
        assertEquals("ListenBrainz+DeezerRadio", curated.first().source)

        // Maksimal 2 lagu untuk Bring Me The Horizon
        assertEquals(2, curated.count { it.artist == "Bring Me The Horizon" })
        // Cooldown 2: Bring Me The Horizon tidak boleh muncul berturut-turut
        val bmthIndices = curated.mapIndexedNotNull { idx, t -> if (t.artist == "Bring Me The Horizon") idx else null }
        assertTrue(bmthIndices[1] - bmthIndices[0] > 2)
    }

    @Test
    fun parseYtMusicSearchResponse_skipsKaraokeAndParsesMetadata() {
        val sampleJson = """
        {
          "contents": {
            "items": [
              {
                "musicResponsiveListItemRenderer": {
                  "playlistItemData": { "videoId": "sdrhVQoOTBM" },
                  "flexColumns": [
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Dance, Dance (With Vocals Removed)" } ] } } },
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Can You Rock? • Sing Fall Out Boy • 3:00" } ] } } }
                  ]
                }
              },
              {
                "musicResponsiveListItemRenderer": {
                  "playlistItemData": { "videoId": "P43XYXqJJlU" },
                  "flexColumns": [
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Dance, Dance" } ] } } },
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Fall Out Boy • From Under The Cork Tree • 3:01" } ] } } }
                  ]
                }
              }
            ]
          }
        }
        """.trimIndent()

        val parsed = MusicSearchClient.parseYtMusicSearchResponse(sampleJson, queryForJunkCheck = "Fall Out Boy Dance, Dance")
        assertEquals(1, parsed.size)
        assertEquals("P43XYXqJJlU", parsed[0].videoId)
        assertEquals("Fall Out Boy", parsed[0].artist)
        assertEquals("Dance, Dance", parsed[0].title)
        assertEquals("From Under The Cork Tree", parsed[0].album)
        assertEquals(181, parsed[0].durationSec)
    }

    @Test
    fun resolveBulkQueries_expandsYouTubePlaylistUrlAndMatchesLocalTrack() = runBlocking {
        val fakeScraper = YouTubeScraper(
            nativeCollectionExtractor = { _, _ ->
                YouTubeScraper.ExpandedCollectionResult(
                    collectionTitle = "Night Mix",
                    isChannel = false,
                    entries = listOf(
                        YouTubeScraper.ExpandedCollectionEntry(
                            url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                            title = "Never Gonna Give You Up",
                            thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
                            durationSeconds = 213L,
                            uploader = "Rick Astley - Topic",
                        ),
                        YouTubeScraper.ExpandedCollectionEntry(
                            url = "https://www.youtube.com/watch?v=abcdefghijk",
                            title = "Another Track",
                            durationSeconds = 180L,
                            uploader = "Some Artist",
                        ),
                    ),
                )
            }
        )
        val engine = SmartRadioEngine(youTubeScraper = fakeScraper)
        val localHistory = listOf(
            DownloadHistoryEntity(
                id = 1L,
                fileName = "Rick.opus",
                platform = "YouTube",
                thumbnailUri = null,
                mediaUri = "content://media/external/audio/1",
                isVideo = false,
                timestamp = 1000L,
                status = "COMPLETED",
                sourceUrl = "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
                isAudioOnly = true,
            )
        )

        val items = engine.resolveBulkQueries(
            rawBulkInput = "https://www.youtube.com/playlist?list=PL1234567890",
            localHistory = localHistory,
        )

        assertEquals(2, items.size)
        assertEquals("Never Gonna Give You Up", items[0].title)
        assertEquals("Rick Astley", items[0].artist)
        assertEquals("content://media/external/audio/1", items[0].localUri)
        assertEquals("Lokal", items[0].reasonLabel)
        assertEquals("Another Track", items[1].title)
        assertEquals("Some Artist", items[1].artist)
        assertEquals("YouTube Playlist", items[1].reasonLabel)
    }

    @Test
    fun displayTitle_avoidsDuplicatingArtistPrefix() {
        assertEquals(
            "DArkSide (Lyric Video)",
            stripLeadingArtistFromTitle(
                artist = "Bring Me The Horizon",
                title = "Bring Me The Horizon - DArkSide (Lyric Video)",
            ),
        )
        val item = AudioQueueItem(
            title = "Bring Me The Horizon - DArkSide (Lyric Video)",
            artist = "Bring Me The Horizon",
            sourceUrl = "https://www.youtube.com/watch?v=123",
        )
        assertEquals("Bring Me The Horizon - DArkSide (Lyric Video)", item.displayTitle)
    }
}
