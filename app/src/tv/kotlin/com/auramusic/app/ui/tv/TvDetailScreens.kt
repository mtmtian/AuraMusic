/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.media3.common.util.UnstableApi
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.hilt.navigation.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.auramusic.app.LocalDatabase
import com.auramusic.app.R
import com.auramusic.app.BuildConfig
import com.auramusic.app.constants.ArtistSongSortType
import com.auramusic.app.constants.AuraCanvasEnabledKey
import com.auramusic.app.constants.SongSortType
import com.auramusic.app.db.entities.AlbumEntity
import com.auramusic.app.db.entities.ArtistEntity
import com.auramusic.app.db.entities.Playlist
import com.auramusic.app.db.entities.PlaylistEntity
import com.auramusic.app.db.entities.Song
import com.auramusic.app.db.entities.PlaylistSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.auramusic.app.extensions.toMediaItem
import com.auramusic.app.playback.PlayerConnection
import com.auramusic.app.playback.queues.ListQueue
import com.auramusic.app.ui.component.AuraCanvasImage
import com.auramusic.app.video.VideoPlaybackManager
import com.auramusic.app.viewmodels.LibraryAlbumsViewModel
import com.auramusic.app.viewmodels.LibraryArtistsViewModel
import com.auramusic.app.viewmodels.LibraryPlaylistsViewModel
import com.auramusic.innertube.YouTube
import com.auramusic.innertube.models.AlbumItem
import com.auramusic.innertube.models.ArtistItem
import com.auramusic.innertube.models.EpisodeItem
import com.auramusic.innertube.models.PlaylistItem
import com.auramusic.innertube.models.PodcastItem
import com.auramusic.innertube.models.SongItem
import com.auramusic.innertube.models.YTItem
import com.auramusic.innertube.pages.ArtistPage
import com.auramusic.innertube.utils.completed
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.auramusic.app.utils.makeTimeString
import com.auramusic.app.utils.rememberPreference

// Unified interface for both local and YouTube songs
sealed class DisplaySong {
    abstract val id: String
    abstract val title: String
    abstract val thumbnailUrl: String?
    abstract val artists: String
    abstract val duration: String?
    abstract val explicit: Boolean

    data class LocalSong(val song: Song) : DisplaySong() {
        override val id: String = song.id
        override val title: String = song.title
        override val thumbnailUrl: String? = song.thumbnailUrl
        override val artists: String = song.artists.joinToString(", ") { it.name }
        override val duration: String? = null // Local songs don't have duration in this format
        override val explicit: Boolean = song.song.explicit
    }

    data class YouTubeSong(val songItem: SongItem) : DisplaySong() {
        override val id: String = songItem.id
        override val title: String = songItem.title
        override val thumbnailUrl: String? = songItem.thumbnail
        override val artists: String = songItem.artists?.joinToString(", ") { it.name } ?: ""
        override val duration: String? = songItem.duration?.let { makeTimeString(it * 1000L) }
        override val explicit: Boolean = songItem.explicit
    }
}

/* ------------------------------ Album ------------------------------ */

