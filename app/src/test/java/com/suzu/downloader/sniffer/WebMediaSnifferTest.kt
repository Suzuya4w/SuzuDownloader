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

    @Test
    fun snifferMetadataResolver_extractQualityFromText_identifiesResolutions() {
        assertEquals("1080p FHD", SnifferMetadataResolver.extractQualityFromText("My_Movie_1080p_BluRay.mp4"))
        assertEquals("1080p FHD", SnifferMetadataResolver.extractQualityFromText("stream_1920x1080.m3u8"))
        assertEquals("720p HD", SnifferMetadataResolver.extractQualityFromText("anime_ep01_720p.mkv"))
        assertEquals("4K UHD", SnifferMetadataResolver.extractQualityFromText("nature_demo_4k.mp4"))
        assertEquals("480p SD", SnifferMetadataResolver.extractQualityFromText("low_res_480p.mp4"))
    }

    @Test
    fun sniffedMediaItem_formattedSizeAndDuration() {
        val item = SniffedMediaItem(
            url = "https://example.com/video.mp4",
            title = "Video",
            pageUrl = "https://example.com",
            sizeBytes = 250 * 1024 * 1024L, // 250 MB
            durationMs = 125_000L,          // 2 min 5 sec -> 02:05
        )
        assertEquals("250.0 MB", item.formattedSize)
        assertEquals("02:05", item.formattedDuration)
    }

    @Test
    fun sniffedMediaItem_displayExt_resolvesFromMimeType() {
        val hlsItem = SniffedMediaItem(
            url = "https://playmogo.com/stream/v_12345",
            mimeType = "application/x-mpegURL",
            title = "Episode 1",
            pageUrl = "https://nekopoi.care",
            isHls = true,
        )
        assertEquals("HLS", hlsItem.displayExt)

        val mp4Item = SniffedMediaItem(
            url = "https://playmogo.com/stream/obfuscated_token",
            mimeType = "video/mp4",
            title = "Episode 2",
            pageUrl = "https://nekopoi.care",
            isHls = false,
        )
        assertEquals("MP4", mp4Item.displayExt)

        val webmItem = SniffedMediaItem(
            url = "https://example.com/stream/asset",
            mimeType = "video/webm",
            title = "Episode 3",
            pageUrl = "https://example.com",
        )
        assertEquals("WebM", webmItem.displayExt)
    }

    @Test
    fun isCandidateMediaUrl_acceptsExtensionlessStreamsWhenSecFetchDestIsVideoOrAudio() {
        // URL tanpa ekstensi eksplisit (seperti embed PlayMogo) harus terdeteksi via Sec-Fetch-Dest
        assertTrue(
            WebMediaSniffer.isCandidateMediaUrl(
                url = "https://playmogo.com/stream/obfuscated_token_999",
                secFetchDest = "video",
            )
        )
        assertTrue(
            WebMediaSniffer.isCandidateMediaUrl(
                url = "https://cdn.example.com/audio/stream_token",
                secFetchDest = "audio",
            )
        )

        // Tetap harus menolak segmen TS/m4s dan domain iklan meskipun Sec-Fetch-Dest adalah video
        assertFalse(
            WebMediaSniffer.isCandidateMediaUrl(
                url = "https://example.com/hls/seg-001.ts",
                secFetchDest = "video",
            )
        )
        assertFalse(
            WebMediaSniffer.isCandidateMediaUrl(
                url = "https://googleads.g.doubleclick.net/stream/token",
                secFetchDest = "video",
            )
        )
    }

    @Test
    fun shouldProbeForMediaContentType_probesRangeAndExtensionlessStreamsButSkipsStaticAndChallenge() {
        // Range request pada URL tanpa ekstensi (seperti cloudatacdn) harus di-probe
        assertTrue(
            WebMediaSniffer.shouldProbeForMediaContentType(
                url = "https://cl581wo.cloudatacdn.com/u5kj72rpklplsdgge5j3klymjec3",
                method = "GET",
                isForMainFrame = false,
                secFetchDest = null,
                acceptHeader = "*/*",
                hasRangeHeader = true,
            )
        )
        // XHR manifest tanpa ekstensi (PlayMogo HLS) harus di-probe
        assertTrue(
            WebMediaSniffer.shouldProbeForMediaContentType(
                url = "https://playmogo.com/stream/v_98765",
                method = "GET",
                isForMainFrame = false,
                secFetchDest = "empty",
                acceptHeader = "*/*",
                hasRangeHeader = false,
            )
        )
        // Harus melewati jalur challenge Cloudflare, main_frame, JSON API, dan aset statis
        assertFalse(
            WebMediaSniffer.shouldProbeForMediaContentType(
                url = "https://example.com/cdn-cgi/challenge-platform/h/b/orchestrate/chl_api",
                method = "GET",
                isForMainFrame = false,
                secFetchDest = "empty",
                acceptHeader = "*/*",
                hasRangeHeader = false,
            )
        )
        assertFalse(
            WebMediaSniffer.shouldProbeForMediaContentType(
                url = "https://example.com/api/data",
                method = "GET",
                isForMainFrame = false,
                secFetchDest = "empty",
                acceptHeader = "application/json",
                hasRangeHeader = false,
            )
        )
        assertFalse(
            WebMediaSniffer.shouldProbeForMediaContentType(
                url = "https://example.com/app.js",
                method = "GET",
                isForMainFrame = false,
                secFetchDest = "script",
                acceptHeader = "*/*",
                hasRangeHeader = false,
            )
        )
    }
}
