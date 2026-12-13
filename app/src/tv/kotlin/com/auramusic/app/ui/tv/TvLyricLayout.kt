/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import kotlin.math.abs

// Both modes shade only the glyphs. Translations inherit the same opacity.
internal fun tvLyricContext(index: Int, active: Int): Float = 1f - tvSplitLineAlpha(index, active)

internal fun tvSplitLineAlpha(index: Int, active: Int): Float = when {
    active < 0 -> 0.88f
    index == active -> 1f
    abs(index - active) == 1 -> 0.88f
    abs(index - active) == 2 -> 0.78f
    else -> 0.68f
}

internal fun tvLyricFitsViewport(offset: Int, height: Int, viewportStart: Int, viewportEnd: Int): Boolean =
    offset >= viewportStart &&
        // An oversized item can show as many of its wrapped rows as fit, starting at the top.
        offset + minOf(height, viewportEnd - viewportStart) <= viewportEnd

internal fun tvLyricOffset(offset: Int, height: Int, start: Int, end: Int): Int =
    offset - start - ((end - start - height).coerceAtLeast(0) / 2)
