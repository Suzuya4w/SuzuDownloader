package com.suzu.downloader.data.model

import java.util.UUID

fun stripLeadingArtistFromTitle(artist: String, title: String): String {
    val cleanTitle = title.trim()
    val cleanArtist = artist.trim()
    if (cleanArtist.isBlank() || cleanTitle.isBlank()) return cleanTitle
    val prefixRegex = Regex(
        "^${Regex.escape(cleanArtist)}\\s*[-–—:|/]\\s*(.+)$",
        RegexOption.IGNORE_CASE,
    )
    return prefixRegex.find(cleanTitle)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
        ?: cleanTitle
}

fun formatUniqueTrackDisplayTitle(artist: String, title: String): String {
    val cleanTitle = title.trim()
    val cleanArtist = artist.trim()
    if (cleanArtist.isBlank()) return cleanTitle
    if (cleanTitle.isBlank()) return cleanArtist
    val alreadyHasArtist = Regex(
        "^${Regex.escape(cleanArtist)}(?:\\s*[-–—:|/]|\\s*$)",
        RegexOption.IGNORE_CASE,
    ).containsMatchIn(cleanTitle)
    return if (alreadyHasArtist) cleanTitle else "$cleanArtist - $cleanTitle"
}

/**
 * Hasil pencarian lagu dari YouTube Music / koleksi lokal.
 */
data class MusicSearchResult(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSec: Int? = null,
    val thumbnailUrl: String? = null,
    val watchUrl: String = if (videoId.isNotBlank()) "https://www.youtube.com/watch?v=$videoId" else "",
    val localMediaUri: String? = null,
) {
    val displayTitle: String
        get() = formatUniqueTrackDisplayTitle(artist, title)
}

/**
 * Item lagu di dalam antrean pemutaran audio multi-track (`PlaybackService`).
 */
data class AudioQueueItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val artist: String,
    val sourceUrl: String,
    val localUri: String? = null,
    val durationSec: Int? = null,
    val thumbnailUrl: String? = null,
    val reasonLabel: String = "",
) {
    val displayTitle: String
        get() = formatUniqueTrackDisplayTitle(artist, title)

    val isLocalAvailable: Boolean
        get() = !localUri.isNullOrBlank()
}

/**
 * Playlist musik tersimpan yang diracik via Smart Radio atau Bulk Import.
 */
data class SavedMusicPlaylist(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val items: List<AudioQueueItem> = emptyList(),
)

/**
 * Seed acuan lagu untuk Smart Radio / Generator Playlist.
 */
data class MusicSeed(
    val artist: String,
    val title: String,
    val originalQuery: String = if (artist.isNotBlank()) "$artist - $title" else title,
)

/**
 * Kandidat lagu hasil agregasi ListenBrainz + Deezer sebelum dan sesudah kurasi.
 */
data class RadioCandidateTrack(
    val artist: String,
    val title: String,
    val score: Double,
    val source: String,
    val durationSec: Int? = null,
    val recordingMbid: String? = null,
    val watchUrl: String? = null,
    val thumbnailUrl: String? = null,
    val localMediaUri: String? = null,
)
