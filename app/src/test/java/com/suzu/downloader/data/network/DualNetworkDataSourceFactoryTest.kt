package com.suzu.downloader.data.network

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class DualNetworkDataSourceFactoryTest {

    @Test
    fun testParseHeadersJson() {
        val json = """{"Referer":"https://example.com/watch","Cookie":"session=123","User-Agent":"SuzuBrowser"}"""
        val headers = DualNetworkDataSourceFactory.parseHeadersJson(json)
        assertEquals("https://example.com/watch", headers["Referer"])
        assertEquals("session=123", headers["Cookie"])
        assertEquals("SuzuBrowser", headers["User-Agent"])

        val empty = DualNetworkDataSourceFactory.parseHeadersJson("{}")
        assertTrue(empty.isEmpty())

        val invalid = DualNetworkDataSourceFactory.parseHeadersJson("not a json")
        assertTrue(invalid.isEmpty())
    }

    @Test
    fun testFindHeadersForUrlExactAndPrefix() {
        val dummyClient = OkHttpClient()
        val bufferTracker = AtomicLong(6000L)
        val factory = DualNetworkDataSourceFactory(
            wifiClient = dummyClient,
            cellularClient = null,
            bufferedDurationMs = bufferTracker,
        )

        val ep1Headers = mapOf("Referer" to "https://site.com/ep1", "Cookie" to "token=ep1")
        val ep2Headers = mapOf("Referer" to "https://site.com/ep2", "Cookie" to "token=ep2")

        factory.setHeadersForUrl("https://cdn.site.com/ep1/master.m3u8", ep1Headers)
        factory.setHeadersForUrl("https://cdn.site.com/ep2/master.m3u8", ep2Headers)

        // Exact match
        assertEquals("token=ep1", factory.findHeadersForUrl("https://cdn.site.com/ep1/master.m3u8")["Cookie"])
        assertEquals("token=ep2", factory.findHeadersForUrl("https://cdn.site.com/ep2/master.m3u8")["Cookie"])

        // Directory prefix match for HLS segments
        assertEquals("https://site.com/ep1", factory.findHeadersForUrl("https://cdn.site.com/ep1/segment_001.ts")["Referer"])
        assertEquals("https://site.com/ep2", factory.findHeadersForUrl("https://cdn.site.com/ep2/segment_001.ts")["Referer"])

        // Unmatched URL
        assertTrue(factory.findHeadersForUrl("https://other-domain.org/video.mp4").isEmpty())
    }

    @Test
    fun testBufferTrackingState() {
        val bufferTracker = AtomicLong(2000L)
        val dummyClient = OkHttpClient()
        val factory = DualNetworkDataSourceFactory(
            wifiClient = dummyClient,
            cellularClient = dummyClient,
            bufferedDurationMs = bufferTracker,
        )

        // Buffer kritis (< 5000L)
        assertTrue(factory.bufferedDurationMs.get() < 5000L)
        assertFalse(factory.isBoostDisabled.get())

        // Buffer aman (>= 5000L)
        bufferTracker.set(8000L)
        assertTrue(factory.bufferedDurationMs.get() >= 5000L)

        // Disable boost
        factory.isBoostDisabled.set(true)
        assertTrue(factory.isBoostDisabled.get())
    }
}
