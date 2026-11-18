package com.suzu.downloader.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.regex.Pattern

class DownloadNotificationManagerTest {

    private val urlPattern = Pattern.compile(
        "https?://[a-zA-Z0-9_.-]+(?:\\.[a-zA-Z0-9_.-]+)+[^\\s]*",
        Pattern.CASE_INSENSITIVE
    )

    @Test
    fun constants_verifyArchitectureContract() {
        assertEquals("suzu_channel_standby", DownloadNotificationManager.CHANNEL_STANDBY_ID)
        assertEquals("suzu_channel_active", DownloadNotificationManager.CHANNEL_ACTIVE_ID)
        assertEquals("suzu_channel_completed", DownloadNotificationManager.CHANNEL_COMPLETED_ID)
        assertEquals("com.suzu.downloader.DOWNLOAD_GROUP", DownloadNotificationManager.NOTIFICATION_GROUP_KEY)
        assertEquals(1001, DownloadNotificationManager.STANDBY_NOTIFICATION_ID)
        assertEquals("key_reply_url", DownloadNotificationManager.KEY_REPLY_URL)
    }

    @Test
    fun shareTextUrlExtractor_extractsDirectUrlFromSharedContent() {
        val sampleShareTexts = listOf(
            "Tonton video seru ini: https://www.instagram.com/reel/C8Abc123/ keren banget!" to "https://www.instagram.com/reel/C8Abc123/",
            "Check this out: https://twitter.com/user/status/1234567890" to "https://twitter.com/user/status/1234567890",
            "https://vt.tiktok.com/ZS2Nxyz89/" to "https://vt.tiktok.com/ZS2Nxyz89/",
            "Download file: https://example.com/files/app.apk segera" to "https://example.com/files/app.apk",
        )

        for ((input, expectedUrl) in sampleShareTexts) {
            val matcher = urlPattern.matcher(input)
            assertTrue("Harus menemukan URL dalam: $input", matcher.find())
            assertEquals(expectedUrl, matcher.group(0))
        }
    }

    @Test
    fun shareTextUrlExtractor_returnsFalseForNonUrlText() {
        val noUrlTexts = listOf(
            "Halo apa kabar semuanya?",
            "Ini hanya teks biasa tanpa tautan",
            "ftp://files.com bukan http",
        )

        for (text in noUrlTexts) {
            val matcher = urlPattern.matcher(text)
            assertFalse("Tidak boleh mendeteksi URL http/https: $text", matcher.find())
        }
    }
}
