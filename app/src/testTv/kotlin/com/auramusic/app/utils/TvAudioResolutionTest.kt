package com.auramusic.app.utils

import com.auramusic.app.constants.AudioQuality
import com.auramusic.app.models.MediaMetadata
import com.auramusic.app.playback.TvAudioAction
import com.auramusic.app.playback.queues.EmptyQueue
import com.auramusic.app.playback.queues.ListQueue
import com.auramusic.app.playback.queues.YouTubeQueue
import com.auramusic.app.playback.tvAudioAction
import com.auramusic.innertube.models.WatchEndpoint
import com.auramusic.innertube.TvLookupIo
import com.auramusic.innertube.TvLookupNote
import com.auramusic.innertube.TvLookupParseFailure
import com.auramusic.innertube.TvScriptLoad
import com.auramusic.innertube.TvStreamDenied
import java.io.IOException
import com.auramusic.innertube.PoTokenProvider
import com.auramusic.innertube.models.ResponseContext
import com.auramusic.innertube.models.Thumbnails
import com.auramusic.innertube.models.YouTubeClient
import com.auramusic.innertube.models.YouTubeClient.Companion.ANDROID
import com.auramusic.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.auramusic.innertube.models.response.PlayerResponse
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException

class TvAudioResolutionTest {
    @Test fun explicitFalseNeedsAnEstablishedOriginalAndANonemptyMatchingTrack() = runBlocking {
        for ((i, trackId) in listOf("instrumental", "concert", "studio").withIndex()) {
            val anchor = Format.AudioTrack("album", trackId, null)
            val id = "fixture-$i"
            val signed = opus.copy(audioTrack = anchor)
            val alternate = direct.copy(audioTrack = anchor.copy(isAutoDubbed = false))
            val io = Fixture(response(id, signed, alternate))
            assertEquals(alternate, io.resolve(id).getOrThrow().format)
            assertEquals(2, io.probes.size)
            val guest = Fixture(response(id, signed))
            guest.guest = { response(id, alternate) }
            assertEquals(alternate, guest.resolve(id).getOrThrow().format)
            assertEquals(2, guest.probes.size)
            val denied = Fixture(response(id, signed, alternate))
            denied.probe = { 403 }
            assertTrue(denied.resolve(id).isFailure)
            assertEquals(1, denied.probes.size)
        }
    }

    @Test fun falseFlagCannotAuthorizeAnotherRecordingOrOverrideDenial() = runBlocking {
        val id = "track"
        val anchor = Format.AudioTrack("original", "one", null)
        val signed = opus.copy(audioTrack = anchor)
        val candidate = direct.copy(audioTrack = anchor.copy(isAutoDubbed = false))
        val allowed = response(id, signed, candidate)
        val blocked = listOf(
            response(id, candidate),
            response(id, signed, candidate.copy(audioTrack = anchor.copy(isAutoDubbed = true))),
            response(id, signed, candidate.copy(audioTrack = anchor.copy(id = "two", isAutoDubbed = false))),
            response(id, signed, candidate.copy(audioTrack = anchor.copy(id = null, isAutoDubbed = false))),
            response(id, signed.copy(audioTrack = anchor.copy(id = "")),
                candidate.copy(audioTrack = anchor.copy(id = "", isAutoDubbed = false))),
            response(id, signed, candidate.copy(url = "http://fixture.invalid/insecure")),
            response("mismatch", signed, candidate),
            allowed.copy(playabilityStatus = PlayerResponse.PlayabilityStatus("LOGIN_REQUIRED", null)),
            allowed.copy(playabilityStatus = PlayerResponse.PlayabilityStatus("UNPLAYABLE", null)),
        )
        for (main in blocked) {
            val io = Fixture(main)
            assertTrue(io.resolve(id).isFailure)
            assertTrue(io.probes.isEmpty())
        }
        assertFalse(allowed.copy(playabilityStatus = PlayerResponse.PlayabilityStatus("OK", null, true),
            videoDetails = allowed.videoDetails?.copy(videoId = "sampleOnly0")).canOfferTvEmbed("sampleOnly0"))
    }

    private val opus = Json { explicitNulls = false }.decodeFromString<Format>(
        """{"itag":251,"mimeType":"audio/webm","bitrate":266418,"quality":"tiny","signatureCipher":"fixture","contentLength":6000000}"""
    )
    private val direct = opus.copy(itag = 140, mimeType = "audio/mp4", bitrate = 96000, signatureCipher = null,
        url = "https://fixture.googlevideo.com/aac", contentLength = 4000000L)

    private fun response(id: String, vararg formats: Format) = PlayerResponse(
        ResponseContext(null, null), PlayerResponse.PlayabilityStatus("OK", null), null,
        PlayerResponse.StreamingData(null, formats.toList(), 3600), null,
        PlayerResponse.VideoDetails(id, "Song", null, "channel", "210", null, null, Thumbnails(emptyList())), null,
    )

    private data class Attempt(val id: String, val client: YouTubeClient, val login: Boolean, val token: String?)

    // No Android service, account, clock override or HTTP server. Only replace external IO.
    private class Fixture(var main: PlayerResponse) : YTPlayerUtils.AudioTransport {
        val calls = mutableListOf<Attempt>()
        val probes = mutableListOf<Request>()
        // Signature lookups run on their own thread, and an abandoned one may still be running.
        val parses = java.util.concurrent.CopyOnWriteArrayList<String>()
        val lookups = mutableListOf<String>()
        var beforeLookup: suspend () -> Unit = {}
        var guest: (YouTubeClient) -> PlayerResponse? = { null }
        var parser: suspend () -> String? = { null }
        var streams = emptyList<Format>()
        var probe: suspend (Request) -> Int = { 206 }
        var load: () -> TvScriptLoad? = { null }
        var signedIn = true
        override fun loggedIn() = signedIn
        override fun playerScriptLoad() = load()
        override suspend fun player(id: String, playlist: String?, client: YouTubeClient, token: String?, login: Boolean): PlayerResponse? {
            calls += Attempt(id, client, login, token)
            return if (client == WEB_REMIX) main else guest(client)
        }
        override suspend fun signedUrl(format: Format, id: String, response: PlayerResponse): String? {
            parses += id
            return parser()
        }
        override suspend fun streams(id: String): List<Format> {
            lookups += id
            beforeLookup()
            return streams
        }
        override suspend fun status(request: Request, expectedLength: Long?): Int {
            probes += request
            return probe(request)
        }
        suspend fun resolve(id: String, quality: AudioQuality = AudioQuality.HIGH, metered: Boolean = false,
                            timeout: Long = 5000L, provider: PoTokenProvider? = null) =
            YTPlayerUtils.resolveAudio(id, null, quality, { metered }, provider, this, timeout)
    }

    private fun allowedSigned(id: String, format: Format = opus) = response(id, format).copy(
        playabilityStatus = PlayerResponse.PlayabilityStatus("OK", null, true),
    )

    @Test fun serviceStopsOnlyTheCurrentDeniedTrackAndKeepsNetworkRecovery() = runBlocking {
        for (status in listOf("LOGIN_REQUIRED", "UNPLAYABLE", "ERROR")) {
            val io = Fixture(response("selected", direct).copy(
                playabilityStatus = PlayerResponse.PlayabilityStatus(status, "private reason")))
            val denied = io.resolve("selected").exceptionOrNull()!!
            val source = IOException("Source error", IOException("loader", Exception(denied)))
            assertEquals(TvAudioAction.STOP, source.tvAudioAction("selected"))
            assertEquals(TvAudioAction.IGNORE, source.tvAudioAction("next"))
            assertEquals(TvAudioAction.IGNORE, source.tvAudioAction(null))
            assertFalse(denied.message.orEmpty().contains("private"))
            assertEquals(if (status == "ERROR") 7 else 1, io.calls.size)
            assertTrue(io.probes.isEmpty() && io.lookups.isEmpty())
        }
        for (error in listOf(IOException("Video unavailable"), SocketTimeoutException(), java.net.UnknownHostException())) {
            assertEquals(TvAudioAction.NORMAL, IOException(error).tvAudioAction("selected"))
        }
    }

    @Test fun explicitMainRefusalsHaveDistinctAnonymousReasons() = runBlocking {
        val refusals = listOf(
            "LOGIN_REQUIRED" to TvAudioDenied.Reason.LOGIN_REQUIRED,
            "UNPLAYABLE" to TvAudioDenied.Reason.UNPLAYABLE,
            "AGE_CHECK_REQUIRED" to TvAudioDenied.Reason.AGE_CHECK_REQUIRED,
            "CONTENT_CHECK_REQUIRED" to TvAudioDenied.Reason.CONTENT_CHECK_REQUIRED,
        )
        for ((status, reason) in refusals) {
            val io = Fixture(response("selected", direct).copy(
                playabilityStatus = PlayerResponse.PlayabilityStatus(status, "private upstream reason")))
            val failure = io.resolve("selected").exceptionOrNull()!!
            assertTrue(failure is TvAudioDenied)
            assertEquals(reason, (failure as TvAudioDenied).reason)
            assertFalse(failure.message.orEmpty().contains("private upstream reason"))
            assertEquals(1, io.calls.size)
            assertTrue(io.probes.isEmpty() && io.lookups.isEmpty())
        }
    }

    @Test fun generalErrorCanUseOnlyAnApprovedGuestResponseAndOtherwiseStopsAnonymously() = runBlocking {
        val id = "error-recovery"
        val visionos = with(YouTubeClient) { VISIONOS }
        val androidVr = with(YouTubeClient) { ANDROID_VR_NO_AUTH }
        for (mainDetails in listOf(null, response(id).videoDetails?.copy(title = "private main metadata"))) {
            val io = Fixture(response(id, direct).copy(
                playabilityStatus = PlayerResponse.PlayabilityStatus("ERROR", "private main reason"),
                videoDetails = mainDetails,
            ))
            val refusedGuest = response(id, direct).copy(
                playabilityStatus = PlayerResponse.PlayabilityStatus("ERROR", "private guest reason"),
                videoDetails = response(id).videoDetails?.copy(title = "private guest metadata"),
            )
            val approvedGuest = response(id, direct).copy(
                videoDetails = response(id).videoDetails?.copy(title = "approved guest metadata"),
            )
            io.guest = { when (it) {
                visionos -> refusedGuest
                androidVr -> approvedGuest
                else -> null
            } }
            val recovered = io.resolve(id).getOrThrow()
            assertEquals(direct, recovered.format)
            assertEquals(androidVr.clientName, recovered.streamClient)
            assertEquals("approved guest metadata", recovered.videoDetails?.title)
            assertEquals(3, io.calls.size)
            assertTrue(io.probes.isNotEmpty() && io.lookups.isEmpty())
        }

        val exhausted = Fixture(response(id, direct).copy(
            playabilityStatus = PlayerResponse.PlayabilityStatus("ERROR", "private upstream reason"),
            videoDetails = null,
        ))
        val failure = exhausted.resolve(id).exceptionOrNull()!!
        assertTrue(failure is TvAudioDenied)
        assertEquals(TvAudioDenied.Reason.GENERAL_ERROR, (failure as TvAudioDenied).reason)
        assertFalse(failure.message.orEmpty().contains("private upstream reason"))
        assertEquals(7, exhausted.calls.size)
        assertTrue(exhausted.probes.isEmpty() && exhausted.lookups.isEmpty())
    }

    @Test fun explicitWrongMainIdentityStopsBeforeAnyGuestAttempt() = runBlocking {
        val id = "requested-song"
        val wrongId = Fixture(response(id, direct).copy(
            playabilityStatus = PlayerResponse.PlayabilityStatus("ERROR", "private reason"),
            videoDetails = response("other-song").videoDetails,
        ))
        val wrongFailure = wrongId.resolve(id).exceptionOrNull()!!
        assertTrue(wrongFailure is TvAudioDenied)
        assertEquals(TvAudioDenied.Reason.MAIN_ID, (wrongFailure as TvAudioDenied).reason)
        assertEquals(1, wrongId.calls.size)

        for ((requestedId, main, calls) in listOf(
            Triple("", response("", direct), 0),
            Triple(id, response(id, direct).copy(videoDetails = null), 1),
        )) {
            val io = Fixture(main)
            val failure = io.resolve(requestedId).exceptionOrNull()!!
            assertTrue(failure is TvAudioDenied)
            assertEquals(TvAudioDenied.Reason.MAIN_ID, (failure as TvAudioDenied).reason)
            assertEquals(calls, io.calls.size)
            assertTrue(io.probes.isEmpty() && io.lookups.isEmpty())
        }
    }

    @Test fun exactReleaseCanFailIndependentlyOfItsIdentityOrEntryPoint() = runBlocking {
        for (slot in listOf("setOneFirst", "setOneEight", "setTwoFirst")) {
            val io = Fixture(allowedSigned(slot))
            io.beforeLookup = { throw TvStreamDenied(TvStreamDenied.Kind.SIGN_IN_CHECK) }
            val failure = io.resolve(slot).exceptionOrNull()!!
            assertEquals(TvAudioAction.STOP, IOException(failure).tvAudioAction(slot))
            assertEquals(TvAudioAction.IGNORE, IOException(failure).tvAudioAction("elsewhere"))
            assertEquals(listOf(slot), io.lookups)
            assertFalse(failure.tvSignedAudioFailure()!!.offerEmbed)
            assertTrue(failure.message!!.contains("INDEPENDENT_SIGN_IN_CHECK"))
            assertFalse(failure.message!!.contains(slot))
            val control = Fixture(response("other", direct))
            assertEquals(direct, control.resolve("other").getOrThrow().format)
        }
    }

    @Test fun parserFailureAndIndependentRefusalBelongToOneResolutionOnly() = runBlocking {
        val io = Fixture(allowedSigned("fixtureSong"))
        io.parser = { throw com.auramusic.innertube.TvLookupParseFailure() }
        io.beforeLookup = { throw TvStreamDenied(TvStreamDenied.Kind.CHALLENGE) }
        val cause = io.resolve("fixtureSong").exceptionOrNull()!!
        assertTrue(cause.message!!.contains("parse=true"))
        assertTrue(cause.message!!.contains("INDEPENDENT_CHALLENGE"))
        io.parser = { null }
        assertTrue(io.resolve("fixtureSong").exceptionOrNull()!!.message!!.contains("parse=false"))
    }

    @Test fun secondConfirmedOriginalSurvivesFirstUnavailableRepresentation() = runBlocking {
        val id = "sampleOnly0"
        val track = Format.AudioTrack("original", "original", null)
        val io = Fixture(allowedSigned(id, opus.copy(audioTrack = track)))
        val first = opus.copy(audioTrack = track.copy(isAutoDubbed = false),
            signatureCipher = null, url = "https://fixture.googlevideo.com/missing")
        val next = direct.copy(audioTrack = first.audioTrack)
        io.guest = { if (it == ANDROID) response(id, first, first,
            next.copy(audioTrack = track.copy(id = "other"), url = "https://fixture.googlevideo.com/foreign"),
            next.copy(audioTrack = track.copy(isAutoDubbed = true), url = "https://fixture.googlevideo.com/dub"),
            next) else null }
        io.probe = { if (it.url.encodedPath == "/missing") 410 else 206 }
        assertEquals(next, io.resolve(id).getOrThrow().format)
        assertEquals(listOf("/missing", "/aac", "/aac"), io.probes.map { it.url.encodedPath })
        assertTrue(io.lookups.isEmpty())
    }

    @Test fun authorizedSlowIndependentRepresentationCanFinishWithinResolutionBudget() = runBlocking {
        val id = "sampleOnly1"
        val io = Fixture(allowedSigned(id))
        val same = opus.copy(signatureCipher = null, url = "https://fixture.googlevideo.com/verified")
        io.streams = listOf(same)
        io.beforeLookup = { delay(5500) }
        assertEquals(same, io.resolve(id, timeout = 15000).getOrThrow().format)
        assertEquals(listOf(id), io.lookups)
        assertEquals(listOf("bytes=0-0", "bytes=3000000-3000000"), io.probes.map { it.header("Range") })
    }

    @Test fun signedSourceDoesNotHideBackupOutcomeOrGrantEmbedding() = runBlocking {
        val id = "sampleOnly2"
        val io = Fixture(allowedSigned(id))
        suspend fun verify(reason: TvBackup, offer: Boolean) {
            val failure = io.resolve(id).exceptionOrNull() ?: error("Unexpected audio")
            val details = Exception(failure).tvSignedAudioFailure() ?: error("No details")
            assertEquals(id, details.mediaId)
            assertEquals(reason, details.backup)
            assertEquals(offer, details.offerEmbed)
            assertFalse(details.message.orEmpty().contains(id))
            assertFalse(details.message.orEmpty().contains("sensitive"))
        }
        verify(TvBackup.EMPTY, true)
        io.streams = listOf(direct)
        verify(TvBackup.NO_MATCH, true)
        io.beforeLookup = { throw SocketTimeoutException("sensitive") }
        verify(TvBackup.TIMEOUT, true)
        io.beforeLookup = { throw java.io.IOException("sensitive") }
        verify(TvBackup.LOOKUP_FAILED, true)
        io.beforeLookup = { throw com.auramusic.innertube.TvStreamMismatch() }
        verify(TvBackup.NO_MATCH, true)
        io.beforeLookup = { throw com.auramusic.innertube.TvStreamDenied() }
        verify(TvBackup.DENIED, false)
        io.beforeLookup = {}
        io.main = response(id, opus)
        verify(TvBackup.NO_MATCH, false)
        assertTrue(io.probes.isEmpty())
    }

    @Test fun independentDenialStopsAtTheRejectedRangeAndDoesNotOfferAnEmbed() = runBlocking {
        val id = "sampleOnly3"
        val originals = listOf("first", "second").map {
            opus.copy(signatureCipher = null, url = "https://fixture.googlevideo.com/$it")
        }
        for (code in listOf(401, 403, 429, 451, 410)) {
            val io = Fixture(allowedSigned(id))
            io.streams = originals
            io.probe = { if (it.header("Range") == "bytes=0-0") 206 else code }
            val failure = io.resolve(id).exceptionOrNull()?.tvSignedAudioFailure() ?: error("Expected failure")
            assertEquals(if (code == 410) TvBackup.PROBE_FAILED else TvBackup.DENIED, failure.backup)
            assertEquals(code == 410, failure.offerEmbed)
            assertEquals(if (code == 410) 4 else 2, io.probes.size)
        }
    }

    @Test fun explicitDenialBlocksFurtherConfirmedAlternates() = runBlocking {
        val id = "sampleOnly4"
        val track = Format.AudioTrack("original", "same", null)
        val io = Fixture(allowedSigned(id, opus.copy(audioTrack = track)))
        val first = direct.copy(audioTrack = track.copy(isAutoDubbed = false))
        io.guest = { response(id, first, first.copy(url = "https://fixture.googlevideo.com/second")) }
        io.probe = { 403 }
        val failure = io.resolve(id).exceptionOrNull()?.tvSignedAudioFailure() ?: error("Expected denial")
        assertEquals(TvBackup.DENIED, failure.backup)
        assertFalse(failure.offerEmbed)
        assertEquals(1, io.probes.size)
        assertTrue(io.lookups.isEmpty())
    }

    @Test fun deadlineDiscardsLateIndependentResultAndNewRequestCanPlay() = runBlocking {
        val id = "sampleOnly5"
        val io = Fixture(allowedSigned(id))
        val release = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        io.streams = listOf(opus.copy(url = direct.url, signatureCipher = null))
        io.beforeLookup = {
            try { awaitCancellation() } finally {
                cancelled.complete(Unit)
                withContext(NonCancellable) { release.await() }
            }
        }
        val old = async { io.resolve(id, timeout = 250L) }
        try {
            withTimeout(3000L) { cancelled.await() }
            io.main = response("new", direct)
            assertEquals(direct, io.resolve("new").getOrThrow().format)
        } finally { release.complete(Unit) }
        assertTrue(old.await().exceptionOrNull() is SocketTimeoutException)
        assertEquals(2, io.probes.size)
        assertEquals(listOf(id), io.lookups)
    }

