package com.suzu.downloader.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashDownloadEngineTest {

    private val engine = DashDownloadEngine()

    @Test
    fun parseIsoDuration_variousFormats_parsesToSeconds() {
        assertEquals(90.0, DashDownloadEngine.parseIsoDuration("PT1M30S"), 0.001)
        assertEquals(90.0, DashDownloadEngine.parseIsoDuration("PT0H1M30.00S"), 0.001)
        assertEquals(3600.0, DashDownloadEngine.parseIsoDuration("PT1H"), 0.001)
        assertEquals(5415.5, DashDownloadEngine.parseIsoDuration("PT1H30M15.5S"), 0.001)
        assertEquals(0.0, DashDownloadEngine.parseIsoDuration(""), 0.001)
    }

    @Test
    fun formatTemplateUrl_allVariablesAndEscapes_formatsCorrectly() {
        val template1 = "chunk-stream\$RepresentationID\$-\$Number%05d\$.m4s"
        val formatted1 = DashDownloadEngine.formatTemplateUrl(
            template = template1,
            representationId = "video_1080p",
            number = 42L,
        )
        assertEquals("chunk-streamvideo_1080p-00042.m4s", formatted1)

        val template2 = "segment-\$Time\$.m4s"
        val formatted2 = DashDownloadEngine.formatTemplateUrl(
            template = template2,
            representationId = "audio_en",
            time = 180000L,
        )
        assertEquals("segment-180000.m4s", formatted2)

        val template3 = "init-\$RepresentationID\$.mp4"
        val formatted3 = DashDownloadEngine.formatTemplateUrl(
            template = template3,
            representationId = "v1",
        )
        assertEquals("init-v1.mp4", formatted3)

        val template4 = "test-\$\$-\$Number\$.m4s"
        val formatted4 = DashDownloadEngine.formatTemplateUrl(
            template = template4,
            representationId = "v1",
            number = 7L,
        )
        assertEquals("test-$-7.m4s", formatted4)
    }

    @Test
    fun parseByteRange_startAndEnd_computesOffsetAndLength() {
        val (offset1, len1) = DashDownloadEngine.parseByteRange("0-500")
        assertEquals(0L, offset1)
        assertEquals(501L, len1)

        val (offset2, len2) = DashDownloadEngine.parseByteRange("501-1500")
        assertEquals(501L, offset2)
        assertEquals(1000L, len2)
    }

    @Test
    fun resolveUrl_relativeAndAbsolute_resolvesProperly() {
        val base = "https://cdn.example.com/dash/manifest.mpd"
        assertEquals("https://cdn.example.com/dash/init.mp4", DashDownloadEngine.resolveUrl(base, "init.mp4"))
        assertEquals("https://cdn.example.com/media/seg1.m4s", DashDownloadEngine.resolveUrl(base, "../media/seg1.m4s"))
        assertEquals("https://other.com/file.mp4", DashDownloadEngine.resolveUrl(base, "https://other.com/file.mp4"))
    }

    @Test
    fun parseMpd_segmentTemplateWithTimeline_extractsVideoAndAudioRepresentations() {
        val repIdVar = "${'$'}RepresentationID${'$'}"
        val timeVar = "${'$'}Time${'$'}"
        val mpdXml = """
        <MPD xmlns="urn:mpeg:dash:schema:mpd:2011"
             mediaPresentationDuration="PT0H1M0.00S"
             type="static">
          <Period id="0" duration="PT1M0.00S">
            <AdaptationSet id="0" contentType="video" mimeType="video/mp4">
              <SegmentTemplate timescale="1000"
                               initialization="init-$repIdVar.mp4"
                               media="chunk-$repIdVar-$timeVar.m4s">
                <SegmentTimeline>
                  <S t="0" d="2000" r="2" />
                  <S d="4000" />
                </SegmentTimeline>
              </SegmentTemplate>
              <Representation id="v1" bandwidth="1500000" width="1280" height="720" codecs="avc1.4d401f" />
              <Representation id="v2" bandwidth="3000000" width="1920" height="1080" codecs="avc1.640028" />
            </AdaptationSet>
            <AdaptationSet id="1" contentType="audio" mimeType="audio/mp4">
              <SegmentTemplate timescale="1000"
                               initialization="init-audio.mp4"
                               media="audio-$timeVar.m4s">
                <SegmentTimeline>
                  <S t="0" d="2000" r="4" />
                </SegmentTimeline>
              </SegmentTemplate>
              <Representation id="a1" bandwidth="128000" codecs="mp4a.40.2" />
            </AdaptationSet>
          </Period>
        </MPD>
        """.trimIndent()

        val manifest = engine.parseMpd(mpdXml, "https://cdn.example.com/dash/manifest.mpd")

        assertEquals(60.0, manifest.durationSec, 0.001)
        assertEquals(2, manifest.videoRepresentations.size)
        assertEquals(1, manifest.audioRepresentations.size)

        val bestVideo = engine.selectBestRepresentation(manifest.videoRepresentations)
        assertNotNull(bestVideo)
        assertEquals("v2", bestVideo!!.id)
        assertEquals(3000000L, bestVideo.bandwidth)
        assertEquals(1920, bestVideo.width)
        assertEquals(1080, bestVideo.height)
        assertEquals("https://cdn.example.com/dash/init-v2.mp4", bestVideo.initSegmentUrl)
        // SegmentTimeline: r=2 (3 segmen) + 1 segmen = 4 segmen
        assertEquals(4, bestVideo.segments.size)
        assertEquals("https://cdn.example.com/dash/chunk-v2-0.m4s", bestVideo.segments[0].url)
        assertEquals("https://cdn.example.com/dash/chunk-v2-2000.m4s", bestVideo.segments[1].url)
        assertEquals("https://cdn.example.com/dash/chunk-v2-4000.m4s", bestVideo.segments[2].url)
        assertEquals("https://cdn.example.com/dash/chunk-v2-6000.m4s", bestVideo.segments[3].url)

        val audio = manifest.audioRepresentations.first()
        assertEquals("a1", audio.id)
        assertFalse(audio.isVideo)
        assertEquals("https://cdn.example.com/dash/init-audio.mp4", audio.initSegmentUrl)
        assertEquals(5, audio.segments.size)
    }

    @Test
    fun parseMpd_segmentTemplateWithDuration_generatesCalculatedSegments() {
        val numberVar = "${'$'}Number%04d${'$'}"
        val mpdXml = """
        <MPD xmlns="urn:mpeg:dash:schema:mpd:2011"
             mediaPresentationDuration="PT10S"
             type="static">
          <Period id="0">
            <AdaptationSet contentType="video" mimeType="video/mp4">
              <SegmentTemplate timescale="1000"
                               duration="2000"
                               startNumber="10"
                               initialization="init.mp4"
                               media="seg_$numberVar.m4s" />
              <Representation id="1080p" bandwidth="2000000" />
            </AdaptationSet>
          </Period>
        </MPD>
        """.trimIndent()

        val manifest = engine.parseMpd(mpdXml, "https://cdn.example.com/vod/stream.mpd")
        val rep = manifest.videoRepresentations.first()

        assertEquals(1, manifest.videoRepresentations.size)
        // 10s / 2s = 5 segments
        assertEquals(5, rep.segments.size)
        assertEquals(10L, rep.segments[0].number)
        assertEquals("https://cdn.example.com/vod/seg_0010.m4s", rep.segments[0].url)
        assertEquals(14L, rep.segments[4].number)
        assertEquals("https://cdn.example.com/vod/seg_0014.m4s", rep.segments[4].url)
    }

    @Test
    fun parseMpd_segmentListWithRanges_parsesByteRanges() {
        val mpdXml = """
        <MPD xmlns="urn:mpeg:dash:schema:mpd:2011"
             mediaPresentationDuration="PT6S"
             type="static">
          <Period id="0">
            <AdaptationSet contentType="video" mimeType="video/mp4">
              <Representation id="rep_list" bandwidth="1000000">
                <SegmentList timescale="1000">
                  <Initialization sourceURL="media.mp4" range="0-500" />
                  <SegmentURL media="media.mp4" mediaRange="501-2000" />
                  <SegmentURL media="media.mp4" mediaRange="2001-4000" />
                </SegmentList>
              </Representation>
            </AdaptationSet>
          </Period>
        </MPD>
        """.trimIndent()

        val manifest = engine.parseMpd(mpdXml, "https://cdn.example.com/media/manifest.mpd")
        val rep = manifest.videoRepresentations.first()

        assertEquals("https://cdn.example.com/media/media.mp4", rep.initSegmentUrl)
        assertEquals(0L, rep.initByteRangeOffset)
        assertEquals(501L, rep.initByteRangeLength)

        assertEquals(2, rep.segments.size)
        assertEquals(501L, rep.segments[0].byteRangeOffset)
        assertEquals(1500L, rep.segments[0].byteRangeLength)
        assertEquals(2001L, rep.segments[1].byteRangeOffset)
        assertEquals(2000L, rep.segments[1].byteRangeLength)
    }
}
