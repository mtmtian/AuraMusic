package com.auramusic.app.utils

import com.auramusic.innertube.models.ResponseContext
import com.auramusic.innertube.models.Thumbnails
import com.auramusic.innertube.models.YouTubeClient
import com.auramusic.innertube.models.YouTubeClient.Companion.VISIONOS
import com.auramusic.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.auramusic.innertube.models.response.PlayerResponse
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import timber.log.Timber

/**
 * TV-008: the TV resolver must not pass upstream playability reasons on to logs or to the
 * playback failure. Synthetic responses only; no network and no real identifiers.
 */
class TvPlaybackReasonPrivacyTest {
    private val logged = mutableListOf<String>()
    private val recorder = object : Timber.Tree() {
        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            synchronized(logged) { logged += message }
        }
    }

    @Before
    fun plant() = Timber.plant(recorder)

    @After
    fun uproot() = Timber.uproot(recorder)

    @Test
    fun errorMainResponseIsNeverBuiltAndEndsAsGeneralError() {
        val built = mutableListOf<PlayerResponse>()
        val failure = resolve(
            player = { _, _, _ -> Result.success(response("ERROR", MAIN_REASON)) },
            build = { response, _, _ ->
                built += response
                null
            },
        )

        assertTrue("an ERROR response reached the stream builder", built.isEmpty())
        assertEquals(TvPlaybackFailureReason.GENERAL_ERROR, (failure as TvPlaybackFailureException).reason)
        assertReasonHidden(MAIN_REASON, failure)
    }

    @Test
    fun reasonOfAnApprovedBackupWithoutStreamStaysOutOfTheFailure() {
        val builtClients = mutableListOf<YouTubeClient>()
        var mainRequests = 0
        val failure = resolve(
            player = { client, _, _ ->
                when {
                    client == WEB_REMIX -> {
                        mainRequests++
                        Result.failure(IOException("synthetic transport failure"))
                    }
                    client == VISIONOS -> Result.success(response("OK", BACKUP_REASON))
                    else -> Result.success(response("ERROR", null))
                }
            },
            build = { _, _, client ->
                builtClients += client
                null
            },
        )

        assertEquals(2, mainRequests)
        assertEquals("the approved backup must reach the stream builder", listOf(VISIONOS), builtClients)
        // No usable main response and no reason kept: TV ends in the plain no-stream failure,
        // not a remote error built from the backup's reason.
        assertEquals("unexpected failure: $failure", Exception::class.java, failure.javaClass)
        assertReasonHidden(BACKUP_REASON, failure)
    }

    private fun resolve(
        player: suspend (YouTubeClient, String?, Boolean) -> Result<PlayerResponse>,
        build: suspend (PlayerResponse, PlayerResponse?, YouTubeClient) -> YTPlayerUtils.PlaybackData?,
    ): Throwable {
        val result = runBlocking { YTPlayerUtils.resolvePlaybackData(TRACK, null, null, player, build) }
        return requireNotNull(result.exceptionOrNull()) { "expected a playback failure" }
    }

    private fun assertReasonHidden(reason: String, failure: Throwable) {
        val messages = generateSequence(failure) { it.cause }.mapNotNull { it.message }.toList()
        assertFalse("reason in failure: $messages", messages.any { reason in it })
        assertFalse("reason in logs", synchronized(logged) { logged.any { reason in it } })
    }

    private fun response(status: String, reason: String?) = PlayerResponse(
        responseContext = ResponseContext(null, null),
        playabilityStatus = PlayerResponse.PlayabilityStatus(status, reason),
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
        const val MAIN_REASON = "synthetic-main-reason"
        const val BACKUP_REASON = "synthetic-backup-reason"
    }
}
