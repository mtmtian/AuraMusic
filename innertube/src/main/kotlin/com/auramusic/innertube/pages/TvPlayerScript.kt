package com.auramusic.innertube

import com.auramusic.innertube.TvLookupNote.Cause
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.regex.Pattern

/**
 * The player script of the TV signed lookup, once per process. Used only by the TV branch of
 * NewPipeUtils.resolveUrl: the phone path keeps NewPipeExtractor's own player manager.
 *
 * A lookup that needs it while there is neither a solver nor an evaluation fetches the script on its own thread
 * (two cold lookups at once each fetch; a lookup interrupted while fetching drops what it fetched), through
 * NewPipe.getDownloader() (the
 * app's NewPipeDownloaderImpl), so the guards of the active TvLookup apply to these requests as to any
 * other: refusal latching, the check of the script body, the wire. The two requests carry the mark of
 * [TvScriptRequest], which is what makes the downloader take them from one origin only, follow no redirect and
 * read no more than a size limit. Then the evaluation runs once on a dedicated thread with a large stack,
 * and every lookup that needs it waits for that one evaluation. A lookup that is interrupted while it waits
 * is interrupted and nothing more: the evaluation goes on and the next lookup uses it. The evaluation is
 * stopped by the engine when it runs too long (see [TvPlayerSolver]), so that thread ends at its limit,
 * unless a native builtin loops in Java: the engine cannot stop that (see RhinoEngine in TvPlayerSolver.kt).
 *
 * The first solver wins and is kept for the life of the process, like NewPipe's own player cache. A load
 * that failed for a reason that the same script will always repeat (BUILDER, EVAL, ENGINE) is kept too,
 * as the same exception instance, so that a repeat is recognised and costs no request. So is a process heap
 * limit under [MINIMUM_HEAP_LIMIT_BYTES] (HEAP_LIMIT), which is decided before anything is fetched. A failure
 * that the machine may get over (MEMORY, an OutOfMemoryError while evaluating, and EVAL_TIME, an evaluation
 * that ran too long) is kept only for [COOL_DOWN_NANOS]: the same instance, and no request, and after that the
 * next lookup starts over. Anything else is not kept: too little free heap (HEAP_LOW, which is measured
 * again by every lookup), a transport failure, a refusal, a script that did not pass the check, an iframe
 * without a player, a script from another source or over its size limit, and every failed call of a solver
 * that did load.
 */
internal object TvPlayerScript {
    // The two fetches duplicate YoutubeJavaScriptExtractor of NewPipeExtractor 0.26.5, which is package
    // private: the iframe API URL, its player hash pattern and the base.js URL format are the same. Iframe
    // only. There is no fallback to the embedded watch page.
    private const val IFRAME_PATH = "/iframe_api"
    private const val SCRIPT_PATH_FORMAT = "/s/player/%s/player_ias.vflset/en_GB/base.js"
    private val PLAYER_HASH = Pattern.compile("player\\\\/([a-z0-9]{8})\\\\/")

    private const val EVALUATION_STACK_BYTES = 32L * 1024 * 1024

    // Compiling the player script in Rhino peaks at 120-140 MiB of live Java heap (measured on JVM 21 over
    // four real players; 6e20d3a8 fails at -Xmx104m and works at 120m, c271e571 fails at 120m and works
    // at 136m), on top of the app's own heap. The TV manifest sets largeHeap, which raises the limit to
    // dalvik.vm.heapsize, but a device may still give less, and an OutOfMemoryError on the evaluation thread
    // can take another thread down, so below 256 MiB of heap limit the lookup still does not even fetch.
    // That is a property of the process and is kept.
    private const val MINIMUM_HEAP_LIMIT_BYTES = 256L * 1024 * 1024

    // A limit is not enough: the heap that the app already uses counts. c271e571 compiles at -Xmx256m with
    // 112 MiB live and fails with 128 MiB live (review-c/logs/r2-ballast.log), so 160 MiB of free heap, with
    // some margin, is what the compile needs. That is a state of the moment: it is measured again by every
    // lookup, never kept.
    private const val NEEDED_FREE_HEAP_BYTES = 160L * 1024 * 1024

    // How long an out of memory error or an evaluation that ran too long is kept. Long enough that a script
    // the machine cannot take is not fetched and run again at every lookup, short enough that it recovers.
    private const val COOL_DOWN_NANOS = 5L * 60 * 1_000_000_000

