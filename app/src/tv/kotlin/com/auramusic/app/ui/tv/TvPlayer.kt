/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.foundation.background
import com.auramusic.app.utils.tvSignedAudioFailure
import com.auramusic.app.utils.tvAudioStop
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.auramusic.app.LocalPlayerConnection
import com.auramusic.app.R
import com.auramusic.app.constants.SubtitlesEnabledKey
import com.auramusic.app.constants.VideoCodec
import com.auramusic.app.constants.VideoCodecKey
import com.auramusic.app.constants.VideoModeEnabledKey
import com.auramusic.app.constants.VideoQuality
import com.auramusic.app.constants.VideoQualityKey
import com.auramusic.app.playback.PlayerConnection
import com.auramusic.app.utils.makeTimeString
import com.auramusic.app.utils.rememberPreference
import com.auramusic.app.video.VideoPlaybackManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun TvPlayerControlButton(
     onClick: () -> Unit,
     icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
     painter: androidx.compose.ui.graphics.painter.Painter? = null,
     contentDescription: String,
     size: androidx.compose.ui.unit.Dp = 36.dp,
     tint: Color = MaterialTheme.colorScheme.onSurface,
     focusRequester: FocusRequester? = null,
     modifier: Modifier = Modifier,
     onFocused: () -> Unit = {},
 ) {
     val isFocusedState = remember { mutableStateOf(false) }

     IconButton(
         onClick = onClick,
         modifier = modifier
             .size(size).tvResponse(isFocusedState.value)
             .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
             .onFocusChanged {
                 isFocusedState.value = it.isFocused
                 // A button nobody can see is a button nobody can aim at, so landing
                 // focus on one brings the whole overlay back.
                 if (it.isFocused) onFocused()
             }
             .background(
                 color = if (isFocusedState.value) {
                     tvFocusSurface
                 } else {
                     Color.Transparent
                 },
                 shape = CircleShape,
             ),
     ) {
         if (icon != null) {
             Icon(
                 icon,
                 contentDescription = contentDescription,
                 tint = if (isFocusedState.value) tvFocusContent else tint,
                 modifier = Modifier.size(size * 0.6f)
             )
         } else if (painter != null) {
             Icon(
                 painter = painter,
                 contentDescription = contentDescription,
                 tint = if (isFocusedState.value) tvFocusContent else tint,
                 modifier = Modifier.size(size * 0.6f)
             )
         }
     }
 }

 /**
  * One video in the queue, drawn the way a song is drawn in it.
  *
  * A video that comes next is not a timeline window - it has no window until it is
  * chosen - so it is listed from the video's own list of what follows, which is the
  * same list the next button moves through.
  */
@Composable
internal fun TvVideoQueueItem(
     item: com.auramusic.app.video.VideoPlaybackManager.RecommendationItem,
     isCurrent: Boolean,
     onClick: () -> Unit,
     modifier: Modifier = Modifier,
     focusRequester: FocusRequester? = null,
     onFocused: () -> Unit = {},
 ) {
     TvTrackRow(
         item.title, item.channelName, item.thumbnail, item.durationText, isCurrent,
         modifier.then(if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester))
             .onFocusChanged { if (it.isFocused) onFocused() },
         onClick = onClick,
     )
 }

@Composable
internal fun TvQueueItem(
    window: Timeline.Window,
    isCurrentSong: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
) {
    val metadata = window.mediaItem.mediaMetadata
    TvTrackRow(
        metadata.title?.toString().orEmpty(),
        metadata.artist?.toString().orEmpty(),
        metadata.artworkUri?.toString(),
        window.durationMs.takeIf { it > 0 }?.let(::makeTimeString),
        isCurrentSong,
        modifier.then(if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester))
            .onFocusChanged { if (it.isFocused) onFocused() },
        mv = LocalTvMvIndex.current[window.mediaItem.mediaId],
        onClick = onClick,
    )
}

/**
 * The resolutions a television is asked to fetch, best first.
 *
 * Auto is offered because a household connection is not ours to measure, but the
 * fixed steps above 720p are the reason this control exists at all: YouTube only
 * ships separate video and audio streams past that point, which is why 1080p and
 * above look sharper than the default rather than merely larger.
 */
private val QUALITY_OPTIONS = listOf(
    VideoQuality.QUALITY_AUTO,
    VideoQuality.QUALITY_2160P,
    VideoQuality.QUALITY_1440P,
    VideoQuality.QUALITY_1080P,
    VideoQuality.QUALITY_720P,
    VideoQuality.QUALITY_480P,
    VideoQuality.QUALITY_360P,
)
@Composable
private fun TvPlayerOptionRow(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val shape = TvShape.control
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .tvResponse(focused, wide = true)
            .clip(shape)
            .background(
                when {
                    focused -> tvFocusSurface
                    selected -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    else -> Color.Transparent
                },
            )
            .bringIntoViewRequester(bringIntoViewRequester)
            .onFocusChanged {
                focused = it.isFocused
                if (focused) scope.launch { bringIntoViewRequester.bringIntoView() }
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) tvFocusContent else if (selected) accent else MaterialTheme.colorScheme.onSurface,
        )
        if (selected) {
            Icon(painterResource(R.drawable.check), null, Modifier.size(14.dp), if (focused) tvFocusContent else accent)
        }
    }
}

private enum class TvPlayerOverlay { Content, Queue, Quality, Captions }

