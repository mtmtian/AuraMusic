package com.auramusic.innertube

import org.schabi.newpipe.extractor.exceptions.*
import java.io.IOException
import java.io.InterruptedIOException
import java.lang.ref.WeakReference
import java.net.SocketTimeoutException
import java.util.concurrent.CancellationException

/** Closed values only. No identifier, request, response or exception survives a lookup. */
class TvLookupNote(
    val phase: Phase,
    val problem: Problem,
    val wire: Wire,
    val cause: Cause = Cause.OTHER,
    val repeat: Boolean = false,
) {
    /**
     * Where in the player-script work the failure came from. Derived from exception types (TvFieldFailure,
     * TvScriptFailure) and NewPipe's exact message constants. No message is logged.
     *
     * Kept for the process by TvPlayerScript, as the same instance (so that a repeat is recognised):
     * BUILDER, EVAL, ENGINE and HEAP_LIMIT. Kept for a five minute cool-down: MEMORY and EVAL_TIME. Every
     * other cause is not kept: HEAP_LOW (the free heap, measured again by every lookup), RUN_TIME (a call
     * that ran too long: the solver stays), SOURCE (a script request that was not for the expected source, or
     * was redirected) and SIZE (a response over its size limit) are fresh each time.
     */
    enum class Cause {
        FIELD, SCRIPT, SIG_PATTERN, SIG_FUNCTION, SIG_RUN, N_FUNCTION, N_RUN, ENGINE, BUILDER, EVAL, MEMORY,
        HEAP_LIMIT, HEAP_LOW, EVAL_TIME, RUN_TIME, SOURCE, SIZE, OTHER,
    }
    enum class Phase { FORMAT, PARAMS, SIGN_FIELD, PARAM_FIELD, URL_FIELD, ADDRESS, SIGNATURE, THROTTLE, STREAM_INFO }
    enum class Problem { PARSE, INVALID_SCRIPT, SCRIPT_MISSING, SCRIPT_SERVER, TIMEOUT, NETWORK, RESPONSE, CHALLENGE, LOGIN, RESTRICTED, UNAVAILABLE, WRAPPED, WRAPPED_TIMEOUT, WRAPPED_IO, WRAPPED_PARSE, DENIED }
    enum class Wire { UNSEEN, HTTP_OK, HTTP_AUTH, HTTP_BLOCK, HTTP_LIMIT, HTTP_MISSING, HTTP_SERVER, HTTP_OTHER, IO_TIMEOUT, IO_ERROR }
}

/** A field the format itself should carry is missing. A marker, so FIELD never depends on message text. */
internal class TvFieldFailure(message: String) : ParsingException(message)

/** The TV player solver could not do its work. [reason] names the step, so the cause never depends on message text. */
internal class TvScriptFailure(val reason: TvLookupNote.Cause, message: String, cause: Throwable? = null) :
    ParsingException(message, cause)

// NewPipeExtractor 0.26.5 messages, matched by exact equality on chain elements. Never by contains,
// and never any message that embeds a pattern or script text (those are RegexException messages).
private val causeByMessage = mapOf(
    "Could not find deobfuscation function with any of the known patterns" to TvLookupNote.Cause.SIG_PATTERN,
    "Could not parse deobfuscation function" to TvLookupNote.Cause.SIG_FUNCTION,
    "Could not get signature parameter deobfuscation JavaScript function" to TvLookupNote.Cause.SIG_FUNCTION,
    "Could not run signature parameter deobfuscation JavaScript function" to TvLookupNote.Cause.SIG_RUN,
    "Could not find deobfuscation function with any of the known patterns in the base JavaScript player code" to TvLookupNote.Cause.N_FUNCTION,
    "Could not get throttling parameter deobfuscation JavaScript function" to TvLookupNote.Cause.N_FUNCTION,
    "Could not run throttling parameter deobfuscation JavaScript function" to TvLookupNote.Cause.N_RUN,
    "The extracted and built JavaScript URL is invalid" to TvLookupNote.Cause.SCRIPT,
    "Could not fetch IFrame resource" to TvLookupNote.Cause.SCRIPT,
    "IFrame resource didn't provide JavaScript base player's hash" to TvLookupNote.Cause.SCRIPT,
    "Could not fetch embedded watch page" to TvLookupNote.Cause.SCRIPT,
    "Embedded watch page didn't provide JavaScript base player's URL" to TvLookupNote.Cause.SCRIPT,
    "Could not get JavaScript base player's code" to TvLookupNote.Cause.SCRIPT,
)

