package com.suzu.downloader.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNameFormatterTest {

    @Test
    fun format_defaultTemplate_producesExpectedStructure() {
        val formatted = FileNameFormatter.format(
            template = FileNameFormatter.DEFAULT_TEMPLATE,
            title = "Awesome Video",
            platform = "YouTube",
            timestamp = 1700000000000L,
            ext = "mp4",
        )
        assertEquals("Suzu_YouTube_Awesome_Video_1700000000000.mp4", formatted)
    }

    @Test
    fun format_collapsesEmptyTokensAndOrphanSeparators() {
        // Template has author and quality, but both are empty/null
        val template = "[{platform}] - [{author}] - {title} ({quality})"
        val formatted = FileNameFormatter.format(
            template = template,
            title = "My Song",
            platform = "Direct",
            author = null,
            quality = null,
            ext = "mp3",
        )
        // Should collapse orphan empty brackets and dashes
        assertEquals("[Direct] - My Song.mp3", formatted)
    }

    @Test
    fun format_sanitizesIllegalFilesystemCharacters() {
        val dangerousTitle = "Video/With:Illegal*Chars?|<Here>"
        val formatted = FileNameFormatter.format(
            template = "{title}",
            title = dangerousTitle,
            platform = "Direct",
            ext = "mp4",
        )
        assertFalse(formatted.contains("/"))
        assertFalse(formatted.contains(":"))
        assertFalse(formatted.contains("*"))
        assertFalse(formatted.contains("?"))
        assertFalse(formatted.contains("<"))
        assertFalse(formatted.contains(">"))
        assertFalse(formatted.contains("|"))
    }

    @Test
    fun format_replacesQualityAndAuthorProperly() {
        val template = "{author}_{title}_{quality}"
        val formatted = FileNameFormatter.format(
            template = template,
            title = "Tutorial Part 1",
            platform = "YouTube",
            author = "TechGuru",
            quality = "1080p",
            ext = "mp4",
        )
        assertEquals("TechGuru_Tutorial_Part_1_1080p.mp4", formatted)
    }

    @Test
    fun format_fallbackWhenEverythingBecomesBlank() {
        val template = "{title}"
        val formatted = FileNameFormatter.format(
            template = template,
            title = ":::???///",
            platform = "Direct",
            timestamp = 12345L,
            ext = "mp4",
        )
        assertTrue(formatted.startsWith("Suzu_Direct_12345"))
    }
}
