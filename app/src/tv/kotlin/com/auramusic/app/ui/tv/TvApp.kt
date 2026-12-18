/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Mic
import com.auramusic.app.LocalPlayerConnection
import com.auramusic.app.BuildConfig
import com.auramusic.app.db.entities.Song
import com.auramusic.app.models.toMediaMetadata
import com.auramusic.app.utils.makeTimeString
import com.auramusic.app.utils.PlaylistLinks
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import dagger.hilt.android.EntryPointAccessors
import com.auramusic.app.di.VoiceCommandEntryPoint
import com.auramusic.app.voice.VoiceCommandManager
import com.auramusic.app.voice.VoiceRecognitionEvent
import com.auramusic.app.voice.RecognitionMode
 import coil3.compose.AsyncImage
 import com.auramusic.app.R
 import com.auramusic.app.db.entities.Artist
 import com.auramusic.app.db.entities.Album
 import com.auramusic.app.db.entities.Playlist
import com.auramusic.app.db.entities.PlaylistEntity
 import com.auramusic.app.db.entities.SpeedDialItem
 import com.auramusic.app.db.entities.LocalItem
import com.auramusic.app.extensions.toMediaItem
import com.auramusic.app.playback.PlayerConnection
import com.auramusic.app.playback.queues.YouTubeQueue
import com.auramusic.app.playback.queues.ListQueue
import androidx.compose.ui.draw.clipToBounds
import com.auramusic.app.LocalDatabase
import com.auramusic.app.constants.AlbumSortType
import com.auramusic.app.constants.ArtistSortType
import com.auramusic.app.constants.SongSortType
import com.auramusic.app.extensions.filterExplicitAlbums
import com.auramusic.app.viewmodels.LibraryPlaylistsViewModel
import com.auramusic.app.viewmodels.LibrarySongsViewModel
import com.auramusic.app.viewmodels.CombinedSearchResult
import com.auramusic.app.viewmodels.TvSearchViewModel
import com.auramusic.innertube.models.WatchEndpoint
import com.auramusic.innertube.models.YTItem
import com.auramusic.innertube.models.AlbumItem
import com.auramusic.innertube.models.ArtistItem
import com.auramusic.innertube.models.EpisodeItem
import com.auramusic.innertube.models.PlaylistItem
import com.auramusic.innertube.models.PodcastItem
import com.auramusic.innertube.models.SongItem
import com.auramusic.innertube.YouTube
import com.auramusic.innertube.YouTube.SearchFilter.Companion.FILTER_ALBUM
import com.auramusic.innertube.YouTube.SearchFilter.Companion.FILTER_ARTIST
import com.auramusic.innertube.YouTube.SearchFilter.Companion.FILTER_COMMUNITY_PLAYLIST
import com.auramusic.innertube.YouTube.SearchFilter.Companion.FILTER_FEATURED_PLAYLIST
import com.auramusic.innertube.YouTube.SearchFilter.Companion.FILTER_PODCAST
import com.auramusic.innertube.YouTube.SearchFilter.Companion.FILTER_SONG
import com.auramusic.innertube.YouTube.SearchFilter.Companion.FILTER_VIDEO
import com.auramusic.innertube.YouTubeConstants
import com.auramusic.innertube.pages.HomePage
import com.auramusic.app.constants.DarkModeKey
import com.auramusic.app.ui.screens.settings.DarkMode
import com.auramusic.app.ui.screens.settings.AppFont
import com.auramusic.app.constants.CheckForUpdatesKey
import com.auramusic.app.utils.ReleaseInfo
import com.auramusic.app.utils.TvEvidence
import com.auramusic.app.utils.Updater
import com.auramusic.app.utils.rememberEnumPreference
import com.auramusic.app.utils.rememberPreference
import com.auramusic.app.utils.rememberTvUpdateInstallController
import com.auramusic.app.constants.FontScaleKey
import com.auramusic.app.constants.FontBoldnessKey
import com.auramusic.app.constants.UiScaleKey
import android.os.Build
import com.auramusic.innertube.pages.ExplorePage
import androidx.compose.foundation.layout.width
import com.auramusic.app.ui.component.ChipsRow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.res.stringResource

enum class TvSection(val label: Int) {
    HOME(R.string.home),
    SEARCH(R.string.search),
    LIBRARY(R.string.filter_library),
    SETTINGS(R.string.settings),
}

