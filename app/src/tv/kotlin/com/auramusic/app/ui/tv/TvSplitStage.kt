/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.auramusic.app.models.MediaMetadata

// Format once per metadata change. Position ticks and control fades only need
// these four display values, never the queue item or a player connection.
internal data class TvTrackLabel(
    val id: String,
    val title: String,
    val artists: String,
    val thumbnailUrl: String?,
)

@Composable
internal fun rememberTvTrackLabel(track: MediaMetadata): TvTrackLabel = remember(track) {
    TvTrackLabel(track.id, track.title, track.artists.joinToString(", ") { it.name }, track.thumbnailUrl)
}

@Composable
internal fun TvCenteredArt(track: TvTrackLabel, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val width = minOf(288.dp, maxWidth * 0.72f, (maxHeight - 92.dp).coerceAtLeast(96.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TvCover(track.thumbnailUrl, Modifier.size(width))
            Text(track.title, Modifier.fillMaxWidth(0.76f), style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (track.artists.isNotBlank()) Text(track.artists, Modifier.fillMaxWidth(0.76f),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// Both entries keep a fixed right viewport. The transport slot never collapses.
// The passive entry has no transport, selectable tabs or actionable progress bar.
@Composable
internal fun TvSplitStage(
    track: TvTrackLabel?,
    position: Long,
    duration: Long,
    queue: Boolean = false,
    opacity: () -> Float = { 0f },
    seek: ((Boolean) -> Unit)? = null,
    progressModifier: Modifier = Modifier,
    controls: (@Composable ColumnScope.(Dp) -> Unit)? = null,
    paneModifier: Modifier = Modifier,
    tabs: (@Composable () -> Unit)? = null,
    pane: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(vertical = 16.dp)) {
        val start = minOf(96.dp, maxWidth * 0.10f)
        val end = minOf(56.dp, maxWidth * (56f / 960f))
        val gap = minOf(72.dp, maxWidth * (72f / 960f))
        val width = minOf(280.dp, maxWidth * (280f / 960f), (maxHeight - 220.dp).coerceAtLeast(180.dp))
        val tabHeight = minOf(58.dp, maxHeight * 0.115f)
        val bottomInset = if (queue) 16.dp else minOf(84.dp, maxHeight * 0.166f)
        val scroll = rememberScrollState()
        Row(Modifier.fillMaxSize().padding(start = start, end = end), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Column(
                // Align the stack to the safe bottom edge, leaving the empty
                // transport area exactly as tall as the two real button rows.
                Modifier.width(width).align(Alignment.Bottom)
                    .verticalScroll(scroll, enabled = controls != null),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (track != null) {
                    TvCover(track.thumbnailUrl, Modifier.size(width).tvArrive(track.id, y = 5.dp))
                    TvPlayerTitle(track.title, track.artists)
                    TvPlayerProgress(
                        position, duration.coerceAtLeast(0L), seek ?: {},
                        progressModifier.focusProperties { canFocus = seek != null },
                    )
                    Column(
                        Modifier.fillMaxWidth().height(78.dp).tvChrome(opacity),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CompositionLocalProvider(
                            androidx.compose.material3.LocalMinimumInteractiveComponentSize provides Dp.Unspecified,
                        ) { controls?.invoke(this, width) }
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight().then(paneModifier)) {
                Box(Modifier.height(tabHeight).fillMaxWidth().tvChrome(opacity)) { tabs?.invoke() }
                Column(
                    Modifier.fillMaxWidth().weight(1f).padding(bottom = bottomInset),
                    verticalArrangement = Arrangement.spacedBy(TvSpacing.gap),
                    content = pane,
                )
            }
        }
    }
}

internal fun Modifier.tvChrome(opacity: () -> Float): Modifier = graphicsLayer {
    alpha = opacity()
    translationY = (1f - alpha) * 6.dp.toPx()
}
