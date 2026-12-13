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
import com.auramusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_OMV

// A local row's isVideo bit includes non-music uploads. Only the actual online
// song and the current player's verified stream are authoritative.
internal enum class TvMv { Official, Matched, Failed }

internal class TvMvIndex {
    private val states = mutableStateMapOf<String, TvMv>()
    operator fun get(id: String?) = id?.let { states[it] }

    fun record(id: String, status: TvMv) {
        if (id.isBlank()) return
        if (states.size >= 256 && id !in states) states.remove(states.keys.first())
        states[id] = status
    }

    fun observe(item: SongItem) {
        if (item.musicVideoType == MUSIC_VIDEO_TYPE_OMV && !item.isEpisode && item.id !in states) {
            record(item.id, TvMv.Official)
        }
    }
}

internal val LocalTvMvIndex = staticCompositionLocalOf { TvMvIndex() }

@Composable
internal fun tvMv(song: SongItem?): TvMv? {
    if (song == null) return null
    val index = LocalTvMvIndex.current
    if (song.musicVideoType == MUSIC_VIDEO_TYPE_OMV && !song.isEpisode) {
        SideEffect { index.observe(song) }
        return index[song.id] ?: TvMv.Official
    }
    return index[song.id]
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
    val marked = mv == TvMv.Official || mv == TvMv.Matched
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
        val label = stringResource(if (mv == TvMv.Official) R.string.tv_official_mv else R.string.tv_matched_mv)
        Text("MV", Modifier.padding(start = 5.dp).semantics { contentDescription = label }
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
