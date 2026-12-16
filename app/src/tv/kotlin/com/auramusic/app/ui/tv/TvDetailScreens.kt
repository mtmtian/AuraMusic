/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import com.auramusic.app.tv.loadTvAlbum
import com.auramusic.app.tv.needsTvAlbum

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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import com.auramusic.app.extensions.toMediaItem
import com.auramusic.app.playback.PlayerConnection
import com.auramusic.app.playback.queues.ListQueue
import com.auramusic.app.ui.component.AuraCanvasImage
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
import com.auramusic.app.utils.TvEvidence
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
fun TvAlbumDetailScreen(
    albumId: String,
    playerConnection: PlayerConnection?,
    onBackClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    onNavigateUp: (() -> Unit)? = null,
    card: AlbumItem? = null,
    fromLibrary: Boolean = false,
) {
    BackHandler { onBackClick() }
    val database = LocalDatabase.current

    val catalog = LocalTvCatalog.current
    val session = catalog?.session
    val visit = LocalTvFocusVisit.current
    // Wait for both Room results before deciding whether this is a local-only release.
    val snapshot by remember(database, albumId) {
        combine(database.album(albumId), database.albumSongs(albumId)) { album, songs -> album to songs }
    }.collectAsState(null)
    val localAlbum = snapshot?.first
    val localSongs = snapshot?.second.orEmpty()
    val entity = localAlbum?.album
    val fetch = snapshot != null && needsTvAlbum(entity?.isLocal == true, entity?.songCount ?: 0,
        localSongs.size, card != null)
    var page by remember(albumId, session, card) { mutableStateOf<com.auramusic.innertube.pages.AlbumPage?>(null) }
    var albumFailed by remember(albumId, session, card) { mutableStateOf(false) }
    var albumReload by remember(albumId) { mutableStateOf(0) }

    LaunchedEffect(albumId, session, card, fromLibrary, fetch, albumReload) {
        if (session == null || !fetch) return@LaunchedEffect
        val selected = card ?: AlbumItem(
            browseId = albumId, playlistId = entity?.playlistId.orEmpty(),
            title = entity?.title ?: "Album", artists = null, thumbnail = entity?.thumbnailUrl.orEmpty(),
        )
        try {
            val result = withTimeoutOrNull(25_000) {
                while (!session.ready()) delay(50)
                val signed = fromLibrary && session.authenticated(TvFeed.Albums)
                withContext(Dispatchers.IO) {
                    loadTvAlbum(selected) { id, token ->
                        check(session.ready())
                        YouTube.tvBrowse(id, token, signed).also { check(session.ready()) }
                    }
                }
            }
            page = result
            albumFailed = result == null
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            albumFailed = true
        }
    }

    val remote = page.takeIf { fetch }
    val displaySongs = visibleTvTracks(remote?.songs?.map { DisplaySong.YouTubeSong(it) }
        ?: localSongs.map { DisplaySong.LocalSong(it) })
    val info = remote?.album ?: card
    val displayTitle = info?.title ?: entity?.title ?: "Album"
    val displaySubtitle = info?.artists?.joinToString(", ") { it.name }?.ifBlank { null }
        ?: localAlbum?.artists?.joinToString(", ") { it.name }.orEmpty()
    val displayThumbnail = info?.thumbnail?.ifBlank { null } ?: entity?.thumbnailUrl
    val songCount = displaySongs.size

    // Like button (YouTube albums only; syncs to library + YouTube Music account)
    val scope = rememberCoroutineScope()
    val isAlbumLiked = localAlbum?.album?.bookmarkedAt != null
    val showAlbumLike = localAlbum?.album?.isLocal != true
    val onAlbumLikeClick: () -> Unit = {
        scope.launch(Dispatchers.IO) {
            val existing = database.album(albumId).first()
            if (existing == null) {
                val playlistId = remote?.album?.playlistId.orEmpty()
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
        meta = if (displaySongs.isNotEmpty() || remote != null || entity?.isLocal == true) "$songCount songs" else "",
        thumbnailUrl = displayThumbnail,
        displaySongs = displaySongs,
        playerConnection = playerConnection,
        playAllTitle = displayTitle,
        origin = TvEvidence.Origin.ALBUM,
        onBackClick = onBackClick,
        focusRequester = focusRequester,
        onNavigateUp = onNavigateUp,
        showLikeButton = showAlbumLike && (localAlbum != null || remote != null),
        accountSaved = LocalTvCatalog.current?.saved(TvFeed.Albums, albumId) == true,
        isLiked = isAlbumLiked,
        onLikeClick = onAlbumLikeClick,
        // Who made it, so the canvas is looked up by the same pair the phone asks in.
        // The title is already this layout's own.
        backdropArtist = displaySubtitle,
        loading = displaySongs.isEmpty() && (snapshot == null || fetch && remote == null && !albumFailed),
        errorMessage = when {
            fetch && albumFailed -> stringResource(R.string.tv_album_unavailable)
            displaySongs.isEmpty() && snapshot != null && (!fetch || remote != null) -> stringResource(R.string.tv_album_unavailable)
            else -> null
        },
        onRetry = if (fetch) ({ visit?.retryContent(); albumFailed = false; albumReload++ }) else null,
    )
}

/* ------------------------------ Artist ------------------------------ */

@Composable
fun TvArtistDetailScreen(artistId: String, playerConnection: PlayerConnection?, onBackClick: () -> Unit, focusRequester: FocusRequester? = null, onNavigateUp: (() -> Unit)? = null) {
    BackHandler { onBackClick() }
    val database = LocalDatabase.current
    val navigator = LocalTvNavigator.current

    val localArtist by remember(database, artistId) { database.artist(artistId) }.collectAsState(null)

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
    val isSubscribed = localArtist?.artist?.bookmarkedAt != null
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
    val tracks = visibleTvTracks(localSongs.map { DisplaySong.LocalSong(it) } + ytSongs
        .filterNot { remote -> localSongs.any { it.id == remote.id } }
        .map { DisplaySong.YouTubeSong(it) })
    val context = LocalContext.current
    val catalog = LocalTvCatalog.current
    val sections = page?.sections.orEmpty().mapNotNull { section ->
        if ((section.items.firstOrNull() as? SongItem)?.album != null) return@mapNotNull null
        val visible = catalog?.session?.filter(section.items).orEmpty()
        if (visible.isEmpty()) null else section.copy(items = visible)
    }
    TvDetailLayout(
        title = displayTitle, subtitle = page?.monthlyListenerCount.orEmpty(), meta = "",
        thumbnailUrl = displayThumbnail, displaySongs = tracks, playerConnection = playerConnection,
        playAllTitle = displayTitle, origin = TvEvidence.Origin.ARTIST,
        onBackClick = onBackClick, focusRequester = focusRequester,
        onNavigateUp = onNavigateUp, showLikeButton = true, isLiked = isSubscribed,
        accountSaved = catalog?.saved(TvFeed.Artists, artistId) == true,
        hasShelves = sections.isNotEmpty(),
        onLikeClick = onSubscribeClick, backdropArtist = displayTitle, roundArtwork = true,
    ) {
        sections.forEachIndexed { index, section ->
            item(key = "artist-section-$index") {
                YouTubeSectionRow(
                    title = section.title, items = section.items,
                    focusSection = "artist-shelf-$index", playerConnection = playerConnection,
                    onYTItemClick = {
                        TvEvidence.from(TvEvidence.Origin.ARTIST) {
                            handleYTSearchItemClick(context, it, playerConnection, navigator)
                        }
                    },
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
    val isLikedMusic = remoteId == "LM" || remoteId == "VLLM"
    val catalog = LocalTvCatalog.current
    val likes = if (isLikedMusic && catalog?.session?.authenticated(TvFeed.Likes) == true)
        rememberTvLibraryFeed(TvFeed.Likes) else null
    val remoteLikes = likes?.completeItems()?.filterIsInstance<SongItem>().orEmpty()

    val localPlaylistSongs by database.playlistSongs(playlistId).collectAsState(emptyList())
    val localLikedSongs by database.likedSongs(SongSortType.CREATE_DATE, false).collectAsState(emptyList())

    val localSongs = if (isLikedMusic) catalog?.session?.filterLocal(localLikedSongs).orEmpty()
        else localPlaylistSongs.map { it.song }
    val deviceLikes = isLikedMusic && remoteLikes.isEmpty() && localSongs.isNotEmpty()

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

    val displaySongs = visibleTvTracks(if (remoteLikes.isNotEmpty()) {
        remoteLikes.map { DisplaySong.YouTubeSong(it) }
    } else if (localSongs.isNotEmpty()) {
        localSongs.map { DisplaySong.LocalSong(it) }
    } else {
        ytSongs.value?.map { DisplaySong.YouTubeSong(it) } ?: emptyList()
    })

    val displayTitle = if (isLikedMusic) {
        stringResource(R.string.liked_songs)
    } else {
        localPlaylist?.playlist?.name ?: ytPlaylist.value?.title ?: "Playlist"
    }
    val displayThumbnail = if (isLikedMusic) {
        remoteLikes.firstOrNull()?.thumbnail ?: localSongs.firstOrNull()?.thumbnailUrl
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
        subtitle = if (deviceLikes) "On this device" else "",
        meta = when {
            isLikedMusic && catalog?.session?.signedIn != true -> stringResource(R.string.login)
            isLikedMusic && likes == null -> "YouTube Music sync is off"
            likes?.failed == true -> stringResource(R.string.error_loading)
            likes != null && !likes.complete -> stringResource(R.string.tv_loading)
            displaySongs.isNotEmpty() || ytSongs.value != null || !isYtPlaylist -> "$songCount songs"
            else -> ""
        },
        thumbnailUrl = displayThumbnail,
        displaySongs = displaySongs,
        playerConnection = playerConnection,
        playAllTitle = displayTitle,
        origin = TvEvidence.Origin.PLAYLIST,
        onBackClick = onBackClick,
        focusRequester = focusRequester,
        onNavigateUp = onNavigateUp,
        showLikeButton = isYtPlaylist && (localPlaylist != null || ytPlaylist.value != null),
        accountSaved = !isLikedMusic && catalog?.saved(TvFeed.Playlists, remoteId) == true,
        isLiked = isLiked,
        onLikeClick = onLikeClick,
        loading = (likes?.loading == true && displaySongs.isEmpty()) || isYtPlaylist && displaySongs.isEmpty() && ytSongs.value == null && ytError == null,
        errorMessage = if (ytError != null || likes?.failed == true) stringResource(R.string.error_loading) else null,
        onRetry = if (likes?.failed == true) {
            { catalog?.load(TvFeed.Likes, more = likes.next != null, refresh = true); Unit }
        } else if (ytError != null) {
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
    lyricWash: androidx.compose.ui.graphics.Brush? = null,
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
            if (lyricWash != null) Box(Modifier.fillMaxSize().background(lyricWash, alpha = 0.94f))
            else Box(Modifier.fillMaxSize().background(behind.copy(alpha = 0.82f)))
        }
    } else if (lyricWash != null) {
        Box(modifier.fillMaxSize().background(lyricWash))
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
    /** The screen this page is, for the projector log only. */
    origin: TvEvidence.Origin,
    onBackClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    onNavigateUp: (() -> Unit)? = null,
    showLikeButton: Boolean = false,
    accountSaved: Boolean = false,
    hasShelves: Boolean = false,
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
    val navigator = LocalTvNavigator.current
    val listState = rememberLazyListState()
    val visit = LocalTvFocusVisit.current
    val trackKeys = remember(displaySongs) { tvFocusKeys("tracks", displaySongs.map { it.id }) }
    restoreTvFocusGroup("tracks", trackKeys, listState, ready = !loading) {
        if (!runCatching { entryFocus.requestFocus() }.getOrDefault(false)) onNavigateUp?.invoke()
    }
    val nowPlaying by playerConnection?.mediaMetadata?.collectAsState(null) ?: remember { mutableStateOf(null) }
    val currentIndex by playerConnection?.currentMediaItemIndex?.collectAsState() ?: remember { mutableStateOf(-1) }
    val repeats = remember(displaySongs) { displaySongs.groupingBy { it.id }.eachCount().filterValues { it > 1 }.keys }
    // currentWindowIndex follows shuffle order. A row's ordinal belongs to the original timeline.
    val queue by playerConnection?.queueWindows?.collectAsState() ?: remember { mutableStateOf(emptyList()) }
    fun sameOccurrence(index: Int): Boolean = displaySongs[index].id !in repeats ||
        playerConnection?.player?.let { player ->
            player.currentMediaItemIndex == index && player.mediaItemCount == displaySongs.size &&
                displaySongs.indices.all { player.getMediaItemAt(it).mediaId == displaySongs[it].id }
        } == true
    val markedIndex = remember(queue, currentIndex, nowPlaying, displaySongs) {
        currentIndex.takeIf { it in displaySongs.indices && sameOccurrence(it) }
    }
    val focusShelf = displaySongs.isEmpty() && hasShelves && accountSaved
    LaunchedEffect(loading, displaySongs.isNotEmpty(), focusShelf) {
        if (!loading && visit?.pending == null && visit?.usedRemote != true) {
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
                TvCover(thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(1f).tvArrive(thumbnailUrl, y = 6.dp),
                    if (roundArtwork) CircleShape else TvShape.cover)
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall)
                if (displaySongs.isNotEmpty()) {
                    TvPrimaryButton(stringResource(R.string.play_all), Modifier.fillMaxWidth(), focusRequester = entryFocus) {
                        TvEvidence.from(origin) { playerConnection.playAll(displaySongs, playAllTitle) }
                        if (playerConnection != null) navigator.navigate(TvDestination.Player)
                    }
                    TvSecondaryButton(stringResource(R.string.shuffle), Modifier.fillMaxWidth()) {
                        TvEvidence.from(origin) { playerConnection.playAll(displaySongs.shuffled(), playAllTitle) }
                        if (playerConnection != null) navigator.navigate(TvDestination.Player)
                    }
                }
                if (accountSaved) {
                    // The catalog is read-only. Do not offer a duplicate cloud action based on absent Room metadata.
                    Text("In your YouTube Music library", style = MaterialTheme.typography.bodySmall)
                } else if (showLikeButton) {
                    TvSecondaryButton(
                        stringResource(if (roundArtwork) { if (isLiked) R.string.subscribed else R.string.subscribe } else { if (isLiked) R.string.liked else R.string.like }),
                        Modifier.fillMaxWidth().then(if (displaySongs.isEmpty() && errorMessage == null) Modifier.focusRequester(entryFocus) else Modifier),
                        onClick = onLikeClick,
                    )
                }
            }
            LazyColumn(
                Modifier.weight(0.72f).fillMaxHeight()
                    .then(if (focusShelf) Modifier.focusRequester(entryFocus) else Modifier),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(displaySongs, key = { index, _ -> trackKeys[index].lazyKey }) { index, song ->
                    SongRowItem(
                        displaySong = song,
                        isCurrent = nowPlaying?.id == song.id && (song.id !in repeats || markedIndex == index),
                        onClick = {
                            if (!sameOccurrence(index) || !TvPlayback.openCurrent(playerConnection, navigator, song.id)) {
                                TvEvidence.from(origin) {
                                    playerConnection.playAll(displaySongs, playAllTitle, startIndex = index)
                                }
                                if (playerConnection != null) navigator.navigate(TvDestination.Player)
                            }
                        },
                        modifier = Modifier.tvFocusItem(trackKeys[index], index),
                        index = index + 1,
                    )
                }
                if (displaySongs.isNotEmpty() && errorMessage != null) item {
                    TvErrorScreen(errorMessage, onRetry = onRetry)
                }
                if (displaySongs.isEmpty()) item {
                    when {
                        loading -> TvLoadingScreen()
                        errorMessage != null && onRetry == null -> Column {
                            Text(errorMessage)
                            TvPrimaryButton(stringResource(R.string.close), focusRequester = entryFocus, onClick = onBackClick)
                        }
                        errorMessage != null -> TvErrorScreen(
                            errorMessage, onRetry = onRetry, focusRequester = entryFocus,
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
        modifier, index, displaySong.explicit,
        mv = when (displaySong) {
            is DisplaySong.YouTubeSong -> tvMv(displaySong.songItem)
            is DisplaySong.LocalSong -> LocalTvMvIndex.current[displaySong.id]
        },
        onClick = onClick,
    )
}

@Composable
private fun visibleTvTracks(items: List<DisplaySong>): List<DisplaySong> {
    val session = LocalTvCatalog.current?.session ?: return emptyList()
    return items.filter(session::visible)
}

private fun PlayerConnection?.playAll(
    displaySongs: List<DisplaySong>,
    title: String?,
    startIndex: Int = 0,
) {
    if (this == null || startIndex !in displaySongs.indices) return
    // Use the displayed order, including repeated items and video songs.
    val items = displaySongs.map { row ->
        when (row) {
            is DisplaySong.LocalSong -> row.song.toMediaItem()
            is DisplaySong.YouTubeSong -> row.songItem.toMediaItem()
        }
    }
    playQueue(ListQueue(title = title, items = items, startIndex = startIndex))
}
