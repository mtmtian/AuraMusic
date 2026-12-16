package com.auramusic.innertube

import com.auramusic.innertube.TvLookupNote.Cause
import com.auramusic.innertube.TvLookupNote.Phase
import com.auramusic.innertube.TvLookupNote.Problem
import com.auramusic.innertube.TvLookupNote.Wire
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import java.net.Proxy
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The two requests of TvPlayerScript through the app's real downloader (NewPipeDownloaderImpl), against web
 * servers on loopback sockets. TvScriptRequest.origin is the test seam that points the one allowed origin at
 * the server. Nothing leaves the machine. The scripts are the synthetic ones of resources/tvplayer.
 *
 * A request outside the TV lookup keeps the phone exchange. StreamInfo also fetches player resources
 * without an explicit mark, so its TV lookups must supply the same limits.
 */
class TvScriptFetchTest {
    private val videoId = "synthetic01"
    private val iframePath = "/iframe_api"
    private val scriptPath = "/s/player/synth001/player_ias.vflset/en_GB/base.js"
    private val signedUrl = "https://media.invalid/stream?id=$videoId&n=4321n_&x=1&sig=hijgfedcb"
    private val iframeBody = resource("/tvplayer/iframe_api.js")
    private val playerBody = resource("/tvplayer/player-ok.js")

    private lateinit var server: LoopbackServer
    private lateinit var other: LoopbackServer

    private fun resource(path: String) =
        TvScriptFetchTest::class.java.getResourceAsStream(path)!!.bufferedReader().use { it.readText() }

    private fun format() = Format(
        itag = 251, url = null, mimeType = "audio/webm; codecs=\"opus\"", bitrate = 1, width = null, height = null,
        contentLength = 1, quality = "tiny", fps = null, qualityLabel = null, averageBitrate = null, audioQuality = null,
        approxDurationMs = null, audioSampleRate = null, audioChannels = null, loudnessDb = null, lastModified = null,
        signatureCipher = "s=abcdefghij&sp=sig&url=" +
            URLEncoder.encode("https://media.invalid/stream?id=$videoId&n=n1234&x=1", "UTF-8"),
        cipher = null, audioTrack = null,
    )

    private fun lookup(): String? = NewPipeExtractor.tvStreamUrl(format(), videoId)

    private fun failureOf(block: () -> Any?): Throwable {
        try { block() } catch (e: Throwable) { return e }
        throw AssertionError("expected a failure")
    }

    private fun noteOf(failure: Throwable): TvLookupNote {
        val note = when (failure) {
            is TvLookupParseFailure -> failure.note
            is TvLookupIo -> failure.note
            is TvStreamDenied -> failure.note
            else -> throw AssertionError(failure.toString())
        }
        assertNotNull(note)
        return note!!
    }

    private fun serveGood() {
        server.answer(iframePath, 200, iframeBody)
        server.answer(scriptPath, 200, playerBody)
    }

    private fun get(url: String) = NewPipe.getDownloader().get(url, Localization.DEFAULT)

    private fun assertQuiet(failure: Throwable) {
        // No URL, host, port or body in any message of the chain.
        generateSequence(failure) { it.cause }.take(10).forEach { e ->
            val text = e.message.orEmpty()
            for (secret in listOf(server.host, server.port.toString(), other.port.toString(), "://", "youtube.com",
                "SYNTHETIC", "_yt_player")) {
                assertFalse("$e leaks $secret", text.contains(secret, ignoreCase = true))
            }
        }
    }

    @Before fun setUp() {
        NewPipeExtractor.init()
        TvPlayerScript.reset()
        TvPlayerScript.heap = FakeHeap.roomy()
        TvPlayerScript.clock = FakeClock()
        server = LoopbackServer()
        other = LoopbackServer()
        TvScriptRequest.origin = server.origin
        NewPipe.init(NewPipeDownloaderImpl(Proxy.NO_PROXY))
        YoutubeJavaScriptPlayerManager.clearAllCaches()
    }

    @After fun tearDown() {
        Thread.interrupted()
        server.close()
        other.close()
        TvPlayerScript.reset()
        YoutubeJavaScriptPlayerManager.clearAllCaches()
    }