    @Test fun signedOnlyFailureIsFiniteAndManualRetryResolvesTheSameId() = runBlocking {
        for ((id, rate) in listOf("album-one-track-8" to 266418, "album-two-intro" to 321487, "single" to 128000)) {
            val io = Fixture(response(id, opus.copy(bitrate = rate)))
            assertTrue(io.resolve(id).isFailure)
            assertEquals(listOf(id), io.parses)
            assertEquals(listOf(id), io.lookups)
            assertTrue(io.probes.isEmpty())
            assertEquals(7, io.calls.size)
            // A later successful parser result is synthetic, never a substitute recording.
            io.parser = { "https://fixture.googlevideo.com/original" }
            val retried = io.resolve(id).getOrThrow()
            assertEquals(id, retried.videoDetails?.videoId)
            assertEquals(251, retried.format.itag)
            assertEquals(rate, retried.format.bitrate)
            assertTrue(io.calls.all { it.id == id })
            assertEquals(listOf("bytes=0-0", "bytes=3000000-3000000"), io.probes.map { it.header("Range") })
        }
    }

    @Test fun androidStillHasItsAnonymousAttemptWithAnAuthorizedMainResponse() = runBlocking {
        val io = Fixture(response("a", opus))
        io.guest = { if (it == ANDROID) response("a", direct) else null }
        val tokenSource = object : PoTokenProvider {
            override suspend fun getPlayerPoToken(videoId: String) = "fixture"
        }
        val result = io.resolve("a", provider = tokenSource).getOrThrow()
        assertEquals(ANDROID.clientName, result.streamClient)
        assertEquals(Attempt("a", WEB_REMIX, true, "fixture"), io.calls.first())
        assertEquals(Attempt("a", ANDROID, false, null), io.calls.single { it.client == ANDROID })
        assertTrue(io.calls.drop(1).all { !it.login && it.token == null })
        assertTrue(io.lookups.isEmpty())
    }

    @Test fun highLowAndMeteredUseTheSelectedTracksOwnRanges() = runBlocking {
        for ((quality, metered) in listOf(AudioQuality.HIGH to false, AudioQuality.LOW to false,
            AudioQuality.AUTO to true, AudioQuality.AUTO to false)) {
            val io = Fixture(response("b", direct, opus))
            val data = io.resolve("b", quality, metered).getOrThrow()
            assertEquals(if (quality == AudioQuality.HIGH) 1 else 0, io.parses.size)
            assertEquals(direct, data.format)
            assertEquals(listOf("bytes=0-0", "bytes=2000000-2000000"), io.probes.map { it.header("Range") })
            assertTrue(io.probes.all { it.header("Origin") == "https://music.youtube.com" })
            assertTrue(io.lookups.isEmpty())
        }
    }

    @Test fun explicitProbeRefusalStopsPreferredFormatAndFurtherLookups() = runBlocking {
        for (code in listOf(401, 403, 429, 451)) for (deep in listOf(false, true)) {
            val io = Fixture(response("blocked", direct, direct.copy(url = "https://fixture.invalid/next")))
            io.probe = { if (deep && it.header("Range") == "bytes=0-0") 206 else code }
            val failure = io.resolve("blocked").exceptionOrNull()
            assertTrue(failure is TvAudioDenied)
            assertEquals(code == 429, (failure as TvAudioDenied).reason == TvAudioDenied.Reason.LIMIT)
            assertEquals(if (deep) 2 else 1, io.probes.size)
            assertTrue(io.lookups.isEmpty())
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
        }
    }

    @Test fun refusedSecondaryCannotFallThroughToAnotherClient() = runBlocking {
        val refusals = listOf(
            "UNPLAYABLE" to TvAudioDenied.Reason.UNPLAYABLE,
            "LOGIN_REQUIRED" to TvAudioDenied.Reason.LOGIN_REQUIRED,
            "AGE_CHECK_REQUIRED" to TvAudioDenied.Reason.AGE_CHECK_REQUIRED,
            "CONTENT_CHECK_REQUIRED" to TvAudioDenied.Reason.CONTENT_CHECK_REQUIRED,
        )
        for ((status, reason) in refusals) {
            val io = Fixture(response("blocked", opus))
            io.guest = { response("blocked", direct).copy(
                playabilityStatus = PlayerResponse.PlayabilityStatus(status, "private guest reason")) }
            val failure = io.resolve("blocked").exceptionOrNull()!!
            assertTrue(failure is TvAudioDenied)
            assertEquals(reason, (failure as TvAudioDenied).reason)
            assertFalse(failure.message.orEmpty().contains("private guest reason"))
            assertEquals(2, io.calls.size)
            // The signed main had its turn first and gave no URL; the guest refusal then ended it.
            assertEquals(listOf("blocked"), io.parses)
            assertTrue(io.probes.isEmpty() && io.lookups.isEmpty())
        }
    }

    @Test fun emptyOrUnknownStatusesStopSeparatelyAndWrongGuestIdsAreSkipped() = runBlocking {
        for ((status, reason) in listOf(
            "" to TvAudioDenied.Reason.EMPTY_STATUS,
            "FUTURE_STATUS" to TvAudioDenied.Reason.UNKNOWN_STATUS,
        )) {
            val main = Fixture(response("unknown", direct).copy(
                playabilityStatus = PlayerResponse.PlayabilityStatus(status, "private reason")))
            val mainFailure = main.resolve("unknown").exceptionOrNull()!!
            assertTrue(mainFailure is TvAudioDenied)
            assertEquals(reason, (mainFailure as TvAudioDenied).reason)
            assertFalse(mainFailure.message.orEmpty().contains("private reason"))
            assertEquals(1, main.calls.size)
        }

        val emptySecondary = Fixture(response("unknown", opus))
        emptySecondary.guest = { response("unknown", direct).copy(
            playabilityStatus = PlayerResponse.PlayabilityStatus("", "private guest reason")) }
        val secondaryFailure = emptySecondary.resolve("unknown").exceptionOrNull()!!
        assertTrue(secondaryFailure is TvAudioDenied)
        assertEquals(TvAudioDenied.Reason.EMPTY_STATUS, (secondaryFailure as TvAudioDenied).reason)
        assertFalse(secondaryFailure.message.orEmpty().contains("private guest reason"))
        assertEquals(2, emptySecondary.calls.size)
        assertEquals(listOf("unknown"), emptySecondary.parses)
        assertTrue(emptySecondary.probes.isEmpty() && emptySecondary.lookups.isEmpty())

        val id = "wrong-backup"
        val io = Fixture(response(id, direct).copy(
            playabilityStatus = PlayerResponse.PlayabilityStatus("ERROR", "private main reason")))
        val visionos = with(YouTubeClient) { VISIONOS }
        val androidVr = with(YouTubeClient) { ANDROID_VR_NO_AUTH }
        io.guest = { when (it) {
            visionos -> response("another-song", direct)
            androidVr -> response(id, direct)
            else -> null
        } }
        val recovered = io.resolve(id).getOrThrow()
        assertEquals(androidVr.clientName, recovered.streamClient)
        assertEquals(id, recovered.videoDetails?.videoId)
        assertEquals(3, io.calls.size)
        assertEquals(2, io.probes.size)
    }

    @Test fun expiredSecondRangeCannotWinAndAlternateMustMatchTheOriginalFormat() = runBlocking {
        val io = Fixture(response("c", opus, direct))
        io.probe = { if (it.url.encodedPath == "/aac" && it.header("Range") != "bytes=0-0") 410 else 206 }
        io.streams = listOf(opus.copy(itag = 999, url = "https://fixture.googlevideo.com/other"),
            opus.copy(url = "https://fixture.googlevideo.com/original", signatureCipher = null))
        val data = io.resolve("c").getOrThrow()
        assertEquals(251, data.format.itag)
        assertEquals(listOf("/aac", "/aac", "/original", "/original"), io.probes.map { it.url.encodedPath })
        assertEquals("https://www.youtube.com", io.probes.last().header("Origin"))
        assertEquals(listOf("c"), io.lookups)
    }

    @Test fun allGuestClientsTryTheirOwnAacAfterAnUnusableOpus() = runBlocking {
        val clients = with(YouTubeClient) {
            listOf(VISIONOS, ANDROID_VR_NO_AUTH, ANDROID_VR_1_65_10, IPADOS, ANDROID_NO_SDK, ANDROID)
        }
        val tokens = object : PoTokenProvider {
            override suspend fun getPlayerPoToken(videoId: String) = "fixture"
            override suspend fun getStreamingPoToken(videoId: String): String = error("leaked streaming token")
        }
        for ((index, client) in clients.withIndex()) {
            val id = "album-$index"
            val io = Fixture(response(id, opus))
            val first = if (index % 3 == 0) opus else opus.copy(url = "https://fixture.googlevideo.com/first")
            io.guest = { if (it == client) response(id, first, direct) else null }
            io.probe = { request ->
                if (request.url.encodedPath == "/aac") 206
                else if (index % 3 == 1 || request.header("Range") != "bytes=0-0") 410 else 206
            }
            val actual = io.resolve(id, provider = tokens).getOrThrow()
            assertEquals(direct, actual.format)
            assertEquals(YTPlayerUtils.streamHeadersForClient(client), actual.streamHeaders)
            assertEquals("bytes=2000000-2000000", io.probes.last().header("Range"))
            assertEquals(client.userAgent, io.probes.last().header("User-Agent"))
            assertTrue(io.calls.none { it.client != WEB_REMIX && (it.login || it.token != null) })
            assertTrue(io.lookups.isEmpty())
        }
    }

    @Test fun slowOrInconclusiveProbeLeavesTimeForTheNextFormat() = runBlocking {
        val first = opus.copy(url = "https://fixture.googlevideo.com/first")
        for (code in listOf(null, 503)) {
            val io = Fixture(response("budget", first, direct))
            var cancelled = false
            io.probe = {
                if (it.url.encodedPath == "/aac") 206
                else code ?: try { awaitCancellation() } finally { cancelled = true }
            }
            assertEquals(direct, io.resolve("budget").getOrThrow().format)
            assertEquals(code == null, cancelled)
            assertEquals(3, io.probes.size)
        }
    }

    @Test fun thirdDirectAlternativeIsNotHiddenByDuplicateTagsOrAnUntrustedTokenHost() = runBlocking {
        val base = "https://audio.example/googlevideo.com/"
        val choices = (1..3).map { direct.copy(url = base + it, bitrate = 96000 - it) }
        val io = Fixture(response("several", opus, *choices.toTypedArray()))
        io.probe = { if (it.url.encodedPath.endsWith("/3")) 206 else 410 }
        val provider = object : PoTokenProvider {
            override suspend fun getPlayerPoToken(videoId: String) = "fixture"
            override suspend fun getStreamingPoToken(videoId: String): String = error("wrong token host")
        }
        assertEquals(choices.last(), io.resolve("several", provider = provider).getOrThrow().format)
        assertEquals(4, io.probes.size)
    }

    @Test fun denyForeignTrackEvenWithSameItagAndNoDubFlag() = runBlocking {
        val original = Format.AudioTrack("original", "original", null)
        val foreign = Format.AudioTrack("alternate", "other", null)
        val io = Fixture(response("multi", opus.copy(audioTrack = original)))
        io.guest = { response("multi", direct.copy(audioTrack = foreign)) }
        io.streams = listOf(opus.copy(audioTrack = foreign, url = direct.url),
            opus.copy(audioTrack = original, url = direct.url, contentLength = 22222))
        assertTrue(io.resolve("multi").isFailure)
        assertTrue(io.probes.isEmpty())
    }

    @Test fun embedRequiresPositivePermissionForThisSignedOnlyTrackAndRemainsAFailure() = runBlocking {
        val id = "sampleOnly0"
        val main = response(id, opus)
        val approved = main.copy(playabilityStatus = PlayerResponse.PlayabilityStatus("OK", null, true))
        assertFalse(main.canOfferTvEmbed(id))
        assertFalse(approved.canOfferTvEmbed("otherTrack0"))
        assertFalse(approved.copy(playabilityStatus = PlayerResponse.PlayabilityStatus("OK", null, false)).canOfferTvEmbed(id))
        assertFalse(approved.copy(playabilityStatus = PlayerResponse.PlayabilityStatus("LOGIN_REQUIRED", null, true)).canOfferTvEmbed(id))
        assertFalse(approved.copy(streamingData = response(id, opus, direct).streamingData).canOfferTvEmbed(id))
        val io = Fixture(approved)
        val failure = io.resolve(id).exceptionOrNull() ?: error("No readable URL expected")
        assertEquals(id, Exception(failure).tvSignedAudioId())
        assertTrue(io.probes.isEmpty())
        io.guest = { response(id, direct) }
        assertEquals(direct, io.resolve(id).getOrThrow().format)
    }

    @Test fun deniedOrMismatchedItemsNeverReachRecoveryOrProbe() = runBlocking {
        val ok = response("d", direct)
        for (main in listOf(ok.copy(playabilityStatus = PlayerResponse.PlayabilityStatus("LOGIN_REQUIRED", null)),
            ok.copy(playabilityStatus = PlayerResponse.PlayabilityStatus("UNPLAYABLE", null)), response("wrong", direct))) {
            val io = Fixture(main)
            assertTrue(io.resolve("d").isFailure)
            assertEquals(1, io.calls.size)
            assertTrue(io.probes.isEmpty() && io.lookups.isEmpty())
        }
        val io = Fixture(response("d", opus))
        io.guest = { response("other", direct) }
        assertTrue(io.resolve("d").isFailure)
        assertTrue(io.probes.isEmpty())
    }

    @Test fun deadlineStopsBlockedProbeAndNextInvocationCanRetry() = runBlocking {
        val io = Fixture(response("e", direct))
        io.probe = { awaitCancellation() }
        assertTrue(io.resolve("e", timeout = 250L).exceptionOrNull() is SocketTimeoutException)
        assertEquals(1, io.probes.size)
        io.probe = { 410 }
        assertTrue(io.resolve("e").isFailure)
        assertEquals(2, io.probes.size)
        io.probe = { 206 }
        assertEquals("e", io.resolve("e").getOrThrow().videoDetails?.videoId)
        assertTrue(io.calls.all { it.id == "e" })
    }

    @Test fun autoUsesConfirmedDirectInTheSameResponseBeforeSlowScript() = runBlocking {
        for (album in 1..6) for (n in listOf(1, 8)) {
            val id = "album-$album-item-$n"
            val original = Format.AudioTrack("album", "track-$album", null)
            val signed = opus.copy(audioTrack = original)
            val raw = direct.copy(audioTrack = if (n == 1) original else original.copy(isAutoDubbed = false))
            val io = Fixture(response(id, signed,
                raw.copy(url = "https://fixture.invalid/dub", audioTrack = original.copy(isAutoDubbed = true)),
                raw.copy(url = "https://fixture.invalid/other", audioTrack = original.copy(id = "other")), raw))
            io.parser = { awaitCancellation() }
            val data = io.resolve(id, AudioQuality.AUTO, timeout = 1200L).getOrThrow()
            assertEquals(id, data.videoDetails?.videoId)
            assertEquals(raw, data.format)
            assertTrue(io.parses.isEmpty() && io.lookups.isEmpty())
            assertEquals(listOf("/aac", "/aac"), io.probes.map { it.url.encodedPath })
        }
    }

    @Test fun autoKeepsSignedChoiceOnceOnlyAfterOrdinaryDirectExpiry() = runBlocking {
        val io = Fixture(response("auto", opus, direct))
        io.probe = { if (it.url.encodedPath == "/aac") 410 else 206 }
        io.parser = { "https://fixture.invalid/high" }
        assertEquals(opus, io.resolve("auto", AudioQuality.AUTO).getOrThrow().format)
        assertEquals(listOf("auto"), io.parses)
        assertEquals(listOf("/aac", "/high", "/high"), io.probes.map { it.url.encodedPath })
    }

    @Test fun autoNeverTriesSignedChoiceAfterDirectRefusal() = runBlocking {
        for (code in listOf(401, 403, 429, 451)) for (deep in listOf(false, true)) {
            val io = Fixture(response("deny", opus, direct))
            io.probe = { if (deep && it.header("Range") == "bytes=0-0") 206 else code }
            assertTrue(io.resolve("deny", AudioQuality.AUTO).exceptionOrNull() is TvAudioDenied)
            assertTrue(io.parses.isEmpty() && io.lookups.isEmpty())
            assertEquals(if (deep) 2 else 1, io.probes.size)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
        }
    }

    @Test fun changingTracksCancelsOldParserWithoutProbingOrRetryingIt() = runBlocking {
        val io = Fixture(response("old", opus))
        val started = CompletableDeferred<Unit>()
        io.parser = { started.complete(Unit); awaitCancellation() }
        val old = async { io.resolve("old") }
        withTimeout(2000L) { started.await() }
        old.cancelAndJoin()
        assertTrue(old.isCancelled && io.probes.isEmpty() && io.lookups.isEmpty())
        io.main = response("new", direct)
        assertEquals("new", io.resolve("new").getOrThrow().videoDetails?.videoId)
    }

    // TV-008 R15 projector run: the signed-in main response was OK for the requested
    // song, then a guest answered first with an explicit refusal and nothing was probed.
    private val visionos = with(YouTubeClient) { VISIONOS }
    private val androidVr = with(YouTubeClient) { ANDROID_VR_NO_AUTH }
    private val guestDirect = direct.copy(url = "https://fixture.googlevideo.com/guest")

    private fun refused(id: String, status: String) = response(id, guestDirect)
        .copy(playabilityStatus = PlayerResponse.PlayabilityStatus(status, "private guest reason"))

    @Test fun approvedMainDirectOriginalIsProbedBeforeAGuestCanRefuseIt() = runBlocking {
        for (status in listOf("UNPLAYABLE", "LOGIN_REQUIRED", "AGE_CHECK_REQUIRED", "CONTENT_CHECK_REQUIRED"))
            for (firstReadableGuest in listOf(visionos, androidVr)) {
                val id = "main-first"
                val io = Fixture(response(id, direct))
                io.guest = { if (it == firstReadableGuest) refused(id, status) else null }
                val played = io.resolve(id).getOrThrow()
                assertEquals(direct, played.format)
                assertEquals(WEB_REMIX.clientName, played.streamClient)
                assertEquals(id, played.videoDetails?.videoId)
                assertEquals(listOf(Attempt(id, WEB_REMIX, true, null)), io.calls)
                assertEquals(listOf("/aac", "/aac"), io.probes.map { it.url.encodedPath })
                assertTrue(io.parses.isEmpty() && io.lookups.isEmpty())
            }
    }

    @Test fun mainFirstKeepsTheSelectedQuality() = runBlocking {
        val id = "main-quality"
        val webm = direct.copy(itag = 251, mimeType = "audio/webm", bitrate = 160000,
            url = "https://fixture.googlevideo.com/webm", contentLength = 5000000L)
        for ((quality, metered, expected) in listOf(
            Triple(AudioQuality.HIGH, false, webm), Triple(AudioQuality.LOW, false, direct),
            Triple(AudioQuality.AUTO, true, direct), Triple(AudioQuality.AUTO, false, webm),
        )) {
            val io = Fixture(response(id, direct, webm))
            io.guest = { refused(id, "UNPLAYABLE") }
            assertEquals(expected, io.resolve(id, quality, metered).getOrThrow().format)
            assertEquals(1, io.calls.size)
        }
    }

