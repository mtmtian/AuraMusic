/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.auramusic.innertube.models.EpisodeItem
import com.auramusic.innertube.models.SongItem
import com.auramusic.innertube.models.YTItem

/**
 * Lightweight in-memory navigation for the TV variant. Avoids pulling in
 * androidx.navigation:navigation-compose just for a 1-activity TV shell.
 */
 sealed class TvDestination {
     data object Home : TvDestination()
     data object Library : TvDestination()
     data object Search : TvDestination()
     data object Settings : TvDestination()
     data object AppearanceSettings : TvDestination()
     data object AccountSettings : TvDestination()
     data object PlaybackSettings : TvDestination()
      data object ContentSettings : TvDestination()
      data object StorageSettings : TvDestination()
      data object SystemSettings : TvDestination()
      data object ProjectivyPreviewSettings : TvDestination()
      data object AboutScreen : TvDestination()
     data object UpdaterScreen : TvDestination()
     data object Login : TvDestination()
     data object Player : TvDestination()
     data object LastFMSettings : TvDestination()
     data class Album(
         val id: String,
         val card: com.auramusic.innertube.models.AlbumItem? = null,
         val fromLibrary: Boolean = false,
     ) : TvDestination() {
         // Saved navigation keys must not include transient artwork URLs or feedback tokens.
         override fun toString() = "Album($id, $fromLibrary)"
     }
     data class Artist(val id: String) : TvDestination()
     data class ArtistSearch(val name: String) : TvDestination()
     data class Playlist(val id: String) : TvDestination()
 }

class TvNavigator(private val stack: MutableState<List<TvDestination>>) {
    val current: TvDestination get() = stack.value.last()
    val hasDetail: Boolean get() = stack.value.size > 1
    internal var closePanel by mutableStateOf<(() -> Unit)?>(null)

    internal var artistReturn: TvArtistReturn? = null

    // A recommendation lookup may finish after Back, another selection or another launch.
    internal var selectionVersion = 0L
        private set
    internal var pendingGuest by mutableStateOf<YTItem?>(null)
    internal val pendingEpisode get() = pendingGuest as? EpisodeItem
    internal var retryPendingEpisode: (() -> Unit)? = null

    // Until the selected guest source is installed, transport keys must not act on the old queue.
    internal fun handleEpisodeKey(play: Boolean): Boolean {
        if (pendingGuest == null) return false
        if (play) retryPendingEpisode?.invoke()
        return true
    }

    internal fun openRecommendation(expectedVersion: Long): Boolean {
        if (expectedVersion != selectionVersion) return false
        navigate(TvDestination.Player)
        return true
    }

    fun navigate(destination: TvDestination, episode: EpisodeItem? = null) {
        selectionVersion++
        retryPendingEpisode = null
        pendingGuest = episode
        // A new selection must not restore the previous song's focus or presentation.
        if (destination == TvDestination.Player) artistReturn = null
        if (current != destination) stack.value = stack.value + destination
    }

    internal fun navigateVideo(item: SongItem) {
        navigate(TvDestination.Player)
        pendingGuest = item
    }

    fun selectTopLevel(destination: TvDestination) {
        selectionVersion++
        retryPendingEpisode = null
        pendingGuest = null
        artistReturn = null
        // Reset back-stack to a single top-level destination (Home/Library/Search/Settings).
        stack.value = listOf(destination)
    }

    fun popBack(): Boolean {
        return if (stack.value.size > 1) {
            selectionVersion++
            retryPendingEpisode = null
            pendingGuest = null
            stack.value = stack.value.dropLast(1)
            true
        } else {
            false
        }
    }
}

@Composable
internal fun TvBackPanel(isOpen: Boolean, onClose: () -> Unit) {
    val navigator = LocalTvNavigator.current
    val latestClose by rememberUpdatedState(onClose)
    DisposableEffect(navigator, isOpen) {
        if (isOpen) navigator.closePanel = { latestClose() }
        onDispose {
            if (isOpen) navigator.closePanel = null
        }
    }
}

val LocalTvNavigator = compositionLocalOf<TvNavigator> {
    error("No TvNavigator provided")
}

@Composable
fun rememberTvNavigator(): TvNavigator {
    val stack = remember {
        mutableStateOf<List<TvDestination>>(listOf(TvDestination.Home))
    }
    return remember(stack) { TvNavigator(stack) }
}
