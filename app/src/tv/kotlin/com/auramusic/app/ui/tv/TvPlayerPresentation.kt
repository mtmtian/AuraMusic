/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

internal enum class TvContent { Video, Lyrics, Cover, Queue, Empty }
internal enum class TvVideoAvailability { Unknown, Available, Ready, Unavailable, Failed, LookupFailed }
internal enum class TvLyricsAvailability { Unknown, Synced, Plain, None }

internal data class TvTrackRequest(val mediaId: String?, val generation: Long)
internal data class TvContentRequest(val track: TvTrackRequest, val generation: Int)

/** A user override belongs to one queue occurrence, not just a media id. */
internal data class TvPlayerFullscreenState(
    val track: TvTrackRequest,
    val manualFullscreen: Boolean = false,
    val splitLocked: Boolean = false,
) {
    fun enter() = copy(manualFullscreen = true, splitLocked = false)
    fun exit() = copy(manualFullscreen = false, splitLocked = true)
    fun choose(content: TvContent) = when (content) {
        TvContent.Queue -> exit()
        TvContent.Lyrics, TvContent.Cover -> enter()
        TvContent.Video -> TvPlayerFullscreenState(track)
        else -> this
    }

    fun visible(
        presentation: TvPlayerPresentation,
        userBrowsing: Boolean = false,
        changingQuality: Boolean = false,
    ): Boolean {
        if (presentation.track != track || track.mediaId == null) return false
        if (manualFullscreen) return true
        if (splitLocked || presentation.manual == TvContent.Queue) return false
        if (userBrowsing && presentation.manual == null) return false
        if (changingQuality && presentation.wantsVideo) return true
        return when (presentation.content) {
            TvContent.Video -> true
            TvContent.Cover -> !presentation.resolvingCover
            TvContent.Lyrics -> presentation.manual == TvContent.Lyrics || !presentation.videoEnabled ||
                presentation.video == TvVideoAvailability.Unavailable || presentation.videoFailed
            else -> false
        }
    }
}

internal data class TvPlayerPresentation(
    val track: TvTrackRequest = TvTrackRequest(null, 0),
    val video: TvVideoAvailability = TvVideoAvailability.Unknown,
    val lyrics: TvLyricsAvailability = TvLyricsAvailability.Unknown,
    val videoEnabled: Boolean = true,
    val hasQueue: Boolean = false,
    val manual: TvContent? = null,
    val videoGeneration: Int = 0,
    val lyricsGeneration: Int = 0,
) {
    val videoRequest get() = TvContentRequest(track, videoGeneration)
    val videoFailed get() = video == TvVideoAvailability.Failed || video == TvVideoAvailability.LookupFailed
    val lyricsRequest get() = TvContentRequest(track, lyricsGeneration)
    val hasLyrics get() = lyrics == TvLyricsAvailability.Synced || lyrics == TvLyricsAvailability.Plain
    val resolvingCover get() = content == TvContent.Cover && manual != TvContent.Cover &&
        (lyrics == TvLyricsAvailability.Unknown || videoEnabled &&
            (video == TvVideoAvailability.Unknown || video == TvVideoAvailability.Available))
    val canChooseVideo get() = track.mediaId != null && videoEnabled &&
        (video == TvVideoAvailability.Available || video == TvVideoAvailability.Ready)
    val wantsVideo get() = canChooseVideo && (manual == null || manual == TvContent.Video)

    val content: TvContent
        get() = when {
            track.mediaId == null -> if (hasQueue) TvContent.Queue else TvContent.Empty
            wantsVideo && video == TvVideoAvailability.Ready -> TvContent.Video
            manual == TvContent.Queue -> TvContent.Queue
            hasLyrics && manual != TvContent.Cover -> TvContent.Lyrics
            else -> TvContent.Cover
        }

    fun trackChanged(mediaId: String?, newOccurrence: Boolean = false): TvPlayerPresentation =
        if (mediaId == track.mediaId && !newOccurrence) this
        else TvPlayerPresentation(TvTrackRequest(mediaId, track.generation + 1), videoEnabled = videoEnabled, hasQueue = hasQueue)

    fun videoPreference(enabled: Boolean): TvPlayerPresentation =
        if (enabled == videoEnabled) this
        else newVideoRequest().copy(videoEnabled = enabled)

    fun newVideoRequest(): TvPlayerPresentation = copy(
        video = TvVideoAvailability.Unknown,
        videoGeneration = videoGeneration + 1,
    )

    fun retryLyrics(): TvPlayerPresentation = copy(
        manual = manual?.takeUnless { it == TvContent.Cover },
        lyrics = TvLyricsAvailability.Unknown,
        lyricsGeneration = lyricsGeneration + 1,
    )

    fun videoResult(request: TvContentRequest, result: TvVideoAvailability): TvPlayerPresentation {
        if (request != videoRequest || track.mediaId == null || !videoEnabled) return this
        val allowed = when (video) {
            TvVideoAvailability.Unknown -> result != TvVideoAvailability.Unknown && result != TvVideoAvailability.Ready
            TvVideoAvailability.Available -> result == TvVideoAvailability.Ready || result == TvVideoAvailability.Failed
            TvVideoAvailability.Ready -> result == TvVideoAvailability.Failed
            TvVideoAvailability.Unavailable, TvVideoAvailability.Failed, TvVideoAvailability.LookupFailed -> false
        }
        return if (allowed) copy(video = result) else this
    }

    fun lyricsResult(request: TvContentRequest, result: TvLyricsAvailability): TvPlayerPresentation =
        if (request != lyricsRequest || track.mediaId == null || lyrics != TvLyricsAvailability.Unknown) this
        else copy(lyrics = result)

    fun choose(content: TvContent): TvPlayerPresentation {
        val available = when (content) {
            TvContent.Video -> canChooseVideo
            TvContent.Lyrics -> track.mediaId != null && hasLyrics
            TvContent.Cover -> track.mediaId != null && !hasLyrics
            TvContent.Queue -> track.mediaId != null || hasQueue
            TvContent.Empty -> false
        }
        return if (available) copy(manual = content) else this
    }
}

internal data class TvMusicRecording(val title: String, val artistIds: List<String?>, val seconds: Int) {
    fun matches(candidate: TvMusicRecording): Boolean =
        title.isNotBlank() && title.trim().equals(candidate.title.trim(), ignoreCase = true) &&
            artistIds.isNotEmpty() && artistIds.none { it.isNullOrBlank() } &&
            artistIds.toSet() == candidate.artistIds.toSet() && seconds > 0 &&
            seconds == candidate.seconds
}