    @Test fun mainFirstStillStopsAtTheFirstExplicitRefusalAndNeverAsksAgain() = runBlocking {
        val id = "main-gated"
        // A gated, expired or silent main URL is not a refusal: the guests keep their turn,
        // and the first guest refusal ends the resolution without going back to any client.
        for (probe in listOf<suspend (Request) -> Int>({ 404 }, { 410 }, { awaitCancellation() })) {
            val io = Fixture(response(id, direct))
            io.probe = probe
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            val failure = io.resolve(id).exceptionOrNull()
            assertEquals(TvAudioDenied.Reason.UNPLAYABLE, (failure as TvAudioDenied).reason)
            assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
            assertEquals(1, io.probes.size)
        }
        // A refusal or a limit on the main URL itself stops before any guest is asked,
        // even one that would have served the song.
        for ((code, reason) in listOf(401 to TvAudioDenied.Reason.ALTERNATE, 403 to TvAudioDenied.Reason.ALTERNATE,
            451 to TvAudioDenied.Reason.ALTERNATE, 429 to TvAudioDenied.Reason.LIMIT)) {
            val io = Fixture(response(id, direct))
            io.probe = { if (it.url.encodedPath == "/aac") code else 206 }
            io.guest = { response(id, guestDirect) }
            val failure = io.resolve(id).exceptionOrNull()
            assertEquals(reason, (failure as TvAudioDenied).reason)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertEquals(1, io.probes.size)
        }
    }

    @Test fun mainWithoutAnApprovedDirectOriginalKeepsTheGuestOrderAndItsRefusal() = runBlocking {
        val id = "no-direct-main"
        val track = Format.AudioTrack("track", "one", null)
        for (main in listOf(
            response(id, direct.copy(audioTrack = track.copy(isAutoDubbed = true))),
            response(id, direct.copy(audioTrack = track.copy(isAutoDubbed = false))),
            response(id, direct.copy(url = "http://fixture.invalid/insecure")),
            response(id),
        )) {
            val io = Fixture(main)
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            val failure = io.resolve(id).exceptionOrNull()
            assertEquals(TvAudioDenied.Reason.UNPLAYABLE, (failure as TvAudioDenied).reason)
            assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
            assertTrue(io.probes.isEmpty() && io.parses.isEmpty() && io.lookups.isEmpty())
        }
        val wrongSong = Fixture(response("another-song", direct))
        wrongSong.guest = { response(id, guestDirect) }
        assertEquals(TvAudioDenied.Reason.MAIN_ID, (wrongSong.resolve(id).exceptionOrNull() as TvAudioDenied).reason)
        assertEquals(1, wrongSong.calls.size)
        assertTrue(wrongSong.probes.isEmpty())
    }

