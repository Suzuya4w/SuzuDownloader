package com.suzu.downloader.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlinx.coroutines.runBlocking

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

    @Test
    fun resolveMimeType_audioExtensions_returnsAudioMime() {
        assertEquals("audio/*", DownloadFormatUtils.resolveMimeType("song.m4a", false))
        assertEquals("audio/*", DownloadFormatUtils.resolveMimeType("track.mp3", false))
        assertEquals("audio/*", DownloadFormatUtils.resolveMimeType("audio.wav", false))
        assertEquals("audio/*", DownloadFormatUtils.resolveMimeType("voice.aac", false))
        assertEquals("audio/*", DownloadFormatUtils.resolveMimeType("podcast.ogg", false))
    }

    @Test
    fun resolveMimeType_videoExtensionsAndFlag_returnsVideoMime() {
        assertEquals("video/*", DownloadFormatUtils.resolveMimeType("movie.mp4", true))
        assertEquals("video/*", DownloadFormatUtils.resolveMimeType("clip.mkv", false))
        assertEquals("video/*", DownloadFormatUtils.resolveMimeType("stream.webm", false))
        assertEquals("video/*", DownloadFormatUtils.resolveMimeType("unknown_file", true))
    }

    @Test
    fun resolveMimeType_imageExtensions_returnsImageMime() {
        assertEquals("image/*", DownloadFormatUtils.resolveMimeType("photo.jpg", false))
        assertEquals("image/*", DownloadFormatUtils.resolveMimeType("photo.png", false))
        assertEquals("image/*", DownloadFormatUtils.resolveMimeType("sticker.webp", false))
    }

    @Test
    fun formatDuration_formatsProperly() {
        assertEquals("00:00", DownloadFormatUtils.formatDuration(0L))
        assertEquals("00:00", DownloadFormatUtils.formatDuration(-100L))
        assertEquals("00:45", DownloadFormatUtils.formatDuration(45_000L))
        assertEquals("03:15", DownloadFormatUtils.formatDuration(195_000L))
        assertEquals("01:05:20", DownloadFormatUtils.formatDuration(3_920_000L))
    }

    @Test
    fun resolveUrlFromFileName_reconstructsAllSupportedPlatforms() {
        // YouTube
        assertEquals(
            "https://www.youtube.com/watch?v=GLRFl26Q92s",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_YT_Bad_Omens_GLRFl26Q92s.mp4")
        )
        assertEquals(
            "https://www.youtube.com/watch?v=GLRFl26Q92s",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_YT_Bad_Omens_GLRFl26Q92s (1).mp4")
        )

        // Facebook
        assertEquals(
            "https://www.facebook.com/share/v/1DHYBaPVgK/",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_FB_15K_views___868_reactions_______1795227917438.mp4")
        )
        assertEquals(
            "https://www.facebook.com/share/v/1DHYBaPVgK/",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_FB_Funny_Video_1DHYBaPVgK.mp4")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=1089228389478426",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_FB_Funny_Video_1089228389478426.mp4")
        )

        // TikTok
        assertEquals(
            "https://www.tiktok.com/@video/video/743928192381293",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_TikTok_Photo_743928192381293_1.jpg")
        )

        // Instagram
        assertEquals(
            "https://www.instagram.com/p/C8xyz123abc/",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_Instagram_C8xyz123abc_1795227917438.mp4")
        )

        // X / Twitter
        assertEquals(
            "https://x.com/i/status/179505174981829102",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_X_179505174981829102_1795227917438.mp4")
        )

        // Threads
        assertEquals(
            "https://www.threads.net/t/C8xyz123abc",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_Threads_C8xyz123abc_1795227917438.mp4")
        )

        // Bluesky
        assertEquals(
            "https://bsky.app/profile/user/post/3lb5dsvyzk22e",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_Bluesky_3lb5dsvyzk22e_1795227917438.mp4")
        )

        // SoundCloud
        assertEquals(
            "https://soundcloud.com/producer/summer-vibes",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_SoundCloud_Producer_-_Summer_Vibes_1795227917438.mp3")
        )

        // Bandcamp
        assertEquals(
            "https://artist.bandcamp.com/track/cool-song",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_Bandcamp_Artist_-_Cool_Song_1795227917438.mp3")
        )

        // Twitch
        assertEquals(
            "https://clips.twitch.tv/AwkwardHelplessWolverine",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_Twitch_Tarik_-_AwkwardHelplessWolverine_1795227917438.mp4")
        )

        // Dailymotion
        assertEquals(
            "https://www.dailymotion.com/video/x8abcd",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_Dailymotion_Documentary_-_x8abcd_1795227917438.mp4")
        )

        // Vimeo
        assertEquals(
            "https://vimeo.com/76979871",
            DownloadFormatUtils.resolveUrlFromFileName("Suzu_Vimeo_Creative_Film_-_76979871_1795227917438.mp4")
        )
    }

    @Test
    fun probeRemoteFileSize_blankUrl_returnsNull() = runBlocking {
        assertNull(DownloadFormatUtils.probeRemoteFileSize(""))
        assertNull(DownloadFormatUtils.probeRemoteFileSize("   "))
    }
}
