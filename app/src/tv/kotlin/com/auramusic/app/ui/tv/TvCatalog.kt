package com.auramusic.app.ui.tv

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.Preferences
import com.auramusic.app.constants.*
import com.auramusic.app.db.entities.Song
import com.auramusic.app.extensions.filterExplicit as filterLocalExplicit
import com.auramusic.app.extensions.filterVideoSongs as filterLocalVideos
import com.auramusic.app.utils.dataStore
import com.auramusic.innertube.YouTube
import com.auramusic.innertube.models.*
import com.auramusic.innertube.models.response.BrowseResponse
import com.auramusic.innertube.pages.HomePage
import com.auramusic.innertube.pages.LibraryPage
import com.auramusic.innertube.pages.PlaylistPage
import com.auramusic.innertube.pages.PageHelper
import com.auramusic.innertube.pages.RelatedPage
import com.auramusic.innertube.utils.parseCookieString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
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
    val explicit = p[HideExplicitKey] ?: false
    private val video = p[HideVideoSongsKey] ?: false

    fun authenticated(feed: TvFeed) = signedIn && if (feed == TvFeed.Home) personalized else sync

    // App observes these fields independently. Don't issue a request with a previous channel.
    fun ready() = YouTube.cookie.orEmpty() == cookie.orEmpty() && YouTube.oauthToken == token &&
        YouTube.dataSyncId == channel && (visitor == null || YouTube.visitorData == visitor)

    fun visible(track: DisplaySong) = when (track) {
        is DisplaySong.LocalSong -> filterLocal(listOf(track.song)).isNotEmpty()
        is DisplaySong.YouTubeSong -> filter(listOf(track.songItem)).isNotEmpty()
    }

    fun filterLocal(items: List<Song>) = items.filterLocalExplicit(explicit).filterLocalVideos(video)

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
    val previousIds: Set<String> = emptySet(),
) {
    val complete get() = loaded && !loading && !failed && next == null
    // A known positive survives pagination and a failed refresh, scoped to this account.
    fun containsSaved(id: String) = id in previousIds || rows.any { row -> row.items.any { it.id == id } }

    fun refreshing() = TvFeedState(previousIds = previousIds + rows.flatMap { row -> row.items.map { it.id } })

    // Never represent an in-flight or truncated collection as the whole playlist.
    fun completeItems() = if (complete) rows.flatMap { it.items }.distinctBy { it.id } else emptyList()
}

internal fun TvFeedState.append(page: TvPage): TvFeedState {
    check(page.next == null || page.next != next && page.next !in seen && seen.size < 200)
    return TvFeedState(
        rows = rows + page.rows, next = page.next, loaded = true,
        seen = if (next == null) seen else seen + next,
        previousIds = if (page.next == null) emptySet() else previousIds,
    )
}

// Each session owns its snapshot and scope. A cancelled response cannot update another account.
internal class TvCatalog(val session: TvSession, private val scope: CoroutineScope) {
    private val feeds = mutableStateMapOf<TvFeed, TvFeedState>()
    operator fun get(feed: TvFeed) = feeds[feed] ?: TvFeedState()

    private suspend fun request(feed: TvFeed, next: String?): TvPage {
        suspend fun fetch(id: String): TvPage {
            check(session.ready())
            return YouTube.tvBrowse(id, next, session.authenticated(feed)).tvResponse(feed)
        }
        // Do not treat the general library (FEmusic_liked_videos) as likes.
        // Verify an empty generated playlist against the alternate playlist route.
        if (feed != TvFeed.Likes || next != null) return fetch(feed.browseId)
        return tvLikedPage(::fetch)
    }

    fun saved(feed: TvFeed, id: String): Boolean =
        session.authenticated(feed) && get(feed).containsSaved(id)

    fun refreshLibrary() {
        TvFeed.entries.filter { it != TvFeed.Home }.forEach { load(it, refresh = true) }
    }

    fun load(feed: TvFeed, more: Boolean = false, refresh: Boolean = false) {
        if (feed != TvFeed.Home && !session.authenticated(feed)) return
        val old = get(feed)
        if (old.loading || more && old.next == null || !more && old.loaded && !refresh) return
        val start = if (more) old else old.refreshing()
        feeds[feed] = start.copy(loading = true, failed = false)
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
                feeds[feed] = result ?: start.copy(failed = true)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                feeds[feed] = start.copy(failed = true)
            }
        }
    }
}

internal suspend fun tvLikedPage(fetch: suspend (String) -> TvPage): TvPage {
    val primary = try {
        fetch(TvFeed.Likes.browseId)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }
    if (primary != null && (primary.rows.any { it.items.isNotEmpty() } || primary.next != null)) return primary
    // If the alternate request fails we cannot conclude the account really is empty.
    return fetch("LM")
}

internal val LocalTvHomeCatalog = staticCompositionLocalOf<TvCatalog?> { null }
internal val LocalTvCatalog = staticCompositionLocalOf<TvCatalog?> { null }

