package com.auramusic.app.ui.tv

import android.view.WindowManager
import com.auramusic.app.ui.screens.findActivityOrNull
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.auramusic.app.R
import com.auramusic.app.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import com.auramusic.app.di.LyricsHelperEntryPoint
import com.auramusic.app.models.MediaMetadata
import com.auramusic.app.playback.PlayerConnection
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.*

internal const val TV_BROWSE_IDLE_MS = 25_000L
internal const val TV_SPLIT_IDLE_MS = 6_000L

// playWhenReady can stay true throughout an error, a stalled load or a suppressed audio focus.
@Composable
internal fun tvActuallyPlaying(player: Player?): Boolean {
    var playing by remember(player) { mutableStateOf(player?.isPlaying == true) }
    DisposableEffect(player) {
        val observer = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        player?.addListener(observer)
        playing = player?.isPlaying == true
        onDispose { player?.removeListener(observer) }
    }
    return playing
}

@Composable
internal fun TvPlaybackWindow(playing: Boolean): Boolean {
    val view = LocalView.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val resumed = lifecycle == Lifecycle.State.RESUMED
    val active = resumed && playing
    DisposableEffect(view, active) {
        val window = view.context.findActivityOrNull()?.window
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (active) window?.addFlags(flag) else window?.clearFlags(flag)
        view.keepScreenOn = active
        onDispose {
            window?.clearFlags(flag)
            view.keepScreenOn = false
        }
    }
    return resumed
}

// Idle browsing is presentation only. It must not resolve or replace an audio/video source.
@Composable
internal fun TvIdlePlayer(connection: PlayerConnection, track: MediaMetadata) {
    val app = LocalView.current.context.applicationContext
    var lyrics by remember(track.id) { mutableStateOf<String?>(null) }
    var position by remember(track.id) { mutableStateOf(0L) }
    LaunchedEffect(track.id) {
        try {
            lyrics = withContext(Dispatchers.IO) {
                EntryPointAccessors.fromApplication(app, LyricsHelperEntryPoint::class.java)
                    .lyricsHelper().getLyrics(track, preferSynced = true).lyrics
                    ?.takeUnless { it.isBlank() || it == LYRICS_NOT_FOUND }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            lyrics = null
        }
    }
    LaunchedEffect(connection, track.id) {
        while (isActive) {
            position = connection.player.currentPosition
            delay(250)
        }
    }
    TvQuietSplit(track, lyrics, position, connection.player.duration)
}

@Composable
internal fun TvQuietSplit(track: MediaMetadata, lyrics: String?, position: Long, duration: Long) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 32.dp)) {
            val width = (maxWidth * 0.33f).coerceAtMost(280.dp)
            val cover = minOf(width, (maxHeight - 146.dp).coerceAtLeast(48.dp))
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TvCover(track.thumbnailUrl, Modifier.align(Alignment.CenterHorizontally).size(cover))
                    TvPlayerTitle(track.title, track.artists.joinToString(", ") { it.name })
                    if (duration > 0) LinearProgressIndicator(
                        progress = { (position.toFloat() / duration).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                    )
                }
                if (lyrics != null) TvLyrics(lyrics, position, Modifier.weight(1f).fillMaxHeight())
                else Text(stringResource(R.string.lyrics_not_found))
            }
        }
    }
}
