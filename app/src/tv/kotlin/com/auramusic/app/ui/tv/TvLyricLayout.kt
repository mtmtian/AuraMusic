/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import kotlin.math.abs

internal fun tvLyricContext(index: Int, active: Int): Float {
    val distance = if (active < 0) 1 else abs(index - active)
    return when (distance) {
        0 -> 0f
        1 -> 0.38f
        2 -> 0.65f
        else -> 1f
    }
}

internal fun tvLyricFitsViewport(offset: Int, height: Int, viewportStart: Int, viewportEnd: Int): Boolean =
    offset >= viewportStart &&
        // An oversized item can show as many of its wrapped rows as fit, starting at the top.
        offset + minOf(height, viewportEnd - viewportStart) <= viewportEnd

internal fun tvLyricOffset(offset: Int, height: Int, start: Int, end: Int): Int =
    offset - start - ((end - start - height).coerceAtLeast(0) / 2)
