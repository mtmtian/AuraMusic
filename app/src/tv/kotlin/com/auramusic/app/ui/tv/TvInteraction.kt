/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

internal data class TvFocusKey(val section: String, val itemId: String, val occurrence: Int) {
    // Lazy list keys must be saveable. The length prefix disambiguates ids containing separators.
    val lazyKey: String get() = "${section.length}:$section:$occurrence:$itemId"
}

internal fun tvFocusKeys(section: String, ids: List<String>): List<TvFocusKey> {
    val occurrences = mutableMapOf<String, Int>()
    return ids.map { id ->
        val occurrence = occurrences[id] ?: 0
        occurrences[id] = occurrence + 1
        TvFocusKey(section, id, occurrence)
    }
}

internal data class TvFocusBookmark(val key: TvFocusKey, val index: Int) {
    fun targetIn(keys: List<TvFocusKey>): TvFocusKey? {
        val sectionKeys = keys.filter { it.section == key.section }
        return sectionKeys.firstOrNull { it == key }
            ?: sectionKeys.getOrNull(index.coerceAtMost(sectionKeys.lastIndex))
    }
}

internal enum class TvBackStep { Dialog, Keyboard, Panel, Detail, Home, Exit }

internal data class TvBackLayers(
    val dialog: Boolean = false,
    val keyboard: Boolean = false,
    val panel: Boolean = false,
    val detail: Boolean = false,
    val tab: Boolean = false,
) {
    fun step(): TvBackStep = when {
        dialog -> TvBackStep.Dialog
        keyboard -> TvBackStep.Keyboard
        panel -> TvBackStep.Panel
        detail -> TvBackStep.Detail
        tab -> TvBackStep.Home
        else -> TvBackStep.Exit
    }
}

internal fun tvManualQueueIndex(current: Int, size: Int, forward: Boolean, repeatAll: Boolean): Int? {
    if (current !in 0 until size || size < 2) return null
    val next = current + if (forward) 1 else -1
    if (next in 0 until size) return next
    if (!repeatAll) return null
    return if (forward) 0 else size - 1
}

internal fun isInitialTvPress(isDown: Boolean, repeatCount: Int): Boolean =
    isDown && repeatCount == 0

internal fun tvSeekPosition(positionMs: Long, durationMs: Long, forward: Boolean): Long? {
    if (durationMs <= 0) return null
    val position = positionMs.coerceIn(0, durationMs)
    if (!forward) return (position - 10_000).coerceAtLeast(0)
    // Leave a second at the tail so a seek does not immediately trigger auto-advance.
    val limit = (durationMs - 1_000).coerceAtLeast(0)
    return position + (limit - position).coerceIn(0, 10_000)
}
