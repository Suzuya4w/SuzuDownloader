package com.suzu.downloader.sniffer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnifferMediaGrouperTest {

    private fun item(
        id: String,
        title: String,
        pageUrl: String = "",
        url: String = "https://cdn.example.com/$id.m3u8",
        timestamp: Long = 1000L,
        customGroup: String? = null,
    ) = SniffedMediaItem(
        id = id,
        url = url,
        title = title,
        pageUrl = pageUrl,
        isHls = true,
        timestamp = timestamp,
        customGroup = customGroup,
    )

    @Test
    fun `groups anime episodes by series and sorts naturally`() {
        val items = listOf(
            item("ep10", "[SubsPlease] Sousou no Frieren - 10 (1080p).mkv", timestamp = 3000L),
            item("ep2", "Sousou no Frieren Episode 2 Sub Indo [720p]", timestamp = 2000L),
            item("ep1", "[Otakudesu] Sousou no Frieren Ep 01 [1080p]", timestamp = 1000L),
            item("sl1", "Solo Leveling S02E03 [1080p] - Samehadaku", timestamp = 4000L),
            item("sl2", "Solo Leveling S02E01 [720p]", timestamp = 3500L),
        )

        val groups = SnifferMediaGrouper.groupItems(
            items = items,
            mode = SnifferGroupMode.SERIES,
            otherGroupLabel = "Other",
            naturalSortEpisodes = true,
        )

        assertEquals(2, groups.size)
        val soloGroup = groups.first { it.title.equals("Solo Leveling", ignoreCase = true) }
        assertEquals(listOf("sl2", "sl1"), soloGroup.items.map { it.id })

        val frierenGroup = groups.first { it.title.equals("Sousou no Frieren", ignoreCase = true) }
        assertEquals(listOf("ep1", "ep2", "ep10"), frierenGroup.items.map { it.id })
    }

    @Test
    fun `falls back to pageUrl slug when stream title is generic`() {
        val generic = item(
            id = "g1",
            title = "master.m3u8",
            pageUrl = "https://anime.example.com/episode/frieren-episode-4-sub-indo/",
        )
        assertEquals("Frieren", SnifferMediaGrouper.extractSeriesTitle(generic))
        assertEquals(EpisodeOrderKey(1, 4.0), SnifferMediaGrouper.extractEpisodeOrder(generic.title, generic.pageUrl))

        val trulyUnknown = item(id = "u1", title = "videoplayback.mp4", pageUrl = "")
        assertNull(SnifferMediaGrouper.extractSeriesTitle(trulyUnknown))
    }

    @Test
    fun `custom group overrides auto detection and stays prioritized`() {
        val items = listOf(
            item("a", "video.mp4", timestamp = 1000L, customGroup = "Anime Malam Ini"),
            item("b", "Frieren Episode 1", timestamp = 2000L, customGroup = "Anime Malam Ini"),
            item("c", "Frieren Episode 2", timestamp = 3000L),
            item("d", "master.m3u8", timestamp = 5000L),
        )

        val groups = SnifferMediaGrouper.groupItems(
            items = items,
            mode = SnifferGroupMode.SERIES,
            otherGroupLabel = "Lainnya",
            naturalSortEpisodes = true,
        )

        assertEquals("Anime Malam Ini", groups[0].title)
        assertTrue(groups[0].isCustom)
        assertEquals(2, groups[0].items.size)

        assertEquals("Lainnya", groups.last().title)
        assertTrue(groups.last().isFallbackOther)
        assertFalse(groups.last().isCustom)
    }

    @Test
    fun `source mode groups streams by host and page slug`() {
        val items = listOf(
            item("1", "master.m3u8", pageUrl = "https://www.otakudesu.cloud/episode/one-piece-ep-1120/"),
            item("2", "server2.mp4", pageUrl = "https://www.otakudesu.cloud/episode/one-piece-ep-1120/"),
            item("3", "index.m3u8", pageUrl = "https://samehadaku.tv/watch/bleach-ep-5/"),
        )

        val groups = SnifferMediaGrouper.groupItems(
            items = items,
            mode = SnifferGroupMode.SOURCE,
            otherGroupLabel = "Lainnya",
        )

        assertEquals(2, groups.size)
        val opGroup = groups.first { it.items.size == 2 }
        assertTrue(opGroup.title.contains("otakudesu.cloud"))
    }

    @Test
    fun `preserveGroupOrder keeps single episode slotted between multi-episode folders`() {
        val items = listOf(
            item("k1", "Konosuba Episode 01 [720p]", timestamp = 1000L),
            item("k2", "Konosuba Episode 02 [720p]", timestamp = 2000L),
            item("s18", "Sakurasou no Pet na Kanojo Episode 18 [720p]", timestamp = 3000L),
            item("n1", "Nisekoi Episode 01 [720p]", timestamp = 4000L),
            item("n2", "Nisekoi Episode 02 [720p]", timestamp = 5000L),
        )

        val groups = SnifferMediaGrouper.groupItems(
            items = items,
            mode = SnifferGroupMode.SERIES,
            otherGroupLabel = "Lainnya",
            naturalSortEpisodes = false,
            preserveGroupOrder = true,
        )

        assertEquals(3, groups.size)
        assertEquals("Konosuba", groups[0].title)
        assertEquals("Sakurasou no Pet na Kanojo", groups[1].title)
        assertEquals("Nisekoi", groups[2].title)
        assertEquals(listOf("k1", "k2", "s18", "n1", "n2"), groups.flatMap { it.items }.map { it.id })
    }

    @Test
    fun `reorderGroupBlocks slots a folder between two other anime folders`() {
        val items = listOf(
            item("k1", "Konosuba Episode 01 [720p]"),
            item("k2", "Konosuba Episode 02 [720p]"),
            item("n1", "Nisekoi Episode 01 [720p]"),
            item("n2", "Nisekoi Episode 02 [720p]"),
            item("s18", "Sakurasou no Pet na Kanojo Episode 18 [720p]"),
        )

        val groups = SnifferMediaGrouper.groupItems(
            items = items,
            mode = SnifferGroupMode.SERIES,
            otherGroupLabel = "Lainnya",
            naturalSortEpisodes = false,
            preserveGroupOrder = true,
        )
        assertEquals(listOf("Konosuba", "Nisekoi", "Sakurasou no Pet na Kanojo"), groups.map { it.title })

        val reordered = SnifferMediaGrouper.reorderGroupBlocks(
            groups = groups,
            fromGroupIndex = 2,
            toGroupIndex = 1,
        )
        assertEquals(listOf("k1", "k2", "s18", "n1", "n2"), reordered.map { it.id })
    }

    @Test
    fun `cleanArchiveGroupTitle strips fansub tags quality and archive extension`() {
        assertEquals(
            "PSO 2",
            SnifferMediaGrouper.cleanArchiveGroupTitle("[Kusonime] PSO 2 720P.rar"),
        )
        assertEquals(
            "Sousou no Frieren",
            SnifferMediaGrouper.cleanArchiveGroupTitle("[SubsPlease] Sousou no Frieren Batch 1080p BD.zip"),
        )
    }
}
