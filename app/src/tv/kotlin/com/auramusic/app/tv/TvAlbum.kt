package com.auramusic.app.tv

import com.auramusic.innertube.models.*
import com.auramusic.innertube.pages.AlbumPage
import com.auramusic.innertube.pages.PageHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

private val albumJson = Json { ignoreUnknownKeys = true; explicitNulls = false }
private val albumList = Regex("OLAK5uy[A-Za-z0-9_-]+")
internal class TvAlbumIdentityChangedException : Exception()

private fun String?.releaseList() = this?.removePrefix("VL")?.takeIf(albumList::matches)

private fun JsonElement?.child(key: String) = (this as? JsonObject)?.get(key)
private fun JsonElement?.items(key: String) = (child(key) as? JsonArray).orEmpty()
private fun JsonElement?.text(key: String) = (child(key) as? JsonPrimitive)?.contentOrNull
private fun JsonElement?.label() = items("runs").firstOrNull()?.text("text")

// Limit traversal to the release's own track shelf. Carousels can contain other editions.
private fun JsonObject.sections(): List<JsonElement> {
    val page = child("contents")
    val two = page.child("twoColumnBrowseResultsRenderer")
    val tabs = page.child("singleColumnBrowseResultsRenderer").items("tabs") + two.items("tabs")
    return listOf(two.child("secondaryContents"), page, tabs.firstOrNull()?.child("tabRenderer")?.child("content"))
        .flatMap { it.child("sectionListRenderer").items("contents") }
}

private fun JsonObject.release(card: AlbumItem): AlbumItem {
    val url = child("microformat").child("microformatDataRenderer").text("urlCanonical")
    val canonical = url?.substringAfter('?', "")?.split('&')?.firstOrNull { it.startsWith("list=") }
        ?.substringAfter('=')?.releaseList()
    val hint = card.playlistId.releaseList()
    check(canonical == null || hint == null || canonical == hint)
    val header = sections().firstNotNullOfOrNull { it.child("musicResponsiveHeaderRenderer") }
        ?: child("header").child("musicDetailHeaderRenderer")
    val artists = header.child("straplineTextOne").items("runs").mapNotNull { run ->
        val id = run.child("navigationEndpoint").child("browseEndpoint").text("browseId")
        if (id == null) null else run.text("text")?.let { Artist(it, id) }
    }
    val cover = header.child("thumbnail").child("musicThumbnailRenderer").child("thumbnail")
        .items("thumbnails").lastOrNull()?.text("url")
    return card.copy(
        playlistId = canonical ?: hint.orEmpty(),
        title = header.child("title").label() ?: card.title,
        artists = artists.takeIf { it.isNotEmpty() } ?: card.artists,
        thumbnail = cover ?: card.thumbnail,
    )
}

private data class TrackShelf(val rows: List<JsonElement>, val next: String?)

private fun JsonObject.tracks(): TrackShelf {
    val more = child("continuationContents")
    val sections = sections() + more.child("sectionListContinuation").items("contents")
    val shelf = more.child("musicPlaylistShelfContinuation") ?: more.child("musicShelfContinuation")
        ?: sections.firstNotNullOfOrNull { it.child("musicPlaylistShelfRenderer") ?: it.child("musicShelfRenderer") }
    val rows = shelf.items("contents").ifEmpty {
        items("onResponseReceivedActions").flatMap { it.child("appendContinuationItemsAction").items("continuationItems") }
    }
    val marker = rows.firstNotNullOfOrNull { it.child("continuationItemRenderer") }
    val next = marker.child("continuationEndpoint").child("continuationCommand").text("token")
        ?: (shelf.items("continuations") + more.child("sectionListContinuation").items("continuations"))
            .firstOrNull()?.child("nextContinuationData")?.text("continuation")
    check(marker == null || !next.isNullOrBlank())
    return TrackShelf(rows.mapNotNull { it.child("musicResponsiveListItemRenderer") }, next)
}

private fun JsonElement.track(album: AlbumItem): SongItem? {
    val row = albumJson.decodeFromJsonElement<MusicResponsiveListItemRenderer>(this)
    val id = PageHelper.videoId(row)?.takeIf { it.isNotBlank() } ?: return null
    val linked = PageHelper.extractRuns(row.flexColumns, "MUSIC_PAGE_TYPE_ALBUM")
    check(linked.none { it.navigationEndpoint?.browseEndpoint?.browseId?.let { key -> key != album.browseId } == true })
    AlbumPage.getSong(row, album)?.let { return it }
    // Some album rows have a plain title and no duration. An exact video id is still mandatory.
    val title = row.flexColumns.firstOrNull()?.musicResponsiveListItemFlexColumnRenderer
        ?.text?.runs?.firstOrNull()?.text?.takeIf { it.isNotBlank() } ?: return null
    return SongItem(
        id = id, title = title, artists = album.artists.orEmpty(), album = Album(album.title, album.browseId),
        thumbnail = album.thumbnail, endpoint = PageHelper.watchEndpoint(row), musicVideoType = row.musicVideoType,
        explicit = row.badges?.any { it.musicInlineBadgeRenderer?.icon?.iconType == "MUSIC_EXPLICIT_BADGE" } == true,
    )
}

internal fun needsTvAlbum(local: Boolean, expected: Int, rows: Int, onlineCard: Boolean) =
    !local && (onlineCard || expected <= 0 || rows < expected)

internal suspend fun loadTvAlbum(
    card: AlbumItem,
    browse: suspend (String, String?) -> JsonObject,
): AlbumPage {
    val detail = try {
        browse(card.browseId, null)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (changed: TvAlbumIdentityChangedException) {
        throw changed
    } catch (error: Exception) {
        if (card.playlistId.releaseList() == null) throw error
        JsonObject(emptyMap())
    }
    val album = detail.release(card)
    var source = card.browseId
    var page = detail.tracks()
    if (page.rows.isEmpty() && page.next == null) {
        check(album.playlistId.isNotEmpty())
        source = "VL" + album.playlistId
        val playlist = browse(source, null)
        playlist.release(album) // Reject a redirect to a different release.
        page = playlist.tracks()
    }
    val songs = mutableListOf<SongItem>()
    val seen = mutableSetOf<String>()
    while (true) {
        check(page.rows.isNotEmpty() || page.next != null)
        songs += page.rows.mapNotNull { it.track(album) }
        val next = page.next ?: break
        check(next.isNotBlank() && seen.add(next) && seen.size <= 50)
        page = browse(source, next).tracks()
    }
    check(songs.isNotEmpty())
    return AlbumPage(album, songs, emptyList())
}

internal suspend fun requestTvAlbum(
    card: AlbumItem,
    signed: Boolean,
    ready: () -> Boolean,
    browse: suspend (String, String?, Boolean) -> JsonObject,
): AlbumPage? = withTimeoutOrNull(25_000L) {
    if (signed) while (!ready()) delay(50)
    withContext(Dispatchers.IO) {
        loadTvAlbum(card) { id, token ->
            if (signed && !ready()) throw TvAlbumIdentityChangedException()
            browse(id, token, signed).also {
                if (signed && !ready()) throw TvAlbumIdentityChangedException()
            }
        }
    }
}
