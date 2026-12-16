package com.auramusic.app.utils

import com.auramusic.app.playback.TvAudioAction
import com.auramusic.app.playback.tvAudioAction
import com.auramusic.innertube.YouTubePlayerRejection
import com.auramusic.innertube.TvStreamDenied
import com.auramusic.innertube.models.YouTubeClient.Companion.ANDROID_VR_NO_AUTH
import com.auramusic.innertube.models.YouTubeClient.Companion.VISIONOS
import com.auramusic.innertube.models.YouTubeClient.Companion.WEB_REMIX
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPlaybackFailurePolicyTest {
    @Test
    fun genericErrorSkipsTheResponseButSecondaryDenialStopsTheCurrentItem() = runBlocking {
        val transport = TvPlaybackGuardTransport().apply {
            playerResponse = { client, _ ->
                when (client) {
                    WEB_REMIX -> tvPlaybackGuardResponse(TRACK, "ERROR", "discard main reason")
                    VISIONOS -> tvPlaybackGuardResponse(TRACK, "LOGIN_REQUIRED", "discard backup reason")
                    else -> tvPlaybackGuardResponse(TRACK, "OK", withDirectAudio = true)
                }
            }
        }
        val failure = transport.resolve(TRACK).exceptionOrNull()!!

        assertEquals(listOf(WEB_REMIX, VISIONOS), transport.calls.map { it.client })
        assertEquals(TvAudioDenied.Reason.LOGIN_REQUIRED, (failure as TvAudioDenied).reason)
        assertFalse(failure.message.orEmpty().contains("discard"))
        assertEquals(TvAudioAction.STOP, failure.tvAudioAction(TRACK))
    }

    @Test
    fun primaryGenericErrorAllowsTryingTheNextSource() = runBlocking {
        val transport = TvPlaybackGuardTransport().apply {
            playerResponse = { client, _ ->
                if (client == WEB_REMIX) tvPlaybackGuardResponse(TRACK, "ERROR")
                else if (client == VISIONOS) tvPlaybackGuardResponse(TRACK, "OK", withDirectAudio = true)
                else tvPlaybackGuardResponse(TRACK, "ERROR")
            }
        }

        val result = transport.resolve(TRACK).getOrThrow()
        assertEquals(listOf(WEB_REMIX, VISIONOS), transport.calls.map { it.client })
        assertEquals(VISIONOS.clientName, result.streamClient)
    }

    @Test
    fun secondaryGenericErrorAllowsTryingTheNextSource() = runBlocking {
        val transport = TvPlaybackGuardTransport().apply {
            playerResponse = { client, _ ->
                when (client) {
                    WEB_REMIX, VISIONOS -> tvPlaybackGuardResponse(TRACK, "ERROR")
                    ANDROID_VR_NO_AUTH -> tvPlaybackGuardResponse(TRACK, "OK", withDirectAudio = true)
                    else -> tvPlaybackGuardResponse(TRACK, "ERROR")
                }
            }
        }

        val result = transport.resolve(TRACK).getOrThrow()
        assertEquals(listOf(WEB_REMIX, VISIONOS, ANDROID_VR_NO_AUTH), transport.calls.map { it.client })
        assertEquals(ANDROID_VR_NO_AUTH.clientName, result.streamClient)
    }

    @Test
    fun onlyAnOkResponseForTheRequestedVideoCanBeUsed() = runBlocking {
        val validMain = TvPlaybackGuardTransport().apply {
            playerResponse = { _, _ -> tvPlaybackGuardResponse(TRACK, "OK", withDirectAudio = true) }
        }
        assertEquals(WEB_REMIX.clientName, validMain.resolve(TRACK).getOrThrow().streamClient)

        for (responseId in listOf(null, "other")) {
            val invalidMain = TvPlaybackGuardTransport().apply {
                playerResponse = { _, _ -> tvPlaybackGuardResponse(responseId, "OK", withDirectAudio = true) }
            }
            val failure = invalidMain.resolve(TRACK).exceptionOrNull()!!
            assertEquals(TvAudioDenied.Reason.MAIN_ID, (failure as TvAudioDenied).reason)
            assertEquals(listOf(WEB_REMIX), invalidMain.calls.map { it.client })
        }

        for (backupId in listOf(null, "other")) {
            val backup = TvPlaybackGuardTransport().apply {
                playerResponse = { client, _ ->
                    when (client) {
                        WEB_REMIX -> tvPlaybackGuardResponse(TRACK, "ERROR")
                        VISIONOS -> tvPlaybackGuardResponse(backupId, "OK", withDirectAudio = true)
                        ANDROID_VR_NO_AUTH -> tvPlaybackGuardResponse(TRACK, "OK", withDirectAudio = true)
                        else -> tvPlaybackGuardResponse(TRACK, "ERROR")
                    }
                }
            }
            assertEquals(ANDROID_VR_NO_AUTH.clientName, backup.resolve(TRACK).getOrThrow().streamClient)
            assertEquals(listOf(WEB_REMIX, VISIONOS, ANDROID_VR_NO_AUTH), backup.calls.map { it.client })
        }

        val blank = TvPlaybackGuardTransport()
        val blankFailure = blank.resolve("").exceptionOrNull()!!
        assertEquals(TvAudioDenied.Reason.MAIN_ID, (blankFailure as TvAudioDenied).reason)
        assertTrue(blank.calls.isEmpty())
    }

    @Test
    fun aNonOkResponseForAnotherVideoStopsBeforeFallback() = runBlocking {
        val wrongMain = TvPlaybackGuardTransport().apply {
            playerResponse = { _, _ -> tvPlaybackGuardResponse("other", "ERROR") }
        }
        val mainFailure = wrongMain.resolve(TRACK).exceptionOrNull()!!
        assertEquals(TvAudioDenied.Reason.MAIN_ID, (mainFailure as TvAudioDenied).reason)
        assertEquals(listOf(WEB_REMIX), wrongMain.calls.map { it.client })

        val wrongBackup = TvPlaybackGuardTransport().apply {
            playerResponse = { client, _ ->
                when (client) {
                    WEB_REMIX -> tvPlaybackGuardResponse(TRACK, "ERROR")
                    VISIONOS -> tvPlaybackGuardResponse("other", "UNPLAYABLE")
                    else -> tvPlaybackGuardResponse(TRACK, "OK", withDirectAudio = true)
                }
            }
        }
        val backupFailure = wrongBackup.resolve(TRACK).exceptionOrNull()!!
        assertEquals(TvAudioDenied.Reason.MAIN_ID, (backupFailure as TvAudioDenied).reason)
        assertEquals(listOf(WEB_REMIX, VISIONOS), wrongBackup.calls.map { it.client })

        val wrongRetriedMain = TvPlaybackGuardTransport().apply {
            playerResponse = { client, count ->
                when {
                    client == WEB_REMIX && count == 1 -> null
                    client == WEB_REMIX -> tvPlaybackGuardResponse("other", "OK", withDirectAudio = true)
                    else -> tvPlaybackGuardResponse(TRACK, "ERROR")
                }
            }
        }
        val retryFailure = wrongRetriedMain.resolve(TRACK).exceptionOrNull()!!
        assertEquals(TvAudioDenied.Reason.MAIN_ID, (retryFailure as TvAudioDenied).reason)
        assertEquals(
            listOf(WEB_REMIX, VISIONOS, ANDROID_VR_NO_AUTH, WEB_REMIX),
            wrongRetriedMain.calls.map { it.client },
        )
    }

    @Test
    fun knownPlayabilityDenialsKeepDistinctAnonymousReasons() = runBlocking {
        val expected = mapOf(
            "LOGIN_REQUIRED" to TvAudioDenied.Reason.LOGIN_REQUIRED,
            "UNPLAYABLE" to TvAudioDenied.Reason.UNPLAYABLE,
            "AGE_CHECK_REQUIRED" to TvAudioDenied.Reason.AGE_CHECK_REQUIRED,
            "CONTENT_CHECK_REQUIRED" to TvAudioDenied.Reason.CONTENT_CHECK_REQUIRED,
        )

        for ((status, reason) in expected) {
            val main = TvPlaybackGuardTransport().apply {
                playerResponse = { _, _ -> tvPlaybackGuardResponse(TRACK, status, "private upstream reason") }
            }
            val mainFailure = main.resolve(TRACK).exceptionOrNull()!!
            assertEquals(reason, (mainFailure as TvAudioDenied).reason)
            assertFalse(mainFailure.message.orEmpty().contains("private upstream reason"))

            val backup = TvPlaybackGuardTransport().apply {
                playerResponse = { client, _ ->
                    if (client == WEB_REMIX) tvPlaybackGuardResponse(TRACK, "ERROR")
                    else if (client == VISIONOS) tvPlaybackGuardResponse(TRACK, status, "private upstream reason")
                    else tvPlaybackGuardResponse(TRACK, "OK", withDirectAudio = true)
                }
            }
            val backupFailure = backup.resolve(TRACK).exceptionOrNull()!!
            assertEquals(reason, (backupFailure as TvAudioDenied).reason)
            assertFalse(backupFailure.message.orEmpty().contains("private upstream reason"))
        }
    }

    @Test
    fun blankAndUnknownStatusesStopWithSeparateAnonymousFailures() = runBlocking {
        val blankMain = TvPlaybackGuardTransport().apply {
            playerResponse = { _, _ -> tvPlaybackGuardResponse(TRACK, " ", "private") }
        }
        assertEquals(TvAudioDenied.Reason.EMPTY_STATUS,
            (blankMain.resolve(TRACK).exceptionOrNull() as TvAudioDenied).reason)

        val unknownBackup = TvPlaybackGuardTransport().apply {
            playerResponse = { client, _ ->
                if (client == WEB_REMIX) tvPlaybackGuardResponse(TRACK, "ERROR")
                else tvPlaybackGuardResponse(TRACK, "SOMETHING_NEW", "private")
            }
        }
        val unknown = unknownBackup.resolve(TRACK).exceptionOrNull() as TvAudioDenied
        assertEquals(TvAudioDenied.Reason.UNKNOWN_STATUS, unknown.reason)
        assertFalse(unknown.message.orEmpty().contains("private"))

        val blankBackup = TvPlaybackGuardTransport().apply {
            playerResponse = { client, _ ->
                if (client == WEB_REMIX) tvPlaybackGuardResponse(TRACK, "ERROR")
                else tvPlaybackGuardResponse(TRACK, " ", "private")
            }
        }
        assertEquals(TvAudioDenied.Reason.EMPTY_STATUS,
            (blankBackup.resolve(TRACK).exceptionOrNull() as TvAudioDenied).reason)
    }

    @Test
    fun exhaustedGenericErrorsExposeOnlyTheAnonymousClassification() = runBlocking {
        val transport = TvPlaybackGuardTransport().apply {
            playerResponse = { _, _ -> tvPlaybackGuardResponse(TRACK, "ERROR", "private reason") }
        }
        val failure = transport.resolve(TRACK).exceptionOrNull() as TvAudioDenied

        assertEquals(TvAudioDenied.Reason.GENERAL_ERROR, failure.reason)
        assertEquals("TV audio unavailable (GENERAL_ERROR)", failure.message)
        assertNull(failure.cause)
    }

    @Test
    fun rejectedAndRateLimitedHttpStatusesAreClassifiedWithoutTreatingTransportErrorsAsDenials() {
        val expected = mapOf(
            401 to YouTubePlayerRejection.UNAUTHORIZED,
            403 to YouTubePlayerRejection.REJECTED,
            451 to YouTubePlayerRejection.REJECTED,
            429 to YouTubePlayerRejection.RATE_LIMITED,
        )
        for ((code, rejection) in expected) {
            assertEquals("HTTP $code", rejection, YouTubePlayerRejection.forHttpStatus(code))
        }
        for (code in listOf(400, 404, 500, 503)) {
            assertNull("HTTP $code", YouTubePlayerRejection.forHttpStatus(code))
        }
        assertEquals(TvStreamDenied.Kind.CHALLENGE, YouTubePlayerRejection.RATE_LIMITED.streamKind)
        assertEquals(TvStreamDenied.Kind.UNAVAILABLE, YouTubePlayerRejection.UNAUTHORIZED.streamKind)
        assertEquals(TvStreamDenied.Kind.UNAVAILABLE, YouTubePlayerRejection.REJECTED.streamKind)
    }

    @Test
    fun wrappedFailureStopsOnlyTheCurrentTvItem() {
        val failure = IOException(
            "loader wrapper",
            IOException("media wrapper", TvAudioDenied("current", TvAudioDenied.Reason.LOGIN_REQUIRED)),
        )

        assertEquals(TvAudioAction.STOP, failure.tvAudioAction("current"))
        assertEquals(TvAudioAction.IGNORE, failure.tvAudioAction("next"))
        assertEquals(TvAudioAction.IGNORE, failure.tvAudioAction(null))
    }

    @Test
    fun ordinaryPlaybackErrorsKeepTheirExistingRouting() {
        assertEquals(TvAudioAction.NORMAL, IOException("ordinary network error").tvAudioAction("current"))
    }

    private companion object {
        const val TRACK = "synthetic-track"
    }
}