@Composable
fun TvPlayerScreen(
    playerConnection: PlayerConnection?,
) {
    val pc = playerConnection ?: LocalPlayerConnection.current
    val player by pc?.service?.playerFlow?.collectAsState() ?: remember { mutableStateOf(null) }
    val audioPlaying by pc?.isPlaying?.collectAsState() ?: remember { mutableStateOf(false) }
    val audioAdvancing = tvActuallyPlaying(player)
    val reportedError by pc?.error?.collectAsState() ?: remember { mutableStateOf(null) }
    val playbackError = reportedError?.takeIf { error ->
        error.tvAudioStop()?.let { it.mediaId == player?.currentMediaItem?.mediaId && player?.playerError === error } ?: true
    }
    val retryable = playbackError != null
    val song by pc?.currentSong?.collectAsState(initial = null) ?: remember { mutableStateOf(null) }
    val windows by pc?.queueWindows?.collectAsState() ?: remember { mutableStateOf(emptyList()) }
    val index by pc?.currentWindowIndex?.collectAsState() ?: remember { mutableStateOf(-1) }
    val repeat by pc?.repeatMode?.collectAsState() ?: remember { mutableStateOf(Player.REPEAT_MODE_OFF) }
    val shuffled by pc?.shuffleModeEnabled?.collectAsState() ?: remember { mutableStateOf(false) }
    val guest by pc?.guestVideoActive?.collectAsState() ?: remember { mutableStateOf(false) }
    val videoQueueState by VideoPlaybackManager.uiState.collectAsState()
    val navigator = LocalTvNavigator.current
    // During a first guest load, the shared player can still contain the previous music queue.
    val guestItem = navigator.pendingGuest
    if (pc != null && !guest && guestItem == null) {
        val window = windows.getOrNull(index)?.uid
        playbackError?.let { if (window != null) TvEmbeddedPlayback(pc, it, window) }
    }
    if (guestItem != null) {
        val matching = videoQueueState.session?.videoId == guestItem.id
        val installed = guest && matching && videoQueueState.error == null &&
            (TvPlayback.matchesGuest(guestItem.id, player?.currentMediaItem?.mediaId) || videoQueueState.isPlaying)
        if (!installed) {
            var timedOut by remember(guestItem) { mutableStateOf(false) }
            if (pc != null && matching && videoQueueState.error == null && !timedOut) {
                LaunchedEffect(guestItem) {
                    delay(25_000L)
                    timedOut = true
                }
                TvLoadingScreen()
            } else {
                val retryFocus = remember { FocusRequester() }
                val context = androidx.compose.ui.platform.LocalContext.current
                val retry: () -> Unit = {
                    navigator.retryPendingEpisode = null
                    timedOut = false
                    pc?.player?.stop()
                    VideoPlaybackManager.playWithDetails(context, guestItem.id, guestItem.title, guestItem.channelLabel())
                }
                DisposableEffect(navigator, guestItem, pc) {
                    navigator.retryPendingEpisode = retry
                    onDispose { navigator.retryPendingEpisode = null }
                }
                TvErrorScreen(stringResource(R.string.error_loading), focusRequester = retryFocus, onRetry = retry)
                LaunchedEffect(guestItem) {
                    withFrameNanos { }
                    retryFocus.requestFocus()
                }
            }
            return
        }
        LaunchedEffect(guestItem) {
            if (navigator.pendingGuest == guestItem) navigator.pendingGuest = null
        }
    }
    val isPlaying = audioPlaying
    val advancing = if (guest) videoQueueState.isPlaying else audioAdvancing
    val videoQueue = if (guest) videoQueueState.tvQueue() else emptyList()
    val guestId = if (guest) videoQueueState.session?.videoId else null
    val videoEnabled by rememberPreference(VideoModeEnabledKey, true)
    val (qualityName, setQualityName) = rememberPreference(VideoQualityKey, VideoQuality.QUALITY_1080P.name)
    val codecName by rememberPreference(VideoCodecKey, VideoCodec.CODEC_AUTO.name)
    val (captionsOn, setCaptionsOn) = rememberPreference(SubtitlesEnabledKey, true)
    val quality = VideoQuality.fromName(qualityName)
    val codec = VideoCodec.fromName(codecName)
    val artistVisit = remember(pc, player) {
        navigator.artistReturn?.takeIf {
            it.window == windows.getOrNull(index)?.uid && it.media.belongsTo(pc, player)
        }
    }
    LaunchedEffect(player) { if (player != null) navigator.artistReturn = null }
    val media = rememberTvPlayerMedia(pc, player, videoEnabled,
        if (guest) videoQueue.isNotEmpty() else windows.isNotEmpty(), quality, codec, artistVisit?.media)
    val presentation = media.presentation
    val videoFailed = videoEnabled && !guest && !retryable && presentation.videoFailed
    var videoNotice by remember(presentation.videoRequest) { mutableStateOf(false) }
    LaunchedEffect(presentation.videoRequest, media.manualFailure) {
        videoNotice = media.manualFailure
        if (videoNotice) {
            delay(3000)
            videoNotice = false
        }
    }
    val track = media.metadata
    val label = track?.let { rememberTvTrackLabel(it) }
    val lyrics = media.lyrics
    val content = presentation.content
    val trackKey = presentation.track
    val restored = artistVisit?.takeIf { it.mode.track == trackKey }
    val restoredSelection = remember(artistVisit) { artistVisit?.media?.selection }
    val selection = media.selection?.takeIf { it.id == trackKey.mediaId }
    var fullscreenState by remember(trackKey, selection) {
        mutableStateOf(restored?.mode?.takeIf { selection === restoredSelection } ?: TvPlayerFullscreenState(trackKey))
    }
    var overlay by remember(trackKey) { mutableStateOf<TvPlayerOverlay?>(null) }
    var splitPaneFocused by remember(trackKey) { mutableStateOf(false) }
    var qualityTransition by remember(trackKey) { mutableStateOf(false) }
    val full = fullscreenState.visible(presentation, userBrowsing = splitPaneFocused, changingQuality = qualityTransition)
    val showVideo = full && videoEnabled && content == TvContent.Video
    val lyricPalette = if (content == TvContent.Lyrics)
        rememberTvLyricPalette(label?.thumbnailUrl, MaterialTheme.colorScheme.background) else null

    var position by remember(trackKey) { mutableStateOf(0L) }
    var duration by remember(trackKey) { mutableStateOf(0L) }
    LaunchedEffect(player, trackKey) {
        val currentPlayer = player ?: return@LaunchedEffect
        while (true) {
            position = currentPlayer.currentPosition
            duration = currentPlayer.tvDurationMs()
            delay(250)
        }
    }

    var qualityFailed by remember(trackKey) { mutableStateOf<VideoQuality?>(null) }
    var qualityJob by remember { mutableStateOf<Job?>(null) }
    val qualityScope = rememberCoroutineScope()
    var timerOpen by remember { mutableStateOf(false) }
    val timer = pc?.service?.sleepTimer

    var controlsVisible by remember(full, trackKey) { mutableStateOf(true) }
    val controlOpacity by tvControlOpacity(controlsVisible)
    var transportHeight by remember { mutableStateOf(148.dp) }
    val density = LocalDensity.current
    var menuAnchor by remember { mutableStateOf(Rect.Zero) }
    var interaction by remember { mutableStateOf(0) }
    var wakeKey by remember(full) { mutableStateOf<Key?>(null) }
    val playFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    val timerButtonFocus = remember { FocusRequester() }
    val contentFocus = remember { FocusRequester() }
    val overlayFocus = remember { FocusRequester() }
    val emptyCloseFocus = remember { FocusRequester() }
    val primaryStart = when {
        track != null -> playFocus
        presentation.hasQueue -> contentFocus
        else -> emptyCloseFocus
    }
    var focusedTransport by remember { mutableStateOf(playFocus) }
    var overlayOrigin by remember { mutableStateOf(playFocus) }
    var requestedFocus by remember { mutableStateOf<FocusRequester?>(null) }

    fun wakeControls() {
        controlsVisible = true
        interaction++
    }

    val credits = remember(track) { tvCredits(track?.artists.orEmpty()) }
    val artistFocus = remember { FocusRequester() }
    var pickingArtist by remember(trackKey) { mutableStateOf(false) }
    var restoreArtist by remember(trackKey) { mutableStateOf(restored != null) }
    fun visitArtist(credit: com.auramusic.app.models.MediaMetadata.Artist) {
        pickingArtist = false
        val uid = windows.getOrNull(index)?.uid
        if (uid != null) navigator.artistReturn = TvArtistReturn(uid, media, fullscreenState)
        navigator.navigate(credit.destination())
    }
    fun openArtists() {
        overlay = null
        wakeControls()
        if (credits.size == 1) visitArtist(credits.single()) else pickingArtist = true
    }
    val canVisit = credits.isNotEmpty() && controlsVisible && overlay == null && !pickingArtist && !timerOpen
    val artistModifier = if (!canVisit) Modifier else Modifier
        .focusRequester(artistFocus)
        .focusProperties { down = playFocus; right = playFocus }
        .onFocusChanged { if (it.isFocused) focusedTransport = artistFocus }
        .clickable { openArtists() }
    if (pickingArtist) TvArtistPicker(credits, ::visitArtist) {
        pickingArtist = false
        requestedFocus = artistFocus
        wakeControls()
    }

    fun openOverlay(which: TvPlayerOverlay, origin: FocusRequester) {
        overlayOrigin = origin
        wakeControls()
        overlay = which
    }

    fun closeOverlay() {
        overlay = null
        wakeControls()
        requestedFocus = overlayOrigin
    }

    fun leaveFullscreen() {
        if (content == TvContent.Cover) media.choose(TvContent.Queue)
        fullscreenState = fullscreenState.exit()
    }

    fun selectContent(choice: TvContent) {
        media.choose(choice)
        fullscreenState = fullscreenState.choose(choice)
        if (overlay != null) closeOverlay()
    }

    LaunchedEffect(trackKey) {
        qualityJob?.cancel()
    }
    val hasOnlyQueue = track == null && presentation.hasQueue
    LaunchedEffect(trackKey, full, track != null, hasOnlyQueue) {
        if (!full) overlay = null
        withFrameNanos { }
        if (overlay == null && !splitPaneFocused && !timerOpen) {
            if (!restoreArtist || !runCatching { artistFocus.requestFocus() }.getOrDefault(false)) {
                primaryStart.requestFocus()
            }
            restoreArtist = false
        }
    }
    LaunchedEffect(content) {
        if (splitPaneFocused && !full) {
            withFrameNanos { }
            contentFocus.requestFocus()
        }
    }
    LaunchedEffect(overlay, requestedFocus) {
        val target = if (overlay != null) overlayFocus else requestedFocus ?: return@LaunchedEffect
        withFrameNanos { }
        // Closing a panel can remove its originating control, for example on a switch to lyrics.
        if (!runCatching { target.requestFocus() }.getOrDefault(false) && overlay == null) {
            primaryStart.requestFocus()
        }
        requestedFocus = null
    }
    LaunchedEffect(full, trackKey, advancing, retryable, interaction, overlay, timerOpen, content, splitPaneFocused, pickingArtist) {
        controlsVisible = true
        val canHide = full || (content == TvContent.Lyrics && !splitPaneFocused)
        if (canHide && advancing && !retryable && overlay == null && !timerOpen && !pickingArtist) {
            delay(if (full) 5000L else TV_SPLIT_IDLE_MS)
            if (focusedTransport === artistFocus) playFocus.requestFocus()
            controlsVisible = false
        }
    }
    LaunchedEffect(presentation.video) {
        if (presentation.video != TvVideoAvailability.Available) qualityTransition = false
        if (presentation.video == TvVideoAvailability.Failed) {
            if (overlay == TvPlayerOverlay.Quality || overlay == TvPlayerOverlay.Captions) overlay = null
            if (!full && presentation.manual == TvContent.Video) requestedFocus = contentFocus
        }
    }

    TvBackPanel(overlay != null || full && (controlsVisible || !showVideo)) {
        when {
            overlay != null -> closeOverlay()
            controlsVisible -> controlsVisible = false
            else -> {
                leaveFullscreen()
            }
        }
    }

    fun applyQuality(selected: VideoQuality) {
        closeOverlay()
        val binding = media.binding ?: return
        if (track == null || selected == quality) return
        qualityJob?.cancel()
        qualityJob = qualityScope.launch {
            if (binding.guest) {
                setQualityName(selected.name)
                VideoPlaybackManager.setVideoQuality(selected)
                return@launch
            }
            val source = try {
                resolveTvVideo(track, selected, codec, player, knownVideoId = binding.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (media.binding != binding) return@launch
            if (source is TvResolvedVideo && media.replaceVideo(binding, source)) {
                setQualityName(selected.name)
                qualityTransition = true
            } else {
                qualityFailed = selected
                delay(2200)
                qualityFailed = null
            }
        }
    }

    val seek: (Boolean) -> Unit = { forward -> player?.seekWithinTvItem(forward) }
    val skip: (Boolean) -> Unit = { forward -> pc?.let { TvPlayback.skip(it, forward) } }
    val togglePlay: () -> Unit = {
        if (isPlaying && !retryable) pc?.pause() else pc?.let(TvPlayback::resumeSelected)
    }
    val onSelectWindow: (Timeline.Window, Boolean) -> Unit = { window, current ->
        if (current) togglePlay() else player?.seekToTvQueueWindow(window.uid)
    }
    val onSelectVideo: (VideoPlaybackManager.RecommendationItem, Boolean) -> Unit = { item, current ->
        if (current) togglePlay() else VideoPlaybackManager.playFromQueue(item)
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(
            Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                if (event.key == wakeKey) {
                    if (event.type == KeyEventType.KeyUp) wakeKey = null
                    return@onPreviewKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown || !event.key.isTvNavigationKey()) {
                    return@onPreviewKeyEvent false
                }
                if (!controlsVisible) {
                    wakeKey = event.key
                    wakeControls()
                    if (!full) requestedFocus = playFocus
                    return@onPreviewKeyEvent true
                }
                interaction++
                // Let the seek bar's own Up destination return to Play first.
                if (full && event.key == Key.DirectionUp && overlay == null && focusedTransport !== seekFocus) {
                    wakeKey = event.key
                    openOverlay(TvPlayerOverlay.Content, focusedTransport)
                    return@onPreviewKeyEvent true
                }
                false
            },
        ) {
            val activePlayer = player
            val binding = media.binding
            if (videoEnabled && activePlayer != null && binding != null) {
                key(binding) {
                    TvVideoPicture(activePlayer, binding, media, if (controlsVisible) transportHeight else 0.dp)
                }
            }
            if (!showVideo) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                if (binding == null) {
                    TvCanvasBackdrop(
                        backdropTitle = label?.title.orEmpty(),
                        backdropArtist = label?.artists,
                        imageUrl = label?.thumbnailUrl,
                        lyricWash = if (full && lyricPalette != null) remember(lyricPalette) {
                            androidx.compose.ui.graphics.Brush.linearGradient(lyricPalette.stops)
                        } else null,
                    )
                } else {
                    TvCoverWash(label?.thumbnailUrl)
                }
            }

            if (track == null && !presentation.hasQueue) {
                Column(
                    Modifier.align(Alignment.Center),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.no_song_playing))
                    TvSecondaryButton(stringResource(R.string.close), Modifier.focusRequester(emptyCloseFocus)) {
                        navigator.popBack()
                    }
                }
            } else if (full) {
                if (!showVideo) {
                    if (lyrics != null && content == TvContent.Lyrics) {
                        TvLyrics(
                            lyrics, position,
                            Modifier.align(Alignment.TopCenter).fillMaxWidth(0.70f).fillMaxHeight().padding(
                                top = 54.dp,
                                bottom = if (controlsVisible) transportHeight + 12.dp else 48.dp,
                            ),
                            full = true, activeColor = lyricPalette?.active,
                        )
                    } else if (presentation.resolvingCover) {
                        TvLoadingScreen()
                    } else if (label != null) {
                        TvCenteredArt(label, Modifier.padding(bottom = 104.dp), artistModifier)
                    }
                }
                if (label != null) {
                    val contentMenuFocus = remember { FocusRequester() }
                    val queueMenuFocus = remember { FocusRequester() }
                    val qualityMenuFocus = remember { FocusRequester() }
                    val captionsMenuFocus = remember { FocusRequester() }
                    val exitFullFocus = remember { FocusRequester() }
                    TvTransportSurface {
                        Column(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .onSizeChanged { size -> transportHeight = with(density) { size.height.toDp() } }
                                .tvChrome { controlOpacity }
                                .tvPanelGlass(TvFocusInk)
                                .padding(horizontal = 24.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (content != TvContent.Cover) TvPlayerTitle(label, artistModifier, Color.White)
                            TvTransport(
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                                playFocus = playFocus, artistFocus = artistFocus.takeIf { canVisit }, size = 40.dp, enabled = overlay == null, isPlaying = isPlaying, retryable = retryable,
                                skip = skip, seek = seek, togglePlay = togglePlay,
                                onFocused = { focusedTransport = it },
                            ) {
                                TvPlayerControlButton(
                                    { openOverlay(TvPlayerOverlay.Content, contentMenuFocus) }, icon = Icons.Filled.MoreVert,
                                    contentDescription = stringResource(R.string.tv_player_content), focusRequester = contentMenuFocus,
                                    tint = Color.White, modifier = Modifier.onGloballyPositioned { menuAnchor = it.boundsInRoot() }
                                        .focusProperties { canFocus = overlay == null },
                                    onFocused = { focusedTransport = contentMenuFocus },
                                )
                                TvPlayerControlButton(
                                    { openOverlay(TvPlayerOverlay.Queue, queueMenuFocus) }, painter = painterResource(R.drawable.queue_music),
                                    contentDescription = stringResource(R.string.queue), focusRequester = queueMenuFocus,
                                    tint = Color.White, modifier = Modifier.focusProperties { canFocus = overlay == null },
                                    onFocused = { focusedTransport = queueMenuFocus },
                                )
                                if (showVideo) {
                                    TvPlayerControlButton(
                                        { openOverlay(TvPlayerOverlay.Quality, qualityMenuFocus) }, icon = Icons.Filled.HighQuality,
                                        contentDescription = stringResource(R.string.video_quality), focusRequester = qualityMenuFocus,
                                        tint = Color.White, modifier = Modifier.focusProperties { canFocus = overlay == null },
                                        onFocused = { focusedTransport = qualityMenuFocus },
                                    )
                                    TvPlayerControlButton(
                                        { openOverlay(TvPlayerOverlay.Captions, captionsMenuFocus) }, painter = painterResource(R.drawable.ic_subtitles),
                                        contentDescription = stringResource(R.string.closed_captions), focusRequester = captionsMenuFocus,
                                        tint = if (captionsOn) MaterialTheme.colorScheme.primary else Color.White,
                                        modifier = Modifier.focusProperties { canFocus = overlay == null },
                                        onFocused = { focusedTransport = captionsMenuFocus },
                                    )
                                } else {
                                    TvPlayerControlButton(
                                        ::leaveFullscreen,
                                        painter = painterResource(R.drawable.fullscreen_exit),
                                        contentDescription = stringResource(R.string.tv_exit_fullscreen),
                                        tint = Color.White, modifier = Modifier.focusProperties { canFocus = overlay == null },
                                        focusRequester = exitFullFocus, onFocused = { focusedTransport = exitFullFocus },
                                    )
                                }
                            }
                            TvPlayerProgress(
                                position, duration, seek,
                                Modifier.focusRequester(seekFocus).focusProperties { canFocus = overlay == null; up = playFocus }
                                    .onFocusChanged { if (it.isFocused) focusedTransport = seekFocus },
                            )
                        }
                    }
                }
            } else key(trackKey) {
                // A focused Queue tab belongs to this occurrence. Reusing its focus node on
                // the next song would treat its incoming lyrics as a manual browsing session.
                TvSplitStage(
                    label, position, duration, queue = content == TvContent.Queue,
                    opacity = { if (content == TvContent.Lyrics) controlOpacity else 1f },
                    seek = seek, artistModifier = artistModifier,
                    progressModifier = Modifier.focusRequester(seekFocus)
                        .focusProperties { down = playFocus; up = contentFocus },
                    controls = { leftWidth ->
                        if (track != null) {
                            TvTransport(
                                modifier = Modifier.align(Alignment.CenterHorizontally).focusProperties { up = seekFocus },
                                playFocus = playFocus, upFocus = seekFocus, artistFocus = artistFocus.takeIf { canVisit }, size = (leftWidth / 6).coerceAtMost(36.dp),
                                enabled = true, isPlaying = isPlaying, retryable = retryable,
                                skip = skip, seek = seek, togglePlay = togglePlay,
                            )
                            val videoShuffled = videoQueueState.queueOrder != null
                            val isShuffled = if (guest) videoShuffled else shuffled
                            val remoteLike = LocalTvCatalog.current?.saved(TvFeed.Likes, track.id) == true
                            val liked = remoteLike || (song?.id == track.id && song?.song?.liked == true)
                            TvPlayerOptions(
                                Modifier.align(Alignment.CenterHorizontally).focusProperties { up = playFocus },
                                repeatMode = repeat,
                                shuffled = isShuffled,
                                liked = liked,
                                timerActive = timer?.isActive == true,
                                timerFocus = timerButtonFocus, upFocus = playFocus,
                                onShuffle = {
                                    if (!guest) pc?.toggleShuffle()
                                    else if (videoShuffled) VideoPlaybackManager.unreshuffleQueue()
                                    else VideoPlaybackManager.reshuffleQueue()
                                },
                                onRepeat = {
                                    player?.let {
                                        it.repeatMode = when (it.repeatMode) {
                                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                            else -> Player.REPEAT_MODE_OFF
                                        }
                                    }
                                },
                                onRadio = {
                                    if (guestId != null) VideoPlaybackManager.startRadio(guestId)
                                    else pc?.startRadioSeamlessly()
                                },
                                onTimer = { timerOpen = timer != null },
                                onFullscreen = { fullscreenState = fullscreenState.enter() },
                                onLike = if (remoteLike || guest || song?.id != track.id) null
                                    else ({ pc?.toggleLike() }),
                            )
                        }
                    },
                    paneModifier = Modifier.onFocusChanged { splitPaneFocused = it.hasFocus }.focusGroup(),
                    tabs = {
                        TvContentTabs(presentation, contentFocus, seekFocus.takeIf { track != null }, ::selectContent)
                    },
                ) {
                    val loadingVideo = presentation.wantsVideo && presentation.video == TvVideoAvailability.Available
                    if (track != null && (loadingVideo || !presentation.hasLyrics)) {
                        Text(
                            stringResource(if (loadingVideo || presentation.resolvingCover || presentation.lyrics == TvLyricsAvailability.Unknown)
                                R.string.tv_loading else R.string.lyrics_not_found),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (media.lyricFailed) {
                            TvSecondaryButton(stringResource(R.string.retry)) { media.retryLyrics() }
                        }
                    }
                    if (content == TvContent.Lyrics && lyrics != null) {
                        TvLyrics(lyrics, position, Modifier.fillMaxSize(), tabsFocus = contentFocus, activeColor = lyricPalette?.active)
                    } else if (!presentation.resolvingCover) {
                        TvPlayerQueue(
                            windows, index, videoQueue, guestId,
                            leftFocus = playFocus.takeIf { track != null }, upFocus = contentFocus,
                            onQueueFocus = { media.choose(TvContent.Queue) },
                            onSelectWindow = onSelectWindow, onSelectVideo = onSelectVideo,
                        )
                    }
                }
            }

            if (overlay != null) {
                TvFullscreenPanel(
                    overlay = overlay ?: TvPlayerOverlay.Content,
                    presentation = presentation,
                    focus = overlayFocus,
                    quality = quality,
                    captionsOn = captionsOn,
                    onClose = ::closeOverlay,
                    onContent = ::selectContent,
                    onArtists = if (credits.isNotEmpty()) ::openArtists else null,
                    onRetryLyrics = if (media.lyricFailed) ({ media.retryLyrics(); closeOverlay() }) else null,
                    onRetryVideo = if (videoFailed) ({
                        media.retryVideo()
                        fullscreenState = TvPlayerFullscreenState(trackKey)
                        closeOverlay()
                    }) else null,
                    onQuality = ::applyQuality,
                    onCaptions = { setCaptionsOn(it); closeOverlay() },
                    modifier = if (overlay == TvPlayerOverlay.Content) Modifier.layout { measurable, constraints ->
                        val panel = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        val gap = 8.dp.roundToPx()
                        val x = (menuAnchor.center.x.toInt() - panel.width / 2)
                            .coerceIn(0, (constraints.maxWidth - panel.width).coerceAtLeast(0))
                        val y = (menuAnchor.top.toInt() - gap - panel.height)
                            .coerceIn(0, (constraints.maxHeight - panel.height).coerceAtLeast(0))
                        layout(constraints.maxWidth, constraints.maxHeight) { panel.place(x, y) }
                    } else Modifier.align(Alignment.TopEnd),
                    queue = {
                        TvPlayerQueue(
                            windows, index, videoQueue, guestId,
                            upFocus = overlayFocus,
                            onSelectWindow = { window, current -> closeOverlay(); onSelectWindow(window, current) },
                            onSelectVideo = { video, current -> closeOverlay(); onSelectVideo(video, current) },
                        )
                    },
                )
            }
            if (overlay == null && (retryable || videoFailed && videoNotice)) {
                val message = when {
                    playbackError == null -> presentation.video.statusLabel()
                    playbackError.tvAudioStop() != null -> playbackError.tvSignedAudioFailure()?.backup?.messageRes()
                        ?: R.string.tv_audio_unavailable
                    else -> R.string.tv_audio_failed
                }
                Text(
                    stringResource(message),
                    Modifier.align(Alignment.TopCenter).background(MaterialTheme.colorScheme.surface).padding(12.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else qualityFailed?.let { failed ->
                Text(
                    stringResource(R.string.tv_video_quality_unavailable, failed.label),
                    Modifier.align(Alignment.TopCenter).background(MaterialTheme.colorScheme.surface).padding(12.dp),
                )
            }
            if (timerOpen && timer != null) {
                val timerFocus = remember { FocusRequester() }
                fun dismissTimer() {
                    timerOpen = false
                    requestedFocus = timerButtonFocus
                }
                TvDialog(
                    title = stringResource(R.string.sleep_timer),
                    message = stringResource(if (timer.isActive) R.string.tv_timer_active else R.string.tv_timer_choose),
                    onDismiss = ::dismissTimer,
                    confirmButton = {},
                    dismissButton = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LaunchedEffect(Unit) { timerFocus.requestFocus() }
                            if (timer.isActive) {
                                TvPrimaryButton(stringResource(R.string.tv_cancel_timer), focusRequester = timerFocus) {
                                    timer.clear()
                                    dismissTimer()
                                }
                            } else {
                                TvPrimaryButton(stringResource(R.string.tv_end_of_track), focusRequester = timerFocus) {
                                    timer.start(-1)
                                    dismissTimer()
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(15, 30, 60, 120).forEach { minutes ->
                                        TvSecondaryButton(stringResource(R.string.tv_timer_minutes, minutes)) {
                                            timer.start(minutes)
                                            dismissTimer()
                                        }
                                    }
                                }
                            }
                            TvSecondaryButton(stringResource(R.string.close), onClick = ::dismissTimer)
                        }
                    },
                )
            }
        }
    }
}

private fun Key.isTvNavigationKey(): Boolean = when (this) {
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> true
    else -> false
}

@Composable
internal fun TvPlayerTitle(track: TvTrackLabel, artist: Modifier, tint: Color = MaterialTheme.colorScheme.onSurface) {
    TvSongTitle(track.title, LocalTvMvIndex.current[track.id], tint,
        MaterialTheme.typography.headlineSmall.copy(
            lineBreak = androidx.compose.ui.text.style.LineBreak.Heading, fontWeight = FontWeight.Bold,
        ), lines = 2)
    TvArtistLine(track.artists, tint.copy(alpha = 0.8f), artist)
}

@Composable
internal fun TvPlayerProgress(position: Long, duration: Long, seek: (Boolean) -> Unit, modifier: Modifier) {
    Column {
        TvSeekBar(
            progress = if (duration > 0) position.toFloat() / duration else 0f,
            onSeek = seek, modifier = modifier,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(makeTimeString(position), style = MaterialTheme.typography.bodyMedium)
            Text(makeTimeString(duration), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun TvTransport(
    modifier: Modifier,
    playFocus: FocusRequester,
    size: Dp,
    enabled: Boolean,
    isPlaying: Boolean,
    retryable: Boolean,
    skip: (Boolean) -> Unit,
    seek: (Boolean) -> Unit,
    togglePlay: () -> Unit,
    upFocus: FocusRequester? = null,
    artistFocus: FocusRequester? = null,
    onFocused: (FocusRequester) -> Unit = {},
    extra: @Composable () -> Unit = {},
) {
    val previousFocus = remember { FocusRequester() }
    val rewindFocus = remember { FocusRequester() }
    val forwardFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }
    val button = Modifier.focusProperties {
        canFocus = enabled
        if (upFocus != null) up = upFocus
    }
    Row(modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        TvPlayerControlButton(
            { skip(false) }, Icons.Filled.SkipPrevious, contentDescription = stringResource(R.string.previous),
            size = size, modifier = button.focusProperties { if (artistFocus != null) left = artistFocus },
            focusRequester = previousFocus, onFocused = { onFocused(previousFocus) },
        )
        TvPlayerControlButton(
            { seek(false) }, Icons.Filled.FastRewind, contentDescription = stringResource(R.string.seek_backward_dynamic),
            size = size, modifier = button, focusRequester = rewindFocus, onFocused = { onFocused(rewindFocus) },
        )
        TvPlayerControlButton(
            togglePlay, when {
                retryable -> Icons.Filled.Refresh
                isPlaying -> Icons.Filled.Pause
                else -> Icons.Filled.PlayArrow
            },
            contentDescription = stringResource(when {
                retryable -> R.string.retry
                isPlaying -> R.string.pause
                else -> R.string.play
            }),
            size = size + 6.dp, focusRequester = playFocus, modifier = button, onFocused = { onFocused(playFocus) },
        )
        TvPlayerControlButton(
            { seek(true) }, Icons.Filled.FastForward, contentDescription = stringResource(R.string.seek_forward_dynamic),
            size = size, modifier = button, focusRequester = forwardFocus, onFocused = { onFocused(forwardFocus) },
        )
        TvPlayerControlButton(
            { skip(true) }, Icons.Filled.SkipNext, contentDescription = stringResource(R.string.next),
            size = size, modifier = button, focusRequester = nextFocus, onFocused = { onFocused(nextFocus) },
        )
        extra()
    }
}

@Composable
private fun TvPlayerOptions(
    modifier: Modifier,
    repeatMode: Int,
    shuffled: Boolean,
    liked: Boolean,
    timerActive: Boolean,
    timerFocus: FocusRequester,
    upFocus: FocusRequester,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onRadio: () -> Unit,
    onTimer: () -> Unit,
    onFullscreen: () -> Unit,
    onLike: (() -> Unit)?,
) {
    val button = Modifier.focusProperties { up = upFocus }
    val active = MaterialTheme.colorScheme.primary
    val idle = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        TvPlayerControlButton(
            onShuffle, icon = Icons.Filled.Shuffle,
            contentDescription = stringResource(if (shuffled) R.string.action_shuffle_on else R.string.action_shuffle_off),
            tint = if (shuffled) active else idle, size = 31.dp, modifier = button,
        )
        TvPlayerControlButton(
            onRepeat, icon = if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
            contentDescription = stringResource(when (repeatMode) {
                Player.REPEAT_MODE_ONE -> R.string.repeat_mode_one
                Player.REPEAT_MODE_ALL -> R.string.repeat_mode_all
                else -> R.string.repeat_mode_off
            }),
            tint = if (repeatMode != Player.REPEAT_MODE_OFF) active else idle, size = 31.dp, modifier = button,
        )
        TvPlayerControlButton(
            onRadio, painter = painterResource(R.drawable.radio),
            contentDescription = stringResource(R.string.start_radio), size = 31.dp, modifier = button,
        )
        TvPlayerControlButton(
            onTimer, painter = painterResource(R.drawable.bedtime), focusRequester = timerFocus,
            tint = if (timerActive) active else idle, contentDescription = stringResource(R.string.sleep_timer),
            size = 31.dp, modifier = button,
        )
        TvPlayerControlButton(
            onFullscreen, painter = painterResource(R.drawable.fullscreen),
            contentDescription = stringResource(R.string.tv_enter_fullscreen), size = 31.dp, modifier = button,
        )
        if (onLike == null) {
            if (liked) Icon(
                painter = painterResource(R.drawable.favorite), contentDescription = stringResource(R.string.liked),
                tint = active, modifier = Modifier.size(22.dp),
            )
        } else TvPlayerControlButton(
            onLike, painter = painterResource(if (liked) R.drawable.favorite else R.drawable.favorite_border),
            tint = if (liked) active else idle, contentDescription = stringResource(if (liked) R.string.action_remove_like else R.string.action_like),
            size = 31.dp, modifier = button,
        )
    }
}

// Fullscreen controls sit on fixed dark glass even when the application follows daylight.
@Composable
private fun TvTransportSurface(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val transport = remember(colors) {
        colors.copy(background = TvFocusInk, onBackground = TvFocusFill, onSurface = TvFocusFill,
            onSurfaceVariant = TvSecondaryText, primary = TvPlayingText)
    }
    MaterialTheme(colorScheme = transport) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides TvFocusFill, content = content,
        )
    }
}

internal fun TvVideoAvailability.statusLabel() = when (this) {
    TvVideoAvailability.Unavailable -> R.string.tv_video_no_match
    TvVideoAvailability.LookupFailed -> R.string.tv_video_lookup_failed
    else -> R.string.tv_mv_failed
}

private fun TvPlayerPresentation.contentChoices() = buildList {
    if (canChooseVideo) add(TvContent.Video to R.string.tv_video)
    if (track.mediaId != null && (!hasLyrics || content == TvContent.Cover)) add(TvContent.Cover to R.string.widget_album_art)
    if (hasLyrics) add(TvContent.Lyrics to R.string.lyrics)
    add(TvContent.Queue to R.string.queue)
}

@Composable
private fun TvContentTabs(
    presentation: TvPlayerPresentation,
    currentFocus: FocusRequester,
    leftFocus: FocusRequester?,
    onContent: (TvContent) -> Unit,
) {
    val choices = presentation.contentChoices()
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        choices.forEachIndexed { index, (content, label) ->
            val selected = content == presentation.content
            val focus = if (selected || (index == choices.lastIndex && presentation.content == TvContent.Empty)) {
                Modifier.focusRequester(currentFocus)
            } else Modifier
            TvTab(
                stringResource(label), selected,
                focus.focusProperties {
                    if (index == 0 && leftFocus != null) left = leftFocus
                    if (content == TvContent.Lyrics && leftFocus != null && selected && presentation.lyrics == TvLyricsAvailability.Synced) down = leftFocus
                },
            ) { onContent(content) }
        }
    }
}

