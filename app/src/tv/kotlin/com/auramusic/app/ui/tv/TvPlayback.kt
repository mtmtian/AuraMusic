/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import android.content.Context
import androidx.media3.common.Player
import com.auramusic.app.constants.VideoCodec
import com.auramusic.app.constants.VideoModeEnabledKey
import com.auramusic.app.constants.VideoQuality
import com.auramusic.app.db.entities.Song
import com.auramusic.app.models.MediaMetadata
import com.auramusic.app.models.toMediaMetadata
import com.auramusic.app.playback.PlayerConnection
import com.auramusic.app.playback.queues.YouTubeQueue
import com.auramusic.app.utils.AuraPlayerUtils
import com.auramusic.app.utils.TvEvidence
import com.auramusic.app.utils.TvEvidence.Stage
import com.auramusic.app.utils.dataStore
import com.auramusic.app.utils.get
import com.auramusic.app.video.VideoPlaybackManager
import com.auramusic.auravideo.AuraVideo.VideoStreamSource
import com.auramusic.innertube.YouTube
import com.auramusic.innertube.models.EpisodeItem
import com.auramusic.innertube.models.SongItem
import com.auramusic.innertube.models.WatchEndpoint
import com.auramusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_ATV
import com.auramusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_OMV
import com.auramusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_UGC
import com.auramusic.innertube.models.YTItem
import kotlinx.coroutines.withTimeoutOrNull

internal fun YTItem.channelLabel() = when (this) {
    is SongItem -> artists.joinToString(", ") { it.name }
    is EpisodeItem -> author?.name.orEmpty()
    else -> ""
}

object TvPlayback {
    fun playYtItem(
        context: Context,
        playerConnection: PlayerConnection?,
        navigator: TvNavigator?,
        item: YTItem,
    ) {
        when (item) {
            is SongItem -> playVideoOrSong(context, playerConnection, navigator, item)
            is EpisodeItem -> {
                if (context.dataStore.get(VideoModeEnabledKey, true)) {
                    val sameSession = VideoPlaybackManager.uiState.value.session?.videoId == item.id
                    if (sameSession && playerConnection?.guestVideoActive?.value == true) {
                        resumeSelected(playerConnection)
                    } else {
                        playerConnection?.player?.pause()
                        VideoPlaybackManager.playWithDetails(context, item.id, item.title, item.author?.name.orEmpty())
                    }
                    navigator?.navigate(TvDestination.Player, item)
                } else if (!openCurrent(playerConnection, navigator, item.id) && playerConnection != null) {
                    playerConnection.playQueue(YouTubeQueue(WatchEndpoint(videoId = item.id), item.toMediaMetadata()))
                    navigator?.navigate(TvDestination.Player)
                }
            }
            else -> return
        }
    }

    fun playVideoOrSong(
        context: Context,
        playerConnection: PlayerConnection?,
        navigator: TvNavigator?,
        item: SongItem,
        videoShelf: Boolean = false,
        withRadio: Boolean = false,
    ) {
        if (playerConnection == null || item.id.isBlank()) return
        // Use the same evidence as the TV badge. A missing album alone says nothing.
        if (item.tvVideoKind(videoShelf) != null && context.dataStore.get(VideoModeEnabledKey, true)) {
            if (playerConnection.guestVideoActive.value &&
                VideoPlaybackManager.uiState.value.session?.videoId == item.id
            ) {
                resumeSelected(playerConnection)
            } else {
                playerConnection.player.pause()
                VideoPlaybackManager.playWithDetails(context, item.id, item.title, item.channelLabel())
                if (withRadio) VideoPlaybackManager.startRadio(item.id)
            }
            navigator?.navigateVideo(item)
            return
        }
        if (openCurrent(playerConnection, navigator, item.id)) return
        playerConnection.playQueue(YouTubeQueue(WatchEndpoint(videoId = item.id), item.toMediaMetadata()))
        navigator?.navigate(TvDestination.Player)
    }

    fun playLibrarySong(
        playerConnection: PlayerConnection?,
        navigator: TvNavigator?,
        song: Song,
    ) {
        if (openCurrent(playerConnection, navigator, song.id)) return
        playerConnection?.playQueue(YouTubeQueue.radio(song.toMediaMetadata()))
        if (playerConnection != null) navigator?.navigate(TvDestination.Player)
    }

    internal fun openCurrent(player: PlayerConnection?, navigator: TvNavigator?, id: String): Boolean {
        if (navigator == null || player == null) return false
        val activeId = if (player.guestVideoActive.value) VideoPlaybackManager.uiState.value.session?.videoId
        else player.mediaMetadata.value?.id
        if (id != activeId) return false
        resumeSelected(player)
        navigator.navigate(TvDestination.Player)
        return true
    }

    internal fun matchesGuest(target: String, mediaId: String?) =
        mediaId == target || mediaId == "${target}_v" || mediaId == "${target}_a"

