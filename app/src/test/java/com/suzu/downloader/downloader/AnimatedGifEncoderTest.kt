package com.suzu.downloader.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class AnimatedGifEncoderTest {

    @Test
    fun encodeMultiFrameGif_producesSpecValidDecodableGif89a() {
        val width = 64
        val height = 48
        val baos = ByteArrayOutputStream()

        val encoder = AnimatedGifEncoder(width, height, baos)
        // Frame 1: red/blue gradient
        val frame1 = IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val r = (x * 255) / (width - 1)
            val b = (y * 255) / (height - 1)
            (0xFF shl 24) or (r shl 16) or (0x40 shl 8) or b
        }
        // Frame 2: green/gray gradient (tests LZW across diverse patterns & dithering)
        val frame2 = IntArray(width * height) { i ->
            val x = i % width
            val g = (x * 255) / (width - 1)
            (0xFF shl 24) or (g shl 16) or (g shl 8) or g
        }
        // Frame 3: checkerboard (tests high-entropy LZW dictionary growth)
        val frame3 = IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            if (((x / 4) + (y / 4)) % 2 == 0) 0xFFFFFFFF.toInt() else 0xFF102030.toInt()
        }

        encoder.addFrame(frame1, delayMs = 100)
        encoder.addFrame(frame2, delayMs = 100)
        encoder.addFrame(frame3, delayMs = 100)
        encoder.finish()

        val bytes = baos.toByteArray()
        assertTrue("Encoded GIF too small: ${bytes.size}", bytes.size > 900)

        // 1. Valid GIF89a header + NETSCAPE2.0 loop + 0x3B trailer
        val header = String(bytes, 0, 6, Charsets.US_ASCII)
        assertEquals("GIF89a", header)
        val ascii = String(bytes, Charsets.ISO_8859_1)
        assertTrue(ascii.contains("NETSCAPE2.0"))
        assertEquals(0x3B, bytes.last().toInt() and 0xFF)

        // 2. Real JVM ImageIO GIF reader must decode all 3 frames cleanly with exact dimensions
        val readers = ImageIO.getImageReadersByFormatName("gif")
        assertTrue(readers.hasNext())
        val reader = readers.next()
        try {
            ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { iis ->
                reader.input = iis
                val numFrames = reader.getNumImages(true)
                assertEquals(3, numFrames)
                for (f in 0 until numFrames) {
                    val img = reader.read(f)
                    assertNotNull(img)
                    assertEquals(width, img.width)
                    assertEquals(height, img.height)
                }
            }
        } finally {
            reader.dispose()
        }
    }

    @Test
    fun mediaStoreVideoThumbnailFetcher_doesNotHijackMediaStoreImagesOrGifs() {
        val fn = com.suzu.downloader.ui.util.MediaStoreVideoThumbnailFetcher::isVideoUriPathOrMime
        // Video URIs MUST still be handled
        assertTrue(fn("content", "content://media/external/video/media/42", "/external/video/media/42", null))
        assertTrue(fn("content", "content://com.android.externalstorage.documents/document/clip.mp4", "/document/clip.mp4", "video/mp4"))
        assertTrue(fn("file", "file:///storage/emulated/0/Movies/test.mp4", "/storage/emulated/0/Movies/test.mp4", null))

        // Image / GIF / Motion Photo / Audio URIs MUST NOT be hijacked (must reach coil-gif & full-res decoder!)
        org.junit.Assert.assertFalse(fn("content", "content://media/external/images/media/99", "/external/images/media/99", "image/gif"))
        org.junit.Assert.assertFalse(fn("content", "content://media/external/images/media/100", "/external/images/media/100", null))
        org.junit.Assert.assertFalse(fn("content", "content://com.android.externalstorage.documents/document/anim.gif", "/document/anim.gif", "image/gif"))
        org.junit.Assert.assertFalse(fn("content", "content://media/external/audio/media/55", "/external/audio/media/55", "audio/mpeg"))
        org.junit.Assert.assertFalse(fn("file", "file:///storage/emulated/0/Pictures/anim.gif", "/storage/emulated/0/Pictures/anim.gif", null))
    }

    @Test
    fun photoMusicVideoEncoder_computes16AlignedAspectPreservingDimensions() {
        val (w1, h1) = PhotoMusicVideoEncoder.computeEvenVideoDimensions(4300, 2416, maxLongEdge = 1080)
        assertEquals(0, w1 % 16)
        assertEquals(0, h1 % 16)
        assertTrue(w1 <= 1080 && h1 <= 1080)
        assertTrue(w1 > h1)

        // Portrait 9:16 photo
        val (w2, h2) = PhotoMusicVideoEncoder.computeEvenVideoDimensions(1080, 1920, maxLongEdge = 1080)
        assertEquals(0, w2 % 16)
        assertEquals(0, h2 % 16)
        assertTrue(h2 > w2)

        // Small image stays >= 64 and 16-aligned
        val (w3, h3) = PhotoMusicVideoEncoder.computeEvenVideoDimensions(40, 30, maxLongEdge = 1080)
        assertEquals(64, w3)
        assertEquals(64, h3)
    }
}
