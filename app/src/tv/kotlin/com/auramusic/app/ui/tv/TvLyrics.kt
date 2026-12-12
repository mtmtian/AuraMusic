/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.auramusic.app.lyrics.LyricsUtils
import kotlinx.coroutines.launch

internal enum class TvPlayerPanel { Media, Queue }

internal fun tvPlayerPanel(
    choice: TvPlayerPanel?,
    prefersMedia: Boolean,
    hasMedia: Boolean,
): TvPlayerPanel =
    if (hasMedia && (choice == TvPlayerPanel.Media || choice == null && prefersMedia)) TvPlayerPanel.Media
    else TvPlayerPanel.Queue

@Composable
internal fun TvLyrics(
    lyrics: String,
    positionMs: Long,
    modifier: Modifier = Modifier,
    full: Boolean = false,
    tabsFocus: FocusRequester = FocusRequester.Default,
) {
    val timed = remember(lyrics) { LyricsUtils.parseLyrics(lyrics).filter { it.text.isNotBlank() }.sortedBy { it.time } }
    val lines = remember(lyrics, timed) {
        timed.map { it.text }.ifEmpty { lyrics.lines().filter(String::isNotBlank) }
    }
    val active = if (timed.isEmpty()) -1 else timed.indexOfLast { it.time <= positionMs }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    LaunchedEffect(lyrics, active) {
        if (timed.isNotEmpty()) state.scrollToItem((active - 2).coerceAtLeast(0))
    }
    val scrollModifier = if (timed.isEmpty() && tabsFocus != FocusRequester.Default) {
        Modifier.focusProperties { up = tabsFocus }.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) false
            else when (event.key) {
                Key.DirectionDown -> {
                    scope.launch { state.scrollToItem((state.firstVisibleItemIndex + 3).coerceAtMost(lines.lastIndex)) }
                    true
                }
                Key.DirectionUp -> {
                    if (state.firstVisibleItemIndex == 0) focusManager.moveFocus(FocusDirection.Up)
                    else scope.launch { state.scrollToItem((state.firstVisibleItemIndex - 3).coerceAtLeast(0)) }
                    true
                }
                else -> false
            }
        }.focusable()
    } else Modifier
    LazyColumn(
        modifier.then(scrollModifier).drawWithContent {
            // A wrapped lyric is one line for highlighting and clipping. Keep the
            // complete line above the transport when its viewport contracts.
            val height = size.height
            val complete = state.layoutInfo.visibleItemsInfo.filter {
                it.offset >= 0 && it.offset + it.size <= height
            }
            val first = complete.firstOrNull() ?: return@drawWithContent
            val last = complete.last()
            clipRect(top = first.offset.toFloat(), bottom = (last.offset + last.size).toFloat()) {
                this@drawWithContent.drawContent()
            }
        },
        state = state,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(lines) { index, line ->
            val current = index == active
            val base = MaterialTheme.typography.headlineMedium
            Text(
                line, Modifier.fillMaxWidth(),
                style = base.copy(
                    fontSize = base.fontSize * if (current) (if (full) 1.73f else 1.55f) else (if (full) 1.16f else 1.05f),
                    lineHeight = base.lineHeight * if (current) 1.6f else 1.2f,
                ),
                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                color = if (current) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
