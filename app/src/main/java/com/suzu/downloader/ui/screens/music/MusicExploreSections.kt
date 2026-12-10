package com.suzu.downloader.ui.screens.music

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.AudioStreamStats
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.MusicAlbumDetail
import com.suzu.downloader.data.model.MusicAlbumResult
import com.suzu.downloader.data.model.MusicArtistLink
import com.suzu.downloader.data.model.MusicArtistProfile
import com.suzu.downloader.data.model.MusicArtistResult
import com.suzu.downloader.data.model.MusicSearchResult
import com.suzu.downloader.data.model.RadioMood
import com.suzu.downloader.data.model.SavedMusicPlaylist
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.data.model.stripLeadingArtistFromTitle
import com.suzu.downloader.data.preferences.MusicPlayerStyle
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.MusicRadioRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.music.MusicSearchClient
import com.suzu.downloader.music.MusicSearchMode
import com.suzu.downloader.music.SmartRadioEngine
import com.suzu.downloader.scraper.PlatformDetector
import com.suzu.downloader.scraper.TikTokScraper
import com.suzu.downloader.scraper.YouTubeScraper
import com.suzu.downloader.service.AudioPlaybackState
import com.suzu.downloader.service.AudioEffectsController
import com.suzu.downloader.service.AudioRepeatMode
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.ui.components.AudioEqualizerBottomSheet
import com.suzu.downloader.ui.components.AudioMixerBottomSheet
import com.suzu.downloader.ui.components.DynamicIslandPlayerContainer
import com.suzu.downloader.ui.components.SleekMusicSeekBar
import com.suzu.downloader.ui.components.SleepTimerBottomSheet
import com.suzu.downloader.ui.components.TrackLyricsPanel
import com.suzu.downloader.ui.components.formatSleepTimerCountdown
import com.suzu.downloader.ui.components.rememberSynchronizedDiscAngle
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

