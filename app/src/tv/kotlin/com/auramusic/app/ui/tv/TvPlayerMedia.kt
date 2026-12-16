/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.auramusic.app.constants.VideoCodec
import com.auramusic.app.constants.VideoQuality
import com.auramusic.app.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import com.auramusic.app.di.LyricsHelperEntryPoint
import com.auramusic.app.extensions.metadata
import com.auramusic.app.lyrics.LyricsUtils
import com.auramusic.app.models.MediaMetadata
import com.auramusic.app.playback.PlayerConnection
import com.auramusic.app.utils.tvAudioStop
import com.auramusic.app.video.VideoCaptionOverlay
import com.auramusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_UGC
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal data class TvVideoBinding(val request: TvContentRequest, val id: String, val guest: Boolean)

private val lyricPrefix = Regex("""^(?:\[[^]\r\n]*]\s*)+""")
private val instrumentalMarker = Regex("""[纯純]音[乐樂][，,、\s]*[请請]欣[赏賞][。.!！]?""")

internal fun tvLyricsOrNull(raw: String?): String? {
    val text = raw?.trim()?.takeUnless { it.isEmpty() || it == LYRICS_NOT_FOUND } ?: return null
    val lines = text.lineSequence().map { it.trim().replaceFirst(lyricPrefix, "").trim() }
    return text.takeIf { lines.any { it.isNotBlank() && !instrumentalMarker.matches(it) } }
}