@Composable
fun TvAlbumDetailScreen(albumId: String, playerConnection: PlayerConnection?, onBackClick: () -> Unit, focusRequester: FocusRequester? = null, onNavigateUp: (() -> Unit)? = null) {
    BackHandler { onBackClick() }
    val albumsViewModel: LibraryAlbumsViewModel = hiltViewModel()
    val database = LocalDatabase.current

    val albums by albumsViewModel.allAlbums.collectAsState()
    val localAlbum = albums.find { it.album.id == albumId }

    val localSongs by remember(albumId) { database.albumSongs(albumId) }.collectAsState(emptyList<Song>())

    // YouTube data
    val ytSongs = remember(albumId) { mutableStateOf<List<SongItem>?>(null) }
    val ytAlbum = remember(albumId) { mutableStateOf<com.auramusic.innertube.models.AlbumItem?>(null) }
    var albumFailed by remember(albumId) { mutableStateOf(false) }
    var albumReload by remember(albumId) { mutableStateOf(0) }

    LaunchedEffect(albumId, albumReload) {
        if (localSongs.isEmpty() && ytSongs.value == null && localAlbum?.album?.isLocal != true) {
            // Try to fetch from YouTube
            YouTube.album(albumId).onSuccess { albumPage ->
                ytAlbum.value = albumPage.album
                ytSongs.value = albumPage.songs
            }.onFailure { albumFailed = true }
        }
    }

    val displaySongs = if (localSongs.isNotEmpty()) {
        localSongs.map { DisplaySong.LocalSong(it) }
    } else {
        ytSongs.value?.map { DisplaySong.YouTubeSong(it) } ?: emptyList()
    }

    val displayTitle = localAlbum?.album?.title ?: ytAlbum.value?.title ?: "Album"
    val displaySubtitle = localAlbum?.artists?.joinToString(", ") { it.name } ?: ytAlbum.value?.artists?.joinToString(", ") { it.name }.orEmpty()
    val displayThumbnail = localAlbum?.album?.thumbnailUrl ?: ytAlbum.value?.thumbnail
    val songCount = displaySongs.size

    // Like button (YouTube albums only; syncs to library + YouTube Music account)
    val scope = rememberCoroutineScope()
    val dbAlbum by database.album(albumId).collectAsState(initial = null)
    val isAlbumLiked = dbAlbum?.album?.bookmarkedAt != null
    val showAlbumLike = localAlbum?.album?.isLocal != true
    val onAlbumLikeClick: () -> Unit = {
        scope.launch(Dispatchers.IO) {
            val existing = database.album(albumId).first()
            if (existing == null) {
                val playlistId = ytAlbum.value?.playlistId ?: ""
                val entity = AlbumEntity(
                    id = albumId,
                    playlistId = playlistId.ifEmpty { null },
                    title = displayTitle,
                    thumbnailUrl = displayThumbnail,
                    songCount = songCount,
                    duration = 0,
                ).localToggleLike()
                database.insert(entity)
                if (playlistId.isNotEmpty()) YouTube.likePlaylist(playlistId, true)
            } else {
                val updated = existing.album.localToggleLike()
                database.update(updated)
                val playlistId = updated.playlistId ?: ""
                if (playlistId.isNotEmpty()) YouTube.likePlaylist(playlistId, updated.bookmarkedAt != null)
            }
        }
    }

    TvDetailLayout(
        title = displayTitle,
        subtitle = displaySubtitle,
        meta = if (displaySongs.isNotEmpty() || ytSongs.value != null || localAlbum?.album?.isLocal == true) "$songCount songs" else "",
        thumbnailUrl = displayThumbnail,
        displaySongs = displaySongs,
        playerConnection = playerConnection,
        playAllTitle = displayTitle,
        onBackClick = onBackClick,
        focusRequester = focusRequester,
        onNavigateUp = onNavigateUp,
        showLikeButton = showAlbumLike && (localAlbum != null || ytAlbum.value != null),
        isLiked = isAlbumLiked,
        onLikeClick = onAlbumLikeClick,
        // Who made it, so the canvas is looked up by the same pair the phone asks in.
        // The title is already this layout's own.
        backdropArtist = displaySubtitle,
        loading = displaySongs.isEmpty() && localAlbum?.album?.isLocal != true && ytSongs.value == null && !albumFailed,
        errorMessage = if (albumFailed && displaySongs.isEmpty()) stringResource(R.string.error_loading) else null,
        onRetry = { albumFailed = false; albumReload++ },
    )
}

/* ------------------------------ Artist ------------------------------ */

