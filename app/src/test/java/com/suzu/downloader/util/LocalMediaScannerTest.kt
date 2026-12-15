package com.suzu.downloader.util

import com.suzu.downloader.data.repository.MusicRadioRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocalMediaScannerTest {

    @Before
    fun setUp() {
        MusicRadioRepository.resetForTesting()
    }

    @After
    fun tearDown() {
        MusicRadioRepository.resetForTesting()
    }

    @Test
    fun classifyMediaKind_handlesMimeAndExtensionsAccurately() {
        assertEquals(LocalMediaKind.IMAGE, LocalMediaScanner.classifyMediaKind("IMG_001.HEIC", null))
        assertEquals(LocalMediaKind.IMAGE, LocalMediaScanner.classifyMediaKind("photo.avif", null))
        assertEquals(LocalMediaKind.IMAGE, LocalMediaScanner.classifyMediaKind("no_extension", "image/webp"))
        assertEquals(LocalMediaKind.AUDIO, LocalMediaScanner.classifyMediaKind("track.flac", null))
        assertEquals(LocalMediaKind.AUDIO, LocalMediaScanner.classifyMediaKind("voice.opus", null))
        assertEquals(LocalMediaKind.AUDIO, LocalMediaScanner.classifyMediaKind("blob", "audio/mpeg"))
        assertEquals(LocalMediaKind.VIDEO, LocalMediaScanner.classifyMediaKind("episode01.mkv", null))
        assertEquals(LocalMediaKind.VIDEO, LocalMediaScanner.classifyMediaKind("stream", "video/mp4"))
        assertEquals(LocalMediaKind.UNKNOWN, LocalMediaScanner.classifyMediaKind("notes.pdf", "application/pdf"))
    }

    @Test
    fun parseArtistAndTitleFromFileName_cleansTrackNumbersAndSplitsArtist() {
        assertEquals(
            "YOASOBI" to "Idol",
            LocalMediaScanner.parseArtistAndTitleFromFileName("01 - YOASOBI - Idol.flac"),
        )
        assertEquals(
            "Kenshi Yonezu" to "Kick Back",
            LocalMediaScanner.parseArtistAndTitleFromFileName("[02] Kenshi_Yonezu – Kick_Back.mp3"),
        )
        assertEquals(
            "" to "Unravel Acoustic",
            LocalMediaScanner.parseArtistAndTitleFromFileName("03. Unravel_Acoustic.m4a"),
        )
        assertEquals(
            "Aimer" to "Zankyosanka",
            LocalMediaScanner.parseArtistAndTitleFromFileName("Aimer — Zankyosanka.opus"),
        )
    }

    @Test
    fun extractFolderDisplayNameFromDocId_parsesPrimaryAndSdCardIds() {
        assertEquals(
            "Anime OST",
            LocalMediaScanner.extractFolderDisplayNameFromDocId("primary:Music/Anime OST"),
        )
        assertEquals(
            "FLAC",
            LocalMediaScanner.extractFolderDisplayNameFromDocId("1234-5678:Download/FLAC/"),
        )
        assertEquals(
            "Music",
            LocalMediaScanner.extractFolderDisplayNameFromDocId("primary:Music"),
        )
    }

    @Test
    fun linkedLocalFolders_crudAndDeduplicationWork() {
        val first = MusicRadioRepository.linkLocalFolder(
            treeUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FJPop",
            displayName = "JPop",
            trackCount = 12,
        )
        assertEquals(1, MusicRadioRepository.linkedLocalFolders.value.size)
        assertEquals(12, first.trackCount)

        // Linking same treeUri updates existing entry instead of duplicating
        val updated = MusicRadioRepository.linkLocalFolder(
            treeUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FJPop",
            displayName = "JPop Updated",
            trackCount = 18,
        )
        assertEquals(1, MusicRadioRepository.linkedLocalFolders.value.size)
        assertEquals(first.id, updated.id)
        assertEquals("JPop Updated", updated.displayName)
        assertEquals(18, updated.trackCount)

        MusicRadioRepository.updateLinkedFolderTrackCount(first.id, 25)
        assertEquals(25, MusicRadioRepository.linkedLocalFolders.value.first().trackCount)

        MusicRadioRepository.removeLinkedLocalFolder(first.id)
        assertTrue(MusicRadioRepository.linkedLocalFolders.value.isEmpty())
    }
}
