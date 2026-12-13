/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.auramusic.app.R

internal fun Player.seekWithinTvItem(forward: Boolean) {
    if (!isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) || !isCurrentMediaItemSeekable) return
    val position = currentPosition
    val target = tvSeekPosition(position, duration, forward) ?: return
    if (target != position) seekTo(target)
}

internal fun Player.seekToTvQueueWindow(uid: Any): Boolean {
    if (!isCommandAvailable(Player.COMMAND_SEEK_TO_MEDIA_ITEM) ||
        !isCommandAvailable(Player.COMMAND_PLAY_PAUSE)) return false
    val timeline = currentTimeline
    val window = Timeline.Window()
    val index = (0 until timeline.windowCount).firstOrNull { timeline.getWindow(it, window).uid == uid }
        ?: return false
    seekToDefaultPosition(index)
    if (currentMediaItemIndex != index) return false
    if (playbackState == Player.STATE_IDLE) prepare()
    play()
    return true
}

@Composable
internal fun TvSeekBar(
    progress: Float,
    onSeek: (forward: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onFocused: (Boolean) -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val description = stringResource(R.string.tv_playback_position)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(19.dp)
            .onFocusChanged {
                focused = it.isFocused
                onFocused(it.isFocused)
            }
            .onPreviewKeyEvent { event ->
                if (event.key != Key.DirectionLeft && event.key != Key.DirectionRight) {
                    return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) onSeek(event.key == Key.DirectionRight)
                true
            }
            .semantics { contentDescription = description }
            .focusable()
            .border(1.dp, if (focused) MaterialTheme.colorScheme.onSurface else Color.Transparent, RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            gapSize = 0.dp,
            drawStopIndicator = {},
            modifier = Modifier.fillMaxWidth().height(3.dp),
        )
    }
}