@Composable
fun TvArtistDetailScreen(artistId: String, playerConnection: PlayerConnection?, onBackClick: () -> Unit, focusRequester: FocusRequester? = null, onNavigateUp: (() -> Unit)? = null) {
    BackHandler { onBackClick() }
    val artistsViewModel: LibraryArtistsViewModel = hiltViewModel()
    val database = LocalDatabase.current
    val navigator = LocalTvNavigator.current

    val artists by artistsViewModel.allArtists.collectAsStateWithLifecycle()
    val localArtist = artists.find { it.artist.id == artistId }

    val localSongs by remember(artistId) {
        database.artistSongs(artistId, ArtistSongSortType.CREATE_DATE, true)
    }.collectAsState(emptyList<Song>())

    // YouTube data
    val ytArtistPage = remember { mutableStateOf<ArtistPage?>(null) }
    // Songs that belong to an album. YouTube hands back its video shelves as songs
    // too - the difference is the album they came from - so counting every SongItem
    // here put the same videos in Top songs and again in their own shelf.
    val ytSongs = ytArtistPage.value?.sections
        ?.flatMap { it.items }
        ?.filterIsInstance<SongItem>()
        ?.filter { it.album != null }
        ?.distinctBy { it.id }
        .orEmpty()

    LaunchedEffect(artistId) {
        // Always try YouTube to get full artist page (Albums, Videos, etc.)
        YouTube.artist(artistId).onSuccess { artistPage ->
            ytArtistPage.value = artistPage
        }
    }

    val displayTitle = localArtist?.artist?.name ?: ytArtistPage.value?.artist?.title ?: "Artist"
    val displayThumbnail = localArtist?.artist?.thumbnailUrl ?: ytArtistPage.value?.artist?.thumbnail

    // Subscribe button (syncs to library + YouTube Music account)
    val scope = rememberCoroutineScope()
    val dbArtist by database.artist(artistId).collectAsState(initial = null)
    val isSubscribed = dbArtist?.artist?.bookmarkedAt != null
    val onSubscribeClick: () -> Unit = {
        scope.launch(Dispatchers.IO) {
            val existing = database.artist(artistId).first()
            if (existing == null) {
                val channelId = ytArtistPage.value?.artist?.channelId ?: YouTube.getChannelId(artistId)
                val entity = ArtistEntity(
                    id = artistId,
                    name = displayTitle,
                    thumbnailUrl = displayThumbnail,
                    channelId = channelId.ifEmpty { null },
                ).localToggleLike()
                database.insert(entity)
                if (channelId.isNotEmpty()) YouTube.subscribeChannel(channelId, true)
            } else {
                val updated = existing.artist.localToggleLike()
                database.update(updated)
                val channelId = updated.channelId ?: YouTube.getChannelId(artistId)
                if (channelId.isNotEmpty()) YouTube.subscribeChannel(channelId, updated.bookmarkedAt != null)
            }
        }
    }

    val page = ytArtistPage.value
    val tracks = localSongs.map { DisplaySong.LocalSong(it) } + ytSongs
        .filterNot { remote -> localSongs.any { it.id == remote.id } }
        .map { DisplaySong.YouTubeSong(it) }
    val context = LocalContext.current
    val sections = page?.sections.orEmpty().filter { section ->
        (section.items.firstOrNull() as? SongItem)?.album == null
    }
    TvDetailLayout(
        title = displayTitle, subtitle = page?.monthlyListenerCount.orEmpty(), meta = "",
        thumbnailUrl = displayThumbnail, displaySongs = tracks, playerConnection = playerConnection,
        playAllTitle = displayTitle, onBackClick = onBackClick, focusRequester = focusRequester,
        onNavigateUp = onNavigateUp, showLikeButton = true, isLiked = isSubscribed,
        onLikeClick = onSubscribeClick, backdropArtist = displayTitle, roundArtwork = true,
    ) {
        sections.forEachIndexed { index, section ->
            item(key = "artist-section-$index") {
                YouTubeSectionRow(
                    title = section.title, items = section.items,
                    focusSection = "artist-shelf-$index", playerConnection = playerConnection,
                    onYTItemClick = { handleYTSearchItemClick(context, it, playerConnection, navigator) },
                )
            }
        }
        val bio = page?.description ?: page?.descriptionRuns?.joinToString("") { it.text }
        if (!bio.isNullOrBlank()) item(key = "artist-bio") { Text(bio, style = MaterialTheme.typography.bodyMedium) }
    }
}

/* ------------------------------ Playlist ------------------------------ */