@Composable
internal fun ArtistSearchResultRow(
    artist: MusicArtistResult,
    showArtistTypePrefix: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (!artist.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = artist.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val effectiveSub = if (showArtistTypePrefix) {
                    listOfNotNull(
                        stringResource(R.string.music_search_mode_artists),
                        artist.subtitle.takeIf { it.isNotBlank() },
                    ).joinToString(" • ")
                } else {
                    artist.subtitle
                }
                if (effectiveSub.isNotBlank()) {
                    Text(
                        text = effectiveSub,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun ArtistProfileSection(
    profile: MusicArtistProfile,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onStartArtistRadio: () -> Unit,
    onPlayAllTopSongs: () -> Unit,
    onEnqueueAllTopSongs: () -> Unit,
    onDownloadAllTopSongs: () -> Unit,
    onPlayTrack: (MusicSearchResult) -> Unit,
    onPlayNextTrack: (MusicSearchResult) -> Unit,
    onEnqueueTrack: (MusicSearchResult) -> Unit,
    onStartTrackRadio: (MusicSearchResult) -> Unit,
    isTrackLiked: (MusicSearchResult) -> Boolean,
    onToggleLikeTrack: (MusicSearchResult) -> Unit,
    onSaveTrackToPlaylist: (MusicSearchResult) -> Unit,
    onViewArtistLink: (MusicArtistLink) -> Unit,
    onGoToAlbum: (MusicSearchResult) -> Unit,
    onShareTrack: (MusicSearchResult) -> Unit,
    onDownloadTrack: (MusicSearchResult) -> Unit,
    onOpenAlbum: (MusicAlbumResult) -> Unit,
    onOpenRelatedArtist: (MusicArtistResult) -> Unit,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "artist_header_${profile.browseId}") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!profile.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = profile.thumbnailUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.matchParentSize(),
                                )
                            } else {
                                Icon(Icons.Default.Person, contentDescription = null)
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (profile.subtitle.isNotBlank()) {
                                Text(
                                    text = profile.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = onStartArtistRadio,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Default.Radio, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.music_artist_radio),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        }
                    }

                    if (profile.topSongs.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onPlayAllTopSongs,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            ) {
                                Text(stringResource(R.string.music_playlist_play_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            FilledTonalButton(
                                onClick = onEnqueueAllTopSongs,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            ) {
                                Text(stringResource(R.string.music_playlist_add_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = onDownloadAllTopSongs,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Default.Download, contentDescription = stringResource(R.string.music_bulk_download), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        if (profile.topSongs.isNotEmpty()) {
            item(key = "artist_top_songs_title") {
                Text(
                    text = stringResource(R.string.music_artist_top_songs),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(profile.topSongs, key = { "ts_${it.videoId}" }) { track ->
                SearchResultRow(
                    result = track,
                    isLiked = isTrackLiked(track),
                    onPlayNow = { onPlayTrack(track) },
                    onPlayNext = { onPlayNextTrack(track) },
                    onAddQueue = { onEnqueueTrack(track) },
                    onStartRadio = { onStartTrackRadio(track) },
                    onToggleLike = { onToggleLikeTrack(track) },
                    onSaveToPlaylist = { onSaveTrackToPlaylist(track) },
                    onViewArtistLink = onViewArtistLink,
                    onGoToAlbum = if (track.albumBrowseId != null || track.album.isNotBlank()) {
                        { onGoToAlbum(track) }
                    } else null,
                    onShare = { onShareTrack(track) },
                    onDownload = { onDownloadTrack(track) },
                )
            }
        }

        if (profile.albums.isNotEmpty()) {
            item(key = "artist_albums_section") {
                Column(modifier = Modifier.padding(top = 6.dp)) {
                    Text(
                        text = stringResource(R.string.music_artist_albums),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(profile.albums, key = { it.browseId }) { album ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .width(126.dp)
                                    .clickable { onOpenAlbum(album) },
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (!album.thumbnailUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = album.thumbnailUrl,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.matchParentSize(),
                                            )
                                        } else {
                                            Icon(Icons.Default.Album, contentDescription = null)
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = album.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (album.year.isNotBlank()) {
                                        Text(
                                            text = album.year,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (profile.relatedArtists.isNotEmpty()) {
            item(key = "artist_related_section") {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        text = stringResource(R.string.music_artist_related),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(profile.relatedArtists, key = { it.browseId }) { rel ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(86.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onOpenRelatedArtist(rel) }
                                    .padding(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(66.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (!rel.thumbnailUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = rel.thumbnailUrl,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.matchParentSize(),
                                        )
                                    } else {
                                        Icon(Icons.Default.Person, contentDescription = null)
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = rel.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AlbumDetailSection(
    album: MusicAlbumDetail,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onEnqueueAll: () -> Unit,
    onDownloadAll: () -> Unit,
    onPlayTrack: (MusicSearchResult) -> Unit,
    onPlayNextTrack: (MusicSearchResult) -> Unit,
    onEnqueueTrack: (MusicSearchResult) -> Unit,
    onStartTrackRadio: (MusicSearchResult) -> Unit,
    isTrackLiked: (MusicSearchResult) -> Boolean,
    onToggleLikeTrack: (MusicSearchResult) -> Unit,
    onSaveTrackToPlaylist: (MusicSearchResult) -> Unit,
    onViewArtistLink: (MusicArtistLink) -> Unit,
    onShareTrack: (MusicSearchResult) -> Unit,
    onDownloadTrack: (MusicSearchResult) -> Unit,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "album_header_${album.browseId}") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!album.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = album.thumbnailUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.matchParentSize(),
                                )
                            } else {
                                Icon(Icons.Default.Album, contentDescription = null)
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = album.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val metaLine = listOfNotNull(
                                album.artist.takeIf { it.isNotBlank() },
                                album.year.takeIf { it.isNotBlank() },
                                stringResource(R.string.music_album_tracks_count, album.tracks.size),
                            ).joinToString(" • ")
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (album.tracks.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onPlayAll,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            ) {
                                Text(stringResource(R.string.music_playlist_play_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            FilledTonalButton(
                                onClick = onEnqueueAll,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            ) {
                                Text(stringResource(R.string.music_playlist_add_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = onDownloadAll,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Default.Download, contentDescription = stringResource(R.string.music_bulk_download), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        items(album.tracks, key = { "al_${it.videoId}" }) { track ->
            SearchResultRow(
                result = track,
                isLiked = isTrackLiked(track),
                onPlayNow = { onPlayTrack(track) },
                onPlayNext = { onPlayNextTrack(track) },
                onAddQueue = { onEnqueueTrack(track) },
                onStartRadio = { onStartTrackRadio(track) },
                onToggleLike = { onToggleLikeTrack(track) },
                onSaveToPlaylist = { onSaveTrackToPlaylist(track) },
                onViewArtistLink = onViewArtistLink,
                onShare = { onShareTrack(track) },
                onDownload = { onDownloadTrack(track) },
            )
        }
    }
}

internal class SectionDragReorderState(
    private val listState: LazyListState,
    private val sectionStartIndex: Int,
    private val haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val itemCountProvider: () -> Int,
    private val onMoveProvider: () -> (Int, Int) -> Boolean,
    private val onCommitProvider: () -> () -> Unit,
) {
    var draggedItemKey by mutableStateOf<String?>(null)
        private set
    var draggingOffsetY by mutableFloatStateOf(0f)
        private set
    var settlingItemKey by mutableStateOf<String?>(null)
        private set
    val settlingOffsetY = Animatable(0f)

    private var hasMovedDuringDrag = false
    private var expectedDataIndex = -1

    fun startDrag(key: String) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (settlingItemKey == key) {
            settlingItemKey = null
        }
        draggedItemKey = key
        draggingOffsetY = 0f
        hasMovedDuringDrag = false
        expectedDataIndex = -1
    }

    fun handleDragStep(key: String, dragAmountY: Float) {
        if (draggedItemKey != key) return
        draggingOffsetY += dragAmountY
        evaluateDragSwaps(key)
    }

    fun evaluateDragSwaps(key: String) {
        val count = itemCountProvider()
        if (count <= 1) return
        val visibleItems = listState.layoutInfo.visibleItemsInfo
        val currentInfo = visibleItems.firstOrNull { it.key == key } ?: return
        val currentLazyIdx = currentInfo.index
        val currentDataIdx = currentLazyIdx - sectionStartIndex
        if (currentDataIdx !in 0 until count) return

        if (expectedDataIndex >= 0) {
            if (currentDataIdx != expectedDataIndex) return
            expectedDataIndex = -1
        }

        val draggedCenterY = currentInfo.offset + draggingOffsetY + currentInfo.size / 2f
        val targetInfo = if (draggingOffsetY > 0f && currentDataIdx + 1 < count) {
            visibleItems.firstOrNull { info ->
                info.index == currentLazyIdx + 1 &&
                    draggedCenterY > info.offset + info.size / 2f
            }
        } else if (draggingOffsetY < 0f && currentDataIdx - 1 >= 0) {
            visibleItems.firstOrNull { info ->
                info.index == currentLazyIdx - 1 &&
                    draggedCenterY < info.offset + info.size / 2f
            }
        } else {
            null
        }
        if (targetInfo == null) return

        val targetLazyIdx = targetInfo.index
        val targetDataIdx = targetLazyIdx - sectionStartIndex
        if (targetDataIdx !in 0 until count) return

        val stepDelta = if (targetLazyIdx > currentLazyIdx) {
            (targetInfo.offset + targetInfo.size) - (currentInfo.offset + currentInfo.size)
        } else {
            targetInfo.offset - currentInfo.offset
        }
        val anchorIdx = listState.firstVisibleItemIndex
        val anchorOffset = listState.firstVisibleItemScrollOffset
        if (onMoveProvider().invoke(currentDataIdx, targetDataIdx)) {
            hasMovedDuringDrag = true
            expectedDataIndex = targetDataIdx
            if (currentLazyIdx == anchorIdx || targetLazyIdx == anchorIdx) {
                listState.requestScrollToItem(anchorIdx, anchorOffset)
            }
            draggingOffsetY -= stepDelta
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun finishDrag(key: String) {
        if (draggedItemKey != key) return
        val releaseOffset = draggingOffsetY
        val shouldCommit = hasMovedDuringDrag
        draggedItemKey = null
        draggingOffsetY = 0f
        hasMovedDuringDrag = false
        expectedDataIndex = -1
        if (shouldCommit) {
            onCommitProvider().invoke()
        }
        if (abs(releaseOffset) > 0.5f) {
            settlingItemKey = key
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                settlingOffsetY.snapTo(releaseOffset)
                settlingOffsetY.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                )
                if (settlingItemKey == key) {
                    settlingItemKey = null
                }
            }
        }
    }

    fun commitIfPending() {
        if (hasMovedDuringDrag) {
            hasMovedDuringDrag = false
            onCommitProvider().invoke()
        }
    }

    suspend fun runEdgeAutoScroll(key: String, edgeZonePx: Float, maxStepPx: Float) {
        while (draggedItemKey == key) {
            val layoutInfo = listState.layoutInfo
            val currentInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
            val count = itemCountProvider()
            if (currentInfo != null) {
                val currentDataIdx = currentInfo.index - sectionStartIndex
                val dragTop = currentInfo.offset + draggingOffsetY
                val dragBottom = dragTop + currentInfo.size
                val topTrigger = layoutInfo.viewportStartOffset + edgeZonePx
                val bottomTrigger = layoutInfo.viewportEndOffset - edgeZonePx
                val desiredScroll = when {
                    dragBottom > bottomTrigger && listState.canScrollForward && currentDataIdx < count - 1 -> {
                        val ratio = ((dragBottom - bottomTrigger) / edgeZonePx).coerceIn(0.18f, 1.5f)
                        maxStepPx * ratio
                    }
                    dragTop < topTrigger && listState.canScrollBackward && currentDataIdx > 0 -> {
                        val ratio = ((topTrigger - dragTop) / edgeZonePx).coerceIn(0.18f, 1.5f)
                        -maxStepPx * ratio
                    }
                    else -> 0f
                }
                if (abs(desiredScroll) > 0.5f) {
                    val scrolled = listState.scrollBy(desiredScroll)
                    if (abs(scrolled) > 0.1f) {
                        draggingOffsetY += scrolled
                        evaluateDragSwaps(key)
                    }
                }
            }
            delay(16L)
        }
    }

    fun dragHandleModifier(key: String, enabled: Boolean): Modifier {
        if (!enabled) return Modifier
        return Modifier.pointerInput(key) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                startDrag(key)
                try {
                    val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                        change.consume()
                        handleDragStep(key, overSlop)
                    }
                    if (drag != null) {
                        verticalDrag(drag.id) { change ->
                            val dragAmount = change.positionChange().y
                            change.consume()
                            handleDragStep(key, dragAmount)
                        }
                    }
                } finally {
                    finishDrag(key)
                }
            }
        }
    }

    fun longPressDragModifier(key: String, enabled: Boolean): Modifier {
        if (!enabled) return Modifier
        return Modifier.pointerInput(key) {
            detectDragGesturesAfterLongPress(
                onDragStart = { startDrag(key) },
                onDragEnd = { finishDrag(key) },
                onDragCancel = { finishDrag(key) },
                onDrag = { change, dragAmount ->
                    change.consume()
                    handleDragStep(key, dragAmount.y)
                },
            )
        }
    }
}

@Composable
internal fun rememberSectionDragReorderState(
    listState: LazyListState,
    sectionStartIndex: Int,
    itemCount: Int,
    onMove: (Int, Int) -> Boolean,
    onCommit: () -> Unit,
): SectionDragReorderState {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val latestItemCount by rememberUpdatedState(itemCount)
    val latestOnMove by rememberUpdatedState(onMove)
    val latestOnCommit by rememberUpdatedState(onCommit)

    val state = remember(listState, sectionStartIndex) {
        SectionDragReorderState(
            listState = listState,
            sectionStartIndex = sectionStartIndex,
            haptic = haptic,
            scope = scope,
            itemCountProvider = { latestItemCount },
            onMoveProvider = { latestOnMove },
            onCommitProvider = { latestOnCommit },
        )
    }

    LaunchedEffect(state.draggedItemKey) {
        val key = state.draggedItemKey ?: return@LaunchedEffect
        val edgeZonePx = with(density) { 58.dp.toPx() }
        val maxStepPx = with(density) { 14.dp.toPx() }
        state.runEdgeAutoScroll(key, edgeZonePx, maxStepPx)
    }

    DisposableEffect(state) {
        onDispose {
            state.commitIfPending()
        }
    }

    return state
}

@Composable
internal fun SavedCollectionDetailSection(
    title: String,
    isLikedCollection: Boolean,
    items: List<AudioQueueItem>,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onRename: (() -> Unit)?,
    onExportJson: (() -> Unit)? = null,
    onExportM3u8: (() -> Unit)? = null,
    onShareText: (() -> Unit)? = null,
    onCopyText: (() -> Unit)? = null,
    onPlayAll: () -> Unit,
    onEnqueueAll: () -> Unit,
    onStartRadio: () -> Unit,
    onDownloadAll: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    onPlayNextTrack: (AudioQueueItem) -> Unit,
    onEnqueueTrack: (AudioQueueItem) -> Unit,
    onSaveTrackToPlaylist: (AudioQueueItem) -> Unit,
    onRemoveTrack: (AudioQueueItem) -> Unit,
    onViewArtistLink: (MusicArtistLink) -> Unit,
    onGoToAlbum: (AudioQueueItem) -> Unit,
    onDownloadTrack: (AudioQueueItem) -> Unit,
    onShareTrack: (AudioQueueItem) -> Unit,
    onMoveTrack: ((Int, Int) -> Boolean)? = null,
    onCommitReorder: (() -> Unit)? = null,
) {
    val listState = rememberLazyListState()
    val canReorder = items.size > 1 && onMoveTrack != null
    val trackDragState = rememberSectionDragReorderState(
        listState = listState,
        sectionStartIndex = 1,
        itemCount = items.size,
        onMove = { fromIndex, toIndex -> onMoveTrack?.invoke(fromIndex, toIndex) == true },
        onCommit = { onCommitReorder?.invoke() },
    )

    LazyColumn(
        state = listState,
        userScrollEnabled = trackDragState.draggedItemKey == null,
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "saved_detail_header") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        if (isLikedCollection) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Default.Favorite, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val offlineCount = items.count { it.isLocalAvailable }
                            val subtitleText = when {
                                items.isEmpty() || offlineCount == 0 ->
                                    stringResource(R.string.music_tracks_count, items.size)
                                offlineCount == items.size ->
                                    "${stringResource(R.string.music_tracks_count, items.size)} • ${stringResource(R.string.music_playlist_all_offline)}"
                                else ->
                                    "${stringResource(R.string.music_tracks_count, items.size)} • ${stringResource(R.string.music_playlist_offline_count, offlineCount, items.size)}"
                            }
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (offlineCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val hasExportOptions = onExportJson != null || onExportM3u8 != null || onShareText != null || onCopyText != null
                        if (hasExportOptions && items.isNotEmpty()) {
                            var showExportMenu by remember { mutableStateOf(false) }
                            Box {
                                IconButton(onClick = { showExportMenu = true }, modifier = Modifier.size(34.dp)) {
                                    Icon(
                                        imageVector = Icons.Default.UploadFile,
                                        contentDescription = stringResource(R.string.music_backup_export_playlist),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = showExportMenu,
                                    onDismissRequest = { showExportMenu = false },
                                ) {
                                    if (onExportJson != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.music_backup_export_json_option)) },
                                            leadingIcon = {
                                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                            },
                                            onClick = {
                                                showExportMenu = false
                                                onExportJson()
                                            },
                                        )
                                    }
                                    if (onExportM3u8 != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.music_backup_export_m3u8_option)) },
                                            leadingIcon = {
                                                Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                                            },
                                            onClick = {
                                                showExportMenu = false
                                                onExportM3u8()
                                            },
                                        )
                                    }
                                    if (onShareText != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.music_backup_share_text_option)) },
                                            leadingIcon = {
                                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                            },
                                            onClick = {
                                                showExportMenu = false
                                                onShareText()
                                            },
                                        )
                                    }
                                    if (onCopyText != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.music_backup_copy_text_option)) },
                                            leadingIcon = {
                                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                            },
                                            onClick = {
                                                showExportMenu = false
                                                onCopyText()
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        if (onRename != null) {
                            IconButton(onClick = onRename, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.music_rename_playlist), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    if (items.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onPlayAll,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            ) {
                                Text(stringResource(R.string.music_playlist_play_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            FilledTonalButton(
                                onClick = onEnqueueAll,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            ) {
                                Text(stringResource(R.string.music_playlist_add_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = onStartRadio,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Default.Radio, contentDescription = stringResource(R.string.music_start_radio), modifier = Modifier.size(18.dp))
                            }
                            OutlinedButton(
                                onClick = onDownloadAll,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Default.Download, contentDescription = stringResource(R.string.music_bulk_download), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        if (items.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(if (isLikedCollection) R.string.music_empty_liked else R.string.music_empty_saved),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            itemsIndexed(items, key = { _, t -> t.id }) { idx, track ->
                var showRowMenu by remember(track.id) { mutableStateOf(false) }
                val isDragging = trackDragState.draggedItemKey == track.id
                val isSettling = trackDragState.settlingItemKey == track.id
                val isDimmedByOtherDrag = trackDragState.draggedItemKey != null && !isDragging
                val dragScale by animateFloatAsState(
                    targetValue = if (isDragging) 1.03f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                    label = "saved_track_drag_scale",
                )
                val dragElevation by animateDpAsState(
                    targetValue = if (isDragging) 12.dp else 0.dp,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "saved_track_drag_elevation",
                )
                val rowFocusAlpha by animateFloatAsState(
                    targetValue = if (isDimmedByOtherDrag) 0.56f else 1f,
                    animationSpec = tween(durationMillis = 160),
                    label = "saved_track_drag_focus_alpha",
                )
                val activeTranslationY = when {
                    isDragging -> trackDragState.draggingOffsetY
                    isSettling -> trackDragState.settlingOffsetY.value
                    else -> 0f
                }
                val itemContainerModifier = if (isDragging || isSettling) {
                    Modifier
                        .zIndex(1f)
                        .graphicsLayer {
                            translationY = activeTranslationY
                            scaleX = dragScale
                            scaleY = dragScale
                        }
                } else {
                    Modifier.animateItem(
                        placementSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    )
                }

                Box(
                    modifier = itemContainerModifier
                        .graphicsLayer { alpha = rowFocusAlpha }
                        .then(trackDragState.longPressDragModifier(track.id, canReorder)),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        shadowElevation = dragElevation,
                        color = if (isDragging) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = if (isDragging) {
                            BorderStroke(1.8.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = trackDragState.draggedItemKey == null) { onPlayTrack(idx) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!track.thumbnailUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = track.thumbnailUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.matchParentSize(),
                                    )
                                } else {
                                    Icon(Icons.Default.Audiotrack, contentDescription = null)
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isDragging) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val durStr = track.durationSec?.let { DownloadFormatUtils.formatDuration(it * 1000L) }.orEmpty()
                                val sub = listOfNotNull(
                                    track.artist.takeIf { it.isNotBlank() },
                                    track.album.takeIf { it.isNotBlank() },
                                    durStr.takeIf { it.isNotBlank() },
                                ).joinToString(" • ")
                                if (sub.isNotBlank()) {
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Box {
                                IconButton(onClick = { showRowMenu = true }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.MoreVert, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                DropdownMenu(expanded = showRowMenu, onDismissRequest = { showRowMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.music_play_next)) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null) },
                                        onClick = { showRowMenu = false; onPlayNextTrack(track) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.music_add_queue)) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                                        onClick = { showRowMenu = false; onEnqueueTrack(track) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.music_save_to_playlist)) },
                                        leadingIcon = { Icon(Icons.Default.BookmarkAdd, contentDescription = null) },
                                        onClick = { showRowMenu = false; onSaveTrackToPlaylist(track) },
                                    )
                                    val isTikTok = PlatformDetector.detectPlatform(track.sourceUrl) == SupportedPlatform.TIKTOK
                                    if (!isTikTok) {
                                        track.resolvedArtistLinks().take(3).forEach { link ->
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.music_view_artist, link.name)) },
                                                leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                                                onClick = { showRowMenu = false; onViewArtistLink(link) },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.music_go_to_album)) },
                                            leadingIcon = { Icon(Icons.Default.Album, contentDescription = null) },
                                            onClick = { showRowMenu = false; onGoToAlbum(track) },
                                        )
                                    }
                                    if (!track.isLocalAvailable && track.sourceUrl.startsWith("http", ignoreCase = true)) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.download)) },
                                            leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                                            onClick = { showRowMenu = false; onDownloadTrack(track) },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.music_share_track)) },
                                        leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                        onClick = { showRowMenu = false; onShareTrack(track) },
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(
                                                    if (isLikedCollection) R.string.music_unlike_track else R.string.music_remove_from_playlist
                                                )
                                            )
                                        },
                                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                                        onClick = { showRowMenu = false; onRemoveTrack(track) },
                                    )
                                }
                            }
                            if (canReorder) {
                                Box(
                                    modifier = trackDragState
                                        .dragHandleModifier(track.id, enabled = true)
                                        .size(30.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = stringResource(R.string.sniffer_drag_reorder),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