@Composable
private fun TvPlayerQueue(
    windows: List<Timeline.Window>,
    index: Int,
    videos: List<VideoPlaybackManager.RecommendationItem>,
    guestId: String?,
    leftFocus: FocusRequester? = null,
    upFocus: FocusRequester,
    onQueueFocus: () -> Unit = {},
    onSelectWindow: (Timeline.Window, Boolean) -> Unit,
    onSelectVideo: (VideoPlaybackManager.RecommendationItem, Boolean) -> Unit,
) {
    val state = rememberLazyListState()
    var focused by remember { mutableStateOf(false) }
    val active = if (guestId != null) videos.indexOfFirst { it.videoId == guestId } else index
    LaunchedEffect(active) {
        if (!focused && active >= 0) state.scrollToItem((active - 1).coerceAtLeast(0))
    }
    val keys = remember(windows) { tvFocusKeys("queue", windows.map { it.mediaItem.mediaId }) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().onFocusChanged {
            focused = it.hasFocus
            if (focused) onQueueFocus()
        }.focusGroup(),
        state = state,
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (guestId != null) {
            items(videos.size, key = { videos[it].videoId }) { row ->
                val item = videos[row]
                val current = item.videoId == guestId
                TvVideoQueueItem(item, current, { onSelectVideo(item, current) }, Modifier.focusProperties {
                    if (leftFocus != null) left = leftFocus
                    if (row == 0) up = upFocus
                })
            }
        } else {
            items(windows.size, key = { keys[it].lazyKey }) { row ->
                val window = windows[row]
                val current = row == index
                TvQueueItem(window, current, { onSelectWindow(window, current) }, Modifier.focusProperties {
                    if (leftFocus != null) left = leftFocus
                    if (row == 0) up = upFocus
                })
            }
        }
        if ((if (guestId != null) videos.isEmpty() else windows.isEmpty())) {
            item { Text(stringResource(R.string.no_song_playing), Modifier.padding(8.dp)) }
        }
    }
}

