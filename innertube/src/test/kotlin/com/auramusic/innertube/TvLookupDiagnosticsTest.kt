package com.auramusic.innertube

import com.auramusic.innertube.TvLookupNote.Cause
import com.auramusic.innertube.TvLookupNote.Phase
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.CancellationException

/**
 * Real NewPipeExtractor and Rhino against synthetic player scripts, served by a fake downloader.
 * Nothing here opens a socket. The fake answers the two fixture URLs and throws for anything else.
 */
class TvLookupDiagnosticsTest {
    private val videoId = "synthetic01"
    private val streamUrl = "https://media.invalid/stream?id=$videoId&n=n1234&x=1"

    private class FakeDownloader(private val bodies: Map<String, String>) : Downloader() {
        var requests = 0
        val unexpected = mutableListOf<String>()

        // Behaves like NewPipeDownloaderImpl for the active lookup: the gate, then the wire, then the script check.
        override fun execute(request: Request): Response {
            requests++
            val lookup = TvLookup.active()
            lookup?.beforeRequest()
            val body = bodies[request.url()] ?: run {
                unexpected += request.url()
                throw IOException("unexpected request")
            }
            lookup?.response(200)
            if (request.url().endsWith("/base.js")) lookup?.checkScript(200, body, false)
            return Response(200, "OK", emptyMap(), body, request.url())
        }
    }

    private fun resource(name: String) =
        TvLookupDiagnosticsTest::class.java.getResourceAsStream("/tvlookup/$name")!!.bufferedReader().use { it.readText() }

    private fun downloader(player: String) = FakeDownloader(mapOf(
        "https://www.youtube.com/iframe_api" to resource("iframe_api.js"),
        "https://www.youtube.com/s/player/synth001/player_ias.vflset/en_GB/base.js" to resource(player),
    ))

    private fun format(cipher: String?) = Format(
        itag = 251, url = null, mimeType = "audio/webm; codecs=\"opus\"", bitrate = 1, width = null, height = null,
        contentLength = 1, quality = "tiny", fps = null, qualityLabel = null, averageBitrate = null, audioQuality = null,
        approxDurationMs = null, audioSampleRate = null, audioChannels = null, loudnessDb = null, lastModified = null,
        signatureCipher = cipher, cipher = null, audioTrack = null,
    )

    private val signed = "s=abcdefghij&sp=sig&url=" + URLEncoder.encode(streamUrl, "UTF-8")
    private val withoutParam = "s=abcdefghij&url=" + URLEncoder.encode(streamUrl, "UTF-8")

    private fun resolve(fake: Downloader, format: Format = format(signed)) =
        TvLookup(Phase.FORMAT).run { NewPipeUtils(fake).resolveUrl(format, videoId, tv = true) }

    // The phone path: no lookup, and NewPipeExtractor's own player manager. The synthetic players of this
    // class have the shapes that NewPipe's patterns look for, so they exercise that path and not the TV one.
    private fun resolvePhone(fake: Downloader, format: Format = format(signed)) =
        NewPipeUtils(fake).resolveUrl(format, videoId, tv = false)

    private fun failureOf(block: () -> Any?): Throwable {
        try { block() } catch (e: Throwable) { return e }
        throw AssertionError("expected a failure")
    }

    private fun noteOf(failure: Throwable): TvLookupNote {
        assertTrue(failure.toString(), failure is TvLookupParseFailure)
        val note = (failure as TvLookupParseFailure).note
        assertNotNull(note)
        return note!!
    }

    @Before @After fun clear() = YoutubeJavaScriptPlayerManager.clearAllCaches()

    @Test fun okScriptReturnsTheSignedUrlWithTheDeobfuscatedValuesOnThePhonePath() {
        val fake = downloader("player-ok.js")
        val url = resolvePhone(fake)!!
        assertTrue(url, url.contains("sig=hjfedcba"))
        assertTrue(url, url.contains("n=4321n"))
        assertFalse(url, url.contains("n=n1234"))
        assertTrue(fake.unexpected.toString(), fake.unexpected.isEmpty())
    }

    @Test fun aPlayerNewPipeCannotReadGivesNullOnThePhonePathAndItsCachedRepeatAsksNothing() {
        val fake = downloader("player-nomatch.js")
        assertNull(resolvePhone(fake))
        val requestsAfterFirst = fake.requests
        assertTrue(requestsAfterFirst > 0)

        assertNull(resolvePhone(fake))
        assertEquals(requestsAfterFirst, fake.requests)
        assertTrue(fake.unexpected.isEmpty())
    }

