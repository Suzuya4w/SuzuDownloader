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
import androidx.compose.material.icons.filled.Edit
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
import com.suzu.downloader.util.DevicePerformanceUtils
import com.suzu.downloader.util.MusicVisualPerformanceProfile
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
internal fun SearchResultRow(
    result: MusicSearchResult,
    isLiked: Boolean = false,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onAddQueue: () -> Unit,
    onStartRadio: () -> Unit,
    onToggleLike: (() -> Unit)? = null,
    onSaveToPlaylist: (() -> Unit)? = null,
    onViewArtistLink: ((MusicArtistLink) -> Unit)? = null,
    onGoToAlbum: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onFindFullOnYtm: (() -> Unit)? = null,
    onDownload: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlayNow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (!result.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = result.thumbnailUrl,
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
                    text = result.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val durStr = result.durationSec?.let { DownloadFormatUtils.formatDuration(it * 1000L) }.orEmpty()
                val sub = listOfNotNull(
                    result.artist.takeIf { it.isNotBlank() },
                    result.album.takeIf { it.isNotBlank() },
                    durStr.takeIf { it.isNotBlank() },
                ).joinToString(" • ")
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!result.localMediaUri.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.music_local_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                } else if (result.isTikTok) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.music_tiktok_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            fontWeight = FontWeight.Bold,
                        )
                        if (onFindFullOnYtm != null) {
                            Text(
                                text = stringResource(R.string.music_tiktok_find_full_ytm),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(onClick = onFindFullOnYtm)
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onStartRadio) {
                Icon(
                    imageVector = Icons.Default.Radio,
                    contentDescription = stringResource(R.string.music_start_radio),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = null)
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.music_play_now)) },
                        leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                        onClick = { showMenu = false; onPlayNow() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.music_play_next)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null) },
                        onClick = { showMenu = false; onPlayNext() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.music_add_queue)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                        onClick = { showMenu = false; onAddQueue() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.music_start_radio)) },
                        leadingIcon = { Icon(Icons.Default.Radio, contentDescription = null) },
                        onClick = { showMenu = false; onStartRadio() },
                    )
                    if (onToggleLike != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(if (isLiked) R.string.music_unlike_track else R.string.music_like_track)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = null,
                                    tint = if (isLiked) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current,
                                )
                            },
                            onClick = { showMenu = false; onToggleLike() },
                        )
                    }
                    if (onSaveToPlaylist != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.music_save_to_playlist)) },
                            leadingIcon = { Icon(Icons.Default.BookmarkAdd, contentDescription = null) },
                            onClick = { showMenu = false; onSaveToPlaylist() },
                        )
                    }
                    if (onGoToAlbum != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.music_go_to_album)) },
                            leadingIcon = { Icon(Icons.Default.Album, contentDescription = null) },
                            onClick = { showMenu = false; onGoToAlbum() },
                        )
                    }
                    if (onViewArtistLink != null && !result.isTikTok) {
                        result.resolvedArtistLinks().take(4).forEach { artistLink ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.music_view_artist, artistLink.name)) },
                                leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                                onClick = { showMenu = false; onViewArtistLink(artistLink) },
                            )
                        }
                    }
                    if (onFindFullOnYtm != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.music_tiktok_find_full_ytm)) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            onClick = { showMenu = false; onFindFullOnYtm() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.download)) },
                        leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                        onClick = { showMenu = false; onDownload() },
                    )
                    if (onShare != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.music_share_track)) },
                            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                            onClick = { showMenu = false; onShare() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun UpNextQueueRow(
    index: Int,
    item: AudioQueueItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isLiked: Boolean = false,
    isBeingDragged: Boolean,
    isRepeatMarked: Boolean,
    animatedBorderEnabled: Boolean,
    isActiveSurface: Boolean = true,
    performanceProfile: MusicVisualPerformanceProfile? = null,
    shadowElevation: Dp,
    showDragHandle: Boolean,
    dragHandleModifier: Modifier,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
    onSaveToPlaylist: () -> Unit,
    onStartRadioFromItem: () -> Unit,
    onViewArtistLink: ((MusicArtistLink) -> Unit)? = null,
    onGoToAlbum: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onShare: () -> Unit,
    onShowStats: (() -> Unit)? = null,
    onBlockArtist: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val resolvedProfile = performanceProfile ?: remember(context) {
        DevicePerformanceUtils.resolveMusicVisualPerformanceProfile(context)
    }
    var showMenu by remember(item.id) { mutableStateOf(false) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val shouldAnimateBorder = isCurrent && animatedBorderEnabled && resolvedProfile.enableAnimatedQueueBorderMotion

    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            shadowElevation = shadowElevation,
            color = when {
                isBeingDragged -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            },
            border = when {
                isBeingDragged -> BorderStroke(1.8.dp, primaryColor)
                isCurrent && !shouldAnimateBorder -> BorderStroke(1.25.dp, primaryColor)
                else -> null
            },
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onPlay),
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
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (!item.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                } else if (isCurrent) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.Audiotrack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                val runMarquee = (isCurrent && isActiveSurface) || isBeingDragged
                Text(
                    text = item.displayTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isCurrent || isBeingDragged) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = if (runMarquee) TextOverflow.Clip else TextOverflow.Ellipsis,
                    modifier = if (runMarquee) {
                        Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 36.dp)
                    } else {
                        Modifier
                    },
                )
                val durStr = item.durationSec?.let { DownloadFormatUtils.formatDuration(it * 1000L) }.orEmpty()
                val meta = listOfNotNull(
                    item.reasonLabel.takeIf { it.isNotBlank() },
                    durStr.takeIf { it.isNotBlank() },
                ).joinToString(" • ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.isLocalAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isRepeatMarked) {
                Icon(
                    imageVector = Icons.Default.Repeat,
                    contentDescription = stringResource(R.string.music_repeat_selected),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .size(16.dp),
                )
            }
            IconButton(onClick = onToggleLike, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = stringResource(if (isLiked) R.string.music_unlike_track else R.string.music_like_track),
                    tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp),
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.MoreVert, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.music_start_radio)) },
                        leadingIcon = { Icon(Icons.Default.Radio, contentDescription = null) },
                        onClick = { showMenu = false; onStartRadioFromItem() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(if (isLiked) R.string.music_unlike_track else R.string.music_like_track)) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = null,
                            )
                        },
                        onClick = { showMenu = false; onToggleLike() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.music_save_to_playlist)) },
                        leadingIcon = { Icon(Icons.Default.BookmarkAdd, contentDescription = null) },
                        onClick = { showMenu = false; onSaveToPlaylist() },
                    )
                    if (onGoToAlbum != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.music_go_to_album)) },
                            leadingIcon = { Icon(Icons.Default.Album, contentDescription = null) },
                            onClick = { showMenu = false; onGoToAlbum() },
                        )
                    }
                    if (onViewArtistLink != null) {
                        item.resolvedArtistLinks().take(4).forEach { artistLink ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.music_view_artist, artistLink.name)) },
                                leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                                onClick = { showMenu = false; onViewArtistLink(artistLink) },
                            )
                        }
                    }
                    if (onDownload != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.download)) },
                            leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                            onClick = { showMenu = false; onDownload() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.music_share_track)) },
                        leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                        onClick = { showMenu = false; onShare() },
                    )
                    if (onShowStats != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.music_stats_for_nerds)) },
                            leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                            onClick = { showMenu = false; onShowStats() },
                        )
                    }
                    HorizontalDivider()
                    if (item.artist.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.music_block_artist)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Block,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = { showMenu = false; onBlockArtist() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete_history_item)) },
                        leadingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                        onClick = { showMenu = false; onRemove() },
                    )
                }
            }
            if (showDragHandle) {
                Box(
                    modifier = dragHandleModifier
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

        if (shouldAnimateBorder && !isBeingDragged) {
            AnimatedActiveTrackBorderOverlay(
                isAnimating = isPlaying && isActiveSurface,
                minFrameIntervalNanos = resolvedProfile.queueBorderMinFrameIntervalNanos,
                primaryColor = primaryColor,
                tertiaryColor = tertiaryColor,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/**
 * Overlay border animasi terpisah dalam Canvas independen sehingga tick rotasi
 * tidak memicu redraw pada Surface/thumbnail/teks di dalam [UpNextQueueRow].
 */
@Composable
private fun AnimatedActiveTrackBorderOverlay(
    isAnimating: Boolean,
    minFrameIntervalNanos: Long,
    primaryColor: Color,
    tertiaryColor: Color,
    modifier: Modifier = Modifier,
) {
    val borderGradientColors = remember(primaryColor, tertiaryColor) {
        listOf(
            primaryColor.copy(alpha = 0.14f),
            primaryColor.copy(alpha = 0.85f),
            tertiaryColor.copy(alpha = 0.85f),
            primaryColor.copy(alpha = 0.14f),
        )
    }
    var angleDeg by remember { mutableFloatStateOf(45f) }

    LaunchedEffect(isAnimating, minFrameIntervalNanos) {
        if (!isAnimating) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L && (frameNanos - lastNanos) < minFrameIntervalNanos) {
                    return@withFrameNanos
                }
                val dtSec = if (lastNanos == 0L) 0f else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                lastNanos = frameNanos
                if (dtSec > 0f) {
                    // 360 derajat per 8 detik = 45 derajat/detik
                    angleDeg = (angleDeg + dtSec * 45f) % 360f
                }
            }
        }
    }

    Canvas(modifier = modifier) {
        val rad = Math.toRadians(angleDeg.toDouble())
        val cx = size.width / 2f
        val cy = size.height / 2f
        val dx = (cos(rad) * size.width * 0.6f).toFloat()
        val dy = (sin(rad) * size.height * 0.6f).toFloat()
        val brush = Brush.linearGradient(
            colors = borderGradientColors,
            start = Offset(cx - dx, cy - dy),
            end = Offset(cx + dx, cy + dy),
        )
        drawRoundRect(
            brush = brush,
            cornerRadius = CornerRadius(12.dp.toPx()),
            style = Stroke(width = 1.75.dp.toPx()),
        )
    }
}