    // ---- a good fetch ----

    @Test(timeout = 30_000) fun theTwoRequestsGoToTheOriginAndTheLookupSolves() {
        serveGood()
        assertEquals(signedUrl, lookup())
        assertEquals(listOf("GET $iframePath", "GET $scriptPath"), server.requests.toList())
        assertTrue(server.failures.toString(), server.failures.isEmpty())
        assertNull("the mark does not outlive the fetch", TvScriptRequest.current())
    }

    @Test fun theProductionOriginIsHttpsAndExactlyWwwYoutubeCom() {
        TvScriptRequest.reset()
        assertEquals("https://www.youtube.com", TvScriptRequest.origin)
        assertEquals(256L * 1024, TvScriptRequest.iframeLimitBytes)
        assertEquals(8L * 1024 * 1024, TvScriptRequest.scriptLimitBytes)
    }

    // ---- redirects ----

    @Test(timeout = 30_000) fun aRedirectedScriptIsTheInvalidScriptRefusalAndTheOtherHostIsNeverAsked() {
        server.answer(iframePath, 200, iframeBody)
        server.answer(scriptPath, 302, "", listOf("Location: ${other.origin}/s/player/synth001/base.js"))
        // Where the redirect leads, a complete and valid script is waiting.
        other.answer("/s/player/synth001/base.js", 200, playerBody)

        val refusal = failureOf { lookup() }
        assertTrue(refusal.toString(), refusal is TvStreamDenied)
        val note = (refusal as TvStreamDenied).note!!
        assertEquals(Problem.INVALID_SCRIPT, note.problem)
        assertEquals(Wire.HTTP_OTHER, note.wire)
        assertEquals(listOf("GET $iframePath", "GET $scriptPath"), server.requests.toList())
        assertTrue(other.requests.toString(), other.requests.isEmpty())

        // A refusal is the lookup's. The script answers directly again: the next lookup works.
        server.answer(scriptPath, 200, playerBody)
        assertEquals(signedUrl, lookup())
    }

    @Test(timeout = 30_000) fun aRedirectedIframeIsASourceFailureNotARefusalAndNothingElseIsAsked() {
        server.answer(iframePath, 302, "", listOf("Location: ${other.origin}$iframePath"))
        other.answer(iframePath, 200, iframeBody)
        server.answer(scriptPath, 200, playerBody)

        val failure = failureOf { lookup() }
        assertFalse(failure.toString(), failure is TvStreamDenied)
        val note = noteOf(failure)
        assertEquals(Problem.PARSE, note.problem)
        assertEquals(Phase.SIGNATURE, note.phase)
        assertEquals(Cause.SOURCE, note.cause)
        assertEquals(Wire.HTTP_OTHER, note.wire)
        assertFalse(note.repeat)
        assertEquals(listOf("GET $iframePath"), server.requests.toList())
        assertTrue(other.requests.toString(), other.requests.isEmpty())
        assertQuiet(failure)

        // Not kept: with the iframe served directly, the next lookup works.
        server.answer(iframePath, 200, iframeBody)
        assertEquals(signedUrl, lookup())
    }

    // ---- the size ----

    @Test(timeout = 30_000) fun aContentLengthOverTheLimitIsSizeBeforeAnyBodyByteIsRead() {
        TvScriptRequest.scriptLimitBytes = 1_000
        val release = CountDownLatch(1)
        server.answer(iframePath, 200, iframeBody)
        server.route(scriptPath) { out ->
            // Headers that promise 5000 bytes, and no byte of the body until the test lets it go.
            LoopbackServer.respond(out, 200, emptyList(), ByteArray(0), declared = 5_000)
            LoopbackServer.hold(release)
        }
        val started = System.nanoTime()
        val failure = failureOf { lookup() }
        // The failure came while the server still held the body back: the limit was applied to the header.
        assertEquals(1L, release.count)
        assertTrue("took ${(System.nanoTime() - started) / 1_000_000} ms", System.nanoTime() - started < 8_000_000_000L)
        release.countDown()
        val note = noteOf(failure)
        assertEquals(Problem.PARSE, note.problem)
        assertEquals(Cause.SIZE, note.cause)
        assertEquals(Wire.HTTP_OK, note.wire)
        assertFalse(note.repeat)
        assertEquals(2, server.requests.size)
        assertQuiet(failure)
    }

