package com.suzu.downloader.sniffer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebMediaSnifferTest {

    @Test
    fun isCandidateMediaUrl_acceptsValidMediaStreamsAndFiles() {
        assertTrue(WebMediaSniffer.isCandidateMediaUrl("https://example.com/stream/master.m3u8"))
        assertTrue(WebMediaSniffer.isCandidateMediaUrl("https://example.com/stream/manifest.m3u8?token=xyz123"))
        assertTrue(WebMediaSniffer.isCandidateMediaUrl("https://example.com/video/movie.mp4"))
        assertTrue(WebMediaSniffer.isCandidateMediaUrl("https://example.com/video/movie.webm?source=web"))
        assertTrue(WebMediaSniffer.isCandidateMediaUrl("https://example.com/audio/song.mp3"))
        assertTrue(WebMediaSniffer.isCandidateMediaUrl("https://example.com/audio/voice.m4a"))
        assertTrue(WebMediaSniffer.isCandidateMediaUrl("https://example.com/manifest.mpd"))
    }

    @Test
    fun isCandidateMediaUrl_rejectsBlobAndDataUrls() {
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("blob:https://example.com/a42f-876b"))
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("data:video/mp4;base64,AAAAHGZ0eXBtcDQy..."))
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("javascript:void(0)"))
    }

    @Test
    fun isCandidateMediaUrl_rejectsHlsAndDashSegmentSpam() {
        // Individual TS chunks
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://example.com/stream/seg-123.ts"))
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://example.com/hls/segment_00045.ts?token=abc"))
        // fMP4 fragments
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://example.com/hls/fragment-1.m4s"))
        // Init MP4 headers
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://example.com/hls/init.mp4"))
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://example.com/hls/init-stream0.mp4"))
        // Segment / chunk patterns
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://example.com/stream/chunk-01.mp4"))
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://example.com/stream/seg-05.mp4"))
    }

    @Test
    fun isCandidateMediaUrl_rejectsStaticAssetsAndAds() {
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://example.com/images/thumb.jpg"))
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://example.com/icons/logo.png?v=2"))
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://example.com/css/style.css"))
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://example.com/js/player.js"))
        assertFalse(WebMediaSniffer.isCandidateMediaUrl("https://googleads.g.doubleclick.net/pagead/ads.mp4"))
    }

    @Test
    fun deriveTitleFromUrl_cleansIllegalChars() {
        val title = WebMediaSniffer.deriveTitleFromUrl(
            url = "https://example.com/video/12345.mp4",
            pageTitle = "My: Cool? Video * Stream | Free",
        )
        assertEquals("My_ Cool_ Video _ Stream _ Free", title)
    }

    @Test
    fun sniffedMediaItem_headersJsonSerialization() {
        val item = SniffedMediaItem(
            url = "https://example.com/video.mp4",
            title = "Video",
            pageUrl = "https://example.com",
            headers = mapOf("Referer" to "https://example.com", "User-Agent" to "CustomUA"),
        )
        val json = item.headersJson
        assertTrue(json.contains("\"Referer\":\"https://example.com\"") || json.contains("\"Referer\": \"https://example.com\""))
        assertTrue(json.contains("\"User-Agent\":\"CustomUA\"") || json.contains("\"User-Agent\": \"CustomUA\""))
    }
}
