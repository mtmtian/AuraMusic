package com.auramusic.app.utils

import com.auramusic.innertube.YouTubePlayerRejection
import com.auramusic.innertube.models.ResponseContext
import com.auramusic.innertube.models.response.PlayerResponse
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class TvPlaybackFailurePolicyTest {
    @Test
    fun genericErrorSkipsTheResponseButSecondaryDenialStopsTheCurrentItem() {
        val response = PlayerResponse(
            ResponseContext(null, null),
            PlayerResponse.PlayabilityStatus("ERROR", "discard me"),
            null, null, null, null, null,
        )
        assertEquals(null, response.approvedForTv("current", primary = true))
        val refused = response.copy(playabilityStatus = PlayerResponse.PlayabilityStatus("LOGIN_REQUIRED", "discard me"))
        val failure = runCatching { refused.approvedForTv("current", primary = false) }.exceptionOrNull()
        assertEquals("LOGIN_REQUIRED", failure?.message)
        assertEquals(TvPlaybackErrorRoute.STOP_CURRENT, tvPlaybackErrorRoute(IOException(failure), "current", true))
    }

    @Test
    fun primaryGenericErrorAllowsTryingTheNextSource() {
        assertEquals(
            TvPlaybackResponseDecision.TryNext,
            decideTvPlaybackResponse(
                requestedVideoId = "requested",
                status = "ERROR",
                responseVideoId = null,
                isPrimary = true,
            ),
        )
    }

    @Test
    fun secondaryGenericErrorAllowsTryingTheNextSource() {
        assertEquals(
            TvPlaybackResponseDecision.TryNext,
            decideTvPlaybackResponse(
                requestedVideoId = "requested",
                status = "ERROR",
                responseVideoId = "requested",
                isPrimary = false,
            ),
        )
    }

    @Test
    fun onlyAnOkResponseForTheRequestedVideoCanBeUsed() {
        assertEquals(
            TvPlaybackResponseDecision.Stop(TvPlaybackFailureReason.INVALID_RESPONSE),
            decideTvPlaybackResponse("", "ERROR", null, isPrimary = true),
        )
        assertEquals(
            TvPlaybackResponseDecision.Use,
            decideTvPlaybackResponse("requested", "OK", "requested", isPrimary = true),
        )
        assertEquals(
            TvPlaybackResponseDecision.Use,
            decideTvPlaybackResponse("requested", "OK", "requested", isPrimary = false),
        )
        assertEquals(
            TvPlaybackResponseDecision.Stop(TvPlaybackFailureReason.INVALID_RESPONSE),
            decideTvPlaybackResponse("requested", "OK", null, isPrimary = true),
        )
        assertEquals(
            TvPlaybackResponseDecision.Stop(TvPlaybackFailureReason.INVALID_RESPONSE),
            decideTvPlaybackResponse("requested", "OK", "other", isPrimary = true),
        )
        assertEquals(
            TvPlaybackResponseDecision.TryNext,
            decideTvPlaybackResponse("requested", "OK", null, isPrimary = false),
        )
        assertEquals(
            TvPlaybackResponseDecision.TryNext,
            decideTvPlaybackResponse("requested", "OK", "other", isPrimary = false),
        )
    }

    @Test
    fun aNonOkResponseForAnotherVideoStopsBeforeFallback() {
        assertEquals(
            TvPlaybackResponseDecision.Stop(TvPlaybackFailureReason.INVALID_RESPONSE),
            decideTvPlaybackResponse("requested", "ERROR", "other", isPrimary = true),
        )
        assertEquals(
            TvPlaybackResponseDecision.Stop(TvPlaybackFailureReason.INVALID_RESPONSE),
            decideTvPlaybackResponse("requested", "UNPLAYABLE", "other", isPrimary = false),
        )
    }

    @Test
    fun knownPlayabilityDenialsKeepDistinctAnonymousReasons() {
        val expected = mapOf(
            "LOGIN_REQUIRED" to TvPlaybackFailureReason.LOGIN_REQUIRED,
            "UNPLAYABLE" to TvPlaybackFailureReason.UNPLAYABLE,
            "AGE_CHECK_REQUIRED" to TvPlaybackFailureReason.AGE_CHECK_REQUIRED,
            "CONTENT_CHECK_REQUIRED" to TvPlaybackFailureReason.CONTENT_CHECK_REQUIRED,
        )

        for ((status, reason) in expected) {
            assertEquals(
                TvPlaybackResponseDecision.Stop(reason),
                decideTvPlaybackResponse("requested", status, "requested", isPrimary = true),
            )
            assertEquals(
                TvPlaybackResponseDecision.Stop(reason),
                decideTvPlaybackResponse("requested", status, "requested", isPrimary = false),
            )
        }
    }

    @Test
    fun blankAndUnknownStatusesStopWithSeparateAnonymousFailures() {
        assertEquals(
            TvPlaybackResponseDecision.Stop(TvPlaybackFailureReason.EMPTY_STATUS),
            decideTvPlaybackResponse("requested", " ", "requested", isPrimary = true),
        )
        assertEquals(
            TvPlaybackResponseDecision.Stop(TvPlaybackFailureReason.UNKNOWN_STATUS),
            decideTvPlaybackResponse("requested", "SOMETHING_NEW", "requested", isPrimary = false),
        )
        assertEquals(
            TvPlaybackResponseDecision.Stop(TvPlaybackFailureReason.EMPTY_STATUS),
            decideTvPlaybackResponse("requested", null, "requested", isPrimary = false),
        )
    }

    @Test
    fun exhaustedGenericErrorsExposeOnlyTheAnonymousClassification() {
        val failure = TvPlaybackFailureException("requested", TvPlaybackFailureReason.GENERAL_ERROR)

        assertEquals("GENERAL_ERROR", failure.message)
        assertEquals(null, failure.cause)
    }

    @Test
    fun rejectedAndRateLimitedHttpStatusesAreClassifiedWithoutTreatingTransportErrorsAsDenials() {
        val expected = mapOf(
            401 to TvPlaybackFailureReason.HTTP_UNAUTHORIZED,
            403 to TvPlaybackFailureReason.HTTP_REJECTED,
            451 to TvPlaybackFailureReason.HTTP_REJECTED,
            429 to TvPlaybackFailureReason.RATE_LIMITED,
        )
        for ((code, reason) in expected) {
            assertEquals("HTTP $code", reason, YouTubePlayerRejection.forHttpStatus(code)?.let(::tvPlaybackFailureFor))
        }
        for (code in listOf(400, 404, 500, 503)) {
            assertEquals("HTTP $code", null, YouTubePlayerRejection.forHttpStatus(code))
        }
    }

    @Test
    fun wrappedFailureStopsOnlyTheCurrentTvItem() {
        val failure = IOException(
            "loader wrapper",
            IOException("media wrapper", TvPlaybackFailureException("current", TvPlaybackFailureReason.LOGIN_REQUIRED)),
        )

        assertEquals(
            TvPlaybackErrorRoute.STOP_CURRENT,
            tvPlaybackErrorRoute(failure, currentMediaId = "current", isTv = true),
        )
        assertEquals(
            TvPlaybackErrorRoute.IGNORE,
            tvPlaybackErrorRoute(failure, currentMediaId = "next", isTv = true),
        )
        assertEquals(
            TvPlaybackErrorRoute.NORMAL,
            tvPlaybackErrorRoute(failure, currentMediaId = "current", isTv = false),
        )
    }

    @Test
    fun ordinaryPlaybackErrorsKeepTheirExistingRouting() {
        assertEquals(
            TvPlaybackErrorRoute.NORMAL,
            tvPlaybackErrorRoute(
                IOException("ordinary network error"),
                currentMediaId = "current",
                isTv = true,
            ),
        )
    }
}
