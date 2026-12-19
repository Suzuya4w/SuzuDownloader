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

    @Test
    fun parseHlsMasterVariants_resolvesAndSortsDescending() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            360p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            1080p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
            https://cdn.example.com/alt/720p.m3u8
        """.trimIndent()

        val (bestQuality, variants) = SnifferMetadataResolver.parseHlsMasterVariants(
            masterUrl = "https://cdn.example.com/hls/master.m3u8",
            playlistBody = master,
        )

        assertEquals("1080p FHD", bestQuality)
        assertEquals(3, variants.size)
        assertEquals("1080p FHD", variants[0].label)
        assertEquals("https://cdn.example.com/hls/1080p/index.m3u8", variants[0].url)
        assertEquals("720p HD", variants[1].label)
        assertEquals("https://cdn.example.com/alt/720p.m3u8", variants[1].url)
        assertEquals("360p", variants[2].label)
    }

    @Test
    fun filterAndSortSnifferItems_filtersByTypeAndQueryAndSortsBySize() {
        val vid = SniffedMediaItem(
            id = "1",
            url = "https://example.com/movie.mp4",
            title = "Movie Trailer",
            pageUrl = "https://example.com",
            isVideo = true,
            sizeBytes = 10_000_000L,
        )
        val hls = SniffedMediaItem(
            id = "2",
            url = "https://example.com/stream.m3u8",
            title = "Live Stream",
            pageUrl = "https://example.com",
            isHls = true,
            isVideo = true,
            sizeBytes = 50_000_000L,
        )
        val aud = SniffedMediaItem(
            id = "3",
            url = "https://example.com/song.mp3",
            title = "Soundtrack",
            pageUrl = "https://example.com",
            isVideo = false,
            sizeBytes = 5_000_000L,
        )

        val streamOnly = com.suzu.downloader.ui.browser.filterAndSortSnifferItems(
            source = listOf(vid, hls, aud),
            query = "",
            typeFilter = com.suzu.downloader.ui.browser.SnifferMediaTypeFilter.STREAM,
            sortOrder = com.suzu.downloader.ui.browser.SnifferSortOrder.DEFAULT,
        )
        assertEquals(listOf("2"), streamOnly.map { it.id })

        val largestFirst = com.suzu.downloader.ui.browser.filterAndSortSnifferItems(
            source = listOf(vid, hls, aud),
            query = "",
            typeFilter = com.suzu.downloader.ui.browser.SnifferMediaTypeFilter.ALL,
            sortOrder = com.suzu.downloader.ui.browser.SnifferSortOrder.LARGEST,
        )
        assertEquals(listOf("2", "1", "3"), largestFirst.map { it.id })

        val searchQuery = com.suzu.downloader.ui.browser.filterAndSortSnifferItems(
            source = listOf(vid, hls, aud),
            query = "soundtrack",
            typeFilter = com.suzu.downloader.ui.browser.SnifferMediaTypeFilter.ALL,
            sortOrder = com.suzu.downloader.ui.browser.SnifferSortOrder.DEFAULT,
        )
        assertEquals(listOf("3"), searchQuery.map { it.id })
    }

    @Test
    fun removeItem_activatesDeletedCooldownAndSuppressesImmediateRedetection() {
        val detected = mutableListOf<SniffedMediaItem>()
        val sniffer = WebMediaSniffer(onMediaDetected = { detected.add(it) })
        val itemUrl = "https://cdn.example.com/video/ep1.mp4?token=abc123"
        val now = 10_000_000L

        val first = sniffer.interceptResponse(
            finalUrl = itemUrl,
            contentType = "video/mp4",
            rawHeaders = mapOf("Referer" to "https://example.com/watch"),
            pageUrl = "https://example.com/watch",
            pageTitle = "Episode 1",
        )
        org.junit.Assert.assertNotNull(first)
        assertEquals(1, detected.size)

        sniffer.removeItem(first!!, nowMs = now)
        assertTrue(sniffer.isRecentlyDeleted(itemUrl, nowMs = now + 1_000L))
        assertTrue(sniffer.isRecentlyDeleted("https://cdn.example.com/video/ep1.mp4?token=other999", nowMs = now + 1_000L))
        assertFalse(sniffer.isRecentlyDeleted(itemUrl, nowMs = now + WebMediaSniffer.DELETED_COOLDOWN_MS + 1L))

        // Cooldown aktif (waktu nyata): probe/response in-flight yang baru selesai harus diabaikan
        val currentNow = System.currentTimeMillis()
        sniffer.removeItem(first, nowMs = currentNow)
        val zombieAttempt = sniffer.interceptResponse(
            finalUrl = "https://cdn.example.com/video/ep1.mp4?token=late_probe",
            contentType = "video/mp4",
            rawHeaders = mapOf("Referer" to "https://example.com/watch"),
            pageUrl = "https://example.com/watch",
            pageTitle = "Episode 1",
        )
        org.junit.Assert.assertNull(zombieAttempt)
        assertEquals(1, detected.size)

        // Setelah unmarkDeleted (Undo) atau clearDeletedCooldown (Rescan), URL dapat dideteksi kembali
        sniffer.unmarkDeleted(itemUrl)
        assertFalse(sniffer.isRecentlyDeleted(itemUrl, nowMs = currentNow + 100L))
        val afterUndo = sniffer.interceptResponse(
            finalUrl = itemUrl,
            contentType = "video/mp4",
            rawHeaders = mapOf("Referer" to "https://example.com/watch"),
            pageUrl = "https://example.com/watch",
            pageTitle = "Episode 1",
        )
        org.junit.Assert.assertNotNull(afterUndo)
        assertEquals(2, detected.size)
    }

    @Test
    fun clear_recordsDeletedCooldownForExistingItems() {
        val sniffer = WebMediaSniffer()
        val url = "https://cdn.example.com/stream/master.m3u8"
        val item = sniffer.interceptResponse(
            finalUrl = url,
            contentType = "application/x-mpegURL",
            rawHeaders = null,
            pageUrl = "https://example.com",
            pageTitle = "Stream",
        )
        org.junit.Assert.assertNotNull(item)

        val now = 20_000_000L
        sniffer.clear(nowMs = now)
        assertTrue(sniffer.getDetectedItems().isEmpty())
        assertTrue(sniffer.isRecentlyDeleted(url, nowMs = now + 500L))

        sniffer.clearDeletedCooldown()
        assertFalse(sniffer.isRecentlyDeleted(url, nowMs = now + 500L))
    }
}