    @Test(timeout = 30_000) fun aChunkedBodyOverTheLimitIsSizeWithoutWaitingForItsEnd() {
        TvScriptRequest.scriptLimitBytes = 1_000
        val release = CountDownLatch(1)
        server.answer(iframePath, 200, iframeBody)
        server.route(scriptPath) { out ->
            LoopbackServer.startChunked(out, 200)
            // 2000 bytes, over the limit of 1000, and then the body is never ended: only a bounded read stops.
            repeat(5) { LoopbackServer.chunk(out, ByteArray(400) { 'a'.code.toByte() }) }
            LoopbackServer.hold(release)
        }
        val failure = failureOf { lookup() }
        assertEquals(1L, release.count)
        release.countDown()
        val note = noteOf(failure)
        assertEquals(Cause.SIZE, note.cause)
        assertEquals(Wire.HTTP_OK, note.wire)
        assertEquals(2, server.requests.size)
        assertQuiet(failure)
    }

    @Test(timeout = 30_000) fun anIframeOverItsLimitIsSizeAndNotKeptAndExactlyTheLimitIsFine() {
        val size = iframeBody.toByteArray(Charsets.UTF_8).size.toLong()
        serveGood()
        for (chunked in listOf(false, true)) {
            if (chunked) server.route(iframePath) { out ->
                val bytes = iframeBody.toByteArray(Charsets.UTF_8)
                LoopbackServer.startChunked(out, 200)
                LoopbackServer.chunk(out, bytes.copyOfRange(0, 40))
                LoopbackServer.chunk(out, bytes.copyOfRange(40, bytes.size))
                LoopbackServer.endChunked(out)
            }
            TvPlayerScript.reset()
            TvPlayerScript.heap = FakeHeap.roomy()
            TvScriptRequest.origin = server.origin

            TvScriptRequest.iframeLimitBytes = size - 1
            val failure = failureOf { lookup() }
            val note = noteOf(failure)
            assertEquals("chunked=$chunked", Cause.SIZE, note.cause)
            assertFalse(note.repeat)
            assertQuiet(failure)

            TvScriptRequest.iframeLimitBytes = size
            assertEquals("chunked=$chunked", signedUrl, lookup())
        }
    }

    @Test(timeout = 30_000) fun aScriptOneByteOverItsLimitIsSizeAndExactlyTheLimitIsFine() {
        val size = playerBody.toByteArray(Charsets.UTF_8).size.toLong()
        serveGood()
        TvScriptRequest.scriptLimitBytes = size - 1
        assertEquals(Cause.SIZE, noteOf(failureOf { lookup() }).cause)
        TvScriptRequest.scriptLimitBytes = size
        assertEquals(signedUrl, lookup())
    }

    // ---- what the lookup keeps ----

    @Test(timeout = 30_000) fun aRefusalStatusIsARefusalAsBeforeAndAfterItNothingIsAsked() {
        for ((code, wire) in listOf(401 to Wire.HTTP_AUTH, 403 to Wire.HTTP_BLOCK, 451 to Wire.HTTP_BLOCK)) {
            for (onScript in listOf(false, true)) {
                server.requests.clear()
                serveGood()
                server.answer(if (onScript) scriptPath else iframePath, code, "no")
                val refusal = failureOf { lookup() }
                assertTrue("$code $onScript $refusal", refusal is TvStreamDenied)
                val note = (refusal as TvStreamDenied).note!!
                assertEquals("$code $onScript", Problem.DENIED, note.problem)
                assertEquals("$code $onScript", wire, note.wire)
                assertEquals("$code $onScript", if (onScript) 2 else 1, server.requests.size)
            }
        }
    }

    @Test(timeout = 30_000) fun tooManyRequestsIsALimitAsBefore() {
        for (onScript in listOf(false, true)) {
            server.requests.clear()
            serveGood()
            server.answer(if (onScript) scriptPath else iframePath, 429, "slow down")
            val refusal = failureOf { lookup() }
            assertTrue("$onScript $refusal", refusal is TvStreamDenied)
            val note = (refusal as TvStreamDenied).note!!
            assertEquals(Problem.CHALLENGE, note.problem)
            assertEquals(Wire.HTTP_LIMIT, note.wire)
            assertEquals(if (onScript) 2 else 1, server.requests.size)
        }
    }

