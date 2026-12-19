package com.suzu.downloader.data.backup

import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.MusicArtistLink
import com.suzu.downloader.data.model.RadioMood
import com.suzu.downloader.data.model.SavedMusicPlaylist
import com.suzu.downloader.data.repository.MusicRadioRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MusicPlaylistBackupTest {

    @Before
    fun setUp() {
        MusicRadioRepository.resetForTesting()
    }

    @After
    fun tearDown() {
        MusicRadioRepository.resetForTesting()
    }

    @Test
    fun buildAndParseBackupJson_roundTripsFullCollectionAndMetadata() {
        val track = AudioQueueItem(
            id = "t1",
            title = "Night Drive",
            artist = "Synthwave Artist",
            sourceUrl = "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            localUri = "content://media/external/audio/media/99",
            durationSec = 213,
            thumbnailUrl = "https://img.example.com/1.jpg",
            reasonLabel = "YouTube Music",
            album = "Midnight EP",
            albumBrowseId = "MPREb_12345",
            artistLinks = listOf(MusicArtistLink(name = "Synthwave Artist", browseId = "UC123")),
        )
        val playlist = SavedMusicPlaylist(
            id = "pl_1",
            name = "Late Night",
            createdAt = 1700000000000L,
            items = listOf(track),
        )

        val json = MusicPlaylistBackupManager.buildBackupJson(
            playlists = listOf(playlist),
            likedSongs = listOf(track),
            likedSeeds = listOf("Synthwave Artist - Night Drive"),
            dislikedArtists = setOf("Blocked Band"),
            radioMood = RadioMood.DISCOVER,
            isSinglePlaylistExport = false,
            includesLikedSongs = true,
            exportedAt = 1700000005000L,
        )

        val parsed = MusicPlaylistBackupManager.parseBackupJson(json.toString())
        assertEquals(1, parsed.savedPlaylists.size)
        assertEquals("Late Night", parsed.savedPlaylists[0].name)
        assertEquals(1, parsed.savedPlaylists[0].items.size)
        assertEquals("Midnight EP", parsed.savedPlaylists[0].items[0].album)
        assertEquals("UC123", parsed.savedPlaylists[0].items[0].artistLinks.first().browseId)
        assertEquals(1, parsed.likedSongs.size)
        assertEquals(listOf("Synthwave Artist - Night Drive"), parsed.likedSeeds)
        assertEquals(setOf("Blocked Band"), parsed.dislikedArtists)
        assertEquals(RadioMood.DISCOVER, parsed.radioMood)
        assertTrue(parsed.includesLikedSongs)
        assertFalse(parsed.isSinglePlaylistExport)
    }

    @Test
    fun parseBackupJson_supportsFullBackupV2Envelope() {
        val track = AudioQueueItem(
            id = "t2",
            title = "Starlight",
            artist = "Muse",
            sourceUrl = "https://www.youtube.com/watch?v=Pgum6OT_VH8",
        )
        val musicJson = MusicPlaylistBackupManager.buildBackupJson(
            playlists = listOf(SavedMusicPlaylist(id = "pl_full", name = "Rock Mix", items = listOf(track))),
            likedSongs = listOf(track),
            includesLikedSongs = true,
        )
        val fullEnvelope = HistoryBackupManager.buildFullBackupEnvelope(
            historyList = emptyList(),
            extras = HistoryBackupManager.FullBackupExtras(musicRadio = musicJson),
        )

        val parsed = MusicPlaylistBackupManager.parseBackupJson(fullEnvelope.toString())
        assertEquals(1, parsed.savedPlaylists.size)
        assertEquals("Rock Mix", parsed.savedPlaylists[0].name)
        assertEquals(1, parsed.likedSongs.size)
    }

    @Test
    fun relinkPayloadLocalUris_preservesValid_relinksByVideoIdOrTitle_andClearsDeadUris() {
        val validTrack = AudioQueueItem(
            id = "a",
            title = "Still Here",
            artist = "Artist A",
            sourceUrl = "https://www.youtube.com/watch?v=aaaaaaaaaaa",
            localUri = "content://media/external/audio/media/10",
        )
        val relinkByVideoIdTrack = AudioQueueItem(
            id = "b",
            title = "Moved Phone Track",
            artist = "Artist B",
            sourceUrl = "https://music.youtube.com/watch?v=bbbbbbbbbbb",
            localUri = "content://old_device/audio/20",
        )
        val relinkByNameTrack = AudioQueueItem(
            id = "c",
            title = "Golden Hour",
            artist = "JVKE",
            sourceUrl = "https://music.youtube.com/watch?v=ccccccccccc",
            localUri = "content://old_device/audio/30",
        )
        val streamFallbackTrack = AudioQueueItem(
            id = "d",
            title = "Cloud Only",
            artist = "Artist D",
            sourceUrl = "https://music.youtube.com/watch?v=ddddddddddd",
            localUri = "content://old_device/audio/40",
        )

        val payload = MusicPlaylistBackupManager.MusicBackupPayload(
            savedPlaylists = listOf(
                SavedMusicPlaylist(
                    id = "pl_relink",
                    name = "Mixed",
                    items = listOf(validTrack, relinkByVideoIdTrack, relinkByNameTrack, streamFallbackTrack),
                )
            ),
            likedSongs = listOf(relinkByVideoIdTrack),
            includesLikedSongs = true,
        )

        val newDeviceHistory = listOf(
            DownloadHistoryEntity(
                id = 1L,
                fileName = "OtherFilename.m4a",
                platform = "YouTube",
                mediaUri = "content://new_device/audio/200",
                isVideo = false,
                isAudioOnly = true,
                status = "COMPLETED",
                sourceUrl = "https://youtu.be/bbbbbbbbbbb",
            ),
            DownloadHistoryEntity(
                id = 2L,
                fileName = "JVKE - Golden Hour.opus",
                platform = "YouTube",
                mediaUri = "content://new_device/audio/300",
                isVideo = false,
                isAudioOnly = true,
                status = "COMPLETED",
                sourceUrl = null,
            ),
        )

        val reachable = setOf(
            "content://media/external/audio/media/10",
            "content://new_device/audio/200",
            "content://new_device/audio/300",
        )

        val (relinked, relinkedCount) = MusicPlaylistBackupManager.relinkPayloadLocalUris(
            payload = payload,
            localHistory = newDeviceHistory,
            isUriReachable = { it in reachable },
        )

        val items = relinked.savedPlaylists[0].items
        assertEquals("content://media/external/audio/media/10", items[0].localUri)
        assertEquals("content://new_device/audio/200", items[1].localUri)
        assertEquals("content://new_device/audio/300", items[2].localUri)
        assertNull(items[3].localUri)
        assertEquals("content://new_device/audio/200", relinked.likedSongs[0].localUri)
        // 2 relinked in playlist + 1 relinked in likedSongs
        assertEquals(3, relinkedCount)
    }

    @Test
    fun importMusicData_mergePreservesExistingAndDeduplicatesTracks() {
        val existingTrack = AudioQueueItem(
            id = "e1",
            title = "Song One",
            artist = "Band A",
            sourceUrl = "https://music.youtube.com/watch?v=11111111111",
        )
        val keepOnlyLocalPl = SavedMusicPlaylist(
            id = "pl_local",
            name = "Keep Me",
            items = listOf(existingTrack),
        )
        val sharedPl = SavedMusicPlaylist(
            id = "pl_shared",
            name = "Favorites",
            items = listOf(existingTrack),
        )

        MusicRadioRepository.importMusicData(
            incomingPlaylists = listOf(keepOnlyLocalPl, sharedPl),
            incomingLikedSongs = listOf(existingTrack),
            mergeExisting = false,
        )

        val duplicateSameVideo = AudioQueueItem(
            id = "dup1",
            title = "Song One (Official Audio)",
            artist = "Band A",
            sourceUrl = "https://youtu.be/11111111111",
            localUri = "content://new_local/111",
        )
        val brandNewTrack = AudioQueueItem(
            id = "n2",
            title = "Song Two",
            artist = "Band B",
            sourceUrl = "https://music.youtube.com/watch?v=22222222222",
        )
        val incomingSharedByName = SavedMusicPlaylist(
            id = "different_id_same_name",
            name = "favorites",
            items = listOf(duplicateSameVideo, brandNewTrack),
        )
        val incomingBrandNewPl = SavedMusicPlaylist(
            id = "pl_new",
            name = "Workout",
            items = listOf(brandNewTrack),
        )

        val stats = MusicRadioRepository.importMusicData(
            incomingPlaylists = listOf(incomingSharedByName, incomingBrandNewPl),
            incomingLikedSongs = listOf(duplicateSameVideo, brandNewTrack),
            mergeExisting = true,
        )

        val allPlaylists = MusicRadioRepository.savedPlaylists.value
        assertEquals(3, allPlaylists.size)
        assertTrue(allPlaylists.any { it.name == "Keep Me" })
        val mergedFav = allPlaylists.first { it.name.equals("Favorites", ignoreCase = true) }
        assertEquals(2, mergedFav.items.size)
        // Duplicate track upgraded with newly available localUri
        assertEquals("content://new_local/111", mergedFav.items[0].localUri)
        assertEquals(2, MusicRadioRepository.likedSongs.value.size)
        assertEquals(2, stats.playlistsImported)
        assertEquals(2, stats.tracksAdded)
        assertEquals(1, stats.likedSongsAdded)
    }

    @Test
    fun importMusicData_replaceOverwritesPlaylistsCleanly() {
        val oldTrack = AudioQueueItem(
            id = "o1",
            title = "Old Song",
            artist = "Old Artist",
            sourceUrl = "https://music.youtube.com/watch?v=00000000000",
        )
        val newTrack = AudioQueueItem(
            id = "n1",
            title = "New Song",
            artist = "New Artist",
            sourceUrl = "https://music.youtube.com/watch?v=99999999999",
        )
        MusicRadioRepository.importMusicData(
            incomingPlaylists = listOf(SavedMusicPlaylist(id = "old", name = "Old", items = listOf(oldTrack))),
            incomingLikedSongs = listOf(oldTrack),
            mergeExisting = false,
        )

        MusicRadioRepository.importMusicData(
            incomingPlaylists = listOf(SavedMusicPlaylist(id = "new", name = "Fresh", items = listOf(newTrack))),
            incomingLikedSongs = emptyList(),
            mergeExisting = false,
            replaceLikedSongsWhenNotMerging = false, // single-playlist export shouldn't wipe liked songs
        )

        assertEquals(1, MusicRadioRepository.savedPlaylists.value.size)
        assertEquals("Fresh", MusicRadioRepository.savedPlaylists.value[0].name)
        // Liked songs preserved when backup didn't include likedSongs
        assertEquals(1, MusicRadioRepository.likedSongs.value.size)
    }

    @Test
    fun m3u8ExportAndImport_roundTripsPlaylistMetadataAndDurations() {
        val tracks = listOf(
            AudioQueueItem(
                id = "m1",
                title = "Blinding Lights",
                artist = "The Weeknd",
                sourceUrl = "https://music.youtube.com/watch?v=4NRXx6U8ABQ",
                durationSec = 200,
            ),
            AudioQueueItem(
                id = "m2",
                title = "Local Beat",
                artist = "DJ Local",
                sourceUrl = "content://media/external/audio/media/555",
                localUri = "content://media/external/audio/media/555",
                durationSec = null,
            ),
        )

        val m3u8 = MusicPlaylistBackupManager.buildM3u8Content("Night Cruiser", tracks)
        assertTrue(m3u8.startsWith("#EXTM3U"))
        assertTrue(m3u8.contains("#PLAYLIST:Night Cruiser"))
        assertTrue(m3u8.contains("#EXTINF:200,The Weeknd - Blinding Lights"))
        assertTrue(m3u8.contains("#EXTINF:-1,DJ Local - Local Beat"))

        val parsed = MusicPlaylistBackupManager.parseM3u8Content(m3u8, fallbackPlaylistName = "Fallback")
        assertEquals(1, parsed.savedPlaylists.size)
        val pl = parsed.savedPlaylists[0]
        assertEquals("Night Cruiser", pl.name)
        assertEquals(2, pl.items.size)
        assertEquals("The Weeknd", pl.items[0].artist)
        assertEquals("Blinding Lights", pl.items[0].title)
        assertEquals(200, pl.items[0].durationSec)
        assertEquals("https://music.youtube.com/watch?v=4NRXx6U8ABQ", pl.items[0].sourceUrl)
        assertNull(pl.items[0].localUri)
        assertEquals("content://media/external/audio/media/555", pl.items[1].localUri)
    }

    @Test
    fun shareAndCopyTracklistText_formatsCleanlyAndWorksWithBulkImport() {
        val tracks = listOf(
            AudioQueueItem(
                id = "s1",
                title = "Numb",
                artist = "Linkin Park",
                sourceUrl = "https://music.youtube.com/watch?v=kXYiU_JCYtU",
            ),
            AudioQueueItem(
                id = "s2",
                title = "Offline Demo",
                artist = "Indie Band",
                sourceUrl = "content://media/external/audio/media/77",
            ),
        )

        val shareText = MusicPlaylistBackupManager.buildShareText("Road Trip", tracks)
        assertTrue(shareText.contains("Road Trip (2)"))
        assertTrue(shareText.contains("1. Linkin Park - Numb"))
        assertTrue(shareText.contains("https://music.youtube.com/watch?v=kXYiU_JCYtU"))
        assertTrue(shareText.contains("2. Indie Band - Offline Demo"))
        assertFalse(shareText.contains("content://media"))

        val copyText = MusicPlaylistBackupManager.buildCopyTracklistText(tracks)
        assertEquals("1. Linkin Park - Numb\n2. Indie Band - Offline Demo", copyText)
        val bulkQueries = com.suzu.downloader.music.SmartRadioEngine.parseBulkInput(copyText)
        assertEquals(listOf("Linkin Park - Numb", "Indie Band - Offline Demo"), bulkQueries)
    }

    @Test
    fun selectLatestAutoBackupCandidate_picksNewestValidNonEmptySnapshot() {
        val olderJson = MusicPlaylistBackupManager.buildBackupJson(
            playlists = listOf(
                SavedMusicPlaylist(
                    id = "old",
                    name = "Older Mix",
                    items = listOf(AudioQueueItem(title = "Old", artist = "A", sourceUrl = "https://youtu.be/11111111111")),
                )
            ),
            exportedAt = 1700000001000L,
        ).toString()

        val newerJson = MusicPlaylistBackupManager.buildBackupJson(
            playlists = listOf(
                SavedMusicPlaylist(
                    id = "new",
                    name = "Newest Mix",
                    items = listOf(AudioQueueItem(title = "New", artist = "B", sourceUrl = "https://youtu.be/22222222222")),
                )
            ),
            exportedAt = 1700000099000L,
        ).toString()

        val emptyFutureJson = MusicPlaylistBackupManager.buildBackupJson(
            playlists = emptyList(),
            likedSongs = emptyList(),
            exportedAt = 1800000000000L,
        ).toString()

        val selected = MusicPlaylistBackupManager.selectLatestAutoBackupCandidate(
            listOf(
                "corrupt.json" to "{not valid json",
                "Download/old.json" to olderJson,
                "SAF/newest.json" to newerJson,
                "Download/empty.json" to emptyFutureJson,
            )
        )

        assertTrue(selected != null)
        assertEquals("SAF/newest.json", selected!!.locationLabel)
        assertEquals(1700000099000L, selected.exportedAtMs)
        assertEquals("Newest Mix", selected.payload.savedPlaylists.first().name)
    }

    @Test
    fun syncLocalUrisWithHistory_linksNewlyDownloadedAndClearsDeletedLocalFiles() {
        val onlineTrack = AudioQueueItem(
            id = "on1",
            title = "Yellow",
            artist = "Coldplay",
            sourceUrl = "https://music.youtube.com/watch?v=yKNxeF4KMsY",
            localUri = null,
        )
        val deletedLocalTrack = AudioQueueItem(
            id = "del1",
            title = "Gone Local",
            artist = "Artist X",
            sourceUrl = "https://music.youtube.com/watch?v=xxxxxxxxxxx",
            localUri = "content://media/external/audio/media/9999",
        )
        MusicRadioRepository.importMusicData(
            incomingPlaylists = listOf(
                SavedMusicPlaylist(id = "pl_sync", name = "Sync Test", items = listOf(onlineTrack, deletedLocalTrack))
            ),
            incomingLikedSongs = listOf(onlineTrack),
            mergeExisting = false,
        )

        val history = listOf(
            DownloadHistoryEntity(
                id = 10L,
                fileName = "Coldplay - Yellow.m4a",
                platform = "YouTube",
                mediaUri = "content://media/external/audio/media/501",
                isVideo = false,
                isAudioOnly = true,
                status = "COMPLETED",
                sourceUrl = "https://youtu.be/yKNxeF4KMsY",
            )
        )

        val changed = MusicRadioRepository.syncLocalUrisWithHistory(
            localHistory = history,
            isUriReachable = { it == "content://media/external/audio/media/501" },
        )

        // 1 newly linked in playlist + 1 deleted cleared in playlist + 1 newly linked in likedSongs
        assertEquals(3, changed)
        val plItems = MusicRadioRepository.savedPlaylists.value.first().items
        assertEquals("content://media/external/audio/media/501", plItems[0].localUri)
        assertNull(plItems[1].localUri)
        assertEquals("content://media/external/audio/media/501", MusicRadioRepository.likedSongs.value.first().localUri)

        // Second sync with identical state should report 0 changes
        val changedAgain = MusicRadioRepository.syncLocalUrisWithHistory(
            localHistory = history,
            isUriReachable = { it == "content://media/external/audio/media/501" },
        )
        assertEquals(0, changedAgain)
    }

    @Test
    fun classifyAndParseImportText_detectsPlainTextAndShareTextCleanly() {
        val plainTxt = """
            1. Linkin Park - Numb
            2. Coldplay - Yellow
            3. The Weeknd - Blinding Lights
        """.trimIndent()

        val plainResult = MusicPlaylistBackupManager.classifyAndParseImportText(plainTxt, fileName = "My Gym List.txt")
        assertTrue(plainResult is MusicPlaylistBackupManager.ParsedImportFile.PlainTextTracklist)
        val plain = plainResult as MusicPlaylistBackupManager.ParsedImportFile.PlainTextTracklist
        assertEquals("My Gym List", plain.suggestedPlaylistName)
        assertEquals(3, plain.queryCount)

        val sharedText = """
            🎵 Road Trip (2)

            1. Linkin Park - Numb
               https://music.youtube.com/watch?v=kXYiU_JCYtU
            2. Coldplay - Yellow
               https://music.youtube.com/watch?v=yKNxeF4KMsY
        """.trimIndent()

        val sharedResult = MusicPlaylistBackupManager.classifyAndParseImportText(sharedText, fileName = "shared.txt")
        assertTrue(sharedResult is MusicPlaylistBackupManager.ParsedImportFile.PlainTextTracklist)
        val shared = sharedResult as MusicPlaylistBackupManager.ParsedImportFile.PlainTextTracklist
        assertEquals("Road Trip", shared.suggestedPlaylistName)
        // Title + URL pairs deduplicated to 2 URL queries (not 4!)
        assertEquals(2, shared.queryCount)
    }

    @Test
    fun shouldAutoRestoreOnStartup_onlyRunsOnCleanFreshInstallWhenEnabled() {
        assertTrue(
            MusicPlaylistBackupManager.shouldAutoRestoreOnStartup(
                autoRestoreEnabled = true,
                alreadyAttempted = false,
                explicitlyCleared = false,
                localPlaylistsEmpty = true,
                localLikedEmpty = true,
                lastAutoBackupTs = 0L,
            )
        )
        // Disabled by user toggle
        assertFalse(
            MusicPlaylistBackupManager.shouldAutoRestoreOnStartup(
                autoRestoreEnabled = false,
                alreadyAttempted = false,
                explicitlyCleared = false,
                localPlaylistsEmpty = true,
                localLikedEmpty = true,
                lastAutoBackupTs = 0L,
            )
        )
        // Already attempted in this install
        assertFalse(
            MusicPlaylistBackupManager.shouldAutoRestoreOnStartup(
                autoRestoreEnabled = true,
                alreadyAttempted = true,
                explicitlyCleared = false,
                localPlaylistsEmpty = true,
                localLikedEmpty = true,
                lastAutoBackupTs = 0L,
            )
        )
        // User intentionally cleared playlists/likes -> must NOT resurrect
        assertFalse(
            MusicPlaylistBackupManager.shouldAutoRestoreOnStartup(
                autoRestoreEnabled = true,
                alreadyAttempted = false,
                explicitlyCleared = true,
                localPlaylistsEmpty = true,
                localLikedEmpty = true,
                lastAutoBackupTs = 0L,
            )
        )
        // Existing install already wrote a backup before
        assertFalse(
            MusicPlaylistBackupManager.shouldAutoRestoreOnStartup(
                autoRestoreEnabled = true,
                alreadyAttempted = false,
                explicitlyCleared = false,
                localPlaylistsEmpty = true,
                localLikedEmpty = true,
                lastAutoBackupTs = 1_700_000_000_000L,
            )
        )
        // Already has liked songs -> must NOT run auto-restore
        assertFalse(
            MusicPlaylistBackupManager.shouldAutoRestoreOnStartup(
                autoRestoreEnabled = true,
                alreadyAttempted = false,
                explicitlyCleared = false,
                localPlaylistsEmpty = true,
                localLikedEmpty = false,
                lastAutoBackupTs = 0L,
            )
        )
    }

    @Test
    fun matchesAutoBackupFileName_matchesCanonicalAndNumberedVariantsOnly() {
        assertTrue(MusicPlaylistBackupManager.matchesAutoBackupFileName("suzu_music_playlists_auto.json"))
        assertTrue(MusicPlaylistBackupManager.matchesAutoBackupFileName("suzu_music_playlists_auto (1).json"))
        assertTrue(MusicPlaylistBackupManager.matchesAutoBackupFileName("SUZU_MUSIC_PLAYLISTS_AUTO (2).JSON"))
        assertFalse(MusicPlaylistBackupManager.matchesAutoBackupFileName("suzu_music_playlists_auto.json.tmp"))
        assertFalse(MusicPlaylistBackupManager.matchesAutoBackupFileName("suzu_history_index.json"))
        assertFalse(MusicPlaylistBackupManager.matchesAutoBackupFileName("suzu_browser_bookmarks_auto.json"))
    }

    @Test
    fun selectLatestAutoBackupCandidate_picksNewerLikedSongsSnapshotOverOlderFile() {
        val olderJson = MusicPlaylistBackupManager.buildBackupJson(
            playlists = emptyList(),
            likedSongs = listOf(
                AudioQueueItem(title = "Old Liked", artist = "Artist 1", sourceUrl = "https://youtu.be/11111111111")
            ),
            includesLikedSongs = true,
            exportedAt = 1700000001000L,
        ).toString()

        val newerNumberedJson = MusicPlaylistBackupManager.buildBackupJson(
            playlists = emptyList(),
            likedSongs = listOf(
                AudioQueueItem(title = "Old Liked", artist = "Artist 1", sourceUrl = "https://youtu.be/11111111111"),
                AudioQueueItem(title = "New Liked", artist = "Artist 2", sourceUrl = "https://youtu.be/22222222222"),
            ),
            includesLikedSongs = true,
            exportedAt = 1700000050000L,
        ).toString()

        val selected = MusicPlaylistBackupManager.selectLatestAutoBackupCandidate(
            listOf(
                "Download/SuzuDownloader/suzu_music_playlists_auto.json" to olderJson,
                "Download/SuzuDownloader/suzu_music_playlists_auto (1).json" to newerNumberedJson,
            )
        )

        assertTrue(selected != null)
        assertEquals("Download/SuzuDownloader/suzu_music_playlists_auto (1).json", selected!!.locationLabel)
        assertEquals(2, selected.payload.likedSongs.size)
        assertEquals("New Liked", selected.payload.likedSongs[1].title)
    }
}
