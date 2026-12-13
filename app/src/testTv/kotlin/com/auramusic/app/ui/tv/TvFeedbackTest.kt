package com.auramusic.app.ui.tv

import androidx.datastore.preferences.core.preferencesOf
import com.auramusic.app.constants.*
import com.auramusic.innertube.models.AlbumItem
import com.auramusic.innertube.models.SongItem
import com.auramusic.innertube.models.response.BrowseResponse
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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

    @Test fun partialLikesAreKnownButNeverOfferedAsCompleteQueues() {
        val a = SongItem("a", "A", emptyList(), thumbnail = "fixture")
        val partial = TvFeedState().append(TvPage(listOf(TvShelfData("LM", listOf(a))), "more"))
            .copy(failed = true)
        assertTrue(partial.containsSaved("a"))
        assertFalse(partial.containsSaved("b"))
        assertTrue(partial.completeItems().isEmpty())
        assertTrue(partial.refreshing().copy(failed = true).containsSaved("a"))
        assertFalse(partial.refreshing().append(TvPage(emptyList(), null)).containsSaved("a"))
        assertFalse(TvFeedState().containsSaved("a"))
    }

    @Test fun homeAndSyncSwitchesInvalidateOnlyTheirOwnFeed() = kotlinx.coroutines.runBlocking {
        val account = preferencesOf(InnerTubeCookieKey to "SAPISID=fixture")
        val homeOff = preferencesOf(InnerTubeCookieKey to "SAPISID=fixture", UseLoginForBrowse to false)
        val syncOff = preferencesOf(InnerTubeCookieKey to "SAPISID=fixture", YtmSyncKey to false)
        val signedOut = preferencesOf()
        val homeChange = flowOf(account, homeOff, signedOut)
        val libraryChange = flowOf(account, syncOff, signedOut)
        assertEquals(listOf(account, signedOut), homeChange.distinctUntilChangedBySession(home = false).toList())
        assertEquals(listOf(account, homeOff, signedOut), homeChange.distinctUntilChangedBySession(home = true).toList())
        assertEquals(listOf(account, signedOut), libraryChange.distinctUntilChangedBySession(home = true).toList())
        assertEquals(listOf(account, syncOff, signedOut), libraryChange.distinctUntilChangedBySession(home = false).toList())
    }

    @Test fun selectedEpisodeIsRetainedBeforeGuestTakeoverAndClearedOnBack() {
        val navigator = TvNavigator(androidx.compose.runtime.mutableStateOf(listOf(TvDestination.Search)))
        val episode = com.auramusic.innertube.models.EpisodeItem("B", "B", null, thumbnail = "fixture")
        navigator.navigate(TvDestination.Player, episode)
        assertEquals(episode, navigator.pendingEpisode)
        assertFalse(TvPlayback.matchesGuest(episode.id, "A"))
        var retries = 0
        assertTrue(navigator.handleEpisodeKey(play = true))
        navigator.retryPendingEpisode = { retries++ }
        assertTrue(navigator.handleEpisodeKey(play = false))
        assertEquals(0, retries)
        assertTrue(navigator.handleEpisodeKey(play = true))
        assertEquals(1, retries)
        assertTrue(navigator.popBack())
        assertFalse(navigator.handleEpisodeKey(play = true))
        assertNull(navigator.retryPendingEpisode)
        assertNull(navigator.pendingEpisode)
        assertEquals(TvDestination.Search, navigator.current)
        navigator.navigate(TvDestination.Player, episode)
        navigator.navigate(TvDestination.Player)
        assertNull(navigator.pendingEpisode)
    }

    @Test fun launcherSelectionReplacesFailedEpisodeWithoutKeepingItsTransportKeys() {
        val navigator = TvNavigator(androidx.compose.runtime.mutableStateOf(listOf(TvDestination.Home)))
        val episode = com.auramusic.innertube.models.EpisodeItem("B", "B", null, thumbnail = "fixture")
        navigator.navigate(TvDestination.Player, episode)
        navigator.retryPendingEpisode = { fail("stale episode retry") }
        val version = navigator.selectionVersion
        assertTrue(navigator.openRecommendation(version))
        assertNull(navigator.pendingEpisode)
        assertNull(navigator.retryPendingEpisode)
        assertFalse(navigator.handleEpisodeKey(play = false))
        assertFalse(navigator.handleEpisodeKey(play = true))
        assertTrue(navigator.popBack())
        assertEquals(TvDestination.Home, navigator.current)
        assertFalse(navigator.openRecommendation(version))
        assertEquals(TvDestination.Home, navigator.current)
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

    @Test fun bothAlbumCardsRetainExactPlaybackList() {
        val overlay = """{"musicItemThumbnailOverlayRenderer":{"content":{"musicPlayButtonRenderer":{
            "playNavigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"OLAK5uy_test"}}}}}}"""
        val card = response(""""contents":{"sectionListRenderer":{"contents":[{"gridRenderer":{"items":[
            {"musicTwoRowItemRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_test"}},
            "thumbnailOverlay":$overlay,"title":{"runs":[{"text":"Record"}]},"thumbnailRenderer":{}}}
        ]}}]}}""").libraryRows(TvFeed.Albums)
        val row = response(""""continuationContents":{"musicShelfContinuation":{"contents":[
            {"musicResponsiveListItemRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_test"}},
            "overlay":$overlay,"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{
            "text":{"runs":[{"text":"Record"}]}}}]}}
        ]}}""").libraryRows(TvFeed.Albums)
        for (page in listOf(row, card)) {
            val album = page.rows.single().items.single() as AlbumItem
            assertEquals("MPREb_test", album.browseId)
            assertEquals("OLAK5uy_test", album.playlistId)
        }
    }

    @Test fun albumInResponsiveLibraryShelf() {
        val result = response(""""continuationContents":{"musicShelfContinuation":{"contents":[
          {"musicResponsiveListItemRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_row"}},
            "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Album"}]}}}]}}
        ]}}""").libraryRows(TvFeed.Albums)
        assertEquals("MPREb_row", result.rows.single().items.single().id)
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

    @Test fun failedAlternateLikesRequestIsNotAnEmptyLibrary() = kotlinx.coroutines.runBlocking {
        val requested = mutableListOf<String>()
        val result = runCatching {
            tvLikedPage {
                requested += it
                if (it == "LM") error("INVALID_ARGUMENT")
                TvPage(emptyList(), null)
            }
        }
        assertTrue(result.isFailure)
        assertEquals(listOf("VLLM", "LM"), requested)
        assertTrue(tvLikedPage { TvPage(emptyList(), null) }.rows.isEmpty())
    }

    @Test fun partialOrFailedPageCannotBePlayedAsComplete() {
        val song = SongItem("a", "A", emptyList(), thumbnail = "fixture")
        val page = TvPage(listOf(TvShelfData("Liked", listOf(song))), "next")
        val partial = TvFeedState().append(page)
        assertTrue(partial.completeItems().isEmpty())
        assertTrue(partial.copy(failed = true).completeItems().isEmpty())
        val complete = partial.append(page.copy(next = null))
        assertEquals(listOf(song), complete.completeItems())
        assertTrue(complete.copy(loading = true).completeItems().isEmpty())
    }

    @Test fun rejectsUnrecognizedHomeContinuation() {
        val unknown = response(""""continuationContents":{"sectionListContinuation":{"contents":[{}]}}""")
        assertTrue(runCatching { unknown.homeRows() }.isFailure)
        val empty = response(""""continuationContents":{"sectionListContinuation":{"contents":[]}}""")
        assertTrue(empty.homeRows().rows.isEmpty())
    }

    @Test fun mixesPlaylistShelvesAndAppendedRows() {
        fun song(id: String) = """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"$id","playlistSetVideoId":"set"},
          "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Song"}]}}}],
          "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"fixture","width":16,"height":16}]}}}}}"""
        val page = response(""""continuationContents":{"sectionListContinuation":{"contents":[
            {"musicPlaylistShelfRenderer":{"contents":[${song("a")}]}},
            {"musicPlaylistShelfRenderer":{"contents":[${song("b")}]}}]}},
            "onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${song("c")},
            {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}]}}]""")
            .libraryRows(TvFeed.Likes)
        assertEquals(listOf("a","b","c"), page.rows.single().items.map { it.id })
        assertEquals("next", page.next)
    }

    @Test fun splitContextIsReadableAndSymmetric() {
        assertEquals(listOf(.68f, .78f, .88f, 1f, .88f, .78f, .68f),
            (0..6).map { tvSplitLineAlpha(it, 3) })
        assertEquals(.88f, tvSplitLineAlpha(0, -1))
    }

    @Test fun missingContinuationArraysAreNotEmptyLists() {
        for (name in listOf("sectionListContinuation", "gridContinuation", "musicPlaylistShelfContinuation", "musicShelfContinuation")) {
            val unexpected = json.parseToJsonElement(
                """{"responseContext":{},"continuationContents":{"$name":{"unknown":[]}}}""",
            ).jsonObject
            assertTrue(runCatching { unexpected.tvResponse(TvFeed.Albums) }.isFailure)
        }
        val empty = json.parseToJsonElement(
            """{"responseContext":{},"continuationContents":{"gridContinuation":{"items":[]}}}""",
        ).jsonObject
        assertTrue(empty.tvResponse(TvFeed.Albums).rows.single().items.isEmpty())
    }

    @Test fun likedPlaylistDoesNotFollowAdjacentRecommendations() {
        val next = """[{"nextContinuationData":{"continuation":"recommendations"}}]"""
        val page = response(""""contents":{"sectionListRenderer":{"contents":[
            {"musicPlaylistShelfRenderer":{"contents":[]}},
            {"musicShelfRenderer":{"contents":[],"continuations":$next}}
        ],"continuations":$next}}""").libraryRows(TvFeed.Likes)
        assertNull(page.next)
        assertTrue(page.rows.single().items.isEmpty())
    }

    @Test fun detailIndexUsesVisibleSongs() {
        val session = TvSession(preferencesOf(HideExplicitKey to true, HideVideoSongsKey to true))
        val song = SongItem("a", "A", emptyList(), thumbnail = "fixture")
        val tracks = listOf(song.copy(id = "x", explicit = true),
            song.copy(id = "video", musicVideoType = "MUSIC_VIDEO_TYPE_OMV"), song, song.copy(id = "b"))
        assertEquals(listOf("a","b"), tracks.map { DisplaySong.YouTubeSong(it) }.filter(session::visible).map { it.id })
    }

    @Test fun onlyStandalonePlaylistContinuationUsesOuterToken() {
        val page = response(""""continuationContents":{"sectionListContinuation":{"contents":[
            {"musicPlaylistShelfRenderer":{"contents":[]}}
        ],"continuations":[{"nextContinuationData":{"continuation":"more-likes"}}]}}""")
        assertEquals("more-likes", page.libraryRows(TvFeed.Likes).next)
    }

    @Test fun invalidTokenDoesNotFinalizeAnIncompletePage() {
        val page = response(""""continuationContents":{"musicPlaylistShelfContinuation":{"contents":[
            {"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"test","playlistSetVideoId":"set"},
            "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Track"}]}}}],
            "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"fixture","width":16,"height":16}]}}}}},
            {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{}}}}
        ]}}""")
        assertTrue(runCatching { page.libraryRows(TvFeed.Likes) }.isFailure)
        val home = response(""""continuationContents":{"sectionListContinuation":{"contents":[],"continuations":[{}]}}""")
        assertTrue(runCatching { home.homeRows() }.isFailure)
    }

    @Test fun standaloneFirstAndAppendedContinuationUseOuterCursor() {
        val next = """[{"nextContinuationData":{"continuation":"next"}}]"""
        val first = response(""""contents":{"sectionListRenderer":{"contents":[
            {"musicPlaylistShelfRenderer":{"contents":[]}}
        ],"continuations":$next}}""")
        assertEquals("next", first.libraryRows(TvFeed.Likes).next)
        val append = response(""""continuationContents":{"sectionListContinuation":{"contents":[],"continuations":$next}},
            "onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[]}}]""")
        assertEquals("next", append.libraryRows(TvFeed.Likes).next)
        val broken = response(""""continuationContents":{"musicPlaylistShelfContinuation":{"contents":[]}},
            "onResponseReceivedActions":[{"appendContinuationItemsAction":{}}]""")
        assertTrue(runCatching { broken.libraryRows(TvFeed.Likes) }.isFailure)
    }

    @Test fun embeddedAlbumGridCursorIsValidatedBeforeDecoding() {
        fun grid(command: String) = json.parseToJsonElement(
            """{"responseContext":{},"continuationContents":{"gridContinuation":{"items":[
              {"musicTwoRowItemRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_a"}},
               "title":{"runs":[{"text":"Album"}]},"thumbnailRenderer":{}}},
              {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":$command}}}
            ]}}}""",
        ).jsonObject.tvResponse(TvFeed.Albums)
        assertEquals("next", grid("""{"token":"next"}""").next)
        assertTrue(runCatching { grid("{}") }.isFailure)
    }

    @Test fun guestResumeRequiresInstalledTarget() {
        assertTrue(TvPlayback.matchesGuest("abcdefghijk", "abcdefghijk"))
        assertTrue(TvPlayback.matchesGuest("abcdefghijk", "abcdefghijk_v"))
        assertTrue(TvPlayback.matchesGuest("abcdefghijk", "abcdefghijk_a"))
        assertFalse(TvPlayback.matchesGuest("abcdefghijk", null))
        assertFalse(TvPlayback.matchesGuest("abcdefghijk", "previous_id"))
    }

    @Test fun albumGridDoesNotMaskShelfContinuation() {
        val page = response(""""contents":{"sectionListRenderer":{"contents":[
            {"gridRenderer":{"items":[]}},
            {"musicShelfRenderer":{"contents":[],"continuations":[{"nextContinuationData":{"continuation":"more"}}]}}
        ]}}""").libraryRows(TvFeed.Albums)
        assertEquals("more", page.next)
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
