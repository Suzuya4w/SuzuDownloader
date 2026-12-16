package com.suzu.downloader.downloader

import com.suzu.downloader.scraper.TikTokScraper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionPhotoMuxerTest {

    @Test
    fun muxBytes_injectsValidXmpAfterApp0AndAppendsMp4Payload() {
        // Minimal JPEG: SOI (FF D8) + APP0 JFIF (FF E0, len=00 04, payload=01 02) + EOI (FF D9)
        val minimalJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xE0.toByte(), 0x00, 0x04, 0x01, 0x02,
            0xFF.toByte(), 0xD9.toByte(),
        )
        // Minimal fake MP4 box (ftyp...)
        val fakeMp4 = ByteArray(24) { idx -> (0x20 + idx).toByte() }.apply {
            this[4] = 'f'.code.toByte()
            this[5] = 't'.code.toByte()
            this[6] = 'y'.code.toByte()
            this[7] = 'p'.code.toByte()
        }

        val muxed = MotionPhotoMuxer.muxBytes(minimalJpeg, fakeMp4)
        assertNotNull(muxed)
        val bytes = muxed!!

        // 1. Starts with SOI + APP0 preserved at index 0..7
        assertEquals(0xFF, bytes[0].toInt() and 0xFF)
        assertEquals(0xD8, bytes[1].toInt() and 0xFF)
        assertEquals(0xFF, bytes[2].toInt() and 0xFF)
        assertEquals(0xE0, bytes[3].toInt() and 0xFF)

        // 2. APP1 XMP segment inserted immediately after APP0 at offset 8
        assertEquals(0xFF, bytes[8].toInt() and 0xFF)
        assertEquals(0xE1, bytes[9].toInt() and 0xFF)

        val ascii = String(bytes, Charsets.ISO_8859_1)
        assertTrue(ascii.contains("http://ns.adobe.com/xap/1.0/\u0000"))
        assertTrue(ascii.contains("GCamera:MotionPhoto=\"1\""))
        assertTrue(ascii.contains("GCamera:MicroVideoOffset=\"${fakeMp4.size}\""))
        assertTrue(ascii.contains("Item:Length=\"${fakeMp4.size}\""))

        // 3. Exact MP4 bytes appended at the end of the file
        val trailing = bytes.copyOfRange(bytes.size - fakeMp4.size, bytes.size)
        assertArrayEquals(fakeMp4, trailing)

        // 4. Rejects non-JPEG input
        assertNull(MotionPhotoMuxer.muxBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47), fakeMp4))
    }

    @Test
    fun wrapAndUnwrapMotionVideoUrl_roundTripsSafely() {
        val raw = "https://v16m.tiktokcdn-us.com/test/video.mp4"
        val wrapped = MotionPhotoMuxer.wrapMotionVideoUrl(raw)
        assertEquals(raw, MotionPhotoMuxer.unwrapMotionVideoUrl(wrapped))
        assertNull(MotionPhotoMuxer.unwrapMotionVideoUrl("https://normal-audio.com/song.mp3"))
        assertNull(MotionPhotoMuxer.unwrapMotionVideoUrl(null))
    }

    @Test
    fun tikTokParseTikWmJson_extractsLiveImagesAndMotionPhotoOptions() {
        val sampleJson = """
            {
              "code": 0,
              "msg": "success",
              "data": {
                "id": "7714938755471117586",
                "cover": "https://cdn.example.com/cover.webp",
                "music": "https://cdn.example.com/bg.mp3",
                "play": "https://cdn.example.com/bg.mp3",
                "images": [
                  "https://cdn.example.com/slide1.jpeg",
                  "https://cdn.example.com/slide2.jpeg"
                ],
                "live_images": [
                  "https://cdn.example.com/live1.mp4?mime_type=video_mp4",
                  "https://cdn.example.com/live2.mp4?mime_type=video_mp4"
                ]
              }
            }
        """.trimIndent()

        val result = TikTokScraper().parseTikWmJson(sampleJson, "https://vt.tiktok.com/ZSGfK5wcB/")
        assertTrue(result.isSuccess)
        val item = result.getOrThrow()

        assertTrue(item.isVideo)
        assertTrue(item.isCarousel)
        assertEquals(2, item.downloadUrls.size)
        assertEquals("https://cdn.example.com/live1.mp4?mime_type=video_mp4", item.downloadUrls[0])

        val allLiveOpt = item.formatOptions.firstOrNull { it.id == "tiktok_all_live_videos" }
        assertNotNull(allLiveOpt)
        assertTrue(allLiveOpt!!.isVideo)
        assertEquals(2, allLiveOpt.batchUrls.size)

        val allMotionOpt = item.formatOptions.firstOrNull { it.id == "tiktok_all_motion_photos" }
        assertNotNull(allMotionOpt)
        assertEquals(false, allMotionOpt!!.isVideo)
        assertEquals("jpg", allMotionOpt.ext)
        assertEquals(2, allMotionOpt.batchUrls.size)
        assertEquals(2, allMotionOpt.batchCompanionUrls.size)

        val singleMotion1 = item.formatOptions.firstOrNull { it.id == "tiktok_motion_photo_1" }
        assertNotNull(singleMotion1)
        assertEquals("https://cdn.example.com/slide1.jpeg", singleMotion1!!.downloadUrl)
        assertEquals("https://cdn.example.com/live1.mp4?mime_type=video_mp4", singleMotion1.companionUrl)

        val allPhotosOpt = item.formatOptions.firstOrNull { it.id == "tiktok_all_photos" }
        assertNotNull(allPhotosOpt)
        assertEquals(2, allPhotosOpt!!.batchUrls.size)

        val musicOpt = item.formatOptions.firstOrNull { it.id == "tiktok_music" }
        assertNotNull(musicOpt)
        assertEquals("mp3", musicOpt!!.ext)
    }

    @Test
    fun findEmbeddedMp4OffsetInBytes_roundTripsMuxedMotionPhotoAndSamsungMarker() {
        val minimalJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xE0.toByte(), 0x00, 0x04, 0x01, 0x02,
            0xFF.toByte(), 0xD9.toByte(),
        )
        val fakeMp4 = ByteArray(48) { idx -> (0x30 + idx).toByte() }.apply {
            this[0] = 0x00; this[1] = 0x00; this[2] = 0x00; this[3] = 0x18
            this[4] = 'f'.code.toByte()
            this[5] = 't'.code.toByte()
            this[6] = 'y'.code.toByte()
            this[7] = 'p'.code.toByte()
        }

        // 1. Round-trip Google Motion Photo v1+v2 (including custom Key Photo presentationTimestampUs)
        val muxed = MotionPhotoMuxer.muxBytes(minimalJpeg, fakeMp4, presentationTimestampUs = 1_500_000L)!!
        val xmp = MotionPhotoMuxer.extractXmpFromJpegHeader(muxed)
        assertNotNull(xmp)
        assertTrue(xmp!!.contains("GCamera:MotionPhotoPresentationTimestampUs=\"1500000\""))
        assertTrue(xmp.contains("GCamera:MicroVideoPresentationTimestampUs=\"1500000\""))
        assertEquals(fakeMp4.size.toLong(), MotionPhotoMuxer.parseVideoLengthFromXmp(xmp))

        val offset = MotionPhotoMuxer.findEmbeddedMp4OffsetInBytes(muxed)
        assertEquals(muxed.size - fakeMp4.size, offset)
        assertArrayEquals(fakeMp4, muxed.copyOfRange(offset, muxed.size))

        // 2. Samsung MotionPhoto_Data fallback
        val samsungBytes = ByteArray(40) { 0x11 }.apply {
            this[0] = 0xFF.toByte()
            this[1] = 0xD8.toByte()
        } + "MotionPhoto_Data".toByteArray(Charsets.US_ASCII) + fakeMp4
        val samsungOffset = MotionPhotoMuxer.findEmbeddedMp4OffsetInBytes(samsungBytes)
        assertEquals(samsungBytes.size - fakeMp4.size, samsungOffset)
        assertArrayEquals(fakeMp4, samsungBytes.copyOfRange(samsungOffset, samsungBytes.size))

        // 3. Regular still JPEG returns -1
        assertEquals(-1, MotionPhotoMuxer.findEmbeddedMp4OffsetInBytes(minimalJpeg))
    }

    @Test
    fun applyLivePhotoDownloadMode_mapsAllThreeModesAcrossCarouselSlides() {
        val sampleJson = """
            {
              "code": 0,
              "msg": "success",
              "data": {
                "id": "7714938755471117586",
                "cover": "https://cdn.example.com/cover.webp",
                "music": "https://cdn.example.com/bg.mp3",
                "play": "https://cdn.example.com/bg.mp3",
                "images": [
                  "https://cdn.example.com/slide1.jpeg",
                  "https://cdn.example.com/slide2.jpeg"
                ],
                "live_images": [
                  "https://cdn.example.com/live1.mp4?mime_type=video_mp4",
                  "https://cdn.example.com/live2.mp4?mime_type=video_mp4"
                ]
              }
            }
        """.trimIndent()
        val rawItem = TikTokScraper().parseTikWmJson(sampleJson, "https://vt.tiktok.com/ZSGPLbYQo/").getOrThrow()

        // Preview also exposes batch MP4 + Music option
        val allLiveMusicOpt = rawItem.formatOptions.firstOrNull { it.id == "tiktok_all_live_videos_music" }
        assertNotNull(allLiveMusicOpt)
        assertEquals(2, allLiveMusicOpt!!.batchUrls.size)
        assertEquals(listOf("https://cdn.example.com/bg.mp3", "https://cdn.example.com/bg.mp3"), allLiveMusicOpt.batchCompanionUrls)

        // 1. MOTION_PHOTO mode -> still JPGs + motion_video: companion for EVERY slide
        val (motionItem, motionCompanions) = com.suzu.downloader.worker.DownloadPostProcessor.applyLivePhotoDownloadMode(
            rawItem,
            com.suzu.downloader.data.preferences.LivePhotoDownloadMode.MOTION_PHOTO,
        )
        assertEquals(false, motionItem.isVideo)
        assertTrue(motionItem.title.endsWith("_MP.jpg"))
        assertEquals(listOf("https://cdn.example.com/slide1.jpeg", "https://cdn.example.com/slide2.jpeg"), motionItem.downloadUrls)
        assertEquals(2, motionCompanions.size)
        assertEquals("https://cdn.example.com/live1.mp4?mime_type=video_mp4", MotionPhotoMuxer.unwrapMotionVideoUrl(motionCompanions[0]))
        assertEquals("https://cdn.example.com/live2.mp4?mime_type=video_mp4", MotionPhotoMuxer.unwrapMotionVideoUrl(motionCompanions[1]))

        // 2. VIDEO_ONLY mode -> pure MP4 clips without background music
        val (videoOnlyItem, videoOnlyCompanions) = com.suzu.downloader.worker.DownloadPostProcessor.applyLivePhotoDownloadMode(
            rawItem,
            com.suzu.downloader.data.preferences.LivePhotoDownloadMode.VIDEO_ONLY,
        )
        assertTrue(videoOnlyItem.isVideo)
        assertNull(videoOnlyItem.audioUrl)
        assertTrue(videoOnlyCompanions.isEmpty())

        // 3. VIDEO_WITH_MUSIC mode -> MP4 clips + bg music companion for EVERY slide
        val (videoMusicItem, videoMusicCompanions) = com.suzu.downloader.worker.DownloadPostProcessor.applyLivePhotoDownloadMode(
            rawItem,
            com.suzu.downloader.data.preferences.LivePhotoDownloadMode.VIDEO_WITH_MUSIC,
        )
        assertTrue(videoMusicItem.isVideo)
        assertEquals("https://cdn.example.com/bg.mp3", videoMusicItem.audioUrl)
        assertEquals(listOf("https://cdn.example.com/bg.mp3", "https://cdn.example.com/bg.mp3"), videoMusicCompanions)
    }
}
