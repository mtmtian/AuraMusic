package com.auramusic.app.ui.tv

import com.auramusic.app.tv.loadTvAlbum
import com.auramusic.app.tv.needsTvAlbum
import com.auramusic.app.tv.requestTvAlbum
import com.auramusic.app.tv.TvAlbumIdentityChangedException

import com.auramusic.innertube.models.AlbumItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class TvAlbumTest {
    private val card = AlbumItem("MPREb_test", "OLAK5uy_test", title = "Release", artists = null, thumbnail = "")
    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject
    private fun row(id: String) = """{"musicResponsiveListItemRenderer":{
        "playlistItemData":{"videoId":"$id"},
        "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Track $id"}]}}}]
    }}"""
    private fun page(rows: String, single: Boolean = false): JsonObject {
        val body = """{"sectionListRenderer":{"contents":[{},{"musicShelfRenderer":{"contents":[$rows]}}]}}"""
        return json(if (single)
            """{"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":$body}}]}}}"""
        else """{"contents":{"twoColumnBrowseResultsRenderer":{"secondaryContents":$body}}}""")
    }
    private val marker = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}"""

    @Test fun bothLayoutsKeepAlbumIdAndOrderWithoutVlOrDuration() = runBlocking {
        for (single in listOf(true, false)) {
            val album = loadTvAlbum(card.copy(playlistId = "")) { id, cursor ->
                assertEquals(card.browseId, id)
                assertNull(cursor)
                page(row("one") + "," + row("two"), single)
            }
            assertEquals(listOf("one", "two"), album.songs.map { it.id })
            assertTrue(album.songs.all { it.album?.id == card.browseId })
        }
    }

    @Test fun exactOverlayFallbackPaginatesAndDoesNotMixVersions() = runBlocking {
        val calls = mutableListOf<Pair<String, String?>>()
        val album = loadTvAlbum(card) { id, token ->
            calls += id to token
            when {
                id == card.browseId -> json("{}")
                token == null -> page(row("one") + "," + marker)
                else -> json("""{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${row("two")}]}}]}""")
            }
        }
        assertEquals(listOf(card.browseId to null, "VL" + card.playlistId to null, "VL" + card.playlistId to "next"), calls)
        assertEquals(listOf("one", "two"), album.songs.map { it.id })
    }

    @Test fun canonicalUsesOnlyListParameterAndLegacyContinuation() = runBlocking {
        val album = loadTvAlbum(card.copy(playlistId = "")) { id, token ->
            when {
                id == card.browseId -> json("""{"microformat":{"microformatDataRenderer":{
                    "urlCanonical":"https://music.youtube.com/playlist?list=OLAK5uy_test&lang=en"}}}""")
                token == null -> {
                    assertEquals("VLOLAK5uy_test", id)
                    json("""{"contents":{"sectionListRenderer":{"contents":[{"musicPlaylistShelfRenderer":{
                        "contents":[${row("one")}],"continuations":[{"nextContinuationData":{"continuation":"p"}}]}}]}}}""")
                }
                else -> json("""{"continuationContents":{"musicPlaylistShelfContinuation":{"contents":[${row("two")}]}}}""")
            }
        }
        assertEquals(2, album.songs.size)
    }

    @Test fun mismatchMalformedEmptyAndLoopRemainRetryable() = runBlocking {
        for (reply in listOf(json("{}"), page(row("one") + "," + marker),
            json("""{"microformat":{"microformatDataRenderer":{"urlCanonical":"?list=OLAK5uy_different"}}}"""))) {
            var calls = 0
            assertTrue(runCatching { loadTvAlbum(card) { _, _ -> calls++; reply } }.isFailure)
            assertTrue(calls in 1..2)
        }
        assertTrue(runCatching { loadTvAlbum(card.copy(playlistId = "RDmix")) { _, _ -> json("{}") } }.isFailure)
        assertEquals("one", loadTvAlbum(card) { _, _ -> page(row("one")) }.songs.single().id)
    }

    @Test fun cancellationNeverStartsSecondRequest() = runBlocking {
        var calls = 0
        val ex = runCatching { loadTvAlbum(card) { _, _ -> calls++; throw CancellationException() } }.exceptionOrNull()
        assertTrue(ex is CancellationException)
        assertEquals(1, calls)
    }

    @Test fun publicAlbumRequestsIgnoreSessionReadinessAcrossDetailFallbackAndContinuation() = runBlocking {
        val calls = mutableListOf<Triple<String, String?, Boolean>>()
        var readyCalls = 0
        val album = requestTvAlbum(card, signed = false, ready = {
            readyCalls++
            error("public album requests must not wait for account readiness")
        }) { id, token, signed ->
            calls += Triple(id, token, signed)
            when {
                id == card.browseId -> json("{}")
                token == null -> page(row("one") + "," + marker)
                else -> json("""{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${row("two")}]}}]}""")
            }
        }

        assertEquals(0, readyCalls)
        assertEquals(
            listOf(
                Triple(card.browseId, null, false),
                Triple("VL" + card.playlistId, null, false),
                Triple("VL" + card.playlistId, "next", false),
            ),
            calls,
        )
        assertEquals(listOf("one", "two"), album?.songs?.map { it.id })
    }

    @Test fun signedLibraryAlbumRequestsCheckReadinessAroundEveryPage() = runBlocking {
        val calls = mutableListOf<Triple<String, String?, Boolean>>()
        var readyCalls = 0
        val album = requestTvAlbum(card, signed = true, ready = {
            readyCalls++
            true
        }) { id, token, signed ->
            calls += Triple(id, token, signed)
            when {
                id == card.browseId -> json("{}")
                token == null -> page(row("one") + "," + marker)
                else -> json("""{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${row("two")}]}}]}""")
            }
        }

        assertTrue(readyCalls >= 7)
        assertEquals(
            listOf(
                Triple(card.browseId, null, true),
                Triple("VL" + card.playlistId, null, true),
                Triple("VL" + card.playlistId, "next", true),
            ),
            calls,
        )
        assertEquals(listOf("one", "two"), album?.songs?.map { it.id })
    }

    @Test fun signedLibraryWaitsForInitialSessionReadinessThenRequests() = runBlocking {
        val events = mutableListOf<String>()
        var readyCalls = 0
        val album = requestTvAlbum(card, signed = true, ready = {
            readyCalls++
            events += if (readyCalls == 1) "not-ready" else "ready"
            readyCalls > 1
        }) { id, token, signed ->
            events += "request:$id"
            assertTrue(signed)
            when {
                id == card.browseId -> json("{}")
                token == null -> page(row("one"))
                else -> error("unexpected continuation")
            }
        }

        assertEquals("not-ready", events.first())
        assertTrue(events.indexOfFirst { it.startsWith("request:") } > events.indexOf("ready"))
        assertEquals(listOf("one"), album?.songs?.map { it.id })
    }

    @Test fun accountSwitchRejectsDetailAndDoesNotStartVlFallback() = runBlocking {
        val calls = mutableListOf<Triple<String, String?, Boolean>>()
        var sessionReady = true
        val error = runCatching {
            requestTvAlbum(card, signed = true, ready = {
                sessionReady
            }) { id, token, signed ->
                calls += Triple(id, token, signed)
                sessionReady = false
                json("{}")
            }
        }.exceptionOrNull()

        assertTrue(error is TvAlbumIdentityChangedException)
        assertEquals(listOf(Triple(card.browseId, null, true)), calls)
    }

    @Test fun requestCancellationPropagatesWithoutStartingAnotherPage() = runBlocking {
        val calls = mutableListOf<Triple<String, String?, Boolean>>()
        val error = runCatching {
            requestTvAlbum(card, signed = true, ready = { true }) { id, token, signed ->
                calls += Triple(id, token, signed)
                throw CancellationException()
            }
        }.exceptionOrNull()

        assertTrue(error is CancellationException)
        assertEquals(listOf(Triple(card.browseId, null, true)), calls)
    }

    @Test fun localOnlyNeverFetchesAndPartialCacheDoesNotHideRelease() {
        assertFalse(needsTvAlbum(true, 12, 1, true))
        assertFalse(needsTvAlbum(false, 12, 12, false))
        assertTrue(needsTvAlbum(false, 12, 1, false))
        assertTrue(needsTvAlbum(false, 0, 1, false))
        assertTrue(needsTvAlbum(false, 1, 1, true))
    }
}
