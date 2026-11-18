package com.suzu.downloader.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
        assertEquals("com.suzu.downloader.STANDBY_GROUP", DownloadNotificationManager.GROUP_STANDBY_KEY)
        assertEquals("com.suzu.downloader.DOWNLOADS_GROUP", DownloadNotificationManager.GROUP_DOWNLOADS_KEY)
        assertEquals(1001, DownloadNotificationManager.STANDBY_NOTIFICATION_ID)
        assertEquals(1000, DownloadNotificationManager.DOWNLOAD_SUMMARY_ID)
        assertEquals("key_reply_url", DownloadNotificationManager.KEY_REPLY_URL)
    }

    @Test
    fun notificationIds_areStrictlySeparated() {
        val activeId1 = DownloadNotificationManager.getActiveNotificationId("task-1")
        val activeId2 = DownloadNotificationManager.getActiveNotificationId("task-2")

        val completedId1 = DownloadNotificationManager.getNewCompletedNotificationId()
        val completedId2 = DownloadNotificationManager.getNewCompletedNotificationId()

        // Pastikan active dan completed berada pada rentang ID yang berbeda
        assertTrue("Active ID harus dalam rentang 2000+", activeId1 in 2000..12000)
        assertTrue("Completed ID harus dalam rentang 20000+", completedId1 >= 20000)

        // Pastikan completed IDs selalu unik untuk setiap unduhan yang selesai
        assertNotEquals(completedId1, completedId2)
        assertNotEquals(activeId1, completedId1)
        assertNotEquals(DownloadNotificationManager.STANDBY_NOTIFICATION_ID, DownloadNotificationManager.DOWNLOAD_SUMMARY_ID)
    }

    @Test
    fun shareTextUrlExtractor_extractsDirectUrlFromSharedContent() {
        val sampleShareTexts = listOf(
            "Tonton video seru ini: https://www.instagram.com/reel/C8Abc123/ keren banget!" to "https://www.instagram.com/reel/C8Abc123/",
            "Tonton reel FB ini: https://www.facebook.com/reel/2324165538124881/ seru!" to "https://www.facebook.com/reel/2324165538124881/",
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