    @Test(timeout = 30_000) fun tooManyRequestsOutsideALookupIsTheReCaptchaExceptionAsBefore() {
        server.answer(iframePath, 429, "slow down")
        val mark = TvScriptRequest.Mark(TvScriptRequest.Kind.IFRAME, server.origin + iframePath, 1_000)
        val failure = failureOf { TvScriptRequest.marking(mark) { get(mark.url) } }
        assertTrue(failure.toString(), failure is ReCaptchaException)
    }

    @Test(timeout = 30_000) fun aScriptThatIsNotAScriptOrIsMissingIsTheExistingRefusal() {
        serveGood()
        server.answer(scriptPath, 200, "<!doctype html><title>consent</title>", listOf("Content-Type: text/html; charset=utf-8"))
        val html = failureOf { lookup() }
        assertTrue(html.toString(), html is TvStreamDenied)
        assertEquals(Problem.INVALID_SCRIPT, (html as TvStreamDenied).note!!.problem)

        server.answer(scriptPath, 404, "gone")
        val missing = failureOf { lookup() }
        assertTrue(missing.toString(), missing is TvStreamDenied)
        assertEquals(Problem.SCRIPT_MISSING, (missing as TvStreamDenied).note!!.problem)

        server.answer(scriptPath, 200, playerBody)
        assertEquals(signedUrl, lookup())
    }

    // ---- interruption ----

    @Test(timeout = 30_000) fun anInterruptedFetchStopsAndDoesNotWaitForTheRestOfTheBody() {
        val firstSent = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        server.route(iframePath) { out ->
            LoopbackServer.startChunked(out, 200)
            LoopbackServer.chunk(out, "var a = 1;\n".toByteArray())
            firstSent.countDown()
            goOn.await(10, TimeUnit.SECONDS)
            LoopbackServer.chunk(out, "var b = 2;\n".toByteArray())
            // The body never ends: a fetch that went on would sit here until the read timeout.
            Thread.sleep(10_000)
        }
        val target = Thread.currentThread()
        thread(isDaemon = true) {
            firstSent.await(10, TimeUnit.SECONDS)
            Thread.sleep(200)
            target.interrupt()
            Thread.sleep(200)
            goOn.countDown()
        }
        val started = System.nanoTime()
        val failure = failureOf { lookup() }
        assertTrue("took ${(System.nanoTime() - started) / 1_000_000} ms", System.nanoTime() - started < 6_000_000_000L)
        val note = noteOf(failure)
        assertEquals(Cause.SCRIPT, note.cause)
        assertEquals(Wire.IO_ERROR, note.wire)
        assertEquals(1, server.requests.size)
    }

    // The player first (the solver wants its wrapper at the start), then a comment up to exactly 64 KiB.
    private fun slowScriptHead(): ByteArray {
        val head = (playerBody + "\n").toByteArray()
        return (head + ("//" + "x".repeat(64 * 1024 - head.size - 3) + "\n").toByteArray()).also {
            assertEquals(64 * 1024, it.size)
        }
    }

