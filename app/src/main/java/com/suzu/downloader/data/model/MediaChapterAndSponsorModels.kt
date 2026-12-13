package com.suzu.downloader.data.model

import androidx.annotation.StringRes
import com.suzu.downloader.R

/**
 * Representasi satu penanda bab (chapter) pada kontainer MKV/WebM atau MP4/M4V.
 */
data class MediaChapter(
    val index: Int,
    val title: String,
    val startMs: Long,
    val endMs: Long? = null,
)

/**
 * Kategori segmen dari API terbuka SponsorBlock (sponsor.ajay.app).
 */
enum class SponsorCategory(
    val apiKey: String,
    @get:StringRes val labelRes: Int,
    val colorArgb: Long,
) {
    SPONSOR("sponsor", R.string.sponsor_cat_sponsor, 0xFF00D400L),
    SELF_PROMO("selfpromo", R.string.sponsor_cat_selfpromo, 0xFFFFD600L),
    INTERACTION("interaction", R.string.sponsor_cat_interaction, 0xFFCC00FFL),
    INTRO("intro", R.string.sponsor_cat_intro, 0xFF00E5FFL),
    OUTRO("outro", R.string.sponsor_cat_outro, 0xFF3D5AFEL),
    PREVIEW("preview", R.string.sponsor_cat_preview, 0xFF008FD6L),
    MUSIC_OFFTOPIC("music_offtopic", R.string.sponsor_cat_music_offtopic, 0xFFFF9100L),
    FILLER("filler", R.string.sponsor_cat_filler, 0xFF8E24AAL);

    companion object {
        val DEFAULT_ENABLED: Set<SponsorCategory> = setOf(
            SPONSOR,
            SELF_PROMO,
            INTERACTION,
            INTRO,
            OUTRO,
            PREVIEW,
            MUSIC_OFFTOPIC,
        )

        fun fromApiKey(raw: String?): SponsorCategory? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.apiKey.equals(raw.trim(), ignoreCase = true) }
        }
    }
}

/**
 * Satu segmen yang dapat dilewati pada video/audio YouTube.
 */
data class SponsorSegment(
    val uuid: String,
    val category: SponsorCategory,
    val startMs: Long,
    val endMs: Long,
    val actionType: String = "skip",
) {
    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)
}