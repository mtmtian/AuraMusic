/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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

// Both entries keep a fixed right viewport. The transport slot never collapses.
// The passive entry has no transport, selectable tabs or actionable progress bar.
@Composable
internal fun TvSplitStage(
    track: TvTrackLabel?,
    position: Long,
    duration: Long,
    opacity: () -> Float = { 0f },
    seek: ((Boolean) -> Unit)? = null,
    progressModifier: Modifier = Modifier,
    controls: (@Composable ColumnScope.(Dp) -> Unit)? = null,
    paneModifier: Modifier = Modifier,
    tabs: (@Composable () -> Unit)? = null,
    pane: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 16.dp)) {
        val width = minOf(256.dp, maxWidth * 0.31f, (maxHeight - 220.dp).coerceAtLeast(180.dp))
        val scroll = rememberScrollState()
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(56.dp)) {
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
                        Modifier.fillMaxWidth().heightIn(min = 42.dp + 4.dp + 31.dp).tvChrome(opacity),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) { controls?.invoke(this, width) }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight().then(paneModifier)) {
                Box(Modifier.height(48.dp).fillMaxWidth().tvChrome(opacity)) { tabs?.invoke() }
                Column(
                    Modifier.fillMaxWidth().weight(1f).padding(bottom = 32.dp),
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
