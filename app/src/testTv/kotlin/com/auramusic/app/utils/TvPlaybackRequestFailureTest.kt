package com.auramusic.app.utils

import com.auramusic.innertube.YouTubePlayerRejection
import com.auramusic.innertube.YouTubePlayerHttpStatusException
import com.auramusic.innertube.models.YouTubeClient.Companion.VISIONOS
import com.auramusic.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.auramusic.app.playback.TvAudioAction
import com.auramusic.app.playback.tvAudioAction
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
    @Test
    fun httpRefusalOfTheMainRequestStopsWithoutAskingOtherSources() {
        val expected = mapOf(
            YouTubePlayerRejection.UNAUTHORIZED to TvAudioDenied.Reason.MAIN_HTTP,
            YouTubePlayerRejection.REJECTED to TvAudioDenied.Reason.MAIN_HTTP,
            YouTubePlayerRejection.RATE_LIMITED to TvAudioDenied.Reason.LIMIT,
        )
        for ((rejection, reason) in expected) {
            val transport = TvPlaybackGuardTransport().apply {
                playerResponse = { client, _ ->
                    if (client == WEB_REMIX) throw YouTubePlayerHttpStatusException(rejection)
                    tvPlaybackGuardResponse(TRACK, "OK")
                }
            }
            val failure = runBlocking { transport.resolve(TRACK).exceptionOrNull()!! }

            assertEquals(listOf(WEB_REMIX), transport.calls.map { it.client })
            assertStopsCurrent(reason, failure)
        }
    }

    @Test
    fun httpRefusalOfABackupRequestStopsWithoutAskingFurtherSources() {
        val transport = TvPlaybackGuardTransport().apply {
            playerResponse = { client, _ ->
                when (client) {
                    WEB_REMIX -> tvPlaybackGuardResponse(TRACK, "ERROR")
                    VISIONOS -> throw YouTubePlayerHttpStatusException(YouTubePlayerRejection.RATE_LIMITED)
                    else -> tvPlaybackGuardResponse(TRACK, "OK")
                }
            }
        }
        val failure = runBlocking { transport.resolve(TRACK).exceptionOrNull()!! }

        assertEquals(listOf(WEB_REMIX, VISIONOS), transport.calls.map { it.client })
        assertStopsCurrent(TvAudioDenied.Reason.LIMIT, failure)
    }

    @Test
    fun cancellationEndsResolutionWithoutTryingOtherSources() {
        val transport = TvPlaybackGuardTransport().apply {
            playerResponse = { _, _ -> throw CancellationException("synthetic cancellation") }
        }
        try {
            runBlocking { transport.resolve(TRACK) }
            fail("cancellation became a playback result")
        } catch (e: CancellationException) {
            assertEquals(listOf(WEB_REMIX), transport.calls.map { it.client })
        }
    }

    @Test
    fun cancellationOnBackupRequestEndsResolutionWithoutTryingFurtherSources() {
        val transport = TvPlaybackGuardTransport().apply {
            playerResponse = { client, _ ->
                if (client == WEB_REMIX) tvPlaybackGuardResponse(TRACK, "ERROR")
                else throw CancellationException("synthetic backup cancellation")
            }
        }
        try {
            runBlocking { transport.resolve(TRACK) }
            fail("cancellation became a playback result")
        } catch (e: CancellationException) {
            assertEquals(listOf(WEB_REMIX, VISIONOS), transport.calls.map { it.client })
        }
    }

    @Test
    fun errorFromTheRetriedMainRequestStopsLikeAFirstMainError() {
        val transport = TvPlaybackGuardTransport().apply {
            playerResponse = { client, count ->
                if (client == WEB_REMIX && count == 1) null
                else tvPlaybackGuardResponse(TRACK, "ERROR", "synthetic retried error reason")
            }
        }
        val failure = runBlocking { transport.resolve(TRACK).exceptionOrNull()!! }

        assertEquals(2, transport.calls.count { it.client == WEB_REMIX })
        assertStopsCurrent(TvAudioDenied.Reason.GENERAL_ERROR, failure)
    }

    @Test
    fun mainTransportFailuresWithoutAMainErrorKeepTheOrdinaryRecovery() {
        val transport = TvPlaybackGuardTransport().apply {
            playerResponse = { client, _ ->
                if (client == WEB_REMIX) null else tvPlaybackGuardResponse(TRACK, "ERROR")
            }
        }
        val failure = runBlocking { transport.resolve(TRACK).exceptionOrNull()!! }

        assertEquals(2, transport.calls.count { it.client == WEB_REMIX })
        assertEquals(TvAudioAction.NORMAL, failure.tvAudioAction(TRACK))
    }

    @Test
    fun blankVideoIdIsRejectedBeforeAnyRequest() {
        for (id in listOf("", " ")) {
            val transport = TvPlaybackGuardTransport().apply {
                playerResponse = { _, _ -> tvPlaybackGuardResponse(TRACK, "OK") }
            }
            val failure = runBlocking { transport.resolve(id).exceptionOrNull()!! }

            assertTrue("requests were sent for a blank id: ${transport.calls}", transport.calls.isEmpty())
            assertEquals(TvAudioDenied.Reason.MAIN_ID, (failure as? TvAudioDenied)?.reason)
        }
    }

    private fun assertStopsCurrent(reason: TvAudioDenied.Reason, failure: Throwable) {
        assertEquals(reason, (failure as? TvAudioDenied)?.reason)
        assertEquals(TvAudioAction.STOP, failure.tvAudioAction(TRACK))
    }

    private companion object {
        const val TRACK = "synthetic-track"
    }
}
