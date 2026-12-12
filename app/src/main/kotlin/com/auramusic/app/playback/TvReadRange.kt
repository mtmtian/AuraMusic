/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.playback

/** Null means a cache hit cannot be confirmed for the complete read. */
internal fun tvReadLength(position: Long, requested: Long, contentLength: Long): Long? =
    when {
        requested > 0 -> requested
        requested == 0L || position < 0 || contentLength <= position -> null
        else -> contentLength - position
    }