    // The query only, and an n of its own: not nn, not an, not a path segment. A value is not empty.
    private val N_PARAMETER = Regex("""(?<=[?&])n=([^&#]+)""")

    private val lock = Any()
    private var solver: TvPlayerSolver? = null

    // Kept for the process.
    private var failure: TvScriptFailure? = null

    // Kept for the cool-down, which started at coolingSince on the clock.
    private var cooling: TvScriptFailure? = null
    private var coolingSince = 0L
    private var pending: FutureTask<TvPlayerSolver>? = null

    // One load, on the clock: the heap checks and the two fetches of one lookup, on its own thread, then the
    // evaluation if that lookup starts it. Its fetch is its own: a lookup interrupted while fetching drops it.
    private class Loading(val since: Long) {
        var step = TvScriptLoad.Step.HEAP
        var stepSince = since
        // What each running step took before the current one, by ordinal.
        val spent = LongArray(TvScriptLoad.Step.EVAL.ordinal + 1)
        var script: TvScriptRequest.Mark? = null
    }

    // The lookups loading on their own threads, until they start the evaluation, join one or fail.
    private val loading = mutableListOf<Loading>()

    // The load that started pending. When its evaluation ends it is frozen into last, for the lines that follow.
    private var evaluating: Loading? = null
    private var last: TvScriptLoad? = null

    // Counts resets. An evaluation that outlives a reset must not publish into the state that followed it.
    private var generation = 0

    /** The deciphered form of the obfuscated signature [s]. */
    fun signature(s: String): String = loaded().signature(s)

    /**
     * [url] with the value of its n query parameter replaced by the player's answer for it. A URL without an
     * n parameter comes back as it is, with no request and no evaluation.
     */
    fun throttled(url: String): String {
        val queryStart = url.indexOf('?')
        if (queryStart < 0) return url
        val queryEnd = url.indexOf('#', queryStart).let { if (it < 0) url.length else it }
        val value = N_PARAMETER.find(url.substring(0, queryEnd), queryStart)?.groups?.get(1) ?: return url
        // The value goes in and comes out as written in the URL, as it did through NewPipe. Only that value
        // changes: every other character of the URL stays as it was.
        val solved = loaded().n(value.value)
        return url.substring(0, value.range.first) + escape(solved) + url.substring(value.range.last + 1)
    }

    /**
     * The load of the script: the evaluation when one runs, otherwise the newest lookup still loading on its own
     * thread, otherwise the last load whose evaluation ended (DONE or FAILED), otherwise null (nothing evaluated
     * yet; a load that failed or was interrupted before its evaluation leaves nothing). A lookup whose caller
     * stopped waiting at its cap reads from it whether waiting on still makes sense. Reads state only.
     */
    fun load(): TvScriptLoad? = synchronized(lock) {
        val running = evaluating ?: loading.maxByOrNull { it.since }
        running?.let { snapshot(it, clock(), loading.size) } ?: last
    }

    // Called with the lock held.
    private fun snapshot(load: Loading, now: Long, others: Int): TvScriptLoad {
        fun part(step: TvScriptLoad.Step) =
            millis(load.spent[step.ordinal] + if (load.step == step) now - load.stepSince else 0L)
        return TvScriptLoad(load.step, millis(now - load.since), millis(now - load.stepSince),
            part(TvScriptLoad.Step.HEAP), part(TvScriptLoad.Step.IFRAME), part(TvScriptLoad.Step.SCRIPT),
            part(TvScriptLoad.Step.EVAL), (load.script?.received?.get() ?: 0L) / 1024, others)
    }

    private fun millis(nanos: Long) = nanos / 1_000_000

    // The end of one step and the start of the next. DONE and FAILED end the load.
    private fun advance(load: Loading, step: TvScriptLoad.Step, script: TvScriptRequest.Mark? = null) = synchronized(lock) {
        val now = clock()
        load.spent[load.step.ordinal] += now - load.stepSince
        load.step = step
        load.stepSince = now
        if (script != null) load.script = script
    }

    /** The heap that the lookup measures. Seam: tests replace it. Reset restores the process heap. */
    @Volatile internal var heap: TvHeap = RuntimeHeap

