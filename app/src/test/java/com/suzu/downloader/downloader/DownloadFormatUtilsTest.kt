package com.suzu.downloader.downloader

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadFormatUtilsTest {

    @Test
    fun formatSpeed_zeroOrNegative_returnsEmpty() {
        assertEquals("", DownloadFormatUtils.formatSpeed(0L))
        assertEquals("", DownloadFormatUtils.formatSpeed(-50L))
    }

    @Test
    fun formatSpeed_kilobytes_formatsProperly() {
        assertEquals("512 KB/s", DownloadFormatUtils.formatSpeed(512 * 1024L))
        assertEquals("100 KB/s", DownloadFormatUtils.formatSpeed(100 * 1024L))
    }

    @Test
    fun formatSpeed_megabytes_formatsProperly() {
        assertEquals("2.5 MB/s", DownloadFormatUtils.formatSpeed((2.5 * 1024 * 1024).toLong()))
        assertEquals("10.0 MB/s", DownloadFormatUtils.formatSpeed(10 * 1024 * 1024L))
    }

    @Test
    fun formatEta_zeroOrNegative_returnsEmpty() {
        assertEquals("", DownloadFormatUtils.formatEta(0L, 1000L))
        assertEquals("", DownloadFormatUtils.formatEta(1000L, 0L))
        assertEquals("", DownloadFormatUtils.formatEta(-10L, 10L))
    }

    @Test
    fun formatEta_seconds_formatsProperly() {
        assertEquals("45s", DownloadFormatUtils.formatEta(4500L, 100L))
    }

    @Test
    fun formatEta_minutesAndHours_formatsProperly() {
        assertEquals("02:05", DownloadFormatUtils.formatEta(125L, 1L))
        assertEquals("01:01:05", DownloadFormatUtils.formatEta(3665L, 1L))
    }

    @Test
    fun formatBytes_formatsProperly() {
        assertEquals("0 B", DownloadFormatUtils.formatBytes(0L))
        assertEquals("500 B", DownloadFormatUtils.formatBytes(500L))
        assertEquals("50 KB", DownloadFormatUtils.formatBytes(50 * 1024L))
        assertEquals("2.5 MB", DownloadFormatUtils.formatBytes((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.25 GB", DownloadFormatUtils.formatBytes((1.25 * 1024 * 1024 * 1024).toLong()))
    }
}