@Composable
internal fun rememberTvCatalog(home: Boolean = false): TvCatalog? {
    val context = LocalContext.current.applicationContext
    val flow = remember(context, home) {
        context.dataStore.data.distinctUntilChangedBySession(home).map { TvSession(it) }
    }
    val session by flow.collectAsState(initial = null)
    return key(session) {
        val scope = rememberCoroutineScope()
        remember(session) { session?.let { TvCatalog(it, scope) } }
    }
}

internal fun kotlinx.coroutines.flow.Flow<Preferences>.distinctUntilChangedBySession(home: Boolean) =
    distinctUntilChanged { a, b ->
        listOf(InnerTubeCookieKey, InnerTubeOAuthTokenKey, VisitorDataKey, DataSyncIdKey, AccountChannelHandleKey)
            .all { a[it] == b[it] } &&
            listOf(if (home) UseLoginForBrowse else YtmSyncKey, HideExplicitKey, HideVideoSongsKey)
                .all { a[it] == b[it] }
    }

private val tvJson = Json { ignoreUnknownKeys = true; explicitNulls = false }

// Shared response classes default missing arrays to empty. Validate before decoding so
// a changed wire format cannot turn a partial library into a successful final page.
internal fun JsonObject.tvResponse(feed: TvFeed): TvPage {
    val continuation = get("continuationContents") as? JsonObject
    fun requireList(parent: JsonObject?, field: String) {
        if (parent != null) check(parent[field] is JsonArray)
    }
    val gridTokens = mutableSetOf<String>()
    fun inspectGrid(grid: JsonObject?) {
        if (grid == null) return
        requireList(grid, "items")
        for (item in grid.getValue("items") as JsonArray) {
            val marker = item.jsonObject["continuationItemRenderer"] ?: continue
            val cursor = tvJson.decodeFromJsonElement<ContinuationItemRenderer>(marker)
            val token = cursor.continuationEndpoint?.continuationCommand?.token
            check(!token.isNullOrBlank())
            gridTokens += token
        }
    }
    val sections = continuation?.get("sectionListContinuation") as? JsonObject
    requireList(sections, "contents")
    inspectGrid(continuation?.get("gridContinuation") as? JsonObject)
    requireList(continuation?.get("musicPlaylistShelfContinuation") as? JsonObject, "contents")
    requireList(continuation?.get("musicShelfContinuation") as? JsonObject, "contents")
    val first = get("contents") as? JsonObject
    val twoColumn = first?.get("twoColumnBrowseResultsRenderer") as? JsonObject
    val secondary = twoColumn?.get("secondaryContents") as? JsonObject
    val singleColumn = first?.get("singleColumnBrowseResultsRenderer") as? JsonObject
    val tabs = singleColumn?.get("tabs") as? JsonArray
    val tab = (tabs?.firstOrNull() as? JsonObject)?.get("tabRenderer") as? JsonObject
    val tabContent = tab?.get("content") as? JsonObject
    for (source in listOfNotNull(first, secondary, tabContent, sections)) {
        val list = source["sectionListRenderer"] as? JsonObject ?: source
        (list["contents"] as? JsonArray)?.forEach {
            requireList(it.jsonObject["musicPlaylistShelfRenderer"] as? JsonObject, "contents")
            inspectGrid(it.jsonObject["gridRenderer"] as? JsonObject)
        }
    }
    val response = tvJson.decodeFromJsonElement<BrowseResponse>(this)
    if (feed == TvFeed.Home) return response.homeRows()
    check(gridTokens.size <= 1)
    return response.libraryRows(feed, gridTokens.singleOrNull())
}

private fun BrowseResponse.sections() =
    contents?.twoColumnBrowseResultsRenderer?.secondaryContents?.sectionListRenderer
        ?: contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()?.tabRenderer?.content?.sectionListRenderer
        ?: contents?.sectionListRenderer

private fun List<Continuation>?.tvToken(): String? {
    if (isNullOrEmpty()) return null
    // An unrecognised continuation is a failed page, never an end-of-list marker.
    return firstNotNullOfOrNull { it.nextContinuationData?.continuation?.takeIf(String::isNotBlank) }
        ?: error("Unrecognised continuation")
}

