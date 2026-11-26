package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.NetworkConfig
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeScraperTest {

    private val scraper = YouTubeScraper()

    @Test
    fun extractVideoId_standardWatchUrls_extractsCorrectId() {
        assertEquals("dQw4w9WgXcQ", YouTubeScraper.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeScraper.extractVideoId("https://youtube.com/watch?feature=share&v=dQw4w9WgXcQ&t=10s"))
    }

    @Test
    fun extractVideoId_shortUrls_extractsCorrectId() {
        assertEquals("dQw4w9WgXcQ", YouTubeScraper.extractVideoId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeScraper.extractVideoId("https://youtu.be/dQw4w9WgXcQ?si=abcdef123"))
    }

    @Test
    fun extractVideoId_shortsUrls_extractsCorrectId() {
        assertEquals("abcdefghijk", YouTubeScraper.extractVideoId("https://www.youtube.com/shorts/abcdefghijk"))
        assertEquals("12345678901", YouTubeScraper.extractVideoId("https://youtube.com/shorts/12345678901?feature=share"))
    }

    @Test
    fun extractVideoId_embedAndLiveUrls_extractsCorrectId() {
        assertEquals("dQw4w9WgXcQ", YouTubeScraper.extractVideoId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("jfKfPfyJRdk", YouTubeScraper.extractVideoId("https://www.youtube.com/live/jfKfPfyJRdk?si=xyz"))
    }

    @Test
    fun extractVideoId_invalidUrls_returnsNull() {
        assertNull(YouTubeScraper.extractVideoId("https://example.com/video.mp4"))
        assertNull(YouTubeScraper.extractVideoId("https://instagram.com/reel/123"))
        assertNull(YouTubeScraper.extractVideoId("https://youtube.com/watch?v=short"))
    }

    @Test
    fun testRealYouTubeExtraction() {
        try {
            org.schabi.newpipe.extractor.NewPipe.init(
                com.suzu.downloader.data.network.NewPipeDownloader()
            )
            val info = org.schabi.newpipe.extractor.stream.StreamInfo.getInfo("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
            println("EXTRACTED TITLE: " + info.name)
            println("VIDEO STREAMS COUNT: " + info.videoStreams?.size)
            println("VIDEO ONLY STREAMS COUNT: " + info.videoOnlyStreams?.size)
            println("AUDIO STREAMS COUNT: " + info.audioStreams?.size)
            info.videoOnlyStreams?.take(3)?.forEach {
                println("VIDEO ONLY: " + it.resolution + " / " + it.format?.name + " -> " + it.content?.take(50))
            }
            info.audioStreams?.take(3)?.forEach {
                println("AUDIO: " + it.averageBitrate + " / " + it.format?.name + " -> " + it.content?.take(50))
            }
        } catch (e: Exception) {
            println("EXTRACTION EXCEPTION: " + e.javaClass.name + " -> " + e.message)
            e.printStackTrace()
        }
    }

    @Test
    fun parseCobaltJson_withStreamAndAudio_createsMediaItemAndOptions() {
        val cobaltJson = """
            {
                "status": "tunnel",
                "url": "https://stream.cobalt.tools/video.mp4",
                "audio": "https://stream.cobalt.tools/audio.mp3",
                "filename": "YouTube_Video.mp4"
            }
        """.trimIndent()

        val media = scraper.parseCobaltJson(
            jsonString = cobaltJson,
            videoId = "dQw4w9WgXcQ",
            fileName = "Suzu_YT_Video_dQw4w9WgXcQ.mp4",
            thumbUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"
        )

        assertNotNull(media)
        assertEquals("YouTube", media?.sourcePlatform)
        assertTrue(media?.isVideo == true)
        assertEquals("https://stream.cobalt.tools/video.mp4", media?.downloadUrls?.first())
        assertEquals("https://stream.cobalt.tools/audio.mp3", media?.audioUrl)
        assertEquals(2, media?.formatOptions?.size)

        val videoOpt = media?.formatOptions?.first { it.isVideo }
        assertEquals("yt_cobalt_video", videoOpt?.id)
        assertEquals("https://stream.cobalt.tools/video.mp4", videoOpt?.downloadUrl)

        val audioOpt = media?.formatOptions?.first { !it.isVideo }
        assertEquals("yt_cobalt_audio", audioOpt?.id)
        assertEquals("https://stream.cobalt.tools/audio.mp3", audioOpt?.downloadUrl)
        assertEquals("mp3", audioOpt?.ext)
    }

    @Test
    fun parseCobaltJson_invalidJson_returnsNull() {
        val invalidJson = """{"status": "error", "text": "Video not found"}"""
        val media = scraper.parseCobaltJson(
            jsonString = invalidJson,
            videoId = "invalid_id",
            fileName = "test.mp4",
            thumbUrl = null
        )
        assertNull(media)
    }

    @Test
    fun parseInvidiousJson_withFormatsAndAudio_createsMediaItemAndOptions() {
        val invidiousJson = """
            {
                "title": "Rick Astley - Never Gonna Give You Up",
                "videoId": "dQw4w9WgXcQ",
                "formatStreams": [
                    {
                        "url": "https://googlevideo.com/videoplayback?itag=22",
                        "qualityLabel": "720p",
                        "container": "mp4"
                    },
                    {
                        "url": "https://googlevideo.com/videoplayback?itag=18",
                        "qualityLabel": "360p",
                        "container": "mp4"
                    }
                ],
                "adaptiveFormats": [
                    {
                        "url": "https://googlevideo.com/videoplayback?itag=140",
                        "type": "audio/mp4; codecs=\"mp4a.40.2\"",
                        "container": "m4a"
                    }
                ]
            }
        """.trimIndent()

        val media = scraper.parseInvidiousJson(
            jsonString = invidiousJson,
            videoId = "dQw4w9WgXcQ",
            fileName = "default.mp4",
            thumbUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"
        )

        assertNotNull(media)
        assertEquals("YouTube", media?.sourcePlatform)
        assertTrue(media?.isVideo == true)
        assertTrue(media?.title?.startsWith("Suzu_YT_Rick_Astley") == true)
        // 2 video resolutions (720p, 360p) + 1 audio option
        assertEquals(3, media?.formatOptions?.size)

        val p720 = media?.formatOptions?.find { it.qualityLabel == "720p" }
        assertNotNull(p720)
        assertEquals("https://googlevideo.com/videoplayback?itag=22", p720?.downloadUrl)

        val p360 = media?.formatOptions?.find { it.qualityLabel == "360p" }
        assertNotNull(p360)
        assertEquals("https://googlevideo.com/videoplayback?itag=18", p360?.downloadUrl)

        val audio = media?.formatOptions?.find { !it.isVideo }
        assertNotNull(audio)
        assertEquals("https://googlevideo.com/videoplayback?itag=140", audio?.downloadUrl)
        assertEquals("m4a", audio?.ext)
    }

    @Test
    fun parseInvidiousJson_emptyStreams_returnsNull() {
        val emptyJson = """{"title": "Empty", "formatStreams": []}"""
        val media = scraper.parseInvidiousJson(
            jsonString = emptyJson,
            videoId = "empty_id",
            fileName = "empty.mp4",
            thumbUrl = null
        )
        assertNull(media)
    }

    @Test
    fun parseInvidiousJson_formatStreams_doNotRequireAudioMux() {
        val invidiousJson = """
            {
                "title": "Sample Video",
                "videoId": "dQw4w9WgXcQ",
                "formatStreams": [
                    {
                        "url": "https://googlevideo.com/videoplayback?itag=18",
                        "qualityLabel": "360p",
                        "container": "mp4"
                    }
                ],
                "adaptiveFormats": [
                    {
                        "url": "https://googlevideo.com/videoplayback?itag=140",
                        "type": "audio/mp4",
                        "container": "m4a"
                    }
                ]
            }
        """.trimIndent()

        val media = scraper.parseInvidiousJson(
            jsonString = invidiousJson,
            videoId = "dQw4w9WgXcQ",
            fileName = "sample.mp4",
            thumbUrl = null,
        )
        assertNotNull(media)
        val videoOpt = media!!.formatOptions.first { it.isVideo }
        assertFalse(videoOpt.requiresAudioMux)
    }

    @Test
    fun normalizeInstanceBaseUrl_validatesAndNormalizesUrls() {
        assertEquals(
            "https://cobalt.example.com",
            YouTubeScraper.normalizeInstanceBaseUrl("https://cobalt.example.com/")
        )
        assertEquals(
            "http://localhost:9000",
            YouTubeScraper.normalizeInstanceBaseUrl("http://localhost:9000/")
        )
        assertEquals(
            "http://192.168.1.50:3000",
            YouTubeScraper.normalizeInstanceBaseUrl("http://192.168.1.50:3000/")
        )
        assertNull(YouTubeScraper.normalizeInstanceBaseUrl("http://public.example.com"))
        assertNull(YouTubeScraper.normalizeInstanceBaseUrl("   "))
    }

    @Test
    fun customCobaltInstance_isTriedFirstWithApiKeyHeader() {
        val recordedAuthHeaders = mutableListOf<String?>()
        val recordedUrls = mutableListOf<String>()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val url = req.url.toString()
                    recordedUrls.add(url)
                    if (url.startsWith("https://my-cobalt.example.com")) {
                        recordedAuthHeaders.add(req.header("Authorization"))
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(
                                """{"status":"tunnel","url":"https://cdn.example.com/out.mp4"}"""
                                    .toResponseBody("application/json".toMediaType())
                            )
                            .build()
                    } else {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(404)
                            .message("Not Found")
                            .body("".toResponseBody(null))
                            .build()
                    }
                }
            )
            .build()

        val customScraper = YouTubeScraper(
            client = mockClient,
            fallbackConfigProvider = {
                NetworkConfig(
                    customCobaltUrl = "https://my-cobalt.example.com/",
                    customCobaltApiKey = "secret-token-123",
                )
            },
            nativeExtractor = { _, _ -> null },
        )

        val media = kotlinx.coroutines.runBlocking {
            customScraper.extract("https://www.youtube.com/watch?v=dQw4w9WgXcQ").getOrNull()
        }

        assertNotNull(media)
        assertEquals("https://cdn.example.com/out.mp4", media?.downloadUrls?.first())
        assertTrue(recordedUrls.any { it.startsWith("https://my-cobalt.example.com") })
        assertEquals(listOf("Api-Key secret-token-123"), recordedAuthHeaders)
    }

    @Test
    fun isPlaylistUrl_detectsPlaylistUrlsAndExcludesSingleWatchWithList() {
        assertTrue(YouTubeScraper.isPlaylistUrl("https://www.youtube.com/playlist?list=PLrAXtmErZgOeiKm4sgNOknGvNjby9efdf"))
        assertTrue(YouTubeScraper.isPlaylistUrl("https://music.youtube.com/playlist?list=OLAK5uy_k1234567890"))
        assertTrue(YouTubeScraper.isPlaylistUrl("https://youtube.com/watch?list=PL1234567890"))

        assertFalse(YouTubeScraper.isPlaylistUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ"))
        assertFalse(YouTubeScraper.isPlaylistUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(YouTubeScraper.isPlaylistUrl("https://example.com/playlist?list=PL123"))
    }

    @Test
    fun isChannelUrl_detectsHandlesChannelIdsCustomAndUserUrls() {
        assertTrue(YouTubeScraper.isChannelUrl("https://www.youtube.com/@MrBeast"))
        assertTrue(YouTubeScraper.isChannelUrl("https://www.youtube.com/@MrBeast/videos"))
        assertTrue(YouTubeScraper.isChannelUrl("https://youtube.com/@MrBeast/shorts"))
        assertTrue(YouTubeScraper.isChannelUrl("https://m.youtube.com/@MrBeast/streams"))
        assertTrue(YouTubeScraper.isChannelUrl("https://www.youtube.com/channel/UCX6OQ3DkcsbYNE6H8uQQuVA"))
        assertTrue(YouTubeScraper.isChannelUrl("https://www.youtube.com/channel/UCX6OQ3DkcsbYNE6H8uQQuVA/videos"))
        assertTrue(YouTubeScraper.isChannelUrl("https://www.youtube.com/c/GoogleDevelopers"))
        assertTrue(YouTubeScraper.isChannelUrl("https://www.youtube.com/user/Google"))

        assertFalse(YouTubeScraper.isChannelUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(YouTubeScraper.isChannelUrl("https://www.youtube.com/shorts/abcdefghijk"))
        assertFalse(YouTubeScraper.isChannelUrl("https://www.youtube.com/playlist?list=PL123456"))
        assertFalse(YouTubeScraper.isChannelUrl("https://www.youtube.com/results?search_query=kotlin"))
    }

    @Test
    fun channelHelpers_extractTabFilterAndNormalizeBaseUrl() {
        assertEquals(
            org.schabi.newpipe.extractor.channel.tabs.ChannelTabs.SHORTS,
            YouTubeScraper.extractChannelTabFilter("https://www.youtube.com/@Creator/shorts")
        )
        assertEquals(
            org.schabi.newpipe.extractor.channel.tabs.ChannelTabs.VIDEOS,
            YouTubeScraper.extractChannelTabFilter("https://www.youtube.com/@Creator/videos")
        )
        assertEquals(
            org.schabi.newpipe.extractor.channel.tabs.ChannelTabs.LIVESTREAMS,
            YouTubeScraper.extractChannelTabFilter("https://www.youtube.com/@Creator/streams")
        )
        assertNull(YouTubeScraper.extractChannelTabFilter("https://www.youtube.com/@Creator"))
        assertEquals(
            "https://www.youtube.com/@Creator",
            YouTubeScraper.normalizeChannelBaseUrl("https://www.youtube.com/@Creator/shorts")
        )
        assertEquals(
            "https://www.youtube.com/channel/UCX6OQ3DkcsbYNE6H8uQQuVA",
            YouTubeScraper.normalizeChannelBaseUrl("https://www.youtube.com/channel/UCX6OQ3DkcsbYNE6H8uQQuVA/videos/")
        )
    }

    @Test
    fun expandCollection_usesInjectedNativeCollectionExtractor() {
        val fakeResult = YouTubeScraper.ExpandedCollectionResult(
            collectionTitle = "My Kotlin Playlist",
            isChannel = false,
            entries = listOf(
                YouTubeScraper.ExpandedCollectionEntry(
                    url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                    title = "Episode 1",
                    thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
                ),
                YouTubeScraper.ExpandedCollectionEntry(
                    url = "https://www.youtube.com/watch?v=jfKfPfyJRdk",
                    title = "Episode 2",
                    thumbnailUrl = "https://i.ytimg.com/vi/jfKfPfyJRdk/hqdefault.jpg",
                ),
            ),
            hasMore = false,
        )
        val customScraper = YouTubeScraper(
            nativeCollectionExtractor = { _, _ -> fakeResult },
        )

        val expanded = kotlinx.coroutines.runBlocking {
            customScraper.expandCollection("https://www.youtube.com/playlist?list=PL123456").getOrNull()
        }

        assertNotNull(expanded)
        assertEquals("My Kotlin Playlist", expanded?.collectionTitle)
        assertEquals(2, expanded?.entries?.size)
        assertEquals("Episode 1", expanded?.entries?.get(0)?.title)

        val directMedia = kotlinx.coroutines.runBlocking {
            customScraper.extract("https://www.youtube.com/playlist?list=PL123456").getOrNull()
        }
        assertNotNull(directMedia)
        assertTrue(directMedia?.isCarousel == true)
        assertEquals(2, directMedia?.downloadUrls?.size)
    }

    @Test
    fun parseInvidiousPlaylistAndChannelJson_parsesDeduplicatesAndCapsItems() {
        val playlistJson = """
            {
              "title": "Sample Playlist",
              "videos": [
                {"videoId": "aaaaaaaaaaa", "title": "Video A", "author": "Channel X", "lengthSeconds": 120},
                {"videoId": "aaaaaaaaaaa", "title": "Duplicate A", "author": "Channel X", "lengthSeconds": 120},
                {"videoId": "bbbbbbbbbbb", "title": "Video B", "author": "Channel X", "lengthSeconds": 240},
                {"videoId": "ccccccccccc", "title": "Video C", "author": "Channel X", "lengthSeconds": 360}
              ]
            }
        """.trimIndent()

        val parsedPlaylist = scraper.parseInvidiousPlaylistJson(playlistJson, maxItems = 2)
        assertNotNull(parsedPlaylist)
        assertEquals("Sample Playlist", parsedPlaylist?.collectionTitle)
        assertFalse(parsedPlaylist?.isChannel ?: true)
        assertEquals(2, parsedPlaylist?.entries?.size)
        assertEquals("https://www.youtube.com/watch?v=aaaaaaaaaaa", parsedPlaylist?.entries?.get(0)?.url)
        assertEquals("https://www.youtube.com/watch?v=bbbbbbbbbbb", parsedPlaylist?.entries?.get(1)?.url)
        assertTrue(parsedPlaylist?.hasMore == true)

        val channelJson = """
            {
              "author": "Tech Channel",
              "videos": [
                {"videoId": "ddddddddddd", "title": "Review 1", "lengthSeconds": 300}
              ]
            }
        """.trimIndent()
        val parsedChannel = scraper.parseInvidiousChannelVideosJson(channelJson, maxItems = 10)
        assertNotNull(parsedChannel)
        assertTrue(parsedChannel?.isChannel == true)
        assertEquals("Tech Channel", parsedChannel?.collectionTitle)
        assertEquals(1, parsedChannel?.entries?.size)
    }

    @Test
    fun expandCollection_fallsBackToCustomInvidiousWhenNativeFails() {
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                if (url == "https://inv.example.com/api/v1/playlists/PLabc123") {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            """{"title":"Fallback Playlist","videos":[{"videoId":"dQw4w9WgXcQ","title":"Never Gonna"}]}"""
                                .toResponseBody("application/json".toMediaType())
                        )
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody(null))
                        .build()
                }
            }
            .build()

        val fallbackScraper = YouTubeScraper(
            client = mockClient,
            fallbackConfigProvider = { NetworkConfig(customInvidiousUrl = "https://inv.example.com") },
            nativeCollectionExtractor = { _, _ -> null },
        )

        val result = kotlinx.coroutines.runBlocking {
            fallbackScraper.expandCollection("https://www.youtube.com/playlist?list=PLabc123").getOrNull()
        }
        assertNotNull(result)
        assertEquals("Fallback Playlist", result?.collectionTitle)
        assertEquals(1, result?.entries?.size)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", result?.entries?.first()?.url)
    }
}
