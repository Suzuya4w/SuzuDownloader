package com.suzu.downloader.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.suzu.downloader.R
import com.suzu.downloader.ui.MusicSearchTileHandlerActivity
import com.suzu.downloader.ui.util.LocaleHelper

/**
 * Android Quick Settings Tile ("Kenali Lagu").
 * Memicu Google Sound Search (atau fallback Shazam) dari aplikasi mana pun
 * lewat panel notifikasi cepat.
 */
class MusicSearchTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val locContext = LocaleHelper.getLocalizedContext(this)
        tile.state = Tile.STATE_INACTIVE
        tile.label = locContext.getString(R.string.tile_music_search_label)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = locContext.getString(R.string.tile_music_search_subtitle)
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        unlockAndRun {
            val intent = Intent(this, MusicSearchTileHandlerActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    1002,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }
}
