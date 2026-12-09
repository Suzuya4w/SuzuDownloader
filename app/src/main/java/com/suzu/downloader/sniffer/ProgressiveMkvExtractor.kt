package com.suzu.downloader.sniffer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput

/**
 * Pembungkus [Extractor] (khususnya `MatroskaExtractor` dengan `FLAG_DISABLE_SEEK_FOR_CUES`)
 * untuk streaming RAR mode Instant-Start MKV.
 *
 * Membungkus instance `MatroskaExtractor` asli dari `DefaultExtractorsFactory` agar seluruh
 * konfigurasi subtitle parser (ASS/SSA/SRT/VTT) tetap identik, sambil mengganti
 * `SeekMap.Unseekable(durationUs)` dengan [ProgressiveClusterSeekMap] berbasis indeks Cluster
 * EBML inkremental dari [LocalZipStreamServer] (cache HP maupun PC Relay).
 *
 * Efeknya:
 * 1. `ProgressiveMediaPeriod.seekToUs()` di Media3 tidak lagi memaksa posisi kembali ke `00:00`
 *    saat pengguna skip maju/mundur sebelum buffering mencapai 100%.
 * 2. Pengguna bisa langsung skip bebas ke seluruh bagian video yang SUDAH ter-buffer RAR
 *    tanpa menunggu 100%.
 * 3. Jika PC Relay versi lama tidak mengirim indeks Cluster, fallback ke `SeekMap.Unseekable`
 *    sehingga pengaman UI menahan seek tanpa pernah melompat ke awal video.
 */
@OptIn(UnstableApi::class)
class ProgressiveMkvExtractor(
    private val delegate: Extractor,
    private val token: String?,
) : Extractor {

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun init(output: ExtractorOutput) {
        val wrappedOutput = object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = output.track(id, type)

            override fun endTracks() = output.endTracks()

            override fun seekMap(seekMap: SeekMap) {
                val durationUs = seekMap.durationUs
                val canProgressiveSeek = !seekMap.isSeekable &&
                    !token.isNullOrBlank() &&
                    durationUs != C.TIME_UNSET &&
                    durationUs > 0L &&
                    LocalZipStreamServer.supportsProgressiveClusterSeek(token)
                if (canProgressiveSeek) {
                    output.seekMap(ProgressiveClusterSeekMap(token!!, durationUs))
                } else {
                    output.seekMap(seekMap)
                }
            }
        }
        delegate.init(wrappedOutput)
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        return delegate.read(input, seekPosition)
    }

    override fun seek(position: Long, timeUs: Long) {
        delegate.seek(position, timeUs)
    }

    override fun release() {
        delegate.release()
    }

    private class ProgressiveClusterSeekMap(
        private val token: String,
        private val durationUs: Long,
    ) : SeekMap {
        override fun isSeekable(): Boolean = true

        override fun getDurationUs(): Long = durationUs

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val points = LocalZipStreamServer.findClusterSeekPoints(token, timeUs)
                ?: return SeekMap.SeekPoints(SeekPoint.START)
            val first = SeekPoint(points.first.timeUs, points.first.byteOffset)
            val second = SeekPoint(points.second.timeUs, points.second.byteOffset)
            return if (first == second) {
                SeekMap.SeekPoints(first)
            } else {
                SeekMap.SeekPoints(first, second)
            }
        }
    }
}
