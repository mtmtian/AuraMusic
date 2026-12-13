/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

internal class TvFocusVisit(initial: TvFocusBookmark?, private val save: (TvFocusBookmark) -> Unit) {
    private var last = initial
    private var receivedContentFocus = false
    var usedRemote = false
        private set
    var pending by mutableStateOf(initial)
        private set
    var target by mutableStateOf<TvFocusKey?>(null)
        private set

    val maySetDefaultFocus: Boolean
        get() = !usedRemote && pending == null && !receivedContentFocus

    fun select(bookmark: TvFocusBookmark, key: TvFocusKey) {
        if (pending == bookmark) target = key
    }

    fun focused(bookmark: TvFocusBookmark) {
        if (pending != null && target != bookmark.key) return
        receivedContentFocus = true
        last = bookmark
        save(bookmark)
        cancel()
    }

    fun restoreLast(): Boolean {
        pending = last
        return pending != null
    }

    // An explicit retry may hand focus back once. Any later direction key cancels this.
    fun retryContent() {
        usedRemote = false
        receivedContentFocus = false
        cancel()
    }

    fun noteInput() {
        usedRemote = true
        cancel()
    }

    fun cancel() {
        pending = null
        target = null
    }
}

// Loading a shelf and laying out its first card can both outlive the initial focus decision.
internal suspend fun TvFocusVisit?.canFocusHomeAfterLayout(awaitLayout: suspend () -> Unit): Boolean {
    if (this?.maySetDefaultFocus == false) return false
    awaitLayout()
    return this?.maySetDefaultFocus != false
}

internal val LocalTvFocusVisit = staticCompositionLocalOf<TvFocusVisit?> { null }

@Composable
internal fun rememberTvFocusVisit(section: TvSection, destination: TvDestination): TvFocusVisit {
    val bookmarks = remember { mutableMapOf<Pair<TvSection, TvDestination>, TvFocusBookmark>() }
    val route = section to destination
    return remember(route) { TvFocusVisit(bookmarks[route]) { bookmarks[route] = it } }
}

@Composable
internal fun restoreTvFocusGroup(
    section: String,
    keys: List<TvFocusKey>,
    listState: LazyListState,
    firstIndex: Int = 0,
    columns: Int = 1,
    ready: Boolean = true,
    onEmpty: () -> Unit = {},
) {
    val visit = LocalTvFocusVisit.current ?: return
    val saved = visit.pending?.takeIf { it.key.section == section } ?: return
    LaunchedEffect(visit, saved, ready, keys, firstIndex, columns) {
        if (!ready) return@LaunchedEffect
        val target = saved.targetIn(keys)
        if (target == null) {
            visit.cancel()
            onEmpty()
        } else {
            val index = firstIndex + keys.indexOf(target) / columns
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                listState.scrollToItem(index)
            }
            visit.select(saved, target)
        }
    }
}

@Composable
internal fun restoreTvShelfPosition(
    shelves: List<String>,
    state: LazyListState,
    ready: Boolean,
) {
    val visit = LocalTvFocusVisit.current ?: return
    val saved = visit.pending ?: return
    LaunchedEffect(visit, saved, shelves, ready) {
        if (!ready) return@LaunchedEffect
        val index = shelves.indexOf(saved.key.section)
        if (index < 0) {
            visit.cancel()
        } else if (state.layoutInfo.visibleItemsInfo.none { it.key == saved.key.section }) {
            state.scrollToItem(index)
        }
    }
}

@Composable
internal fun Modifier.tvFocusItem(key: TvFocusKey, index: Int): Modifier {
    val visit = LocalTvFocusVisit.current ?: return this
    val requester = remember(key) { FocusRequester() }
    val restoring = visit.target == key
    LaunchedEffect(restoring) {
        if (restoring) {
            withFrameNanos { }
            if (visit.target == key && !requester.requestFocus()) visit.cancel()
        }
    }
    return focusRequester(requester).onFocusChanged {
        if (it.isFocused) visit.focused(TvFocusBookmark(key, index))
    }
}

@Composable
internal fun <T> TvShelf(
    section: String,
    items: List<T>,
    id: (T) -> String,
    modifier: Modifier = Modifier,
    content: @Composable (T, Modifier) -> Unit,
) {
    val state = rememberLazyListState()
    val keys = tvFocusKeys(section, items.map(id))
    restoreTvFocusGroup(section, keys, state)
    LazyRow(
        state = state,
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
    ) {
        itemsIndexed(items, key = { index, _ -> keys[index].lazyKey }) { index, item ->
            content(item, Modifier.tvFocusItem(keys[index], index).focusProperties {
                if (index == 0) left = FocusRequester.Cancel
                if (index == items.lastIndex) right = FocusRequester.Cancel
            })
        }
    }
}
