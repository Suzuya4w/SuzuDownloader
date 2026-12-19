package com.suzu.downloader.data.repository

import com.suzu.downloader.sniffer.HlsVariantOption
import com.suzu.downloader.sniffer.SniffedMediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnifferCacheRepositoryTest {

    private fun makeItem(
        id: String,
        url: String,
        timestamp: Long,
        title: String = "Video $id",
        quality: String? = null,
    ) = SniffedMediaItem(
        id = id,
        url = url,
        title = title,
        pageUrl = "https://example.com/watch/$id",
        headers = mapOf("Referer" to "https://example.com/watch/$id"),
        isHls = url.endsWith(".m3u8"),
        isVideo = true,
        timestamp = timestamp,
        quality = quality,
    )

    @Test
    fun pruneAndCap_removesExpiredAndDeduplicatesAndCapsAtMax() {
        val now = 1_000_000_000L
        val ttl = SnifferCacheRepository.CACHE_TTL_MS
        val items = mutableListOf(
            makeItem("expired", "https://cdn.example.com/expired.mp4", now - ttl - 1L),
            makeItem("dup_old", "https://cdn.example.com/dup.mp4", now - 10_000L),
            makeItem("dup_new", "https://cdn.example.com/dup.mp4", now - 1_000L),
        )
        for (i in 1..35) {
            items.add(makeItem("ep$i", "https://cdn.example.com/ep$i.mp4", now - (i * 100L)))
        }

        val result = SnifferCacheRepository.pruneAndCap(items, nowMs = now)

        assertEquals(SnifferCacheRepository.MAX_CACHED_ITEMS, result.size)
        assertFalse(result.any { it.id == "expired" })
        assertEquals(1, result.count { it.url == "https://cdn.example.com/dup.mp4" })
        assertEquals("ep1", result.first().id)
    }

    @Test
    fun upsertAndPrune_mergesExistingMetadataAndMovesToTop() {
        val now = 2_000_000_000L
        val existing = listOf(
            makeItem("1", "https://cdn.example.com/1.m3u8", now - 5_000L, title = "Ep 1", quality = "720p HD"),
            makeItem("2", "https://cdn.example.com/2.m3u8", now - 2_000L, title = "Ep 2"),
        )
        val incoming = makeItem("1_new", "https://cdn.example.com/1.m3u8", now, title = "", quality = null)
            .copy(isResolvingMetadata = true)

        val updated = SnifferCacheRepository.upsertAndPrune(existing, incoming, nowMs = now)

        assertEquals(2, updated.size)
        assertEquals("https://cdn.example.com/1.m3u8", updated.first().url)
        assertEquals("Ep 1", updated.first().title)
        assertEquals("720p HD", updated.first().quality)
        assertFalse(updated.first().isResolvingMetadata)
    }

    @Test
    fun serializeAndParseRoundTrip_preservesHeadersAndMetadata() {
        val items = listOf(
            makeItem("a", "https://cdn.example.com/a.m3u8", 123_456_789L, title = "Anime Ep 1", quality = "1080p FHD")
                .copy(sizeBytes = 42_000_000L, durationMs = 1_440_000L)
        )

        val json = SnifferCacheRepository.serializeToJson(items)
        val parsed = SnifferCacheRepository.parseFromJson(json)

        assertEquals(1, parsed.size)
        val restored = parsed.first()
        assertEquals("a", restored.id)
        assertEquals("https://cdn.example.com/a.m3u8", restored.url)
        assertEquals("Anime Ep 1", restored.title)
        assertEquals("1080p FHD", restored.quality)
        assertEquals(42_000_000L, restored.sizeBytes)
        assertEquals(1_440_000L, restored.durationMs)
        assertEquals("https://example.com/watch/a", restored.headers["Referer"])
        assertTrue(restored.isHls)
    }

    @Test
    fun serializeAndParseRoundTrip_preservesHlsVariantsSelectedVariantAndStatusCode() {
        val variants = listOf(
            HlsVariantOption("1080p FHD", "https://cdn.example.com/1080p.m3u8", 5_000_000L),
            HlsVariantOption("720p HD", "https://cdn.example.com/720p.m3u8", 2_500_000L),
        )
        val items = listOf(
            makeItem("v", "https://cdn.example.com/master.m3u8", 123_456_789L)
                .copy(
                    hlsVariants = variants,
                    selectedVariantUrl = "https://cdn.example.com/720p.m3u8",
                    httpStatusCode = 403,
                )
        )

        val json = SnifferCacheRepository.serializeToJson(items)
        val parsed = SnifferCacheRepository.parseFromJson(json)

        assertEquals(1, parsed.size)
        val restored = parsed.first()
        assertEquals(2, restored.hlsVariants.size)
        assertEquals("720p HD", restored.hlsVariants[1].label)
        assertEquals("https://cdn.example.com/720p.m3u8", restored.selectedVariantUrl)
        assertEquals("https://cdn.example.com/720p.m3u8", restored.effectiveMediaUrl)
        assertEquals("720p HD", restored.effectiveQuality)
        assertEquals(403, restored.httpStatusCode)
        assertTrue(restored.isLinkExpired)
    }

    @Test
    fun updateIfPresentInList_returnsNullWhenItemAlreadyDeleted() {
        val now = 3_000_000_000L
        val current = listOf(
            makeItem("keep", "https://cdn.example.com/keep.mp4", now - 1_000L, title = "Keep"),
        )
        val deletedResolved = makeItem("deleted", "https://cdn.example.com/deleted.mp4", now, title = "Deleted Full Info", quality = "1080p FHD")
            .copy(sizeBytes = 99_000_000L, durationMs = 600_000L)

        val result = SnifferCacheRepository.updateIfPresentInList(current, deletedResolved, nowMs = now)

        org.junit.Assert.assertNull(result)
    }

    @Test
    fun updateIfPresentInList_updatesMetadataAndPreservesUserCustomGroupAndVariant() {
        val now = 3_000_000_000L
        val existing = listOf(
            makeItem("1", "https://cdn.example.com/master.m3u8", now - 5_000L, title = "Anime Ep 1")
                .copy(
                    customGroup = "Favorit",
                    selectedVariantUrl = "https://cdn.example.com/720p.m3u8",
                    isResolvingMetadata = true,
                )
        )
        val resolved = makeItem("1", "https://cdn.example.com/master.m3u8", now, title = "Anime Ep 1", quality = "1080p FHD")
            .copy(
                sizeBytes = 120_000_000L,
                durationMs = 1_420_000L,
                hlsVariants = listOf(
                    HlsVariantOption("1080p FHD", "https://cdn.example.com/1080p.m3u8", 5_000_000L),
                    HlsVariantOption("720p HD", "https://cdn.example.com/720p.m3u8", 2_500_000L),
                ),
            )

        val updated = SnifferCacheRepository.updateIfPresentInList(existing, resolved, nowMs = now)

        org.junit.Assert.assertNotNull(updated)
        assertEquals(1, updated!!.size)
        val item = updated.first()
        assertEquals(120_000_000L, item.sizeBytes)
        assertEquals(1_420_000L, item.durationMs)
        assertEquals("1080p FHD", item.quality)
        assertEquals("Favorit", item.customGroup)
        assertEquals("https://cdn.example.com/720p.m3u8", item.selectedVariantUrl)
        assertFalse(item.isResolvingMetadata)
    }
}