    @Test fun missingSignatureParameterIsAFieldFailure() {
        val fake = downloader("player-ok.js")
        val note = noteOf(failureOf { resolve(fake, format(withoutParam)) })
        assertEquals(Phase.PARAM_FIELD, note.phase)
        assertEquals(Cause.FIELD, note.cause)
        assertFalse(note.repeat)
        assertEquals(0, fake.requests)
    }

    @Test fun engineErrorsAreALookupFailureNotACrash() {
        val errors = listOf<() -> Throwable>(
            { ExceptionInInitializerError(IllegalStateException("synthetic")) },
            { NoClassDefFoundError("synthetic") },
            { NoSuchMethodError("synthetic") },
        )
        for (make in errors) {
            val error = make()
            val note = noteOf(failureOf { TvLookup(Phase.SIGNATURE).run { throw error } })
            assertEquals(error.toString(), Phase.SIGNATURE, note.phase)
            assertEquals(error.toString(), Cause.ENGINE, note.cause)
        }
    }

    @Test fun anEngineErrorBehindAnExceptionIsStillTheEngine() {
        val wrapped = ParsingException("outer", NoClassDefFoundError("synthetic"))
        val note = noteOf(failureOf { TvLookup(Phase.SIGNATURE).run { throw wrapped } })
        assertEquals(Cause.ENGINE, note.cause)
    }

    @Test fun aLatchedRefusalBeatsAnEngineError() {
        val lookup = TvLookup(Phase.SIGNATURE)
        val failure = failureOf {
            lookup.run {
                try { lookup.response(403) } catch (_: TvStreamDenied) {}
                throw NoClassDefFoundError("synthetic")
            }
        }
        assertTrue(failure.toString(), failure is TvStreamDenied)
    }

    private fun refusalOf(error: Error): TvLookupNote.Problem {
        val failure = failureOf { TvLookup(Phase.SIGNATURE).run { throw error } }
        assertTrue(failure.toString(), failure is TvStreamDenied)
        return (failure as TvStreamDenied).note!!.problem
    }

    @Test fun anEngineErrorThatWrapsARefusalStopsLikeTheRefusal() {
        assertEquals(TvLookupNote.Problem.LOGIN,
            refusalOf(ExceptionInInitializerError(SignInConfirmNotBotException("synthetic"))))
        assertEquals(TvLookupNote.Problem.CHALLENGE,
            refusalOf(ExceptionInInitializerError(ReCaptchaException("synthetic", "https://media.invalid/"))))
        assertEquals(TvLookupNote.Problem.RESTRICTED,
            refusalOf(ExceptionInInitializerError(AgeRestrictedContentException("synthetic"))))
    }

    @Test fun anErrorWhoseChainHoldsCancellationOrInterruptionRethrowsIt() {
        val cancelled = CancellationException("synthetic")
        assertSame(cancelled, failureOf { TvLookup(Phase.SIGNATURE).run { throw ExceptionInInitializerError(cancelled) } })
        val interrupted = InterruptedException("synthetic")
        assertSame(interrupted, failureOf { TvLookup(Phase.SIGNATURE).run { throw ExceptionInInitializerError(interrupted) } })
    }

    @Test fun otherErrorsStillPropagateUnchanged() {
        val errors = listOf<Error>(OutOfMemoryError("synthetic"), StackOverflowError("synthetic"), AssertionError("synthetic"))
        for (error in errors) {
            assertSame(error, failureOf { TvLookup(Phase.SIGNATURE).run { throw error } })
        }
    }

    @Test fun cancellationAndInterruptionKeepTheirPrecedence() {
        val cancelled = CancellationException("synthetic")
        assertSame(cancelled, failureOf { TvLookup(Phase.SIGNATURE).run { throw ParsingException("outer", cancelled) } })
        val interrupted = InterruptedException("synthetic")
        assertSame(interrupted, failureOf { TvLookup(Phase.SIGNATURE).run { throw ParsingException("outer", interrupted) } })
    }

    private fun causeOf(failure: Throwable) = noteOf(failureOf { TvLookup(Phase.SIGNATURE).run { throw failure } }).cause