internal fun BrowseResponse.homeRows(): TvPage {
    val first = sections()
    val more = continuationContents?.sectionListContinuation
    val sections = checkNotNull(first?.contents ?: more?.contents)
    val rows = sections.mapNotNull { entry ->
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
    check(rows.isNotEmpty() || sections.isEmpty())
    return TvPage(rows, (first?.continuations ?: more?.continuations).tvToken())
}

internal fun BrowseResponse.libraryRows(feed: TvFeed, gridToken: String? = null): TvPage {
    val first = sections()
    val more = continuationContents
    val list = first?.contents ?: more?.sectionListContinuation?.contents
    val grids = list.orEmpty().mapNotNull { it.gridRenderer }
    val playlists = list.orEmpty().mapNotNull { it.musicPlaylistShelfRenderer }
    val shelves = list.orEmpty().mapNotNull { it.musicShelfRenderer } + listOfNotNull(more?.musicShelfContinuation)
    val actions = onResponseReceivedActions.orEmpty().mapNotNull { it.appendContinuationItemsAction }
        .map { checkNotNull(it.continuationItems) }
    check(grids.isNotEmpty() || more?.gridContinuation != null || playlists.isNotEmpty() ||
        more?.musicPlaylistShelfContinuation != null || shelves.any { it.contents != null } || actions.isNotEmpty())
    val cards = grids.flatMap { it.items } + more?.gridContinuation?.items.orEmpty()
    // Preserve all playlist sections and appended actions. A separate recommendations
    // shelf beside a playlist is not part of the user's liked songs.
    val playlistPage = playlists.isNotEmpty() || more?.musicPlaylistShelfContinuation != null
    val entries = playlists.flatMap { it.contents } + more?.musicPlaylistShelfContinuation?.contents.orEmpty() +
        (if (!playlistPage)
            shelves.flatMap { it.contents.orEmpty() } else emptyList()) + actions.flatten()
    val items = cards.mapNotNull { card ->
        card.musicTwoRowItemRenderer?.let {
            if (feed == TvFeed.Albums) it.tvAlbum() else LibraryPage.fromMusicTwoRowItemRenderer(it)
        }
    } + entries.getItems().mapNotNull {
        when (feed) {
            TvFeed.Likes -> PlaylistPage.fromMusicResponsiveListItemRenderer(it)
                ?: LibraryPage.fromMusicResponsiveListItemRenderer(it)
            TvFeed.Albums -> it.tvAlbum()
            else -> LibraryPage.fromMusicResponsiveListItemRenderer(it)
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
    entries.forEach { entry ->
        entry.continuationItemRenderer?.let {
            check(!it.continuationEndpoint?.continuationCommand?.token.isNullOrBlank())
        }
    }
    // Outer cursors belong to the result only if no other shelf could own them.
    val standalone = list.orEmpty().all { it.musicPlaylistShelfRenderer != null }
    val outer = if (feed != TvFeed.Likes || standalone) {
        more?.sectionListContinuation?.continuations.tvToken() ?: first?.continuations.tvToken()
    } else null
    val own = when {
        playlistPage -> playlists.firstNotNullOfOrNull { it.continuations.tvToken() }
            ?: more?.musicPlaylistShelfContinuation?.continuations.tvToken()
        else -> gridToken ?: grids.firstNotNullOfOrNull { it.continuations.tvToken() }
            ?: more?.gridContinuation?.continuations.tvToken()
            ?: shelves.firstNotNullOfOrNull { it.continuations.tvToken() }
    }
    val next = actions.flatten().getContinuation() ?: entries.getContinuation() ?: own ?: outer
    check(valid.isNotEmpty() || (cards.isEmpty() || gridToken != null) && entries.all { it.continuationItemRenderer != null } &&
        (entries.isEmpty() || next != null))
    return TvPage(listOf(TvShelfData(feed.name, valid)), next)
}

private fun MusicResponsiveListItemRenderer.tvAlbum(): AlbumItem? {
    val browseId = navigationEndpoint?.browseEndpoint?.browseId ?: return null
    if (!isAlbum && !browseId.startsWith("MPREb_")) return null
    return AlbumItem(
        browseId = browseId, playlistId = PageHelper.watchEndpoint(this)?.playlistId.orEmpty(),
        title = flexColumns.firstOrNull()?.musicResponsiveListItemFlexColumnRenderer?.text?.runs?.firstOrNull()?.text
            ?: return null,
        artists = PageHelper.extractRuns(flexColumns, "MUSIC_PAGE_TYPE_ARTIST").map {
            Artist(it.text, it.navigationEndpoint?.browseEndpoint?.browseId)
        }, thumbnail = thumbnail?.musicThumbnailRenderer?.getThumbnailUrl().orEmpty(),
        explicit = badges?.any { it.musicInlineBadgeRenderer?.icon?.iconType == "MUSIC_EXPLICIT_BADGE" } == true,
    )
}

private fun MusicTwoRowItemRenderer.tvAlbum(): AlbumItem? {
    val browseId = navigationEndpoint.browseEndpoint?.browseId ?: return null
    if (!isAlbum && !browseId.startsWith("MPREb_")) return null
    // TV opens album detail by browseId, even if no overlay playlist was provided.
    return AlbumItem(
        browseId = browseId, playlistId = PageHelper.watchEndpoint(this)?.playlistId.orEmpty(),
        title = title.runs?.firstOrNull()?.text ?: return null,
        artists = subtitle?.runs.orEmpty().mapNotNull { run ->
            val id = run.navigationEndpoint?.browseEndpoint?.browseId ?: return@mapNotNull null
            if (id.startsWith("UC")) Artist(run.text, id) else null
        },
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
