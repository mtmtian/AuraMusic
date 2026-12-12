/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.animation.core.tween
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.auramusic.app.lyrics.LyricsUtils
import kotlinx.coroutines.launch

@Composable
internal fun TvLyrics(
    lyrics: String,
    positionMs: Long,
    modifier: Modifier = Modifier,
    full: Boolean = false,
    tabsFocus: FocusRequester = FocusRequester.Default,
) {
    key(lyrics) {
        TvLyricLines(lyrics, positionMs, modifier, full, tabsFocus, rememberLazyListState())
    }
}

@Composable
internal fun TvLyricLines(
    lyrics: String,
    positionMs: Long,
    modifier: Modifier,
    full: Boolean,
    tabsFocus: FocusRequester,
    state: LazyListState,
) {
    val timed = remember(lyrics) { LyricsUtils.parseLyrics(lyrics).filter { it.text.isNotBlank() }.sortedBy { it.time } }
    val lines = remember(lyrics, timed) {
        timed.map { it.text }.ifEmpty { lyrics.lines().filter(String::isNotBlank) }
    }
    val active = if (timed.isEmpty()) -1 else timed.indexOfLast { it.time <= positionMs }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val base = MaterialTheme.typography.headlineMedium
    val lyricStyle = base.copy(
        fontSize = base.fontSize * if (full) (38f / 22f) else (34f / 22f),
        lineHeight = base.lineHeight * if (full) (48f / 26f) else (42f / 26f),
        fontFamily = TvManrope,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Left,
    )
    val spacing = 10.dp
    val scrollStep = with(LocalDensity.current) { (lyricStyle.lineHeight.toPx() + spacing.toPx()) * 3 }
    // Recheck the current line when the transport reappears over the lower part of the screen.
    val viewportHeight by remember(state) { derivedStateOf { state.layoutInfo.viewportSize.height } }
    LaunchedEffect(state, active, viewportHeight) {
        if (timed.isEmpty() || viewportHeight <= 0) return@LaunchedEffect
        val target = active.coerceAtLeast(0)
        withFrameNanos { }
        if (state.layoutInfo.visibleItemsInfo.none { it.index == target }) {
            // A seek may cross hundreds of lines. Measure the target before centering it.
            state.scrollToItem(target)
        }
        val viewport = state.layoutInfo
        val item = viewport.visibleItemsInfo.firstOrNull { it.index == target } ?: return@LaunchedEffect
        val delta = tvLyricOffset(item.offset, item.size, viewport.viewportStartOffset, viewport.viewportEndOffset)
        if (kotlin.math.abs(delta) > 1) state.animateScrollBy(delta.toFloat(), tween(280))
    }
    val scrollModifier = if (lines.isNotEmpty() && timed.isEmpty() && tabsFocus != FocusRequester.Default) {
        Modifier.focusProperties { up = tabsFocus }.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) false
            else when (event.key) {
                Key.DirectionDown -> {
                    scope.launch { state.scrollBy(scrollStep) }
                    true
                }
                Key.DirectionUp -> {
                    if (!state.canScrollBackward) focusManager.moveFocus(FocusDirection.Up)
                    else scope.launch { state.scrollBy(-scrollStep) }
                    true
                }
                else -> false
            }
        }.focusable()
    } else Modifier
    val palette = MaterialTheme.colorScheme
    val quiet = lerp(palette.onBackground, palette.background, 0.36f)
    LazyColumn(
        modifier.then(scrollModifier),
        state = state,
        contentPadding = PaddingValues(vertical = with(LocalDensity.current) {
            if (timed.isEmpty()) 0.dp else (viewportHeight / 2).toDp()
        }),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        itemsIndexed(lines) { index, line ->
            val text = remember(line) { tvLyricText(line) }
            var layout by remember(line) { mutableStateOf<TextLayoutResult?>(null) }
            Text(
                text,
                Modifier.fillMaxWidth().drawWithContent {
                    val measured = layout ?: return@drawWithContent
                    val viewport = state.layoutInfo
                    val item = viewport.visibleItemsInfo.firstOrNull { it.index == index } ?: return@drawWithContent
                    val top = (viewport.viewportStartOffset - item.offset).coerceAtLeast(0).toFloat()
                    val bottom = (viewport.viewportEndOffset - item.offset).coerceAtMost(item.size).toFloat()
                    if (top == 0f && bottom == item.size.toFloat()) {
                        drawContent()
                        return@drawWithContent
                    }
                    // Keep complete wrapped rows at both edges, even for a line taller than the viewport.
                    val firstRow = measured.getLineForVerticalPosition(top)
                    val lastRow = measured.getLineForVerticalPosition(bottom)
                    val firstTop = measured.getLineTop(firstRow)
                    val lastBottom = measured.getLineBottom(lastRow)
                    val clipTop = if (firstTop >= top) firstTop else measured.getLineBottom(firstRow)
                    val clipBottom = if (lastBottom <= bottom) lastBottom else measured.getLineTop(lastRow)
                    if (clipTop < clipBottom) clipRect(top = clipTop, bottom = clipBottom) {
                        this@drawWithContent.drawContent()
                    }
                },
                style = lyricStyle,
                color = if (full) lerp(palette.onBackground, quiet, tvLyricContext(index, active))
                    else palette.onBackground.copy(alpha = tvSplitLineAlpha(index, active)),
                onTextLayout = { layout = it },
            )
        }
    }
}
