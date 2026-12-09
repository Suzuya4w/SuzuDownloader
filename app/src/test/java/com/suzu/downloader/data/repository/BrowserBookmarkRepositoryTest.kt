package com.suzu.downloader.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BrowserBookmarkRepositoryTest {

    @Before
    fun setUp() {
        BrowserBookmarkRepository.resetForTest()
    }

    @Test
    fun toggleBookmark_addsAndRemovesMatchingUrlsIgnoringTrailingSlash() {
        val added = BrowserBookmarkRepository.toggleBookmark("Anime Hub", "https://example.com/anime/")
        assertTrue(added)
        assertTrue(BrowserBookmarkRepository.isBookmarked("https://example.com/anime"))
        assertEquals(1, BrowserBookmarkRepository.bookmarks.value.size)

        val removed = BrowserBookmarkRepository.toggleBookmark("Anime Hub", "https://example.com/anime")
        assertFalse(removed)
        assertFalse(BrowserBookmarkRepository.isBookmarked("https://example.com/anime/"))
        assertTrue(BrowserBookmarkRepository.bookmarks.value.isEmpty())
    }

    @Test
    fun toggleBookmark_ignoresNonHttpUrlsAndUsesDomainFallbackTitle() {
        assertFalse(BrowserBookmarkRepository.toggleBookmark("Blank", "about:blank"))
        assertFalse(BrowserBookmarkRepository.toggleBookmark("JS", "javascript:void(0)"))

        assertTrue(BrowserBookmarkRepository.toggleBookmark("", "https://www.example.org/watch"))
        assertEquals("example.org", BrowserBookmarkRepository.bookmarks.value.first().title)
    }

    @Test
    fun serializeAndParseBookmarks_roundTripsAndDeduplicates() {
        val sample = listOf(
            BrowserBookmark(id = "1", title = "Site A", url = "https://a.example.com/", createdAt = 100L),
            BrowserBookmark(id = "2", title = "Site A Dup", url = "https://a.example.com", createdAt = 200L),
            BrowserBookmark(id = "3", title = "Site B", url = "https://b.example.com/path", createdAt = 300L),
        )
        val raw = BrowserBookmarkRepository.serializeBookmarks(sample)
        val parsed = BrowserBookmarkRepository.parseBookmarks(raw)

        assertEquals(2, parsed.size)
        assertEquals("Site A", parsed[0].title)
        assertEquals("https://b.example.com/path", parsed[1].url)
    }

    @Test
    fun renameAndImportMerge_preservesExistingAndAddsNew() {
        BrowserBookmarkRepository.toggleBookmark("Old Name", "https://site1.test")
        val id = BrowserBookmarkRepository.bookmarks.value.first().id
        BrowserBookmarkRepository.renameBookmark(id, "Renamed Site")
        assertEquals("Renamed Site", BrowserBookmarkRepository.bookmarks.value.first().title)

        val addedCount = BrowserBookmarkRepository.replaceAllForImport(
            imported = listOf(
                BrowserBookmark(title = "Duplicate", url = "https://site1.test/"),
                BrowserBookmark(title = "Site 2", url = "https://site2.test"),
            ),
            mergeExisting = true,
        )
        assertEquals(1, addedCount)
        assertEquals(2, BrowserBookmarkRepository.bookmarks.value.size)
    }
}