    @Test fun newPipeConstantsMapToTheirCauseAndTheDeepestOneWins() {
        val constants = listOf(
            "Could not find deobfuscation function with any of the known patterns" to Cause.SIG_PATTERN,
            "Could not parse deobfuscation function" to Cause.SIG_FUNCTION,
            "Could not get signature parameter deobfuscation JavaScript function" to Cause.SIG_FUNCTION,
            "Could not run signature parameter deobfuscation JavaScript function" to Cause.SIG_RUN,
            "Could not find deobfuscation function with any of the known patterns in the base JavaScript player code" to Cause.N_FUNCTION,
            "Could not get throttling parameter deobfuscation JavaScript function" to Cause.N_FUNCTION,
            "Could not run throttling parameter deobfuscation JavaScript function" to Cause.N_RUN,
            "The extracted and built JavaScript URL is invalid" to Cause.SCRIPT,
            "Could not fetch IFrame resource" to Cause.SCRIPT,
            "IFrame resource didn't provide JavaScript base player's hash" to Cause.SCRIPT,
            "Could not fetch embedded watch page" to Cause.SCRIPT,
            "Embedded watch page didn't provide JavaScript base player's URL" to Cause.SCRIPT,
            "Could not get JavaScript base player's code" to Cause.SCRIPT,
        )
        for ((message, cause) in constants) assertEquals(message, cause, causeOf(ParsingException(message)))

        val wrapped = ParsingException("Could not get signature parameter deobfuscation JavaScript function",
            ParsingException("Could not parse deobfuscation function",
                ParsingException("Could not find deobfuscation function with any of the known patterns",
                    IllegalStateException("pattern and script text would be here"))))
        assertEquals(Cause.SIG_PATTERN, causeOf(wrapped))
        assertEquals(Cause.SIG_RUN, causeOf(ParsingException("Could not run signature parameter deobfuscation JavaScript function",
            IllegalStateException("anything"))))
    }

    @Test fun aScriptFailureNamesItsCauseByTypeAndTheDeepestOneWins() {
        for (cause in listOf(Cause.BUILDER, Cause.EVAL, Cause.ENGINE, Cause.MEMORY, Cause.SIG_RUN, Cause.N_RUN, Cause.SCRIPT)) {
            assertEquals(cause.name, cause, causeOf(TvScriptFailure(cause, "synthetic")))
        }
        // The message is never read: the same words on a failure that is not a TvScriptFailure name nothing.
        assertEquals(Cause.OTHER, causeOf(ParsingException("synthetic")))
        // A NewPipe constant around a script failure: the deeper element is the one that names the cause.
        assertEquals(Cause.BUILDER, causeOf(ParsingException("Could not parse deobfuscation function",
            TvScriptFailure(Cause.BUILDER, "synthetic"))))
        // A script failure around a NewPipe constant: again the deeper one.
        assertEquals(Cause.SIG_PATTERN, causeOf(TvScriptFailure(Cause.EVAL, "synthetic",
            ParsingException("Could not find deobfuscation function with any of the known patterns"))))
        // An engine error under a script failure is still the engine.
        assertEquals(Cause.ENGINE, causeOf(TvScriptFailure(Cause.EVAL, "synthetic", NoClassDefFoundError("synthetic"))))
    }

    @Test fun aMessageThatOnlyContainsAConstantIsNotMatched() {
        val lookalike = "Could not fetch embedded watch page for synthetic01"
        assertEquals(Cause.OTHER, causeOf(ParsingException(lookalike)))
        // The same constant on a class that is not a ParsingException is not NewPipe's.
        assertEquals(Cause.OTHER, causeOf(IllegalStateException("Could not fetch IFrame resource", ParsingException("other"))))
    }

    @Test fun repeatFollowsInstanceIdentityNotEquality() {
        val same = ParsingException("synthetic")
        assertFalse(noteOf(failureOf { TvLookup(Phase.SIGNATURE).run { throw same } }).repeat)
        assertTrue(noteOf(failureOf { TvLookup(Phase.SIGNATURE).run { throw same } }).repeat)
        // Same class and message, new instance.
        assertFalse(noteOf(failureOf { TvLookup(Phase.SIGNATURE).run { throw ParsingException("synthetic") } }).repeat)
    }
}
