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
}