@Composable
 fun TvPlaylistDetailScreen(playlistId: String, playerConnection: PlayerConnection?, onBackClick: () -> Unit, focusRequester: FocusRequester? = null, onNavigateUp: (() -> Unit)? = null) {
    BackHandler { onBackClick() }
    val playlistsViewModel: LibraryPlaylistsViewModel = hiltViewModel()
    val database = LocalDatabase.current
    val scope = rememberCoroutineScope()

    val playlists by playlistsViewModel.allPlaylists.collectAsStateWithLifecycle()
    val localPlaylist = playlists.find { it.playlist.id == playlistId }

    // A library playlist row is keyed by its local Room id (LP...), while YouTube
    // needs the browseId (PL...). Asking for "VLLP..." returns a valid but empty
    // page, which is why every saved playlist showed "0 songs" on TV.
    val remoteId = localPlaylist?.playlist?.browseId?.takeIf { it.isNotBlank() } ?: playlistId
    val isLikedMusic = remoteId == "LM"

    val localPlaylistSongs by database.playlistSongs(playlistId).collectAsState(emptyList())
    val localLikedSongs by database.likedSongs(SongSortType.CREATE_DATE, false).collectAsState(emptyList())

    val localSongs = if (isLikedMusic) localLikedSongs else localPlaylistSongs.map { it.song }

    // YouTube data — keyed by the playlist so opening a second playlist cannot
    // reuse an empty result left behind by the first one.
    val ytSongs = remember(remoteId) { mutableStateOf<List<SongItem>?>(null) }
    val ytPlaylist = remember(remoteId) { mutableStateOf<PlaylistItem?>(null) }
    var ytError by remember(remoteId) { mutableStateOf<String?>(null) }
    val reloadKey = remember(remoteId) { mutableStateOf(0) }

    LaunchedEffect(remoteId, reloadKey.value) {
        if (isLikedMusic || localSongs.isNotEmpty() || ytSongs.value != null ||
            localPlaylist?.playlist?.isLocal == true) return@LaunchedEffect
        // Fetch with the YouTube id and follow continuations, as the phone does.
        // A failed fetch used to be indistinguishable from an empty playlist.
        YouTube.playlist(remoteId).completed()
            .onSuccess { playlistPage ->
                ytError = null
                ytPlaylist.value = playlistPage.playlist
                ytSongs.value = playlistPage.songs
            }
            .onFailure {
                ytError = remoteId
            }
    }

    val displaySongs = if (localSongs.isNotEmpty()) {
        localSongs.map { DisplaySong.LocalSong(it) }
    } else {
        ytSongs.value?.map { DisplaySong.YouTubeSong(it) } ?: emptyList()
    }

    val displayTitle = if (isLikedMusic) {
        stringResource(R.string.liked_songs)
    } else {
        localPlaylist?.playlist?.name ?: ytPlaylist.value?.title ?: "Playlist"
    }
    val displayThumbnail = if (isLikedMusic) {
        localSongs.firstOrNull()?.thumbnailUrl
    } else {
        localPlaylist?.playlist?.thumbnailUrl ?: ytPlaylist.value?.thumbnail
    }
    val songCount = displaySongs.size

    // Like button (only for remote YouTube playlists, not the local "Liked Music" view)
    val isYtPlaylist = !isLikedMusic && (localPlaylist?.playlist?.isLocal != true)
    val dbPlaylist by database.playlistByBrowseId(remoteId).collectAsState(initial = null)
    val isLiked = dbPlaylist?.playlist?.bookmarkedAt != null
    val onLikeClick: () -> Unit = {
        scope.launch(Dispatchers.IO) {
            val existing = database.playlistByBrowseId(remoteId).first()
            if (existing == null) {
                val entity = PlaylistEntity(
                    name = ytPlaylist.value?.title ?: displayTitle,
                    browseId = remoteId,
                    thumbnailUrl = displayThumbnail,
                    isEditable = false,
                ).localToggleLike()
                database.insert(entity)
                YouTube.likePlaylist(remoteId, true)
            } else {
                val updated = existing.playlist.localToggleLike()
                database.update(updated)
                YouTube.likePlaylist(remoteId, updated.bookmarkedAt != null)
            }
        }
    }

    TvDetailLayout(
        title = displayTitle,
        subtitle = "",
        meta = if (displaySongs.isNotEmpty() || ytSongs.value != null || !isYtPlaylist) "$songCount songs" else "",
        thumbnailUrl = displayThumbnail,
        displaySongs = displaySongs,
        playerConnection = playerConnection,
        playAllTitle = displayTitle,
        onBackClick = onBackClick,
        focusRequester = focusRequester,
        onNavigateUp = onNavigateUp,
        showLikeButton = isYtPlaylist && (localPlaylist != null || ytPlaylist.value != null),
        isLiked = isLiked,
        onLikeClick = onLikeClick,
        loading = isYtPlaylist && displaySongs.isEmpty() && ytSongs.value == null && ytError == null,
        errorMessage = if (ytError != null) stringResource(R.string.error_loading) else null,
        onRetry = if (ytError != null) {
            { ytError = null; reloadKey.value++ }
        } else null,
    )
}

