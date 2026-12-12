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
import com.auramusic.app.viewmodels.HomeViewModel
import com.auramusic.app.viewmodels.LibraryAlbumsViewModel
import com.auramusic.app.viewmodels.LibraryArtistsViewModel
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
import com.auramusic.innertube.pages.HomePage
import com.auramusic.app.constants.DarkModeKey
import com.auramusic.app.ui.screens.settings.DarkMode
import com.auramusic.app.ui.screens.settings.AppFont
import com.auramusic.app.constants.CheckForUpdatesKey
import com.auramusic.app.utils.ReleaseInfo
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
 fun TvApp(playerConnection: PlayerConnection?) {
     val windowInfo = LocalWindowInfo.current
     val inputMode = LocalInputModeManager.current
     LaunchedEffect(windowInfo, inputMode) {
         snapshotFlow { windowInfo.isWindowFocused }.first { it }
         if (inputMode.inputMode == InputMode.Touch) inputMode.requestInputMode(InputMode.Keyboard)
     }
     val sectionState = remember { mutableStateOf<TvSection>(TvSection.HOME) }
     val navigator = rememberTvNavigator()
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
    // When the player screen is fullscreen the top bar is hidden entirely so
    // video/lyrics reach every edge of the display.
    var playerFullscreen by remember { mutableStateOf(false) }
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
      val goBack: () -> Unit = {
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

      // Keep screen on when "Do not sleep" is enabled — must stay on across ALL
      // TV screens (home, search, detail...), not only while playing. Otherwise the
      // Android TV home tiles / Dream reappear after inactivity on non-player screens.
      val (keepScreenOnPref, _) = rememberPreference(com.auramusic.app.constants.KeepScreenOn, false)
      DisposableEffect(keepScreenOnPref) {
          val activity = view.context as? android.app.Activity
          val window = activity?.window
          if (keepScreenOnPref) {
              window?.addFlags(
                  android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                  android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                  android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
              )
              view.keepScreenOn = true
              // Disable TV screensaver while music is playing
              try {
                  val uiModeManager = activity?.getSystemService(android.content.Context.UI_MODE_SERVICE) as? android.app.UiModeManager
                  uiModeManager?.disableCarMode(0)
              } catch (_: Exception) {}
          } else {
              window?.clearFlags(
                  android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                  android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                  android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
              )
              view.keepScreenOn = false
          }
           onDispose {
               window?.clearFlags(
                   android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                   android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                   android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
               )
               view.keepScreenOn = false
           }
      }

      // TV screensaver: show a dimmed now-playing overlay after a period of idle input.
      var isScreensaverActive by remember { mutableStateOf(false) }
      // The dimming, which is the other half of going quiet: the screen is still
      // there, just quieter, and any key brings it back. Separate from the
      // screensaver because that one replaces what is on screen with what is
      // playing, and this must not - whatever the listener was looking at is
      // still what they left, a little further away.
      var isDimmed by remember { mutableStateOf(false) }
      val lastInteraction = remember { mutableStateOf(System.currentTimeMillis()) }
      val idleTimeoutMs = 120_000L
      // How long the room is left alone before the screen is turned down, and whether
      // it happens at all. Both are the listener's to choose: the useful number is
      // whatever room the television is in, and a room that does not want it dimmed
      // at all should not have to wait the timer out to say so.
      val (dimOnIdlePref, _) = rememberPreference(
          com.auramusic.app.constants.TvDimOnIdleKey,
          defaultValue = true,
      )
      val (dimIdleSecondsPref, _) = rememberPreference(
          com.auramusic.app.constants.TvDimIdleSecondsKey,
          defaultValue = 60,
      )
      val dimIdleTimeoutMs = (dimIdleSecondsPref.coerceIn(15, 600) * 1000L)
      val (dimAmountPref, _) = rememberPreference(
          com.auramusic.app.constants.TvDimAmountKey,
          defaultValue = 62,
      )
      val resetIdle: () -> Unit = {
          lastInteraction.value = System.currentTimeMillis()
          if (isScreensaverActive) isScreensaverActive = false
          isDimmed = false
      }
       LaunchedEffect(Unit) {
          while (true) {
              delay(1000)
              val idleFor = System.currentTimeMillis() - lastInteraction.value
              // Whatever is on screen - a shelf, a video, lyrics, nothing playing
              // at all - dims the same way. It is the room going quiet, not the
              // music.
              if (dimOnIdlePref && !isDimmed && !isScreensaverActive && idleFor > dimIdleTimeoutMs) {
                  isDimmed = true
              }
              val hasSong = currentSong != null || currentMediaMetadata != null
              val isVideoSong = currentMediaMetadata?.isVideoSong == true
              if (hasSong && !isVideoSong && !isScreensaverActive &&
                  System.currentTimeMillis() - lastInteraction.value > idleTimeoutMs
              ) {
                  isScreensaverActive = true
              }
          }
      }

      val screensaverView = LocalView.current
      val screensaverContext = LocalContext.current
      // Keep screen on while in-app screensaver is visible to prevent the
      // Android TV Dream / home tiles from appearing over our dimmed overlay.
      // Use both window flag and view.keepScreenOn for robustness on Android TV.
      DisposableEffect(isScreensaverActive) {
          val activity = screensaverContext as? android.app.Activity
          val window = activity?.window
          if (isScreensaverActive) {
              window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
              screensaverView.keepScreenOn = true
          }
          onDispose {
              if (!keepScreenOnPref) {
                  window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                  screensaverView.keepScreenOn = false
              }
          }
      }

      // Fetch video in background even without opening the player, so when the
      // user later opens the player the video is already playing (not just audio).
      // This makes home taps behave like search — video mode is enabled via the
      // WatchEndpoint flow even when TvPlayer isn't composed.
      val (videoModeBackgroundPref, _) = rememberPreference(com.auramusic.app.constants.VideoModeEnabledKey, true)
      LaunchedEffect(currentMediaMetadata?.id, videoModeBackgroundPref) {
          val metadata = currentMediaMetadata ?: return@LaunchedEffect
          val pc = playerConnection ?: return@LaunchedEffect
          if (!videoModeBackgroundPref) return@LaunchedEffect
          if (!metadata.isVideoSong) return@LaunchedEffect
          if (pc.videoModeEnabled.value && pc.currentVideoId.value != null) return@LaunchedEffect
          kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
              try {
                  kotlinx.coroutines.delay(400)
                  val currentId = pc.mediaMetadata.value?.id
                  if (currentId != metadata.id) return@withContext
                  if (pc.videoModeEnabled.value) return@withContext
                  val available = pc.service.checkVideoAvailability(metadata.id)
                  val currentId2 = pc.mediaMetadata.value?.id
                  if (currentId2 == metadata.id && available) {
                      pc.enableVideoMode(true)
                  }
              } catch (_: Exception) {}
          }
      }

      // Handle keyboard shortcuts for TV remote
      val onPreviewKeyEvent: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { event ->
          if (event.type == KeyEventType.KeyDown) {
              when (event.key) {
                  Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
                  Key.DirectionCenter, Key.Enter -> focusVisit.noteInput()
              }
              if (isDimmed) {
                  // Any key at all lifts the dim, including one that goes nowhere
                  // else: the point is that the listener moved, not that they moved
                  // to something in particular.
                  isDimmed = false
              }
              if (isScreensaverActive) {
                  // Any key press dismisses the screensaver and resumes where the
                  // user left off (focus is preserved underneath the overlay).
                  isScreensaverActive = false
                  lastInteraction.value = System.currentTimeMillis()
                  true
              } else {
                  resetIdle()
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

       CompositionLocalProvider(
           LocalTvNavigator provides navigator,
           LocalTvFocusVisit provides focusVisit,
       ) {
         Surface(
             modifier = Modifier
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
                       if (currentDestination !is TvDestination.Player) playerFullscreen = false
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
                         is TvDestination.Player -> TvPlayerScreen(
                             playerConnection = playerConnection,
                             isFullScreen = playerFullscreen,
                             onFullScreenChange = { playerFullscreen = it },
                         )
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
                                             playerConnection = playerConnection,
                                             onBackClick = { navigator.popBack() },
                                             focusRequester = overlayFocusRequester,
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
                         isPlaying = isPlayingState.value,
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
                         onTogglePlaying = { playerConnection?.togglePlayPause() },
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
                         TvBrowseQueue(playerConnection, browseAudioQueue, browseVideoQueue, videoUiState.session?.videoId) {
                             browseQueueOpen = false
                             if (hasQueue) runCatching { queueFocusRequester.requestFocus() }
                             else topBarFocusRequester.requestFocus()
                         }
                     }
                 }

                  // TV screensaver overlay (now-playing + album art, dimmed).
                  // Dismissed by any key press via the root onPreviewKeyEvent above,
                  // which preserves the underlying focus/position.
                  if (isScreensaverActive) {
                      TvScreensaver(
                          playerConnection = playerConnection,
                          onDismiss = { isScreensaverActive = false },
                      )
                  }

                  // The dim, over the whole app and over the screensaver as well.
                  // Drawn last so nothing in the app sits on top of it, and given
                  // no focus of its own so the key that lifts it reaches the root
                  // handler rather than being swallowed here.
                  androidx.compose.animation.AnimatedVisibility(
                      visible = isDimmed,
                      enter = androidx.compose.animation.fadeIn(
                          animationSpec = androidx.compose.animation.core.tween(1200),
                      ),
                      exit = androidx.compose.animation.fadeOut(
                          animationSpec = androidx.compose.animation.core.tween(250),
                      ),
                  ) {
                      Box(
                          modifier = Modifier
                              .fillMaxSize()
                              // Enough to take the glare off a room, not enough to
                              // lose the screen: a shelf is still readable, a video
                              // still visible, so this is a dimmer and not a blank.
                              .background(Color.Black.copy(alpha = dimAmountPref.coerceIn(0, 100) / 100f)),
                      )
                  }
              }
         }
     }
 }



