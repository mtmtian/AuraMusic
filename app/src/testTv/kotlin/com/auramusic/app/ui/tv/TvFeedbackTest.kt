package com.auramusic.app.ui.tv

import androidx.datastore.preferences.core.preferencesOf
import com.auramusic.app.constants.*
import com.auramusic.innertube.models.AlbumItem
import com.auramusic.innertube.models.SongItem
import com.auramusic.innertube.models.response.BrowseResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class TvFeedbackTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private fun response(body: String) = json.decodeFromString<BrowseResponse>(
        """{"responseContext":{},$body}""",
    )

    @Test fun browseAndLibraryRespectIndependentSwitches() {
        val guest = TvSession(preferencesOf())
        val web = TvSession(preferencesOf(InnerTubeCookieKey to "SAPISID=fixture"))
        val system = TvSession(preferencesOf(InnerTubeOAuthTokenKey to "fixture", UseLoginForBrowse to false))
        val noSync = TvSession(preferencesOf(InnerTubeOAuthTokenKey to "fixture", YtmSyncKey to false))
        for (feed in TvFeed.entries) {
            assertFalse(guest.authenticated(feed))
            assertTrue(web.authenticated(feed))
            assertEquals(feed != TvFeed.Home, system.authenticated(feed))
            assertEquals(feed == TvFeed.Home, noSync.authenticated(feed))
        }
        assertFalse(TvSession(preferencesOf(InnerTubeCookieKey to "SAPISID=")).signedIn)
    }

    @Test fun filtersPreserveTheOrderOfAllowedItems() {
        val song = SongItem("song", "Song", emptyList(), thumbnail = "fixture")
        val video = song.copy(id = "mv", musicVideoType = "MUSIC_VIDEO_TYPE_OMV")
        val explicit = song.copy(id = "explicit", explicit = true)
        val items = listOf(video, explicit, song)
        assertEquals(items, TvSession(preferencesOf()).filter(items))
        assertEquals(listOf(song), TvSession(preferencesOf(
            HideExplicitKey to true, HideVideoSongsKey to true,
        )).filter(items))
        assertEquals(3, items.size)
    }

    @Test fun duplicateTitlesAndCycles() {
        val first = TvShelfData("Live", emptyList(), "concerts")
        val second = first.copy(source = "sessions")
        val state = TvFeedState().append(TvPage(listOf(first), "a"))
            .append(TvPage(listOf(second), "b"))
        assertEquals(listOf(first, second), state.rows)
        assertTrue(runCatching { state.append(TvPage(emptyList(), "a")) }.isFailure)
        assertTrue(runCatching { state.append(TvPage(emptyList(), "b")) }.isFailure)
        assertEquals("b", state.next)
    }

    @Test fun unknownLibraryCannotMasqueradeAsEmpty() {
        val missing = response(""""contents":{}""")
        assertTrue(runCatching { missing.libraryRows(TvFeed.Albums) }.isFailure)
        val malformed = response(""""continuationContents":{"gridContinuation":{"items":[{}]}}""")
        assertTrue(runCatching { malformed.libraryRows(TvFeed.Albums) }.isFailure)
        val empty = response(""""continuationContents":{"gridContinuation":{"items":[]}}""")
        assertTrue(empty.libraryRows(TvFeed.Albums).rows.single().items.isEmpty())
    }

    @Test fun albumWithoutOverlayOnSecondShelf() {
        val result = response(""""contents":{"sectionListRenderer":{"contents":[{},{"gridRenderer":{"items":[
            {"musicTwoRowItemRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_fixture"}},
              "title":{"runs":[{"text":"Album"}]},"thumbnailRenderer":{}}}
        ]}}]}}""").libraryRows(TvFeed.Albums)
        assertEquals("MPREb_fixture", (result.rows.single().items.single() as AlbumItem).browseId)
    }

    @Test fun playlistContinuationIsNotASecondFirstPage() {
        val result = response(""""continuationContents":{"musicPlaylistShelfContinuation":{"contents":[
          {"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"test","playlistSetVideoId":"set"},
            "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Track"}]}}}],
            "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"fixture","width":16,"height":16}]}}}}},
          {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}
        ]}}""").libraryRows(TvFeed.Likes)
        assertEquals("test", result.rows.single().items.single().id)
        assertEquals("next", result.next)
    }

    @Test fun measuredLineCenteredWithEdgePaddingAndVariableHeights() {
        for (height in listOf(48, 96, 144)) {
            for (viewport in listOf(360, 720)) {
                val half = viewport / 2
                for (offset in listOf(-half, 0, half)) {
                    val delta = tvLyricOffset(offset, height, -half, half)
                    assertEquals(0, offset - delta + height / 2)
                }
            }
        }
        assertEquals(20, tvLyricOffset(20, 650, 0, 600))
    }
}