    @Test fun cancelOrDeadlineDuringTheMainProbeAsksNoGuest() = runBlocking {
        val id = "main-cancel"
        val io = Fixture(response(id, direct))
        val probing = CompletableDeferred<Unit>()
        io.probe = { probing.complete(Unit); awaitCancellation() }
        io.guest = { response(id, guestDirect) }
        val job = launch { io.resolve(id) }
        withTimeout(3000L) { probing.await() }
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })

        val late = Fixture(response(id, direct))
        late.probe = { awaitCancellation() }
        late.guest = { response(id, guestDirect) }
        assertTrue(late.resolve(id, timeout = 300L).exceptionOrNull() is SocketTimeoutException)
        assertEquals(listOf(WEB_REMIX), late.calls.map { it.client })
    }

    @Test fun approvedDirectMainStillLeadsAfterItsOwnStreamFailed() = runBlocking {
        // An ordinary mid-play error re-resolves the song after forceRefreshForVideo. A guest
        // that refuses must not get the first word because the main stream was the one that failed.
        val id = "main-failed-midplay"
        val io = Fixture(response(id, direct))
        io.guest = { refused(id, "UNPLAYABLE") }
        assertEquals(WEB_REMIX.clientName, io.resolve(id).getOrThrow().streamClient)
        YTPlayerUtils.forceRefreshForVideo(id)
        io.calls.clear()
        assertEquals(WEB_REMIX.clientName, io.resolve(id).getOrThrow().streamClient)
        assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
    }

    @Test fun otherRecentlyFailedSourcesStillMoveLast() = runBlocking {
        // A guest that just failed goes behind the other guests.
        val guestId = "guest-failed"
        val guest = Fixture(response(guestId, opus))
        guest.guest = { if (it == visionos || it == androidVr) response(guestId, guestDirect) else null }
        assertEquals(visionos.clientName, guest.resolve(guestId).getOrThrow().streamClient)
        YTPlayerUtils.forceRefreshForVideo(guestId)
        guest.calls.clear()
        assertEquals(androidVr.clientName, guest.resolve(guestId).getOrThrow().streamClient)
        assertEquals(listOf(WEB_REMIX, androidVr), guest.calls.map { it.client })
    }

    @Test fun signedOutMainKeepsTheGuestOrder() = runBlocking {
        val id = "signed-out"
        val io = Fixture(response(id, direct))
        io.signedIn = false
        io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
        assertEquals(TvAudioDenied.Reason.UNPLAYABLE, (io.resolve(id).exceptionOrNull() as TvAudioDenied).reason)
        assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
        assertTrue(io.probes.isEmpty())
    }

    // TV-008 field log 14:15: main OK for the requested song, every original track signed,
    // direct 0, and the first guest answered UNPLAYABLE before the main track had its turn.
    private val signedUrl = "https://fixture.googlevideo.com/signed"
    private val refusalStatuses = listOf(
        "UNPLAYABLE" to TvAudioDenied.Reason.UNPLAYABLE,
        "LOGIN_REQUIRED" to TvAudioDenied.Reason.LOGIN_REQUIRED,
        "AGE_CHECK_REQUIRED" to TvAudioDenied.Reason.AGE_CHECK_REQUIRED,
        "CONTENT_CHECK_REQUIRED" to TvAudioDenied.Reason.CONTENT_CHECK_REQUIRED,
    )

    @Test fun approvedSignedMainOriginalIsResolvedAndProbedBeforeAGuestCanRefuseIt() = runBlocking {
        for ((status, _) in refusalStatuses) for (refuser in listOf(visionos, androidVr)) {
            val id = "signed-first"
            val io = Fixture(response(id, opus))
            io.parser = { signedUrl }
            io.guest = { if (it == refuser) refused(id, status) else null }
            val played = io.resolve(id).getOrThrow()
            assertEquals(opus, played.format)
            assertEquals(WEB_REMIX.clientName, played.streamClient)
            assertEquals(id, played.videoDetails?.videoId)
            assertEquals(listOf(Attempt(id, WEB_REMIX, true, null)), io.calls)
            assertEquals(listOf(id), io.parses)
            assertEquals(listOf("/signed", "/signed"), io.probes.map { it.url.encodedPath })
            assertTrue(io.lookups.isEmpty())
        }
    }

    @Test fun signedMainLookupThatFailsWithoutARefusalKeepsTheGuestOrder() = runBlocking {
        val id = "signed-lookup-fails"
        val note = TvLookupNote(TvLookupNote.Phase.SIGNATURE, TvLookupNote.Problem.NETWORK, TvLookupNote.Wire.IO_ERROR)
        val failures = listOf<suspend () -> String?>(
            { null },
            { "http://fixture.invalid/insecure" },
            { throw TvLookupParseFailure() },
            { throw TvLookupIo(note) },
            { awaitCancellation() },
        )
        for (lookup in failures) {
            val serves = Fixture(response(id, opus))
            serves.parser = lookup
            serves.guest = { if (it == visionos) response(id, guestDirect) else null }
            val played = serves.resolve(id, timeout = 15000L).getOrThrow()
            assertEquals(guestDirect, played.format)
            assertEquals(visionos.clientName, played.streamClient)
            assertEquals(listOf(WEB_REMIX, visionos), serves.calls.map { it.client })
            assertTrue(serves.lookups.isEmpty())

            val refuses = Fixture(response(id, opus))
            refuses.parser = lookup
            refuses.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else response(id, guestDirect) }
            val failure = refuses.resolve(id, timeout = 15000L).exceptionOrNull()
            assertEquals(TvAudioDenied.Reason.UNPLAYABLE, (failure as TvAudioDenied).reason)
            assertEquals(listOf(WEB_REMIX, visionos), refuses.calls.map { it.client })
            assertEquals(listOf(id), refuses.parses)
            assertTrue(refuses.probes.isEmpty() && refuses.lookups.isEmpty())
        }
    }

    private fun closedLookupLine(): Regex {
        fun <E : Enum<E>> Class<E>.names() = enumConstants.joinToString("|") { it.name }
        return Regex("LOOKUP src=[A-Z_]+ result=(PARSE|IO) phase=(${TvLookupNote.Phase::class.java.names()}) " +
            "cause=(${TvLookupNote.Cause::class.java.names()}) repeat=(true|false) wire=(${TvLookupNote.Wire::class.java.names()})" +
            "( problem=(${TvLookupNote.Problem::class.java.names()}))?")
    }

    // The King Crimson shape: the signed main cannot be read, the next client plays.
    private suspend fun lookupLineAfter(failure: suspend () -> String?): String {
        val id = "signed-lookup-line"
        val io = Fixture(response(id, opus))
        io.parser = failure
        io.guest = { if (it == visionos) response(id, guestDirect) else null }
        var played: YTPlayerUtils.PlaybackData? = null
        val lines = io.diagnose(id) { played = resolve(id, timeout = 15000L).getOrThrow() }
        assertEquals(guestDirect, played!!.format)
        assertEquals(visionos.clientName, played!!.streamClient)
        assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
        val lookup = lines.filter { it.startsWith("LOOKUP") }
        assertEquals(lines.joinToString("\n"), 1, lookup.size)
        assertTrue(lookup.single(), closedLookupLine().matches(lookup.single()))
        return lookup.single()
    }

    @Test fun parseLookupLineCarriesPhaseCauseRepeatAndWire() = runBlocking {
        val note = TvLookupNote(TvLookupNote.Phase.SIGNATURE, TvLookupNote.Problem.PARSE, TvLookupNote.Wire.UNSEEN,
            TvLookupNote.Cause.SIG_PATTERN, repeat = true)
        assertEquals("LOOKUP src=MAIN result=PARSE phase=SIGNATURE cause=SIG_PATTERN repeat=true wire=UNSEEN",
            lookupLineAfter { throw TvLookupParseFailure(note) })
    }

    @Test fun engineLookupLineNamesTheCauseAndStillContinues() = runBlocking {
        val note = TvLookupNote(TvLookupNote.Phase.SIGNATURE, TvLookupNote.Problem.PARSE, TvLookupNote.Wire.HTTP_OK,
            TvLookupNote.Cause.ENGINE)
        assertEquals("LOOKUP src=MAIN result=PARSE phase=SIGNATURE cause=ENGINE repeat=false wire=HTTP_OK",
            lookupLineAfter { throw TvLookupParseFailure(note) })
    }

    @Test fun ioLookupLineAddsTheProblem() = runBlocking {
        val note = TvLookupNote(TvLookupNote.Phase.THROTTLE, TvLookupNote.Problem.NETWORK, TvLookupNote.Wire.IO_ERROR)
        assertEquals("LOOKUP src=MAIN result=IO phase=THROTTLE cause=OTHER repeat=false wire=IO_ERROR problem=NETWORK",
            lookupLineAfter { throw TvLookupIo(note) })
    }

    @Test fun signedMainUrlRefusalOrLimitStopsBeforeAnyGuestIsAsked() = runBlocking {
        val id = "signed-gated"
        for (code in listOf(401, 403, 451)) for (deep in listOf(false, true)) {
            val io = Fixture(response(id, opus))
            io.parser = { signedUrl }
            io.probe = { if (deep && it.header("Range") == "bytes=0-0") 206 else code }
            io.guest = { response(id, guestDirect) }
            val failure = io.resolve(id).exceptionOrNull()?.tvSignedAudioFailure() ?: error("Expected a signed stop")
            assertEquals(TvBackup.DENIED, failure.backup)
            assertFalse(failure.offerEmbed)
            assertTrue(failure.message!!.contains(if (deep) "ALTERNATE_PROBE_RANGE" else "ALTERNATE_PROBE_START"))
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertEquals(if (deep) 2 else 1, io.probes.size)
            assertTrue(io.lookups.isEmpty())
        }
        for (deep in listOf(false, true)) {
            val io = Fixture(response(id, opus))
            io.parser = { signedUrl }
            io.probe = { if (deep && it.header("Range") == "bytes=0-0") 206 else 429 }
            io.guest = { response(id, guestDirect) }
            val failure = io.resolve(id).exceptionOrNull()
            assertEquals(TvAudioDenied.Reason.LIMIT, (failure as TvAudioDenied).reason)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertEquals(if (deep) 2 else 1, io.probes.size)
        }
    }

    @Test fun signedMainUrlThatIsGatedOrSilentIsNotARefusalAndTheFirstGuestRefusalStops() = runBlocking {
        val id = "signed-silent"
        for (probe in listOf<suspend (Request) -> Int>({ 404 }, { 410 }, { awaitCancellation() })) {
            val io = Fixture(response(id, opus))
            io.parser = { signedUrl }
            io.probe = probe
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            val failure = io.resolve(id).exceptionOrNull()
            assertEquals(TvAudioDenied.Reason.UNPLAYABLE, (failure as TvAudioDenied).reason)
            assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
            assertEquals(listOf(id), io.parses)
            assertEquals(1, io.probes.size)
        }
    }

    @Test fun signedOutSignedMainKeepsTheGuestOrder() = runBlocking {
        val id = "signed-signed-out"
        val io = Fixture(response(id, opus))
        io.signedIn = false
        io.parser = { signedUrl }
        io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
        assertEquals(TvAudioDenied.Reason.UNPLAYABLE, (io.resolve(id).exceptionOrNull() as TvAudioDenied).reason)
        assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
        assertTrue(io.probes.isEmpty() && io.parses.isEmpty())
    }

    @Test fun signedMainWithoutAnApprovedOriginalNeverLeadsOrParses() = runBlocking {
        val id = "signed-unapproved"
        val track = Format.AudioTrack("track", "one", null)
        for (main in listOf(
            response(id, opus.copy(audioTrack = track.copy(isAutoDubbed = true))),
            response(id, opus.copy(audioTrack = track.copy(isAutoDubbed = false))),
        )) {
            val io = Fixture(main)
            io.parser = { signedUrl }
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            val failure = io.resolve(id).exceptionOrNull()
            assertEquals(TvAudioDenied.Reason.UNPLAYABLE, (failure as TvAudioDenied).reason)
            assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
            assertTrue(io.probes.isEmpty() && io.parses.isEmpty() && io.lookups.isEmpty())
        }
        val wrongSong = Fixture(response("another-song", opus))
        wrongSong.parser = { signedUrl }
        wrongSong.guest = { response(id, guestDirect) }
        assertEquals(TvAudioDenied.Reason.MAIN_ID, (wrongSong.resolve(id).exceptionOrNull() as TvAudioDenied).reason)
        assertEquals(1, wrongSong.calls.size)
        assertTrue(wrongSong.probes.isEmpty() && wrongSong.parses.isEmpty())
        for ((status, reason) in refusalStatuses) {
            val io = Fixture(response(id, opus).copy(playabilityStatus = PlayerResponse.PlayabilityStatus(status, "private reason")))
            io.parser = { signedUrl }
            io.guest = { response(id, guestDirect) }
            assertEquals(reason, (io.resolve(id).exceptionOrNull() as TvAudioDenied).reason)
            assertEquals(1, io.calls.size)
            assertTrue(io.probes.isEmpty() && io.parses.isEmpty() && io.lookups.isEmpty())
        }
    }

    // TV-008 field log 14:22: the main response itself was UNPLAYABLE and carried no streaming data.
    @Test fun mainRefusalWithoutStreamingDataStopsBeforeAnyGuestOrLookup() = runBlocking {
        for ((status, reason) in refusalStatuses) {
            val id = "main-refused-no-data"
            val io = Fixture(response(id).copy(
                playabilityStatus = PlayerResponse.PlayabilityStatus(status, "private upstream reason"),
                streamingData = null))
            io.parser = { signedUrl }
            io.guest = { response(id, guestDirect) }
            val failure = io.resolve(id).exceptionOrNull()
            assertEquals(reason, (failure as TvAudioDenied).reason)
            assertFalse(failure.message.orEmpty().contains("private upstream reason"))
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertTrue(io.probes.isEmpty() && io.parses.isEmpty() && io.lookups.isEmpty())
        }
    }

    @Test fun signedMainLeadsWithTheSelectedQuality() = runBlocking {
        val id = "signed-quality"
        val aac = opus.copy(itag = 140, mimeType = "audio/mp4", bitrate = 96000, contentLength = 4000000L)
        for ((quality, metered, expected) in listOf(
            Triple(AudioQuality.HIGH, false, opus), Triple(AudioQuality.LOW, false, aac),
            Triple(AudioQuality.AUTO, true, aac), Triple(AudioQuality.AUTO, false, opus),
        )) {
            val io = Fixture(response(id, aac, opus))
            io.parser = { signedUrl }
            io.guest = { refused(id, "UNPLAYABLE") }
            val played = io.resolve(id, quality, metered).getOrThrow()
            assertEquals(expected, played.format)
            assertEquals(WEB_REMIX.clientName, played.streamClient)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertEquals(listOf(id), io.parses)
            assertEquals(listOf("bytes=0-0", "bytes=${expected.contentLength!! / 2}-${expected.contentLength!! / 2}"),
                io.probes.map { it.header("Range") })
        }
    }

    @Test fun approvedSignedMainStillLeadsAfterItsOwnStreamFailed() = runBlocking {
        val id = "signed-main-failed-midplay"
        val io = Fixture(response(id, opus))
        io.parser = { signedUrl }
        io.guest = { refused(id, "UNPLAYABLE") }
        assertEquals(WEB_REMIX.clientName, io.resolve(id).getOrThrow().streamClient)
        YTPlayerUtils.forceRefreshForVideo(id)
        io.calls.clear()
        assertEquals(WEB_REMIX.clientName, io.resolve(id).getOrThrow().streamClient)
        assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
    }

    // Adopted from review round 1 (F3). A main that does not lead and just failed goes last;
    // a guest that just failed stays behind a leading main.
    @Test fun recentlyFailedMainThatDoesNotLeadStillMovesLastAndFailedGuestsStayLast() = runBlocking {
        val id = "main-last-after-failure"
        val io = Fixture(response(id, opus))
        io.signedIn = false
        io.parser = { signedUrl }
        assertEquals(WEB_REMIX.clientName, io.resolve(id).getOrThrow().streamClient)
        YTPlayerUtils.forceRefreshForVideo(id)
        io.calls.clear(); io.parses.clear()
        io.guest = { if (it == ANDROID) response(id, guestDirect) else null }
        assertInOrder(listOf("MAIN_AUDIO audio=1 original=1 direct=0 signed=1 pick=SIGNED alt=0 order=MAIN_LAST",
            "SELECTED src=ANDROID"), io.diagnose(id))
        assertTrue(io.parses.isEmpty())
        assertEquals(7, io.calls.size)

        val leadId = "lead-after-guest-failure"
        val lead = Fixture(response(leadId, opus))
        lead.parser = { signedUrl }
        lead.probe = { if (it.url.encodedPath == "/signed") 404 else 206 }
        lead.guest = { if (it == visionos || it == androidVr) response(leadId, guestDirect) else null }
        assertEquals(visionos.clientName, lead.resolve(leadId).getOrThrow().streamClient)
        YTPlayerUtils.forceRefreshForVideo(leadId)
        lead.calls.clear(); lead.parses.clear(); lead.probes.clear()
        assertEquals(androidVr.clientName, lead.resolve(leadId).getOrThrow().streamClient)
        assertEquals(listOf(WEB_REMIX, androidVr), lead.calls.map { it.client })
        assertEquals(listOf(leadId), lead.parses)
        assertEquals("/signed", lead.probes.first().url.encodedPath)
    }

    // Adopted from review round 1 (H3). Shapes that cannot be signed or served, and a non-OK main,
    // never take the first turn. A legacy cipher-only shape is logged MAIN_FIRST but costs no request.
    @Test fun shapesThatCannotBeSignedOrServedDoNotTakeTheFirstTurn() = runBlocking {
        val id = "unsignable-main"
        for (main in listOf(
            response(id, opus.copy(signatureCipher = null)),
            response(id, opus.copy(url = "http://fixture.invalid/insecure")),
            response(id, opus).copy(playabilityStatus = PlayerResponse.PlayabilityStatus("ERROR", "private reason")),
        )) {
            val io = Fixture(main)
            io.parser = { signedUrl }
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            val failure = io.resolve(id).exceptionOrNull()
            assertEquals(TvAudioDenied.Reason.UNPLAYABLE, (failure as TvAudioDenied).reason)
            assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
            assertTrue(io.probes.isEmpty() && io.parses.isEmpty() && io.lookups.isEmpty())
        }
        val legacy = Fixture(response(id, opus.copy(signatureCipher = null, cipher = "fixture")))
        legacy.parser = { signedUrl }
        legacy.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
        assertInOrder(listOf("MAIN_AUDIO audio=1 original=1 direct=0 signed=1 pick=SIGNED alt=0 order=MAIN_FIRST",
            "SIGNED_MISSING src=MAIN", "UNPLAYABLE src=VISION"), legacy.diagnose(id))
        assertEquals(listOf(WEB_REMIX, visionos), legacy.calls.map { it.client })
        assertTrue(legacy.parses.isEmpty() && legacy.probes.isEmpty())
    }

    // ---- Review round 1 probes at 57e0cd0 kept as tests, with the round 2 cases around them. ----

    // The production lookup classifier (TvLookup is internal to innertube), reached by reflection, so the
    // thrown object is exactly what NewPipeDownloaderImpl produces for this HTTP answer. Null when it accepts.
    // The downloader also says whether the answer came through a redirect; null leaves that to the default.
    private fun lookupVerdict(
        code: Int, scriptBody: String? = null, html: Boolean = false, redirected: Boolean? = null,
    ): TvStreamDenied? {
        val type = Class.forName("com.auramusic.innertube.TvLookup")
        val lookup = type.getConstructor(TvLookupNote.Phase::class.java).newInstance(TvLookupNote.Phase.SIGNATURE)
        val int = Int::class.javaPrimitiveType
        val flag = Boolean::class.javaPrimitiveType
        val thrown = runCatching {
            type.getMethod("response", int).invoke(lookup, code)
            if (scriptBody != null && redirected == null)
                type.getMethod("checkScript", int, String::class.java, flag).invoke(lookup, code, scriptBody, html)
            else if (scriptBody != null)
                type.getMethod("checkScript", int, String::class.java, flag, flag).invoke(lookup, code, scriptBody, html, redirected)
        }.exceptionOrNull() ?: return null
        return (thrown as? java.lang.reflect.InvocationTargetException)?.targetException as? TvStreamDenied
            ?: throw thrown
    }

    private fun lookupRefusal(code: Int, scriptBody: String? = null, html: Boolean = false, redirected: Boolean? = null) =
        lookupVerdict(code, scriptBody, html, redirected) ?: error("TvLookup did not refuse code=$code")

    // review F1
    // A player script that is missing or met a server error says nothing about the song. The signed main's
    // leading turn ends there and the guest that served the song before that turn existed still plays it.
    @Test fun ordinaryScriptFetchFailureOnTheLeadingSignedMainKeepsTheWorkingGuest() = runBlocking {
        val id = "review-script"
        val notFoundPage = "<html><title>Error 404 (Not Found)</title></html>"
        val outcomes = mutableListOf<String>()
        for ((code, body, html) in listOf(
            Triple(503, "busy", false), Triple(404, "gone", false), Triple(404, notFoundPage, true),
            Triple(410, "gone", false), Triple(500, "", false), Triple(502, "", false),
        )) {
            val failure = lookupRefusal(code, body, html)
            assertNotNull(failure.note)
            val io = Fixture(response(id, opus))
            io.parser = { throw failure }
            io.guest = { if (it == visionos) response(id, guestDirect) else null }
            val result = io.resolve(id)
            val outcome = result.fold({ it.streamClient }, { (it as? TvAudioDenied)?.reason?.name ?: it.toString() })
            outcomes += "http=$code html=$html -> $outcome calls=${io.calls.map { it.client.clientName }}"
        }
        assertEquals(listOf(
            "http=503 html=false -> VISIONOS calls=[WEB_REMIX, VISIONOS]",
            "http=404 html=false -> VISIONOS calls=[WEB_REMIX, VISIONOS]",
            "http=404 html=true -> VISIONOS calls=[WEB_REMIX, VISIONOS]",
            "http=410 html=false -> VISIONOS calls=[WEB_REMIX, VISIONOS]",
            "http=500 html=false -> VISIONOS calls=[WEB_REMIX, VISIONOS]",
            "http=502 html=false -> VISIONOS calls=[WEB_REMIX, VISIONOS]",
        ), outcomes)

        // The same through the downloader's own entry point, which states that no redirect was followed.
        for ((code, body) in listOf(503 to "busy", 404 to "gone")) {
            val failure = lookupRefusal(code, body, redirected = false)
            val io = Fixture(response(id, opus))
            io.parser = { throw failure }
            io.guest = { if (it == visionos) response(id, guestDirect) else null }
            assertEquals(visionos.clientName, io.resolve(id).getOrThrow().streamClient)
            assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
        }

        // The log names the lookup outcome and never calls it a refusal.
        for ((code, body, line) in listOf(
            Triple(503, "busy", "LOOKUP src=MAIN result=SCRIPT_SERVER"),
            Triple(404, "gone", "LOOKUP src=MAIN result=SCRIPT_MISSING"),
        )) {
            val failure = lookupRefusal(code, body)
            val io = Fixture(response(id, opus))
            io.parser = { throw failure }
            io.guest = { if (it == visionos) response(id, guestDirect) else null }
            val lines = io.diagnose(id)
            assertInOrder(listOf("CANDIDATE src=MAIN kind=PRIMARY url=SIGNED", line,
                "SOURCE src=VISION status=OK same=true", "SELECTED src=VISION"), lines)
            assertTrue(lines.none { it.startsWith("REFUSED") })
            // A turn that ended on its own is not reported as one that ran out of time.
            assertTrue(lines.none { it.startsWith("LEAD_TIMEOUT") })
        }
    }

    private class ScriptAnswer(val code: Int, val body: String, val html: Boolean = false, val redirected: Boolean? = null)

    // review F1, third row (it expected VISIONOS) and its neighbours. Deliberately kept as a stop: a 200 that is
    // a document or empty, a 5xx that is a document, any other status and any failure reached through a redirect
    // can be a consent, sign-in or block page, and nothing in the answer tells those apart from an outage.
    @Test fun scriptAnswerThatMayBeABlockPageStillStopsTheLeadingSignedMain() = runBlocking {
        val id = "review-script-page"
        for (answer in listOf(
            ScriptAnswer(200, "<html>portal</html>", html = true), ScriptAnswer(200, ""), ScriptAnswer(200, " \n"),
            ScriptAnswer(200, "  <!DOCTYPE html><title>Before you continue</title>"), ScriptAnswer(200, "var a=1;", html = true),
            ScriptAnswer(503, "<html>unusual traffic</html>", html = true), ScriptAnswer(503, "<html>unusual traffic</html>"),
            ScriptAnswer(500, "busy", html = true),
            ScriptAnswer(302, "moved"), ScriptAnswer(400, "bad"), ScriptAnswer(204, ""),
            ScriptAnswer(404, "gone", redirected = true), ScriptAnswer(410, "gone", redirected = true),
            ScriptAnswer(503, "busy", redirected = true), ScriptAnswer(500, "", redirected = true),
        )) {
            val failure = lookupRefusal(answer.code, answer.body, answer.html, answer.redirected)
            val io = Fixture(response(id, opus))
            io.parser = { throw failure }
            io.guest = { response(id, guestDirect) }
            val stop = io.resolve(id).exceptionOrNull()
            assertEquals("http=${answer.code} html=${answer.html} redirected=${answer.redirected}",
                TvAudioDenied.Reason.MAIN_LOOKUP, (stop as? TvAudioDenied)?.reason)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertTrue(io.probes.isEmpty() && io.lookups.isEmpty())
        }
        // A script is accepted, also behind a redirect, as it was before.
        assertNull(lookupVerdict(200, "var a=1;"))
        assertNull(lookupVerdict(200, "var a=1;", redirected = true))
    }

    // The F1 allowance belongs to the signed main's leading turn. The same answer on a guest's own lookup, on a
    // main reached in its ordinary slot, or on a main that leads because of a direct alternate keeps its stop.
    @Test fun ordinaryScriptFetchFailureOutsideTheSignedMainLeadKeepsItsStop() = runBlocking {
        val id = "review-script-elsewhere"
        for ((code, body) in listOf(404 to "gone", 503 to "busy")) {
            val failure = lookupRefusal(code, body)

            val guestLookup = Fixture(response(id, opus))
            val guestSigned = response(id, opus)
            guestLookup.guest = { if (it == visionos) guestSigned else response(id, guestDirect) }
            val transport = object : YTPlayerUtils.AudioTransport by guestLookup {
                override suspend fun signedUrl(format: Format, id: String, response: PlayerResponse): String? {
                    guestLookup.parses += id
                    if (response === guestSigned) throw failure
                    return null
                }
            }
            val guestStop = YTPlayerUtils.resolveAudio(id, null, AudioQuality.HIGH, { false }, null, transport, 5000L)
                .exceptionOrNull()
            assertEquals(TvAudioDenied.Reason.ALTERNATE, (guestStop as? TvAudioDenied)?.reason)
            assertEquals(listOf(WEB_REMIX, visionos), guestLookup.calls.map { it.client })
            assertEquals(listOf(id, id), guestLookup.parses)
            assertTrue(guestLookup.probes.isEmpty() && guestLookup.lookups.isEmpty())

            val thirdSlot = Fixture(response(id, opus))
            thirdSlot.signedIn = false
            thirdSlot.parser = { throw failure }
            thirdSlot.guest = { if (it == ANDROID) response(id, guestDirect) else null }
            assertEquals(TvAudioDenied.Reason.MAIN_LOOKUP, (thirdSlot.resolve(id).exceptionOrNull() as? TvAudioDenied)?.reason)
            assertEquals(listOf(WEB_REMIX, visionos, androidVr), thirdSlot.calls.map { it.client })
            assertTrue(thirdSlot.probes.isEmpty() && thirdSlot.lookups.isEmpty())

            val directLead = Fixture(response(id, opus, direct))
            directLead.parser = { throw failure }
            directLead.guest = { response(id, guestDirect) }
            assertEquals(TvAudioDenied.Reason.MAIN_LOOKUP, (directLead.resolve(id).exceptionOrNull() as? TvAudioDenied)?.reason)
            assertEquals(listOf(WEB_REMIX), directLead.calls.map { it.client })
            assertEquals(listOf(id), directLead.parses)
            assertTrue(directLead.probes.isEmpty() && directLead.lookups.isEmpty())
        }
    }

    // review H2 (reviewProbeRefusalsDuringTheSignedMainLookupOrAGuestLookupAskNobodyElse)
    // An explicit lookup refusal on the leading signed main, or on the first guest after it, asks nobody else.
    @Test fun refusalsDuringTheSignedMainLookupOrAGuestLookupAskNobodyElse() = runBlocking {
        val id = "review-lookup-refusal"
        for (code in listOf(401, 403, 429, 451)) {
            val io = Fixture(response(id, opus))
            val refusal = lookupRefusal(code)
            io.parser = { throw refusal }
            io.guest = { response(id, guestDirect) }
            val failure = io.resolve(id).exceptionOrNull()
            assertEquals(TvAudioDenied.Reason.MAIN_LOOKUP, (failure as TvAudioDenied).reason)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertTrue(io.probes.isEmpty() && io.lookups.isEmpty())
        }
        for (code in listOf(401, 403, 429, 451)) {
            val io = Fixture(response(id, opus))
            val refusal = lookupRefusal(code)
            val guestSigned = response(id, opus)
            io.guest = { if (it == visionos) guestSigned else response(id, guestDirect) }
            val transport = object : YTPlayerUtils.AudioTransport by io {
                override suspend fun signedUrl(format: Format, id: String, response: PlayerResponse): String? {
                    io.parses += id
                    if (response === guestSigned) throw refusal
                    return null
                }
            }
            val failure = YTPlayerUtils.resolveAudio(id, null, AudioQuality.HIGH, { false }, null, transport, 5000L)
                .exceptionOrNull()
            assertEquals(TvAudioDenied.Reason.ALTERNATE, (failure as TvAudioDenied).reason)
            assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
            assertEquals(listOf(id, id), io.parses)
            assertTrue(io.probes.isEmpty() && io.lookups.isEmpty())
        }
    }

    // review F2-A (reviewProbeSignedMainTurnMustNotPushAFormerlyPlayableGuestPastTheDeadline)
    // Production numbers: 30 s deadline, 4 s signature cap, 2.5 s probe cap. VISION's own path takes 24 s
    // (inside the innertube client's 60 s request timeout); before the signed-main turn it was asked first and played.
    @Test fun signedMainTurnMustNotPushAFormerlyPlayableGuestPastTheDeadline() = runBlocking {
        val id = "review-deadline"
        val io = Fixture(response(id, opus))
        io.parser = { delay(3_900); signedUrl }
        io.probe = { if (it.url.encodedPath == "/signed") awaitCancellation() else 206 }
        io.guest = { if (it == visionos) response(id, guestDirect) else null }
        val start = System.nanoTime()
        var visionAskedMs = -1L
        val slowVision = object : YTPlayerUtils.AudioTransport by io {
            override suspend fun player(id: String, playlist: String?, client: YouTubeClient, token: String?, login: Boolean): PlayerResponse? {
                if (client == visionos) {
                    visionAskedMs = (System.nanoTime() - start) / 1_000_000
                    delay(24_000)
                }
                return io.player(id, playlist, client, token, login)
            }
        }
        val result = YTPlayerUtils.resolveAudio(id, null, AudioQuality.HIGH, { false }, null, slowVision, 30_000L)
        assertTrue("got ${result.exceptionOrNull()}; VISION asked at $visionAskedMs ms, main parses=${io.parses.size}, " +
            "main probes=${io.probes.map { it.url.encodedPath }}", result.isSuccess)
        assertEquals(visionos.clientName, result.getOrThrow().streamClient)
    }

    // review F2-B (reviewProbeTheSignatureCapBoundsTheSignedMainTurnWithABlockingLookup)
    // Production signedUrl is runInterruptible(IO) { NewPipe }. Script parsing and a stalled socket read do not
    // stop on interrupt, so a cap that waits for the work only returns once it ends. Modelled as 6 s that ignore
    // the interrupt and then hand back a usable URL, which nobody may use any more.
    @Test fun signatureCapBoundsTheSignedMainTurnAndDropsTheLateResultOfABlockingLookup() = runBlocking {
        val id = "review-blocking-lookup"
        val io = Fixture(response(id, opus))
        val interrupted = java.util.concurrent.atomic.AtomicBoolean()
        val ended = CompletableDeferred<Unit>()
        io.parser = {
            runInterruptible(Dispatchers.IO) {
                val end = System.nanoTime() + 6_000_000_000L
                while (System.nanoTime() < end) try { Thread.sleep(20) } catch (_: InterruptedException) { interrupted.set(true) }
                ended.complete(Unit)
                signedUrl
            }
        }
        io.guest = { if (it == visionos) response(id, guestDirect) else null }
        var visionAt = 0L
        val timed = object : YTPlayerUtils.AudioTransport by io {
            override suspend fun player(id: String, playlist: String?, client: YouTubeClient, token: String?, login: Boolean): PlayerResponse? {
                if (client == visionos) visionAt = System.nanoTime()
                return io.player(id, playlist, client, token, login)
            }
        }
        val start = System.nanoTime()
        val played = YTPlayerUtils.resolveAudio(id, null, AudioQuality.HIGH, { false }, null, timed, 30_000L).getOrThrow()
        assertEquals(visionos.clientName, played.streamClient)
        val waitedMs = (visionAt - start) / 1_000_000
        assertTrue("the first guest waited $waitedMs ms behind the 4 s signature cap", waitedMs < 4_500)
        withTimeout(10_000L) { ended.await() }
        assertTrue("the abandoned lookup never saw an interrupt", interrupted.get())
        assertEquals(listOf(id), io.parses)
        assertEquals(listOf("/guest", "/guest"), io.probes.map { it.url.encodedPath })
    }

    private class StuckStreamingToken : PoTokenProvider {
        val asked = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        @Volatile var endedBy: Throwable? = null
        override suspend fun getPlayerPoToken(videoId: String): String? = null
        override suspend fun getStreamingPoToken(videoId: String): String? =
            try { asked.complete(Unit); awaitCancellation() }
            catch (e: CancellationException) { endedBy = e; throw e }
            finally { cancelled.complete(Unit) }

        // WebViewPoTokenProvider takes any TimeoutCancellationException for its own 12 s cap: it closes
        // its WebView and backs off for 60 s. A caller's budget or deadline must reach it as a plain stop.
        fun assertStoppedLikeATrackChange() = assertFalse(
            "the token call was stopped by ${endedBy?.javaClass?.simpleName}", endedBy is TimeoutCancellationException)
    }

    // review F2 (streaming token). The provider has its own 12 s cap and nothing bounded it inside main's turn.
    @Test fun stuckStreamingTokenCannotHoldTheSignedMainTurnPastItsBudget() = runBlocking {
        val id = "review-token-budget"
        val io = Fixture(response(id, opus))
        // The lookup runs apart from the resolver's own job and must still reach the diagnostics.
        var lookupSeesDiagnostics = false
        io.parser = {
            lookupSeesDiagnostics = currentCoroutineContext()[com.auramusic.innertube.PlayerObservation] != null
            signedUrl
        }
        io.guest = { if (it == visionos) response(id, guestDirect) else null }
        val stuck = StuckStreamingToken()
        var visionAt = 0L
        val timed = object : YTPlayerUtils.AudioTransport by io {
            override suspend fun player(id: String, playlist: String?, client: YouTubeClient, token: String?, login: Boolean): PlayerResponse? {
                if (client == visionos) visionAt = System.nanoTime()
                return io.player(id, playlist, client, token, login)
            }
        }
        val start = System.nanoTime()
        var result: Result<YTPlayerUtils.PlaybackData>? = null
        val lines = io.diagnose(id) {
            result = YTPlayerUtils.resolveAudio(id, null, AudioQuality.HIGH, { false }, stuck, timed, 15_000L)
        }
        assertTrue("got ${result?.exceptionOrNull()}; token asked=${stuck.asked.isCompleted}", result?.isSuccess == true)
        assertEquals(visionos.clientName, result!!.getOrThrow().streamClient)
        val waitedMs = (visionAt - start) / 1_000_000
        assertTrue("the first guest waited $waitedMs ms behind a stuck streaming token", waitedMs < 5_500)
        assertTrue(stuck.cancelled.isCompleted)
        stuck.assertStoppedLikeATrackChange()
        assertTrue(lookupSeesDiagnostics)
        assertEquals(listOf("/guest", "/guest"), io.probes.map { it.url.encodedPath })
        assertInOrder(listOf("CANDIDATE src=MAIN kind=PRIMARY url=SIGNED", "LEAD_TIMEOUT src=MAIN",
            "SOURCE src=VISION status=OK same=true", "SELECTED src=VISION"), lines)
    }

    // A signed URL that already carries its token is used as it is. A bare key counts as present,
    // as it does for the phone.
    @Test fun signedMainUrlThatAlreadyCarriesItsTokenAsksForNoSecondOne() = runBlocking {
        val id = "review-token-present"
        val provider = object : PoTokenProvider {
            override suspend fun getPlayerPoToken(videoId: String): String? = null
            override suspend fun getStreamingPoToken(videoId: String): String = error("asked for a second streaming token")
        }
        for (url in listOf("$signedUrl?pot=present", "$signedUrl?pot")) {
            val io = Fixture(response(id, opus))
            io.parser = { url }
            io.guest = { refused(id, "UNPLAYABLE") }
            val played = io.resolve(id, provider = provider).getOrThrow()
            assertEquals(WEB_REMIX.clientName, played.streamClient)
            assertEquals(url, played.streamUrl)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
        }
    }

    // review H1 (reviewProbeCancelOrDeadlineInsideTheSignedMainTurnAsksNoGuest)
    // Cancellation or the deadline inside the leading signed main's lookup or probe asks no guest.
    @Test fun cancelOrDeadlineInsideTheSignedMainTurnAsksNoGuest() = runBlocking {
        val id = "review-signed-cancel"
        for (inProbe in listOf(false, true)) {
            val io = Fixture(response(id, opus))
            val reached = CompletableDeferred<Unit>()
            io.parser = { if (inProbe) signedUrl else { reached.complete(Unit); awaitCancellation() } }
            io.probe = { reached.complete(Unit); awaitCancellation() }
            io.guest = { response(id, guestDirect) }
            val job = launch { io.resolve(id) }
            withTimeout(3000L) { reached.await() }
            job.cancelAndJoin()
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })

            val late = Fixture(response(id, opus))
            late.parser = { if (inProbe) signedUrl else awaitCancellation() }
            late.probe = { awaitCancellation() }
            late.guest = { response(id, guestDirect) }
            assertTrue(late.resolve(id, timeout = 300L).exceptionOrNull() is SocketTimeoutException)
            assertEquals(listOf(WEB_REMIX), late.calls.map { it.client })
            assertEquals(listOf(id), late.parses)
        }
    }

    // The same while the leading signed main waits for its streaming token: no guest, and nothing finishes later.
    @Test fun cancelOrDeadlineWhileTheSignedMainWaitsForItsStreamingTokenAsksNoGuest() = runBlocking {
        val id = "review-token-cancel"
        val io = Fixture(response(id, opus))
        io.parser = { signedUrl }
        io.guest = { response(id, guestDirect) }
        val token = StuckStreamingToken()
        val job = async { io.resolve(id, timeout = 30_000L, provider = token) }
        val waiting = withTimeoutOrNull(3000L) { token.asked.await() } != null
        assertTrue("the streaming token was never requested; resolution ended with " +
            (if (job.isCompleted) job.await().exceptionOrNull() else "nothing yet"), waiting)
        job.cancelAndJoin()
        assertTrue(job.isCancelled && token.cancelled.isCompleted)
        assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
        assertTrue(io.probes.isEmpty() && io.lookups.isEmpty())

        val late = Fixture(response(id, opus))
        late.parser = { signedUrl }
        late.guest = { response(id, guestDirect) }
        val lateToken = StuckStreamingToken()
        val timedOut = late.resolve(id, timeout = 300L, provider = lateToken).exceptionOrNull()
        assertTrue("got $timedOut", timedOut is SocketTimeoutException)
        assertTrue(lateToken.asked.isCompleted && lateToken.cancelled.isCompleted)
        lateToken.assertStoppedLikeATrackChange()
        assertEquals(listOf(WEB_REMIX), late.calls.map { it.client })
        assertTrue(late.probes.isEmpty() && late.lookups.isEmpty())
    }

    // A refusal that arrives inside the leading turn is still a refusal, however late in the turn: 3 s of
    // lookup, then the signed URL answers 403 after another 1.8 s.
    @Test fun refusalLateInTheSignedMainTurnStillStopsBeforeAnyGuest() = runBlocking {
        val id = "review-late-refusal"
        val io = Fixture(response(id, opus))
        io.parser = { delay(3_000); signedUrl }
        io.probe = { delay(1_800); 403 }
        io.guest = { response(id, guestDirect) }
        val start = System.nanoTime()
        val stop = io.resolve(id, timeout = 15_000L).exceptionOrNull()
        val tookMs = (System.nanoTime() - start) / 1_000_000
        val failure = stop?.tvSignedAudioFailure() ?: error("Expected a signed stop after $tookMs ms, got $stop")
        assertEquals(TvBackup.DENIED, failure.backup)
        assertFalse(failure.offerEmbed)
        assertTrue(failure.message!!.contains("ALTERNATE_PROBE_START"))
        assertTrue("the refusal arrived after $tookMs ms", tookMs >= 4_700)
        assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
        assertEquals(listOf("/signed"), io.probes.map { it.url.encodedPath })
        assertTrue(io.lookups.isEmpty())
    }

    private fun newLookup(): Pair<Class<*>, Any> {
        val type = Class.forName("com.auramusic.innertube.TvLookup")
        return type to type.getConstructor(TvLookupNote.Phase::class.java).newInstance(TvLookupNote.Phase.SIGNATURE)
    }

    private fun thrownBy(call: () -> Any?): Throwable? = runCatching(call).exceptionOrNull()
        ?.let { (it as? java.lang.reflect.InvocationTargetException)?.targetException ?: throw it }

    // F2(b). An abandoned lookup has its thread interrupted and must not start another request.
    @Test fun interruptedLookupStartsNoFurtherRequest() {
        val (type, lookup) = newLookup()
        val beforeRequest = type.getMethod("beforeRequest")
        assertNull(thrownBy { beforeRequest.invoke(lookup) })
        Thread.currentThread().interrupt()
        try {
            val thrown = thrownBy { beforeRequest.invoke(lookup) }
            assertTrue("an interrupted lookup was allowed another request: $thrown",
                thrown is java.io.InterruptedIOException && thrown !is SocketTimeoutException)
            assertTrue("the interrupt was swallowed", Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }

    // A latched refusal still wins over an interrupt, and an interrupt alone neither turns a finished lookup
    // into a failure nor changes how a failed one is reported.
    @Test fun interruptNeitherHidesALatchedRefusalNorChangesAFinishedLookup() {
        val (type, refusedLookup) = newLookup()
        val beforeRequest = type.getMethod("beforeRequest")
        val run = type.getMethod("run", kotlin.jvm.functions.Function0::class.java)
        val refusal = thrownBy { type.getMethod("response", Int::class.javaPrimitiveType).invoke(refusedLookup, 403) }
        assertTrue(refusal is TvStreamDenied)
        Thread.currentThread().interrupt()
        try {
            assertSame(refusal, thrownBy { beforeRequest.invoke(refusedLookup) })
            assertSame(refusal, thrownBy { run.invoke(refusedLookup, { "late" }) })
            val (_, lookup) = newLookup()
            assertEquals("done", run.invoke(lookup, { "done" }))
            assertTrue(thrownBy { run.invoke(lookup, { throw java.io.InterruptedIOException() }) } is TvLookupIo)
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }

    // The projector log may only carry enums, counts, booleans and HTTP categories.
    private val anonymousLine = Regex(
        """op=\d+ n=\d+ try=\d+ current=(true|false|null) unchanged=(true|false) stage=[A-Z0-9_]+( [a-zA-Z]+=[A-Za-z0-9_]+)*"""
    )

    private suspend fun Fixture.diagnose(
        id: String, window: TvEvidence.Window = TvEvidence.Window(1, Long.MAX_VALUE, id),
        baseline: TvEvidence.Baseline = TvEvidence.Baseline { 0L },
        run: suspend Fixture.() -> Unit = { resolve(id) },
    ): List<String> {
        val lines = mutableListOf<String>()
        val daily = TvEvidence.Daily(id, 1, window, { window }, baseline) { lines += it }
        withContext(daily) { run() }
        lines.forEach { line ->
            assertTrue(line, anonymousLine.matches(line))
            for (secret in listOf(id, "fixture", "googlevideo", "private", "Song", "channel"))
                assertFalse(line, line.contains(secret))
        }
        return lines.map { it.substringAfter(" stage=") }
    }

    private fun assertInOrder(expected: List<String>, actual: List<String>) {
        var at = 0
        for (line in expected) {
            val found = actual.drop(at).indexOfFirst { it.startsWith(line) }
            assertTrue("missing in order: $line\n${actual.joinToString("\n")}", found >= 0)
            at += found + 1
        }
    }

    @Test fun dailyDiagnosticsSeparateMainAudioSelectionProbeAndRefusalSource() = runBlocking {
        val id = "privateSongId"

        val mainFirst = Fixture(response(id, direct))
        mainFirst.guest = { refused(id, "UNPLAYABLE") }
        val played = mainFirst.diagnose(id)
        assertInOrder(listOf(
            "MAIN status=OK request=true",
            "MAIN_AUDIO audio=1 original=1 direct=1 signed=0 pick=DIRECT alt=0 order=MAIN_FIRST",
            "SOURCE src=MAIN status=OK same=true audio=1 original=1 direct=1 signed=0",
            "CANDIDATE src=MAIN kind=PRIMARY url=DIRECT",
            "STREAM src=MAIN pot=false",
            "AUDIO_START src=MAIN http=206",
            "AUDIO_RANGE src=MAIN http=206",
            "AUDIO_OK src=MAIN",
            "SELECTED src=MAIN",
        ), played)
        assertTrue(played.none { "src=VISION" in it })

        val signedOnly = Fixture(response(id, opus))
        signedOnly.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
        assertInOrder(listOf(
            "MAIN_AUDIO audio=1 original=1 direct=0 signed=1 pick=SIGNED alt=0 order=MAIN_FIRST",
            "SOURCE src=MAIN status=OK same=true audio=1 original=1 direct=0 signed=1",
            "CANDIDATE src=MAIN kind=PRIMARY url=SIGNED",
            "SIGNED_MISSING src=MAIN",
            "SOURCE src=VISION status=UNPLAYABLE same=true audio=1 original=1 direct=1 signed=0",
            "UNPLAYABLE src=VISION",
        ), signedOnly.diagnose(id))

        val gated = Fixture(response(id, direct))
        gated.probe = { 404 }
        gated.guest = { if (it == androidVr) refused(id, "UNPLAYABLE") else null }
        assertInOrder(listOf(
            "MAIN_AUDIO audio=1 original=1 direct=1 signed=0 pick=DIRECT alt=0 order=MAIN_FIRST",
            "SOURCE src=MAIN status=OK same=true",
            "CANDIDATE src=MAIN kind=PRIMARY url=DIRECT",
            "AUDIO_START src=MAIN http=404",
            "SOURCE src=VISION status=NONE same=null audio=0 original=0 direct=0 signed=0",
            "SOURCE src=VR status=UNPLAYABLE same=true",
            "UNPLAYABLE src=VR",
        ), gated.diagnose(id))

        val mainRefusal = Fixture(response(id, direct).copy(
            playabilityStatus = PlayerResponse.PlayabilityStatus("UNPLAYABLE", "private reason")))
        assertInOrder(listOf(
            "MAIN status=UNPLAYABLE",
            "MAIN_AUDIO audio=1 original=1 direct=1 signed=0 pick=NONE alt=0 order=GUEST_FIRST",
            "UNPLAYABLE src=MAIN",
        ), mainRefusal.diagnose(id))

        val probeRefusal = Fixture(response(id, direct))
        probeRefusal.probe = { 403 }
        assertInOrder(listOf(
            "AUDIO_START src=MAIN http=403",
            "REFUSED src=MAIN kind=PROBE_START note=false",
            "ALTERNATE src=MAIN",
        ), probeRefusal.diagnose(id))

        val noLookup = Fixture(response(id, opus))
        assertInOrder(listOf(
            "MAIN_AUDIO audio=1 original=1 direct=0 signed=1 pick=SIGNED alt=0 order=MAIN_FIRST",
            "SOURCE src=MAIN status=OK same=true audio=1 original=1 direct=0 signed=1",
            "CANDIDATE src=MAIN kind=PRIMARY url=SIGNED",
            "SIGNED_MISSING src=MAIN",
            "SOURCE src=VISION status=NONE same=null",
            "SOURCE src=VR status=NONE same=null",
            "SOURCE src=ANDROID status=NONE same=null",
            "INDEPENDENT_LOOKUP src=INDEPENDENT candidates=0 eligible=0",
            "SIGNED_STOP src=INDEPENDENT",
        ), noLookup.diagnose(id))

        val parseFailure = Fixture(response(id, opus))
        parseFailure.parser = { throw com.auramusic.innertube.TvLookupParseFailure() }
        assertInOrder(listOf("CANDIDATE src=MAIN kind=PRIMARY url=SIGNED", "LOOKUP src=MAIN result=PARSE"), parseFailure.diagnose(id))

        val insecure = Fixture(response(id, direct.copy(url = "http://fixture.invalid/insecure")))
        insecure.guest = { if (it == visionos) refused(id, "LOGIN_REQUIRED") else null }
        assertInOrder(listOf(
            "MAIN_AUDIO audio=1 original=1 direct=0 signed=0 pick=OTHER alt=0 order=GUEST_FIRST",
            "LOGIN_REQUIRED src=VISION",
        ), insecure.diagnose(id))

        val independentRefusal = Fixture(response(id, opus))
        independentRefusal.beforeLookup = { throw TvStreamDenied(TvStreamDenied.Kind.SIGN_IN_CHECK) }
        assertInOrder(listOf(
            "REFUSED src=INDEPENDENT kind=SIGN_IN_CHECK note=false",
            "SIGNED_STOP src=INDEPENDENT",
        ), independentRefusal.diagnose(id))

        val generalError = Fixture(response(id, direct).copy(
            playabilityStatus = PlayerResponse.PlayabilityStatus("ERROR", "private reason")))
        val errorLines = generalError.diagnose(id)
        assertInOrder(listOf("SOURCE src=ANDROID status=NONE", "GENERAL_ERROR src=MAIN"), errorLines)
        assertEquals("GENERAL_ERROR src=MAIN", errorLines.last())

        val exhausted = Fixture(response(id, direct))
        exhausted.probe = { 404 }
        assertEquals(listOf("EXHAUSTED src=NONE", "RESOLVE_FAILED src=NONE"), exhausted.diagnose(id).takeLast(2))

        val signedFailedId = "privateSignedFailedId"
        val signedFailed = Fixture(response(signedFailedId, opus))
        signedFailed.parser = { "https://fixture.googlevideo.com/signed" }
        assertTrue(signedFailed.resolve(signedFailedId).isSuccess)
        YTPlayerUtils.forceRefreshForVideo(signedFailedId)
        assertInOrder(listOf("MAIN_AUDIO audio=1 original=1 direct=0 signed=1 pick=SIGNED alt=0 order=MAIN_FIRST"),
            signedFailed.diagnose(signedFailedId))
    }

    @Test fun mainLineSaysEntryItemAndFailureStageWithoutNamingAnything() = runBlocking {
        val id = "privateSongId"
        val queued = TvEvidence.Item(TvEvidence.Kind.SONG, true, 210)

        // Field log 14:22: the main response itself refused and carried no streaming data.
        val refusedMain = Fixture(response(id).copy(
            playabilityStatus = PlayerResponse.PlayabilityStatus("UNPLAYABLE", "private reason"),
            streamingData = null))
        assertEquals(listOf(
            "MAIN status=UNPLAYABLE request=true queue=true entry=RADIO item=SONG album=true dur=MATCH" +
                " kind=NONE reason=true embed=null data=false from=UNKNOWN ref=UNKNOWN",
            "MAIN_AUDIO audio=0 original=0 direct=0 signed=0 pick=NONE alt=0 order=GUEST_FIRST",
            "UNPLAYABLE src=MAIN",
        ), refusedMain.diagnose(id, TvEvidence.Window(1, Long.MAX_VALUE, id, TvEvidence.Entry.RADIO, queued)))

        // Field log 14:15: main OK, signed only, and the queued item disagrees on length.
        val signedMain = allowedSigned(id).let {
            it.copy(videoDetails = it.videoDetails?.copy(musicVideoType = "MUSIC_VIDEO_TYPE_ATV"))
        }
        val signed = Fixture(signedMain).diagnose(id, TvEvidence.Window(1, Long.MAX_VALUE, id, TvEvidence.Entry.WATCH,
            TvEvidence.Item(TvEvidence.Kind.OFFICIAL, false, 400)))
        assertEquals(
            "MAIN status=OK request=true queue=true entry=WATCH item=OFFICIAL album=false dur=MISMATCH" +
                " kind=SONG reason=false embed=true data=true from=UNKNOWN ref=UNKNOWN", signed[0])
        assertEquals("MAIN_AUDIO audio=1 original=1 direct=0 signed=1 pick=SIGNED alt=0 order=MAIN_FIRST", signed[1])

        // Two seconds apart still counts as the same recording; an item for another id says nothing.
        val close = Fixture(response(id, direct)).diagnose(id, TvEvidence.Window(1, Long.MAX_VALUE, id,
            TvEvidence.Entry.NEXT, TvEvidence.Item(TvEvidence.Kind.EPISODE, false, 212)))
        assertEquals("MAIN status=OK request=true queue=true entry=NEXT item=EPISODE album=false dur=MATCH" +
            " kind=NONE reason=false embed=null data=true from=UNKNOWN ref=UNKNOWN", close[0])
        val other = Fixture(response(id, direct)).diagnose(id, TvEvidence.Window(1, Long.MAX_VALUE, "elsewhere",
            TvEvidence.Entry.QUEUE, queued))
        assertEquals("MAIN status=OK request=true queue=false entry=QUEUE item=UNKNOWN album=null dur=UNKNOWN" +
            " kind=NONE reason=false embed=null data=true from=UNKNOWN ref=UNKNOWN", other[0])
        // A refusal without videoDetails still names what was queued for this request.
        val bare = Fixture(response(id).copy(videoDetails = null, streamingData = null,
            playabilityStatus = PlayerResponse.PlayabilityStatus("UNPLAYABLE", "private reason")))
            .diagnose(id, TvEvidence.Window(1, Long.MAX_VALUE, id, TvEvidence.Entry.WATCH, queued))
        assertEquals("MAIN status=UNPLAYABLE request=null queue=null entry=WATCH item=SONG album=true dur=UNKNOWN" +
            " kind=NONE reason=true embed=null data=false from=UNKNOWN ref=UNKNOWN", bare[0])
        assertTrue(bare.none { "privateSongId" in it || "private reason" in it })
        val unknown = Fixture(response(id, direct)).diagnose(id, TvEvidence.Window(1, Long.MAX_VALUE, id))
        assertEquals("MAIN status=OK request=true queue=true entry=OTHER item=UNKNOWN album=null dur=UNKNOWN" +
            " kind=NONE reason=false embed=null data=true from=UNKNOWN ref=UNKNOWN", unknown[0])
    }

    @Test fun entryComesFromTheQueueShape() {
        val song = MediaMetadata("id", "title", emptyList(), 100)
        assertEquals(TvEvidence.Entry.LIST, TvEvidence.entryOf(ListQueue(items = emptyList())))
        assertEquals(TvEvidence.Entry.RADIO, TvEvidence.entryOf(YouTubeQueue.radio(song)))
        assertEquals(TvEvidence.Entry.RADIO,
            TvEvidence.entryOf(YouTubeQueue(WatchEndpoint(videoId = "id", playlistId = "PLfixture"), song)))
        assertEquals(TvEvidence.Entry.WATCH, TvEvidence.entryOf(YouTubeQueue(WatchEndpoint(videoId = "id"), song)))
        assertEquals(TvEvidence.Entry.WATCH,
            TvEvidence.entryOf(YouTubeQueue(WatchEndpoint(videoId = "id", playlistId = " "))))
        assertEquals(TvEvidence.Entry.OTHER, TvEvidence.entryOf(EmptyQueue))
    }

    // The unit build is not a projector build, so the process-wide window ignores commands. These tests
    // drive the same pieces it is made of: the tag, the window rules and the baseline.
    private suspend fun fromAndRef(
        id: String, window: TvEvidence.Window, baseline: TvEvidence.Baseline,
    ): String = Fixture(response(id, direct)).diagnose(id, window, baseline)[0]
        .substringAfter(" from=").let { "from=$it" }

    private fun origin(origin: TvEvidence.Origin, current: String?) =
        TvEvidence.Window(1, Long.MAX_VALUE, current, origin = origin)

    @Test fun theLogSaysWhichScreenStartedTheQueueAndKeepsItUntilTheNextNewQueue() = runBlocking<Unit> {
        val id = "privateSearchPickId"
        val tag = TvEvidence.Tag()
        val queue = ListQueue(items = emptyList())
        val none = TvEvidence.Baseline { 0L }
        var window = TvEvidence.Window(0, 0, null)
        fun play() { window = TvEvidence.commanded(window, TvEvidence.entryOf(queue), tag.get(), 1_000L) }
        fun command(entry: TvEvidence.Entry) { window = TvEvidence.commanded(window, entry, null, 1_000L) }
        fun transition(automatic: Boolean) {
            window = TvEvidence.transitioned(window, id, automatic, null)!!
        }

        tag.scoped(TvEvidence.Origin.SEARCH) { play() }
        transition(automatic = false)
        assertEquals("from=SEARCH ref=UNKNOWN", fromAndRef(id, window, none))

        // Next, previous, resume, a queue jump and the automatic advance stay in the same queue.
        for (entry in listOf(TvEvidence.Entry.NEXT, TvEvidence.Entry.PREVIOUS,
            TvEvidence.Entry.RESUME, TvEvidence.Entry.QUEUE)) {
            command(entry)
            transition(automatic = false)
            assertEquals(entry.name, "from=SEARCH ref=UNKNOWN", fromAndRef(id, window, none))
        }
        transition(automatic = true)
        assertEquals("from=SEARCH ref=UNKNOWN", fromAndRef(id, window, none))

        // A new queue started from nowhere in particular says so, whatever started the last one.
        play()
        transition(automatic = false)
        assertEquals("from=UNKNOWN ref=UNKNOWN", fromAndRef(id, window, none))

        // The 16-command cap keeps the rule: a new queue takes its tag, a command in it keeps it.
        val capped = TvEvidence.Window(16, 0, null, origin = TvEvidence.Origin.ALBUM)
        assertEquals(TvEvidence.Origin.SEARCH,
            TvEvidence.commanded(capped, TvEvidence.Entry.LIST, TvEvidence.Origin.SEARCH, 1_000L).origin)
        assertEquals(TvEvidence.Origin.ALBUM, TvEvidence.commanded(capped, TvEvidence.Entry.NEXT, null, 1_000L).origin)
    }

    @Test fun theTagCoversOnlyTheBlockOnlyThisThreadAndRestoresWhenNested() {
        val tag = TvEvidence.Tag()
        assertEquals(TvEvidence.Origin.UNKNOWN, tag.get())
        assertEquals(42, tag.scoped(TvEvidence.Origin.SEARCH) {
            assertEquals(TvEvidence.Origin.SEARCH, tag.get())
            tag.scoped(TvEvidence.Origin.ARTIST) { assertEquals(TvEvidence.Origin.ARTIST, tag.get()) }
            assertEquals(TvEvidence.Origin.SEARCH, tag.get())
            var elsewhere: TvEvidence.Origin? = null
            Thread { elsewhere = tag.get() }.apply { start(); join() }
            assertEquals(TvEvidence.Origin.UNKNOWN, elsewhere)
            42
        })
        assertEquals(TvEvidence.Origin.UNKNOWN, tag.get())

        class Boom : RuntimeException()
        assertTrue(runCatching { tag.scoped(TvEvidence.Origin.ALBUM) { throw Boom() } }.exceptionOrNull() is Boom)
        assertEquals(TvEvidence.Origin.UNKNOWN, tag.get())
        assertTrue(runCatching {
            tag.scoped(TvEvidence.Origin.SEARCH) { tag.scoped(TvEvidence.Origin.ALBUM) { throw Boom() } }
        }.exceptionOrNull() is Boom)
        assertEquals(TvEvidence.Origin.UNKNOWN, tag.get())

        // Outside the projector build the public entry runs the block and tags nothing.
        assertEquals(7, TvEvidence.from(TvEvidence.Origin.SEARCH) { 7 })
    }

    @Test fun aSearchPickIsComparedWithTheAlbumPicksSeenSoFar() = runBlocking<Unit> {
        val album = TvEvidence.Origin.ALBUM
        val search = TvEvidence.Origin.SEARCH
        var now = 0L
        val base = TvEvidence.Baseline { now }

        // No album pick yet, so there is nothing to compare with.
        assertEquals("from=SEARCH ref=UNKNOWN", fromAndRef("privateSong", origin(search, "privateSong"), base))
        assertEquals("from=ALBUM ref=BASE", fromAndRef("privateSong", origin(album, "privateSong"), base))
        assertEquals("from=SEARCH ref=SAME", fromAndRef("privateSong", origin(search, "privateSong"), base))
        assertEquals("from=SEARCH ref=DIFF", fromAndRef("privateOther", origin(search, "privateOther"), base))
        assertEquals("from=PLAYLIST ref=SAME",
            fromAndRef("privateSong", origin(TvEvidence.Origin.PLAYLIST, "privateSong"), base))
        assertEquals("from=UNKNOWN ref=DIFF",
            fromAndRef("privateOther", origin(TvEvidence.Origin.UNKNOWN, "privateOther"), base))

        // A line for a request the queue has moved on from says nothing, and records nothing.
        val fresh = TvEvidence.Baseline { now }
        assertEquals("from=ALBUM ref=UNKNOWN", fromAndRef("privateStale", origin(album, "privateElsewhere"), fresh))
        assertEquals("from=SEARCH ref=UNKNOWN", fromAndRef("privateStale", origin(search, "privateStale"), fresh))
        assertEquals("from=SEARCH ref=UNKNOWN", fromAndRef("privateSong", origin(search, "privateElsewhere"), base))
    }

    @Test fun theAlbumReferenceKeepsTheNewestSixteenForTwoHours() = runBlocking<Unit> {
        val album = TvEvidence.Origin.ALBUM
        val search = TvEvidence.Origin.SEARCH
        var now = 0L
        val base = TvEvidence.Baseline { now }
        for (i in 0..16) fromAndRef("privateAlbum$i", origin(album, "privateAlbum$i"), base)
        assertEquals("from=SEARCH ref=DIFF", fromAndRef("privateAlbum0", origin(search, "privateAlbum0"), base))
        assertEquals("from=SEARCH ref=SAME", fromAndRef("privateAlbum1", origin(search, "privateAlbum1"), base))
        assertEquals("from=SEARCH ref=SAME", fromAndRef("privateAlbum16", origin(search, "privateAlbum16"), base))

        // Seeing an id again makes it the newest, so the one that has gone longest unseen leaves first.
        fromAndRef("privateAlbum1", origin(album, "privateAlbum1"), base)
        fromAndRef("privateAlbum17", origin(album, "privateAlbum17"), base)
        assertEquals("from=SEARCH ref=SAME", fromAndRef("privateAlbum1", origin(search, "privateAlbum1"), base))
        assertEquals("from=SEARCH ref=DIFF", fromAndRef("privateAlbum2", origin(search, "privateAlbum2"), base))

        val aging = TvEvidence.Baseline { now }
        fromAndRef("privateEarly", origin(album, "privateEarly"), aging)
        now = 1_000L
        fromAndRef("privateLate", origin(album, "privateLate"), aging)
        now = 2 * 60 * 60 * 1000L
        assertEquals("from=SEARCH ref=SAME", fromAndRef("privateEarly", origin(search, "privateEarly"), aging))
        now += 1
        assertEquals("from=SEARCH ref=DIFF", fromAndRef("privateEarly", origin(search, "privateEarly"), aging))
        assertEquals("from=SEARCH ref=SAME", fromAndRef("privateLate", origin(search, "privateLate"), aging))
        now += 2 * 60 * 60 * 1000L
        assertEquals("from=SEARCH ref=UNKNOWN", fromAndRef("privateLate", origin(search, "privateLate"), aging))
    }

    @Test fun theOriginAndReferenceLinesCarryNoIdOrDuration() = runBlocking<Unit> {
        val id = "privateAlbumPickId"
        val base = TvEvidence.Baseline { 0L }
        val queued = TvEvidence.Item(TvEvidence.Kind.SONG, true, 347)
        for (origin in TvEvidence.Origin.entries) {
            val lines = Fixture(response(id, direct)).diagnose(id,
                TvEvidence.Window(1, Long.MAX_VALUE, id, TvEvidence.Entry.LIST, queued, origin), base)
            assertTrue(lines.joinToString("\n"), lines.none { "347" in it || "210" in it })
            assertTrue(lines[0], Regex(""".* from=[A-Z]+ ref=(BASE|SAME|DIFF|UNKNOWN)""").matches(lines[0]))
        }
    }

    @Test fun kindFollowsTheMusicVideoTypeAndTheItemKeepsOnlyThreeFacts() {
        for ((type, kind) in listOf(
            "MUSIC_VIDEO_TYPE_ATV" to TvEvidence.Kind.SONG,
            "MUSIC_VIDEO_TYPE_OMV" to TvEvidence.Kind.OFFICIAL,
            "MUSIC_VIDEO_TYPE_UGC" to TvEvidence.Kind.UPLOAD,
            "MUSIC_VIDEO_TYPE_PODCAST_EPISODE" to TvEvidence.Kind.EPISODE,
            null to TvEvidence.Kind.NONE,
            "MUSIC_VIDEO_TYPE_FUTURE" to TvEvidence.Kind.OTHER,
            "" to TvEvidence.Kind.OTHER,
        )) assertEquals(type, kind, TvEvidence.kindOf(type))
        assertNull(TvEvidence.itemOf(null))
        val item = TvEvidence.itemOf(MediaMetadata("id", "title", emptyList(), 123,
            album = MediaMetadata.Album("album", "name"), musicVideoType = "MUSIC_VIDEO_TYPE_UGC"))!!
        assertEquals(TvEvidence.Kind.UPLOAD, item.kind)
        assertTrue(item.album)
        assertEquals(123, item.seconds)
        assertFalse(TvEvidence.itemOf(MediaMetadata("id", "title", emptyList(), 0))!!.album)
    }

    // ---- Review round 2 (e50debe) ----

    private fun outcomeOf(result: Result<YTPlayerUtils.PlaybackData>): String = result.fold({ it.streamClient }, {
        (it as? TvAudioDenied)?.reason?.name ?: it.tvSignedAudioFailure()?.let { s -> "SIGNED_STOP_${s.backup}" }
            ?: it.javaClass.simpleName
    })

    // review-r2 A
    // A signed-only main whose signed path needs a little more than the 5 s lead budget (3.3 s lookup, two 1 s
    // probes, each inside its own cap), while no guest can serve the song and none refuses. At 737ead8 main kept
    // its own slot after VISION and VR without a budget and played. Once its lead turn has run out of time it
    // gets that slot back.
    @Test fun slowSignedMainStillPlaysAfterItsLeadBudgetRanOutWhenNoGuestCanServeTheSong() = runBlocking {
        val id = "review-r2-slow-main"
        val shapes: List<Pair<String, (YouTubeClient) -> PlayerResponse?>> = listOf(
            "guests answer without the track" to { _: YouTubeClient -> response(id) },
            "guests unreachable" to { _: YouTubeClient -> null },
        )
        val outcomes = mutableListOf<String>()
        for ((label, guest) in shapes) {
            val io = Fixture(response(id, opus))
            io.parser = { delay(3_300); signedUrl }
            io.probe = { if (it.url.encodedPath == "/signed") delay(1_000); 206 }
            io.guest = guest
            val result = io.resolve(id, timeout = 30_000L)
            outcomes += "$label -> ${outcomeOf(result)}"
        }
        assertEquals(listOf(
            "guests answer without the track -> WEB_REMIX",
            "guests unreachable -> WEB_REMIX",
        ), outcomes)
    }

    // review-r2 G5. Documents the cost of the fixed 5 s budget, which is inherent to F2. With VISION refusing,
    // a signed path that ends inside the budget still plays. One that needs a little more stops on VISION's
    // refusal, because a refusal ends the song and main has already run out of time.
    @Test fun withVisionRefusingASignedPathInsideTheBudgetPlaysAndOneJustPastItStopsOnTheRefusal() = runBlocking {
        val id = "review-r2-boundary"
        val outcomes = mutableListOf<String>()
        for (probeMs in listOf(700L, 1_000L)) {
            val io = Fixture(response(id, opus))
            io.parser = { delay(3_300); signedUrl }
            io.probe = { delay(probeMs); 206 }
            io.guest = { if (it == visionos) refused(id, "LOGIN_REQUIRED") else null }
            val result = io.resolve(id, timeout = 30_000L)
            outcomes += "turn=${3_300 + 2 * probeMs}ms -> ${outcomeOf(result)} calls=${io.calls.map { it.client.clientName }}"
        }
        assertEquals(listOf(
            "turn=4700ms -> WEB_REMIX calls=[WEB_REMIX]",
            "turn=5300ms -> LOGIN_REQUIRED calls=[WEB_REMIX, VISIONOS]",
        ), outcomes)
    }

    // review-r2 G2/G4. Worst case before the first guest: the lookup uses most of its cap, then a token provider
    // that ignores cancellation. The turn ends at the budget plus the stop grace, and the late token is never used.
    @Test fun nonCooperativeTokenProviderStillReleasesTheGuestsOnTime() = runBlocking {
        val id = "review-r2-stubborn-token"
        val io = Fixture(response(id, opus))
        io.parser = { delay(3_900); signedUrl }
        io.guest = { if (it == visionos) response(id, guestDirect) else null }
        val finished = CompletableDeferred<Unit>()
        val provider = object : PoTokenProvider {
            override suspend fun getPlayerPoToken(videoId: String): String? = null
            override suspend fun getStreamingPoToken(videoId: String): String? =
                withContext(NonCancellable) { delay(3_000); finished.complete(Unit); "late-token" }
        }
        var visionAt = 0L
        val timed = object : YTPlayerUtils.AudioTransport by io {
            override suspend fun player(id: String, playlist: String?, client: YouTubeClient, token: String?, login: Boolean): PlayerResponse? {
                if (client == visionos && visionAt == 0L) visionAt = System.nanoTime()
                return io.player(id, playlist, client, token, login)
            }
        }
        val start = System.nanoTime()
        val played = YTPlayerUtils.resolveAudio(id, null, AudioQuality.HIGH, { false }, provider, timed, 30_000L).getOrThrow()
        val waitedMs = (visionAt - start) / 1_000_000
        assertEquals(visionos.clientName, played.streamClient)
        assertTrue("the first guest was asked after $waitedMs ms", waitedMs in 5_000..5_600)
        assertFalse("the provider had already finished", finished.isCompleted)
        withTimeout(5_000) { finished.await() }
        assertEquals(listOf("/guest", "/guest"), io.probes.map { it.url.encodedPath })
    }

    // review-r2 G1. The script allowance belongs to the signed main's leading turn only. The independent lookup
    // that follows it keeps treating the same answer as a refusal: no embed, no other source.
    @Test fun scriptFailureInTheIndependentLookupKeepsItsStop() = runBlocking {
        val id = "review-r2-independent-script"
        for ((code, body) in listOf(404 to "gone", 503 to "busy")) {
            val io = Fixture(response(id, opus))
            io.parser = { throw lookupRefusal(code, body) }
            io.beforeLookup = { throw lookupRefusal(code, body) }
            val stop = io.resolve(id).exceptionOrNull()?.tvSignedAudioFailure() ?: error("no signed stop for $code")
            assertEquals(TvBackup.DENIED, stop.backup)
            assertFalse(stop.offerEmbed)
            assertTrue(stop.message!!.contains("INDEPENDENT_UNAVAILABLE"))
            assertEquals(listOf(id), io.lookups)
            assertEquals(7, io.calls.size)
        }
    }

    // review-r2 G3. A lookup that ends inside its cap reaches the resolver as before, note included, after
    // crossing to its own job. One that ends after the cap is never used, whatever it carries (here a 403 after
    // blocking work).
    @Test fun lookupOutcomeDependsOnlyOnWhetherItEndedInsideTheCap() = runBlocking {
        val id = "review-r2-lookup-timing"
        val missing = lookupRefusal(404, "gone")
        val denied = lookupRefusal(403)
        val lookups: List<Pair<String, suspend () -> String?>> = listOf(
            "missing@3.8s" to { delay(3_800); throw missing },
            "denied@3.8s" to { delay(3_800); throw denied },
            "denied@4.4s-blocking" to {
                runInterruptible(Dispatchers.IO) {
                    val end = System.nanoTime() + 4_400_000_000L
                    while (System.nanoTime() < end) try { Thread.sleep(20) } catch (_: InterruptedException) {}
                    throw denied
                }
            },
        )
        val outcomes = mutableListOf<String>()
        for ((label, lookup) in lookups) {
            val io = Fixture(response(id, opus))
            io.parser = lookup
            io.guest = { if (it == visionos) response(id, guestDirect) else null }
            outcomes += "$label -> ${outcomeOf(io.resolve(id, timeout = 30_000L))}"
        }
        assertEquals(listOf("missing@3.8s -> VISIONOS", "denied@3.8s -> MAIN_LOOKUP",
            "denied@4.4s-blocking -> VISIONOS"), outcomes)
    }

    // review-r2 B
    // The TV player's Radio button (TvPlayer onRadio -> MusicService.startRadioSeamlessly) replaces the rest of
    // an album queue with radio picks and sets a new currentQueue. Modelled with the calls production makes:
    // album play, transition, Radio (TvEvidence.untagged, which applies withoutOrigin), NEXT, transition; then a
    // search pick.
    @Test fun radioStartedFromAnAlbumQueueIsNotAnAlbumPick() = runBlocking<Unit> {
        val tag = TvEvidence.Tag()
        val base = TvEvidence.Baseline { 0L }
        var window = TvEvidence.Window(0, 0, null)
        tag.scoped(TvEvidence.Origin.ALBUM) {
            window = TvEvidence.commanded(window, TvEvidence.entryOf(ListQueue(items = emptyList())), tag.get(), 1_000L)
        }
        window = TvEvidence.transitioned(window, "privateAlbumTrack", false, null)!!
        assertEquals("from=ALBUM ref=BASE", fromAndRef("privateAlbumTrack", window, base))
        window = TvEvidence.withoutOrigin(window)
        window = TvEvidence.commanded(window, TvEvidence.Entry.NEXT, null, 2_000L)
        window = TvEvidence.transitioned(window, "privateRadioPick", false, null)!!
        val radio = fromAndRef("privateRadioPick", window, base)
        val search = fromAndRef("privateRadioPick", origin(TvEvidence.Origin.SEARCH, "privateRadioPick"), base)
        assertEquals("radio pick, then the same song from search",
            listOf("from=UNKNOWN ref=DIFF", "from=SEARCH ref=DIFF"), listOf(radio, search))
    }

    // review-r2 B. Dropping the origin of a replaced queue is not a user command, and a tagged play that
    // follows still sets its own origin.
    @Test fun replacingTheQueueWithoutATaggedPlayDropsOnlyTheOrigin() {
        val item = TvEvidence.Item(TvEvidence.Kind.SONG, true, 200)
        val album = TvEvidence.Window(3, 9_000L, "current", TvEvidence.Entry.LIST, item, TvEvidence.Origin.ALBUM)
        val dropped = TvEvidence.withoutOrigin(album)
        assertEquals(TvEvidence.Origin.UNKNOWN, dropped.origin)
        assertEquals(album.op, dropped.op)
        assertEquals(album.until, dropped.until)
        assertEquals(album.current, dropped.current)
        assertEquals(album.entry, dropped.entry)
        assertSame(album.item, dropped.item)
        // Nothing to drop: the same window, so a load that began in it still reads as unchanged.
        assertSame(dropped, TvEvidence.withoutOrigin(dropped))
        // Later commands in the new queue keep no origin, and a tagged play sets its own again.
        val next = TvEvidence.commanded(dropped, TvEvidence.Entry.NEXT, null, 2_000L)
        assertEquals(TvEvidence.Origin.UNKNOWN, next.origin)
        val search = TvEvidence.commanded(dropped, TvEvidence.Entry.LIST, TvEvidence.Origin.SEARCH, 2_000L)
        assertEquals(TvEvidence.Origin.SEARCH, search.origin)
        // The unit build is not a projector build, so the process-wide call changes nothing.
        TvEvidence.untagged()
    }

    // review-r2 A (pin). Only a lead turn that ended by running out of time gets main's old slot back. A turn
    // that ended with nothing usable has had its chance: no second signature lookup, no second probe, no second
    // MAIN source line, whatever else happens to the song.
    @Test fun leadTurnThatEndedWithNothingUsableGetsNoSecondMainTurn() = runBlocking {
        val id = "review-r2-no-second-turn"
        val shapes: List<Pair<String, Fixture.() -> Unit>> = listOf(
            "script 404" to { parser = { throw lookupRefusal(404, "gone") } },
            "no signed url" to { parser = { null } },
            "probe 404" to { parser = { signedUrl }; probe = { if (it.url.encodedPath == "/signed") 404 else 206 } },
        )
        for ((label, shape) in shapes) {
            val io = Fixture(response(id, opus))
            io.shape()
            io.guest = { response(id) }
            var result: Result<YTPlayerUtils.PlaybackData>? = null
            val lines = io.diagnose(id) { result = resolve(id, timeout = 30_000L) }
            assertEquals(label, "SIGNED_STOP_EMPTY", outcomeOf(result!!))
            assertEquals(label, listOf(id), io.parses)
            assertEquals(label, 1, lines.count { it.startsWith("SOURCE src=MAIN") })
            assertTrue(label, lines.none { it.startsWith("LEAD_TIMEOUT") })
            assertEquals(label, if (label == "probe 404") 1 else 0, io.probes.count { it.url.encodedPath == "/signed" })
        }
    }

    // review-r2 A (pin). A guest that refuses before main's old slot ends the song there, as it does at 737ead8
    // and 4f2e9ba. Main's second turn never comes, so no second signature lookup and no second MAIN source line.
    @Test fun guestRefusalAfterTheLeadTimedOutStopsBeforeMainsSecondTurn() = runBlocking {
        val id = "review-r2-refusal-before-second-turn"
        for ((label, refusing, expectedCalls) in listOf(
            Triple("VISION refuses", visionos, listOf(WEB_REMIX, visionos)),
            Triple("VR refuses", androidVr, listOf(WEB_REMIX, visionos, androidVr)),
        )) {
            val io = Fixture(response(id, opus))
            io.parser = { delay(3_300); signedUrl }
            io.probe = { if (it.url.encodedPath == "/signed") delay(1_000); 206 }
            io.guest = { if (it == refusing) refused(id, "LOGIN_REQUIRED") else response(id) }
            var result: Result<YTPlayerUtils.PlaybackData>? = null
            val lines = io.diagnose(id) { result = resolve(id, timeout = 30_000L) }
            assertEquals(label, "LOGIN_REQUIRED", outcomeOf(result!!))
            assertEquals(label, expectedCalls, io.calls.map { it.client })
            assertEquals(label, listOf(id), io.parses)
            assertEquals(label, 1, lines.count { it.startsWith("SOURCE src=MAIN") })
            assertTrue(label, lines.any { it.startsWith("LEAD_TIMEOUT src=MAIN") })
        }
    }

    // review-r2 A (pin). Main's second turn is an ordinary one at its 737ead8 slot: the F1 script allowance
    // belongs to the leading turn, so a missing script there stops with MAIN_LOOKUP as it did at 737ead8. The
    // turn is logged like any other, and the order logged for the song stays the leading one. (That the second
    // turn has no 5 s budget is pinned by slowSignedMainStillPlaysAfterItsLeadBudgetRanOutWhenNoGuestCanServeTheSong,
    // whose second turn needs 5.3 s.)
    @Test fun mainsSecondTurnAfterALeadTimeoutHasNoScriptAllowance() = runBlocking {
        val id = "review-r2-second-turn-script"
        val io = Fixture(response(id, opus))
        io.parser = { if (io.parses.size == 1) { delay(3_900); signedUrl } else throw lookupRefusal(404, "gone") }
        io.probe = { if (it.url.encodedPath == "/signed") delay(1_000); 206 }
        io.guest = { response(id) }
        var result: Result<YTPlayerUtils.PlaybackData>? = null
        val lines = io.diagnose(id) { result = resolve(id, timeout = 30_000L) }
        assertEquals("MAIN_LOOKUP", outcomeOf(result!!))
        assertEquals(listOf(id, id), io.parses)
        assertEquals(2, lines.count { it.startsWith("SOURCE src=MAIN") })
        assertEquals(1, lines.count { it.startsWith("LEAD_TIMEOUT src=MAIN") })
        assertTrue(lines.any { it.startsWith("MAIN_AUDIO") && it.endsWith("order=MAIN_FIRST") })
        assertInOrder(listOf("LEAD_TIMEOUT src=MAIN", "SOURCE src=VISION", "SOURCE src=VR", "SOURCE src=MAIN",
            "REFUSED src=MAIN"), lines)
    }

    // ---- r5: the first evaluation of the player script outlasts the 4 s lookup cap ----
    // Projector 2026-12-16 13:57, second launch, entry RESUME: MAIN OK, CANDIDATE MAIN, SIGNED_MISSING 4.003 s
    // later while the evaluation thread still ran, then VISION UNPLAYABLE, and the song stayed stopped.

    /**
     * A synthetic player script with the shape TvPlayerScript gives it (TvPlayerScriptTest and TvScriptFetchTest pin
     * that shape on the real solver and the real downloader): a lookup that finds no evaluation fetches on its own
     * for [fetchMs], then one evaluation of [evaluationMs] runs apart from every lookup. A lookup cancelled while it
     * fetches drops what it fetched, and the next lookup fetches again; a lookup cancelled while the evaluation runs
     * stops waiting, the evaluation goes on and a later lookup waits for that same evaluation. [load] is what the
     * transport reports: the evaluation while it runs (its step time from its own start, the whole from the start of
     * the fetch that began it), else the newest fetch, else the ended load (DONE). Left out: the heap checks, the
     * iframe as a step of its own, and the signature and n calls after the evaluation (each under TvPlayerSolver's
     * 2 s run limit).
     */
    private class ColdScript(private val fetchMs: Long, private val evaluationMs: Long) : AutoCloseable {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private var evaluation: Deferred<Unit>? = null
        private var startedAt = 0L
        private var loadSince = 0L
        private val fetching = mutableListOf<Long>()
        val evaluations = java.util.concurrent.atomic.AtomicInteger()
        val fetches = java.util.concurrent.atomic.AtomicInteger()

        @Synchronized fun load(): TvScriptLoad? {
            val now = System.nanoTime()
            fun ms(nanos: Long) = nanos / 1_000_000
            val fetched = ms(startedAt - loadSince)
            evaluation?.let {
                if (!it.isCompleted) return scriptLoad(TvScriptLoad.Step.EVAL, ms(now - loadSince), ms(now - startedAt),
                    script = fetched, eval = ms(now - startedAt), kib = 2_900, loading = fetching.size)
            }
            fetching.maxOrNull()?.let {
                return scriptLoad(TvScriptLoad.Step.SCRIPT, ms(now - it), ms(now - it), script = ms(now - it), loading = fetching.size)
            }
            return evaluation?.let { scriptLoad(TvScriptLoad.Step.DONE, fetched + evaluationMs, 0, script = fetched,
                eval = evaluationMs, kib = 2_900, loading = 0) }
        }

        @Synchronized private fun started(since: Long): Deferred<Unit> = evaluation ?: run {
            evaluations.incrementAndGet()
            startedAt = System.nanoTime()
            loadSince = since
            scope.async { delay(evaluationMs) }.also { evaluation = it }
        }

        suspend fun lookup(url: String): String {
            val running = synchronized(this) { evaluation }
            if (running != null) {
                running.await()
                return url
            }
            val since = System.nanoTime()
            synchronized(this) { fetching += since }
            fetches.incrementAndGet()
            try {
                delay(fetchMs)
            } finally {
                synchronized(this) { fetching.remove(since) }
            }
            started(since).await()
            return url
        }

        override fun close() = scope.cancel()
    }

    private fun Fixture.coldScript(script: ColdScript) {
        parser = { script.lookup(signedUrl) }
        load = script::load
    }

    private fun millisSince(start: Long) = (System.nanoTime() - start) / 1_000_000

    @Test fun firstPlayWaitsForTheScriptStillEvaluatingAndMainPlaysBeforeAGuestCanRefuse() = runBlocking {
        for (entry in listOf(TvEvidence.Entry.RESUME, TvEvidence.Entry.LIST)) ColdScript(300, 6_000).use { script ->
            val id = "r5-first-${entry.name}"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            var result: Result<YTPlayerUtils.PlaybackData>? = null
            val start = System.nanoTime()
            val lines = io.diagnose(id, TvEvidence.Window(1, Long.MAX_VALUE, id, entry)) {
                result = resolve(id, timeout = 30_000L)
            }
            val took = millisSince(start)
            assertEquals(entry.name, WEB_REMIX.clientName, outcomeOf(result!!))
            assertTrue("$entry took $took ms", took in 6_000..8_000)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertEquals(listOf(id), io.parses)
            assertEquals(1, script.evaluations.get())
            assertInOrder(listOf("MAIN status=OK request=true", "CANDIDATE src=MAIN kind=PRIMARY url=SIGNED",
                "SCRIPT_WAIT src=MAIN", "STREAM src=MAIN", "AUDIO_OK src=MAIN", "SELECTED src=MAIN"), lines)
            assertTrue(lines.first { it.startsWith("MAIN status=") }.contains("entry=${entry.name}"))
            assertTrue(lines.none { it.startsWith("SIGNED_MISSING") || it.startsWith("LEAD_TIMEOUT") })

            // The solver is there now: the next song waits for nothing.
            val next = "r5-next-${entry.name}"
            io.main = response(next, opus)
            io.guest = { null }
            val warm = System.nanoTime()
            val warmLines = io.diagnose(next) { assertEquals(WEB_REMIX.clientName, outcomeOf(resolve(next))) }
            assertTrue(millisSince(warm) < 1_000)
            assertTrue(warmLines.none { it.startsWith("SCRIPT_WAIT") })
            assertEquals(1, script.evaluations.get())
        }
    }

    @Test fun aLookupStuckWithNoEvaluationRunningStillEndsAtItsCap() = runBlocking {
        val id = "r5-stalled"
        val io = Fixture(response(id, opus))
        io.parser = { awaitCancellation() }
        io.guest = { if (it == visionos) response(id, guestDirect) else null }
        var result: Result<YTPlayerUtils.PlaybackData>? = null
        val start = System.nanoTime()
        val lines = io.diagnose(id) { result = resolve(id, timeout = 30_000L) }
        val took = millisSince(start)
        assertEquals(visionos.clientName, outcomeOf(result!!))
        assertTrue("took $took ms", took in 4_000..5_000)
        assertInOrder(listOf("CANDIDATE src=MAIN kind=PRIMARY url=SIGNED", "SIGNED_MISSING src=MAIN",
            "SELECTED src=VISION"), lines)
        assertTrue(lines.none { it.startsWith("SCRIPT_WAIT") })
        // r6: the cap says where the lookup was. Here no load of the script ran at all, so it was stuck elsewhere.
        val cap = lines.single { it.startsWith("SCRIPT_LOAD src=MAIN at=CAP") }
        assertTrue(cap, cap.contains(" lead=true done=false ") &&
            cap.endsWith(" step=NONE fetching=NONE loadMs=NONE heapCheckMs=NONE iframeMs=NONE scriptMs=NONE evalMs=NONE scriptKib=NONE"))
    }

    // Only a signed main's leading turn waits for the script. Any other signed lookup, here main's and a guest's
    // while no one is signed in, keeps its 4 s cap however long the evaluation runs.
    @Test fun outsideTheSignedLeadTurnALookupKeepsItsCapWhileTheScriptEvaluates() = runBlocking {
        ColdScript(300, 20_000).use { script ->
            val id = "r5-guest-signed"
            val io = Fixture(response(id, opus))
            io.signedIn = false
            io.coldScript(script)
            io.guest = { if (it == visionos) response(id, opus) else null }
            val start = System.nanoTime()
            val lines = io.diagnose(id) { resolve(id, timeout = 30_000L) }
            val took = millisSince(start)
            val log = lines.joinToString("\n")
            assertTrue("took $took ms\n$log", took in 8_000..9_500)
            assertEquals(log, 2, lines.count { it.startsWith("SIGNED_MISSING src=") })
            assertTrue(log, lines.any { it.startsWith("SIGNED_MISSING src=VISION") })
            assertTrue(log, lines.none { it.startsWith("SCRIPT_WAIT") })
        }
    }

    @Test fun aTrackChangeDuringTheWaitStopsAtOnceAndTheNextSongWaitsForTheSameEvaluation() = runBlocking {
        ColdScript(300, 9_000).use { script ->
            val io = Fixture(response("r5-old", opus))
            io.coldScript(script)
            val old = async(Dispatchers.Default) { io.resolve("r5-old", timeout = 30_000L) }
            delay(5_500)
            assertFalse("the old song gave up before the evaluation ended", old.isCompleted)
            val stop = System.nanoTime()
            old.cancelAndJoin()
            assertTrue(millisSince(stop) < 500)
            assertTrue(old.isCancelled)
            assertTrue(io.probes.isEmpty())

            io.main = response("r5-new", opus)
            val start = System.nanoTime()
            assertEquals(WEB_REMIX.clientName, outcomeOf(io.resolve("r5-new", timeout = 30_000L)))
            // What was left of the one evaluation, not a new fetch and evaluation.
            val took = millisSince(start)
            assertTrue("took $took ms", took in 2_500..5_000)
            assertEquals(1, script.evaluations.get())
            assertEquals(listOf("r5-old", "r5-new"), io.parses)
            // The old song's lookup is gone: nothing more is probed or asked once the evaluation is over.
            delay(500)
            assertEquals(2, io.probes.size)
            assertEquals(listOf(WEB_REMIX, WEB_REMIX), io.calls.map { it.client })
        }
    }

    @Test fun aRefusalOrALimitAroundTheWaitStopsWithoutARetryOrAnotherClient() = runBlocking {
        // The script request itself refused or limited: the lookup fails at once whatever runs, and nothing waits.
        for (code in listOf(403, 429)) {
            val id = "r5-refused-$code"
            val failure = lookupRefusal(code)
            val io = Fixture(response(id, opus))
            io.parser = { throw failure }
            io.load = { scriptLoad(TvScriptLoad.Step.EVAL, 1_000L) }
            io.guest = { response(id, guestDirect) }
            val start = System.nanoTime()
            val lines = io.diagnose(id) {
                assertEquals("$code", "MAIN_LOOKUP", outcomeOf(resolve(id, timeout = 30_000L)))
            }
            assertTrue(millisSince(start) < 1_000)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertEquals(listOf(id), io.parses)
            assertTrue(lines.none { it.startsWith("SCRIPT_WAIT") })
        }
        // The wait ends with a URL whose probe is limited: the song stops there, as after a warm lookup.
        ColdScript(300, 6_000).use { script ->
            val id = "r5-limited"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.probe = { 429 }
            io.guest = { response(id, guestDirect) }
            val lines = io.diagnose(id) { assertEquals("LIMIT", outcomeOf(resolve(id, timeout = 30_000L))) }
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertEquals(listOf(id), io.parses)
            assertEquals(1, io.probes.size)
            assertInOrder(listOf("SCRIPT_WAIT src=MAIN", "AUDIO_START src=MAIN http=429"), lines)
        }
    }

    @Test fun anEvaluationThatOutlastsTheWindowEndsMainsWaitThereAndAGuestRefusalStands() = runBlocking {
        ColdScript(300, 40_000).use { script ->
            val id = "r5-long"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            var result: Result<YTPlayerUtils.PlaybackData>? = null
            val start = System.nanoTime()
            val lines = io.diagnose(id) { result = resolve(id, timeout = 30_000L) }
            val took = millisSince(start)
            assertEquals("UNPLAYABLE", outcomeOf(result!!))
            // 18 s from the start of the evaluation, which began after the 0.3 s fetch.
            assertTrue("took $took ms", took in 18_000..20_000)
            assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
            assertEquals(listOf(id), io.parses)
            assertInOrder(listOf("CANDIDATE src=MAIN kind=PRIMARY url=SIGNED", "SCRIPT_WAIT src=MAIN",
                "SIGNED_MISSING src=MAIN", "UNPLAYABLE src=VISION"), lines)
            assertTrue(lines.none { it.startsWith("LEAD_TIMEOUT") })

            // A later play while that evaluation still runs past its window gets the plain cap and no wait.
            val later = "r5-later"
            io.main = response(later, opus)
            io.guest = { null }
            val again = System.nanoTime()
            val laterLines = io.diagnose(later) { resolve(later, timeout = 30_000L) }
            val laterTook = millisSince(again)
            assertTrue("took $laterTook ms", laterTook in 4_000..5_000)
            assertTrue(laterLines.none { it.startsWith("SCRIPT_WAIT") })
            assertTrue(laterLines.any { it.startsWith("SIGNED_MISSING src=MAIN") })
            assertEquals(1, script.evaluations.get())
        }
    }

    // review r5 F2/B1. After the wait the streaming token and both probes keep what a warm lookup leaves them, the
    // whole 5 s budget here, not the second left over from the 4 s cap. The evaluation ends at about 4.6 s, after the
    // cap and before the budget's first 5 s are up; 2.4 s of probes used to run out the turn there.
    @Test fun afterTheWaitTheTokenAndProbesKeepTheBudgetAWarmLookupLeaves() = runBlocking {
        ColdScript(300, 4_300).use { script ->
            val id = "r5-slow-probes"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.probe = { delay(1_200); 206 }
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            var result: Result<YTPlayerUtils.PlaybackData>? = null
            val lines = io.diagnose(id) { result = resolve(id, timeout = 30_000L) }
            assertEquals(lines.joinToString("\n"), WEB_REMIX.clientName, outcomeOf(result!!))
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertTrue(lines.none { it.startsWith("LEAD_TIMEOUT") })
        }
    }

    // review r5 F1. The budget still ends: a streaming token stuck after the wait holds the guests for what the
    // budget had left when the lookup began (5 s), from the end of the wait, not until the window would have ended.
    @Test fun aTokenStuckAfterTheWaitHoldsTheGuestsOnlyForTheBudgetLeft() = runBlocking {
        ColdScript(300, 6_000).use { script ->
            val id = "r5-stuck-token"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.guest = { if (it == visionos) response(id, guestDirect) else null }
            val stuck = StuckStreamingToken()
            var visionAt = 0L
            val timed = object : YTPlayerUtils.AudioTransport by io {
                override suspend fun player(id: String, playlist: String?, client: YouTubeClient, token: String?, login: Boolean): PlayerResponse? {
                    if (client == visionos) visionAt = System.nanoTime()
                    return io.player(id, playlist, client, token, login)
                }
            }
            val start = System.nanoTime()
            var result: Result<YTPlayerUtils.PlaybackData>? = null
            val lines = io.diagnose(id) {
                result = YTPlayerUtils.resolveAudio(id, null, AudioQuality.HIGH, { false }, stuck, timed, 30_000L)
            }
            assertEquals(visionos.clientName, outcomeOf(result!!))
            // The wait ends with the evaluation at about 6.3 s; the token then has the 5 s budget.
            val waited = (visionAt - start) / 1_000_000
            assertTrue("the first guest was asked after $waited ms", waited in 10_800..12_500)
            assertTrue(stuck.cancelled.isCompleted)
            stuck.assertStoppedLikeATrackChange()
            assertInOrder(listOf("SCRIPT_WAIT src=MAIN", "LEAD_TIMEOUT src=MAIN", "SELECTED src=VISION"), lines)
        }
    }

    // A play that comes while the evaluation runs waits only for what is left of the window that began with it.
    @Test fun aLaterPlayWaitsOnlyForWhatIsLeftOfTheWindow() = runBlocking {
        ColdScript(300, 40_000).use { script ->
            val io = Fixture(response("r5-first", opus))
            io.coldScript(script)
            val first = async(Dispatchers.Default) { io.resolve("r5-first", timeout = 30_000L) }
            delay(5_000)
            first.cancelAndJoin()
            io.main = response("r5-second", opus)
            val start = System.nanoTime()
            val lines = io.diagnose("r5-second") { resolve("r5-second", timeout = 30_000L) }
            // The window ends 18 s after the evaluation began (0.3 s into the first play), about 13.3 s from here.
            val took = millisSince(start)
            assertTrue("took $took ms", took in 12_500..14_300)
            assertInOrder(listOf("SCRIPT_WAIT src=MAIN", "SIGNED_MISSING src=MAIN"), lines)
            assertEquals(1, script.evaluations.get())
        }
    }

    @Test fun theResolutionDeadlineStillEndsAWaitForTheScript() = runBlocking {
        ColdScript(300, 30_000).use { script ->
            val id = "r5-deadline"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.guest = { error("no guest may be asked before the deadline") }
            val start = System.nanoTime()
            val failure = io.resolve(id, timeout = 7_000L).exceptionOrNull()
            val took = millisSince(start)
            assertTrue("$failure", failure is SocketTimeoutException)
            assertTrue("took $took ms", took in 7_000..8_000)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
        }
    }

    @Test fun twoPlaysWaitingAtOnceShareOneEvaluation() = runBlocking {
        ColdScript(300, 6_000).use { script ->
            val first = Fixture(response("r5-a", opus))
            first.coldScript(script)
            val second = Fixture(response("r5-b", opus))
            second.coldScript(script)
            val start = System.nanoTime()
            val a = async(Dispatchers.Default) { first.resolve("r5-a", timeout = 30_000L) }
            val b = async(Dispatchers.Default) { second.resolve("r5-b", timeout = 30_000L) }
            assertEquals(WEB_REMIX.clientName, outcomeOf(a.await()))
            assertEquals(WEB_REMIX.clientName, outcomeOf(b.await()))
            val took = millisSince(start)
            assertTrue("took $took ms", took in 6_000..8_000)
            assertEquals(1, script.evaluations.get())
            assertEquals(listOf(WEB_REMIX), first.calls.map { it.client })
            assertEquals(listOf(WEB_REMIX), second.calls.map { it.client })
        }
    }

    // ---- r6: the cold fetch of the player script outlasts the 4 s cap ----
    // Projector 2026-12-16 22:29-22:34, r5 and r4b alike, on RESUME, LIST and a second play in the same process:
    // CANDIDATE MAIN, then SIGNED_MISSING 4.00x s later with no SCRIPT_WAIT, then VISION UNPLAYABLE, and the song
    // stopped. The Java heap was 9-13 MiB, so no evaluation ran (one peaks near 174 MiB). What these tests model, and
    // the code shows, is a lookup still fetching base.js on its own thread: nothing evaluated, so the r5 wait never
    // began, and the cap's cancellation dropped what had come in, so every play began the fetch again. That the device
    // spent those 4 s in this fetch, and not in DNS, a connect or the queue, is not proven: its SCRIPT_LOAD line says.

    /** [diagnose] with each line's time since the start in front, printed for the before and after timelines. */
    private suspend fun Fixture.timeline(id: String, entry: TvEvidence.Entry, run: suspend Fixture.() -> Unit): List<String> {
        val start = System.nanoTime()
        val window = TvEvidence.Window(1, Long.MAX_VALUE, id, entry)
        val lines = java.util.concurrent.CopyOnWriteArrayList<String>()
        val daily = TvEvidence.Daily(id, 1, window, { window }, TvEvidence.Baseline { 0L }) { line ->
            assertTrue(line, anonymousLine.matches(line))
            for (secret in listOf(id, "fixture", "googlevideo", "private", "Song", "channel"))
                assertFalse(line, line.contains(secret))
            lines += "+${millisSince(start)} ${line.substringAfter(" stage=")}"
        }
        try {
            withContext(daily) { run() }
        } finally {
            println("timeline ${entry.name}\n" + lines.joinToString("\n"))
        }
        return lines
    }

    private fun List<String>.untimed() = map { it.substringAfter(' ') }

    @Test fun aColdFetchPastTheCapIsWaitedForAndMainPlaysThenTheNextPlayWaitsForNothing() = runBlocking {
        for (entry in listOf(TvEvidence.Entry.RESUME, TvEvidence.Entry.LIST)) ColdScript(6_000, 3_000).use { script ->
            val id = "r6-first-${entry.name}"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            var result: Result<YTPlayerUtils.PlaybackData>? = null
            val start = System.nanoTime()
            val timed = io.timeline(id, entry) { result = resolve(id, timeout = 30_000L) }
            val took = millisSince(start)
            val lines = timed.untimed()
            val log = timed.joinToString("\n")
            assertEquals("$entry\n$log", WEB_REMIX.clientName, outcomeOf(result!!))
            // The 6 s fetch and the 3 s evaluation, then the token and the probes: about 9 s, all of it on main.
            assertTrue("$entry took $took ms\n$log", took in 9_000..11_000)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertEquals(listOf(id), io.parses)
            assertEquals(1, script.fetches.get())
            assertEquals(1, script.evaluations.get())
            assertInOrder(listOf("CANDIDATE src=MAIN kind=PRIMARY url=SIGNED", "SCRIPT_LOAD src=MAIN at=CAP lead=true done=false",
                "SCRIPT_WAIT src=MAIN", "SCRIPT_LOAD src=MAIN at=END lead=true done=true", "STREAM src=MAIN", "AUDIO_OK src=MAIN",
                "SELECTED src=MAIN"), lines)
            val cap = lines.single { it.startsWith("SCRIPT_LOAD src=MAIN at=CAP") }
            assertTrue(cap, Regex(""" queuedMs=\d+ step=SCRIPT fetching=1 loadMs=(39\d\d|4\d\d\d) heapCheckMs=0 iframeMs=0 scriptMs=(39\d\d|4\d\d\d) evalMs=0 scriptKib=0$""")
                .containsMatchIn(cap))
            // When the wait ends the load has ended too, and the line splits it: about 6 s of fetch, 3 s of evaluation.
            val end = lines.single { it.startsWith("SCRIPT_LOAD src=MAIN at=END") }
            assertTrue(end, Regex(""" step=DONE fetching=0 loadMs=9\d\d\d heapCheckMs=0 iframeMs=0 scriptMs=6\d\d\d evalMs=3000 scriptKib=2900$""")
                .containsMatchIn(end))
            assertTrue(log, lines.none { it.startsWith("SIGNED_MISSING") || it.startsWith("LEAD_TIMEOUT") })

            // The same process: the next play finds the solver and waits for nothing.
            val next = "r6-next-${entry.name}"
            io.main = response(next, opus)
            io.guest = { null }
            val warm = System.nanoTime()
            val warmLines = io.diagnose(next) { assertEquals(WEB_REMIX.clientName, outcomeOf(resolve(next))) }
            assertTrue(millisSince(warm) < 1_000)
            assertTrue(warmLines.none { it.startsWith("SCRIPT_WAIT") || it.startsWith("SCRIPT_LOAD") })
            assertEquals(1, script.fetches.get())
        }
    }

    @Test fun aTrackChangeWhileTheFetchIsWaitedForStopsAtOnceAndTheNextSongIsWaitedForToo() = runBlocking {
        ColdScript(8_000, 3_000).use { script ->
            val io = Fixture(response("r6-old", opus))
            io.coldScript(script)
            io.guest = { if (it == visionos) refused("r6-old", "UNPLAYABLE") else null }
            val old = async(Dispatchers.Default) { io.resolve("r6-old", timeout = 30_000L) }
            delay(5_500)
            assertFalse("the old song gave up while its fetch still ran", old.isCompleted)
            val stop = System.nanoTime()
            old.cancelAndJoin()
            assertTrue(millisSince(stop) < 500)
            assertTrue(old.isCancelled)
            // The cancelled lookup dropped its fetch: nothing evaluates, nothing was probed, no guest was asked.
            delay(200)
            assertNull(script.load())
            assertEquals(0, script.evaluations.get())
            assertTrue(io.probes.isEmpty())
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })

            // The next song fetches again, and its own wait covers that fetch and the evaluation.
            io.main = response("r6-new", opus)
            io.guest = { if (it == visionos) refused("r6-new", "UNPLAYABLE") else null }
            val start = System.nanoTime()
            val lines = io.diagnose("r6-new") {
                assertEquals(WEB_REMIX.clientName, outcomeOf(resolve("r6-new", timeout = 30_000L)))
            }
            val took = millisSince(start)
            assertTrue("took $took ms\n${lines.joinToString("\n")}", took in 11_000..13_000)
            assertEquals(2, script.fetches.get())
            assertEquals(1, script.evaluations.get())
            assertInOrder(listOf("SCRIPT_WAIT src=MAIN", "SELECTED src=MAIN"), lines)
            // The old song never comes back: once all is done, only the new song was probed and asked for.
            delay(500)
            assertEquals(2, io.probes.size)
            assertEquals(listOf("r6-old", "r6-new"), io.parses)
            assertEquals(listOf(WEB_REMIX, WEB_REMIX), io.calls.map { it.client })
        }
    }

    @Test fun aRefusalOrALimitOfTheFetchDuringTheWaitStopsWithoutARetryOrAnotherClient() = runBlocking {
        for (code in listOf(403, 429)) {
            val id = "r6-refused-$code"
            val failure = lookupRefusal(code)
            val io = Fixture(response(id, opus))
            val since = System.nanoTime()
            io.parser = { delay(6_000); throw failure }
            io.load = { millisSince(since).let { scriptLoad(TvScriptLoad.Step.SCRIPT, it, script = it, kib = 1_200) } }
            io.guest = { response(id, guestDirect) }
            val start = System.nanoTime()
            val lines = io.diagnose(id) {
                assertEquals("$code", "MAIN_LOOKUP", outcomeOf(resolve(id, timeout = 30_000L)))
            }
            val took = millisSince(start)
            assertTrue("$code took $took ms", took in 6_000..7_000)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertEquals(listOf(id), io.parses)
            assertTrue(io.probes.isEmpty())
            assertInOrder(listOf("SCRIPT_LOAD src=MAIN at=CAP lead=true done=false", "SCRIPT_WAIT src=MAIN",
                "SCRIPT_LOAD src=MAIN at=END lead=true done=true"), lines)
        }
    }

    @Test fun aFetchThatOutlastsTheWindowEndsMainsWaitThereAndAGuestRefusalStands() = runBlocking {
        ColdScript(25_000, 3_000).use { script ->
            val id = "r6-long-fetch"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            var result: Result<YTPlayerUtils.PlaybackData>? = null
            val start = System.nanoTime()
            val lines = io.diagnose(id) { result = resolve(id, timeout = 30_000L) }
            val took = millisSince(start)
            assertEquals("UNPLAYABLE", outcomeOf(result!!))
            // 18 s from the start of the fetch, where the load began.
            assertTrue("took $took ms", took in 18_000..19_500)
            assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
            assertEquals(0, script.evaluations.get())
            assertInOrder(listOf("CANDIDATE src=MAIN kind=PRIMARY url=SIGNED", "SCRIPT_LOAD src=MAIN at=CAP lead=true done=false",
                "SCRIPT_WAIT src=MAIN", "SCRIPT_LOAD src=MAIN at=END lead=true done=false", "SIGNED_MISSING src=MAIN",
                "UNPLAYABLE src=VISION"), lines)
            val end = lines.single { it.startsWith("SCRIPT_LOAD src=MAIN at=END") }
            assertTrue(end, Regex(""" step=SCRIPT fetching=1 loadMs=1[89]\d\d\d """).containsMatchIn(end))
            assertTrue(lines.none { it.startsWith("LEAD_TIMEOUT") })
        }
    }

    @Test fun outsideTheSignedLeadTurnASlowFetchKeepsItsCap() = runBlocking {
        ColdScript(6_000, 3_000).use { script ->
            val id = "r6-guest-fetch"
            val io = Fixture(response(id, opus))
            io.signedIn = false
            io.coldScript(script)
            io.guest = { if (it == visionos) response(id, opus) else null }
            val start = System.nanoTime()
            val lines = io.diagnose(id) { resolve(id, timeout = 30_000L) }
            val took = millisSince(start)
            val log = lines.joinToString("\n")
            assertTrue("took $took ms\n$log", took in 8_000..9_500)
            assertEquals(log, 2, lines.count { it.startsWith("SIGNED_MISSING src=") })
            assertTrue(log, lines.none { it.startsWith("SCRIPT_WAIT") })
            assertEquals(log, 2, lines.count { it.startsWith("SCRIPT_LOAD") && it.contains(" at=CAP ") && it.contains(" step=SCRIPT ") })
            assertEquals(0, script.evaluations.get())
        }
    }

    @Test fun theResolutionDeadlineStillEndsAWaitForTheFetch() = runBlocking {
        ColdScript(30_000, 3_000).use { script ->
            val id = "r6-deadline"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.guest = { error("no guest may be asked before the deadline") }
            val start = System.nanoTime()
            val failure = io.resolve(id, timeout = 7_000L).exceptionOrNull()
            val took = millisSince(start)
            assertTrue("$failure", failure is SocketTimeoutException)
            assertTrue("took $took ms", took in 7_000..8_000)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            delay(200)
            assertNull("the fetch was dropped with the lookup", script.load())
        }
    }

    // review r6 N2. An evaluation running at the cap keeps r5's window, from its own start: a fast fetch and a long
    // evaluation (the r4b projector's shape) still play main. Timed from the start of the load, it stopped at 18 s.
    @Test fun aFastFetchAndALongEvaluationKeepTheWindowFromTheEvaluationStart() = runBlocking {
        ColdScript(1_500, 17_000).use { script ->
            val id = "r6-long-eval"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            var result: Result<YTPlayerUtils.PlaybackData>? = null
            val start = System.nanoTime()
            val lines = io.diagnose(id) { result = resolve(id, timeout = 30_000L) }
            val took = millisSince(start)
            val log = lines.joinToString("\n")
            assertEquals(log, WEB_REMIX.clientName, outcomeOf(result!!))
            // The evaluation ends at 18.5 s, inside its window (1.5 s + 18 s).
            assertTrue("took $took ms\n$log", took in 18_400..20_500)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            val cap = lines.single { it.startsWith("SCRIPT_LOAD src=MAIN at=CAP") }
            assertTrue(cap, cap.contains(" step=EVAL "))
        }
    }

    // review r6 round 2 N1. A fetch just past the cap starts the evaluation late in the fetch's window. When that window
    // ends with the evaluation running, main waits on for it, up to 18 s from its start and never past the cap plus
    // the window (22 s from the ask), the r5 envelope.
    @Test fun anEvaluationStillRunningWhenTheFetchWindowEndsIsWaitedForWithinTheEnvelope() = runBlocking {
        ColdScript(4_500, 14_000).use { script ->
            val id = "r6-late-eval"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            var result: Result<YTPlayerUtils.PlaybackData>? = null
            val start = System.nanoTime()
            val lines = io.diagnose(id) { result = resolve(id, timeout = 30_000L) }
            val took = millisSince(start)
            val log = lines.joinToString("\n")
            assertEquals(log, WEB_REMIX.clientName, outcomeOf(result!!))
            // The fetch window ends at 18 s, the evaluation at 18.5 s.
            assertTrue("took $took ms\n$log", took in 18_400..20_500)
            assertEquals(listOf(WEB_REMIX), io.calls.map { it.client })
            assertEquals(1, script.evaluations.get())
            assertInOrder(listOf("SCRIPT_LOAD src=MAIN at=CAP lead=true done=false", "SCRIPT_WAIT src=MAIN",
                "SCRIPT_LOAD src=MAIN at=END lead=true done=true", "SELECTED src=MAIN"), lines)
        }
        // A fetch of 10 s: at 18 s the evaluation has run 8 s, so its own 18 s would reach 28 s. The envelope ends it at 22 s.
        ColdScript(10_000, 30_000).use { script ->
            val id = "r6-late-eval-long"
            val io = Fixture(response(id, opus))
            io.coldScript(script)
            io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
            var result: Result<YTPlayerUtils.PlaybackData>? = null
            val start = System.nanoTime()
            val lines = io.diagnose(id) { result = resolve(id, timeout = 30_000L) }
            val took = millisSince(start)
            val log = lines.joinToString("\n")
            assertEquals(log, "UNPLAYABLE", outcomeOf(result!!))
            // 22 s from the ask, then the refused guest.
            assertTrue("took $took ms\n$log", took in 22_000..23_500)
            assertEquals(1, script.evaluations.get())
            assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
            assertInOrder(listOf("SCRIPT_WAIT src=MAIN", "SCRIPT_LOAD src=MAIN at=END lead=true done=false",
                "SIGNED_MISSING src=MAIN", "UNPLAYABLE src=VISION"), lines)
            val end = lines.single { it.startsWith("SCRIPT_LOAD src=MAIN at=END") }
            assertTrue(end, end.contains(" step=EVAL "))
        }
    }

    @Test fun aLateCapReadCannotRestartTheScriptWindow() = runBlocking {
        val id = "late-cap"
        val io = Fixture(response(id, opus))
        val release = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        io.parser = {
            withContext(NonCancellable) { release.await() }
            finished.complete(Unit)
            signedUrl
        }
        // Model a delayed cap observation. The evaluation has just started when the reader resumes.
        val start = System.nanoTime()
        io.load = {
            val remaining = 7_000L - millisSince(start)
            if (remaining > 0) runBlocking { delay(remaining) }
            val elapsed = millisSince(start)
            scriptLoad(TvScriptLoad.Step.EVAL, elapsed, elapsed - 7_000, script = 7_000)
        }
        io.guest = { refused(id, "UNPLAYABLE") }
        try {
            val result = io.resolve(id, timeout = 30_000L)
            val took = millisSince(start)
            assertEquals("UNPLAYABLE", outcomeOf(result))
            assertTrue("late cap took $took ms", took in 22_000..23_500)
            assertEquals(listOf(WEB_REMIX, visionos), io.calls.map { it.client })
        } finally {
            release.complete(Unit)
            withTimeout(2_000) { finished.await() }
        }
        assertTrue(io.probes.isEmpty())
        val next = Fixture(response("next", direct))
        assertEquals(WEB_REMIX.clientName, outcomeOf(next.resolve("next")))
    }

    // review r6 N1. A fetch is the lookup's own, so its window runs from its own ask. Another lookup's load that has
    // run for 17 s (a fetch of an earlier song stuck in a connect that ignores the interrupt) does not cut it short.
    @Test fun anOlderLoadOfAnotherLookupDoesNotShortenTheWaitForThisFetch() = runBlocking {
        val id = "r6-stale"
        val io = Fixture(response(id, opus))
        val since = System.nanoTime() - 17_000_000_000L
        io.parser = { delay(6_000); signedUrl }
        io.load = { millisSince(since).let { scriptLoad(TvScriptLoad.Step.SCRIPT, it, script = it, loading = 2) } }
        io.guest = { if (it == visionos) refused(id, "UNPLAYABLE") else null }
        var result: Result<YTPlayerUtils.PlaybackData>? = null
        val start = System.nanoTime()
        val lines = io.diagnose(id) { result = resolve(id, timeout = 30_000L) }
        val took = millisSince(start)
        val log = lines.joinToString("\n")
        assertEquals(log, WEB_REMIX.clientName, outcomeOf(result!!))
        assertTrue("took $took ms\n$log", took in 6_000..7_500)
        assertInOrder(listOf("SCRIPT_LOAD src=MAIN at=CAP", "SCRIPT_WAIT src=MAIN", "SELECTED src=MAIN"), lines)
    }
}

private fun scriptLoad(step: TvScriptLoad.Step, millis: Long, stepMillis: Long = millis, script: Long = 0,
                       eval: Long = 0, kib: Long = 0, loading: Int = 1) =
    TvScriptLoad(step, millis, stepMillis, 0, 0, script, eval, kib, loading)
