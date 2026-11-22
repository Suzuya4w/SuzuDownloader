package com.suzu.downloader.downloader

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class HlsDownloadEngineTest {

    private val engine = HlsDownloadEngine()

    @Test
    fun computeDefaultIv_sequenceNumber_produces128BitBigEndian() {
        val iv1 = HlsDownloadEngine.computeDefaultIv(1L)
        val expected1 = ByteArray(16)
        expected1[15] = 1

        assertArrayEquals(expected1, iv1)

        val iv258 = HlsDownloadEngine.computeDefaultIv(258L)
        val expected258 = ByteArray(16)
        expected258[14] = 1 // 256
        expected258[15] = 2 // +2 = 258

        assertArrayEquals(expected258, iv258)
    }

    @Test
    fun parseHexIv_hexString_parses16Bytes() {
        val hex = "0x0000000000000000000000000000000A"
        val iv = HlsDownloadEngine.parseHexIv(hex)
        assertEquals(16, iv.size)
        assertEquals(0x0A.toByte(), iv[15])
    }

    @Test
    fun resolveUrl_relativeAndAbsolute_resolvesCorrectly() {
        val base = "https://cdn.example.com/hls/video/master.m3u8"
        assertEquals("https://cdn.example.com/hls/video/720p.m3u8", HlsDownloadEngine.resolveUrl(base, "720p.m3u8"))
        assertEquals("https://cdn.example.com/hls/audio/en.m3u8", HlsDownloadEngine.resolveUrl(base, "../audio/en.m3u8"))
        assertEquals("https://othercdn.com/seg1.ts", HlsDownloadEngine.resolveUrl(base, "https://othercdn.com/seg1.ts"))
    }

    @Test
    fun decryptAes128_encryptedData_decryptsCleanly() {
        val originalText = "SuzuDownloader_Secret_HLS_Video_Data"
        val key = "1234567890123456".toByteArray(Charsets.UTF_8)
        val iv = "abcdefghijklmnop".toByteArray(Charsets.UTF_8)

        // Encrypt with standard Java Cipher
        val cipher = try {
            Cipher.getInstance("AES/CBC/PKCS7Padding")
        } catch (_: Exception) {
            Cipher.getInstance("AES/CBC/PKCS5Padding")
        }
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(originalText.toByteArray(Charsets.UTF_8))

        // Decrypt using HlsDownloadEngine
        val decrypted = HlsDownloadEngine.decryptAes128(encrypted, key, iv)
        assertEquals(originalText, String(decrypted, Charsets.UTF_8))
    }

    @Test
    fun parseMasterPlaylist_extractsVariantsAndSeparateAudio() {
        val masterContent = """
        #EXTM3U
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio-aac",NAME="English",DEFAULT=YES,URI="audio/en.m3u8"
        #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,AUDIO="audio-aac"
        360p.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720,AUDIO="audio-aac"
        720p.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,AUDIO="audio-aac"
        1080p.m3u8
        """.trimIndent()

        val master = engine.parseMasterPlaylist(masterContent, "https://cdn.example.com/master.m3u8")

        assertEquals(3, master.variants.size)
        assertEquals(1, master.audioPlaylists.size)
        assertEquals("https://cdn.example.com/audio/en.m3u8", master.audioPlaylists["audio-aac"])

        val best = engine.selectBestVariant(master)
        assertNotNull(best)
        assertEquals(5000000L, best!!.bandwidth)
        assertEquals("1920x1080", best.resolution)
        assertEquals("https://cdn.example.com/1080p.m3u8", best.url)
        assertEquals("audio-aac", best.audioGroupId)
    }

    @Test
    fun parseMediaPlaylist_tsSegmentsWithAes128AndByteRange_parsesProperly() {
        val mediaContent = """
        #EXTM3U
        #EXT-X-TARGETDURATION:6
        #EXT-X-MEDIA-SEQUENCE:100
        #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
        #EXT-X-BYTERANGE:1000@0
        #EXTINF:6.0,
        segment.ts
        #EXT-X-BYTERANGE:1500@1000
        #EXTINF:5.5,
        segment.ts
        """.trimIndent()

        val playlist = engine.parseMediaPlaylist(mediaContent, "https://cdn.example.com/video/stream.m3u8")

        assertEquals(2, playlist.segments.size)
        assertEquals(6.0, playlist.targetDurationSec, 0.001)
        assertFalse(playlist.isFmp4)

        val seg0 = playlist.segments[0]
        assertEquals(100L, seg0.sequenceNumber)
        assertEquals(1000L, seg0.byteRangeLength)
        assertEquals(0L, seg0.byteRangeOffset)
        assertEquals("https://cdn.example.com/video/key.bin", seg0.keyUrl)
        assertArrayEquals(HlsDownloadEngine.computeDefaultIv(100L), seg0.keyIv)

        val seg1 = playlist.segments[1]
        assertEquals(101L, seg1.sequenceNumber)
        assertEquals(1500L, seg1.byteRangeLength)
        assertEquals(1000L, seg1.byteRangeOffset)
        assertArrayEquals(HlsDownloadEngine.computeDefaultIv(101L), seg1.keyIv)
    }

    @Test
    fun parseMediaPlaylist_fmp4WithInitMap_parsesInitSegment() {
        val fmp4Content = """
        #EXTM3U
        #EXT-X-TARGETDURATION:4
        #EXT-X-MAP:URI="init.mp4"
        #EXTINF:4.0,
        seg_1.m4s
        #EXTINF:4.0,
        seg_2.m4s
        """.trimIndent()

        val playlist = engine.parseMediaPlaylist(fmp4Content, "https://cdn.example.com/fmp4/index.m3u8")

        assertTrue(playlist.isFmp4)
        assertEquals("https://cdn.example.com/fmp4/init.mp4", playlist.initSegmentUrl)
        assertEquals(2, playlist.segments.size)
        assertEquals("https://cdn.example.com/fmp4/seg_1.m4s", playlist.segments[0].url)
    }
}
