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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.withStyle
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
    activeColor: Color? = null,
) {
    key(lyrics) {
        TvLyricLines(lyrics, positionMs, modifier, full, tabsFocus, rememberLazyListState(), activeColor)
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
    activeColor: Color? = null,
) {
    val timed = remember(lyrics) {
        LyricsUtils.parseLyrics(lyrics).filter { it.text.isNotBlank() }.sortedBy { it.time }
            .groupBy({ it.time }, { it.text }).entries.toList()
    }
    val lines = remember(lyrics, timed) {
        timed.map { it.value }.ifEmpty { lyrics.lines().filter(String::isNotBlank).map { listOf(it) } }
    }
    val active = timed.indexOfLast { it.key <= positionMs }
    val motion = LocalTvMotion.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val base = MaterialTheme.typography.headlineMedium
    val lyricStyle = base.copy(
        fontSize = base.fontSize * if (full) (38f / 22f) else (30f / 22f),
        lineHeight = base.lineHeight * if (full) (48f / 26f) else (38f / 26f),
        fontFamily = TvManrope,
        fontWeight = TvLyricCurrent,
        textAlign = TextAlign.Left,
        lineBreak = LineBreak.Heading,
    )
    // Single-line Manrope on API 28/31 is taller than its nominal line box.
    val spacing = if (full) 10.dp else 12.dp
    val translationSize = base.fontSize * if (full) 1f else (19f / 22f)
    val translationHeight = base.lineHeight * if (full) (30f / 26f) else (24f / 26f)
    val scrollStep = with(LocalDensity.current) { (lyricStyle.lineHeight.toPx() + spacing.toPx()) * 3 }
    // Recheck the current line when the transport reappears over the lower part of the screen.
    val viewportSize by remember(state) { derivedStateOf { state.layoutInfo.viewportSize } }
    val viewportHeight = viewportSize.height
    val measurer = rememberTextMeasurer(cacheSize = 0)
    LaunchedEffect(state, lyrics, active, viewportSize, motion, lyricStyle) {
        if (timed.isEmpty() || viewportHeight <= 0) return@LaunchedEffect
        val target = active.coerceAtLeast(0)
        withFrameNanos { }
        val seek = state.layoutInfo.visibleItemsInfo.none { it.index == target }
        if (seek) {
            // A seek may cross hundreds of lines. Measure the target before centering it.
            state.scrollToItem(target)
        }
        val viewport = state.layoutInfo
        val item = viewport.visibleItemsInfo.firstOrNull { it.index == target } ?: return@LaunchedEffect
        val delta = tvLyricOffset(item.offset, item.size, viewport.viewportStartOffset, viewport.viewportEndOffset)
        if (kotlin.math.abs(delta) <= 1 || delta < 0 && !state.canScrollBackward ||
            delta > 0 && !state.canScrollForward) return@LaunchedEffect
        if (seek || !motion) state.scrollBy(delta.toFloat())
        else state.animateScrollBy(delta.toFloat(), tween(TvMotion.lyric, easing = TvMotion.ease))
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
    LazyColumn(
        modifier.then(scrollModifier),
        state = state,
        contentPadding = PaddingValues(vertical = with(LocalDensity.current) {
            when {
                timed.isEmpty() -> 0.dp
                full -> (viewportHeight / 2).toDp()
                else -> minOf(18.dp, (viewportHeight / 10).toDp())
            }
        }),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        itemsIndexed(lines) { index, line ->
            // One timestamp is one scroll target. A parallel translation must never
            // steal the highlight, or change the width of the original when it becomes active.
            val width = viewportSize.width
            val text = remember(line, width, measurer, lyricStyle, translationSize, translationHeight) {
                buildAnnotatedString {
                    append(measurer.tvWrapLyric(line.first(), lyricStyle, width))
                    for (i in 1 until line.size) {
                        // A new ParagraphStyle starts a paragraph. An extra newline would
                        // insert a blank row between the two languages.
                        withStyle(ParagraphStyle(lineHeight = translationHeight)) {
                            withStyle(SpanStyle(fontSize = translationSize)) {
                                val translated = lyricStyle.copy(fontSize = translationSize, lineHeight = translationHeight)
                                append(measurer.tvWrapLyric(line[i], translated, width))
                            }
                        }
                    }
                }
            }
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
                    if (timed.isNotEmpty() && item.size <= viewport.viewportSize.height) {
                        // Clip only at cue boundaries, including a same-time translation.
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
                fontWeight = if (index == active) TvLyricCurrent else TvLyricRest,
                color = when {
                    index == active && activeColor != null -> activeColor
                    index == active && palette.onBackground == TvFocusFill -> TvActiveLyric
                    full -> lerp(palette.onBackground, palette.background, tvLyricContext(index, active))
                    else -> palette.onBackground.copy(alpha = tvSplitLineAlpha(index, active))
                },
                onTextLayout = { layout = it },
            )
        }
    }
}

// Freeze breaks for each visible paragraph, not the whole song. A fallback
// typeface can be wider at Medium, so also check the already broken rows.
// Width and type changes invalidate this work. Playback time never does.
internal fun TextMeasurer.tvWrapLyric(line: String, style: TextStyle, width: Int): AnnotatedString {
    var text = tvLyricText(line)
    if (width <= 0) return text
    for (weight in listOf(TvLyricCurrent, TvLyricRest)) {
        val layout = measure(text, style.copy(fontWeight = weight), constraints = Constraints(maxWidth = width))
        if (layout.lineCount == 1) continue
        val rows = (1 until layout.lineCount).map(layout::getLineStart)
            .filter { it > 0 && text[it - 1] != '\n' }
        if (rows.isEmpty()) continue
        text = buildAnnotatedString {
            var start = 0
            for (end in rows) {
                append(text, start, end)
                append('\n')
                start = end
            }
            append(text, start, text.length)
        }
    }
    return text
}
