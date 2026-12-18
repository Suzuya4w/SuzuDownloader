package com.suzu.downloader.sniffer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OnlineSubtitleSearchAndArchiveTest {

    @Test
    fun parseMediaQuery_extractsMovieSeriesAndAnimeAccurately() {
        val movie = OnlineSubtitleSearchClient.parseMediaQueryFromFileName(
            "Inception.2010.1080p.BluRay.x264-YIFY.mkv"
        )
        assertEquals("Inception", movie.title)
        assertEquals(2010, movie.year)
        assertNull(movie.season)
        assertNull(movie.episode)
        assertFalse(movie.isSeries)

        val series = OnlineSubtitleSearchClient.parseMediaQueryFromFileName(
            "Breaking.Bad.S02E04.720p.WEB-DL.DD5.1.mkv"
        )
        assertEquals("Breaking Bad", series.title)
        assertEquals(2, series.season)
        assertEquals(4, series.episode)
        assertTrue(series.isSeries)

        val anime = OnlineSubtitleSearchClient.parseMediaQueryFromFileName(
            "[SubsPlease] Sousou no Frieren - 05 (1080p) [ABC12345].mkv"
        )
        assertEquals("Sousou no Frieren", anime.title)
        assertEquals(1, anime.season)
        assertEquals(5, anime.episode)
        assertTrue(anime.isSeries)
    }

    @Test
    fun parseProvidersAndRank_prioritizesLanguageAndReleaseMatch() {
        val wyzieJson = """
            [
              {
                "id": "w1",
                "url": "https://sub.wyzie.ru/dl/1",
                "language": "id",
                "display": "Indonesian",
                "format": "srt",
                "source": "subdl",
                "isHearingImpaired": false,
                "filename": "Inception.2010.1080p.BluRay.id.srt"
              },
              {
                "id": "w2",
                "url": "https://sub.wyzie.ru/dl/2",
                "language": "en",
                "display": "English",
                "format": "srt",
                "source": "opensubs",
                "isHearingImpaired": true,
                "filename": "Inception.2010.DVDRip.HI.srt"
              }
            ]
        """.trimIndent()
        val osV3Json = """
            {
              "subtitles": [
                {
                  "id": "os1",
                  "url": "https://opensubtitles-v3.strem.io/sub/1.srt",
                  "lang": "ind",
                  "format": "srt",
                  "filename": "Inception.2010.WEB-DL.srt"
                }
              ]
            }
        """.trimIndent()

        val wyzie = OnlineSubtitleSearchClient.parseWyzieJson(wyzieJson)
        val os3 = OnlineSubtitleSearchClient.parseOpenSubtitlesV3Json(osV3Json, languageFilter = "id")
        val ranked = OnlineSubtitleSearchClient.rankAndDeduplicate(
            candidates = wyzie + os3,
            languageFilter = "id",
            referenceFileName = "Inception.2010.1080p.BluRay.x264.mkv",
        )

        assertEquals(2, ranked.size)
        // BluRay + 1080p overlap beats WEB-DL
        assertEquals("w1", ranked[0].id)
        assertEquals("os1", ranked[1].id)
    }

    @Test
    fun unpackIfCompressed_handlesGzipAndZipAutomatically() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\nHalo!"
        val gzOut = ByteArrayOutputStream()
        GZIPOutputStream(gzOut).use { it.write(srt.toByteArray(Charsets.UTF_8)) }
        val unpackedGz = OnlineSubtitleSearchClient.unpackIfCompressed(gzOut.toByteArray())
        assertEquals(srt, String(unpackedGz, Charsets.UTF_8))

        val zipOut = ByteArrayOutputStream()
        ZipOutputStream(zipOut).use { zos ->
            zos.putNextEntry(ZipEntry("readme.txt"))
            zos.write("ignored".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("movie.id.srt"))
            zos.write(srt.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val unpackedZip = OnlineSubtitleSearchClient.unpackIfCompressed(zipOut.toByteArray())
        assertEquals(srt, String(unpackedZip, Charsets.UTF_8))
    }

    @Test
    fun archiveSubtitleMatcher_prefersSameDirAndIndonesianSidecar() {
        val video = "Season 1/Frieren Ep 01 [1080p].mkv"
        val subs = listOf(
            "Season 1/Frieren Ep 02.id.srt",
            "Season 1/Frieren Ep 01 [1080p].en.srt",
            "Season 1/Frieren Ep 01 [1080p].id.ass",
            "Other/Unrelated.srt",
        )
        val matched = ArchiveSubtitleMatcher.matchBestSidecarSubtitle(video, subs)
        assertEquals("Season 1/Frieren Ep 01 [1080p].id.ass", matched)
    }

    @Test
    fun archiveSubtitleMatcher_matchesSubfolderAndEpisodeFallback_andRejectsUnrelated() {
        val subFolderMatch = ArchiveSubtitleMatcher.matchBestSidecarSubtitle(
            videoEntryPath = "Movie/Dune.2021.1080p.mkv",
            subtitlePaths = listOf("Movie/Subs/Dune.2021.1080p.Indonesian.srt"),
        )
        assertEquals("Movie/Subs/Dune.2021.1080p.Indonesian.srt", subFolderMatch)

        val epMatch = ArchiveSubtitleMatcher.matchBestSidecarSubtitle(
            videoEntryPath = "Show/Show.S01E03.1080p.mkv",
            subtitlePaths = listOf("Show/Subs/S01E03.ind.srt", "Show/Subs/S01E04.ind.srt"),
        )
        assertEquals("Show/Subs/S01E03.ind.srt", epMatch)

        val noMatch = ArchiveSubtitleMatcher.matchBestSidecarSubtitle(
            videoEntryPath = "Show/Ep01.mkv",
            subtitlePaths = listOf("Show/Ep09.srt"),
        )
        assertNull(noMatch)
    }

    @Test
    fun archiveSubtitleMatcher_inflatesRawDeflateCorrectly() {
        val text = "1\n00:00:01,000 --> 00:00:03,000\nDeflate subtitle test!"
        val raw = text.toByteArray(Charsets.UTF_8)
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(raw)
        deflater.finish()
        val buf = ByteArray(512)
        val len = deflater.deflate(buf)
        deflater.end()

        val inflated = ArchiveSubtitleMatcher.inflateRawDeflate(buf.copyOf(len))
        assertEquals(text, String(inflated!!, Charsets.UTF_8))
    }
}
