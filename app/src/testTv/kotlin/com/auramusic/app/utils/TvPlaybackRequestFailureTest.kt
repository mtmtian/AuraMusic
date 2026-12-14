package com.auramusic.app.utils

import com.auramusic.innertube.YouTubePlayerHttpStatusException
import com.auramusic.innertube.YouTubePlayerRejection
import com.auramusic.innertube.models.ResponseContext
import com.auramusic.innertube.models.Thumbnails
import com.auramusic.innertube.models.YouTubeClient
import com.auramusic.innertube.models.YouTubeClient.Companion.VISIONOS
import com.auramusic.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.auramusic.innertube.models.response.PlayerResponse
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * How the TV resolver treats a player request that fails before any playability status exists.
 * Synthetic responses only; no network and no real identifiers.
 */
class TvPlaybackRequestFailureTest {
    private val requests = mutableListOf<YouTubeClient>()

    @Test
    fun httpRefusalOfTheMainRequestStopsWithoutAskingOtherSources() {
        val expected = mapOf(
            YouTubePlayerRejection.UNAUTHORIZED to TvPlaybackFailureReason.HTTP_UNAUTHORIZED,
            YouTubePlayerRejection.REJECTED to TvPlaybackFailureReason.HTTP_REJECTED,
            YouTubePlayerRejection.RATE_LIMITED to TvPlaybackFailureReason.RATE_LIMITED,
        )
        for ((rejection, reason) in expected) {
            val failure = resolve { client ->
                if (client == WEB_REMIX) Result.failure(YouTubePlayerHttpStatusException(rejection))
                else Result.success(response("OK"))
            }

            assertEquals(listOf(WEB_REMIX), requests)
            assertStopsCurrent(reason, failure)
        }
    }

    @Test
    fun httpRefusalOfABackupRequestStopsWithoutAskingFurtherSources() {
        val failure = resolve { client ->
            when (client) {
                WEB_REMIX -> Result.success(response("ERROR"))
                VISIONOS -> Result.failure(YouTubePlayerHttpStatusException(YouTubePlayerRejection.RATE_LIMITED))
                else -> Result.success(response("OK"))
            }
        }

        assertEquals(listOf(WEB_REMIX, VISIONOS), requests)
        assertStopsCurrent(TvPlaybackFailureReason.RATE_LIMITED, failure)
    }

    @Test
    fun cancellationEndsResolutionWithoutTryingOtherSources() {
        try {
            resolve { throw CancellationException("synthetic cancellation") }
            fail("cancellation became a playback result")
        } catch (e: CancellationException) {
            assertEquals(listOf(WEB_REMIX), requests)
        }
    }

    @Test
    fun cancellationReturnedAsAFailedRequestAlsoEndsResolution() {
        try {
            resolve { Result.failure(CancellationException("synthetic cancellation")) }
            fail("cancellation became a playback result")
        } catch (e: CancellationException) {
            assertEquals(listOf(WEB_REMIX), requests)
        }
    }

    @Test
    fun errorFromTheRetriedMainRequestStopsLikeAFirstMainError() {
        var mainRequests = 0
        val failure = resolve { client ->
            if (client == WEB_REMIX && ++mainRequests == 1) Result.failure(IOException("synthetic transport failure"))
            else Result.success(response("ERROR"))
        }

        assertEquals(2, mainRequests)
        assertStopsCurrent(TvPlaybackFailureReason.GENERAL_ERROR, failure)
    }

    @Test
    fun mainTransportFailuresWithoutAMainErrorKeepTheOrdinaryRecovery() {
        val failure = resolve { client ->
            if (client == WEB_REMIX) Result.failure(IOException("synthetic transport failure"))
            else Result.success(response("ERROR"))
        }

        assertEquals(2, requests.count { it == WEB_REMIX })
        assertEquals(TvPlaybackErrorRoute.NORMAL, tvPlaybackErrorRoute(IOException(failure), TRACK, isTv = true))
    }

    @Test
    fun blankVideoIdIsRejectedBeforeAnyRequest() {
        for (id in listOf("", " ")) {
            val failure = resolve(id) { Result.success(response("OK")) }

            assertTrue("requests were sent for a blank id: $requests", requests.isEmpty())
            assertEquals(TvPlaybackFailureReason.INVALID_RESPONSE, (failure as? TvPlaybackFailureException)?.reason)
        }
    }

    private fun assertStopsCurrent(reason: TvPlaybackFailureReason, failure: Throwable) {
        assertEquals(reason, (failure as? TvPlaybackFailureException)?.reason)
        assertEquals(TvPlaybackErrorRoute.STOP_CURRENT, tvPlaybackErrorRoute(IOException(failure), TRACK, isTv = true))
    }

    private fun resolve(id: String = TRACK, player: (YouTubeClient) -> Result<PlayerResponse>): Throwable {
        requests.clear()
        val result = runBlocking {
            YTPlayerUtils.resolvePlaybackData(id, null, null, { client, _, _ ->
                requests += client
                player(client)
            }) { _, _, _ -> null }
        }
        return requireNotNull(result.exceptionOrNull()) { "expected a playback failure" }
    }

    private fun response(status: String) = PlayerResponse(
        responseContext = ResponseContext(null, null),
        playabilityStatus = PlayerResponse.PlayabilityStatus(status, null),
        playerConfig = null,
        streamingData = null,
        captions = null,
        videoDetails = PlayerResponse.VideoDetails(
            TRACK, "synthetic", null, "synthetic-channel", "60", null, null, Thumbnails(emptyList()),
        ),
        playbackTracking = null,
    )

    private companion object {
        const val TRACK = "synthetic-track"
    }
}