/* ------------------------------ Layout ------------------------------ */

/**
 * The artwork behind a detail screen, edge to edge.
 *
 * The same canvas the phone puts behind an album or an artist, moved here to fill the
 * whole panel and pushed all the way back: the television has the width for a picture
 * to be seen rather than described, and a screen that has one album's colours behind
 * it reads as that album's own page rather than as a list.
 *
 * [backdropTitle] is what the canvas is looked up by when the preference is on; the
 * artwork itself is shown either way, so the backdrop is there before the canvas
 * resolves and is not taken away if it never does.
 */
@Composable
fun TvCanvasBackdrop(
    backdropTitle: String? = null,
    backdropArtist: String?,
    backdropAlbum: String? = null,
    imageUrl: String? = null,
    modifier: Modifier = Modifier,
    /**
     * What is laid over the picture. The player and the detail screens both want this
     * and want different things: a list is read against the page behind it, a video is
     * watched against black. Null takes the surface colour, which is the right answer
     * everywhere but over media.
     */
    scrimColor: Color? = null,
) {
    val (auraCanvasEnabled, _) = rememberPreference(AuraCanvasEnabledKey, defaultValue = false)
    if (auraCanvasEnabled && (!imageUrl.isNullOrBlank() || !backdropTitle.isNullOrBlank() || !backdropArtist.isNullOrBlank())) {
        Box(modifier.fillMaxSize()) {
            @UnstableApi
            AuraCanvasImage(
                title = backdropTitle?.ifBlank { null },
                artist = backdropArtist?.ifBlank { null },
                album = backdropAlbum?.ifBlank { null },
                staticImageUrl = imageUrl,
                contentScale = ContentScale.Crop,
                alwaysEnabled = true,
                modifier = Modifier.fillMaxSize(),
            )
            val behind = scrimColor ?: MaterialTheme.colorScheme.background
            Box(Modifier.fillMaxSize().background(behind.copy(alpha = 0.82f)))
        }
    } else TvCoverWash(imageUrl, modifier)
}

