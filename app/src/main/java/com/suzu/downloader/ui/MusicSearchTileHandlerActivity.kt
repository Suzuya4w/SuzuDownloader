package com.suzu.downloader.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.suzu.downloader.R
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.util.MusicSearchHelper

/**
 * Activity transparan ringan yang dipicu oleh Quick Settings Tile ("Kenali Lagu").
 *
 * Memungkinkan fitur pengenalan lagu (Google Sound Search dengan fallback Shazam)
 * dipanggil dari aplikasi mana pun melalui panel Quick Settings tanpa membawa
 * SuzuDownloader ke foreground, sambil tetap melindungi pemutar background
 * [PlaybackService] jika pengguna sedang memutar musik di SuzuDownloader.
 */
class MusicSearchTileHandlerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val bgMusicWasPlaying = PlaybackService.activePlayer?.isPlaying == true
        if (bgMusicWasPlaying && MusicSearchHelper.hasActiveHeadsetOrBluetoothOutput(this)) {
            MusicSearchHelper.showLocalizedToast(
                context = applicationContext,
                resId = R.string.music_search_headset_warning,
                duration = Toast.LENGTH_LONG,
            )
        }

        MusicSearchHelper.launchMusicSearch(
            context = applicationContext,
            bypassHeadsetCheck = true,
            onBeforeLaunch = {
                if (bgMusicWasPlaying) {
                    PlaybackService.setSearchingMusicMode(true)
                }
            },
            onSearchFinished = {
                if (bgMusicWasPlaying) {
                    PlaybackService.setSearchingMusicMode(false)
                    PlaybackService.activePlayer?.pause()
                }
            },
            onLaunchFailed = {
                if (bgMusicWasPlaying) {
                    PlaybackService.setSearchingMusicMode(false)
                }
            },
        )

        finish()
    }
}
