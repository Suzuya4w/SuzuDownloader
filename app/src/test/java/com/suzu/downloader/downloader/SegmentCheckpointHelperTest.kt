package com.suzu.downloader.downloader

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SegmentCheckpointHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolveStagingDir_usesDeterministicTaskIdKey() {
        val cache = tempFolder.newFolder("cache")
        val destA = File(cache, "suzu_42_Video_Alpha.tmp")
        val destB = File(cache, "suzu_42_Video_Renamed.tmp")

        val dirA = SegmentCheckpointHelper.resolveStagingDir(destA, cache, "hls")
        val dirB = SegmentCheckpointHelper.resolveStagingDir(destB, cache, "hls")

        assertEquals(dirA.absolutePath, dirB.absolutePath)
        assertTrue(dirA.name.startsWith("hls_stage_suzu_42"))
    }

    @Test
    fun prepareTrackCheckpoint_preservesSegmentsOnMatch_andClearsOnSegmentCountChange() {
        val trackDir = tempFolder.newFolder("video")
        SegmentCheckpointHelper.prepareTrackCheckpoint(trackDir, "video_v2_3", 3)

        val seg0 = File(trackDir, "seg_00000.tmp")
        SegmentCheckpointHelper.writeBytesAtomically(seg0, byteArrayOf(1, 2, 3, 4))
        assertTrue(seg0.exists())
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), seg0.readBytes())

        // Re-prepare with matching checkpoint keeps existing segment
        SegmentCheckpointHelper.prepareTrackCheckpoint(trackDir, "video_v2_3", 3)
        assertTrue(seg0.exists())

        // Re-prepare with mismatched segment count invalidates old segments
        SegmentCheckpointHelper.prepareTrackCheckpoint(trackDir, "video_v2_5", 5)
        assertFalse(seg0.exists())
    }
}
