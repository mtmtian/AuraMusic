package com.auramusic.app.ui.tv

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.Preferences
import com.auramusic.app.constants.*
import com.auramusic.app.utils.dataStore
import com.auramusic.innertube.YouTube
import com.auramusic.innertube.models.*
import com.auramusic.innertube.models.response.BrowseResponse
import com.auramusic.innertube.pages.HomePage
import com.auramusic.innertube.pages.LibraryPage
import com.auramusic.innertube.pages.PlaylistPage
import com.auramusic.innertube.pages.RelatedPage
import com.auramusic.innertube.utils.parseCookieString
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal enum class TvFeed(val browseId: String) {
    Home("FEmusic_home"), Likes("VLLM"), Playlists("FEmusic_liked_playlists"),
    Artists("FEmusic_library_corpus_artists"), Albums("FEmusic_liked_albums"),
}

internal class TvSession(p: Preferences) {
    private val cookie = p[InnerTubeCookieKey]
    private val token = p[InnerTubeOAuthTokenKey]?.takeIf { it.isNotBlank() }
    private val channel = p[DataSyncIdKey]?.let {
        if (it.endsWith("||")) it.substringBefore("||") else it.substringAfter("||")
    }?.takeUnless { it.isBlank() || it == "null" }
    private val visitor = p[VisitorDataKey]?.takeUnless { it.isBlank() || it == "null" }
    val signedIn = token != null || runCatching {
        !parseCookieString(cookie.orEmpty())["SAPISID"].isNullOrBlank()
    }.getOrDefault(false)
    val sync = p[YtmSyncKey] ?: true
    private val personalized = p[UseLoginForBrowse] ?: true
    private val explicit = p[HideExplicitKey] ?: false
    private val video = p[HideVideoSongsKey] ?: false

    fun authenticated(feed: TvFeed) = signedIn && if (feed == TvFeed.Home) personalized else sync

    // App observes these fields independently. Don't issue a request with a previous channel.
    fun ready() = YouTube.cookie.orEmpty() == cookie.orEmpty() && YouTube.oauthToken == token &&
        YouTube.dataSyncId == channel && (visitor == null || YouTube.visitorData == visitor)

    fun filter(items: List<YTItem>) = items.filterOutNulls().filterExplicit(explicit).filterVideoSongs(video)
}

internal data class TvShelfData(val title: String, val items: List<YTItem>, val source: String = title)
internal data class TvPage(val rows: List<TvShelfData>, val next: String?)
internal data class TvFeedState(
    val rows: List<TvShelfData> = emptyList(),
    val next: String? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val loaded: Boolean = false,
    val seen: Set<String> = emptySet(),
)

internal fun TvFeedState.append(page: TvPage): TvFeedState {
    check(page.next == null || page.next != next && page.next !in seen && seen.size < 200)
    return TvFeedState(
        rows = rows + page.rows, next = page.next, loaded = true,
        seen = if (next == null) seen else seen + next,
    )
}

// Each session owns its snapshot and scope. A cancelled response cannot update another account.
internal class TvCatalog(val session: TvSession, private val scope: CoroutineScope) {
    private val feeds = mutableStateMapOf<TvFeed, TvFeedState>()
    operator fun get(feed: TvFeed) = feeds[feed] ?: TvFeedState()