/**
 * Top-level Compose entry point for the Android TV variant.
 *
 * Uses lightweight in-memory tab navigation so the TV variant can ship without
 * pulling in androidx.navigation:navigation-compose. Reuses the existing
 * mobile ViewModels so phone and TV share the same data pipeline.
 *
 * D-pad focus handling:
 * - Every focusable surface visually highlights on focus (border + scale).
 * - Focused items request to be brought into view so LazyRow / LazyColumn
 *   scrolls them on screen as the user navigates with the remote.
 * - Initial focus is requested on the navigation bar so the user can start
 *   navigating immediately without a touchscreen.
 */
 @OptIn(ExperimentalComposeUiApi::class)
 @Composable
 fun TvApp(
     playerConnection: PlayerConnection?,
     navigator: TvNavigator = rememberTvNavigator(),
     surfaceModifier: Modifier = Modifier,
 ) {
     val windowInfo = LocalWindowInfo.current
     val inputMode = LocalInputModeManager.current
     LaunchedEffect(windowInfo, inputMode) {
         snapshotFlow { windowInfo.isWindowFocused }.first { it }
         if (inputMode.inputMode == InputMode.Touch) inputMode.requestInputMode(InputMode.Keyboard)
     }
     val sectionState = remember { mutableStateOf<TvSection>(TvSection.HOME) }
     val currentDestination = navigator.current
     val focusVisit = rememberTvFocusVisit(sectionState.value, currentDestination)
     val pageState = rememberSaveableStateHolder()
     val topBarFocusRequester = remember { FocusRequester() }
     val miniFocusRequester = remember { FocusRequester() }
     val queueFocusRequester = remember { FocusRequester() }
     var focusTopBar by remember { mutableStateOf(false) }
     var returnToMini by remember { mutableStateOf(false) }
     var browseQueueOpen by remember { mutableStateOf(false) }
     val windows by playerConnection?.queueWindows?.collectAsState() ?: remember { mutableStateOf(emptyList()) }
     val videoUiState by com.auramusic.app.video.VideoPlaybackManager.uiState.collectAsState()

     val isPlayingState = playerConnection?.isPlaying?.collectAsState() ?: remember { mutableStateOf(false) }
     val currentSong by playerConnection?.currentSong?.collectAsState(null) ?: remember { mutableStateOf(null) }
     val currentMediaMetadata by playerConnection?.mediaMetadata?.collectAsState(null) ?: remember { mutableStateOf(null) }
     // A video is not a song and arrives without either of them, so without this
    // the bar went silent for exactly the thing the listener just started.
    val guestVideoPlaying by playerConnection?.guestVideoActive?.collectAsState(false)
        ?: remember { mutableStateOf(false) }
    val showMiniPlayer = currentSong != null || currentMediaMetadata != null ||
        guestVideoPlaying == true
     var showExitDialog by remember { mutableStateOf(false) }
    val browseVideoQueue = if (guestVideoPlaying) videoUiState.tvQueue() else emptyList()
    val browseAudioQueue = if (guestVideoPlaying) emptyList() else windows
    val hasQueue = browseVideoQueue.isNotEmpty() || browseAudioQueue.isNotEmpty()
    LaunchedEffect(hasQueue) {
        if (!hasQueue) browseQueueOpen = false
    }

    // TV has no notification shade worth relying on, so an available release is
    // surfaced as a dialog when the app starts instead of a notification.
    val (checkForUpdates, _) = rememberPreference(CheckForUpdatesKey, true)
    var availableUpdate by remember { mutableStateOf<ReleaseInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }

      val keyboard = LocalSoftwareKeyboardController.current
      val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
      fun closeBrowseQueue() {
          browseQueueOpen = false
          if (hasQueue) runCatching { queueFocusRequester.requestFocus() }
          else topBarFocusRequester.requestFocus()
      }
      val goBack: () -> Unit = back@{
          // An immediate Back can reach this window before Dialog owns input.
          if (browseQueueOpen) {
              closeBrowseQueue()
              return@back
          }
          when (TvBackLayers(
              dialog = showExitDialog || showUpdateDialog,
              keyboard = keyboardVisible,
              panel = navigator.closePanel != null,
              detail = navigator.hasDetail,
              tab = sectionState.value != TvSection.HOME,
          ).step()) {
              TvBackStep.Dialog -> {
                  showExitDialog = false
                  showUpdateDialog = false
              }
              TvBackStep.Keyboard -> keyboard?.hide()
              TvBackStep.Panel -> navigator.closePanel?.invoke()
              TvBackStep.Detail -> navigator.popBack()
              TvBackStep.Home, TvBackStep.Exit -> when {
                  !focusTopBar -> {
                      focusVisit.cancel()
                      topBarFocusRequester.requestFocus()
                  }
                  sectionState.value != TvSection.HOME -> sectionState.value = TvSection.HOME
                  else -> showExitDialog = true
              }
          }
      }
      BackHandler(onBack = goBack)

     val view = LocalView.current

      if (showExitDialog) {
          val stay = remember { FocusRequester() }
          val dismiss = { showExitDialog = false }
          TvDialog(
              title = stringResource(
                  R.string.tv_exit_title,
                  if (BuildConfig.PROJECTOR_BUILD) stringResource(R.string.app_name) else "AuraMusic",
              ),
              message = stringResource(R.string.tv_exit_message),
              onDismiss = dismiss,
              confirmButton = {
                  LaunchedEffect(Unit) { stay.requestFocus() }
                  TvPrimaryButton(label = stringResource(R.string.tv_keep_playing), focusRequester = stay) {
                      dismiss()
                      (view.context as? android.app.Activity)?.moveTaskToBack(true)
                  }
              },
              dismissButton = {
                  Row(horizontalArrangement = Arrangement.spacedBy(TvSpacing.gap)) {
                      TvPrimaryButton(label = stringResource(R.string.cancel), onClick = dismiss)
                      TvSecondaryButton(label = stringResource(R.string.tv_stop_and_exit)) {
                          dismiss()
                          playerConnection?.player?.let { player ->
                              player.stop()
                              player.clearMediaItems()
                          }
                          (view.context as? android.app.Activity)?.finish()
                      }
                  }
              },
          )
      }

      // Check for a newer release once per launch. The updater already caches
      // misses for two hours, and forceRefresh makes this first check truthful
      // even if a manual check happened in the previous session.
      LaunchedEffect(checkForUpdates) {
          if (BuildConfig.PROJECTOR_BUILD || !checkForUpdates) return@LaunchedEffect
          val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
              Updater.checkForUpdate(forceRefresh = true)
          }
          result.onSuccess { (releaseInfo, hasUpdate) ->
              if (hasUpdate && releaseInfo != null) {
                  availableUpdate = releaseInfo
                  showUpdateDialog = true
              }
          }
      }

      val updateInfo = availableUpdate
      if (showUpdateDialog && updateInfo != null) {
          val updateInstaller = rememberTvUpdateInstallController()
          TvUpdateDialog(
              info = updateInfo,
              installer = updateInstaller,
              onDismiss = { showUpdateDialog = false },
          )
      }

      val activePlayer by playerConnection?.service?.playerFlow?.collectAsState()
          ?: remember { mutableStateOf(null) }
      val playing = if (guestVideoPlaying) videoUiState.isPlaying else tvActuallyPlaying(activePlayer)
      val pauseAction = isPlayingState.value
      val resumed = TvPlaybackWindow(playing)
      val idleEligible = resumed && playing && !guestVideoPlaying && currentMediaMetadata != null &&
          !navigator.hasDetail && sectionState.value in listOf(TvSection.HOME, TvSection.LIBRARY) &&
          !browseQueueOpen && !showExitDialog && !showUpdateDialog && !keyboardVisible &&
          navigator.closePanel == null && windowInfo.isWindowFocused
      var interaction by remember { mutableStateOf(0L) }
      var idleSplit by remember { mutableStateOf(false) }
      var wakeKey by remember { mutableStateOf<Key?>(null) }
      LaunchedEffect(idleEligible, interaction, sectionState.value) {
          idleSplit = false
          if (idleEligible) {
              kotlinx.coroutines.delay(TV_BROWSE_IDLE_MS)
              idleSplit = true
          }
      }
      BackHandler(idleSplit) { idleSplit = false; interaction++ }

      // Handle keyboard shortcuts for TV remote
      val onPreviewKeyEvent: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { event ->
          if (event.key == wakeKey) {
              if (event.type == KeyEventType.KeyUp) wakeKey = null
              true
          } else if (event.type == KeyEventType.KeyDown) {
              when (event.key) {
                  Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
                  Key.DirectionCenter, Key.Enter -> focusVisit.noteInput()
              }
              interaction++
              if (idleSplit) {
                  idleSplit = false
                  wakeKey = event.key
                  true
              } else {
                  when (event.key) {
                 Key.VolumeUp -> {
                     playerConnection?.player?.let { player ->
                         val currentVolume = player.volume
                         player.volume = (currentVolume + 0.1f).coerceAtMost(1f)
                     }
                     true
                 }
                 Key.VolumeDown -> {
                     playerConnection?.player?.let { player ->
                         val currentVolume = player.volume
                         player.volume = (currentVolume - 0.1f).coerceAtLeast(0f)
                     }
                     true
                 }
                 else -> false
              }
          }
          } else {
                 false
             }
        }

       // A home personalization change must not invalidate this account's library.
       val homeCatalog = rememberTvCatalog(home = true)
       val catalog = rememberTvCatalog()
       CompositionLocalProvider(
           LocalTvHomeCatalog provides homeCatalog,
           LocalTvCatalog provides catalog,
           LocalTvNavigator provides navigator,
           LocalTvMvIndex provides remember(catalog) { TvMvIndex() },
           LocalTvFocusVisit provides focusVisit,
       ) {
         Surface(
             modifier = surfaceModifier
                 .fillMaxSize()
                 .onPreviewKeyEvent(onPreviewKeyEvent),
             color = MaterialTheme.colorScheme.background,
         ) {
             // Content + top bar layout — top bar is ALWAYS visible
             Box(modifier = Modifier.fillMaxSize()) {
                 // Focus requesters for navigation between top bar and content
                 val homeFocusRequester = remember { FocusRequester() }
                 val detailFocusRequester = remember { FocusRequester() }
                 val overlayFocusRequester = remember { FocusRequester() }

                  // Set up focus for content screens - focus content when section changes
                   LaunchedEffect(focusVisit) {
                       if (currentDestination != TvDestination.Player && returnToMini && showMiniPlayer) {
                           focusVisit.noteInput()
                           androidx.compose.runtime.withFrameNanos { }
                           miniFocusRequester.requestFocus()
                           returnToMini = false
                           return@LaunchedEffect
                       }
                       if (focusVisit.pending != null) return@LaunchedEffect
                       when {
                           // Player takes its own focus — don't interfere
                           currentDestination is TvDestination.Player -> { }
                           // Detail/overlay screens get overlay focus
                           currentDestination != TvDestination.Home && currentDestination != TvDestination.Settings -> runCatching { overlayFocusRequester.requestFocus() }
                           // Top-level sections get their section focus
                           sectionState.value == TvSection.HOME -> Unit
                           else -> runCatching { detailFocusRequester.requestFocus() }
                       }
                   }

                 // Content area
                 Box(modifier = Modifier.fillMaxSize()) {
                     pageState.SaveableStateProvider("${sectionState.value.name}:$currentDestination") {
                     when (currentDestination) {
                         is TvDestination.Player -> TvPlayerScreen(playerConnection)
                         else -> {
                             if (!navigator.hasDetail) when (sectionState.value) {
                                 TvSection.HOME -> TvHomeScreen(
                                     playerConnection = playerConnection,
                                     focusRequester = homeFocusRequester,
                                     onNavigateUp = { runCatching { topBarFocusRequester.requestFocus() } }
                                 )
                                 TvSection.LIBRARY -> TvLibraryScreen(
                                     playerConnection = playerConnection,
                                     focusRequester = detailFocusRequester,
                                     onNavigateUp = { runCatching { topBarFocusRequester.requestFocus() } }
                                 )
                                 TvSection.SEARCH -> TvSearchScreen(
                                     playerConnection = playerConnection,
                                     focusRequester = detailFocusRequester,
                                     onNavigateUp = { runCatching { topBarFocusRequester.requestFocus() } }
                                 )
                                  TvSection.SETTINGS -> TvSettingsScreen(
                                       onBackClick = { sectionState.value = TvSection.HOME },
                                       onAppearanceClick = { navigator.navigate(TvDestination.AppearanceSettings) },
                                       onAccountClick = { navigator.navigate(TvDestination.AccountSettings) },
                                       onPlaybackClick = { navigator.navigate(TvDestination.PlaybackSettings) },
                                       onContentClick = { navigator.navigate(TvDestination.ContentSettings) },
                                       onStorageClick = { navigator.navigate(TvDestination.StorageSettings) },
                                       onSystemClick = { navigator.navigate(TvDestination.SystemSettings) },
                                       onProjectivyPreviewsClick = { navigator.navigate(TvDestination.ProjectivyPreviewSettings) },
                                       onUpdaterClick = { navigator.navigate(TvDestination.UpdaterScreen) },
                                       onAboutClick = { navigator.navigate(TvDestination.AboutScreen) },
                                       onLastFMClick = { navigator.navigate(TvDestination.LastFMSettings) },
                                       focusRequester = detailFocusRequester,
                                       onNavigateUp = { runCatching { topBarFocusRequester.requestFocus() } }
                                   )
                             }

                             // Overlay detail/setting screens if needed
                             if (navigator.hasDetail) {
                                 val onUp: () -> Unit = { runCatching { topBarFocusRequester.requestFocus() } }
                                 // Full screen overlay for all destinations
                                 Surface(
                                     modifier = Modifier.fillMaxSize(),
                                     color = MaterialTheme.colorScheme.background,
                                 ) {
                                     when (currentDestination) {
                                         is TvDestination.Album -> TvAlbumDetailScreen(
                                             albumId = currentDestination.id,
                                             card = currentDestination.card,
                                             fromLibrary = currentDestination.fromLibrary,
                                             playerConnection = playerConnection,
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                         is TvDestination.ArtistSearch -> TvSearchScreen(
                                             playerConnection = playerConnection,
                                             focusRequester = overlayFocusRequester,
                                             initialArtist = currentDestination.name,
                                             onNavigateUp = onUp,
                                         )
                                         is TvDestination.Artist -> TvArtistDetailScreen(
                                             artistId = currentDestination.id,
                                             playerConnection = playerConnection,
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                         is TvDestination.Playlist -> TvPlaylistDetailScreen(
                                             playlistId = currentDestination.id,
                                             playerConnection = playerConnection,
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                         TvDestination.AppearanceSettings -> TvAppearanceSettingsScreen(
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                         TvDestination.AccountSettings -> TvAccountSettingsScreen(
                                             onBackClick = { navigator.popBack() },
                                             onLoginClick = { navigator.navigate(TvDestination.Login) },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                         TvDestination.PlaybackSettings -> TvPlaybackSettingsScreen(
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                          TvDestination.ContentSettings -> TvContentSettingsScreen(
                                              onBackClick = { navigator.popBack() },
                                              focusRequester = overlayFocusRequester,
                                              onNavigateUp = onUp,
                                          )
                                          TvDestination.StorageSettings -> TvStorageSettingsScreen(
                                              onBackClick = { navigator.popBack() },
                                              focusRequester = overlayFocusRequester,
                                              onNavigateUp = onUp,
                                          )
                                          TvDestination.AboutScreen -> TvAboutScreen(
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                         TvDestination.UpdaterScreen -> if (!BuildConfig.PROJECTOR_BUILD) TvUpdaterScreen(
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                         TvDestination.LastFMSettings -> TvLastFMSettingsScreen(
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                         TvDestination.Login -> TvLoginScreen(
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                         TvDestination.SystemSettings -> TvSystemSettingsScreen(
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                         TvDestination.ProjectivyPreviewSettings -> TvProjectivyPreviewSettingsScreen(
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
                                             onNavigateUp = onUp,
                                         )
                                         else -> Unit
                                     }
                                 }
                             }
                         }
                     }
                     }
                 }

                 if (currentDestination != TvDestination.Player) {
                     TvTopBar(
                         section = sectionState.value,
                         mv = if (guestVideoPlaying == true) null else LocalTvMvIndex.current[currentMediaMetadata?.id],
                         isPlaying = pauseAction,
                         title = currentMediaMetadata?.title ?: currentSong?.title ?: videoUiState.session?.title.orEmpty(),
                         artist = currentMediaMetadata?.artists?.joinToString(", ") { it.name }
                             ?: currentSong?.artists?.joinToString(", ") { it.name }
                             ?: videoUiState.session?.channelName.orEmpty(),
                         thumbnail = currentMediaMetadata?.thumbnailUrl ?: currentSong?.thumbnailUrl ?: videoUiState.session?.videoThumbnail,
                         showMiniPlayer = showMiniPlayer,
                         showQueue = hasQueue,
                         topBarFocus = topBarFocusRequester,
                         miniFocus = miniFocusRequester,
                         acquireInitialFocus = !returnToMini,
                         queueFocus = queueFocusRequester,
                         onFocusChanged = { focusTopBar = it },
                         onOpenPlayer = {
                             returnToMini = true
                             navigator.navigate(TvDestination.Player)
                         },
                         onTogglePlaying = {
                             if (pauseAction) playerConnection?.pause()
                             else if (playerConnection != null) {
                                 TvPlayback.resumeSelected(playerConnection)
                                 returnToMini = true
                                 navigator.navigate(TvDestination.Player)
                             }
                         },
                         onOpenQueue = { browseQueueOpen = true },
                         onSectionSelect = { section ->
                             navigator.selectTopLevel(TvDestination.Home)
                             sectionState.value = section
                         },
                         onNavigateDown = {
                             if (!focusVisit.restoreLast()) runCatching {
                                 when {
                                     navigator.hasDetail -> overlayFocusRequester.requestFocus()
                                     sectionState.value == TvSection.HOME -> homeFocusRequester.requestFocus()
                                     else -> detailFocusRequester.requestFocus()
                                 }
                             }
                         },
                     )
                     if (browseQueueOpen && playerConnection != null) {
                         TvBrowseQueue(playerConnection, browseAudioQueue, browseVideoQueue,
                             videoUiState.session?.videoId, onClose = ::closeBrowseQueue)
                     }
                 }

                  if (idleEligible && idleSplit && playerConnection != null) {
                      currentMediaMetadata?.let { TvIdlePlayer(playerConnection, it) }
                  }
              }
         }
     }
 }

@Composable
private fun TvTopBar(
    section: TvSection,
    mv: TvMv?,
    isPlaying: Boolean,
    title: String,
    artist: String,
    thumbnail: String?,
    showMiniPlayer: Boolean,
    showQueue: Boolean,
    topBarFocus: FocusRequester,
    miniFocus: FocusRequester,
    acquireInitialFocus: Boolean,
    queueFocus: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onOpenPlayer: () -> Unit,
    onTogglePlaying: () -> Unit,
    onOpenQueue: () -> Unit,
    onSectionSelect: (TvSection) -> Unit,
    onNavigateDown: () -> Unit,
) {
    val visit = LocalTvFocusVisit.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused &&
        LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var initialFocusGranted by remember(visit) { mutableStateOf(false) }
    LaunchedEffect(visit, windowFocused) {
        if (windowFocused && !initialFocusGranted && acquireInitialFocus &&
            visit?.maySetDefaultFocus != false
        ) {
            initialFocusGranted = topBarFocus.requestFocus()
        }
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(TvSpacing.barHeight)
            .tvTopBarGlass(),
    ) {
        val compact = maxWidth < 790.dp
        Row(
            Modifier.fillMaxSize()
                .padding(start = TvSpacing.safeHorizontal - 10.dp, end = TvSpacing.safeHorizontal)
                .onFocusChanged { onFocusChanged(it.hasFocus) }
                .focusGroup()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) false
                    else when (event.key) {
                        Key.DirectionUp -> true
                        Key.DirectionDown -> {
                            onNavigateDown()
                            true
                        }
                        else -> false
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TvSection.entries.forEach { tab ->
                TvTab(
                    stringResource(tab.label),
                    selected = tab == section,
                    modifier = if (tab == section) Modifier.focusRequester(topBarFocus) else Modifier,
                    onClick = { onSectionSelect(tab) },
                )
            }
            Spacer(Modifier.weight(1f))
            if (showMiniPlayer) {
                var miniFocused by remember { mutableStateOf(false) }
                Surface(
                    onClick = onOpenPlayer,
                    modifier = Modifier.width(if (compact) 40.dp else 232.dp)
                        .height(40.dp).tvResponse(miniFocused).focusRequester(miniFocus)
                        .onFocusChanged { miniFocused = it.isFocused },
                    shape = RoundedCornerShape(6.dp),
                    color = if (miniFocused) tvFocusSurface else Color.Transparent,
                    contentColor = if (miniFocused) tvFocusContent else MaterialTheme.colorScheme.onSurface,
                ) {
                    Row(
                        Modifier.padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TvCover(thumbnail, Modifier.size(32.dp), description = if (compact) title else null)
                        if (!compact) Column {
                            TvSongTitle(
                                title, mv,
                                color = when {
                                    isPlaying && miniFocused -> if (tvFocusSurface == TvFocusInk) TvPlayingText else TvPlayingOnFocus
                                    isPlaying -> MaterialTheme.colorScheme.primary
                                    miniFocused -> tvFocusContent
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                artist,
                                color = if (miniFocused) tvFocusContent else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                TvPlayerControlButton(
                    onClick = onTogglePlaying,
                    icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                    size = 36.dp,
                    tint = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
            if (showQueue) {
                TvPlayerControlButton(
                    onClick = onOpenQueue,
                    icon = Icons.AutoMirrored.Filled.QueueMusic,
                    contentDescription = stringResource(R.string.queue),
                    size = 36.dp,
                    tint = MaterialTheme.colorScheme.onSurface,
                    focusRequester = queueFocus,
                )
            }
        }
    }
}

/* -------------------------- Home -------------------------- */

data class FocusedItemInfo(
    val title: String,
    val subtitle: String = "",
    val description: String = "",
    val thumbnailUrl: String? = null,
    val type: String = "", // "Song", "Artist", "Album", "Playlist"
    val artistId: String? = null,
    val subscriberCountText: String? = null,
    val monthlyListenerCount: String? = null,
    val id: String? = null,
)

@Composable
private fun TvFocusedDetailPanel(
    focusedItem: FocusedItemInfo?,
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.height(72.dp).padding(horizontal = TvSpacing.safeHorizontal, vertical = 2.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        if (focusedItem != null) {
            if (isCurrent || focusedItem.type.isNotBlank()) Text(
                if (isCurrent) stringResource(R.string.now_playing) else focusedItem.type,
                style = MaterialTheme.typography.bodySmall,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                focusedItem.title, style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (focusedItem.subtitle.isNotBlank()) Text(
                focusedItem.subtitle, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun TvHomeScreen(
    playerConnection: PlayerConnection?,
    focusRequester: FocusRequester? = null,
    onNavigateUp: (() -> Unit)? = null,
) {
    val navigator = LocalTvNavigator.current
    // `context` here is the navigator's own function, so the screen's context is
    // taken under a name that does not shadow it.
    val tvContext = LocalContext.current
    val catalog = LocalTvHomeCatalog.current ?: return
    val feed = catalog[TvFeed.Home]
    LaunchedEffect(catalog) { catalog.load(TvFeed.Home) }
    val isLoading = !feed.loaded && !feed.failed
    val local: LibrarySongsViewModel = hiltViewModel()
    val localSongs by local.allSongs.collectAsState()
    val songs = if (feed.loaded || feed.failed) localSongs else emptyList()
    val nowPlaying by playerConnection?.mediaMetadata?.collectAsState() ?: remember { mutableStateOf(null) }
    val homeFocus = focusRequester ?: remember { FocusRequester() }
    val visit = LocalTvFocusVisit.current
    val homeListState = key(catalog) { rememberLazyListState() }
    val sections = feed.rows
    val youtubeShelves = tvFocusKeys("youtube-home", sections.map { it.source }).map { it.lazyKey }
    val shelves = youtubeShelves + if (songs.isEmpty()) emptyList() else listOf("device")
    restoreTvShelfPosition(shelves, homeListState, ready = !isLoading)
    val hasCards = shelves.isNotEmpty()
    val windowFocused = LocalWindowInfo.current.isWindowFocused &&
        LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var initialCardFocused by remember(visit) { mutableStateOf(false) }
    LaunchedEffect(windowFocused, hasCards, isLoading, playerConnection != null, visit) {
        if (!windowFocused || initialCardFocused) return@LaunchedEffect
        if (!hasCards && (isLoading || playerConnection == null)) return@LaunchedEffect
        val canFocus = visit.canFocusHomeAfterLayout {
            if (hasCards) {
                snapshotFlow {
                    homeListState.layoutInfo.visibleItemsInfo.any { it.key != "refresh" }
                }.first { it }
            }
            androidx.compose.runtime.withFrameNanos { }
        }
        if (canFocus) {
            val granted = homeFocus.requestFocus(FocusDirection.Enter)
            if (hasCards && granted) initialCardFocused = true
        }
    }

    // Track which content section (row) is currently focused
    var focusedItemIndex by remember { mutableStateOf(-1) }

    // Spotify-style focused detail panel state
    var focusedItem by remember(catalog) { mutableStateOf<FocusedItemInfo?>(null) }

    val firstHomeFocusIndex = 0

    LaunchedEffect(focusedItem?.artistId) {
        val artist = focusedItem?.takeIf { it.type == "Artist" && !it.artistId.isNullOrBlank() }
        val artistId = artist?.artistId ?: return@LaunchedEffect
        YouTube.artist(artistId).onSuccess { page ->
            if (focusedItem?.artistId == artistId) {
                focusedItem = focusedItem?.copy(
                    subtitle = page.monthlyListenerCount ?: focusedItem?.subtitle.orEmpty(),
                    description = page.description
                        ?: page.descriptionRuns?.joinToString("") { it.text }
                        ?: focusedItem?.description.orEmpty(),
                    subscriberCountText = page.subscriberCountText ?: focusedItem?.subscriberCountText,
                    monthlyListenerCount = page.monthlyListenerCount ?: focusedItem?.monthlyListenerCount,
                    thumbnailUrl = page.artist.thumbnail ?: focusedItem?.thumbnailUrl,
                )
            }
        }
    }

    LaunchedEffect(homeListState, catalog, feed.next, feed.failed) {
        if (feed.next == null || feed.failed) return@LaunchedEffect
        snapshotFlow {
            (homeListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= sections.size - 3
        }.first { it }
        catalog.load(TvFeed.Home, more = true)
    }

    Box(Modifier.fillMaxSize()) {
    TvCoverWash(focusedItem?.thumbnailUrl)
    Column(modifier = Modifier.fillMaxSize().padding(top = TvSpacing.barHeight)) {
        TvFocusedDetailPanel(
            focusedItem = focusedItem,
            isCurrent = focusedItem?.id != null && focusedItem?.id == nowPlaying?.id,
            modifier = Modifier.fillMaxWidth(),
        )

        LazyColumn(
            state = homeListState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .focusRequester(homeFocus)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                        if (!hasCards || focusedItemIndex == firstHomeFocusIndex) {
                            if (event.nativeKeyEvent.repeatCount == 0) onNavigateUp?.invoke()
                            true
                        } else {
                            false // Let LazyColumn handle normal focus movement
                        }
                    } else {
                        false
                    }
                },
            contentPadding = PaddingValues(start = 36.dp, end = 36.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        sections.forEachIndexed { index, section ->
            val id = youtubeShelves[index]
            item(key = id) {
                YouTubeSectionRow(
                    title = section.title, focusSection = id, items = section.items,
                    playerConnection = playerConnection, onItemFocused = { focusedItem = it },
                    onYTItemClick = { handleYTSearchItemClick(tvContext, it, playerConnection, navigator) },
                    modifier = Modifier.onFocusChanged { if (it.hasFocus) focusedItemIndex = index },
                )
            }
        }
        if (songs.isNotEmpty()) item(key = "device") {
            Column(Modifier.onFocusChanged { if (it.hasFocus) focusedItemIndex = sections.size }) {
                Text("On this device", style = MaterialTheme.typography.titleMedium)
                TvShelf("device", songs.take(20), { it.id }) { song, modifier ->
                    TvMediaTile(song.title, song.artists.joinToString(", ") { it.name }, song.thumbnailUrl,
                        modifier, current = song.id == nowPlaying?.id, mv = LocalTvMvIndex.current[song.id], onFocused = { focusedItem = null }) {
                        TvPlayback.playLibrarySong(playerConnection, navigator, song)
                    }
                }
            }
        }
        if (hasCards && feed.failed) item(key = "retry") {
            TvSecondaryButton(stringResource(R.string.retry)) {
                catalog.load(TvFeed.Home, more = feed.next != null, refresh = true)
            }
        }
        if (!hasCards) {
            item {
                when {
                    isLoading -> {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(24.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                        ) {
                            TvLoadingRow(itemCount = 6, itemWidth = 128.dp, itemHeight = 128.dp)
                        }
                    }
                    playerConnection == null -> {
                        TvLoadingScreen(
                            message = "Connecting to player…",
                            modifier = Modifier.padding(top = 64.dp),
                        )
                    }
                    else -> {
                        TvErrorScreen(stringResource(R.string.tv_home_unavailable), onRetry = {
                            visit?.retryContent()
                            initialCardFocused = false
                            catalog.load(TvFeed.Home, refresh = true)
                        })
                    }
                }
            }
        }
    }
    }
    }
}

@Composable
fun YouTubeSectionRow(
    title: String,
    items: List<YTItem>,
    playerConnection: PlayerConnection?,
    onYTItemClick: (YTItem) -> Unit,
    modifier: Modifier = Modifier,
    onItemFocused: ((FocusedItemInfo?) -> Unit)? = null,
    focusSection: String = title,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp),
        )
        val nowPlaying by playerConnection?.mediaMetadata?.collectAsState() ?: remember { mutableStateOf(null) }
        TvShelf(
            section = focusSection,
            items = items.distinctBy { it.id },
            id = { it.id },
            modifier = Modifier.fillMaxWidth(),
        ) { item, itemModifier ->
                YouTubeMediaCard(
                    item = item,
                    current = item.id == nowPlaying?.id,
                    // A music video is a wide picture and an album is a square one,
                    // and showing them all in the same shape is what makes a shelf of
                    // videos read as a shelf of album covers.
                    thumbnailRatio = when {
                        item is ArtistItem -> 1f
                        item is SongItem && item.album == null -> 16f / 9f
                        else -> 1f
                    },
                    onClick = { onYTItemClick(item) },
                    onFocusChanged = onItemFocused,
                    modifier = itemModifier,
                )
        }
    }
}

@Composable
fun YouTubeAlbumRow(
    title: String,
    albums: List<AlbumItem>,
    onAlbumClick: (AlbumItem) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(
                items = albums.distinctBy { it.id },
                key = { it.id }
            ) { album ->
                YouTubeAlbumCard(
                    album = album,
                    onClick = { onAlbumClick(album) },
                )
            }
        }
    }
}

@Composable
fun YouTubeMediaCard(
    item: YTItem,
    onClick: () -> Unit,
    onFocusChanged: ((FocusedItemInfo?) -> Unit)? = null,
    thumbnailRatio: Float = 1f,
    modifier: Modifier = Modifier,
    current: Boolean = false,
) {
    TvMediaTile(
        item.tvTitle, item.tvSubtitle, item.thumbnail,
        modifier = modifier, ratio = thumbnailRatio, round = item is ArtistItem, current = current,
        mv = tvMv(item as? SongItem),
        onFocused = {
            onFocusChanged?.invoke(
                FocusedItemInfo(
                    title = item.tvTitle,
                    subtitle = item.tvSubtitle,
                    description = item.tvMetadata.orEmpty(),
                    thumbnailUrl = item.thumbnail,
                    artistId = (item as? ArtistItem)?.id,
                    type = when (item) {
                        is SongItem -> "Song"
                        is ArtistItem -> "Artist"
                        is AlbumItem -> "Album"
                        is PlaylistItem -> "Playlist"
                        is EpisodeItem -> "Episode"
                        is PodcastItem -> "Podcast"
                    },
                    id = item.id,
                ),
            )
        },
        onClick = onClick,
    )
}

private val YTItem.tvTitle: String
    get() = title

private val YTItem.tvSubtitle: String
    get() = when (this) {
        is SongItem -> artists.joinToString(", ") { it.name }
        is AlbumItem -> artists?.joinToString(", ") { it.name }.orEmpty()
        is ArtistItem -> "Artist"
        is PlaylistItem -> author?.name ?: "Playlist"
        is PodcastItem -> author?.name ?: "Podcast"
        is EpisodeItem -> author?.name ?: podcast?.name ?: "Episode"
    }

private val YTItem.tvMetadata: String?
    get() = when (this) {
        is SongItem -> duration?.let { makeTimeString(it * 1000L) }
        is AlbumItem -> year?.toString()
        is PlaylistItem -> songCountText
        is PodcastItem -> episodeCountText
        is EpisodeItem -> duration?.let { makeTimeString(it * 1000L) } ?: publishDateText
        is ArtistItem -> null
    }

@Composable
fun YouTubeAlbumCard(
    album: AlbumItem,
    onClick: () -> Unit,
) {
    TvMediaTile(album.title, album.tvSubtitle, album.thumbnail, onClick = onClick)
}

/* -------------------------- Library -------------------------- */

@Composable
fun TvLibraryScreen(
    playerConnection: PlayerConnection?,
    focusRequester: FocusRequester? = null,
    onNavigateUp: (() -> Unit)? = null,
) {
    val navigator = LocalTvNavigator.current
    // Needed to hand a video to the video pipeline, which takes a context. Named
    // apart from `context`, which is the navigator's own function on this screen.
    val tvContext = LocalContext.current
    val catalog = LocalTvCatalog.current ?: return
    val database = LocalDatabase.current
    val playlistsViewModel: LibraryPlaylistsViewModel = hiltViewModel()
    val liked by remember(database) { database.likedSongs(SongSortType.CREATE_DATE, true) }.collectAsState(initial = null)
    val artists by remember(database) { database.artistsBookmarked(ArtistSortType.CREATE_DATE, true) }.collectAsState(initial = null)
    val albums by remember(database) { database.albumsLiked(AlbumSortType.CREATE_DATE, true) }.collectAsState(initial = null)
    val playlists by playlistsViewModel.allPlaylists.collectAsState()
    val songs = catalog.session.filterLocal(liked.orEmpty())

    val tabs = listOf(R.string.liked_songs, R.string.playlists, R.string.artists, R.string.albums)
    var tab by rememberSaveable { mutableStateOf(0) }
    val feed = listOf(TvFeed.Likes, TvFeed.Playlists, TvFeed.Artists, TvFeed.Albums)[tab]
    val state = rememberTvLibraryFeed(feed)
    val enabled = catalog.session.authenticated(feed)
    val remote = remember(state) { state.completeItems() }
    val local: List<LocalItem> = when (feed) {
        TvFeed.Likes -> songs
        TvFeed.Playlists -> playlists
        TvFeed.Artists -> artists.orEmpty()
        else -> albums.orEmpty().filterExplicitAlbums(catalog.session.explicit)
    }
    val localReady = when (feed) {
        TvFeed.Likes -> liked != null
        TvFeed.Artists -> artists != null
        TvFeed.Albums -> albums != null
        else -> true // The retained playlist ViewModel supplies its last snapshot.
    }
    val ready = (!enabled || state.failed || state.complete) && (remote.isNotEmpty() || localReady)
    val entries: List<Any> = if (remote.isEmpty()) local else remote
    val visit = LocalTvFocusVisit.current
    val listState = key(tab) { rememberLazyListState() }
    val section = "library-$tab"
    val keys = remember(section, entries) {
        tvFocusKeys(section, entries.map {
            if (it is YTItem) "yt:${it.id}" else "local:${(it as LocalItem).id}"
        })
    }
    val current by playerConnection?.mediaMetadata?.collectAsState() ?: remember { mutableStateOf(null) }
    val tabFocus = focusRequester ?: remember { FocusRequester() }

    fun playLiked(shuffle: Boolean, startIndex: Int = 0) {
        val tracks = if (remote.isEmpty()) songs.map { it.toMediaItem() }
            else remote.filterIsInstance<SongItem>().map { it.toMediaItem() }
        if (tracks.isEmpty() || playerConnection == null) return
        playerConnection.playQueue(ListQueue(
            title = tvContext.getString(R.string.liked_songs), items = if (shuffle) tracks.shuffled() else tracks,
            startIndex = startIndex,
        ))
        navigator.navigate(TvDestination.Player)
    }

    Column(
        Modifier.fillMaxSize().padding(
            start = TvSpacing.safeHorizontal, end = TvSpacing.safeHorizontal,
            top = TvSpacing.barHeight + 6.dp, bottom = 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tabs.forEachIndexed { index, label ->
                TvTab(
                    stringResource(label), selected = tab == index,
                    modifier = (if (index == tab) Modifier.focusRequester(tabFocus) else Modifier)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                                if (event.nativeKeyEvent.repeatCount == 0) onNavigateUp?.invoke()
                                true
                            } else false
                        },
                ) {
                    if (tab != index) {
                        visit?.cancel()
                        tab = index
                        // The clicked tab already owns focus. The requester still points at the old tab.
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                !catalog.session.signedIn -> TvPrimaryButton(stringResource(R.string.login)) {
                    navigator.navigate(TvDestination.AccountSettings)
                }
                !enabled -> Text("YouTube Music sync is off")
                state.failed -> {
                    Text(stringResource(R.string.error_loading))
                    TvSecondaryButton(stringResource(R.string.retry)) {
                        catalog.load(feed, more = state.next != null, refresh = true)
                    }
                }
                !state.loaded || state.loading || state.next != null -> Text(stringResource(R.string.tv_loading))
                remote.isEmpty() && !localReady -> Text(stringResource(R.string.tv_loading))
                remote.isEmpty() -> Text(stringResource(R.string.tv_library_empty))
            }
            if (remote.isEmpty() && local.isNotEmpty()) Text("On this device")
        }
        if (entries.isEmpty()) {
            restoreTvFocusGroup(section, keys, listState, ready = ready) {
                if (!runCatching { tabFocus.requestFocus() }.getOrDefault(false)) onNavigateUp?.invoke()
            }
        } else {
            if (tab == 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvPrimaryButton(stringResource(R.string.play_all)) { playLiked(false) }
                TvSecondaryButton(stringResource(R.string.shuffle)) { playLiked(true) }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val cell = if (tab == 0) 408.dp else 136.dp
                val columns = ((maxWidth + 8.dp) / (cell + 8.dp)).toInt().coerceAtLeast(1)
                val groups = entries.chunked(columns)
                restoreTvFocusGroup(section, keys, listState, columns = columns,
                    ready = ready)
                LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(groups, key = { index, _ -> keys[index * columns].lazyKey }) { index, group ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            group.forEachIndexed { col, item ->
                                val ordinal = index * columns + col
                                val modifier = Modifier.tvFocusItem(keys[ordinal], ordinal).focusProperties {
                                    if (index == 0 && tab != 0) up = tabFocus
                                    if (col == 0) left = FocusRequester.Cancel
                                    if (col == group.lastIndex) right = FocusRequester.Cancel
                                }
                                if (item is SongItem) {
                                    TvTrackRow(item.title, item.tvSubtitle, item.thumbnail, item.tvMetadata,
                                        item.id == current?.id, modifier.width(408.dp), mv = tvMv(item)) {
                                        if (!TvPlayback.openCurrent(playerConnection, navigator, item.id)) playLiked(false, ordinal)
                                    }
                                } else if (item is YTItem) {
                                    YouTubeMediaCard(item, {
                                        if (item is AlbumItem) navigator.navigate(TvDestination.Album(item.browseId, item, fromLibrary = true))
                                        else handleYTSearchItemClick(tvContext, item, playerConnection, navigator)
                                    },
                                        modifier = modifier)
                                } else if (item is Song) {
                                    TvTrackRow(
                                        item.title, item.artists.joinToString(", ") { it.name }, item.thumbnailUrl,
                                        item.song.duration.takeIf { it > 0 }?.let { makeTimeString(it * 1000L) },
                                        item.id == current?.id, modifier.width(408.dp), mv = LocalTvMvIndex.current[item.id],
                                    ) {
                                        if (!TvPlayback.openCurrent(playerConnection, navigator, item.id)) playLiked(false, ordinal)
                                    }
                                } else if (item is LocalItem) {
                                    TvSearchLibraryTile(item, modifier) { handleSearchItemClick(item, playerConnection, navigator) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSearchLibraryTile(item: LocalItem, modifier: Modifier, onClick: () -> Unit) {
    when (item) {
        is Album -> TvMediaTile(item.album.title, item.artists.joinToString(", ") { it.name }, item.album.thumbnailUrl, modifier, onClick = onClick)
        is Artist -> TvMediaTile(item.artist.name, "", item.artist.thumbnailUrl, modifier, round = true, onClick = onClick)
        is Playlist -> TvMediaTile(item.playlist.name, "", item.songThumbnails.firstOrNull(), modifier, onClick = onClick)
        is Song -> TvMediaTile(item.title, item.artists.joinToString(", ") { it.name }, item.thumbnailUrl, modifier, mv = LocalTvMvIndex.current[item.id], onClick = onClick)
    }
}

/* -------------------------- Search -------------------------- */

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvSearchScreen(
    playerConnection: PlayerConnection?,
    initialArtist: String? = null,
    focusRequester: FocusRequester? = null,
    onNavigateUp: (() -> Unit)? = null,
) {
    val navigator = LocalTvNavigator.current
    val tvSearchViewModel: TvSearchViewModel = if (initialArtist == null) hiltViewModel()
        else hiltViewModel(key = "tv-artist-search")
    LaunchedEffect(initialArtist) {
        if (initialArtist != null && tvSearchViewModel.query.value != initialArtist) {
            tvSearchViewModel.filter.value = FILTER_ARTIST
            tvSearchViewModel.updateQuery(initialArtist)
        }
    }
    val query = tvSearchViewModel.query.collectAsState().value
    val filter = tvSearchViewModel.filter.collectAsState().value
    val searchResults = tvSearchViewModel.searchResults.collectAsState().value
    val localResults by tvSearchViewModel.localSearchResults.collectAsState()
    val current by playerConnection?.mediaMetadata?.collectAsState() ?: remember { mutableStateOf(null) }
    val isLoading = tvSearchViewModel.isLoading.collectAsState().value
    val recentSearches = tvSearchViewModel.recentSearches.collectAsState().value

    // Track which item is currently focused
    var focusedItemIndex by remember { mutableStateOf(-1) }

    // Voice search via the remote microphone.
    val context = LocalContext.current
    val voiceManager = remember {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            VoiceCommandEntryPoint::class.java,
        ).voiceCommandManager()
    }
    val isListening by voiceManager.isListening.collectAsState()
    var micErrorMessage by remember { mutableStateOf<String?>(null) }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            micErrorMessage = null
            voiceManager.startListening(RecognitionMode.COMMAND)
        } else {
            micErrorMessage = context.getString(R.string.mic_permission_required)
        }
    }

    fun startVoiceSearch() {
        if (isListening) {
            voiceManager.stopListening()
            return
        }
        val permission = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
        if (permission == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            micErrorMessage = null
            voiceManager.startListening(RecognitionMode.COMMAND)
        } else {
            recordAudioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(Unit) {
        voiceManager.events.collect { event ->
            when (event) {
                is VoiceRecognitionEvent.FinalText -> {
                    if (event.text.isNotBlank()) {
                        tvSearchViewModel.updateQuery(event.text)
                        tvSearchViewModel.onSearchSubmitted(event.text)
                    }
                }
                is VoiceRecognitionEvent.Error -> {
                    if (!event.recoverable) micErrorMessage = event.message
                }
                else -> Unit
            }
        }
    }

    // A pasted playlist share link (or playlist id) opens that playlist instead of searching for it.
    val linkScope = rememberCoroutineScope()
    fun openPlaylistLink(text: String): Boolean {
        val playlistId = PlaylistLinks.playlistId(text) ?: return false
        tvSearchViewModel.query.value = text
        linkScope.launch {
            if (PlaylistLinks.isAlbumPlaylist(playlistId)) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    YouTube.albumSongs(playlistId).getOrNull()
                }?.firstOrNull()?.album?.id?.let { navigator.navigate(TvDestination.Album(it)) }
            } else {
                navigator.navigate(TvDestination.Playlist(playlistId))
            }
        }
        return true
    }

    // Save current query to recent searches when user clicks a result
    val saveQueryToHistory: () -> Unit = {
        if (query.isNotBlank()) {
            tvSearchViewModel.onSearchSubmitted(query)
        }
    }

    val videoIndex = LocalTvMvIndex.current
    val searchGroups = if (query.isNotEmpty() && !isLoading) {
        buildList {
            fun <T : LocalItem> local(section: String, title: String, items: List<T>) {
                searchGroup(section, title, items.take(5), { it.id }) { item, modifier ->
                    TvSearchResultItem(
                        item = item,
                        current = item.id == current?.id,
                        onClick = {
                            saveQueryToHistory()
                            TvEvidence.from(TvEvidence.Origin.SEARCH) { handleSearchItemClick(item, playerConnection, navigator) }
                        },
                        modifier = modifier,
                    )
                }?.let(::add)
            }
            fun <T : YTItem> online(section: String, title: String, items: List<T>) {
                val videoShelf = filter == FILTER_VIDEO || title == YouTubeConstants.SECTION_VIDEOS
                searchGroup(section, title, items, { it.id }) { item, modifier ->
                    TvYTSearchResultItem(
                        item = item,
                        videoShelf = videoShelf,
                        current = item.id == current?.id,
                        onClick = {
                            saveQueryToHistory()
                            if (item is SongItem) videoIndex.select(item, videoShelf)
                            TvEvidence.from(TvEvidence.Origin.SEARCH) {
                                handleYTSearchItemClick(context, item, playerConnection, navigator, videoShelf, withRadio = true)
                            }
                        },
                        modifier = modifier,
                    )
                }?.let(::add)
            }

            local("local-songs", "Local Songs", localResults.filterIsInstance<Song>())
            local("local-artists", "Local Artists", localResults.filterIsInstance<Artist>())
            local("local-albums", "Local Albums", localResults.filterIsInstance<Album>())
            local("local-playlists", "Local Playlists", localResults.filterIsInstance<Playlist>())
            val summary = searchResults.searchSummaryPage
            if (summary != null && filter == null) {
                val sections = tvFocusKeys("online-summary", summary.summaries.map { it.title })
                summary.summaries.forEachIndexed { index, group ->
                    online(sections[index].lazyKey, group.title, group.items.take(10))
                }
            } else {
                online("online-songs", "YouTube Songs", searchResults.ytItems.filterIsInstance<SongItem>().take(5))
                online("online-artists", "YouTube Artists", searchResults.ytItems.filterIsInstance<ArtistItem>().take(5))
                online("online-albums", "YouTube Albums", searchResults.ytItems.filterIsInstance<AlbumItem>().take(5))
                online("online-playlists", "YouTube Playlists", searchResults.ytItems.filterIsInstance<PlaylistItem>().take(5))
                online("online-podcasts", "Podcasts", searchResults.ytItems.filterIsInstance<PodcastItem>())
                online("online-episodes", "Episodes", searchResults.ytItems.filterIsInstance<EpisodeItem>())
            }
        }
    } else emptyList()
    val searchListState = rememberLazyListState()
    val fieldFocus = focusRequester ?: remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    var submitted by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val imeInsets = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(submitted, isLoading, searchGroups.isNotEmpty()) {
        if (submitted && !isLoading) {
            if (searchGroups.isNotEmpty()) {
                searchListState.scrollToItem(3)
                androidx.compose.runtime.withFrameNanos { }
                firstResultFocus.requestFocus()
            }
            submitted = false
        }
    }
    val visit = LocalTvFocusVisit.current
    val saved = visit?.pending
    var firstIndex = 3 // Search field, filters and first result heading.
    searchGroups.forEach { group ->
        restoreTvFocusGroup(group.section, group.rows.map { it.key }, searchListState, firstIndex, columns = group.columns)
        firstIndex += group.rows.chunked(group.columns).size + 1
    }
    LaunchedEffect(saved, isLoading, searchGroups.map { it.section }) {
        if (saved != null && !isLoading && searchGroups.none { it.section == saved.key.section }) {
            searchListState.scrollToItem(0)
            if (visit.pending == saved) {
                visit.cancel()
                fieldFocus.requestFocus()
            }
        }
    }

    LazyColumn(
        state = searchListState,
        modifier = Modifier
            .fillMaxSize().padding(top = TvSpacing.barHeight).clipToBounds()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                    // Only navigate to top bar if focus is on the search bar (first item, index 0)
                    if (!editing && focusedItemIndex == 0 && imeInsets.getBottom(density) == 0) {
                        if (event.nativeKeyEvent.repeatCount == 0) onNavigateUp?.invoke()
                        true
                    } else {
                        false // Let LazyColumn handle normal focus movement
                    }
                } else {
                    false
                }
            },
        contentPadding = PaddingValues(start = TvSpacing.safeHorizontal, top = 6.dp, end = TvSpacing.safeHorizontal, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "search_bar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TvTextField(
                    value = query,
                    onValueChange = { newText ->
                        // Text arriving in one go (paste, or sent from a phone remote) can be a share link.
                        val pasted = newText.length - query.length > 1
                        if (!(pasted && openPlaylistLink(newText))) tvSearchViewModel.updateQuery(newText)
                    },
                    label = stringResource(R.string.search),
                    editing = editing,
                    onEdit = { editing = it; if (it) submitted = false },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = androidx.compose.ui.text.input.ImeAction.Search,
                        showKeyboardOnFocus = false,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onSearch = {
                            if (!openPlaylistLink(query)) {
                                saveQueryToHistory()
                                keyboard?.hide()
                                editing = false
                                submitted = true
                            }
                        },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(fieldFocus)
                        .onFocusChanged { state -> if (state.hasFocus) focusedItemIndex = 0 }
                )
                var micFocused by remember { mutableStateOf(false) }
                IconButton(
                    onClick = { startVoiceSearch() },
                    modifier = Modifier
                        .size(44.dp)
                        .onFocusChanged { state ->
                            micFocused = state.hasFocus
                            if (state.hasFocus) focusedItemIndex = 0
                        }
                        .tvResponse(micFocused)
                        .tvFocusBorder(micFocused, CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = "Voice search",
                        tint = if (isListening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (isListening) {
                Text(
                    text = "Listening…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (micErrorMessage != null) {
                Text(
                    text = micErrorMessage ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        if (query.isEmpty()) {
            // Show recent searches
            if (recentSearches.isNotEmpty()) {
                item(key = "recent_header") {
                    Text(
                        text = stringResource(R.string.recent_searches),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                items(recentSearches.take(7), key = { it }) { recentQuery ->
                    TvRecentSearchItem(
                        query = recentQuery,
                        onClick = {
                            tvSearchViewModel.onSearchSubmitted(recentQuery)
                            tvSearchViewModel.updateQuery(recentQuery)
                        },
                        modifier = Modifier.onFocusChanged { state -> if (state.hasFocus) focusedItemIndex = 1 }
                    )
                }
                item(key = "clear_recent") {
                    TvSecondaryButton(stringResource(R.string.clear_search_history)) {
                        fieldFocus.requestFocus()
                        tvSearchViewModel.clearRecentSearches()
                    }
                }
            } else {
                item(key = "empty_recent") {
                    Text(
                        text = "Enter search query",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            item(key = "filter_chips") {
                val filters = listOf(
                    null to R.string.filter_all, FILTER_SONG to R.string.filter_songs,
                    FILTER_VIDEO to R.string.filter_videos, FILTER_ALBUM to R.string.filter_albums,
                    FILTER_ARTIST to R.string.filter_artists,
                    FILTER_COMMUNITY_PLAYLIST to R.string.filter_community_playlists,
                    FILTER_FEATURED_PLAYLIST to R.string.filter_featured_playlists,
                    FILTER_PODCAST to R.string.podcasts,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    items(filters, key = { it.second }) { (value, label) ->
                        TvTab(stringResource(label), filter == value, Modifier.onFocusChanged {
                            if (it.isFocused) focusedItemIndex = 1
                        }) {
                            if (value != filter) {
                                tvSearchViewModel.filter.value = value
                                tvSearchViewModel.updateQuery(query)
                            }
                        }
                    }
                }
            }
            if (isLoading) item(key = "loading") {
                TvLoadingScreen(message = stringResource(R.string.tv_loading))
            }
            if (!isLoading && searchResults.failed) item(key = "search_error") {
                TvErrorScreen(stringResource(R.string.error_loading), onRetry = {
                    fieldFocus.requestFocus()
                    tvSearchViewModel.updateQuery(query)
                })
            }

            searchGroups.forEach { group ->
                item(key = "heading:${group.section}") {
                    Text(
                        text = group.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                itemsIndexed(group.rows.chunked(group.columns), key = { _, row -> row.first().key.lazyKey }) { lineIndex, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        row.forEachIndexed { column, entry ->
                            val index = lineIndex * group.columns + column
                            entry.content(
                                Modifier.weight(1f).tvFocusItem(entry.key, index)
                                    .then(if (index == 0 && group == searchGroups.first()) Modifier.focusRequester(firstResultFocus) else Modifier)
                                    .onFocusChanged { if (it.hasFocus) focusedItemIndex = 2 },
                            )
                        }
                        if (row.size < group.columns) Spacer(Modifier.weight(1f))
                    }
                }
            }

            if (!isLoading && !searchResults.failed && searchGroups.isEmpty()) {
                item(key = "no_results") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 32.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.no_results_found),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TvPrimaryButton(stringResource(R.string.search)) {
                            fieldFocus.requestFocus()
                            editing = true
                        }
                    }
                }
            }
        }
    }
}

private data class TvSearchRow(val key: TvFocusKey, val content: @Composable (Modifier) -> Unit)
private data class TvSearchGroup(val section: String, val title: String, val rows: List<TvSearchRow>, val columns: Int)

private fun <T> searchGroup(
    section: String,
    title: String,
    items: List<T>,
    id: (T) -> String,
    content: @Composable (T, Modifier) -> Unit,
): TvSearchGroup? {
    if (items.isEmpty()) return null
    val keys = tvFocusKeys(section, items.map(id))
    return TvSearchGroup(section, title, items.mapIndexed { index, item ->
        TvSearchRow(keys[index]) { modifier -> content(item, modifier) }
    }, columns = if (items.all { it is Song || it is SongItem }) 2 else 1)
}

@Composable
fun TvRecentSearchItem(query: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val isFocusedState = remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val bringIntoViewRequester = remember { BringIntoViewRequester() }

    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoViewRequester)
            .onFocusChanged {
                isFocusedState.value = it.isFocused
                if (it.isFocused) scope.launch { bringIntoViewRequester.bringIntoView() }
            }
            .tvResponse(isFocusedState.value, wide = true),
        shape = TvShape.control,
        color = if (isFocusedState.value) tvFocusSurface else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (isFocusedState.value) tvFocusContent else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painterResource(R.drawable.search),
                contentDescription = "Search",
                tint = androidx.compose.material3.LocalContentColor.current,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = query,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun TvSearchResultItem(item: LocalItem, onClick: () -> Unit, modifier: Modifier = Modifier, current: Boolean) {
    val subtitle = when (item) {
        is Artist -> item.songCount.toString()
        is Album -> item.artists.joinToString(", ") { it.name }
        is Playlist -> item.songCount.toString()
        is Song -> item.artists.joinToString(", ") { it.name }
    }
    TvTrackRow(item.title, subtitle, item.thumbnailUrl, null, current, modifier,
        mv = if (item is Song) LocalTvMvIndex.current[item.id] else null, onClick = onClick)
}

@Composable
private fun TvYTSearchResultItem(item: YTItem, onClick: () -> Unit, modifier: Modifier = Modifier, current: Boolean, videoShelf: Boolean) {
    TvTrackRow(
        item.title, item.tvSubtitle, item.thumbnail,
        (item as? SongItem)?.duration?.let { makeTimeString(it * 1000L) },
        current, modifier, mv = tvMv(item as? SongItem, videoShelf), onClick = onClick,
    )
}

fun handleSearchItemClick(
    item: LocalItem,
    playerConnection: PlayerConnection?,
    navigator: TvNavigator,
) {
    when (item) {
        is Song -> TvPlayback.playLibrarySong(playerConnection, navigator, item)
        is Album -> navigator.navigate(TvDestination.Album(item.id))
        is Artist -> navigator.navigate(TvDestination.Artist(item.id))
        is Playlist -> navigator.navigate(TvDestination.Playlist(item.id))
    }
}

fun handleYTSearchItemClick(
    context: Context,
    item: YTItem,
    playerConnection: PlayerConnection?,
    navigator: TvNavigator,
    videoShelf: Boolean = false,
    withRadio: Boolean = false,
) {
    when (item) {
        is SongItem -> TvPlayback.playVideoOrSong(context, playerConnection, navigator, item, videoShelf, withRadio)
        is AlbumItem -> navigator.navigate(TvDestination.Album(item.browseId, item))
        is ArtistItem -> {
            item.id?.let { artistId ->
                navigator.navigate(TvDestination.Artist(artistId))
            }
        }
        is PlaylistItem -> {
            navigator.navigate(TvDestination.Playlist(item.id))
        }
        is EpisodeItem -> TvPlayback.playYtItem(context, playerConnection, navigator, item)
        is PodcastItem -> {
            item.id?.let { podcastId ->
                navigator.navigate(TvDestination.Playlist(podcastId))
            }
        }
        else -> {}
    }
}

/* -------------------------- Shared rows -------------------------- */

@Composable
fun SongRow(
    title: String,
    songs: List<Song>,
    onSongClick: (Song) -> Unit,
    modifier: Modifier = Modifier,
    onItemFocused: ((FocusedItemInfo?) -> Unit)? = null,
    focusSection: String = title,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Section header with underline
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Box(
                modifier = Modifier
                    .width(80.dp)
                    .height(2.dp)
                    .background(
                        brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                            )
                        ),
                        shape = RoundedCornerShape(1.5.dp)
                    )
            )
        }
        TvShelf(
            section = focusSection,
            items = songs.distinctBy { it.id },
            id = { it.id },
            modifier = Modifier.fillMaxWidth(),
        ) { song, itemModifier ->
                MediaCard(
                    title = song.song.title,
                    subtitle = song.artists.joinToString(", ") { it.name },
                    thumbnailUrl = song.song.thumbnailUrl,
                    onClick = { onSongClick(song) },
                    onFocusChanged = onItemFocused,
                    modifier = itemModifier,
                )
        }
    }
}

/**
 * TV-friendly card. Visually responds to D-pad focus with a colored border,
 * a subtle scale-up, and asks the parent lazy row/column to scroll it into
 * view via [BringIntoViewRequester].
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MediaCard(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    onClick: () -> Unit,
    isRound: Boolean = false,
    onFocusChanged: ((FocusedItemInfo?) -> Unit)? = null,
    artistId: String? = null,
    description: String = "",
    subscriberCountText: String? = null,
    monthlyListenerCount: String? = null,
    modifier: Modifier = Modifier,
) {
    TvMediaTile(title, subtitle, thumbnailUrl, modifier, round = isRound, onFocused = {
        onFocusChanged?.invoke(
            FocusedItemInfo(
                title, subtitle, description, thumbnailUrl,
                type = if (isRound) "Artist" else "Song", artistId = artistId,
                subscriberCountText = subscriberCountText, monthlyListenerCount = monthlyListenerCount,
            ),
        )
    }, onClick = onClick)
}

@Composable
fun LocalItemRow(
    title: String,
    localItems: List<LocalItem>,
    playerConnection: PlayerConnection?,
    modifier: Modifier = Modifier,
    onItemFocused: ((FocusedItemInfo?) -> Unit)? = null,
    focusSection: String = title,
) {
    val navigator = LocalTvNavigator.current
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Section header with underline
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Box(
                modifier = Modifier
                    .width(80.dp)
                    .height(3.dp)
                    .background(
                        brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                            )
                        ),
                        shape = RoundedCornerShape(1.5.dp)
                    )
            )
        }
        TvShelf(
            section = focusSection,
            items = localItems.distinctBy { it.id },
            id = { it.id },
            modifier = Modifier.fillMaxWidth(),
        ) { item, itemModifier ->
                when (item) {
                    is Artist -> MediaCard(
                        title = item.artist.name,
                        subtitle = "${item.songCount} songs",
                        thumbnailUrl = item.artist.thumbnailUrl,
                        onClick = { navigator.navigate(TvDestination.Artist(item.id)) },
                        isRound = true,
                        onFocusChanged = onItemFocused,
                        artistId = item.id.takeIf { item.artist.isYouTubeArtist },
                        subscriberCountText = item.artist.subscriberCountText,
                        modifier = itemModifier,
                    )
                    is Album -> MediaCard(
                        title = item.album.title,
                        subtitle = item.artists.joinToString(", ") { it.name },
                        thumbnailUrl = item.album.thumbnailUrl,
                        onClick = { navigator.navigate(TvDestination.Album(item.id)) },
                        modifier = itemModifier,
                        onFocusChanged = onItemFocused,
                    )
                    is Playlist -> MediaCard(
                        title = item.playlist.name,
                        subtitle = "${item.songCount} songs",
                        thumbnailUrl = item.thumbnails.firstOrNull(),
                        onClick = { navigator.navigate(TvDestination.Playlist(item.id)) },
                        modifier = itemModifier,
                        onFocusChanged = onItemFocused,
                    )
                    is Song -> MediaCard(
                        title = item.song.title,
                        subtitle = item.artists.joinToString(", ") { it.name },
                        thumbnailUrl = item.song.thumbnailUrl,
                        onClick = { TvPlayback.playLibrarySong(playerConnection, navigator, item) },
                        modifier = itemModifier,
                        onFocusChanged = onItemFocused,
                    )
                }
        }
    }
}



@Composable
fun TvSettingsCategoryItem(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    accent: Color? = null,
) {
    TvSettingAction(title, subtitle, modifier, icon, onClick)
}

@Composable
private fun TvSettingAction(
    title: String,
    subtitle: String,
    modifier: Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 44.dp).tvResponse(focused, wide = true)
            .onFocusChanged { focused = it.isFocused },
        shape = TvShape.control,
        color = if (focused) tvFocusSurface else MaterialTheme.colorScheme.surface,
        contentColor = if (focused) tvFocusContent else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TvSettingsSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TvSettingsScreen(
    onBackClick: () -> Unit,
    onAppearanceClick: () -> Unit = {},
    onAccountClick: () -> Unit = {},
    onPlaybackClick: () -> Unit = {},
    onContentClick: () -> Unit = {},
    onStorageClick: () -> Unit = {},
    onSystemClick: () -> Unit = {},
    onProjectivyPreviewsClick: () -> Unit = {},
    onUpdaterClick: () -> Unit = {},
    onAboutClick: () -> Unit = {},
    onLastFMClick: () -> Unit = {},
    focusRequester: FocusRequester? = null,
    onNavigateUp: (() -> Unit)? = null,
) {
    val (innerTubeCookie, _) = rememberPreference(
        com.auramusic.app.constants.InnerTubeCookieKey,
        "",
    )
    val (innerTubeOAuthToken, _) = rememberPreference(
        com.auramusic.app.constants.InnerTubeOAuthTokenKey,
        "",
    )
    val isLoggedIn = remember(innerTubeCookie, innerTubeOAuthToken) {
        !com.auramusic.innertube.utils.parseCookieString(innerTubeCookie)["SAPISID"].isNullOrBlank() ||
            innerTubeOAuthToken.isNotBlank()
    }

    val entries = buildList {
        add(TvSettingEntry("account", stringResource(R.string.account), if (isLoggedIn) "Manage your YouTube Music account" else "Sign in to sync your library", Icons.Filled.Person, onAccountClick))
        add(TvSettingEntry("lastfm", "Last.fm", "Scrobbling and listening history", Icons.Filled.MusicNote, onLastFMClick))
        add(TvSettingEntry("appearance", stringResource(R.string.appearance), "Theme, colors, and display settings", Icons.Filled.Palette, onAppearanceClick))
        add(TvSettingEntry("playback", stringResource(R.string.tv_playback), "Audio quality and playback behavior", Icons.Filled.MusicNote, onPlaybackClick))
        add(TvSettingEntry("content", stringResource(R.string.content), "Sync settings and content filters", Icons.Filled.Tune, onContentClick))
        add(TvSettingEntry("storage", stringResource(R.string.storage), "Manage cache and stored data", Icons.Filled.Storage, onStorageClick))
        add(TvSettingEntry("system", stringResource(R.string.settings_section_system), "HDMI-CEC, auto-play, screensaver and audio output", Icons.Filled.Tune, onSystemClick))
        add(TvSettingEntry("previews", "Projectivy Previews", "Focused-card artwork and playback indicator", Icons.Filled.PlayArrow, onProjectivyPreviewsClick))
        if (!BuildConfig.PROJECTOR_BUILD) add(TvSettingEntry("updater", "Check for updates", "Look for a newer version", Icons.Filled.Refresh, onUpdaterClick))
        add(TvSettingEntry("about", stringResource(R.string.about), "App version, licenses, and information", Icons.Filled.Info, onAboutClick))
    }
    val keys = tvFocusKeys("settings", entries.map { it.id })
    val state = rememberLazyListState()
    val focusedId = rememberSaveable { mutableStateOf("account") }
    restoreTvFocusGroup("settings", keys, state)
    Row(
        Modifier.fillMaxSize().padding(
            start = TvSpacing.safeHorizontal, end = TvSpacing.safeHorizontal,
            top = TvSpacing.barHeight + 12.dp, bottom = 20.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(36.dp),
    ) {
        Column(Modifier.weight(0.28f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            TvSettingDescription(entries, focusedId)
        }
        // The row already draws focus and centre-key feedback. Avoid a second
        // animated Material state layer on every repeat of the direction key.
        CompositionLocalProvider(LocalRippleConfiguration provides null) {
            LazyColumn(Modifier.weight(0.72f), state = state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(entries, key = { index, _ -> keys[index].lazyKey }) { index, entry ->
                    TvSettingAction(
                        entry.title, "",
                        Modifier.tvFocusItem(keys[index], index)
                            .then(if (index == 0 && focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                            .onFocusChanged { if (it.isFocused) focusedId.value = entry.id }
                            .onPreviewKeyEvent { event ->
                                if (index == 0 && event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                                    if (event.nativeKeyEvent.repeatCount == 0) onNavigateUp?.invoke()
                                    true
                                } else false
                            },
                        entry.icon, entry.open,
                    )
                }
            }
        }
    }
}

// Observe selection here so focus movement doesn't rebuild the entries, keys and lazy list.
@Composable
private fun TvSettingDescription(entries: List<TvSettingEntry>, focusedId: androidx.compose.runtime.State<String>) {
    Text(
        entries.firstOrNull { it.id == focusedId.value }?.description.orEmpty(),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private data class TvSettingEntry(
    val id: String,
    val title: String,
    val description: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val open: () -> Unit,
)

@Composable
 fun TvAppearanceSettingsScreen(
     onBackClick: () -> Unit,
     focusRequester: FocusRequester? = null,
     onNavigateUp: (() -> Unit)? = null,
 ) {
     BackHandler { onBackClick() }
     val (darkMode, onDarkModeChange) = rememberEnumPreference(DarkModeKey, DarkMode.AUTO)
      val (selectedFont, onSelectedFontChange) = rememberEnumPreference(
          com.auramusic.app.constants.SelectedFontKey,
          com.auramusic.app.ui.screens.settings.AppFont.MANROPE,
      )
      val (fontScale, onFontScaleChange) = rememberPreference(FontScaleKey, defaultValue = 1.15f)
      val (fontBoldness, onFontBoldnessChange) = rememberPreference(FontBoldnessKey, defaultValue = 0f)
      val (uiScale, onUiScaleChange) = rememberPreference(
          com.auramusic.app.constants.UiScaleKey,
          defaultValue = 1f,
      )

     val dynamicThemeSupported = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
     val dynamicThemeState: MutableState<Boolean> = if (dynamicThemeSupported) {
         rememberPreference(com.auramusic.app.constants.DynamicThemeKey, defaultValue = true)
     } else {
         remember { mutableStateOf(false) }
     }
     val (selectedThemeColorInt, onSelectedThemeColorChange) = rememberPreference(
         com.auramusic.app.constants.SelectedThemeColorKey,
         defaultValue = com.auramusic.app.ui.theme.DefaultThemeColor.toArgb(),
     )
     val backButtonFocus = focusRequester ?: remember { FocusRequester() }
     var backButtonFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { backButtonFocus.requestFocus() }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize().padding(top = TvSpacing.barHeight)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                    if (backButtonFocused) {
                        onNavigateUp?.invoke()
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            },
        contentPadding = PaddingValues(start = 32.dp, top = 6.dp, end = 32.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(32.dp)
                        .focusRequester(backButtonFocus)
                        .onFocusChanged {
                            backButtonFocused = it.isFocused
                        }
                        .tvResponse(backButtonFocused)
                        .tvFocusBorder(backButtonFocused, CircleShape),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Text(
                    text = "Appearance",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )

                Spacer(modifier = Modifier.size(32.dp)) // Balance the back button
            }
        }

        item {
            Text(
                text = "THEME",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }

        // Dark mode options
        item {
            TvSettingsCategoryItem(
                title = "Dark Theme",
                subtitle = when (darkMode) {
                    DarkMode.ON -> "Always dark"
                    DarkMode.OFF -> "Always light"
                    DarkMode.AUTO -> "System night mode or local 22:00–05:00"
                },
                onClick = {
                    val newMode = when (darkMode) {
                        DarkMode.ON -> DarkMode.OFF
                        DarkMode.OFF -> DarkMode.AUTO
                        DarkMode.AUTO -> DarkMode.ON
                    }
                    onDarkModeChange(newMode)
                },
                icon = Icons.Filled.DarkMode,
            )
        }

        // Dynamic theme if supported
        if (dynamicThemeSupported) {
            item {
                TvSettingsCategoryItem(
                    title = "Dynamic Colors",
                    subtitle = if (dynamicThemeState.value) {
                        "Using system wallpaper colors"
                    } else {
                        "Using selected theme color below"
                    },
                    onClick = { dynamicThemeState.value = !dynamicThemeState.value },
                    icon = Icons.Filled.Palette,
                )
            }
        }

        // When dynamic colors are off (or unsupported) show a color picker
        // so the toggle has a visible effect even on TV devices that don't
        // expose system wallpaper colors.
        if (!dynamicThemeSupported || !dynamicThemeState.value) {
            item {
                TvThemeColorPickerRow(
                    selectedColorInt = selectedThemeColorInt,
                    onColorSelected = { onSelectedThemeColorChange(it) },
                )
            }
        }

        item {
            Text(
                text = "FONTS",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }

        item {
            TvSettingsCategoryItem(
                title = "App Font",
                subtitle = when (selectedFont) {
                    com.auramusic.app.ui.screens.settings.AppFont.DEFAULT -> "Default"
                    com.auramusic.app.ui.screens.settings.AppFont.OUTFIT -> "Outfit"
                    com.auramusic.app.ui.screens.settings.AppFont.MANROPE -> "Manrope"
                    com.auramusic.app.ui.screens.settings.AppFont.SPACE_GROTESK -> "Space Grotesk"
                },
                onClick = {
                    val fonts = com.auramusic.app.ui.screens.settings.AppFont.values()
                    val nextIndex = (fonts.indexOf(selectedFont) + 1) % fonts.size
                    onSelectedFontChange(fonts[nextIndex])
                },
                icon = Icons.Filled.Tune,
            )
        }

        item {
            TvSliderRow(
                title = "Font Size",
                subtitle = "${(fontScale * 100).toInt()}%",
                value = fontScale,
                // Reaching further than a phone has to: this is read from a sofa, and
                // the top of the phone's range is still small from there.
                valueRange = 0.8f..2.5f,
                steps = 16,
                onValueChange = onFontScaleChange,
            )
        }

        item {
            TvSliderRow(
                title = "Interface Size",
                subtitle = "${(uiScale * 100).toInt()}%",
                value = uiScale,
                // Scales the whole screen - spacing, artwork, every target - rather
                // than the text alone, for a television whose own display size is
                // already at its smallest and cannot be raised any further.
                valueRange = 0.8f..1.6f,
                steps = 7,
                onValueChange = onUiScaleChange,
            )
        }

        item {
            TvSliderRow(
                title = "Font Boldness",
                subtitle = "${(fontBoldness * 100).toInt()}%",
                value = fontBoldness,
                valueRange = 0f..1f,
                steps = 9,
                onValueChange = onFontBoldnessChange,
            )
        }
    }
}

private val TvThemeColorPresets: List<androidx.compose.ui.graphics.Color> = listOf(
    com.auramusic.app.ui.theme.DefaultThemeColor, // brand red
    androidx.compose.ui.graphics.Color(0xFF1DB954), // green
    androidx.compose.ui.graphics.Color(0xFF1E88E5), // blue
    androidx.compose.ui.graphics.Color(0xFF8E24AA), // purple
    androidx.compose.ui.graphics.Color(0xFFFB8C00), // orange
    androidx.compose.ui.graphics.Color(0xFF00ACC1), // teal
    androidx.compose.ui.graphics.Color(0xFFEC407A), // pink
)

@Composable
private fun TvThemeColorPickerRow(
    selectedColorInt: Int,
    onColorSelected: (Int) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp)),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "Theme color",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Pick the seed color used to generate your TV theme.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvThemeColorPresets.forEach { color ->
                    val argb = color.toArgb()
                    val isSelected = argb == selectedColorInt
                    var focused by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(color)
                            .onFocusChanged { focused = it.isFocused }
                            .border(
                                width = when {
                                    focused -> 2.dp
                                    isSelected -> 1.5.dp
                                    else -> 0.dp
                                },
                                color = when {
                                    focused -> MaterialTheme.colorScheme.primary
                                    isSelected -> MaterialTheme.colorScheme.onSurface
                                    else -> Color.Transparent
                                },
                                shape = CircleShape,
                            )
                            .clickable { onColorSelected(argb) },
                    )
                }
            }
        }
    }
}
