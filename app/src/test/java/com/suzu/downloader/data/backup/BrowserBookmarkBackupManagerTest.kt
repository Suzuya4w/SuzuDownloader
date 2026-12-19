package com.suzu.downloader.data.backup

import com.suzu.downloader.data.repository.BrowserBookmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserBookmarkBackupManagerTest {

    @Test
    fun jsonRoundTrip_andFullBackupEnvelope_parseCorrectly() {
        val sample = listOf(
            BrowserBookmark(id = "1", title = "YouTube", url = "https://www.youtube.com/", createdAt = 1_700_000_000_000L),
            BrowserBookmark(id = "2", title = "GitHub", url = "https://github.com/Suzuya4w", createdAt = 1_700_000_100_000L),
        )
        val jsonText = BrowserBookmarkBackupManager.buildBackupJson(sample, exportedAt = 1_700_000_200_000L).toString(2)
        val parsed = BrowserBookmarkBackupManager.parseImportContent(jsonText)
        assertEquals(2, parsed.size)
        assertEquals("YouTube", parsed[0].title)
        assertEquals("https://github.com/Suzuya4w", parsed[1].url)

        // Full Backup v2 envelope key ("browserBookmarks")
        val fullEnvelope = """{"format":"suzu_full_backup","browserBookmarks":[{"title":"Docs","url":"https://developer.android.com"}]}"""
        val parsedFull = BrowserBookmarkBackupManager.parseImportContent(fullEnvelope)
        assertEquals(1, parsedFull.size)
        assertEquals("Docs", parsedFull[0].title)
    }

    @Test
    fun htmlNetscapeRoundTrip_escapesAndParsesChromeFirefoxFormat() {
        val sample = listOf(
            BrowserBookmark(
                id = "a",
                title = "Anime & Manga <HD>",
                url = "https://example.com/watch?a=1&b=2",
                createdAt = 1_700_000_000_000L,
            ),
            BrowserBookmark(
                id = "b",
                title = "Music Hub",
                url = "https://music.youtube.com",
                createdAt = 1_700_000_500_000L,
            ),
        )
        val html = BrowserBookmarkBackupManager.buildHtmlBookmarks(sample)
        assertTrue(html.contains("<!DOCTYPE NETSCAPE-Bookmark-file-1>"))
        assertTrue(html.contains("Anime &amp; Manga &lt;HD&gt;"))

        val parsed = BrowserBookmarkBackupManager.parseImportContent(html)
        assertEquals(2, parsed.size)
        assertEquals("Anime & Manga <HD>", parsed[0].title)
        assertEquals("https://example.com/watch?a=1&b=2", parsed[0].url)
        assertEquals(1_700_000_000_000L, parsed[0].createdAt)
        assertEquals("Music Hub", parsed[1].title)
    }

    @Test
    fun plainTextImport_parsesTitlesDeduplicatesAndSkipsInvalidLines() {
        val raw = """
            # My favorite links
            Cool Site | https://cool.example.com/page
            https://cool.example.com/page/
            Just A Link - https://another.example.org/videos
            not a url line
        """.trimIndent()

        val parsed = BrowserBookmarkBackupManager.parseImportContent(raw)
        assertEquals(2, parsed.size)
        assertEquals("Cool Site", parsed[0].title)
        assertEquals("https://cool.example.com/page", parsed[0].url)
        assertEquals("Just A Link", parsed[1].title)
        assertEquals("https://another.example.org/videos", parsed[1].url)
    }

    @Test
    fun selectLatestAutoBackupCandidate_prefersNewestValidSnapshot() {
        val older = BrowserBookmarkBackupManager.buildBackupJson(
            listOf(BrowserBookmark(title = "Old", url = "https://old.example.com")),
            exportedAt = 1_000L,
        ).toString()
        val newer = BrowserBookmarkBackupManager.buildBackupJson(
            listOf(
                BrowserBookmark(title = "New 1", url = "https://new1.example.com"),
                BrowserBookmark(title = "New 2", url = "https://new2.example.com"),
            ),
            exportedAt = 5_000L,
        ).toString()
        val empty = BrowserBookmarkBackupManager.buildBackupJson(emptyList(), exportedAt = 9_999L).toString()

        val winner = BrowserBookmarkBackupManager.selectLatestAutoBackupCandidate(
            listOf(
                "corrupt" to "{broken json",
                "empty" to empty,
                "older" to older,
                "newer" to newer,
            )
        )
        assertNotNull(winner)
        assertEquals("newer", winner!!.locationLabel)
        assertEquals(2, winner.bookmarks.size)
        assertEquals(5_000L, winner.exportedAtMs)
    }

    @Test
    fun matchesAutoBackupFileName_matchesCanonicalAndNumberedVariantsOnly() {
        assertTrue(BrowserBookmarkBackupManager.matchesAutoBackupFileName("suzu_browser_bookmarks_auto.json"))
        assertTrue(BrowserBookmarkBackupManager.matchesAutoBackupFileName("suzu_browser_bookmarks_auto (1).json"))
        assertTrue(BrowserBookmarkBackupManager.matchesAutoBackupFileName("SUZU_BROWSER_BOOKMARKS_AUTO (2).JSON"))
        assertFalse(BrowserBookmarkBackupManager.matchesAutoBackupFileName("suzu_browser_bookmarks_auto.json.tmp"))
        assertFalse(BrowserBookmarkBackupManager.matchesAutoBackupFileName("suzu_music_playlists_auto.json"))
    }

    @Test
    fun shouldAutoRestoreOnStartup_onlyRunsOnCleanFreshInstall() {
        assertTrue(
            BrowserBookmarkBackupManager.shouldAutoRestoreOnStartup(
                alreadyAttempted = false,
                explicitlyCleared = false,
                localBookmarksEmpty = true,
                lastAutoBackupTs = 0L,
            )
        )
        assertFalse(
            BrowserBookmarkBackupManager.shouldAutoRestoreOnStartup(
                alreadyAttempted = true,
                explicitlyCleared = false,
                localBookmarksEmpty = true,
                lastAutoBackupTs = 0L,
            )
        )
        assertFalse(
            BrowserBookmarkBackupManager.shouldAutoRestoreOnStartup(
                alreadyAttempted = false,
                explicitlyCleared = true,
                localBookmarksEmpty = true,
                lastAutoBackupTs = 0L,
            )
        )
        assertFalse(
            BrowserBookmarkBackupManager.shouldAutoRestoreOnStartup(
                alreadyAttempted = false,
                explicitlyCleared = false,
                localBookmarksEmpty = false,
                lastAutoBackupTs = 0L,
            )
        )
        assertFalse(
            BrowserBookmarkBackupManager.shouldAutoRestoreOnStartup(
                alreadyAttempted = false,
                explicitlyCleared = false,
                localBookmarksEmpty = true,
                lastAutoBackupTs = 1_700_000_000_000L,
            )
        )
    }
}