    // r6: on the projector the cap may have fallen while base.js was still coming in. The load says how much had
    // come in, and the ended load keeps it.
    @Test(timeout = 30_000) fun aSlowScriptIsReportedWithWhatCameIn() {
        val padding = slowScriptHead()
        val firstSent = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        server.answer(iframePath, 200, iframeBody)
        server.route(scriptPath) { out ->
            LoopbackServer.startChunked(out, 200, listOf("Content-Type: text/javascript"))
            LoopbackServer.chunk(out, padding)
            firstSent.countDown()
            goOn.await(10, TimeUnit.SECONDS)
            LoopbackServer.chunk(out, "//end\n".toByteArray())
            LoopbackServer.endChunked(out)
        }
        var answer: String? = null
        val slow = thread { answer = lookup() }
        assertTrue(firstSent.await(10, TimeUnit.SECONDS))
        var load: TvScriptLoad? = null
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            load = TvPlayerScript.load()
            if (load?.scriptKib == 64L) break
            Thread.sleep(10)
        }
        assertEquals(TvScriptLoad.Step.SCRIPT, load?.step)
        assertEquals(64L, load?.scriptKib)
        goOn.countDown()
        slow.join(10_000)
        assertEquals(signedUrl, answer)
        val done = TvPlayerScript.load()
        assertEquals(TvScriptLoad.Step.DONE, done?.step)
        assertEquals(64L, done?.scriptKib)
    }

    // The mechanism of the projector's stop, on the real downloader: a lookup interrupted while base.js comes in
    // keeps nothing of it, and the next lookup asks for both resources again. As at bd55d56; r6 only waits longer.
    @Test(timeout = 30_000) fun anInterruptionWhileTheScriptComesInDropsIt() {
        val padding = slowScriptHead()
        server.answer(iframePath, 200, iframeBody)
        val sentAgain = CountDownLatch(1)
        val more = CountDownLatch(1)
        val never = CountDownLatch(1)
        server.route(scriptPath) { out ->
            LoopbackServer.startChunked(out, 200, listOf("Content-Type: text/javascript"))
            LoopbackServer.chunk(out, padding)
            sentAgain.countDown()
            // A socket read that waits is not woken by an interrupt; the next bytes are, as on a slow download.
            more.await(10, TimeUnit.SECONDS)
            LoopbackServer.chunk(out, "//more\n".toByteArray())
            never.await(10, TimeUnit.SECONDS)
        }
        var failure: Throwable? = null
        val dropped = thread { failure = failureOf { lookup() } }
        assertTrue(sentAgain.await(10, TimeUnit.SECONDS))
        Thread.sleep(200)
        val started = System.nanoTime()
        dropped.interrupt()
        Thread.sleep(100)
        more.countDown()
        dropped.join(10_000)
        assertTrue("took ${(System.nanoTime() - started) / 1_000_000} ms", System.nanoTime() - started < 3_000_000_000L)
        assertEquals(Cause.SCRIPT, noteOf(failure!!).cause)
        assertNull(TvPlayerScript.load())
        assertTrue("no evaluation may have started", evaluationThreadsAlive().isEmpty())
        never.countDown()
        serveGood()
        assertEquals(signedUrl, lookup())
        assertEquals(listOf("GET $iframePath", "GET $scriptPath", "GET $iframePath", "GET $scriptPath"), server.requests.toList())
    }

    @Test(timeout = 30_000) fun aThreadThatIsAlreadyInterruptedMakesNoRequest() {
        serveGood()
        Thread.currentThread().interrupt()
        val failure = failureOf { lookup() }
        assertEquals(Cause.SCRIPT, noteOf(failure).cause)
        assertTrue(server.requests.toString(), server.requests.isEmpty())
    }

    // ---- the source ----

    @Test(timeout = 30_000) fun aMarkedRequestForAnotherOriginOrAnotherUrlIsSourceAndNoRequestIsMade() {
        serveGood()
        other.answer(iframePath, 200, iframeBody)
        // The allowed origin is the first server: http, 127.0.0.1 and its port.
        val allowed = server.origin
        val cases = listOf(
            "another scheme" to allowed.replace("http://", "https://") + iframePath,
            "another port" to other.origin + iframePath,
            "a host that only starts like it" to "http://127.0.0.1.invalid:${server.port}$iframePath",
            "a user part that looks like the origin" to "http://127.0.0.1:${server.port}@${other.host}:${other.port}$iframePath",
        )
        for ((name, url) in cases) {
            val mark = TvScriptRequest.Mark(TvScriptRequest.Kind.IFRAME, url, 1_000)
            val failure = failureOf { TvScriptRequest.marking(mark) { get(url) } }
            assertTrue("$name: $failure", failure is TvScriptFailure)
            assertEquals(name, Cause.SOURCE, (failure as TvScriptFailure).reason)
            assertQuiet(failure)
        }
        // The right origin but not the URL that the mark names.
        val mark = TvScriptRequest.Mark(TvScriptRequest.Kind.IFRAME, allowed + iframePath, 1_000)
        val failure = failureOf { TvScriptRequest.marking(mark) { get("$allowed/elsewhere") } }
        assertEquals(Cause.SOURCE, (failure as TvScriptFailure).reason)
        assertTrue(server.requests.toString(), server.requests.isEmpty())
        assertTrue(other.requests.toString(), other.requests.isEmpty())
    }

    @Test fun theMarkIsScopedAndTheOldOneComesBack() {
        val outer = TvScriptRequest.Mark(TvScriptRequest.Kind.IFRAME, "a", 1)
        val inner = TvScriptRequest.Mark(TvScriptRequest.Kind.SCRIPT, "b", 2)
        assertNull(TvScriptRequest.current())
        TvScriptRequest.marking(outer) {
            assertEquals(outer, TvScriptRequest.current())
            failureOf { TvScriptRequest.marking(inner) { throw IllegalStateException() } }
            assertEquals(outer, TvScriptRequest.current())
        }
        assertNull(TvScriptRequest.current())
    }

    // ---- the phone path ----

    @Test(timeout = 30_000) fun aRequestWithoutTheMarkStillFollowsRedirectsAndReadsEverything() {
        // 300 KiB: over the 256 KiB of the iframe, which only a marked request is held to.
        val big = "x".repeat(300 * 1024)
        server.answer("/start", 302, "", listOf("Location: ${other.origin}/end"))
        other.answer("/end", 200, big)

        val response = get(server.origin + "/start")
        assertEquals(200, response.responseCode())
        assertEquals(big.length, response.responseBody().length)
        assertEquals(other.origin + "/end", response.latestUrl())
        assertEquals(listOf("GET /start"), server.requests.toList())
        assertEquals(listOf("GET /end"), other.requests.toList())
    }

    @Test(timeout = 30_000) fun tvStreamInfoRejectsScriptRedirectBeforeFollowingIt() {
        server.answer(scriptPath, 302, "", listOf("Location: ${other.origin}$scriptPath"))
        other.answer(scriptPath, 200, playerBody)
        val result = runCatching { TvLookup(Phase.STREAM_INFO).run { get(server.origin + scriptPath) } }
        assertTrue(other.requests.toString(), other.requests.isEmpty())
        assertTrue(result.exceptionOrNull() is TvStreamDenied)
        assertEquals(listOf("GET $scriptPath"), server.requests.toList())
    }

    @Test(timeout = 30_000) fun tvStreamInfoLimitsBothPlayerResources() {
        TvScriptRequest.scriptLimitBytes = 32
        TvScriptRequest.iframeLimitBytes = 32
        for (path in listOf(scriptPath, iframePath)) {
            server.answer(path, 200, "x".repeat(33))
            val failure = failureOf { TvLookup(Phase.STREAM_INFO).run { get(server.origin + path) } }
            assertEquals(Cause.SIZE, noteOf(failure).cause)
            assertQuiet(failure)
        }
    }

    @Test(timeout = 30_000) fun tvStreamInfoChecksOriginBeforeSendingTheRequest() {
        other.answer(scriptPath, 200, playerBody)
        val result = runCatching { TvLookup(Phase.STREAM_INFO).run { get(other.origin + scriptPath) } }
        assertTrue(other.requests.isEmpty())
        assertEquals(Cause.SOURCE, noteOf(result.exceptionOrNull()!!).cause)
        server.answer(scriptPath, 200, playerBody)
        assertEquals(playerBody, TvLookup(Phase.STREAM_INFO).run { get(server.origin + scriptPath).responseBody() })
    }

    @Test(timeout = 30_000) fun anUnmarkedBaseJsInsideALookupIsExchangedAsToday() {
        // What NewPipe's own player manager does on the phone path: no mark, so a redirect is followed and the
        // answer is checked as before.
        server.answer("/x/base.js", 302, "", listOf("Location: ${other.origin}/y/base.js"))
        other.answer("/y/base.js", 200, playerBody)
        val body = TvLookup(Phase.FORMAT).run { get(server.origin + "/x/base.js").responseBody() }
        assertEquals(playerBody, body)
        assertEquals(listOf("GET /y/base.js"), other.requests.toList())
    }
}
