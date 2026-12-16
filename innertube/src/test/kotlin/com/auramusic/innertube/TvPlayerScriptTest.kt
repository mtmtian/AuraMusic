package com.auramusic.innertube

import com.auramusic.innertube.TvLookupNote.Cause
import com.auramusic.innertube.TvLookupNote.Phase
import com.auramusic.innertube.TvLookupNote.Problem
import com.auramusic.innertube.TvLookupNote.Wire
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import io.ktor.http.Url
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import java.io.IOException
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * The TV signed lookup, driven through its public entry NewPipeExtractor.tvStreamUrl. The player scripts are
 * synthetic (resources/tvplayer), served by a fake downloader that answers only the expected URLs, throws
 * for any other and counts every request. Nothing here opens a socket (the fetch tests that do are in
 * TvScriptFetchTest; the solver's own limits are in TvPlayerSolverLimitTest). Every expected value is written
 * out by hand from the transform that the fixture describes:
 *
 *   signature  "abcdefghij": reverse -> jihgfedcba, swap first and third -> hijgfedcba, drop the last -> hijgfedcb
 *   n          "n1234": reverse -> 4321n, append an underscore -> 4321n_
 */
class TvPlayerScriptTest {
    private val videoId = "synthetic01"
    private val iframeUrl = "https://www.youtube.com/iframe_api"
    private val scriptUrl = "https://www.youtube.com/s/player/synth001/player_ias.vflset/en_GB/base.js"
    private val streamUrl = "https://media.invalid/stream?id=$videoId&n=n1234&x=1"
    private val signedUrl = "https://media.invalid/stream?id=$videoId&n=4321n_&x=1&sig=hijgfedcb"
    private val mib = FakeHeap.MIB
    private val clock = FakeClock()

    private class Answer(val code: Int, val body: String, val html: Boolean = false, val failure: IOException? = null)

    /** Behaves like NewPipeDownloaderImpl for the active lookup: the gate, then the wire, then the script check. */
    private class FakeDownloader : Downloader() {
        val answers = mutableMapOf<String, Answer>()
        val requested = mutableListOf<String>()
        val unexpected = mutableListOf<String>()
        var afterScript: () -> Unit = {}
        var beforeAnswer: (String) -> Unit = {}

        override fun execute(request: Request): Response {
            val url = request.url()
            requested += url
            val lookup = TvLookup.active()
            lookup?.beforeRequest()
            beforeAnswer(url)
            val answer = answers[url] ?: run {
                unexpected += url
                throw IOException("unexpected request")
            }
            answer.failure?.let { failure ->
                lookup?.io(failure)
                throw failure
            }
            lookup?.response(answer.code)
            if (url.endsWith("/base.js")) lookup?.checkScript(answer.code, answer.body, answer.html)
            if (url.endsWith("/base.js")) afterScript()
            return Response(answer.code, "", emptyMap(), answer.body, url)
        }
    }

    private fun resource(path: String) =
        TvPlayerScriptTest::class.java.getResourceAsStream(path)!!.bufferedReader().use { it.readText() }

    private fun downloader(player: String, iframe: String = "iframe_api.js") = FakeDownloader().also {
        it.answers[iframeUrl] = Answer(200, resource("/tvplayer/$iframe"))
        it.answers[scriptUrl] = Answer(200, resource("/tvplayer/$player"))
    }

    private fun format(cipher: String?, url: String? = null) = Format(
        itag = 251, url = url, mimeType = "audio/webm; codecs=\"opus\"", bitrate = 1, width = null, height = null,
        contentLength = 1, quality = "tiny", fps = null, qualityLabel = null, averageBitrate = null, audioQuality = null,
        approxDurationMs = null, audioSampleRate = null, audioChannels = null, loudnessDb = null, lastModified = null,
        signatureCipher = cipher, cipher = null, audioTrack = null,
    )

    private fun cipher(s: String = "abcdefghij", sp: String = "sig", url: String = streamUrl) =
        "s=" + URLEncoder.encode(s, "UTF-8") + "&sp=$sp&url=" + URLEncoder.encode(url, "UTF-8")

    private fun lookup(fake: FakeDownloader, format: Format = format(cipher())): String? {
        NewPipe.init(fake)
        return NewPipeExtractor.tvStreamUrl(format, videoId)
    }

    private fun failureOf(block: () -> Any?): Throwable {
        try { block() } catch (e: Throwable) { return e }
        throw AssertionError("expected a failure")
    }

    private fun noteOf(failure: Throwable): TvLookupNote {
        val note = when (failure) {
            is TvLookupParseFailure -> failure.note
            is TvLookupIo -> failure.note
            else -> throw AssertionError(failure.toString())
        }
        assertNotNull(note)
        return note!!
    }

    @Before fun setUp() {
        // The real extractor is built once. Every test then puts its own fake downloader under it.
        NewPipeExtractor.init()
        TvPlayerScript.reset()
        // Not about the heap or the clock: the Gradle test worker's own heap and the real time must not decide
        // these tests. The ones that are about them put their own under the lookup.
        TvPlayerScript.heap = FakeHeap.roomy()
        TvPlayerScript.clock = clock
        YoutubeJavaScriptPlayerManager.clearAllCaches()
    }

    @After fun tearDown() {
        Thread.interrupted()
        TvPlayerScript.reset()
        YoutubeJavaScriptPlayerManager.clearAllCaches()
    }

    // ---- what a signed format gives ----

    @Test fun aSignedFormatGetsTheSignatureAndTheTransformedN() {
        val fake = downloader("player-ok.js")
        assertEquals(signedUrl, lookup(fake))
        assertEquals(listOf(iframeUrl, scriptUrl), fake.requested)
        assertTrue(fake.unexpected.toString(), fake.unexpected.isEmpty())
    }

    @Test fun oneEvaluationServesEveryLaterLookup() {
        val fake = downloader("player-ok.js")
        assertEquals(signedUrl, lookup(fake))
        assertEquals(2, fake.requested.size)
        assertEquals(signedUrl, lookup(fake))
        assertEquals(2, fake.requested.size)
        // Another signature and another n, still from the one evaluation.
        val other = "https://media.invalid/stream?id=$videoId&n=abcd&x=2"
        assertEquals("https://media.invalid/stream?id=$videoId&n=dcba_&x=2&sig=hijgfedcb",
            lookup(fake, format(cipher(url = other))))
        assertEquals(2, fake.requested.size)
    }

    @Test fun decoysWhoseNamesEndWithTheBuilderNameAreNotTheBuilder() {
        // player-ok.js defines NkG before and MkG after the real builder kG, on its line. Both answer DECOY.
        val fake = downloader("player-ok.js")
        val url = lookup(fake)!!
        assertFalse(url, url.contains("DECOY"))
        assertTrue(url, url.contains("sig=hijgfedcb"))
    }

    @Test fun theSignatureGoesIntoTheParameterThatSpNamesAndSurvivesSpecialCharacters() {
        val fake = downloader("player-ok.js")
        // "ab%c=de": reverse -> ed=c%ba, swap first and third -> =dec%ba, drop the last -> =dec%b
        val url = lookup(fake, format(cipher(s = "ab%c=de", sp = "alt")))!!
        val parameters = Url(url).parameters
        assertEquals("=dec%b", parameters["alt"])
        assertNull(url, parameters["sig"])
        assertEquals("4321n_", parameters["n"])
        assertEquals("synthetic01", parameters["id"])
        assertEquals("1", parameters["x"])
    }

    // ---- a direct URL ----

    @Test fun aDirectUrlWithoutNIsReturnedUntouchedWithoutAnyRequest() {
        val fake = downloader("player-ok.js")
        for (direct in listOf(
            "https://media.invalid/stream?id=$videoId&x=1",
            "https://media.invalid/stream?id=$videoId&nn=n1234&an=n1234&x=1",
            "https://media.invalid/n=1/stream?id=$videoId",
        )) {
            assertEquals(direct, lookup(fake, format(null, url = direct)))
        }
        assertTrue(fake.requested.toString(), fake.requested.isEmpty())
    }

    @Test fun aDirectUrlWithNGetsOnlyThatValueReplaced() {
        val fake = downloader("player-ok.js")
        assertEquals("https://media.invalid/stream?x=%2Fa%20b&n=4321n_&y=2",
            lookup(fake, format(null, url = "https://media.invalid/stream?x=%2Fa%20b&n=n1234&y=2")))
        assertEquals("https://media.invalid/stream?n=4321n_&y=2",
            lookup(fake, format(null, url = "https://media.invalid/stream?n=n1234&y=2")))
        assertEquals(listOf(iframeUrl, scriptUrl), fake.requested)
    }

    // ---- the heap ----
    // Two gates, both before anything is fetched. HEAP_LIMIT: a process heap limit under 256 MiB (268435456
    // bytes) can never compile the script, so that is kept for the process. HEAP_LOW: less than 160 MiB free
    // (limit - (total - free)) now; never kept, because memory comes back. The second is measured again after
    // the fetch, right before the evaluation.

    @Test fun belowTheHeapLimitNothingIsFetchedOrEvaluatedAndTheRepeatIsRecognised() {
        val fake = downloader("player-ok.js")
        TvPlayerScript.heap = FakeHeap.withFree(200 * mib, max = 268_435_455L)
        val first = noteOf(failureOf { lookup(fake) })
        assertEquals(Problem.PARSE, first.problem)
        assertEquals(Phase.SIGNATURE, first.phase)
        assertEquals(Cause.HEAP_LIMIT, first.cause)
        assertFalse(first.repeat)
        assertEquals(Wire.UNSEEN, first.wire)
        assertTrue(fake.requested.toString(), fake.requested.isEmpty())

        val second = noteOf(failureOf { lookup(fake) })
        assertEquals(Phase.SIGNATURE, second.phase)
        assertEquals(Cause.HEAP_LIMIT, second.cause)
        assertTrue(second.repeat)
        assertEquals(Wire.UNSEEN, second.wire)
        assertTrue(fake.requested.toString(), fake.requested.isEmpty())
    }

    @Test fun atExactlyTheHeapLimitTheLookupWorks() {
        val fake = downloader("player-ok.js")
        TvPlayerScript.heap = FakeHeap.withFree(200 * mib, max = 268_435_456L)
        assertEquals(signedUrl, lookup(fake))
        assertEquals(listOf(iframeUrl, scriptUrl), fake.requested)
    }

    @Test fun aDirectUrlWithoutNNeedsNoScriptAndSoNoHeapButOneWithNDoes() {
        val fake = downloader("player-ok.js")
        TvPlayerScript.heap = FakeHeap.withFree(200 * mib, max = 268_435_455L)
        val direct = "https://media.invalid/stream?id=$videoId&x=1"
        assertEquals(direct, lookup(fake, format(null, url = direct)))
        assertTrue(fake.requested.toString(), fake.requested.isEmpty())

        val note = noteOf(failureOf { lookup(fake, format(null, url = streamUrl)) })
        assertEquals(Phase.THROTTLE, note.phase)
        assertEquals(Cause.HEAP_LIMIT, note.cause)
        assertTrue(fake.requested.toString(), fake.requested.isEmpty())
    }

    @Test fun lowFreeHeapBeforeTheFetchIsHeapLowWithNoRequestAndIsNotKept() {
        val fake = downloader("player-ok.js")
        // One byte under the 160 MiB that the compile needs.
        val heap = FakeHeap.withFree(160 * mib - 1).also { TvPlayerScript.heap = it }
        val first = noteOf(failureOf { lookup(fake) })
        assertEquals(Problem.PARSE, first.problem)
        assertEquals(Phase.SIGNATURE, first.phase)
        assertEquals(Cause.HEAP_LOW, first.cause)
        assertFalse(first.repeat)
        assertEquals(Wire.UNSEEN, first.wire)
        assertTrue(fake.requested.toString(), fake.requested.isEmpty())

        // Not kept: the next lookup measures again, and fails as freshly as the first.
        val second = noteOf(failureOf { lookup(fake) })
        assertEquals(Cause.HEAP_LOW, second.cause)
        assertFalse(second.repeat)
        assertTrue(fake.requested.toString(), fake.requested.isEmpty())

        // The memory is back: the very next lookup works.
        heap.free = 400 * mib
        assertEquals(signedUrl, lookup(fake))
        assertEquals(listOf(iframeUrl, scriptUrl), fake.requested)
    }

    @Test fun lowFreeHeapAfterTheFetchIsHeapLowWithTwoRequestsAndNoEvaluationThenItRecovers() {
        val fake = downloader("player-ok.js")
        val heap = FakeHeap.roomy().also { TvPlayerScript.heap = it }
        // The memory goes while the script is on its way.
        fake.afterScript = { heap.free = 100 * mib }
        val first = noteOf(failureOf { lookup(fake) })
        assertEquals(Problem.PARSE, first.problem)
        assertEquals(Phase.SIGNATURE, first.phase)
        assertEquals(Cause.HEAP_LOW, first.cause)
        assertFalse(first.repeat)
        assertEquals(Wire.HTTP_OK, first.wire)
        assertEquals(listOf(iframeUrl, scriptUrl), fake.requested)
        assertTrue("no evaluation may have started", evaluationThreads().isEmpty())

        // Not kept either: with the memory back, the next lookup fetches again and works.
        fake.afterScript = {}
        heap.free = 400 * mib
        assertEquals(signedUrl, lookup(fake))
        assertEquals(listOf(iframeUrl, scriptUrl, iframeUrl, scriptUrl), fake.requested)
    }

    @Test fun oneCollectionIsAskedForBeforeHeapLowAndOnlyThen() {
        val fake = downloader("player-ok.js")
        val heap = FakeHeap.withFree(100 * mib).also { TvPlayerScript.heap = it }
        noteOf(failureOf { lookup(fake) })
        assertEquals(1, heap.collections)
        assertTrue(fake.requested.toString(), fake.requested.isEmpty())
    }

    @Test fun aCollectionThatGivesTheMemoryBackLetsTheLookupGoOn() {
        val fake = downloader("player-ok.js")
        val heap = FakeHeap.withFree(100 * mib).also { TvPlayerScript.heap = it }
        heap.onCollect = { heap.free = 400 * mib }
        assertEquals(signedUrl, lookup(fake))
        assertEquals(1, heap.collections)
        assertEquals(listOf(iframeUrl, scriptUrl), fake.requested)
    }

    @Test fun exactlyTheNeededFreeHeapWorksWithoutAnyCollection() {
        val fake = downloader("player-ok.js")
        // max - (total - free) = 512 - (400 - 48) = 160 MiB.
        val heap = FakeHeap(512 * mib, 400 * mib, 48 * mib).also { TvPlayerScript.heap = it }
        assertEquals(160 * mib, heap.available)
        assertEquals(signedUrl, lookup(fake))
        assertEquals(0, heap.collections)
        assertEquals(listOf(iframeUrl, scriptUrl), fake.requested)
    }

    // ---- the heap after an out of memory error ----

    @Test fun aRealOutOfMemoryIsKeptForTheCoolDownOnlyAndThenTheNextLookupStartsOver() {
        // "x".repeat(2147483647) in player-oom.js: an OutOfMemoryError on any heap, at once.
        val fake = downloader("player-oom.js")
        val first = noteOf(failureOf { lookup(fake) })
        assertEquals(Cause.MEMORY, first.cause)
        assertFalse(first.repeat)
        assertEquals(Wire.HTTP_OK, first.wire)
        assertEquals(2, fake.requested.size)

        // Inside the five minutes: the same instance, no request.
        clock.advanceSeconds(299)
        val inside = noteOf(failureOf { lookup(fake) })
        assertEquals(Cause.MEMORY, inside.cause)
        assertTrue(inside.repeat)
        assertEquals(Wire.UNSEEN, inside.wire)
        assertEquals(2, fake.requested.size)

        // After them: the heap is checked, the script is fetched and evaluated again, and a good one solves.
        clock.advanceSeconds(2)
        fake.answers[scriptUrl] = Answer(200, resource("/tvplayer/player-ok.js"))
        assertEquals(signedUrl, lookup(fake))
        assertEquals(listOf(iframeUrl, scriptUrl, iframeUrl, scriptUrl), fake.requested)
    }

    @Test fun aRepeatedOutOfMemoryAfterTheCoolDownIsANewFailureThatIsKeptAgain() {
        val fake = downloader("player-oom.js")
        noteOf(failureOf { lookup(fake) })
        clock.advanceSeconds(301)
        val again = noteOf(failureOf { lookup(fake) })
        assertEquals(Cause.MEMORY, again.cause)
        assertFalse(again.repeat)
        assertEquals(Wire.HTTP_OK, again.wire)
        assertEquals(4, fake.requested.size)
        assertTrue(noteOf(failureOf { lookup(fake) }).repeat)
        assertEquals(4, fake.requested.size)
    }

    // ---- the builder ----

    @Test fun aPlayerWithoutABuilderIsClassifiedAndItsCachedRepeatIsRecognised() {
        val fake = downloader("player-nobuilder.js")
        val first = noteOf(failureOf { lookup(fake) })
        assertEquals(Problem.PARSE, first.problem)
        assertEquals(Phase.SIGNATURE, first.phase)
        assertEquals(Cause.BUILDER, first.cause)
        assertFalse(first.repeat)
        assertEquals(Wire.HTTP_OK, first.wire)
        assertEquals(2, fake.requested.size)

        val second = noteOf(failureOf { lookup(fake) })
        assertEquals(Phase.SIGNATURE, second.phase)
        assertEquals(Cause.BUILDER, second.cause)
        assertTrue(second.repeat)
        assertEquals(Wire.UNSEEN, second.wire)
        assertEquals(2, fake.requested.size)
        assertTrue(fake.unexpected.isEmpty())
    }

    @Test fun twoCandidateBuildersAreNotGuessedBetween() {
        val fake = downloader("player-twobuilders.js")
        val note = noteOf(failureOf { lookup(fake) })
        assertEquals(Phase.SIGNATURE, note.phase)
        assertEquals(Cause.BUILDER, note.cause)
        assertFalse(note.repeat)
        assertEquals(Wire.HTTP_OK, note.wire)
        assertTrue(noteOf(failureOf { lookup(fake) }).repeat)
        assertEquals(2, fake.requested.size)
    }

    // ---- the evaluation ----

    @Test fun aPlayerThatThrowsWhileEvaluatingIsClassifiedAndCached() {
        val fake = downloader("player-throws.js")
        val first = noteOf(failureOf { lookup(fake) })
        assertEquals(Problem.PARSE, first.problem)
        assertEquals(Phase.SIGNATURE, first.phase)
        assertEquals(Cause.EVAL, first.cause)
        assertFalse(first.repeat)
        assertEquals(Wire.HTTP_OK, first.wire)

        val second = noteOf(failureOf { lookup(fake) })
        assertEquals(Cause.EVAL, second.cause)
        assertTrue(second.repeat)
        assertEquals(Wire.UNSEEN, second.wire)
        assertEquals(2, fake.requested.size)
    }

    @Test fun aStackOverflowWhileEvaluatingIsTheEngineAndCached() {
        val fake = downloader("player-overflow.js")
        val first = noteOf(failureOf { lookup(fake) })
        assertEquals(Problem.PARSE, first.problem)
        assertEquals(Cause.ENGINE, first.cause)
        assertFalse(first.repeat)
        assertEquals(Wire.HTTP_OK, first.wire)

        val second = noteOf(failureOf { lookup(fake) })
        assertEquals(Cause.ENGINE, second.cause)
        assertTrue(second.repeat)
        assertEquals(Wire.UNSEEN, second.wire)
        assertEquals(2, fake.requested.size)
    }

    @Test fun anOutOfMemoryErrorWhileEvaluatingIsTheMemoryAndCached() {
        // "x".repeat(2147483647) asks for a Java array that no heap can hold: an OutOfMemoryError on any
        // heap size, at once, without using the heap up.
        val fake = downloader("player-oom.js")
        val first = noteOf(failureOf { lookup(fake) })
        assertEquals(Problem.PARSE, first.problem)
        assertEquals(Phase.SIGNATURE, first.phase)
        assertEquals(Cause.MEMORY, first.cause)
        assertFalse(first.repeat)
        assertEquals(Wire.HTTP_OK, first.wire)

        val second = noteOf(failureOf { lookup(fake) })
        assertEquals(Cause.MEMORY, second.cause)
        assertTrue(second.repeat)
        assertEquals(Wire.UNSEEN, second.wire)
        assertEquals(2, fake.requested.size)
    }

    @Test fun aWrapperTheSolverDoesNotKnowIsAnEvaluationFailure() {
        val fake = downloader("player-nowrapper.js")
        val first = noteOf(failureOf { lookup(fake) })
        assertEquals(Phase.SIGNATURE, first.phase)
        assertEquals(Cause.EVAL, first.cause)
        assertFalse(first.repeat)
        val second = noteOf(failureOf { lookup(fake) })
        assertEquals(Cause.EVAL, second.cause)
        assertTrue(second.repeat)
        assertEquals(2, fake.requested.size)
    }

    // ---- the calls ----

    @Test fun aSignatureCallThatThrowsOrReturnsNothingIsASigRunFailureAndNotCached() {
        for (player in listOf("player-sigthrow.js", "player-sigblank.js")) {
            TvPlayerScript.reset()
            val fake = downloader(player)
            val first = noteOf(failureOf { lookup(fake) })
            assertEquals(player, Problem.PARSE, first.problem)
            assertEquals(player, Phase.SIGNATURE, first.phase)
            assertEquals(player, Cause.SIG_RUN, first.cause)
            assertFalse(player, first.repeat)
            assertEquals(player, Wire.HTTP_OK, first.wire)
            // The evaluation itself is kept, so the next lookup asks nothing and fails as freshly as the first.
            val second = noteOf(failureOf { lookup(fake) })
            assertEquals(player, Cause.SIG_RUN, second.cause)
            assertFalse(player, second.repeat)
            assertEquals(player, Wire.UNSEEN, second.wire)
            assertEquals(player, 2, fake.requested.size)
        }
    }

    @Test fun anEnhancedExceptMarkerFromNIsAnNRunFailureAndNotCached() {
        val fake = downloader("player-nfail.js")
        val first = noteOf(failureOf { lookup(fake) })
        assertEquals(Problem.PARSE, first.problem)
        assertEquals(Phase.THROTTLE, first.phase)
        assertEquals(Cause.N_RUN, first.cause)
        assertFalse(first.repeat)
        assertEquals(Wire.HTTP_OK, first.wire)

        val second = noteOf(failureOf { lookup(fake) })
        assertEquals(Phase.THROTTLE, second.phase)
        assertEquals(Cause.N_RUN, second.cause)
        assertFalse(second.repeat)
        assertEquals(Wire.UNSEEN, second.wire)
        assertEquals(2, fake.requested.size)
    }

    // ---- fetching the player script ----

    @Test fun aRefusedScriptIsARefusalAndIsNotCached() {
        val fake = downloader("player-ok.js")
        fake.answers[scriptUrl] = Answer(403, "forbidden")
        val refusal = failureOf { lookup(fake) }
        assertTrue(refusal.toString(), refusal is TvStreamDenied)
        assertEquals(Problem.DENIED, (refusal as TvStreamDenied).note!!.problem)
        assertEquals(2, fake.requested.size)

        // The script answers again: the next lookup fetches again and works.
        fake.answers[scriptUrl] = Answer(200, resource("/tvplayer/player-ok.js"))
        assertEquals(signedUrl, lookup(fake))
        assertEquals(4, fake.requested.size)
    }

    @Test fun anHtmlScriptIsTheExistingInvalidScriptRefusalAndIsNotCached() {
        val fake = downloader("player-ok.js")
        fake.answers[scriptUrl] = Answer(200, "<!doctype html><title>consent</title>", html = true)
        val refusal = failureOf { lookup(fake) }
        assertTrue(refusal.toString(), refusal is TvStreamDenied)
        assertEquals(Problem.INVALID_SCRIPT, (refusal as TvStreamDenied).note!!.problem)

        fake.answers[scriptUrl] = Answer(200, resource("/tvplayer/player-ok.js"))
        assertEquals(signedUrl, lookup(fake))
        assertEquals(4, fake.requested.size)
    }

    @Test fun anIframeWithoutAPlayerHashIsAScriptFailureAndNotCached() {
        val fake = downloader("player-ok.js", iframe = "iframe_nohash.js")
        val note = noteOf(failureOf { lookup(fake) })
        assertEquals(Problem.PARSE, note.problem)
        assertEquals(Phase.SIGNATURE, note.phase)
        assertEquals(Cause.SCRIPT, note.cause)
        assertFalse(note.repeat)
        assertEquals(Wire.HTTP_OK, note.wire)
        assertEquals(listOf(iframeUrl), fake.requested)

        fake.answers[iframeUrl] = Answer(200, resource("/tvplayer/iframe_api.js"))
        assertEquals(signedUrl, lookup(fake))
        assertEquals(listOf(iframeUrl, iframeUrl, scriptUrl), fake.requested)
    }

    @Test fun aTransportFailureWhileFetchingIsAScriptFailureAndNotCached() {
        val fake = downloader("player-ok.js")
        fake.answers[iframeUrl] = Answer(0, "", failure = IOException("synthetic"))
        val failure = failureOf { lookup(fake) }
        assertTrue(failure.toString(), failure is TvLookupIo)
        val note = noteOf(failure)
        assertEquals(Problem.NETWORK, note.problem)
        assertEquals(Phase.SIGNATURE, note.phase)
        assertEquals(Cause.SCRIPT, note.cause)
        assertEquals(Wire.IO_ERROR, note.wire)
        assertFalse(note.repeat)

        fake.answers[iframeUrl] = Answer(200, resource("/tvplayer/iframe_api.js"))
        assertEquals(signedUrl, lookup(fake))
        assertEquals(3, fake.requested.size)
    }

    @Test fun theEmbedPageIsNeverAsked() {
        val fake = downloader("player-ok.js", iframe = "iframe_nohash.js")
        failureOf { lookup(fake) }
        assertTrue(fake.requested.toString(), fake.requested.none { it.contains("/embed/") })
        assertTrue(fake.unexpected.isEmpty())
    }

    // ---- cancellation ----

    @Test fun anInterruptionWhileWaitingForTheEvaluationPropagatesAndTheNextLookupReusesIt() {
        val fake = downloader("player-slow.js")
        // The script is served, then the caller stops waiting. The evaluation takes far longer than that.
        fake.afterScript = { Thread.currentThread().interrupt() }
        val failure = failureOf { lookup(fake) }
        assertTrue(failure.toString(), failure is InterruptedException)
        assertFalse(Thread.currentThread().isInterrupted)
        assertEquals(2, fake.requested.size)

        // The evaluation went on. The next lookup waits for it or reads it, and asks nothing.
        fake.afterScript = {}
        assertEquals(signedUrl, lookup(fake))
        assertEquals(2, fake.requested.size)
    }

    // ---- the run limit ----
    // The engine itself stops a script that runs too long (an instruction observer in Rhino), so that no thread
    // goes on burning CPU after the caller has left. The limits are seams: 300 ms here, 60 s and 2 s in the app.

    private fun elapsedMillis(since: Long) = (System.nanoTime() - since) / 1_000_000

    @Test(timeout = 20_000) fun anEndlessEvaluationIsEvalTimeAndItsThreadEnds() {
        TvPlayerSolver.evaluationLimitMillis = 300
        val fake = downloader("player-runaway.js")
        val started = System.nanoTime()
        val note = noteOf(failureOf { lookup(fake) })
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) < 5_000)
        assertEquals(Problem.PARSE, note.problem)
        assertEquals(Phase.SIGNATURE, note.phase)
        assertEquals(Cause.EVAL_TIME, note.cause)
        assertFalse(note.repeat)
        assertEquals(Wire.HTTP_OK, note.wire)
        assertTrue("the evaluation thread must end", awaitNoEvaluationThread(5_000))
    }

    @Test(timeout = 20_000) fun aScriptThatCatchesAndFinallyLoopsIsStoppedAllTheSame() {
        TvPlayerSolver.evaluationLimitMillis = 300
        val fake = downloader("player-trap.js")
        val note = noteOf(failureOf { lookup(fake) })
        assertEquals(Cause.EVAL_TIME, note.cause)
        assertTrue("the evaluation thread must end", awaitNoEvaluationThread(5_000))
    }

    @Test(timeout = 20_000) fun anEvalTimeIsKeptForTheCoolDownAsTheSameInstanceWithNoRequest() {
        TvPlayerSolver.evaluationLimitMillis = 300
        val fake = downloader("player-runaway.js")
        assertEquals(Cause.EVAL_TIME, noteOf(failureOf { lookup(fake) }).cause)
        assertEquals(2, fake.requested.size)

        clock.advanceSeconds(299)
        val again = noteOf(failureOf { lookup(fake) })
        assertEquals(Phase.SIGNATURE, again.phase)
        assertEquals(Cause.EVAL_TIME, again.cause)
        assertTrue(again.repeat)
        assertEquals(Wire.UNSEEN, again.wire)
        assertEquals(2, fake.requested.size)
        assertTrue("the evaluation thread must end", awaitNoEvaluationThread(5_000))
    }

    @Test(timeout = 20_000) fun afterTheCoolDownAnEvalTimeStartsOverWithANewFetchAndAGoodPlayerSolves() {
        TvPlayerSolver.evaluationLimitMillis = 300
        val fake = downloader("player-runaway.js")
        assertEquals(Cause.EVAL_TIME, noteOf(failureOf { lookup(fake) }).cause)

        clock.advanceSeconds(301)
        fake.answers[scriptUrl] = Answer(200, resource("/tvplayer/player-ok.js"))
        assertEquals(signedUrl, lookup(fake))
        assertEquals(listOf(iframeUrl, scriptUrl, iframeUrl, scriptUrl), fake.requested)
    }

    @Test(timeout = 20_000) fun anEndlessSignatureCallIsRunTimeIsNotKeptAndTheSolverStaysForOtherInputs() {
        TvPlayerSolver.callLimitMillis = 300
        val fake = downloader("player-calls.js")
        val started = System.nanoTime()
        val first = noteOf(failureOf { lookup(fake, format(cipher(s = "loopabcdefgh"))) })
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) < 5_000)
        assertEquals(Problem.PARSE, first.problem)
        assertEquals(Phase.SIGNATURE, first.phase)
        assertEquals(Cause.RUN_TIME, first.cause)
        assertFalse(first.repeat)
        assertEquals(Wire.HTTP_OK, first.wire)

        // Not kept, and the lock is free: another input is answered from the same evaluation, with no request.
        assertEquals(signedUrl, lookup(fake))
        assertEquals(2, fake.requested.size)
        val second = noteOf(failureOf { lookup(fake, format(cipher(s = "loopabcdefgh"))) })
        assertEquals(Cause.RUN_TIME, second.cause)
        assertFalse(second.repeat)
        assertEquals(Wire.UNSEEN, second.wire)
    }

    @Test(timeout = 20_000) fun anEndlessNCallIsRunTimeInTheThrottlePhase() {
        TvPlayerSolver.callLimitMillis = 300
        val fake = downloader("player-calls.js")
        val loops = "https://media.invalid/stream?id=$videoId&n=loopxyz&x=1"
        val note = noteOf(failureOf { lookup(fake, format(null, url = loops)) })
        assertEquals(Problem.PARSE, note.problem)
        assertEquals(Phase.THROTTLE, note.phase)
        assertEquals(Cause.RUN_TIME, note.cause)
        assertFalse(note.repeat)
        assertEquals(signedUrl, lookup(fake))
    }

    @Test(timeout = 30_000) fun aCatastrophicRegularExpressionInACallIsRunTime() {
        TvPlayerSolver.callLimitMillis = 300
        val fake = downloader("player-calls.js")
        val started = System.nanoTime()
        val note = noteOf(failureOf { lookup(fake, format(cipher(s = "redosabcdef"))) })
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) < 10_000)
        assertEquals(Cause.RUN_TIME, note.cause)
        assertEquals(signedUrl, lookup(fake))
    }

    @Test(timeout = 30_000) fun anInterruptionDuringALongCallEndsItPromptlyAndTheLookupRethrowsIt() {
        TvPlayerSolver.callLimitMillis = 60_000
        val fake = downloader("player-calls.js")
        assertEquals(signedUrl, lookup(fake))
        val target = Thread.currentThread()
        val interrupter = thread(isDaemon = true) { Thread.sleep(300); target.interrupt() }
        val started = System.nanoTime()
        val failure = failureOf { lookup(fake, format(cipher(s = "loopabcdefgh"))) }
        interrupter.join()
        assertTrue(failure.toString(), failure is InterruptedException)
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) < 5_000)
        // The flag is the caller's: it stays set. Clear it for the next call.
        assertTrue(Thread.interrupted())
        assertEquals(signedUrl, lookup(fake))
        assertEquals(2, fake.requested.size)
    }

    // ---- the phone path ----

    @Test fun thePhonePathStillReadsThePlayerThroughNewPipe() {
        // The NewPipe shaped fixture of TvLookupDiagnosticsTest: no URL builder, only what NewPipe's patterns find.
        val fake = FakeDownloader()
        fake.answers[iframeUrl] = Answer(200, resource("/tvlookup/iframe_api.js"))
        fake.answers[scriptUrl] = Answer(200, resource("/tvlookup/player-ok.js"))
        NewPipe.init(fake)
        val url = NewPipeExtractor.getStreamUrl(format(cipher()), videoId)!!
        assertTrue(url, url.contains("sig=hjfedcba"))
        assertTrue(url, url.contains("n=4321n"))
        assertFalse(url, url.contains("n=n1234"))
        assertEquals(listOf(iframeUrl, scriptUrl), fake.requested)
        assertTrue(fake.unexpected.isEmpty())

        // The TV path does not read that player: it has no builder.
        val note = noteOf(failureOf { lookup(fake) })
        assertEquals(Phase.SIGNATURE, note.phase)
        assertEquals(Cause.BUILDER, note.cause)
    }

    // ---- what a caller that stopped waiting can read: where the load of the script is, and for how long ----
    // The TV resolver waits on for a load that is still running at its lookup cap (YTPlayerUtils.tvSignedUrl).

    private fun <T : Any> within(millis: Long, read: () -> T?): T? {
        val deadline = System.nanoTime() + millis * 1_000_000
        while (System.nanoTime() < deadline) {
            read()?.let { return it }
            Thread.sleep(10)
        }
        return read()
    }

    private fun TvScriptLoad?.text() = this?.let { "${it.step} ${it.millis} ${it.stepMillis}" }

    // r6: on the projector the lookup was still fetching at its 4 s cap. Nothing was reported then, so the resolver
    // did not wait, and the cap's cancellation dropped the fetch. The load is reported from its start, through both
    // fetches, into the evaluation, with no gap between them.
    @Test(timeout = 20_000) fun theLoadIsReportedFromItsFirstFetchThroughTheEvaluationUntilItEnds() {
        assertNull(TvPlayerScript.load())
        val fake = downloader("player-cold.js")
        val seen = mutableListOf<String?>()
        fake.beforeAnswer = { url ->
            clock.advanceSeconds(2)
            seen += "${url.substringAfterLast('/')} ${TvPlayerScript.load().text()}"
        }
        var answer: String? = null
        val first = Thread { answer = lookup(fake) }.apply { start() }

        // The evaluation goes on from the same load: its time runs from the first fetch, its step from zero.
        val evaluating = within(5_000) { TvPlayerScript.load()?.takeIf { it.step == TvScriptLoad.Step.EVAL } }
        assertEquals("EVAL 4000 0", evaluating.text())
        clock.advanceSeconds(3)
        assertEquals("EVAL 7000 3000", TvPlayerScript.load().text())
        first.join(10_000)
        assertEquals(signedUrl, answer)
        assertEquals(listOf("iframe_api IFRAME 2000 2000", "base.js SCRIPT 4000 2000"), seen)

        // The solver is there: nothing runs. The ended load stays readable, split by step, and the next lookup asks
        // nothing and leaves it as it was.
        val done = TvPlayerScript.load()!!
        assertEquals("DONE 7000 0", done.text())
        assertEquals(listOf(0L, 2_000L, 2_000L, 3_000L, 0L), listOf(done.heapMillis, done.iframeMillis, done.scriptMillis,
            done.evalMillis, done.loading.toLong()))
        assertFalse(done.step.running)
        assertEquals(signedUrl, lookup(fake))
        assertEquals("DONE 7000 0", TvPlayerScript.load().text())
        assertEquals(2, fake.requested.size)
    }

    // review r6 B1. Both heap checks belong to the load, the one before the fetch (it may collect) and the one between
    // the fetch and the evaluation: the explicit collection there is one of the things the cap might have fallen on.
    @Test(timeout = 20_000) fun bothHeapChecksAreReportedAsTheLoad() {
        val fake = downloader("player-ok.js")
        val heap = FakeHeap.withFree(100 * mib).also { TvPlayerScript.heap = it }
        val seen = mutableListOf<String?>()
        heap.onCollect = {
            clock.advanceSeconds(1)
            seen += TvPlayerScript.load().text()
            heap.free = 400 * mib
        }
        fake.afterScript = {
            clock.advanceSeconds(2)
            heap.free = 100 * mib
        }
        assertEquals(signedUrl, lookup(fake))
        assertEquals(listOf("HEAP 1000 1000", "HEAP 4000 1000"), seen)
        val done = TvPlayerScript.load()!!
        assertEquals(listOf(2_000L, 0L, 2_000L), listOf(done.heapMillis, done.iframeMillis, done.scriptMillis))
    }

    // The mechanism of the projector's stop, pinned: a lookup interrupted in its fetch keeps nothing of it.
    @Test(timeout = 20_000) fun aLookupInterruptedWhileFetchingDropsTheFetchAndTheNextLookupFetchesAgain() {
        val fake = downloader("player-ok.js")
        fake.beforeAnswer = { url ->
            if (url.endsWith("/base.js")) {
                Thread.currentThread().interrupt()
                // What Okio does with an interrupted read.
                throw java.io.InterruptedIOException()
            }
        }
        val failure = failureOf { lookup(fake) }
        assertTrue(failure.toString(), failure is TvLookupIo)
        assertTrue(Thread.interrupted())
        assertNull(TvPlayerScript.load())
        assertTrue("no evaluation may have started", evaluationThreads().isEmpty())

        fake.beforeAnswer = {}
        assertEquals(signedUrl, lookup(fake))
        assertEquals(listOf(iframeUrl, scriptUrl, iframeUrl, scriptUrl), fake.requested)
    }

    // Two plays fetching at once: the load is the newest one still running (most likely the caller's own; an older
    // one may be a dropped lookup stuck in a connect), and the count says two. When the older fails, the newer goes
    // on, starts the evaluation and times it from its own start.
    @Test(timeout = 20_000) fun theNewestFetchStillRunningIsTheLoadAndTheCountSaysHowManyFetch() {
        val fake = downloader("player-cold.js")
        val gates = mapOf("first" to java.util.concurrent.CountDownLatch(1), "second" to java.util.concurrent.CountDownLatch(1))
        val arrived = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        fake.beforeAnswer = { url ->
            val name = Thread.currentThread().name
            if (url.endsWith("/base.js") && name in gates) {
                arrived += name
                gates.getValue(name).await(10, java.util.concurrent.TimeUnit.SECONDS)
                if (name == "first") throw IOException("synthetic")
            }
        }
        val first = thread(name = "first") { failureOf { lookup(fake) } }
        assertNotNull(within(5_000) { "first".takeIf { it in arrived } })
        clock.advanceSeconds(5)
        var answer: String? = null
        val second = thread(name = "second") { answer = lookup(fake) }
        assertNotNull(within(5_000) { "second".takeIf { it in arrived } })
        clock.advanceSeconds(2)
        assertEquals("SCRIPT 2000 2000", TvPlayerScript.load().text())
        assertEquals(2, TvPlayerScript.load()?.loading)

        gates.getValue("first").countDown()
        first.join(10_000)
        assertEquals("SCRIPT 2000 2000", TvPlayerScript.load().text())
        assertEquals(1, TvPlayerScript.load()?.loading)

        gates.getValue("second").countDown()
        val evaluating = within(5_000) { TvPlayerScript.load()?.takeIf { it.step == TvScriptLoad.Step.EVAL } }
        assertEquals("EVAL 2000 0", evaluating.text())
        assertEquals(0, evaluating?.loading)
        second.join(10_000)
        assertEquals(signedUrl, answer)
        assertEquals(TvScriptLoad.Step.DONE, TvPlayerScript.load()?.step)
    }

    @Test(timeout = 20_000) fun aLookupThatStopsWaitingLeavesTheEvaluationRunningAndReported() {
        val fake = downloader("player-cold.js")
        fake.afterScript = { Thread.currentThread().interrupt() }
        assertTrue(failureOf { lookup(fake) } is InterruptedException)
        assertFalse(Thread.currentThread().isInterrupted)
        assertEquals(TvScriptLoad.Step.EVAL, TvPlayerScript.load()?.step)

        // A later lookup waits for that same evaluation: no request, and nothing runs once it is done.
        fake.afterScript = {}
        assertEquals(signedUrl, lookup(fake))
        assertEquals(TvScriptLoad.Step.DONE, TvPlayerScript.load()?.step)
        assertEquals(2, fake.requested.size)
    }

    @Test fun aFailedEvaluationIsTheLastLoadAndANoHeapAnswerIsNoLoad() {
        val fake = downloader("player-throws.js")
        assertEquals(Cause.EVAL, noteOf(failureOf { lookup(fake) }).cause)
        assertEquals(TvScriptLoad.Step.FAILED, TvPlayerScript.load()?.step)
        TvPlayerScript.reset()
        assertNull(TvPlayerScript.load())
        TvPlayerScript.clock = clock
        TvPlayerScript.heap = FakeHeap.withFree(10 * 1024 * 1024)
        assertEquals(Cause.HEAP_LOW, noteOf(failureOf { lookup(downloader("player-ok.js")) }).cause)
        assertNull(TvPlayerScript.load())
    }

    private fun evaluationThreads() = evaluationThreadsAlive()

    private fun awaitNoEvaluationThread(millis: Long): Boolean {
        val deadline = System.nanoTime() + millis * 1_000_000
        while (System.nanoTime() < deadline) {
            if (evaluationThreads().isEmpty()) return true
            Thread.sleep(20)
        }
        return evaluationThreads().isEmpty()
    }
}
