package com.auramusic.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.auramusic.app.R
import com.auramusic.app.models.MediaMetadata
import com.auramusic.innertube.models.SongItem
import com.auramusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_ATV
import com.auramusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_OMV
import com.auramusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_UGC

// A local row's isVideo bit includes non-music uploads. Only the actual online
// song and the current player's verified stream are authoritative.
internal enum class TvMv { Official, Upload, Matched, Failed }

internal fun SongItem.tvVideoKind(videoShelf: Boolean): TvMv? = when {
    isEpisode || musicVideoType == MUSIC_VIDEO_TYPE_ATV -> null
    musicVideoType == MUSIC_VIDEO_TYPE_OMV -> TvMv.Official
    videoShelf || musicVideoType == MUSIC_VIDEO_TYPE_UGC -> TvMv.Upload
    else -> null
}

// Two clicks on the same item are distinct requests. Badge updates aren't clicks.
internal class TvVideoSelection(val id: String) {
    var consumed = false
}

internal class TvMvIndex {
    // The queue can refresh the selected item's metadata. A failed load must
    // retain the original selection for retry, independently of the badge.
    private data class Entry(val status: TvMv, val original: TvMv?)
    private val states = mutableStateMapOf<String, Entry>()
    // Reopening the player for the same queue item isn't a new attempt.
    private var failedItem: Any? = null
    private var failedState: TvVideoAvailability? = null
    fun rememberFailure(item: Any?, state: TvVideoAvailability?) {
        failedItem = item
        failedState = state
    }
    fun previousFailure(item: Any?) = failedState.takeIf { item != null && item === failedItem }
    var selection by mutableStateOf<TvVideoSelection?>(null)
        private set
    operator fun get(id: String?) = id?.let { states[it]?.status }
    fun originalVideo(id: String) = states[id]?.original

    fun select(item: SongItem, videoShelf: Boolean) {
        val kind = item.tvVideoKind(videoShelf) ?: run {
            selection = null
            return
        }
        if (item.id.isBlank()) return
        record(item.id, kind)
        selection = TvVideoSelection(item.id)
    }

    fun record(id: String, status: TvMv) {
        if (id.isBlank()) return
        if (states.size >= 256 && id !in states) states.remove(states.keys.first())
        val original = when (status) {
            TvMv.Official, TvMv.Upload -> status
            TvMv.Failed -> originalVideo(id)
            TvMv.Matched -> if (originalVideo(id) != null) return else null
        }
        states[id] = Entry(status, original)
    }

    fun observe(item: SongItem) {
        if (item.musicVideoType == MUSIC_VIDEO_TYPE_OMV && !item.isEpisode && item.id !in states) {
            record(item.id, TvMv.Official)
        }
    }
}

internal val LocalTvMvIndex = staticCompositionLocalOf { TvMvIndex() }

@Composable
internal fun tvMv(song: SongItem?, videoShelf: Boolean = false): TvMv? {
    if (song == null) return null
    val index = LocalTvMvIndex.current
    if (song.musicVideoType == MUSIC_VIDEO_TYPE_OMV && !song.isEpisode) {
        SideEffect { index.observe(song) }
        return index[song.id] ?: TvMv.Official
    }
    return index[song.id] ?: song.tvVideoKind(videoShelf)
}

@Composable
internal fun TvSongTitle(
    title: String,
    mv: TvMv?,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    lines: Int = 1,
    center: Boolean = false,
    marquee: Modifier = Modifier,
) {
    val marked = mv == TvMv.Official || mv == TvMv.Matched || mv == TvMv.Upload
    if (!marked) {
        Text(title, modifier.then(marquee), color = color, style = style, maxLines = lines,
            overflow = TextOverflow.Ellipsis, textAlign = if (center) TextAlign.Center else TextAlign.Start)
        return
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (center) Arrangement.Center else Arrangement.Start) {
        Text(title, Modifier.weight(1f, fill = false).then(marquee),
            color = color, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis,
            textAlign = if (center) TextAlign.Center else TextAlign.Start)
        val label = stringResource(when (mv) {
            TvMv.Official -> R.string.tv_official_mv
            TvMv.Upload -> R.string.tv_video
            else -> R.string.tv_matched_mv
        })
        Text(if (mv == TvMv.Upload) label else "MV", Modifier.padding(start = 5.dp).semantics { contentDescription = label }
                .border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(3.dp)).padding(horizontal = 3.dp),
                color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private val channelId = Regex("UC[0-9A-Za-z_-]{22}")

internal fun MediaMetadata.Artist.destination(): TvDestination =
    id?.takeIf(channelId::matches)?.let { TvDestination.Artist(it) } ?: TvDestination.ArtistSearch(name.trim())

internal fun tvCredits(artists: List<MediaMetadata.Artist>) =
    artists.filter { it.name.isNotBlank() }.distinctBy { it.destination() }

internal data class TvArtistReturn(
    val window: Any,
    val media: TvPlayerMedia,
    val mode: TvPlayerFullscreenState,
)

@Composable
internal fun TvArtistLine(text: String, color: Color, modifier: Modifier = Modifier, center: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    Text(text, Modifier.onFocusChanged { focused = it.hasFocus }.then(modifier)
        .background(if (focused) tvFocusSurface else Color.Transparent, TvShape.control),
        color = if (focused) tvFocusContent else color,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = if (center) TextAlign.Center else TextAlign.Start,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun TvArtistPicker(
    artists: List<MediaMetadata.Artist>,
    onSelect: (MediaMetadata.Artist) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        KeepProjectorDialogImmersive()
        Surface(shape = TvShape.panel, color = MaterialTheme.colorScheme.surface) {
            val first = remember { FocusRequester() }
            LazyColumn(Modifier.width(320.dp).heightIn(max = 360.dp).padding(16.dp)) {
                item { Text(stringResource(R.string.artists), style = MaterialTheme.typography.titleMedium) }
                itemsIndexed(artists) { index, artist ->
                    TvSecondaryButton(artist.name, Modifier.fillMaxWidth().then(
                        if (index == 0) Modifier.focusRequester(first) else Modifier,
                    )) { onSelect(artist) }
                }
            }
            LaunchedEffect(Unit) { withFrameNanos { }; first.requestFocus() }
        }
    }
}