/** Outermost first. The deepest element that names a cause wins, so a wrapper never hides the pattern miss. */
private fun causeOf(chain: List<Throwable>): TvLookupNote.Cause = when {
    chain.any { it is LinkageError } -> TvLookupNote.Cause.ENGINE
    else -> chain.asReversed().firstNotNullOfOrNull {
        when {
            it is TvFieldFailure -> TvLookupNote.Cause.FIELD
            it is TvScriptFailure -> it.reason
            it is ParsingException -> causeByMessage[it.message]
            else -> null
        }
    } ?: TvLookupNote.Cause.OTHER
}

/**
 * Throwables of earlier TV lookup failures in this process. Held weakly and compared with ===, never
 * equals: a Throwable subclass may override equals, and the point is to see the same cached instance
 * again. Memory only, never keyed by song or session.
 */
private object SeenFailures {
    private val buckets = HashMap<Int, MutableList<WeakReference<Throwable>>>()

    /** True when any element was recorded by an earlier call. Records the rest. */
    @Synchronized
    fun record(chain: List<Throwable>): Boolean {
        buckets.values.forEach { list -> list.removeAll { it.get() == null } }
        buckets.values.removeAll { it.isEmpty() }
        var repeated = false
        for (throwable in chain) {
            val bucket = buckets.getOrPut(System.identityHashCode(throwable)) { mutableListOf() }
            if (bucket.any { it.get() === throwable }) repeated = true else bucket += WeakReference(throwable)
        }
        return repeated
    }
}

class TvLookupTimeout(val note: TvLookupNote) : SocketTimeoutException()
class TvLookupIo(val note: TvLookupNote) : IOException("TV lookup failed")

// Both entry points are synchronous inside runInterruptible. Only their downloader calls
// participate. Restore the previous scope even on cancellation, never key by song or session.
internal class TvLookup(private var phase: TvLookupNote.Phase) {
    private var wire = TvLookupNote.Wire.UNSEEN
    private var refused: TvStreamDenied? = null

    companion object {
        private val local = ThreadLocal<TvLookup>()
        fun active(): TvLookup? = local.get()
    }

    fun at(value: TvLookupNote.Phase) { phase = value }

    val isStreamInfo get() = phase == TvLookupNote.Phase.STREAM_INFO

    private fun latched() { refused?.let { throw it } }

    // No request after a refusal. None either once the caller has stopped waiting: runInterruptible
    // interrupts this thread on cancellation, and work that ignored the interrupt would otherwise go on
    // to its next request. The flag stays set for the code that owns the thread.
    fun beforeRequest() {
        latched()
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
    }

    // The dependency caches the player body and some parsing failures process-wide.
    // Do not feed a transport error or a document into that cache. Latch the failure
    // for this synchronous lookup so the library cannot retry it via its other path.
    fun checkScript(code: Int, body: String, html: Boolean, redirected: Boolean) {
        val document = html || body.trimStart().startsWith("<")
        if (code == 200 && !document && body.isNotBlank()) return
        // Every failure is latched alike. The problem only records how much the answer says.
        // A status that itself reports the script as absent, or a server error that is not a
        // document, is an ordinary fetch failure. A 200 that is a document or empty, a 5xx
        // document, any other status and any failure reached through a redirect can be a
        // consent, sign-in or block page, and nothing in the answer tells those from an outage.
        // They stay INVALID_SCRIPT, which callers treat as a refusal. The original app has no
        // such guard and went on to its next source in every one of these cases.
        refused = denial(when {
            redirected -> TvLookupNote.Problem.INVALID_SCRIPT
            code == 404 || code == 410 -> TvLookupNote.Problem.SCRIPT_MISSING
            code in 500..599 && !document -> TvLookupNote.Problem.SCRIPT_SERVER
            else -> TvLookupNote.Problem.INVALID_SCRIPT
        })
        latched()
    }

    /** An answer that no redirect led to. */
    fun checkScript(code: Int, body: String, html: Boolean) = checkScript(code, body, html, redirected = false)

    fun response(code: Int) {
        wire = when (code) {
            in 200..299 -> TvLookupNote.Wire.HTTP_OK
            401 -> TvLookupNote.Wire.HTTP_AUTH
            403, 451 -> TvLookupNote.Wire.HTTP_BLOCK
            429 -> TvLookupNote.Wire.HTTP_LIMIT
            404, 410 -> TvLookupNote.Wire.HTTP_MISSING
            in 500..599 -> TvLookupNote.Wire.HTTP_SERVER
            else -> TvLookupNote.Wire.HTTP_OTHER
        }
        // An extractor may catch and wrap the first refusal. Never let it issue another
        // request, or accept a result from this lookup after an explicit refusal.
        if (code == 401 || code == 403 || code == 429 || code == 451) {
            val problem = if (code == 429) TvLookupNote.Problem.CHALLENGE else TvLookupNote.Problem.DENIED
            refused = denial(problem)
            latched()
        }
    }