    internal fun resumeSelected(player: PlayerConnection) {
        if (player.guestVideoActive.value) {
            val state = VideoPlaybackManager.uiState.value
            val target = state.session ?: return
            if (!matchesGuest(target.videoId, player.player.currentMediaItem?.mediaId) || state.error != null) {
                if (state.isBuffering && state.error == null) return
                // A failed guest load may leave the previous source installed. The shared
                // manager reuses any non-idle source on same-session retries.
                player.player.stop()
                VideoPlaybackManager.playWithDetails(
                    player.service, target.videoId, target.title, target.channelName,
                    target.channelId, target.channelThumbnail, queueOnStart = state.queue,
                )
                return
            }
        }
        if (player.player.playbackState == Player.STATE_ENDED) {
            player.player.seekToDefaultPosition()
        }
        player.play()
    }

    internal fun skip(player: PlayerConnection, forward: Boolean) {
        if (!player.guestVideoActive.value) {
            if (forward) player.seekToNext() else player.seekToPrevious()
            return
        }
        val state = VideoPlaybackManager.uiState.value
        val queue = state.tvQueue()
        val index = queue.indexOfFirst { it.videoId == state.session?.videoId }
        val target = tvManualQueueIndex(index, queue.size, forward, player.player.repeatMode == Player.REPEAT_MODE_ALL)
        if (target != null) VideoPlaybackManager.playFromQueue(queue[target])
    }
}

internal sealed interface TvVideoResult {
    data object NoMatch : TvVideoResult
    data object LookupFailed : TvVideoResult
    data object Unreadable : TvVideoResult
}

internal data class TvResolvedVideo(val id: String, val source: VideoStreamSource, val attempt: Int) : TvVideoResult

internal suspend fun resolveTvVideo(
    track: MediaMetadata,
    quality: VideoQuality,
    codec: VideoCodec,
    player: Player?,
    knownVideoId: String? = null,
    onOriginal: (TvMv) -> Unit = {},
): TvVideoResult {
    val attempt = TvEvidence.next()
    var candidate = false
    val result = withTimeoutOrNull(12_000L) {
        val videoId = findTvMusicVideo(track, knownVideoId, onOriginal)
            ?: return@withTimeoutOrNull TvVideoResult.NoMatch
        candidate = true
        TvEvidence.video(attempt, videoId == track.id)
        AuraPlayerUtils.getVideoStreamSource(videoId, quality, codec, requireMatchingId = true, attempt = attempt)
            .fold({ TvResolvedVideo(videoId, it, attempt) }, { TvVideoResult.Unreadable })
    }
    TvEvidence.event(attempt, when {
        result == null -> Stage.VIDEO_TIMEOUT
        result !is TvResolvedVideo -> Stage.VIDEO_UNAVAILABLE
        else -> Stage.VIDEO_READY
    })
    if (result !is TvResolvedVideo && player != null) TvEvidence.snapshot(attempt, Stage.NO_SWAP, player)
    return result ?: if (candidate) TvVideoResult.Unreadable else TvVideoResult.LookupFailed
}

internal suspend fun findTvMusicVideo(
    track: MediaMetadata,
    knownVideoId: String?,
    onOriginal: (TvMv) -> Unit,
    typeOf: suspend (String) -> String? = { id ->
        val response = YouTube.tvPlayer(id, null, null)
        check(response.playabilityStatus.status == "OK" && response.videoDetails?.videoId == id)
        response.videoDetails?.musicVideoType
    },
    search: suspend (String) -> List<SongItem> = { query ->
        YouTube.search(query, YouTube.SearchFilter.FILTER_VIDEO).getOrThrow().items.filterIsInstance<SongItem>()
    },
): String? {
    if (knownVideoId != null && (knownVideoId != track.id || track.musicVideoType != MUSIC_VIDEO_TYPE_ATV)) return knownVideoId
    // Local and restored rows can carry a synthetic OMV flag for any video.
    // An actual upload must never go through a title search for a different MV.
    if (track.musicVideoType != MUSIC_VIDEO_TYPE_ATV) {
        val kind = when (typeOf(track.id)) {
            MUSIC_VIDEO_TYPE_OMV -> TvMv.Official
            MUSIC_VIDEO_TYPE_UGC -> TvMv.Upload
            else -> null
        }
        if (kind != null) {
            onOriginal(kind)
            return track.id
        }
        if (track.isVideoSong) return null
    }

    val recording = TvMusicRecording(track.title, track.artists.map { it.id }, track.duration)
    if (recording.artistIds.isEmpty() || recording.artistIds.any { it.isNullOrBlank() } || recording.seconds <= 0) return null

    val query = "${track.title} ${track.artists.joinToString(" ") { it.name }}"
    val candidate = search(query)
        .filter { it.musicVideoType == MUSIC_VIDEO_TYPE_OMV && !it.isEpisode && it.id != track.id }
        .filter { recording.matches(TvMusicRecording(it.title, it.artists.map { artist -> artist.id }, it.duration ?: -1)) }
        .distinctBy { it.id }
        .singleOrNull()
        ?: return null
    return candidate.id.takeIf { typeOf(it) == MUSIC_VIDEO_TYPE_OMV }
}