@Composable
private fun TvFullscreenPanel(
    overlay: TvPlayerOverlay,
    presentation: TvPlayerPresentation,
    focus: FocusRequester,
    quality: VideoQuality,
    captionsOn: Boolean,
    onClose: () -> Unit,
    onContent: (TvContent) -> Unit,
    onArtists: (() -> Unit)?,
    onRetryLyrics: (() -> Unit)?,
    onRetryVideo: (() -> Unit)?,
    onQuality: (VideoQuality) -> Unit,
    onCaptions: (Boolean) -> Unit,
    modifier: Modifier,
    queue: @Composable () -> Unit,
) {
    Surface(
        modifier = if (overlay == TvPlayerOverlay.Content) modifier.width(196.dp).tvArrive(overlay, y = 6.dp)
            else modifier.padding(20.dp).width(if (overlay == TvPlayerOverlay.Captions) 240.dp else 350.dp)
                .tvArrive(overlay, x = 12.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = TvShape.panel,
    ) {
        Column(Modifier.tvPanelGlass(MaterialTheme.colorScheme.surface).padding(12.dp).focusGroup(),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(when (overlay) {
                    TvPlayerOverlay.Content -> R.string.tv_player_content
                    TvPlayerOverlay.Queue -> R.string.queue
                    TvPlayerOverlay.Quality -> R.string.video_quality
                    TvPlayerOverlay.Captions -> R.string.closed_captions
                }),
                style = MaterialTheme.typography.titleMedium,
            )
            if (overlay == TvPlayerOverlay.Content) {
                val choices = presentation.contentChoices()
                choices.forEach { (choice, label) ->
                    val selected = choice == presentation.content
                    TvPlayerOptionRow(stringResource(label), selected,
                        if (selected) Modifier.focusRequester(focus) else Modifier
                    ) { onContent(choice) }
                }
                if (onArtists != null) {
                    TvSecondaryButton(stringResource(R.string.artists), Modifier.fillMaxWidth(), onClick = onArtists)
                }
                if (presentation.videoEnabled && (presentation.videoFailed || presentation.video == TvVideoAvailability.Unavailable)) {
                    Text(stringResource(presentation.video.statusLabel()), style = MaterialTheme.typography.bodyMedium)
                }
                if (onRetryVideo != null) {
                    TvSecondaryButton(stringResource(R.string.tv_retry_video), Modifier.fillMaxWidth(), onClick = onRetryVideo)
                }
                if (onRetryLyrics != null) {
                    TvSecondaryButton(stringResource(R.string.tv_retry_lyrics), Modifier.fillMaxWidth(), onClick = onRetryLyrics)
                }
                TvSecondaryButton(stringResource(R.string.close), Modifier.fillMaxWidth(), onClick = onClose)
            } else {
                TvSecondaryButton(stringResource(R.string.close), Modifier.focusRequester(focus), onClick = onClose)
                when (overlay) {
                    TvPlayerOverlay.Queue -> queue()
                    TvPlayerOverlay.Quality -> {
                        val qualityList = rememberLazyListState()
                        LazyColumn(state = qualityList, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(QUALITY_OPTIONS, key = { it.name }) { option ->
                                val label = if (option.isAuto) stringResource(R.string.audio_quality_auto) else option.label
                                TvPlayerOptionRow(label, option == quality) { onQuality(option) }
                            }
                        }
                    }
                    TvPlayerOverlay.Captions -> {
                        TvPlayerOptionRow(stringResource(R.string.enable), captionsOn) { onCaptions(true) }
                        TvPlayerOptionRow(stringResource(R.string.disable), !captionsOn) { onCaptions(false) }
                    }
                    TvPlayerOverlay.Content -> Unit
                }
            }
        }
    }
}
