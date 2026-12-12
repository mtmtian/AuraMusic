/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.playback

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder

/** Attach or retire a picture without replacing the playlist or restarting the music. */
internal fun ExoPlayer.swapTvSource(index: Int, source: MediaSource) {
    val wasCurrent = currentMediaItemIndex == index
    val position = currentPosition
    val timeline = currentTimeline
    val order = IntArray(timeline.windowCount)
    var next = timeline.getFirstWindowIndex(true)
    for (i in order.indices) {
        order[i] = next
        next = timeline.getNextWindowIndex(next, Player.REPEAT_MODE_OFF, true)
    }

    addMediaSource(index + 1, source)
    // Removing first could advance to a different song in shuffle mode.
    if (wasCurrent) seekTo(index + 1, position)
    removeMediaItem(index)
    if (order.size == mediaItemCount) setShuffleOrder(DefaultShuffleOrder(order, System.currentTimeMillis()))
}
