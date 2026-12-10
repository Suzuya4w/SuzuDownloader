package com.suzu.downloader.music

import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.MusicSearchResult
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
        assertTrue(SmartRadioEngine.isLiveShowOrEvent("Coldplay - Fix You (Tiny Desk Concert)"))
        assertTrue(SmartRadioEngine.isLiveShowOrEvent("YOASOBI - Idol / THE FIRST TAKE"))
        assertTrue(SmartRadioEngine.isLiveShowOrEvent("NewJeans - Ditto @ Inkigayo 230115"))
        assertTrue(SmartRadioEngine.isLiveShowOrEvent("Nirvana • MTV Unplugged in New York"))
        assertFalse(SmartRadioEngine.isLiveShowOrEvent("Bring Me The Horizon - DArkSide (Lyric Video)"))
        assertFalse(SmartRadioEngine.isLiveShowOrEvent("Linkin Park - Faint (Official Audio)"))
        assertFalse(SmartRadioEngine.isJunkVersion("Like A Villain"))
        assertFalse(SmartRadioEngine.isJunkVersion("Faint (Live)", seedContext = "Faint Live"))
    }

    @Test
    fun rankStudioResults_demotesLiveShowsAndLongVideosBelowStudioAndLyrics() {
        val candidates = listOf(
            MusicSearchResult(
                videoId = "live1",
                title = "Fix You (Live at River Plate)",
                artist = "Coldplay",
                durationSec = 340,
            ),
            MusicSearchResult(
                videoId = "concert1",
                title = "Coldplay Full Concert Wembley 2023",
                artist = "Coldplay",
                durationSec = 5400,
            ),
            MusicSearchResult(
                videoId = "lyric1",
                title = "Fix You (Lyric Video)",
                artist = "Coldplay",
                durationSec = 295,
            ),
            MusicSearchResult(
                videoId = "studio1",
                title = "Fix You",
                artist = "Coldplay - Topic",
                album = "X&Y",
                durationSec = 295,
            ),
        )

        val ranked = MusicSearchClient.rankStudioResults(candidates, "Coldplay Fix You")
        assertEquals("studio1", ranked[0].videoId)
        assertEquals("lyric1", ranked[1].videoId)
        assertEquals("live1", ranked[2].videoId)
        assertEquals("concert1", ranked[3].videoId)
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
        assertEquals("Local", items[0].reasonLabel)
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

    @Test
    fun rankStudioResults_preventsMismatchedSongOrFestivalWithOfficialTagFromOutrankingMatch() {
        val candidates = listOf(
            MusicSearchResult(
                videoId = "wrong_darkside",
                title = "Bring Me The Horizon - DArkSide (Rock am Ring 2025)",
                artist = "MetalLive",
                durationSec = 260,
            ),
            MusicSearchResult(
                videoId = "wrong_other_official",
                title = "Throne (Official Audio)",
                artist = "Bring Me The Horizon - Topic",
                album = "That's The Spirit",
                durationSec = 191,
            ),
            MusicSearchResult(
                videoId = "exact_parasite",
                title = "Parasite Eve",
                artist = "Bring Me The Horizon",
                album = "POST HUMAN: SURVIVAL HORROR",
                durationSec = 291,
            ),
        )

        val ranked = MusicSearchClient.rankStudioResults(candidates, "Bring Me The Horizon - Parasite Eve")
        assertEquals("exact_parasite", ranked.first().videoId)
        assertTrue(SmartRadioEngine.isLiveShowOrEvent("Bring Me The Horizon - DArkSide (Rock am Ring 2025)"))
    }

    @Test
    fun parseYtMusicSearchResponse_stripsLeadingSongOrVideoTypePrefixFromMeta() {
        val sampleJson = """
        {
          "contents": {
            "items": [
              {
                "musicResponsiveListItemRenderer": {
                  "playlistItemData": { "videoId": "x1y2z3a4b5c" },
                  "flexColumns": [
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Just Pretend" } ] } } },
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Song • Bad Omens • THE DEATH OF PEACE OF MIND • 3:24" } ] } } }
                  ]
                }
              }
            ]
          }
        }
        """.trimIndent()

        val parsed = MusicSearchClient.parseYtMusicSearchResponse(sampleJson, queryForJunkCheck = "Bad Omens Just Pretend")
        assertEquals(1, parsed.size)
        assertEquals("Bad Omens", parsed[0].artist)
        assertEquals("THE DEATH OF PEACE OF MIND", parsed[0].album)
        assertEquals(204, parsed[0].durationSec)
    }

    @Test
    fun officialTitleContainingLiveIsNotFalselyFilteredAndCreatorOutranksLyricReuploader() {
        assertFalse(SmartRadioEngine.isLiveShowOrEvent("Live Forever"))
        assertFalse(SmartRadioEngine.isJunkVersion("Live Forever"))

        val candidates = listOf(
            MusicSearchResult(
                videoId = "reupload1",
                title = "Phoenix (Lyrics)",
                artist = "7clouds",
                durationSec = 198,
            ),
            MusicSearchResult(
                videoId = "creator1",
                title = "Phoenix",
                artist = "League of Legends",
                durationSec = 198,
            ),
        )
        val ranked = MusicSearchClient.rankStudioResults(candidates, "League of Legends Phoenix")
        assertEquals("creator1", ranked.first().videoId)
    }

    @Test
    fun parseYtMusicRadioResponse_parsesAutomixPanelAndSkipsSeedVideo() {
        val sampleNextJson = """
        {
          "contents": {
            "singleColumnMusicWatchNextResultsRenderer": {
              "tabbedRenderer": {
                "watchNextTabbedResultsRenderer": {
                  "tabs": [
                    {
                      "tabRenderer": {
                        "content": {
                          "musicQueueRenderer": {
                            "content": {
                              "playlistPanelRenderer": {
                                "contents": [
                                  {
                                    "playlistPanelVideoRenderer": {
                                      "videoId": "seed1234567",
                                      "title": { "runs": [ { "text": "Nightcore - Phoenix (Lyrics)" } ] },
                                      "shortBylineText": { "runs": [ { "text": "Nightcore Zodiac" } ] },
                                      "lengthText": { "runs": [ { "text": "2:54" } ] }
                                    }
                                  },
                                  {
                                    "playlistPanelVideoRenderer": {
                                      "videoId": "recA1234567",
                                      "title": { "runs": [ { "text": "Nightcore - Legends Never Die" } ] },
                                      "longBylineText": { "runs": [ { "text": "Syrex" }, { "text": " • " }, { "text": "Gaming Mix" }, { "text": " • " }, { "text": "2022" } ] },
                                      "lengthText": { "runs": [ { "text": "3:12" } ] }
                                    }
                                  },
                                  {
                                    "playlistPanelVideoRenderer": {
                                      "videoId": "recB1234567",
                                      "title": { "runs": [ { "text": "Rise" } ] },
                                      "shortBylineText": { "runs": [ { "text": "League of Legends - Topic" } ] },
                                      "lengthText": { "runs": [ { "text": "3:15" } ] }
                                    }
                                  }
                                ]
                              }
                            }
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
          }
        }
        """.trimIndent()

        val tracks = MusicSearchClient.parseYtMusicRadioResponse(
            jsonString = sampleNextJson,
            seedVideoId = "seed1234567",
            limit = 10,
        )
        assertEquals(2, tracks.size)
        assertEquals("recA1234567", tracks[0].videoId)
        assertEquals("Syrex", tracks[0].artist)
        assertEquals("Nightcore - Legends Never Die", tracks[0].title)
        assertEquals(192, tracks[0].durationSec)
        assertEquals("recB1234567", tracks[1].videoId)
        assertEquals("League of Legends", tracks[1].artist)
    }

    @Test
    fun selectMatchingDeezerSeed_rejectsUnrelatedRandomFallback() {
        val engine = SmartRadioEngine()
        val unrelatedData = org.json.JSONArray(
            """
            [
              {
                "id": 999,
                "title": "Battle Cry",
                "duration": 130,
                "artist": { "id": 777, "name": "Primal Guraldon" }
              },
              {
                "id": 998,
                "title": "Him & I (Nightcore)",
                "duration": 113,
                "artist": { "id": 778, "name": "Syrex" }
              }
            ]
            """.trimIndent()
        )
        val rejected = engine.selectMatchingDeezerSeed(
            data = unrelatedData,
            artist = "Nightcore Zodiac",
            title = "Nightcore - Phoenix",
        )
        org.junit.Assert.assertNull(rejected)

        val matchedData = org.json.JSONArray(
            """
            [
              {
                "id": 1001,
                "title_short": "Dance, Dance",
                "duration": 181,
                "isrc": "USUM70501234",
                "artist": { "id": 123, "name": "Fall Out Boy" }
              }
            ]
            """.trimIndent()
        )
        val accepted = engine.selectMatchingDeezerSeed(
            data = matchedData,
            artist = "Fall Out Boy",
            title = "Dance, Dance",
        )
        org.junit.Assert.assertNotNull(accepted)
        assertEquals(123L, accepted!!.artistId)
        assertEquals("Fall Out Boy", accepted.artist)
    }

    @Test
    fun parseYtMusicRadioPage_skipsCounterpartRendererAndExtractsContinuationVisitorAndRelated() {
        val sampleJson = """
        {
          "responseContext": {
            "visitorData": "Cgt2aXNpdG9yMTIzNA%3D%3D"
          },
          "contents": {
            "singleColumnMusicWatchNextResultsRenderer": {
              "tabbedRenderer": {
                "watchNextTabbedResultsRenderer": {
                  "tabs": [
                    {
                      "tabRenderer": {
                        "content": {
                          "musicQueueRenderer": {
                            "content": {
                              "playlistPanelRenderer": {
                                "contents": [
                                  {
                                    "playlistPanelVideoWrapperRenderer": {
                                      "primaryRenderer": {
                                        "playlistPanelVideoRenderer": {
                                          "videoId": "audioTrack1",
                                          "title": { "runs": [ { "text": "Just Pretend" } ] },
                                          "shortBylineText": { "runs": [ { "text": "Bad Omens" } ] },
                                          "lengthText": { "runs": [ { "text": "3:24" } ] }
                                        }
                                      },
                                      "counterpart": [
                                        {
                                          "counterpartRenderer": {
                                            "playlistPanelVideoRenderer": {
                                              "videoId": "mvCounter01",
                                              "title": { "runs": [ { "text": "Bad Omens - Just Pretend (Official Music Video)" } ] },
                                              "shortBylineText": { "runs": [ { "text": "SUMERIAN" } ] },
                                              "lengthText": { "runs": [ { "text": "3:25" } ] }
                                            }
                                          }
                                        }
                                      ]
                                    }
                                  },
                                  {
                                    "playlistPanelVideoRenderer": {
                                      "videoId": "nextSong002",
                                      "title": { "runs": [ { "text": "THE DEATH OF PEACE OF MIND" } ] },
                                      "shortBylineText": { "runs": [ { "text": "Bad Omens" } ] },
                                      "lengthText": { "runs": [ { "text": "4:02" } ] }
                                    }
                                  }
                                ],
                                "continuations": [
                                  {
                                    "nextRadioContinuationData": {
                                      "continuation": "CONT_TOKEN_ABC"
                                    }
                                  }
                                ]
                              }
                            }
                          }
                        }
                      }
                    },
                    {
                      "tabRenderer": {
                        "title": "Related",
                        "endpoint": {
                          "browseEndpoint": {
                            "browseId": "MPTRt_RELATED_XYZ"
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
          }
        }
        """.trimIndent()

        val page = MusicSearchClient.parseYtMusicRadioPage(
            jsonString = sampleJson,
            seedVideoId = "seed0000000",
            limit = 10,
            fallbackPlaylistId = "RDAMVMseed0000000",
        )
        assertEquals(2, page.tracks.size)
        assertEquals("audioTrack1", page.tracks[0].videoId)
        assertEquals("nextSong002", page.tracks[1].videoId)
        assertFalse(page.tracks.any { it.videoId == "mvCounter01" })
        assertEquals("CONT_TOKEN_ABC", page.continuationToken)
        assertEquals("Cgt2aXNpdG9yMTIzNA%3D%3D", page.visitorData)
        assertEquals("MPTRt_RELATED_XYZ", page.relatedBrowseId)
    }

    @Test
    fun labelChannelAndCollabNormalization_dedupesSumerianAndThrillerRecords() {
        // SUMERIAN (record label) + "Bad Omens - Just Pretend" harus identik dengan "Bad Omens" + "Just Pretend"
        assertEquals(
            SmartRadioEngine.normalizeForDedupe("Bad Omens", "Just Pretend"),
            SmartRadioEngine.normalizeForDedupe("SUMERIAN", "Bad Omens - Just Pretend"),
        )
        val (cleanArtist, cleanTitle) = SmartRadioEngine.cleanLabelArtistAndTitle(
            artist = "SUMERIAN",
            title = "Bad Omens - Just Pretend (Official Audio)",
        )
        assertEquals("Bad Omens", cleanArtist)
        assertEquals("Just Pretend", cleanTitle)

        // Kolaborasi label terbalik harus memiliki primaryArtistKey & dedupeKey yang sama
        assertEquals(
            SmartRadioEngine.primaryArtistKey("Catch Your Breath & Thriller Records"),
            SmartRadioEngine.primaryArtistKey("Thriller Records & Catch Your Breath"),
        )
        assertEquals(
            "catchyourbreath",
            SmartRadioEngine.primaryArtistKey("Thriller Records & Catch Your Breath"),
        )

        // Prefix varian seperti Nightcore TIDAK boleh dianggap nama artis
        val (ncArtist, ncTitle) = SmartRadioEngine.cleanLabelArtistAndTitle("Syrex", "Nightcore - Legends Never Die")
        assertEquals("Syrex", ncArtist)
        assertEquals("Nightcore - Legends Never Die", ncTitle)

        // Curate tidak boleh meloloskan Just Pretend lagi jika seed berasal dari channel SUMERIAN
        val curated = SmartRadioEngine.curateCandidates(
            seeds = listOf(MusicSeed(artist = "SUMERIAN", title = "Bad Omens - Just Pretend")),
            candidates = listOf(
                RadioCandidateTrack("Bad Omens", "Just Pretend", 99.0, "YouTube Radio"),
                RadioCandidateTrack("Bad Omens", "Like A Villain", 90.0, "YouTube Radio"),
            ),
            limit = 5,
        )
        assertEquals(1, curated.size)
        assertEquals("Like A Villain", curated.first().title)
    }

    @Test
    fun curateCandidates_honorsInitialRecentArtistsAndImplicitFeedbackSignals() {
        val curated = SmartRadioEngine.curateCandidates(
            seeds = listOf(MusicSeed("Bad Omens", "Just Pretend")),
            candidates = listOf(
                RadioCandidateTrack("Skipped Band", "Track A", 90.0, "YouTube Radio"),
                RadioCandidateTrack("Recent Band", "Track B", 88.0, "YouTube Radio"),
                RadioCandidateTrack("Liked Band", "Track C", 82.0, "YouTube Radio"),
                RadioCandidateTrack("Fresh Band", "Track D", 80.0, "YouTube Radio"),
            ),
            limit = 4,
            artistCooldown = 2,
            initialRecentArtists = listOf("Recent Band"),
            boostedArtists = setOf("Liked Band"),
            penalizedArtists = setOf("Skipped Band"),
        )
        // Liked Band (82 + 6.5 = 88.5) menang atas Fresh Band (80) & Skipped Band (90 - 18 = 72),
        // dan Recent Band ditahan oleh initialRecentArtists cooldown agar tidak jadi urutan #1!
        assertEquals("Liked Band", curated[0].artist)
        assertEquals("Fresh Band", curated[1].artist)
        assertEquals("Recent Band", curated[2].artist)
        assertEquals("Skipped Band", curated[3].artist)
    }

    @Test
    fun buildSapisidHashAuthHeader_generatesValidDeterministicHash() {
        val header = MusicSearchClient.buildSapisidHashAuthHeader(
            cookieHeader = "SID=abc; SAPISID=test_sapisid_123; PREF=hl=en",
            origin = "https://music.youtube.com",
            nowEpochSec = 1700000000L,
        )
        assertTrue(header != null && header.matches(Regex("^SAPISIDHASH 1700000000_[0-9a-f]{40}$")))
    }

    @Test
    fun parseBulkInput_preservesTikTokUrls() {
        val input = "https://vt.tiktok.com/ZSF123456/\nBad Omens - Just Pretend"
        val parsed = SmartRadioEngine.parseBulkInput(input)
        assertEquals(listOf("https://vt.tiktok.com/ZSF123456/", "Bad Omens - Just Pretend"), parsed)
    }

    @Test
    fun parseBulkInput_handlesMixedCommaSeparatedTitlesUrlsAndShareText() {
        val mixedComma = "Bad Omens - Just Pretend, https://vt.tiktok.com/ZSF_123/, https://youtu.be/abc_DEF1234"
        assertEquals(
            listOf(
                "Bad Omens - Just Pretend",
                "https://vt.tiktok.com/ZSF_123/",
                "https://youtu.be/abc_DEF1234",
            ),
            SmartRadioEngine.parseBulkInput(mixedComma),
        )

        val shareCaption = "Cek lagu keren ini https://vt.tiktok.com/ZSF_999/.\nLinkin Park - Faint"
        assertEquals(
            listOf(
                "https://vt.tiktok.com/ZSF_999/",
                "Linkin Park - Faint",
            ),
            SmartRadioEngine.parseBulkInput(shareCaption),
        )
    }

    @Test
    fun parseYtMusicArtistSearchResponse_parsesTopCardAndRows() {
        val sampleJson = """
        {
          "contents": {
            "tabbedSearchResultsRenderer": {
              "tabs": [
                {
                  "tabRenderer": {
                    "content": {
                      "sectionListRenderer": {
                        "contents": [
                          {
                            "musicCardShelfRenderer": {
                              "title": {
                                "runs": [
                                  {
                                    "text": "Bad Omens",
                                    "navigationEndpoint": {
                                      "browseEndpoint": {
                                        "browseId": "UC_BADOMENS_123",
                                        "browseEndpointContextSupportedConfigs": {
                                          "browseEndpointContextMusicConfig": {
                                            "pageType": "MUSIC_PAGE_TYPE_ARTIST"
                                          }
                                        }
                                      }
                                    }
                                  }
                                ]
                              },
                              "subtitle": { "runs": [ { "text": "Artist • 4.2M monthly audience" } ] },
                              "thumbnail": {
                                "musicThumbnailRenderer": {
                                  "thumbnail": { "thumbnails": [ { "url": "https://img/bo.jpg" } ] }
                                }
                              }
                            }
                          },
                          {
                            "musicShelfRenderer": {
                              "contents": [
                                {
                                  "musicResponsiveListItemRenderer": {
                                    "navigationEndpoint": {
                                      "browseEndpoint": {
                                        "browseId": "UC_BMTH_456",
                                        "browseEndpointContextSupportedConfigs": {
                                          "browseEndpointContextMusicConfig": {
                                            "pageType": "MUSIC_PAGE_TYPE_ARTIST"
                                          }
                                        }
                                      }
                                    },
                                    "flexColumns": [
                                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Bring Me The Horizon" } ] } } },
                                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Artist • 12M subscribers" } ] } } }
                                    ]
                                  }
                                }
                              ]
                            }
                          }
                        ]
                      }
                    }
                  }
                }
              ]
            }
          }
        }
        """.trimIndent()

        val artists = MusicSearchClient.parseYtMusicArtistSearchResponse(sampleJson, limit = 10)
        assertEquals(2, artists.size)
        assertEquals("UC_BADOMENS_123", artists[0].browseId)
        assertEquals("Bad Omens", artists[0].name)
        assertEquals("4.2M monthly audience", artists[0].subtitle)
        assertEquals("https://img/bo.jpg", artists[0].thumbnailUrl)
        assertEquals("UC_BMTH_456", artists[1].browseId)
        assertEquals("Bring Me The Horizon", artists[1].name)
        assertEquals("12M subscribers", artists[1].subtitle)
    }

    @Test
    fun parseYtMusicArtistProfileAndAlbumResponse_parsesSongsAlbumsAndRelated() {
        val profileJson = """
        {
          "header": {
            "musicImmersiveHeaderRenderer": {
              "title": { "runs": [ { "text": "Bad Omens" } ] },
              "monthlyListenerCount": { "runs": [ { "text": "4.2M monthly audience" } ] },
              "thumbnail": {
                "musicThumbnailRenderer": {
                  "thumbnail": { "thumbnails": [ { "url": "https://img/bo_banner.jpg" } ] }
                }
              }
            }
          },
          "contents": {
            "singleColumnBrowseResultsRenderer": {
              "tabs": [
                {
                  "tabRenderer": {
                    "content": {
                      "sectionListRenderer": {
                        "contents": [
                          {
                            "musicShelfRenderer": {
                              "contents": [
                                {
                                  "musicResponsiveListItemRenderer": {
                                    "playlistItemData": { "videoId": "jp123456789" },
                                    "flexColumns": [
                                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Just Pretend" } ] } } },
                                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Bad Omens" } ] } } },
                                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "180M plays" } ] } } },
                                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "THE DEATH OF PEACE OF MIND" } ] } } }
                                    ],
                                    "fixedColumns": [
                                      { "musicResponsiveListItemFixedColumnRenderer": { "text": { "runs": [ { "text": "3:24" } ] } } }
                                    ]
                                  }
                                }
                              ]
                            }
                          },
                          {
                            "musicCarouselShelfRenderer": {
                              "contents": [
                                {
                                  "musicTwoRowItemRenderer": {
                                    "title": { "runs": [ { "text": "THE DEATH OF PEACE OF MIND" } ] },
                                    "subtitle": { "runs": [ { "text": "Album • 2022" } ] },
                                    "navigationEndpoint": {
                                      "browseEndpoint": {
                                        "browseId": "MPREb_TDOPOM",
                                        "browseEndpointContextSupportedConfigs": {
                                          "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" }
                                        }
                                      }
                                    }
                                  }
                                },
                                {
                                  "musicTwoRowItemRenderer": {
                                    "title": { "runs": [ { "text": "Spiritbox" } ] },
                                    "subtitle": { "runs": [ { "text": "1.1M subscribers" } ] },
                                    "navigationEndpoint": {
                                      "browseEndpoint": {
                                        "browseId": "UC_SPIRITBOX",
                                        "browseEndpointContextSupportedConfigs": {
                                          "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                                        }
                                      }
                                    }
                                  }
                                }
                              ]
                            }
                          }
                        ]
                      }
                    }
                  }
                }
              ]
            }
          }
        }
        """.trimIndent()

        val profile = MusicSearchClient.parseYtMusicArtistProfileResponse(profileJson, browseId = "UC_BADOMENS_123")
        assertEquals("Bad Omens", profile.name)
        assertEquals("4.2M monthly audience", profile.subtitle)
        assertEquals(1, profile.topSongs.size)
        assertEquals("jp123456789", profile.topSongs[0].videoId)
        assertEquals("Just Pretend", profile.topSongs[0].title)
        assertEquals(204, profile.topSongs[0].durationSec)
        assertEquals(1, profile.albums.size)
        assertEquals("MPREb_TDOPOM", profile.albums[0].browseId)
        assertEquals("2022", profile.albums[0].year)
        assertEquals(1, profile.relatedArtists.size)
        assertEquals("Spiritbox", profile.relatedArtists[0].name)

        val albumJson = """
        {
          "contents": {
            "twoColumnBrowseResultsRenderer": {
              "tabs": [
                {
                  "tabRenderer": {
                    "content": {
                      "sectionListRenderer": {
                        "contents": [
                          {
                            "musicResponsiveHeaderRenderer": {
                              "title": { "runs": [ { "text": "THE DEATH OF PEACE OF MIND" } ] },
                              "straplineTextOne": { "runs": [ { "text": "Bad Omens" } ] },
                              "subtitle": { "runs": [ { "text": "Album • 2022" } ] }
                            }
                          }
                        ]
                      }
                    }
                  }
                }
              ],
              "secondaryContents": {
                "sectionListRenderer": {
                  "contents": [
                    {
                      "musicShelfRenderer": {
                        "contents": [
                          {
                            "musicResponsiveListItemRenderer": {
                              "playlistItemData": { "videoId": "lav12345678" },
                              "flexColumns": [
                                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Like A Villain" } ] } } }
                              ],
                              "fixedColumns": [
                                { "musicResponsiveListItemFixedColumnRenderer": { "text": { "runs": [ { "text": "3:31" } ] } } }
                              ]
                            }
                          }
                        ]
                      }
                    }
                  ]
                }
              }
            }
          }
        }
        """.trimIndent()

        val album = MusicSearchClient.parseYtMusicAlbumResponse(albumJson, browseId = "MPREb_TDOPOM")
        assertEquals("THE DEATH OF PEACE OF MIND", album.title)
        assertEquals("Bad Omens", album.artist)
        assertEquals("2022", album.year)
        assertEquals(1, album.tracks.size)
        assertEquals("Like A Villain", album.tracks[0].title)
        assertEquals("Bad Omens", album.tracks[0].artist)
        assertEquals(211, album.tracks[0].durationSec)
    }

    @Test
    fun selectInlineArtistForSongQuery_placesAtTopForArtistQueryAndBelowFirstSongForMixedQuery() {
        val songs = listOf(
            MusicSearchResult(
                videoId = "jp123456789",
                title = "Just Pretend",
                artist = "Bad Omens",
                artistBrowseId = "UC_BADOMENS_123",
            )
        )
        val artists = listOf(
            com.suzu.downloader.data.model.MusicArtistResult(
                browseId = "UC_BADOMENS_123",
                name = "Bad Omens",
                subtitle = "4.7M monthly audience",
            )
        )

        val mixed = MusicSearchClient.selectInlineArtistForSongQuery("just pretend bad omens", songs, artists)
        org.junit.Assert.assertNotNull(mixed)
        assertEquals("UC_BADOMENS_123", mixed!!.first.browseId)
        assertFalse("Query lagu+artis harus meletakkan kartu artis tepat di bawah lagu #1", mixed.second)

        val artistOnly = MusicSearchClient.selectInlineArtistForSongQuery("bad omens", songs, artists)
        org.junit.Assert.assertNotNull(artistOnly)
        assertTrue("Query nama artis murni harus meletakkan kartu artis di posisi #1", artistOnly!!.second)
    }

    @Test
    fun multiArtistCollaboration_extractsAllArtistLinksAndSupportsFallbackSplitting() {
        val collabSearchJson = """
        {
          "contents": {
            "items": [
              {
                "musicResponsiveListItemRenderer": {
                  "playlistItemData": { "videoId": "van12345678" },
                  "flexColumns": [
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "V.A.N" } ] } } },
                    {
                      "musicResponsiveListItemFlexColumnRenderer": {
                        "text": {
                          "runs": [
                            { "text": "Song" },
                            { "text": " • " },
                            {
                              "text": "Bad Omens",
                              "navigationEndpoint": {
                                "browseEndpoint": {
                                  "browseId": "UC_BO",
                                  "browseEndpointContextSupportedConfigs": {
                                    "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                                  }
                                }
                              }
                            },
                            { "text": " & " },
                            {
                              "text": "Poppy",
                              "navigationEndpoint": {
                                "browseEndpoint": {
                                  "browseId": "UC_POPPY",
                                  "browseEndpointContextSupportedConfigs": {
                                    "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                                  }
                                }
                              }
                            },
                            { "text": " • " },
                            { "text": "4:34" }
                          ]
                        }
                      }
                    }
                  ]
                }
              }
            ]
          }
        }
        """.trimIndent()

        val parsed = MusicSearchClient.parseYtMusicSearchResponse(collabSearchJson, queryForJunkCheck = "Bad Omens Poppy V.A.N")
        assertEquals(1, parsed.size)
        val links = parsed[0].resolvedArtistLinks()
        assertEquals(2, links.size)
        assertEquals("Bad Omens", links[0].name)
        assertEquals("UC_BO", links[0].browseId)
        assertEquals("Poppy", links[1].name)
        assertEquals("UC_POPPY", links[1].browseId)

        // Fallback pemecahan artis untuk hasil YouTube Umum + filter nama label rekaman
        val ytGeneralCollab = MusicSearchResult(
            videoId = "ytgen123456",
            title = "Shame On Me",
            artist = "Thriller Records & Catch Your Breath feat. Rain City Drive",
        )
        assertEquals(
            listOf("Catch Your Breath", "Rain City Drive"),
            ytGeneralCollab.resolvedArtistLinks().map { it.name },
        )

        // Inline artists: kedua kolaborator tampil saat keduanya cocok dengan lagu #1
        val inlineBoth = MusicSearchClient.selectInlineArtistsForSongQuery(
            query = "bad omens poppy van",
            songs = parsed,
            artists = listOf(
                com.suzu.downloader.data.model.MusicArtistResult("UC_BO", "Bad Omens"),
                com.suzu.downloader.data.model.MusicArtistResult("UC_POPPY", "Poppy"),
            ),
            maxCount = 2,
        )
        org.junit.Assert.assertNotNull(inlineBoth)
        assertEquals(listOf("UC_BO", "UC_POPPY"), inlineBoth!!.first.map { it.browseId })
        assertFalse(inlineBoth.second)
    }

    @Test
    fun albumBrowseIdExtractionAndAlbumSearchResponse_parseCorrectly() {
        val songWithAlbumJson = """
        {
          "contents": {
            "items": [
              {
                "musicResponsiveListItemRenderer": {
                  "playlistItemData": { "videoId": "jp123456789" },
                  "flexColumns": [
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Just Pretend" } ] } } },
                    {
                      "musicResponsiveListItemFlexColumnRenderer": {
                        "text": {
                          "runs": [
                            { "text": "Song" },
                            { "text": " • " },
                            { "text": "Bad Omens" },
                            { "text": " • " },
                            {
                              "text": "THE DEATH OF PEACE OF MIND",
                              "navigationEndpoint": {
                                "browseEndpoint": {
                                  "browseId": "MPREb_TDOPOM_99",
                                  "browseEndpointContextSupportedConfigs": {
                                    "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" }
                                  }
                                }
                              }
                            },
                            { "text": " • " },
                            { "text": "3:24" }
                          ]
                        }
                      }
                    }
                  ]
                }
              }
            ]
          }
        }
        """.trimIndent()

        val songs = MusicSearchClient.parseYtMusicSearchResponse(songWithAlbumJson, queryForJunkCheck = "Bad Omens Just Pretend")
        assertEquals(1, songs.size)
        assertEquals("MPREb_TDOPOM_99", songs[0].albumBrowseId)
        assertEquals("THE DEATH OF PEACE OF MIND", songs[0].album)

        val albumSearchJson = """
        {
          "contents": {
            "items": [
              {
                "musicResponsiveListItemRenderer": {
                  "navigationEndpoint": {
                    "browseEndpoint": {
                      "browseId": "MPREb_TDOPOM_99",
                      "browseEndpointContextSupportedConfigs": {
                        "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" }
                      }
                    }
                  },
                  "flexColumns": [
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "THE DEATH OF PEACE OF MIND" } ] } } },
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Album • Bad Omens • 2022" } ] } } }
                  ]
                }
              }
            ]
          }
        }
        """.trimIndent()

        val albums = MusicSearchClient.parseYtMusicAlbumSearchResponse(albumSearchJson, limit = 5)
        assertEquals(1, albums.size)
        assertEquals("MPREb_TDOPOM_99", albums[0].browseId)
        assertEquals("THE DEATH OF PEACE OF MIND", albums[0].title)
        assertEquals("Bad Omens", albums[0].artist)
        assertEquals("2022", albums[0].year)
    }

    @Test
    fun musicRadioRepository_likedSongsAndPlaylistCrudWorkCorrectly() {
        val trackA = AudioQueueItem(
            title = "Just Pretend",
            artist = "Bad Omens",
            sourceUrl = "https://www.youtube.com/watch?v=jp123456789",
            album = "THE DEATH OF PEACE OF MIND",
            albumBrowseId = "MPREb_TDOPOM_99",
        )
        // Like & unlike
        val likedNow = com.suzu.downloader.data.repository.MusicRadioRepository.toggleLikeTrack(trackA)
        assertTrue(likedNow)
        assertTrue(com.suzu.downloader.data.repository.MusicRadioRepository.isTrackLiked(trackA))
        assertTrue(
            com.suzu.downloader.data.repository.MusicRadioRepository.isTrackLiked(
                sourceUrl = "https://music.youtube.com/watch?v=jp123456789",
                artist = "SUMERIAN",
                title = "Bad Omens - Just Pretend",
            )
        )
        val unlikedNow = com.suzu.downloader.data.repository.MusicRadioRepository.toggleLikeTrack(trackA)
        assertFalse(unlikedNow)
        assertFalse(com.suzu.downloader.data.repository.MusicRadioRepository.isTrackLiked(trackA))

        // Create playlist with track, prevent duplicate add, rename, remove track, delete playlist
        val pl = com.suzu.downloader.data.repository.MusicRadioRepository.createPlaylistWithTrack("Rock Favs", trackA)
        org.junit.Assert.assertNotNull(pl)
        assertFalse(com.suzu.downloader.data.repository.MusicRadioRepository.addTrackToPlaylist(pl!!.id, trackA))
        assertTrue(com.suzu.downloader.data.repository.MusicRadioRepository.renamePlaylist(pl.id, "Rock Favorites"))
        val renamed = com.suzu.downloader.data.repository.MusicRadioRepository.savedPlaylists.value.first { it.id == pl.id }
        assertEquals("Rock Favorites", renamed.name)
        assertEquals(1, renamed.items.size)
        assertTrue(com.suzu.downloader.data.repository.MusicRadioRepository.removeTrackFromPlaylist(pl.id, renamed.items.first().id))
        val afterRemove = com.suzu.downloader.data.repository.MusicRadioRepository.savedPlaylists.value.first { it.id == pl.id }
        assertTrue(afterRemove.items.isEmpty())
        com.suzu.downloader.data.repository.MusicRadioRepository.deletePlaylist(pl.id)
    }
}