@Composable
private fun TvDetailLayout(
    title: String,
    subtitle: String,
    meta: String,
    thumbnailUrl: String?,
    displaySongs: List<DisplaySong>,
    playerConnection: PlayerConnection?,
    playAllTitle: String?,
    onBackClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    onNavigateUp: (() -> Unit)? = null,
    showLikeButton: Boolean = false,
    isLiked: Boolean = false,
    onLikeClick: () -> Unit = {},
    /** Who the page belongs to, for the canvas backdrop. Null when there is nobody. */
    backdropArtist: String? = null,
    backdropAlbum: String? = null,
    loading: Boolean = false,
    /** Set when the online source failed to load, so it is not shown as an empty collection. */
    errorMessage: String? = null,
    onRetry: (() -> Unit)? = null,
    roundArtwork: Boolean = false,
    extraContent: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {},
) {
    val entryFocus = focusRequester ?: remember { FocusRequester() }
    val songContext = LocalContext.current
    val navigator = LocalTvNavigator.current
    val listState = rememberLazyListState()
    val visit = LocalTvFocusVisit.current
    val trackKeys = remember(displaySongs) { tvFocusKeys("tracks", displaySongs.map { it.id }) }
    restoreTvFocusGroup("tracks", trackKeys, listState, ready = !loading) {
        if (!runCatching { entryFocus.requestFocus() }.getOrDefault(false)) onNavigateUp?.invoke()
    }
    val nowPlaying by playerConnection?.mediaMetadata?.collectAsState(null) ?: remember { mutableStateOf(null) }
    LaunchedEffect(loading, displaySongs.isNotEmpty()) {
        if (visit?.pending == null && visit?.usedRemote != true) {
            androidx.compose.runtime.withFrameNanos { }
            if (visit?.usedRemote != true && !runCatching { entryFocus.requestFocus() }.getOrDefault(false)) onNavigateUp?.invoke()
        }
    }

    Box(Modifier.fillMaxSize()) {
        TvCanvasBackdrop(title, backdropArtist, backdropAlbum, thumbnailUrl)
        Row(
            Modifier.fillMaxSize().padding(
                start = TvSpacing.safeHorizontal, end = TvSpacing.safeHorizontal,
                top = TvSpacing.barHeight + 10.dp, bottom = 20.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(36.dp),
        ) {
            Column(
                Modifier.widthIn(max = 214.dp).weight(0.28f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TvCover(thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(1f), if (roundArtwork) CircleShape else RoundedCornerShape(4.dp))
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall)
                if (displaySongs.isNotEmpty()) {
                    TvPrimaryButton(stringResource(R.string.play_all), Modifier.fillMaxWidth(), focusRequester = entryFocus) {
                        playerConnection.playAll(displaySongs, playAllTitle)
                    }
                    TvSecondaryButton(stringResource(R.string.shuffle), Modifier.fillMaxWidth()) {
                        playerConnection.playAll(displaySongs.shuffled(), playAllTitle)
                    }
                }
                if (showLikeButton) {
                    TvSecondaryButton(
                        stringResource(if (roundArtwork) { if (isLiked) R.string.subscribed else R.string.subscribe } else { if (isLiked) R.string.liked else R.string.like }),
                        Modifier.fillMaxWidth().then(if (displaySongs.isEmpty()) Modifier.focusRequester(entryFocus) else Modifier),
                        onClick = onLikeClick,
                    )
                }
            }
            LazyColumn(
                Modifier.weight(0.72f).fillMaxHeight(),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(displaySongs, key = { index, _ -> trackKeys[index].lazyKey }) { index, song ->
                    SongRowItem(
                        displaySong = song,
                        isCurrent = nowPlaying?.id == song.id,
                        onClick = {
                            if (!TvPlayback.openCurrent(playerConnection, navigator, song.id)) {
                                playerConnection.playDisplaySong(song, songContext, null, displaySongs)
                            }
                        },
                        modifier = Modifier.tvFocusItem(trackKeys[index], index),
                        index = index + 1,
                    )
                }
                if (displaySongs.isEmpty()) item {
                    when {
                        loading -> TvLoadingScreen()
                        errorMessage != null -> TvErrorScreen(
                            errorMessage, onRetry = onRetry, focusRequester = if (showLikeButton) null else entryFocus,
                        )
                        else -> if (!roundArtwork) TvEmptyState(stringResource(R.string.playlist_is_empty))
                    }
                }
                extraContent()
            }
        }
    }
}

@Composable
private fun SongRowItem(
    displaySong: DisplaySong,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int? = null,
) {
    TvTrackRow(
        displaySong.title, displaySong.artists, displaySong.thumbnailUrl, displaySong.duration, isCurrent,
        modifier, index, displaySong.explicit, onClick,
    )
}

private fun PlayerConnection?.playDisplaySong(
    displaySong: DisplaySong,
    context: Context,
    navigator: TvNavigator?,
    collection: List<DisplaySong> = emptyList(),
) {
    if (this == null) return
    // A song picked from a playlist or album plays that playlist or album from this song
    // on, instead of a queue of its own. Videos in the list are played as videos.
    if (collection.size > 1 && isVideoRow(displaySong)) {
        // Playlist songs usually arrive without an album, which is what makes them videos
        // here. They are still the playlist: it becomes the video queue, in its own order
        // and with this song where it stands, instead of a page of recommendations.
        TvPlayback.playVideo(
            context = context,
            navigator = navigator,
            videoId = displaySong.id,
            title = displaySong.title,
            channelName = displaySong.artists,
            queue = collection.map {
                com.auramusic.app.video.VideoPlaybackManager.RecommendationItem(
                    videoId = it.id,
                    title = it.title,
                    channelName = it.artists,
                    thumbnail = it.thumbnailUrl,
                    durationText = it.duration,
                )
            },
        )
        return
    }
    if (collection.size > 1 && !isVideoRow(displaySong)) {
        val playable = collection.filterNot { isVideoRow(it) }
        val start = playable.indexOfFirst { it === displaySong }.takeIf { it >= 0 }
            ?: playable.indexOfFirst { it.id == displaySong.id }
        if (start >= 0) {
            playQueue(
                ListQueue(
                    title = null,
                    items = playable.map {
                        when (it) {
                            is DisplaySong.LocalSong -> it.song.toMediaItem()
                            is DisplaySong.YouTubeSong -> it.songItem.toMediaItem()
                        }
                    },
                    startIndex = start,
                ),
            )
            return
        }
    }
    when (displaySong) {
        is DisplaySong.LocalSong -> {
            // A video song in the library is the same video as any other, and it is
            // the answer before playback starts rather than something discovered
            // halfway through it.
            if (displaySong.song.song.isVideo) {
                TvPlayback.playVideo(
                    context = context,
                    navigator = navigator,
                    videoId = displaySong.id,
                    title = displaySong.title,
                    channelName = displaySong.artists,
                )
            } else {
                playQueue(
                    ListQueue(
                        title = displaySong.song.song.title,
                        items = listOf(displaySong.song.toMediaItem()),
                        startIndex = 0,
                    ),
                )
            }
        }
        is DisplaySong.YouTubeSong -> {
            // Decided in one place with every other shelf, which is what makes a
            // video a video here as it is on the artist screen. This row is what the
            // home shelves, playlists and search results all use, and it went
            // straight to the music queue - so those were the surfaces where a video
            // arrived as sound first and a picture afterwards, if at all.
            if (TvPlayback.isVideo(displaySong.songItem)) {
                TvPlayback.playVideo(
                    context = context,
                    navigator = navigator,
                    videoId = displaySong.id,
                    title = displaySong.title,
                    channelName = displaySong.artists,
                )
            } else {
                playQueue(com.auramusic.app.playback.queues.YouTubeQueue(
                    com.auramusic.innertube.models.WatchEndpoint(videoId = displaySong.songItem.id)
                ))
            }
        }
    }
}

private fun isVideoRow(displaySong: DisplaySong): Boolean = when (displaySong) {
    is DisplaySong.LocalSong -> displaySong.song.song.isVideo
    is DisplaySong.YouTubeSong -> TvPlayback.isVideo(displaySong.songItem)
}

private fun PlayerConnection?.playAll(displaySongs: List<DisplaySong>, title: String?) {
    if (this == null || displaySongs.isEmpty()) return

    val localSongs = displaySongs.filterIsInstance<DisplaySong.LocalSong>().map { it.song }
    val ytSongs = displaySongs.filterIsInstance<DisplaySong.YouTubeSong>().map { it.songItem }

    if (localSongs.isNotEmpty()) {
        // If we have local songs, play them
        playQueue(
            ListQueue(
                title = title,
                items = localSongs.map { it.toMediaItem() },
                startIndex = 0,
            ),
        )
    } else if (ytSongs.isNotEmpty()) {
        // If we only have YouTube songs, play the first one
        playQueue(com.auramusic.app.playback.queues.YouTubeQueue(
            com.auramusic.innertube.models.WatchEndpoint(videoId = ytSongs.first().id)
        ))
    }
}