internal class TvPlayerMedia(
    private val connection: PlayerConnection?,
    private val player: ExoPlayer?,
    private val mv: TvMvIndex,
) {
    fun belongsTo(connection: PlayerConnection?, player: ExoPlayer?) =
        connection === this.connection && player === this.player && isCurrent(presentation.videoRequest)

    var presentation by mutableStateOf(TvPlayerPresentation())
        private set
    var metadata by mutableStateOf<MediaMetadata?>(null)
        private set
    var lyrics by mutableStateOf<String?>(null)
        private set
    var lyricFailed by mutableStateOf(false)
        private set
    var binding by mutableStateOf<TvVideoBinding?>(null)
        private set
    private var resolved: TvResolvedVideo? = null
    var selection by mutableStateOf<TvVideoSelection?>(null)
        private set
    private var explicitRequest: TvContentRequest? = null
    val manualFailure get() = presentation.videoFailed &&
        (presentation.videoRequest == explicitRequest || presentation.manual == TvContent.Video)

    // openCurrent can reuse the playing item without a Media3 transition.
    // Invalidate only the video request. Keep the queue, audio and lyrics.
    fun selectVideo(click: TvVideoSelection?): Boolean {
        if (click == null || click.consumed || click.id != presentation.track.mediaId) return false
        click.consumed = true
        selection = click
        binding = null
        resolved = null
        presentation = presentation.newVideoRequest().copy(manual = null)
        explicitRequest = presentation.videoRequest
        return true
    }

    fun trackChanged(metadata: MediaMetadata?, newOccurrence: Boolean = false) {
        this.metadata = metadata
        // A typed upload can also arrive via a restored queue. Local isVideo
        // maps to a synthetic OMV, so never infer official status from it.
        if (metadata?.musicVideoType == MUSIC_VIDEO_TYPE_UGC && mv.originalVideo(metadata.id) == null) {
            mv.record(metadata.id, TvMv.Upload)
        }
        val next = presentation.trackChanged(metadata?.id, newOccurrence)
        if (next === presentation) return
        presentation = next
        resolved = null
        binding = null
        lyrics = null
        lyricFailed = false
    }

    fun configure(videoEnabled: Boolean, hasQueue: Boolean) {
        if (!videoEnabled) {
            val trackId = presentation.track.mediaId
            if (trackId != null) connection?.service?.removeTvVideo(trackId)
            binding = null
            resolved = null
        }
        presentation = presentation.videoPreference(videoEnabled).copy(hasQueue = hasQueue)
    }

    fun choose(content: TvContent) {
        presentation = presentation.choose(content)
    }

    fun retryLyrics() {
        lyricFailed = false
        presentation = presentation.retryLyrics()
    }

    fun retryVideo() {
        if (!isCurrent(presentation.videoRequest) || binding != null) return
        resolved = null
        presentation = presentation.newVideoRequest().copy(manual = null)
        explicitRequest = presentation.videoRequest
    }

    fun reuseFailure(request: TvContentRequest): Boolean {
        if (request == explicitRequest || request != presentation.videoRequest || !isCurrent(request)) return false
        val failed = mv.previousFailure(player?.currentMediaItem) ?: return false
        presentation = presentation.videoResult(request, failed)
        return true
    }

    private fun isCurrent(request: TvContentRequest): Boolean = request.track.mediaId != null &&
        connection != null && player != null && connection.service.playerFlow.value === player &&
        (connection.service.currentGuestMetadata()?.id ?: player.currentMediaItem?.mediaId) == request.track.mediaId

    fun lyricsResult(request: TvContentRequest, raw: String?, failed: Boolean) {
        if (request != presentation.lyricsRequest || !isCurrent(request)) return
        lyrics = tvLyricsOrNull(raw)
        lyricFailed = failed
        val availability = when {
            lyrics == null -> TvLyricsAvailability.None
            LyricsUtils.parseLyrics(lyrics.orEmpty()).any { it.text.isNotBlank() } -> TvLyricsAvailability.Synced
            else -> TvLyricsAvailability.Plain
        }
        presentation = presentation.lyricsResult(request, availability)
    }

    fun findExistingVideo(request: TvContentRequest): Boolean {
        if (request != presentation.videoRequest || !isCurrent(request)) return false
        val service = connection?.service ?: return false
        val mediaId = request.track.mediaId ?: return false
        val guest = service.currentGuestMetadata()?.id == mediaId
        val videoId = if (guest) mediaId else service.currentTvVideoId(mediaId) ?: return false
        if (!guest && mv.originalVideo(mediaId) != null && videoId != mediaId) {
            service.removeTvVideo(mediaId)
            return false
        }
        presentation = presentation.videoResult(request, TvVideoAvailability.Available)
        binding = TvVideoBinding(request, videoId, guest)
        return true
    }

    fun videoResult(request: TvContentRequest, result: TvVideoResult) {
        if (request != presentation.videoRequest || !isCurrent(request)) return
        resolved = result as? TvResolvedVideo
        val id = request.track.mediaId ?: return
        val state = result.availability()
        if (result == TvVideoResult.Unreadable) mv.record(id, TvMv.Failed)
        mv.rememberFailure(player?.currentMediaItem, state.takeIf { result !is TvResolvedVideo })
        presentation = presentation.videoResult(request, state)
    }

    fun installVideo(request: TvContentRequest) {
        if (request != presentation.videoRequest || !presentation.wantsVideo || binding != null || !isCurrent(request)) return
        val result = resolved ?: return
        val mediaId = request.track.mediaId ?: return
        if (connection?.service?.installTvVideo(mediaId, result.id, result.source, result.attempt) == true) {
            binding = TvVideoBinding(request, result.id, guest = false)
        } else {
            mv.record(mediaId, TvMv.Failed)
            mv.rememberFailure(player?.currentMediaItem, TvVideoAvailability.Failed)
            presentation = presentation.videoResult(request, TvVideoAvailability.Failed)
        }
    }

    fun replaceVideo(previous: TvVideoBinding, result: TvResolvedVideo): Boolean {
        if (previous != binding || previous.request != presentation.videoRequest || !isCurrent(previous.request)) return false
        val mediaId = previous.request.track.mediaId ?: return false
        if (connection?.service?.installTvVideo(mediaId, result.id, result.source, result.attempt) != true) return false
        val next = presentation.newVideoRequest()
        presentation = next.videoResult(next.videoRequest, TvVideoAvailability.Available)
        binding = TvVideoBinding(next.videoRequest, result.id, guest = false)
        return true
    }

    fun onVideoFrame(video: TvVideoBinding) {
        if (video != binding || !isCurrent(video.request)) return
        if (!video.guest && connection?.service?.currentTvVideoId(video.request.track.mediaId.orEmpty()) != video.id) return
        if (!video.guest) video.request.track.mediaId?.let { id ->
            // A restored binding alone cannot establish official status.
            mv.record(id, if (video.id != id) TvMv.Matched else mv.originalVideo(id) ?: TvMv.Upload)
        }
        presentation = presentation.videoResult(video.request, TvVideoAvailability.Ready)
    }

    fun onVideoFailure(video: TvVideoBinding) {
        if (video != binding || !isCurrent(video.request)) return
        if (player?.playerError?.tvAudioStop() != null) return
        binding = null
        if (!video.guest) video.request.track.mediaId?.let { mv.record(it, TvMv.Failed) }
        presentation = presentation.videoResult(video.request, TvVideoAvailability.Failed)
        if (!video.guest) {
            mv.rememberFailure(player?.currentMediaItem, TvVideoAvailability.Failed)
            connection?.service?.removeTvVideo(video.request.track.mediaId.orEmpty())
        }
    }
}

internal fun TvVideoResult.availability() = when (this) {
    TvVideoResult.NoMatch -> TvVideoAvailability.Unavailable
    TvVideoResult.LookupFailed -> TvVideoAvailability.LookupFailed
    TvVideoResult.Unreadable -> TvVideoAvailability.Failed
    is TvResolvedVideo -> TvVideoAvailability.Available
}