    fun io(e: IOException) {
        if (refused == null) wire = if (e is SocketTimeoutException)
            TvLookupNote.Wire.IO_TIMEOUT else TvLookupNote.Wire.IO_ERROR
    }

    private fun denial(problem: TvLookupNote.Problem) = TvStreamDenied(when (problem) {
        TvLookupNote.Problem.CHALLENGE -> TvStreamDenied.Kind.CHALLENGE
        TvLookupNote.Problem.LOGIN -> TvStreamDenied.Kind.SIGN_IN_CHECK
        else -> TvStreamDenied.Kind.UNAVAILABLE
    }).also { it.note = TvLookupNote(phase, problem, wire) }

    private fun chainOf(e: Throwable) = generateSequence(e) { it.cause }.take(10).toList()

    // Every classified failure is recorded, so the next one can tell it saw the same instance before.
    private fun failureNote(chain: List<Throwable>, problem: TvLookupNote.Problem) =
        TvLookupNote(phase, problem, wire, causeOf(chain), SeenFailures.record(chain))

    // What may never become an ordinary lookup failure, for an Exception and an engine Error alike.
    private fun stopOnCancellationOrRefusal(chain: List<Throwable>) {
        chain.filterIsInstance<CancellationException>().firstOrNull()?.let { throw it }
        chain.filterIsInstance<InterruptedException>().firstOrNull()?.let { throw it }
        latched()
        val restriction = chain.filterIsInstance<ContentNotAvailableException>()
        // ContentNotAvailable and SignInConfirmNotBot both extend ParsingException.
        // A generic wrapper is not evidence of a specific account or rights issue.
        when {
            chain.any { it is ReCaptchaException } -> throw denial(TvLookupNote.Problem.CHALLENGE)
            chain.any { it is SignInConfirmNotBotException } -> throw denial(TvLookupNote.Problem.LOGIN)
            restriction.any { it.javaClass != ContentNotAvailableException::class.java } ->
                throw denial(TvLookupNote.Problem.RESTRICTED)
            restriction.any { it.cause != null } -> throw denial(when {
                chain.any { it is SocketTimeoutException } -> TvLookupNote.Problem.WRAPPED_TIMEOUT
                chain.last() is IOException -> TvLookupNote.Problem.WRAPPED_IO
                chain.last() is ParsingException -> TvLookupNote.Problem.WRAPPED_PARSE
                else -> TvLookupNote.Problem.WRAPPED
            })
            restriction.isNotEmpty() -> throw denial(TvLookupNote.Problem.UNAVAILABLE)
        }
    }

    fun <T> run(block: () -> T): T {
        val previous = local.get()
        local.set(this)
        try {
            return block().also { latched() }
        } catch (e: Exception) {
            val chain = chainOf(e)
            stopOnCancellationOrRefusal(chain)
            val problem = when {
                chain.any { it is SocketTimeoutException } -> TvLookupNote.Problem.TIMEOUT
                chain.last() is IOException -> TvLookupNote.Problem.NETWORK
                chain.any { it is ParsingException } -> TvLookupNote.Problem.PARSE
                chain.any { it is IOException } -> TvLookupNote.Problem.NETWORK
                else -> TvLookupNote.Problem.RESPONSE
            }
            val note = failureNote(chain, problem)
            when {
                problem == TvLookupNote.Problem.TIMEOUT && phase == TvLookupNote.Phase.STREAM_INFO ->
                    throw TvLookupTimeout(note)
                problem == TvLookupNote.Problem.PARSE -> throw TvLookupParseFailure(note)
                else -> throw TvLookupIo(note)
            }
        } catch (e: LinkageError) {
            // The script engine could not start or load a class (ExceptionInInitializerError,
            // NoClassDefFoundError, NoSuchMethodError). That is a failed lookup like any unreadable
            // answer, not a crash. The evaluation thread classifies its own errors (TvPlayerSolver.load), and a
            // call classifies the stops of its own run limit (TvPlayerSolver: RUN_TIME, or an interruption that
            // comes back as an InterruptedException in the chain), so only another Error in a call on this
            // thread (out of memory, stack overflow) can still get here, and that propagates.
            // A cancellation or refusal in its chain still wins, exactly as on the Exception path.
            val chain = chainOf(e)
            stopOnCancellationOrRefusal(chain)
            throw TvLookupParseFailure(failureNote(chain, TvLookupNote.Problem.PARSE))
        } finally {
            if (previous == null) local.remove() else local.set(previous)
        }
    }
}
