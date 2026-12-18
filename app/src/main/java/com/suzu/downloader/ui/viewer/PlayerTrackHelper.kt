package com.suzu.downloader.ui.viewer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import java.util.Locale

/**
 * Representasi satu trek audio atau subtitle tertanam (HLS/DASH/MKV/MP4) pada ExoPlayer.
 */
data class MediaTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val languageCode: String?,
    val isSelected: Boolean,
    val trackType: Int,
)

object PlayerTrackHelper {

    fun extractTrackOptions(
        tracks: Tracks,
        trackType: Int,
        unknownTrackLabel: String = "Track",
    ): List<MediaTrackOption> {
        val result = mutableListOf<MediaTrackOption>()
        for ((groupIndex, group) in tracks.groups.withIndex()) {
            if (group.type != trackType) continue
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                val displayLabel = buildTrackDisplayLabel(
                    format = format,
                    trackType = trackType,
                    fallbackIndex = result.size + 1,
                    unknownTrackLabel = unknownTrackLabel,
                )
                result.add(
                    MediaTrackOption(
                        groupIndex = groupIndex,
                        trackIndex = trackIndex,
                        label = displayLabel,
                        languageCode = format.language,
                        isSelected = group.isTrackSelected(trackIndex),
                        trackType = trackType,
                    )
                )
            }
        }
        return result
    }

    fun buildTrackDisplayLabel(
        format: Format,
        trackType: Int,
        fallbackIndex: Int,
        unknownTrackLabel: String = "Track",
    ): String {
        return buildTrackDisplayLabel(
            language = format.language,
            label = format.label,
            channelCount = format.channelCount,
            bitrate = format.bitrate,
            trackType = trackType,
            fallbackIndex = fallbackIndex,
            unknownTrackLabel = unknownTrackLabel,
        )
    }

    fun buildTrackDisplayLabel(
        language: String?,
        label: String?,
        channelCount: Int,
        bitrate: Int,
        trackType: Int,
        fallbackIndex: Int,
        unknownTrackLabel: String = "Track",
    ): String {
        val langCode = language?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals("und", ignoreCase = true)
        }
        val langName = langCode?.let { code ->
            val locale = Locale.forLanguageTag(code)
            locale.getDisplayLanguage(Locale.getDefault()).takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
                ?: code.uppercase(Locale.US)
        }
        val customLabel = label?.trim()?.takeIf { it.isNotEmpty() }

        val baseTitle = when {
            langName != null && customLabel != null && !customLabel.equals(langName, ignoreCase = true) ->
                "$langName ($customLabel)"
            langName != null -> langName
            customLabel != null -> customLabel
            else -> "$unknownTrackLabel $fallbackIndex"
        }

        if (trackType != C.TRACK_TYPE_AUDIO) {
            return baseTitle
        }

        val extras = mutableListOf<String>()
        when (channelCount) {
            1 -> extras.add("Mono")
            2 -> extras.add("Stereo")
            6 -> extras.add("5.1")
            8 -> extras.add("7.1")
            in 3..Int.MAX_VALUE -> extras.add("${channelCount}ch")
        }
        if (bitrate != Format.NO_VALUE && bitrate > 0) {
            extras.add("${bitrate / 1000} kbps")
        }
        return if (extras.isNotEmpty()) {
            "$baseTitle • ${extras.joinToString(" • ")}"
        } else {
            baseTitle
        }
    }

    fun applyTrackSelection(
        player: Player,
        tracks: Tracks,
        trackType: Int,
        option: MediaTrackOption?,
    ) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (option == null) {
            if (trackType == C.TRACK_TYPE_TEXT) {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            } else {
                builder.setTrackTypeDisabled(trackType, false)
                builder.clearOverridesOfType(trackType)
            }
        } else {
            val group = tracks.groups.getOrNull(option.groupIndex) ?: return
            if (option.trackIndex !in 0 until group.length) return
            builder.setTrackTypeDisabled(trackType, false)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        }
        player.trackSelectionParameters = builder.build()
    }

    fun resolveSubtitleMimeType(fileNameOrUri: String): String {
        val clean = fileNameOrUri.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        return when {
            clean.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            clean.endsWith(".ass") || clean.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            clean.endsWith(".ttml") || clean.endsWith(".dfxp") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    fun resolveDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme.equals("content", ignoreCase = true)) {
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx != -1 && cursor.moveToFirst()) {
                        val name = cursor.getString(idx)?.trim()
                        if (!name.isNullOrEmpty()) return name
                    }
                }
            } catch (_: Exception) {}
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    fun buildSubtitleConfiguration(
        uri: Uri,
        displayName: String? = null,
        fallbackLabel: String = "External Subtitle",
        explicitMimeType: String? = null,
    ): MediaItem.SubtitleConfiguration {
        val label = displayName?.takeIf { it.isNotBlank() } ?: fallbackLabel
        val mimeType = explicitMimeType?.takeIf { it.isNotBlank() }
            ?: resolveSubtitleMimeType(displayName ?: uri.toString())
        return MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mimeType)
            .setLabel(label)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .setId("external_sub_${uri.toString().hashCode()}")
            .build()
    }

    fun buildMediaItem(
        slide: MediaSlide,
        externalSubtitle: MediaItem.SubtitleConfiguration? = null,
    ): MediaItem {
        val uri = Uri.parse(slide.mediaUri)
        val builder = MediaItem.Builder()
            .setUri(uri)
            .setMediaId(slide.id.toString())

        val lower = slide.mediaUri.lowercase(Locale.US)
        val lowerName = slide.fileName.lowercase(Locale.US)
        val platformUpper = slide.platform?.uppercase(Locale.US).orEmpty()
        when {
            lower.contains(".m3u8") ||
                lower.contains("m3u8") ||
                lowerName.endsWith(".m3u8") ||
                platformUpper.contains("HLS") -> {
                builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }
            lower.contains(".mpd") ||
                lowerName.endsWith(".mpd") ||
                platformUpper.contains("DASH") -> {
                builder.setMimeType(MimeTypes.APPLICATION_MPD)
            }
        }
        if (externalSubtitle != null) {
            builder.setSubtitleConfigurations(listOf(externalSubtitle))
        }
        return builder.build()
    }
}