@Composable
private fun TvTopBar(
    section: TvSection,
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
            visit?.pending == null && visit?.usedRemote != true
        ) {
            initialFocusGranted = topBarFocus.requestFocus()
        }
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(TvSpacing.barHeight)
            .background(MaterialTheme.colorScheme.background),
    ) {
        val compact = maxWidth < 790.dp
        Row(
            Modifier.fillMaxSize()
                .padding(horizontal = TvSpacing.safeHorizontal)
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
            Icon(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(26.dp),
            )
            if (!compact) {
                Text(
                    if (BuildConfig.PROJECTOR_BUILD) stringResource(R.string.app_name) else "AuraMusic",
                    Modifier.padding(end = 22.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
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
                    modifier = Modifier.width(if (compact) 40.dp else 192.dp)
                        .height(40.dp).focusRequester(miniFocus)
                        .onFocusChanged { miniFocused = it.isFocused },
                    shape = RoundedCornerShape(6.dp),
                    color = if (miniFocused) TvFocusFill else MaterialTheme.colorScheme.surface,
                    contentColor = if (miniFocused) TvFocusInk else MaterialTheme.colorScheme.onSurface,
                ) {
                    Row(
                        Modifier.padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TvCover(thumbnail, Modifier.size(32.dp), description = if (compact) title else null)
                        if (!compact) Column {
                            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                TvPlayerControlButton(
                    onClick = onTogglePlaying,
                    icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                    size = 36.dp,
                )
            }
            if (showQueue) {
                TvPlayerControlButton(
                    onClick = onOpenQueue,
                    icon = Icons.AutoMirrored.Filled.QueueMusic,
                    contentDescription = stringResource(R.string.queue),
                    size = 36.dp,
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
        modifier.height(88.dp).padding(horizontal = TvSpacing.safeHorizontal, vertical = 4.dp),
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
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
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
    val viewModel: HomeViewModel = hiltViewModel()
    val quickPicks = viewModel.quickPicks.collectAsState().value
    val forgottenFavorites = viewModel.forgottenFavorites.collectAsState().value
    val keepListening = viewModel.keepListening.collectAsState().value
    val similarRecommendations = viewModel.similarRecommendations.collectAsState().value
    val accountPlaylists = viewModel.accountPlaylists.collectAsState().value
    val homePage = viewModel.homePage.collectAsState().value
    val explorePage = viewModel.explorePage.collectAsState().value
    val pinnedSpeedDialItems = viewModel.pinnedSpeedDialItems.collectAsState().value
    val communityPlaylists = viewModel.communityPlaylists.collectAsState().value
    val isRefreshing = viewModel.isRefreshing.collectAsState().value
    val isLoading = viewModel.isLoading.collectAsState().value
    val nowPlaying by playerConnection?.mediaMetadata?.collectAsState() ?: remember { mutableStateOf(null) }
    val homeFocus = focusRequester ?: remember { FocusRequester() }
    val visit = LocalTvFocusVisit.current
    val homeListState = rememberLazyListState()
    val sections = homePage?.sections.orEmpty().filter { it.items.isNotEmpty() }
    val youtubeShelves = tvFocusKeys("youtube-home", sections.map { it.title }).map { it.lazyKey }
    val similarShelves = tvFocusKeys("similar", similarRecommendations.orEmpty().map { it.title.id }).map { it.lazyKey }
    val shelves = buildList {
        if (isRefreshing) add("refresh")
        if (pinnedSpeedDialItems.isNotEmpty()) add("speed_dial")
        if (!quickPicks.isNullOrEmpty()) add("quick_picks")
        if (!forgottenFavorites.isNullOrEmpty()) add("forgotten_favorites")
        if (!keepListening.isNullOrEmpty()) add("keep_listening")
        addAll(similarShelves)
        if (!accountPlaylists.isNullOrEmpty()) add("account_playlists")
        addAll(youtubeShelves)
        if (!communityPlaylists.isNullOrEmpty()) add("community_playlists")
    }
    restoreTvShelfPosition(shelves, homeListState, ready = !isLoading && !isRefreshing)
    val hasCards = shelves.any { it != "refresh" }
    val windowFocused = LocalWindowInfo.current.isWindowFocused &&
        LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var initialCardFocused by remember(visit) { mutableStateOf(false) }
    LaunchedEffect(windowFocused, hasCards, isLoading, playerConnection != null, visit) {
        if (!windowFocused || initialCardFocused || visit?.pending != null || visit?.usedRemote == true) {
            return@LaunchedEffect
        }
        if (hasCards) {
            snapshotFlow {
                homeListState.layoutInfo.visibleItemsInfo.any { it.key != "refresh" }
            }.first { it }
        } else if (isLoading || playerConnection == null) {
            return@LaunchedEffect
        }
        androidx.compose.runtime.withFrameNanos { }
        if (visit?.usedRemote != true && visit?.pending == null) {
            val granted = homeFocus.requestFocus(FocusDirection.Enter)
            if (hasCards && granted) initialCardFocused = true
        }
    }

    // Track which content section (row) is currently focused
    var focusedItemIndex by remember { mutableStateOf(-1) }

    // Spotify-style focused detail panel state
    var focusedItem by remember { mutableStateOf<FocusedItemInfo?>(null) }

    val firstHomeFocusIndex = when {
        pinnedSpeedDialItems.isNotEmpty() -> 1
        !quickPicks.isNullOrEmpty() -> 2
        !forgottenFavorites.isNullOrEmpty() -> 3
        !keepListening.isNullOrEmpty() -> 4
        !similarRecommendations.isNullOrEmpty() -> 5
        !accountPlaylists.isNullOrEmpty() -> 5 + (similarRecommendations?.size ?: 0)
        homePage?.sections?.any { it.items.isNotEmpty() } == true -> 6 + (similarRecommendations?.size ?: 0)
        !communityPlaylists.isNullOrEmpty() -> 7 + (similarRecommendations?.size ?: 0) + homePage?.sections.orEmpty().count { it.items.isNotEmpty() }
        else -> -1
    }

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

    LaunchedEffect(homeListState, homePage?.continuation) {
        snapshotFlow {
            val lastVisibleIndex = homeListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val totalItems = homeListState.layoutInfo.totalItemsCount
            lastVisibleIndex >= totalItems - 3
        }
            .distinctUntilChanged()
            .collect { nearBottom ->
                val continuation = homePage?.continuation
                if (nearBottom && continuation != null) {
                    viewModel.loadMoreYouTubeItems(continuation)
                }
            }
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
                        if (focusedItemIndex == firstHomeFocusIndex) {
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
         // Refresh indicator
         if (isRefreshing) {
             item(key = "refresh") {
                Text(
                    text = "Syncing…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // Speed Dial Section
        pinnedSpeedDialItems.takeIf { it.isNotEmpty() }?.let { speedDialItems ->
           item(key = "speed_dial") {
                YouTubeSectionRow(
                    title = stringResource(R.string.speed_dial),
                    focusSection = "speed_dial",
                    items = speedDialItems.take(6).map { it.toYTItem() },
                    playerConnection = playerConnection,
                    onItemFocused = { focusedItem = it },
                    onYTItemClick = { item: YTItem ->
                       when (item) {
                           is SongItem -> TvPlayback.playVideoOrSong(tvContext, playerConnection, navigator, item)
                           is AlbumItem -> {
                               val browseId = item.browseId
                               if (browseId != null) {
                                   navigator.navigate(TvDestination.Album(browseId))
                               } else {
                                   playerConnection?.playQueue(YouTubeQueue(WatchEndpoint(playlistId = item.playlistId)))
                               }
                           }
                           is ArtistItem -> item.id?.let { navigator.navigate(TvDestination.Artist(it)) }
                           is PlaylistItem -> navigator.navigate(TvDestination.Playlist(item.id))
                           is EpisodeItem -> TvPlayback.playYtItem(tvContext, playerConnection, navigator, item)
                           is PodcastItem -> item.id?.let { navigator.navigate(TvDestination.Playlist(it)) }
                           else -> {}
                       }
                   },
                   modifier = Modifier.onFocusChanged { state ->
                       if (state.hasFocus) focusedItemIndex = 1
                   }
               )
           }
        }

           if (!quickPicks.isNullOrEmpty()) {
               item(key = "quick_picks") {
                    SongRow(
                        title = stringResource(R.string.quick_picks),
                        focusSection = "quick_picks",
                        songs = quickPicks!!,
                        onSongClick = { song: Song -> TvPlayback.playLibrarySong(tvContext, playerConnection, navigator, song) },
                        onItemFocused = { focusedItem = it },
                        modifier = Modifier.onFocusChanged { state ->
                            if (state.hasFocus) focusedItemIndex = 2
                        }
                    )
               }
           }

           if (!forgottenFavorites.isNullOrEmpty()) {
               item(key = "forgotten_favorites") {
                    SongRow(
                        title = stringResource(R.string.forgotten_favorites),
                        focusSection = "forgotten_favorites",
                        songs = forgottenFavorites!!,
                        onSongClick = { song: Song -> TvPlayback.playLibrarySong(tvContext, playerConnection, navigator, song) },
                        onItemFocused = { focusedItem = it },
                        modifier = Modifier.onFocusChanged { state ->
                            if (state.hasFocus) focusedItemIndex = 3
                        }
                    )
               }
            }

           if (!keepListening.isNullOrEmpty()) {
               item(key = "keep_listening") {
                   LocalItemRow(
                        title = stringResource(R.string.keep_listening),
                        focusSection = "keep_listening",
                        localItems = keepListening!!,
                        playerConnection = playerConnection,
                        onItemFocused = { focusedItem = it },
                        modifier = Modifier.onFocusChanged { state ->
                           if (state.hasFocus) focusedItemIndex = 4
                       }
                   )
               }
           }


             // Similar recommendations
            similarRecommendations?.takeIf { it.isNotEmpty() }?.let { recommendations ->
                recommendations.forEachIndexed { recIndex, recommendation ->
                    val titleName = when (recommendation.title) {
                        is com.auramusic.app.db.entities.Artist -> recommendation.title.artist.name
                        is com.auramusic.app.db.entities.Album -> recommendation.title.album.title
                        is com.auramusic.app.db.entities.Playlist -> recommendation.title.playlist.name
                        is com.auramusic.app.db.entities.Song -> recommendation.title.song.title
                        else -> recommendation.title.toString()
                    }
                    item(key = similarShelves[recIndex]) {
                        YouTubeSectionRow(
                            title = "Similar to $titleName",
                            focusSection = similarShelves[recIndex],
                            items = recommendation.items,
                            playerConnection = playerConnection,
                            onItemFocused = { focusedItem = it },
                            onYTItemClick = { item: YTItem ->
                                when (item) {
                                    is SongItem -> {
                                        playerConnection?.playQueue(YouTubeQueue(WatchEndpoint(videoId = item.id)))
                                    }
                                    is AlbumItem -> {
                                        val browseId = item.browseId
                                        if (browseId != null) {
                                            navigator.navigate(TvDestination.Album(browseId))
                                        } else {
                                            playerConnection?.playQueue(YouTubeQueue(WatchEndpoint(playlistId = item.playlistId)))
                                        }
                                    }
                                    is ArtistItem -> {
                                        item.id?.let { artistId ->
                                            navigator.navigate(TvDestination.Artist(artistId))
                                        }
                                    }
                                    is PlaylistItem -> {
                                        navigator.navigate(TvDestination.Playlist(item.id))
                                    }
                                    is EpisodeItem -> {
                                        playerConnection?.playQueue(YouTubeQueue(WatchEndpoint(videoId = item.id)))
                                    }
                                    is PodcastItem -> {
                                        item.id?.let { podcastId ->
                                            navigator.navigate(TvDestination.Playlist(podcastId))
                                        }
                                    }
                                    else -> {}
                                }
                            },
                            modifier = Modifier.onFocusChanged { state ->
                                // Calculate dynamic index based on preceding items
                                val baseIndex = 5 // hero(0) + speed_dial(1) + quick_picks(2) + forgotten(3) + keep_listening(4)
                                if (state.hasFocus) focusedItemIndex = baseIndex + recIndex
                            }
                        )
                    }
                }
            }

        // Account playlists
        accountPlaylists?.takeIf { it.isNotEmpty() }?.let { playlists ->
            item(key = "account_playlists") {
                YouTubeSectionRow(
                    title = stringResource(R.string.your_youtube_playlists),
                    focusSection = "account_playlists",
                    items = playlists.take(10),
                    playerConnection = playerConnection,
                    onItemFocused = { focusedItem = it },
                    onYTItemClick = { item: YTItem ->
                        when (item) {
                            is PlaylistItem -> {
                                navigator.navigate(TvDestination.Playlist(item.id))
                            }
                            else -> {}
                        }
                    },
                    modifier = Modifier.onFocusChanged { state ->
                        val baseIndex = 5 + (similarRecommendations?.size ?: 0)
                        if (state.hasFocus) focusedItemIndex = baseIndex
                    }
                )
            }
        }

        // Display home page sections from YouTube
        sections.forEachIndexed { sectionIndex, section ->
            if (section.items.isNotEmpty()) {
                item(key = youtubeShelves[sectionIndex]) {
                    val sectionTitle = section.title
                    YouTubeSectionRow(
                        title = sectionTitle,
                        focusSection = youtubeShelves[sectionIndex],
                        items = section.items,
                        playerConnection = playerConnection,
                        onItemFocused = { focusedItem = it },
                        onYTItemClick = { item: YTItem ->
                            when (item) {
                                is SongItem -> TvPlayback.playVideoOrSong(tvContext, playerConnection, navigator, item)
                                is AlbumItem -> {
                                    val browseId = item.browseId
                                    if (browseId != null) {
                                        navigator.navigate(TvDestination.Album(browseId))
                                    } else {
                                        playerConnection?.playQueue(YouTubeQueue(WatchEndpoint(playlistId = item.playlistId)))
                                    }
                                }
                                is ArtistItem -> item.id?.let { navigator.navigate(TvDestination.Artist(it)) }
                                is PlaylistItem -> navigator.navigate(TvDestination.Playlist(item.id))
                                is EpisodeItem -> TvPlayback.playYtItem(tvContext, playerConnection, navigator, item)
                                is PodcastItem -> item.id?.let { navigator.navigate(TvDestination.Playlist(it)) }
                                else -> {}
                            }
                        },
                        modifier = Modifier.onFocusChanged { state ->
                            val baseIndex = 5 + (similarRecommendations?.size ?: 0) + 1 + sectionIndex
                            if (state.hasFocus) focusedItemIndex = baseIndex
                        }
                    )
                }
            }
        }

        // Community Playlists
        communityPlaylists?.takeIf { it.isNotEmpty() }?.let { playlists ->
            item(key = "community_playlists") {
                YouTubeSectionRow(
                    title = stringResource(R.string.filter_community_playlists),
                    focusSection = "community_playlists",
                    items = communityPlaylists.map { it.playlist },
                    playerConnection = playerConnection,
                    onItemFocused = { focusedItem = it },
                    onYTItemClick = { item: YTItem ->
                        when (item) {
                            is PlaylistItem -> navigator.navigate(TvDestination.Playlist(item.id))
                            is SongItem -> TvPlayback.playVideoOrSong(tvContext, playerConnection, navigator, item)
                            else -> {}
                        }
                    },
                )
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
                        TvErrorScreen(stringResource(R.string.tv_home_unavailable), onRetry = viewModel::refresh)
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
    val songsViewModel: LibrarySongsViewModel = hiltViewModel()
    val artistsViewModel: LibraryArtistsViewModel = hiltViewModel()
    val albumsViewModel: LibraryAlbumsViewModel = hiltViewModel()
    val playlistsViewModel: LibraryPlaylistsViewModel = hiltViewModel()

    val songs by songsViewModel.allSongs.collectAsState()
    val artists by artistsViewModel.allArtists.collectAsState()
    val albums by albumsViewModel.allAlbums.collectAsState()
    val playlists by playlistsViewModel.allPlaylists.collectAsState()

    val (innerTubeCookie, _) = rememberPreference(
        com.auramusic.app.constants.InnerTubeCookieKey,
        "",
    )
    val (innerTubeOAuthToken, _) = rememberPreference(
        com.auramusic.app.constants.InnerTubeOAuthTokenKey,
        "",
    )
    val isLoggedIn = remember(innerTubeCookie, innerTubeOAuthToken) {
        "SAPISID" in com.auramusic.innertube.utils.parseCookieString(innerTubeCookie) ||
            innerTubeOAuthToken.isNotBlank()
    }

    // When the user is signed in, kick off a one-shot sync of their YouTube
    // Music library so liked songs / albums / playlists / subscribed artists
    // appear here without needing to open the mobile app first.
    LaunchedEffect(isLoggedIn) {
        if (isLoggedIn) {
            runCatching {
                songsViewModel.syncLikedSongs()
                albumsViewModel.sync()
                artistsViewModel.sync()
                playlistsViewModel.sync()
            }
        }
    }

    val tabs = listOf(R.string.liked_songs, R.string.playlists, R.string.artists, R.string.albums)
    var tab by rememberSaveable { mutableStateOf(0) }
    val listState = rememberLazyListState()
    val visit = LocalTvFocusVisit.current
    val entries: List<LocalItem> = when (tab) {
        0 -> songs
        1 -> playlists
        2 -> artists
        else -> albums
    }
    val groups = entries.chunked(if (tab == 0) 2 else 6)
    val rowSections = groups.indices.map { "library-$tab-$it" }
    val current by playerConnection?.mediaMetadata?.collectAsState() ?: remember { mutableStateOf(null) }
    restoreTvShelfPosition(rowSections, listState, ready = true)
    val tabFocus = focusRequester ?: remember { FocusRequester() }

    fun playLiked(shuffle: Boolean) {
        val tracks = if (shuffle) songs.shuffled() else songs
        if (tracks.isNotEmpty()) playerConnection?.playQueue(
            com.auramusic.app.playback.queues.ListQueue(
                title = tvContext.getString(R.string.liked_songs), items = tracks.map { it.toMediaMetadata().toMediaItem() },
            ),
        )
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
                        tabFocus.requestFocus()
                    }
                }
            }
        }
        if (entries.isEmpty()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                TvEmptyState(stringResource(R.string.tv_library_empty))
                if (!isLoggedIn) TvPrimaryButton(stringResource(R.string.login)) {
                    navigator.navigate(TvDestination.AccountSettings)
                }
            }
        } else {
            if (tab == 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvPrimaryButton(stringResource(R.string.play_all)) { playLiked(false) }
                TvSecondaryButton(stringResource(R.string.shuffle)) { playLiked(true) }
            }
            key(tab) {
                LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(groups, key = { index, _ -> rowSections[index] }) { index, group ->
                        TvShelf(rowSections[index], group, { it.id }, Modifier.fillMaxWidth()) { item, modifier ->
                            if (item is Song) {
                                TvTrackRow(
                                    item.title, item.artists.joinToString(", ") { it.name }, item.thumbnailUrl,
                                    item.song.duration.takeIf { it > 0 }?.let { makeTimeString(it * 1000L) },
                                    item.id == current?.id, modifier.width(408.dp),
                                ) { handleSearchItemClick(tvContext, item, playerConnection, navigator) }
                            } else {
                                TvSearchLibraryTile(item, modifier) { handleSearchItemClick(tvContext, item, playerConnection, navigator) }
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
        is Song -> TvMediaTile(item.title, item.artists.joinToString(", ") { it.name }, item.thumbnailUrl, modifier, onClick = onClick)
    }
}

/* -------------------------- Search -------------------------- */

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvSearchScreen(
    playerConnection: PlayerConnection?,
    focusRequester: FocusRequester? = null,
    onNavigateUp: (() -> Unit)? = null,
) {
    val navigator = LocalTvNavigator.current
    val tvSearchViewModel: TvSearchViewModel = hiltViewModel()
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

    val searchGroups = if (query.isNotEmpty() && !isLoading) {
        buildList {
            fun <T : LocalItem> local(section: String, title: String, items: List<T>) {
                searchGroup(section, title, items.take(5), { it.id }) { item, modifier ->
                    TvSearchResultItem(
                        item = item,
                        current = item.id == current?.id,
                        onClick = { saveQueryToHistory(); handleSearchItemClick(context, item, playerConnection, navigator) },
                        modifier = modifier,
                    )
                }?.let(::add)
            }
            fun <T : YTItem> online(section: String, title: String, items: List<T>) {
                searchGroup(section, title, items, { it.id }) { item, modifier ->
                    TvYTSearchResultItem(
                        item = item,
                        current = item.id == current?.id,
                        onClick = { saveQueryToHistory(); handleYTSearchItemClick(context, item, playerConnection, navigator) },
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
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                    // Only navigate to top bar if focus is on the search bar (first item, index 0)
                    if (focusedItemIndex == 0 && imeInsets.getBottom(density) == 0) {
                        if (event.nativeKeyEvent.repeatCount == 0) onNavigateUp?.invoke()
                        true
                    } else {
                        false // Let LazyColumn handle normal focus movement
                    }
                } else {
                    false
                }
            },
        contentPadding = PaddingValues(start = TvSpacing.safeHorizontal, top = TvSpacing.barHeight + 6.dp, end = TvSpacing.safeHorizontal, bottom = 20.dp),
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
                    onEdit = { editing = it },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = androidx.compose.ui.text.input.ImeAction.Search,
                        showKeyboardOnFocus = false,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onSearch = {
                            if (!openPlaylistLink(query)) {
                                saveQueryToHistory()
                                keyboard?.hide()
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
                        .border(
                            width = if (micFocused || isListening) 1.5.dp else 0.dp,
                            color = if (micFocused || isListening) MaterialTheme.colorScheme.primary else Color.Transparent,
                            shape = CircleShape,
                        ),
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
                    items(filters) { (value, label) ->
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
            .border(
                width = if (isFocusedState.value) 1.dp else 0.dp,
                color = if (isFocusedState.value) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = RoundedCornerShape(4.dp)
            ),
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 1.dp,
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
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = query,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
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
    TvTrackRow(item.title, subtitle, item.thumbnailUrl, null, current, modifier, onClick = onClick)
}

@Composable
private fun TvYTSearchResultItem(item: YTItem, onClick: () -> Unit, modifier: Modifier = Modifier, current: Boolean) {
    TvTrackRow(
        item.title, item.tvSubtitle, item.thumbnail,
        (item as? SongItem)?.duration?.let { makeTimeString(it * 1000L) },
        current, modifier, onClick = onClick,
    )
}

fun handleSearchItemClick(
    context: Context,
    item: LocalItem,
    playerConnection: PlayerConnection?,
    navigator: TvNavigator,
) {
    when (item) {
        is Song -> TvPlayback.playLibrarySong(context, playerConnection, navigator, item, openVideo = false)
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
) {
    when (item) {
        is SongItem -> {
            // Decided in the same place as every other shelf. Search went straight to
            // the music queue, so a video found by searching arrived as sound first
            // and a picture afterwards, if at all - while the same video found on an
            // artist shelf opened as a video.
            TvPlayback.playVideoOrSong(context, playerConnection, navigator, item, withRadio = true, openVideo = false)
        }
                                is AlbumItem -> {
                                    val browseId = item.browseId
                                    if (browseId != null) {
                                        navigator.navigate(TvDestination.Album(browseId))
                                    } else {
                                        playerConnection?.playQueue(YouTubeQueue(WatchEndpoint(playlistId = item.playlistId)))
                                    }
                                }
        is ArtistItem -> {
            item.id?.let { artistId ->
                navigator.navigate(TvDestination.Artist(artistId))
            }
        }
        is PlaylistItem -> {
            navigator.navigate(TvDestination.Playlist(item.id))
        }
        is EpisodeItem -> {
            playerConnection?.playQueue(YouTubeQueue(WatchEndpoint(videoId = item.id)))
        }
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
    // A video song is handed to the video pipeline, which takes a context. This row
    // used to send every song straight to the music queue, which is why a video
    // reached from Keep listening arrived as sound first - while the same video
    // reached from an artist shelf opened as one.
    val rowContext = LocalContext.current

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
                        onClick = { TvPlayback.playLibrarySong(rowContext, playerConnection, navigator, item) },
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
        modifier = modifier.fillMaxWidth().heightIn(min = 44.dp).onFocusChanged { focused = it.isFocused },
        shape = RoundedCornerShape(6.dp),
        color = if (focused) TvFocusFill else MaterialTheme.colorScheme.surface,
        contentColor = if (focused) TvFocusInk else MaterialTheme.colorScheme.onSurface,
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
        "SAPISID" in com.auramusic.innertube.utils.parseCookieString(innerTubeCookie) ||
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
    var focusedId by rememberSaveable { mutableStateOf("account") }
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
            Text(
                entries.firstOrNull { it.id == focusedId }?.description.orEmpty(),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(Modifier.weight(0.72f), state = state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(entries, key = { index, _ -> keys[index].lazyKey }) { index, entry ->
                TvSettingAction(
                    entry.title, "",
                    Modifier.tvFocusItem(keys[index], index)
                        .then(if (index == 0 && focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                        .onFocusChanged { if (it.isFocused) focusedId = entry.id }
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
            .fillMaxSize()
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
        contentPadding = PaddingValues(start = 32.dp, top = TvSpacing.barHeight + 6.dp, end = 32.dp, bottom = 12.dp),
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
                        .border(
                            width = if (backButtonFocused) 1.5.dp else 0.dp,
                            color = if (backButtonFocused) MaterialTheme.colorScheme.primary else Color.Transparent,
                            shape = RoundedCornerShape(6.dp)
                        ),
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
                    DarkMode.AUTO -> "Follow system"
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

fun PlayerConnection?.playSong(song: Song) {
    if (this == null) return
    playQueue(
        ListQueue(
            title = song.title,
            items = listOf(song.toMediaItem()),
            startIndex = 0,
        ),
    )
}

/**
 * Dimmed, in-app TV screensaver shown after a period of idle input.
 * Displays the now-playing artwork/metadata plus synced lyrics, and is
 * dismissed by any remote key press (handled at the root onPreviewKeyEvent),
 * which resumes the UI exactly where the user left off.
 */
@Composable
private fun TvScreensaver(
    playerConnection: PlayerConnection?,
    onDismiss: () -> Unit,
) {
    val mediaMetadata by playerConnection?.mediaMetadata?.collectAsState(null)
        ?: remember { mutableStateOf(null) }
    val currentSong by playerConnection?.currentSong?.collectAsState(null)
        ?: remember { mutableStateOf(null) }
    val context = androidx.compose.ui.platform.LocalContext.current

    // Fetch lyrics for the screensaver independently of TvPlayer's showLyrics toggle —
    // otherwise the Lyrics composable just shows shimmer forever when the player toggle is off.
    androidx.compose.runtime.LaunchedEffect(mediaMetadata?.id) {
        val metadata = mediaMetadata ?: return@LaunchedEffect
        val pc = playerConnection ?: return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val entryPoint = dagger.hilt.android.EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    com.auramusic.app.di.LyricsHelperEntryPoint::class.java
                )
                val lyricsHelper = entryPoint.lyricsHelper()
                val fetched = lyricsHelper.getLyrics(metadata)
                pc.updateTvLyrics(metadata.id, fetched.lyrics, fetched.provider)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                pc.updateTvLyrics(metadata.id, com.auramusic.app.db.entities.LyricsEntity.LYRICS_NOT_FOUND, "")
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(100f)
            .background(Color.Black.copy(alpha = 0.94f)),
    ) {
        mediaMetadata?.thumbnailUrl?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.35f },
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.55f),
                            Color.Black.copy(alpha = 0.88f),
                        ),
                    ),
                ),
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(64.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(48.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.width(380.dp),
            ) {
                AsyncImage(
                    model = mediaMetadata?.thumbnailUrl,
                    contentDescription = mediaMetadata?.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(380.dp)
                        .clip(RoundedCornerShape(24.dp)),
                )
                Text(
                    text = mediaMetadata?.title ?: "",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                )
                Text(
                    text = mediaMetadata?.artists?.joinToString(", ") { it.name } ?: "",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White.copy(alpha = 0.8f),
                    maxLines = 1,
                )
            }

            Box(Modifier.weight(1f)) {
                val isVideo = mediaMetadata?.isVideoSong == true || currentSong?.song?.isVideo == true
                if (isVideo) {
                    // Video: show thumbnail dimmed with play indicator, not live PlayerView.
                    // Using a second PlayerView steals the surface from TvPlayer and causes
                    // freeze/black screen when dismissing. Thumbnail + captions placeholder
                    // keeps the video playing in background (audio) and restores correctly.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = mediaMetadata?.thumbnailUrl,
                            contentDescription = mediaMetadata?.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.4f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "Video",
                                tint = Color.White.copy(alpha = 0.9f),
                                modifier = Modifier.size(64.dp),
                            )
                        }
                    }
                } else {
                    val positionProvider = { playerConnection?.player?.currentPosition ?: 0L }
                    com.auramusic.app.ui.component.Lyrics(
                        sliderPositionProvider = positionProvider,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp),
                        showLyrics = true,
                        disableInteractiveFeatures = true,
                    )
                }
            }
        }

        Text(
            text = "Press any button to resume",
            color = Color.White.copy(alpha = 0.6f),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp),
        )
    }
}
