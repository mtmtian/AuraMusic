/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Timeline
import com.auramusic.app.R
import com.auramusic.app.playback.PlayerConnection
import com.auramusic.app.video.VideoPlaybackManager

internal fun VideoPlaybackManager.UiState.tvQueue() = queue.ifEmpty {
    session?.let {
        listOf(
            VideoPlaybackManager.RecommendationItem(
                videoId = it.videoId,
                title = it.title,
                channelName = it.channelName,
                channelId = it.channelId,
                thumbnail = it.videoThumbnail ?: it.channelThumbnail,
                durationText = null,
            ),
        )
    }.orEmpty()
}

@Composable
internal fun TvBrowseQueue(
    player: PlayerConnection,
    audio: List<Timeline.Window>,
    video: List<VideoPlaybackManager.RecommendationItem>,
    currentVideoId: String?,
    onClose: () -> Unit,
) {
    val navigator = LocalTvNavigator.current
    fun play(current: Boolean, change: () -> Boolean) {
        val pause = current && player.isPlaying.value
        when {
            pause -> player.togglePlayPause()
            current -> TvPlayback.resumeSelected(player)
            !change() -> return
        }
        if (!pause) {
            onClose()
            navigator.navigate(TvDestination.Player)
        }
    }
    val currentAudioIndex by player.currentWindowIndex.collectAsState()
    val currentIndex = if (video.isEmpty()) currentAudioIndex else video.indexOfFirst { it.videoId == currentVideoId }
    val listState = rememberLazyListState((currentIndex - 1).coerceAtLeast(0))
    val closeFocus = androidx.compose.runtime.remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepProjectorDialogImmersive()
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            Column(
                Modifier.fillMaxHeight().widthIn(max = 330.dp).fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.queue), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    TvPrimaryButton(stringResource(R.string.close), focusRequester = closeFocus, onClick = onClose)
                }
                LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (video.isNotEmpty()) {
                        items(video, key = { it.videoId }) { item ->
                            TvVideoQueueItem(item, item.videoId == currentVideoId, onClick = {
                                play(item.videoId == currentVideoId) { VideoPlaybackManager.playFromQueue(item); true }
                            })
                        }
                    } else {
                        items(audio) { window ->
                            val isCurrent = audio.getOrNull(currentAudioIndex)?.uid == window.uid
                            TvQueueItem(window, isCurrent, onClick = {
                                play(isCurrent) { player.player.seekToTvQueueWindow(window.uid) }
                            })
                        }
                    }
                }
            }
        }
        LaunchedEffect(Unit) { closeFocus.requestFocus() }
    }
}