    private suspend fun request(feed: TvFeed, next: String?): TvPage {
        suspend fun fetch(id: String): TvPage {
            check(session.ready())
            val response = YouTube.tvBrowse(id, next, session.authenticated(feed))
            return if (feed == TvFeed.Home) response.homeRows() else response.libraryRows(feed)
        }
        // Do not treat the general library (FEmusic_liked_videos) as likes.
        // Verify an empty generated playlist against the alternate playlist route.
        if (feed != TvFeed.Likes || next != null) return fetch(feed.browseId)
        val primary = try {
            fetch(feed.browseId)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
        if (primary != null && (primary.rows.any { it.items.isNotEmpty() } || primary.next != null)) return primary
        return try {
            fetch("LM")
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            primary ?: throw failure
        }
    }

    fun refreshLibrary() {
        TvFeed.entries.filter { it != TvFeed.Home }.forEach { load(it, refresh = true) }
    }

    fun load(feed: TvFeed, more: Boolean = false, refresh: Boolean = false) {
        if (feed != TvFeed.Home && !session.authenticated(feed)) return
        val old = get(feed)
        if (old.loading || more && old.next == null || !more && old.loaded && !refresh) return
        val start = if (more) old else TvFeedState()
        feeds[feed] = old.copy(loading = true, failed = false)
        scope.launch {
            try {
                val result = withTimeoutOrNull(25_000L) {
                    while (!session.ready()) delay(50)
                    withContext(Dispatchers.IO) {
                        val page = request(feed, start.next)
                        check(session.ready())
                        start.append(page.copy(rows = page.rows.mapNotNull { row ->
                            val visible = session.filter(row.items)
                            if (visible.isEmpty()) null else row.copy(items = visible)
                        }))
                    }
                }
                feeds[feed] = result ?: old.copy(failed = true)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                feeds[feed] = old.copy(failed = true)
            }
        }
    }
}

internal val LocalTvCatalog = staticCompositionLocalOf<TvCatalog?> { null }

@Composable
internal fun rememberTvCatalog(): TvCatalog? {
    val context = LocalContext.current.applicationContext
    val flow = remember(context) {
        context.dataStore.data.distinctUntilChangedBySession().map { TvSession(it) }
    }
    val session by flow.collectAsState(initial = null)
    return key(session) {
        val scope = rememberCoroutineScope()
        remember(session) { session?.let { TvCatalog(it, scope) } }
    }
}

private fun kotlinx.coroutines.flow.Flow<Preferences>.distinctUntilChangedBySession() =
    distinctUntilChanged { a, b ->
        listOf(InnerTubeCookieKey, InnerTubeOAuthTokenKey, VisitorDataKey, DataSyncIdKey, AccountChannelHandleKey)
            .all { a[it] == b[it] } &&
            listOf(YtmSyncKey, UseLoginForBrowse, HideExplicitKey, HideVideoSongsKey).all { a[it] == b[it] }
    }

private fun BrowseResponse.sections() =
    contents?.twoColumnBrowseResultsRenderer?.secondaryContents?.sectionListRenderer
        ?: contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()?.tabRenderer?.content?.sectionListRenderer
        ?: contents?.sectionListRenderer

internal fun BrowseResponse.homeRows(): TvPage {
    val first = sections()
    val more = continuationContents?.sectionListContinuation
    val rows = checkNotNull(first?.contents ?: more?.contents).mapNotNull { entry ->
        val carousel = entry.musicCarouselShelfRenderer
        val header = carousel?.header?.musicCarouselShelfBasicHeaderRenderer
        val shelf = entry.musicShelfRenderer
        val title = (header?.title ?: shelf?.title)?.runs?.joinToString("") { it.text } ?: return@mapNotNull null
        val items = carousel?.contents?.mapNotNull { card ->
            card.musicTwoRowItemRenderer?.let { HomePage.Section.fromMusicTwoRowItemRenderer(it)
                ?: RelatedPage.fromMusicTwoRowItemRenderer(it) ?: it.tvAlbum() }
                ?: card.musicResponsiveListItemRenderer?.let { RelatedPage.fromMusicResponsiveListItemRenderer(it) }
        } ?: shelf?.contents?.getItems()?.mapNotNull { RelatedPage.fromMusicResponsiveListItemRenderer(it) }.orEmpty()
        val endpoint = header?.moreContentButton?.buttonRenderer?.navigationEndpoint?.browseEndpoint
        if (items.isEmpty()) null else TvShelfData(title, items, endpoint?.browseId ?: title)
    }
    return TvPage(rows, (first?.continuations ?: more?.continuations)?.getContinuation())
}

internal fun BrowseResponse.libraryRows(feed: TvFeed): TvPage {
    val first = sections()
    val more = continuationContents
    val list = first?.contents ?: more?.sectionListContinuation?.contents
    val grid = list?.firstNotNullOfOrNull { it.gridRenderer }
    val cards = grid?.items ?: more?.gridContinuation?.items
    val playlist = list?.firstNotNullOfOrNull { it.musicPlaylistShelfRenderer }
    val shelf = list?.firstNotNullOfOrNull { it.musicShelfRenderer } ?: more?.musicShelfContinuation
    val entries = playlist?.contents ?: more?.musicPlaylistShelfContinuation?.contents ?: shelf?.contents
        ?: onResponseReceivedActions?.firstNotNullOfOrNull { it.appendContinuationItemsAction?.continuationItems }
    val items = if (cards != null) {
        cards.mapNotNull { card -> card.musicTwoRowItemRenderer?.let { LibraryPage.fromMusicTwoRowItemRenderer(it) ?: it.tvAlbum() } }
    } else {
        checkNotNull(entries).getItems().mapNotNull {
            if (feed == TvFeed.Likes) PlaylistPage.fromMusicResponsiveListItemRenderer(it)
                ?: LibraryPage.fromMusicResponsiveListItemRenderer(it)
            else LibraryPage.fromMusicResponsiveListItemRenderer(it)
        }
    }
    val valid = items.filter {
        when (feed) {
            TvFeed.Likes -> it is SongItem
            TvFeed.Albums -> it is AlbumItem
            TvFeed.Artists -> it is ArtistItem
            TvFeed.Playlists -> it is PlaylistItem
            else -> false
        }
    }
    check(valid.isNotEmpty() || cards.isNullOrEmpty() && entries.isNullOrEmpty())
    val next = entries?.getContinuation() ?: grid?.continuations?.getContinuation()
        ?: more?.gridContinuation?.continuations?.getContinuation() ?: playlist?.continuations?.getContinuation()
        ?: more?.musicPlaylistShelfContinuation?.continuations?.getContinuation()
        ?: shelf?.continuations?.getContinuation() ?: more?.sectionListContinuation?.continuations?.getContinuation()
        ?: first?.continuations?.getContinuation()
    return TvPage(listOf(TvShelfData(feed.name, valid)), next)
}

private fun MusicTwoRowItemRenderer.tvAlbum(): AlbumItem? {
    val browseId = navigationEndpoint.browseEndpoint?.browseId ?: return null
    if (!isAlbum && !browseId.startsWith("MPREb_")) return null
    // TV opens album detail by browseId, even if no overlay playlist was provided.
    return AlbumItem(
        browseId = browseId, playlistId = "",
        title = title.runs?.firstOrNull()?.text ?: return null, artists = null,
        thumbnail = thumbnailRenderer.musicThumbnailRenderer?.getThumbnailUrl().orEmpty(),
        explicit = subtitleBadges?.any { it.musicInlineBadgeRenderer?.icon?.iconType == "MUSIC_EXPLICIT_BADGE" } == true,
    )
}

@Composable
internal fun rememberTvLibraryFeed(feed: TvFeed): TvFeedState {
    val catalog = LocalTvCatalog.current ?: return TvFeedState(loading = true)
    val state = catalog[feed]
    LaunchedEffect(catalog, feed, state.next, state.failed) {
        if (!state.failed) catalog.load(feed, more = state.next != null)
    }
    return state
}