@Composable
internal fun rememberTvPlayerMedia(
    connection: PlayerConnection?,
    player: ExoPlayer?,
    videoEnabled: Boolean,
    hasQueue: Boolean,
    quality: VideoQuality,
    codec: VideoCodec,
    restored: TvPlayerMedia? = null,
): TvPlayerMedia {
    val mv = LocalTvMvIndex.current
    val media = remember(connection, player, mv) { restored ?: TvPlayerMedia(connection, player, mv) }
    val service = connection?.service
    DisposableEffect(media, player, service) {
        fun accept(item: MediaItem?, newOccurrence: Boolean = false) {
            media.trackChanged(service?.currentGuestMetadata() ?: item?.metadata, newOccurrence)
        }
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                if (service?.isInjectingVideoSourcePublic == true || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
                accept(item, newOccurrence = reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
            }
        }
        player?.addListener(listener)
        accept(player?.currentMediaItem)
        onDispose { player?.removeListener(listener) }
    }
    LaunchedEffect(media, videoEnabled, hasQueue) { media.configure(videoEnabled, hasQueue) }

    val presentation = media.presentation
    val lyricsRequest = presentation.lyricsRequest
    val context = LocalContext.current.applicationContext
    LaunchedEffect(media, lyricsRequest) {
        if (presentation.lyrics != TvLyricsAvailability.Unknown) return@LaunchedEffect
        val track = media.metadata ?: return@LaunchedEffect
        try {
            val helper = EntryPointAccessors.fromApplication(context, LyricsHelperEntryPoint::class.java).lyricsHelper()
            val lyrics = withContext(Dispatchers.IO) { helper.getLyrics(track, preferSynced = true) }
            media.lyricsResult(lyricsRequest, lyrics.lyrics, failed = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            media.lyricsResult(lyricsRequest, null, failed = true)
        }
    }

    val videoRequest = presentation.videoRequest
    val click = mv.selection
    LaunchedEffect(media, videoRequest, videoEnabled, click) {
        val track = media.metadata ?: return@LaunchedEffect
        if (media.selectVideo(click)) return@LaunchedEffect
        if (videoRequest != media.presentation.videoRequest) return@LaunchedEffect
        if (!videoEnabled || !presentation.videoEnabled || presentation.video != TvVideoAvailability.Unknown) return@LaunchedEffect
        if (media.findExistingVideo(videoRequest)) return@LaunchedEffect
        if (media.reuseFailure(videoRequest)) return@LaunchedEffect
        // Don't launch a second lookup for a denied song. A user-initiated
        // audio retry can still make the same occurrence ready later.
        connection?.playbackState?.first { it == Player.STATE_READY }
        if (player?.currentMediaItem?.mediaId != track.id || player.playerError != null) return@LaunchedEffect
        val video = try {
            // A typed online result is stronger evidence than a local isVideo bit.
            // Use its own stream. Never substitute another upload on failure.
            val originalVideo = track.id.takeIf { mv.originalVideo(it) != null }
            resolveTvVideo(track, quality, codec, player, knownVideoId = originalVideo) { kind ->
                if (media.presentation.videoRequest == videoRequest) mv.record(track.id, kind)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            TvVideoResult.LookupFailed
        }
        media.videoResult(videoRequest, video)
    }
    LaunchedEffect(media, videoRequest, presentation.wantsVideo) {
        media.installVideo(videoRequest)
    }

    val binding = media.binding
    val playbackState by connection?.playbackState?.collectAsState() ?: remember { mutableStateOf(Player.STATE_IDLE) }
    LaunchedEffect(media, binding) {
        if (binding == null) return@LaunchedEffect
        delay(8_000)
        if (media.presentation.video == TvVideoAvailability.Available) media.onVideoFailure(binding)
    }
    LaunchedEffect(media, binding, presentation.video, playbackState) {
        if (binding != null && presentation.video == TvVideoAvailability.Ready && playbackState == Player.STATE_BUFFERING) {
            delay(12_000)
            media.onVideoFailure(binding)
        }
    }
    return media
}

@Composable
internal fun TvVideoPicture(
    player: ExoPlayer,
    binding: TvVideoBinding,
    media: TvPlayerMedia,
    transportHeight: Dp,
) {
    var videoSize by remember(player, binding) { mutableStateOf(player.videoSize) }
    val listener = remember(player, binding, media) {
        object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }
            override fun onRenderedFirstFrame() {
                videoSize = player.videoSize
                media.onVideoFrame(binding)
            }
            override fun onPlayerError(error: PlaybackException) {
                if (error.tvAudioStop() == null) media.onVideoFailure(binding)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(Color.Black), contentAlignment = Alignment.Center) {
        val aspect = if (videoSize.width > 0 && videoSize.height > 0) {
            videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
        } else 1f
        val width = minOf(maxWidth, maxHeight * aspect)
        val height = width / aspect
        val captionBottomPadding = (transportHeight - (maxHeight - height) / 2 + 8.dp).coerceAtLeast(24.dp)
        AndroidView(
            factory = { context ->
                TextureView(context).apply {
                    isFocusable = false
                    player.addListener(listener)
                    player.setVideoTextureView(this)
                }
            },
            modifier = Modifier.size(width, height),
            onRelease = { view ->
                player.removeListener(listener)
                player.clearVideoTextureView(view)
            },
        )
        Box(Modifier.size(width, height), contentAlignment = Alignment.BottomCenter) {
            VideoCaptionOverlay(
                videoId = binding.id,
                player = player,
                bottomPadding = captionBottomPadding,
                fontSizeScale = 1.8f,
            )
        }
    }
}
