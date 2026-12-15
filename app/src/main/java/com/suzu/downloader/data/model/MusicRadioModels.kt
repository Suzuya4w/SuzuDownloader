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
 * Mode / tuner kurasi Smart Radio yang diteruskan ke YouTube Music Automix
 * sekaligus memengaruhi bobot diversitas & toleransi varian di kurator lokal.
 */
enum class RadioMood(val tunerSettingValue: String) {
    NORMAL("AUTOMIX_SETTING_NORMAL"),
    FAMILIAR("AUTOMIX_SETTING_FAMILIAR"),
    DISCOVER("AUTOMIX_SETTING_DISCOVER"),
    POPULAR("AUTOMIX_SETTING_POPULAR"),
    DEEP_CUTS("AUTOMIX_SETTING_DEEP_CUTS"),
}

/**
 * Hasil generasi Smart Radio beserta token sesi YouTube Music agar refill Infinite Radio
 * tetap berada pada sesi yang koheren tanpa drift.
 */
data class RadioGenerationResult(
    val tracks: List<AudioQueueItem>,
    val continuationToken: String? = null,
    val playlistId: String? = null,
    val visitorData: String? = null,
    val relatedBrowseId: String? = null,
)

/**
 * Tautan satu artis (nama + opsional browseId YouTube Music) untuk mendukung lagu kolaborasi (>1 artis).
 */
data class MusicArtistLink(
    val name: String,
    val browseId: String? = null,
)

/**
 * Hasil pencarian Artis dari YouTube Music.
 */
data class MusicArtistResult(
    val browseId: String,
    val name: String,
    val subtitle: String = "",
    val thumbnailUrl: String? = null,
)

/**
 * Item Album / Single pada profil Artis YouTube Music.
 */
data class MusicAlbumResult(
    val browseId: String,
    val title: String,
    val artist: String = "",
    val year: String = "",
    val thumbnailUrl: String? = null,
)

/**
 * Profil lengkap Artis hasil `youtubei/v1/browse` YouTube Music (Top Songs, Albums, Related Artists).
 */
data class MusicArtistProfile(
    val browseId: String,
    val name: String,
    val subtitle: String = "",
    val description: String = "",
    val thumbnailUrl: String? = null,
    val radioVideoId: String? = null,
    val radioPlaylistId: String? = null,
    val topSongsBrowseId: String? = null,
    val topSongs: List<MusicSearchResult> = emptyList(),
    val albums: List<MusicAlbumResult> = emptyList(),
    val relatedArtists: List<MusicArtistResult> = emptyList(),
)

/**
 * Detail satu Album/Single beserta daftar seluruh lagunya.
 */
data class MusicAlbumDetail(
    val browseId: String,
    val title: String,
    val artist: String = "",
    val year: String = "",
    val thumbnailUrl: String? = null,
    val tracks: List<MusicSearchResult> = emptyList(),
)

/**
 * Hasil pencarian lagu dari YouTube Music / YouTube Umum / TikTok / koleksi lokal.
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
    val sourcePlatform: String = "YouTube",
    val fullTrackSearchQuery: String? = null,
    val artistBrowseId: String? = null,
    val artistLinks: List<MusicArtistLink> = emptyList(),
    val albumBrowseId: String? = null,
) {
    val displayTitle: String
        get() = formatUniqueTrackDisplayTitle(artist, title)

    val isTikTok: Boolean
        get() = sourcePlatform.equals("TikTok", ignoreCase = true)

    fun resolvedArtistLinks(): List<MusicArtistLink> {
        val explicit = artistLinks
            .filter { it.name.isNotBlank() && !com.suzu.downloader.music.SmartRadioEngine.isLikelyRecordLabel(it.name) }
            .distinctBy { it.browseId ?: it.name.lowercase() }
        if (explicit.isNotEmpty()) return explicit
        if (artist.isBlank()) return emptyList()

        val parts = artist
            .split(Regex("\\s*(?:,|&|\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b|\\bwith\\b|\\bx\\b)\\s*", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val nonLabels = parts.filterNot { com.suzu.downloader.music.SmartRadioEngine.isLikelyRecordLabel(it) }
        val finalParts = nonLabels.ifEmpty { parts }.distinctBy { it.lowercase() }
        return finalParts.mapIndexed { idx, name ->
            MusicArtistLink(
                name = name,
                browseId = if (idx == 0) artistBrowseId else null,
            )
        }
    }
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
    val album: String = "",
    val albumBrowseId: String? = null,
    val artistLinks: List<MusicArtistLink> = emptyList(),
) {
    val displayTitle: String
        get() = formatUniqueTrackDisplayTitle(artist, title)

    val isLocalAvailable: Boolean
        get() = !localUri.isNullOrBlank()

    fun resolvedArtistLinks(): List<MusicArtistLink> {
        val explicit = artistLinks
            .filter { it.name.isNotBlank() && !com.suzu.downloader.music.SmartRadioEngine.isLikelyRecordLabel(it.name) }
            .distinctBy { it.browseId ?: it.name.lowercase() }
        if (explicit.isNotEmpty()) return explicit
        if (artist.isBlank()) return emptyList()
        val parts = artist
            .split(Regex("\\s*(?:,|&|\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b|\\bwith\\b|\\bx\\b)\\s*", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val nonLabels = parts.filterNot { com.suzu.downloader.music.SmartRadioEngine.isLikelyRecordLabel(it) }
        return nonLabels.ifEmpty { parts }.distinctBy { it.lowercase() }.map { MusicArtistLink(name = it) }
    }
}

/**
 * Informasi teknis audio real-time untuk dialog "Stats for Nerds".
 */
data class AudioStreamStats(
    val title: String,
    val artist: String,
    val isOffline: Boolean,
    val codecLabel: String,
    val mimeType: String,
    val bitrateKbps: Int?,
    val sampleRateHz: Int?,
    val channelCount: Int?,
    val bufferedMs: Long,
    val outputLatencyMs: Long,
    val streamHost: String,
    val audioSessionId: Int,
)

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
 * Folder musik lokal (SAF Tree URI persisten) yang ditautkan pengguna di tab Tersimpan Music Hub.
 */
data class LinkedLocalMusicFolder(
    val id: String = UUID.randomUUID().toString(),
    val treeUri: String,
    val displayName: String,
    val trackCount: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
    val lastSyncedAt: Long = System.currentTimeMillis(),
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
