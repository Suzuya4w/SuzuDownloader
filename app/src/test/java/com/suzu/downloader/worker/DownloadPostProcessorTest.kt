package com.suzu.downloader.worker

import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadPostProcessorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun applyPreferredQuality_selectsMatchingOptionAndUpdatesExtension() {
        val raw = MediaItem(
            title = "Sample Video.mp4",
            downloadUrls = listOf("https://cdn.example.com/720.mp4"),
            isVideo = true,
            sourcePlatform = "YouTube",
            formatOptions = listOf(
                MediaFormatOption(
                    id = "720p",
                    label = "720p MP4",
                    downloadUrl = "https://cdn.example.com/720.mp4",
                    qualityLabel = "720p",
                    ext = "mp4",
                    isVideo = true,
                ),
                MediaFormatOption(
                    id = "1080p",
                    label = "1080p MKV",
                    downloadUrl = "https://cdn.example.com/1080.mkv",
                    qualityLabel = "1080p",
                    ext = "mkv",
                    isVideo = true,
                ),
            ),
        )

        val adjusted = DownloadPostProcessor.applyPreferredQuality(raw, "1080p", null)
        assertEquals(listOf("https://cdn.example.com/1080.mkv"), adjusted.downloadUrls)
        assertEquals("Sample Video.mkv", adjusted.title)
        assertTrue(adjusted.isVideo)
    }

    @Test
    fun applyPreferredQuality_clearsAudioUrlForProgressiveButKeepsForDashAndAudioOnly() {
        val raw = MediaItem(
            title = "YouTube_Clip.mp4",
            downloadUrls = listOf("https://cdn.example.com/360p_prog.mp4"),
            isVideo = true,
            sourcePlatform = "YouTube",
            audioUrl = "https://cdn.example.com/audio.m4a",
            formatOptions = listOf(
                MediaFormatOption(
                    id = "yt_native_360p_mp4",
                    label = "360p (MP4)",
                    downloadUrl = "https://cdn.example.com/360p_prog.mp4",
                    qualityLabel = "360p",
                    ext = "mp4",
                    isVideo = true,
                    requiresAudioMux = false,
                ),
                MediaFormatOption(
                    id = "yt_native_vo_1080p_mp4",
                    label = "1080p (MP4)",
                    downloadUrl = "https://cdn.example.com/1080p_dash.mp4",
                    qualityLabel = "1080p",
                    ext = "mp4",
                    isVideo = true,
                    requiresAudioMux = true,
                ),
            ),
        )

        val progressive = DownloadPostProcessor.applyPreferredQuality(raw, "360p", null, isAudioOnly = false)
        assertNull(progressive.audioUrl)

        val dash = DownloadPostProcessor.applyPreferredQuality(raw, "1080p", null, isAudioOnly = false)
        assertEquals("https://cdn.example.com/audio.m4a", dash.audioUrl)

        val audioOnly = DownloadPostProcessor.applyPreferredQuality(raw, "360p", null, isAudioOnly = true)
        assertEquals("https://cdn.example.com/audio.m4a", audioOnly.audioUrl)
    }

    @Test
    fun validateDownloadedFile_rejectsTooSmallAndHtmlFiles_acceptsValidBinary() {
        val tiny = tempFolder.newFile("tiny.mp4")
        tiny.writeBytes(ByteArray(128))
        assertNotNull(DownloadPostProcessor.validateDownloadedFile(tiny))

        val html = tempFolder.newFile("page.mp4")
        html.writeBytes(("<!DOCTYPE html><html><body>Login</body></html>" + " ".repeat(1200)).toByteArray())
        assertNotNull(DownloadPostProcessor.validateDownloadedFile(html))

        val valid = tempFolder.newFile("valid.mp4")
        valid.writeBytes(ByteArray(2048) { 0x41 })
        assertNull(DownloadPostProcessor.validateDownloadedFile(valid))
    }

    @Test
    fun detectArchiveOrDocMagicExtension_identifiesZipAndPdf() {
        val zip = tempFolder.newFile("archive.bin")
        zip.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x00))
        assertEquals("zip", DownloadPostProcessor.detectArchiveOrDocMagicExtension(zip))

        val pdf = tempFolder.newFile("doc.bin")
        pdf.writeBytes(byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D, 0x31))
        assertEquals("pdf", DownloadPostProcessor.detectArchiveOrDocMagicExtension(pdf))
    }

    @Test
    fun parseRequestHeaders_parsesValidJsonAndHandlesInvalidGracefully() {
        val parsed = DownloadPostProcessor.parseRequestHeaders("""{"Referer":"https://example.com","User-Agent":"Suzu"}""")
        assertNotNull(parsed)
        assertEquals("https://example.com", parsed!!["Referer"])
        assertEquals("Suzu", parsed["User-Agent"])

        assertNull(DownloadPostProcessor.parseRequestHeaders("not-json"))
        assertNull(DownloadPostProcessor.parseRequestHeaders(null))
    }

    @Test
    fun applyAudioOnlyOverride_switchesUrlAndDisablesVideoFlag() {
        val raw = MediaItem(
            title = "Clip.mp4",
            downloadUrls = listOf("https://cdn.example.com/video.mp4"),
            isVideo = true,
            sourcePlatform = "TikTok",
            audioUrl = "https://cdn.example.com/audio.mp3",
        )
        val audio = DownloadPostProcessor.applyAudioOnlyOverride(raw, isAudioOnly = true)
        assertFalse(audio.isVideo)
        assertEquals("Clip.mp3", audio.title)
        assertEquals(listOf("https://cdn.example.com/audio.mp3"), audio.downloadUrls)
    }

    @Test
    fun applyAudioOnlyOverride_preservesActualAudioFormatForNonMp3Streams() {
        val ytM4a = MediaItem(
            title = "Suzu_YT_Song.mp4",
            downloadUrls = listOf("https://googlevideo.com/videoplayback?itag=137&mime=video%2Fmp4"),
            isVideo = true,
            sourcePlatform = "YouTube",
            audioUrl = "https://googlevideo.com/videoplayback?itag=140&mime=audio%2Fmp4",
        )
        val ytRes = DownloadPostProcessor.applyAudioOnlyOverride(ytM4a, isAudioOnly = true)
        assertEquals("Suzu_YT_Song.m4a", ytRes.title)

        val redditDash = MediaItem(
            title = "Reddit_Clip.mp4",
            downloadUrls = listOf("https://v.redd.it/abc/DASH_720.mp4"),
            isVideo = true,
            sourcePlatform = "Reddit",
            audioUrl = "https://v.redd.it/abc/DASH_audio.mp4",
        )
        val redditRes = DownloadPostProcessor.applyAudioOnlyOverride(redditDash, isAudioOnly = true)
        assertEquals("Reddit_Clip.m4a", redditRes.title)

        val ytOpus = MediaItem(
            title = "Opus_Track.mp4",
            downloadUrls = listOf("https://googlevideo.com/videoplayback?itag=248"),
            isVideo = true,
            sourcePlatform = "YouTube",
            audioUrl = "https://googlevideo.com/videoplayback?itag=251&mime=audio%2Fwebm",
        )
        val opusRes = DownloadPostProcessor.applyAudioOnlyOverride(ytOpus, isAudioOnly = true)
        assertEquals("Opus_Track.opus", opusRes.title)
    }

    @Test
    fun detectAudioMagicExtension_identifiesMp3M4aOggAndWebm() {
        val mp3File = tempFolder.newFile("track_id3.bin")
        mp3File.writeBytes(byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x00, 0x00, 0x00))
        assertEquals("mp3", DownloadPostProcessor.detectAudioMagicExtension(mp3File))

        val m4aFile = tempFolder.newFile("track_ftyp.bin")
        m4aFile.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x20, 0x66, 0x74, 0x79, 0x70, 0x4D, 0x34, 0x41, 0x20))
        assertEquals("m4a", DownloadPostProcessor.detectAudioMagicExtension(m4aFile))

        val oggFile = tempFolder.newFile("track_ogg.bin")
        oggFile.writeBytes(byteArrayOf(0x4F, 0x67, 0x67, 0x53, 0x00, 0x02, 0x00, 0x00))
        assertEquals("ogg", DownloadPostProcessor.detectAudioMagicExtension(oggFile))

        val webmFile = tempFolder.newFile("track_webm.bin")
        webmFile.writeBytes(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x9F.toByte(), 0x42, 0x86.toByte(), 0x81.toByte()))
        assertEquals("webm", DownloadPostProcessor.detectAudioMagicExtension(webmFile))
    }

    @Test
    fun isExplicitHtmlTarget_and_validateDownloadedFileAllowHtml_handleHtmlTargetsProperly() {
        assertTrue(DownloadPostProcessor.isExplicitHtmlTarget("https://example.com/guide.html?ref=1"))
        assertTrue(DownloadPostProcessor.isExplicitHtmlTarget("https://example.com/index.HTM"))
        assertTrue(DownloadPostProcessor.isExplicitHtmlTarget("https://example.com/article", "Article.html"))
        assertFalse(DownloadPostProcessor.isExplicitHtmlTarget("https://example.com/article", "video.mp4"))

        val smallHtml = tempFolder.newFile("saved.html")
        smallHtml.writeBytes("<!DOCTYPE html><html><body>Hi</body></html>".toByteArray())
        assertNotNull(DownloadPostProcessor.validateDownloadedFile(smallHtml, allowHtml = false))
        assertNull(DownloadPostProcessor.validateDownloadedFile(smallHtml, allowHtml = true))

        val emptyHtml = tempFolder.newFile("empty.html")
        assertNotNull(DownloadPostProcessor.validateDownloadedFile(emptyHtml, allowHtml = true))
    }

    @Test
    fun resolveRequestedOggOpusExtension_and_replaceFileExtension_workCorrectly() {
        assertEquals("opus", DownloadPostProcessor.resolveRequestedOggOpusExtension("Suzu_YT_Song.opus", sdkInt = 29))
        assertEquals("ogg", DownloadPostProcessor.resolveRequestedOggOpusExtension("Suzu_YT_Song.OGG", sdkInt = 34))
        assertNull(DownloadPostProcessor.resolveRequestedOggOpusExtension("Suzu_YT_Song.m4a", sdkInt = 34))
        assertNull(DownloadPostProcessor.resolveRequestedOggOpusExtension("Suzu_YT_Song.opus", sdkInt = 28))

        assertEquals("Suzu_YT_Song.m4a", DownloadPostProcessor.replaceFileExtension("Suzu_YT_Song.opus", "m4a"))
        assertEquals("Suzu_YT_Song.opus", DownloadPostProcessor.replaceFileExtension("Suzu_YT_Song", ".opus"))
    }
}