    /** A monotonic clock in nanoseconds, for the cool-down and load(). Seam: tests replace it. Reset restores it. */
    @Volatile internal var clock: () -> Long = System::nanoTime

    /**
     * Forgets the solver, a kept failure, a running evaluation, the loads in progress and the last load, and restores
     * every seam. For tests.
     */
    fun reset() = synchronized(lock) {
        heap = RuntimeHeap
        clock = System::nanoTime
        TvPlayerSolver.resetLimits()
        TvScriptRequest.reset()
        generation++
        solver = null
        failure = null
        cooling = null
        pending = null
        loading.clear()
        evaluating = null
        last = null
    }

    private fun escape(value: String) = java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun loaded(): TvPlayerSolver {
        val running = synchronized(lock) {
            settled()?.let { return it }
            if (heap.max() < MINIMUM_HEAP_LIMIT_BYTES) {
                // The limit is fixed for the process, so this is kept like any failure the script would repeat.
                throw TvScriptFailure(Cause.HEAP_LIMIT, "The heap limit is too small to evaluate the player script")
                    .also { failure = it }
            }
            pending
        }
        if (running != null) return await(running)

        // From here until the evaluation runs, this lookup is the load (see load()). It leaves the list in the same
        // locked step that starts or joins an evaluation, so the load is never reported missing in between.
        val mine = Loading(clock())
        synchronized(lock) { loading += mine }
        try {
            requireFreeHeap()
            val code = fetch(mine)
            val joined = synchronized(lock) {
                // Another lookup may have got here first while this one was fetching.
                settled()?.let { loading -= mine; return it }
                pending?.also { loading -= mine }
            }
            if (joined != null) return await(joined)

            // The evaluation is about to start. The fetch took time, and the heap may have changed in it.
            advance(mine, TvScriptLoad.Step.HEAP)
            requireFreeHeap()
            val evaluation = synchronized(lock) {
                settled()?.let { loading -= mine; return it }
                loading -= mine
                pending ?: start(code).also {
                    pending = it
                    evaluating = mine
                    advance(mine, TvScriptLoad.Step.EVAL)
                }
            }
            return await(evaluation)
        } finally {
            // A failure or an interruption on the way: what this lookup fetched is dropped with it.
            synchronized(lock) { loading -= mine }
        }
    }

    // Called with the lock held. The solver when there is one; null when there is none to use; and a failure
    // that is still kept is thrown, as the same instance. A cool-down that has run out is forgotten.
    private fun settled(): TvPlayerSolver? {
        solver?.let { return it }
        failure?.let { throw it }
        cooling?.let {
            if (clock() - coolingSince < COOL_DOWN_NANOS) throw it
            cooling = null
        }
        return null
    }

    // The free heap is what the limit leaves after the heap in use: limit - (committed - free of the committed).
    private fun freeHeapBytes(probe: TvHeap) = probe.max() - (probe.total() - probe.free())

    // Never kept: the next lookup measures again, and memory may be back by then.
    private fun requireFreeHeap() {
        val probe = heap
        if (freeHeapBytes(probe) >= NEEDED_FREE_HEAP_BYTES) return
        // Garbage may be all that is in the way. Ask once, and measure again before giving up.
        probe.gc()
        if (freeHeapBytes(probe) >= NEEDED_FREE_HEAP_BYTES) return
        throw TvScriptFailure(Cause.HEAP_LOW, "Too little of the heap is free to evaluate the player script")
    }

    private fun await(evaluation: FutureTask<TvPlayerSolver>): TvPlayerSolver =
        try {
            evaluation.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }

    // Called with the lock held.
    private fun keep(outcome: TvScriptFailure) {
        when (outcome.reason) {
            // What the same script would do again, for as long as the process lives.
            Cause.BUILDER, Cause.EVAL, Cause.ENGINE -> failure = outcome
            // What the machine may get over: kept for a while.
            Cause.MEMORY, Cause.EVAL_TIME -> {
                cooling = outcome
                coolingSince = clock()
            }
            else -> Unit
        }
    }

