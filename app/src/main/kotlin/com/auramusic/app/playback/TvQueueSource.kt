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
    // Insert the replacement immediately after the old slot in BOTH traversal orders.
    // Removing the old slot then selects its replacement even in repeat-one or shuffle.
    val order = IntArray(timeline.windowCount + 1)
    var offset = 0
    var next = timeline.getFirstWindowIndex(true)
    repeat(timeline.windowCount) {
        order[offset++] = if (next > index) next + 1 else next
        if (next == index) order[offset++] = index + 1
        next = timeline.getNextWindowIndex(next, Player.REPEAT_MODE_OFF, true)
    }

    addMediaSource(index + 1, source)
    setShuffleOrder(DefaultShuffleOrder(order, System.currentTimeMillis()))
    removeMediaItem(index)
    // Finish all timeline mutations before the seek. Media3 dispatches timeline changes
    // first in an analytics batch, so a trailing mutation could invert the event times.
    if (wasCurrent) seekTo(index, position)
}