    // Called with the lock held.
    private fun start(code: String): FutureTask<TvPlayerSolver> {
        val mine = generation
        val task = FutureTask(Callable<TvPlayerSolver> {
            val outcome = try {
                TvPlayerSolver.load(code)
            } catch (e: TvScriptFailure) {
                e
            } catch (e: Throwable) {
                // Nothing may end this thread without an answer: the lookups that wait would wait for good.
                TvScriptFailure(Cause.EVAL, "The player script could not be evaluated", e)
            }
            synchronized(lock) {
                if (generation == mine) {
                    pending = null
                    evaluating?.let {
                        advance(it, if (outcome is TvPlayerSolver) TvScriptLoad.Step.DONE else TvScriptLoad.Step.FAILED)
                        last = snapshot(it, it.stepSince, 0)
                    }
                    evaluating = null
                    when (outcome) {
                        is TvPlayerSolver -> solver = outcome
                        is TvScriptFailure -> keep(outcome)
                    }
                }
            }
            if (outcome is TvScriptFailure) throw outcome
            outcome as TvPlayerSolver
        })
        Thread(null, task, "tv-player-evaluation", EVALUATION_STACK_BYTES).apply { isDaemon = true }.start()
        return task
    }

    // On the lookup thread. A failure here is the lookup's own and is never kept.
    private fun fetch(mine: Loading): String {
        advance(mine, TvScriptLoad.Step.IFRAME)
        val iframe = download(TvScriptRequest.Mark(
            TvScriptRequest.Kind.IFRAME, TvScriptRequest.origin + IFRAME_PATH, TvScriptRequest.iframeLimitBytes))
        val hash = PLAYER_HASH.matcher(iframe).let { if (it.find()) it.group(1) else null }
            ?: throw TvScriptFailure(Cause.SCRIPT, "The iframe resource names no player")
        val script = TvScriptRequest.Mark(
            TvScriptRequest.Kind.SCRIPT, TvScriptRequest.origin + String.format(SCRIPT_PATH_FORMAT, hash),
            TvScriptRequest.scriptLimitBytes)
        advance(mine, TvScriptLoad.Step.SCRIPT, script)
        return download(script)
    }

    private fun download(mark: TvScriptRequest.Mark): String =
        try {
            // The mark is what the downloader reads to tell this request from every other.
            TvScriptRequest.marking(mark) { NewPipe.getDownloader().get(mark.url, Localization.DEFAULT).responseBody() }
        } catch (e: TvStreamDenied) {
            throw e
        } catch (e: IOException) {
            throw TvScriptFailure(Cause.SCRIPT, "The player script could not be fetched", e)
        } catch (e: ReCaptchaException) {
            throw TvScriptFailure(Cause.SCRIPT, "The player script could not be fetched", e)
        }
}

/**
 * A load of the TV player script (TvPlayerScript.load), for a caller whose lookup ran past its cap: closed values
 * and counts only, never a URL, a host or a body. Times are in milliseconds. [millis] runs from the moment a lookup
 * began to load the script, through its heap checks and both fetches into the evaluation, to now or to its end;
 * [stepMillis] from the start of [step]. [heapMillis] (both checks), [iframeMillis], [scriptMillis] and [evalMillis]
 * are what each step took, the current one so far. [scriptKib] is how much of base.js came in, in KiB, rounded down.
 * [loading] is how many lookups were fetching on their own threads.
 */
class TvScriptLoad(
    val step: Step,
    val millis: Long,
    val stepMillis: Long,
    val heapMillis: Long,
    val iframeMillis: Long,
    val scriptMillis: Long,
    val evalMillis: Long,
    val scriptKib: Long,
    val loading: Int,
) {
    /**
     * HEAP: a free-heap check, before or after the fetches. IFRAME, SCRIPT: the two fetches. EVAL: the evaluation.
     * DONE, FAILED: the last load, whose evaluation ended with a solver or without one.
     */
    enum class Step {
        HEAP, IFRAME, SCRIPT, EVAL, DONE, FAILED;

        /** Still loading: a caller may wait for it. */
        val running get() = ordinal <= EVAL.ordinal
    }
}

/** What the lookup knows about the Java heap. A seam: tests put a fake under it. */
internal interface TvHeap {
    fun max(): Long
    fun total(): Long
    fun free(): Long
    fun gc()
}

internal object RuntimeHeap : TvHeap {
    override fun max() = Runtime.getRuntime().maxMemory()
    override fun total() = Runtime.getRuntime().totalMemory()
    override fun free() = Runtime.getRuntime().freeMemory()
    override fun gc() = Runtime.getRuntime().gc()
}
