package com.auramusic.innertube

import com.auramusic.innertube.TvLookupNote.Cause
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.Undefined
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import java.util.regex.Pattern

/**
 * One evaluated YouTube player script, for the TV signed lookup. The script is evaluated once, in one
 * Rhino scope, and both the signature (s) and the n parameter are then solved by calling the player's own
 * URL builder. Nothing is cut out of the script by text, so a function name that is another name's suffix
 * cannot be mistaken for it, and nothing depends on the shape of the signature or n functions themselves.
 *
 * The globalThis shim, the wrapper that is stripped and the n procedure follow NewPipeExtractor v0.27.1
 * (GPL-3.0, like this app). The builder finder follows yt-dlp EJS's approach: the builder is the function
 * that marks its URL with alr=yes, not a function found by a pattern on its body.
 *
 * Failures are [TvScriptFailure]s: BUILDER (no builder, or more than one candidate), EVAL (the script did not
 * evaluate, including a wrapper that is not the expected one), EVAL_TIME (the evaluation ran past its limit),
 * MEMORY (an OutOfMemoryError while evaluating), ENGINE (a LinkageError or any other VirtualMachineError, such
 * as a stack overflow, while evaluating), SIG_RUN and N_RUN (a call that throws or answers nothing) and
 * RUN_TIME (a call that ran past its limit, or waited that long behind another call).
 *
 * The engine itself enforces the limits: a Rhino instruction observer, which both the interpreter and the
 * regular expression matcher feed, stops a script that runs too long. An evaluation has [evaluationLimitMillis]
 * and is not stopped by an interrupt, so that the one cold start that every lookup waits for goes on after a
 * waiter has left. A call has [callLimitMillis] and an interrupt does stop it: it ends promptly with an
 * InterruptedException in its chain and the thread's interrupt flag still set. A stop is not a script
 * exception: no script catch or finally block runs after it (see [RhinoEngine] for the one thing that does
 * start while Rhino unwinds, and for what the limits cannot stop).
 *
 * Calls are serialized on the instance by a lock that is taken with a time limit and can be interrupted, so
 * that a lookup behind a long call leaves on interrupt, or with RUN_TIME at the limit, and never waits for good.
 * Evaluation is the caller's to place on a thread with a large stack: parsing and running a 3 MB script is
 * deep.
 */
class TvPlayerSolver private constructor(private val scope: Any, private val builder: String) {
    private val lock = ReentrantLock()

    /** True while a call holds the lock. Read-only, for tests that need to know that a call has begun. */
    internal val busy: Boolean get() = lock.isLocked

    /** The player's deciphered form of [s]. */
    fun signature(s: String): String =
        run(SIGNATURE_HELPER, s, Cause.SIG_RUN, "The player signature call failed")

    /** The player's transformed form of the n parameter value [n]. */
    fun n(n: String): String {
        val solved = run(THROTTLE_HELPER, n, Cause.N_RUN, "The player n call failed")
        // The player's n function returns this marker, followed by the input, when it throws.
        if (solved.startsWith(ENHANCED_EXCEPT)) throw TvScriptFailure(Cause.N_RUN, "The player n call failed")
        return solved
    }

    private fun run(helper: String, argument: String, reason: Cause, message: String): String {
        val limit = TimeUnit.MILLISECONDS.toNanos(callLimitMillis)
        // Interruptible: a waiter that is interrupted leaves with an InterruptedException, as any waiter does.
        if (!lock.tryLock(limit, TimeUnit.NANOSECONDS)) {
            throw TvScriptFailure(Cause.RUN_TIME, "The player call waited too long for an earlier call")
        }
        val solved = try {
            RhinoEngine.call(scope, helper, argument, System.nanoTime() + limit)
        } catch (e: RunLimitReached) {
            throw TvScriptFailure(Cause.RUN_TIME, "The player call ran too long")
        } catch (e: RunInterrupted) {
            // Ended as an interruption, for TvLookup to rethrow ahead of any classification. The flag is the
            // caller's and stays set.
            Thread.currentThread().interrupt()
            throw TvScriptFailure(reason, message, InterruptedException("The player call was interrupted"))
        } catch (e: Exception) {
            throw TvScriptFailure(reason, message, e)
        } finally {
            lock.unlock()
        }
        if (solved.isNullOrBlank()) throw TvScriptFailure(reason, message)
        return solved
    }

    override fun toString() = "TvPlayerSolver(builder=$builder)"

    companion object {
        private const val ENHANCED_EXCEPT = "enhanced_except"

        private const val EVALUATION_LIMIT_MILLIS = 60_000L
        private const val CALL_LIMIT_MILLIS = 2_000L

        /** The longest that an evaluation may run, in milliseconds, from the start of [load]. A seam for tests. */
        internal var evaluationLimitMillis: Long = EVALUATION_LIMIT_MILLIS

        /** The longest that one call may run, or wait for the lock, in milliseconds. A seam for tests. */
        internal var callLimitMillis: Long = CALL_LIMIT_MILLIS

        /** Back to the production limits. For tests. */
        internal fun resetLimits() {
            evaluationLimitMillis = EVALUATION_LIMIT_MILLIS
            callLimitMillis = CALL_LIMIT_MILLIS
        }

        // What NewPipeExtractor v0.27.1 strips (YoutubeThrottlingParameterUtils.buildHelperFunction).
        private const val WRAPPER_START = "var _yt_player={};(function(g){var window=this;"
        private const val WRAPPER_END = "})(_yt_player);"

        private const val SIGNATURE_HELPER = "__tvPlayerSignature"
        private const val THROTTLE_HELPER = "__tvPlayerThrottle"

        // The globalThis shim of NewPipeExtractor v0.27.1, as it is there.
        private const val SHIM = """var g = {};
if (typeof globalThis.XMLHttpRequest === "undefined") {
    globalThis.XMLHttpRequest = { prototype: {} };
}
if (typeof URL === "undefined") {
    globalThis.location = {
        hash: "",
        host: "www.youtube.com",
        hostname: "www.youtube.com",
        href: "https://www.youtube.com/",
        origin: "https://www.youtube.com",
        password: "",
        pathname: "/",
        port: "",
        protocol: "https:",
        search: "",
        username: "",
    };
} else {
    globalThis.location = new URL("https://www.youtube.com");
}
if (typeof globalThis.document === "undefined") {
    globalThis.document = Object.create(null);
}
if (typeof globalThis.navigator === "undefined") {
    globalThis.navigator = Object.create(null);
}
if (typeof globalThis.self === "undefined") {
    globalThis.self = globalThis;
}
if (typeof globalThis.window === "undefined") {
    globalThis.window = globalThis;
}
"""

        // `<builder>.set("alr","yes");<guard>&&` is the builder's mark. The guard is the argument that
        // the builder tests before it deciphers anything.
        private val MARK = Pattern.compile("""\.set\("alr","yes"\);([\w$]+)&&""")

        // A function definition. A name preceded by an identifier character or a dot is part of another
        // name or a property, not a definition of this one (NkG is not kG, g.X.kG is not kG).
        private val DEFINITION = Pattern.compile("""(?<![\w$.])([\w$]+)=function\(([^)]*)\)\{""")

        /**
         * Finds the builder, strips the wrapper and evaluates the script once. Runs on the calling thread,
         * which needs a large stack. The evaluation limit counts from here.
         */
        @JvmStatic
        fun load(playerCode: String): TvPlayerSolver {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(evaluationLimitMillis)
            try {
                val builder = findBuilder(playerCode)
                val stripped = strip(playerCode)
                return TvPlayerSolver(RhinoEngine.evaluate(deadline, SHIM + stripped, helpers(builder)), builder)
            } catch (e: TvScriptFailure) {
                throw e
            } catch (e: RunLimitReached) {
                throw TvScriptFailure(Cause.EVAL_TIME, "The player script ran too long while evaluating")
            } catch (e: Exception) {
                throw TvScriptFailure(Cause.EVAL, "The player script did not evaluate", e)
            } catch (e: LinkageError) {
                throw TvScriptFailure(Cause.ENGINE, "The script engine failed while evaluating the player", e)
            } catch (e: OutOfMemoryError) {
                throw TvScriptFailure(Cause.MEMORY, "The heap ran out while evaluating the player", e)
            } catch (e: VirtualMachineError) {
                throw TvScriptFailure(Cause.ENGINE, "The script engine failed while evaluating the player", e)
            }
        }

        private fun strip(code: String): String {
            val end = code.lastIndexOf(WRAPPER_END)
            if (!code.startsWith(WRAPPER_START) || end < WRAPPER_START.length || code.indexOf(WRAPPER_END) != end) {
                throw TvScriptFailure(Cause.EVAL, "The player script is not wrapped as expected")
            }
            return code.substring(WRAPPER_START.length, end) + code.substring(end + WRAPPER_END.length)
        }

        /** The one function that marks its URL with alr=yes, tests its last argument next and encloses the mark. */
        private fun findBuilder(code: String): String {
            val candidates = LinkedHashSet<String>()
            val marks = MARK.matcher(code)
            while (marks.find()) {
                val mark = marks.start()
                val lineStart = code.lastIndexOf('\n', mark) + 1
                // The closest definition on the line before the mark. Transparent bounds, so that the
                // guard on the name sees the character before the region.
                val definitions = DEFINITION.matcher(code).useTransparentBounds(true).region(lineStart, mark)
                var name: String? = null
                var parameters = ""
                var open = -1
                while (definitions.find()) {
                    name = definitions.group(1)
                    parameters = definitions.group(2).orEmpty()
                    open = definitions.end() - 1
                }
                if (name == null) continue
                val guardIsLastParameter = parameters.split(',').last().trim() == marks.group(1)
                if (guardIsLastParameter && closingBrace(code, open) > mark) candidates += name
            }
            if (candidates.size != 1) {
                throw TvScriptFailure(Cause.BUILDER, "The player script has no single URL builder")
            }
            return candidates.first()
        }

        /** The index of the brace that closes the one at [open], or -1. Quoted text is skipped. */
        private fun closingBrace(code: String, open: Int): Int {
            var depth = 0
            var i = open
            while (i < code.length) {
                val c = code[i]
                if (c == '"' || c == '\'' || c == '`') {
                    i++
                    while (i < code.length && code[i] != c) {
                        if (code[i] == '\\') i++
                        i++
                    }
                } else if (c == '{') {
                    depth++
                } else if (c == '}') {
                    if (--depth == 0) return i
                }
                i++
            }
            return -1
        }

        // The signature: the builder deciphers its last argument into the parameter that its second argument
        // names. The n procedure is NewPipeExtractor v0.27.1's, with the builder's name as the callee. It
        // calls the first method of the URL class that is not the accessor set, get, clone or the constructor.
        // The key is a let: Rhino 1.8.1 does not bind a const per iteration, so a const there keeps the
        // first key for every pass and the loop never gets past it.
        private fun helpers(builder: String) = """
function $SIGNATURE_HELPER(s) {
  var u = $builder("https://www.youtube.com/", "sig", encodeURIComponent(s));
  var v = u.get("sig");
  return v == null ? null : decodeURIComponent(v);
}
function $THROTTLE_HELPER(n) {
  const url = $builder("https://www.youtube.com/", "s", undefined);
  url.set("n", n);
  const proto = Object.getPrototypeOf(url);
  const keys = Object.keys(proto).concat(Object.getOwnPropertyNames(proto));
  for (let i = 0; i < keys.length; i++) {
    let key = keys[i];
    if (!["constructor", "set", "get", "clone"].includes(key)) {
      url[key]();
      break;
    }
  }
  return url.get("n");
}
"""
    }
}

// What stops a script. Errors and not exceptions, and private, so that nothing but this file can name them:
// Rhino hands an Error to no script catch or finally block unless FEATURE_ENHANCED_JAVA_ACCESS is on, so no
// script catch or finally block runs after a stop. An iterator's return() that Rhino calls while it unwinds
// (Array.from, loading a Set or a Map, and the like) does start, but it is stopped at its first observed
// instruction, because the instruction count is not reset after the observer throws.
private class RunLimitReached : Error("The script ran past its time limit")
private class RunInterrupted : Error("The script was interrupted")

/**
 * Rhino, called directly. :innertube compiles against org.mozilla:rhino for this (compileOnly; the version in
 * the catalog is the one NewPipeExtractor brings at run time) and the app has it at run time through
 * NewPipeExtractor, so a class that cannot be found is a LinkageError, which the caller reports as the engine.
 * Keep Rhino's types inside this object and its two classes: [TvPlayerSolver] then has none in its own
 * signatures, and loading it never needs Rhino.
 *
 * Interpreted mode: no class generation, as on Android. The scope is the safe standard objects: no Java
 * packages. One Context per thread and call, always exited.
 *
 * Known gap: a single native builtin that loops in Java (a giant Array.join, say, or
 * Array.prototype.indexOf.call({length:9007199254740991},1)) and the parse phase do not feed the instruction
 * observer, so neither is stopped by it. The parse is bounded by the size limit on the script (TvScriptRequest).
 * The consequence of a builtin that loops: in a call, the stuck thread keeps the solver's lock, so every later
 * call fails with RUN_TIME after its wait at the limit, until the process restarts; in an evaluation, the
 * thread never ends and TvPlayerScript's pending evaluation never clears, so every lookup leaves at its own
 * timeout.
 */
private object RhinoEngine {
    // Instructions between two looks at the clock and the interrupt flag: cheap, and a stop is prompt.
    private const val OBSERVER_THRESHOLD = 10_000

    private val factory = LimitedFactory()

    /**
     * Runs [block] in a Context that stops at [deadline] (a System.nanoTime value). When [interruptible] is
     * set, an interrupt of the thread stops it too.
     */
    private fun <T> within(deadline: Long, interruptible: Boolean, block: (Context) -> T): T {
        val context = factory.enterContext()
        try {
            if (context !is LimitedContext) throw IllegalStateException("The thread is already in another context")
            context.setInterpretedMode(true)
            context.start(deadline, interruptible)
            return block(context)
        } finally {
            Context.exit()
        }
    }

    /** A scope with the player and then the helpers evaluated in it, under one deadline. Interrupts do not count. */
    fun evaluate(deadline: Long, player: String, helpers: String): Any =
        within(deadline, interruptible = false) { context ->
            val scope = context.initSafeStandardObjects()
            context.evaluateString(scope, player, "player", 1, null)
            context.evaluateString(scope, helpers, "helpers", 1, null)
            scope
        }

    /** The global function [name] called with one string. Null when it answers null or undefined. Interrupts count. */
    fun call(scope: Any, name: String, argument: String, deadline: Long): String? =
        within(deadline, interruptible = true) { context ->
            val global = scope as Scriptable
            val function = global.get(name, global) as? Function ?: throw IllegalStateException("The player helper is missing")
            val result = function.call(context, global, global, arrayOf<Any?>(argument))
            if (result == null || Undefined.isUndefined(result)) null else Context.toString(result)
        }

    private class LimitedContext(factory: ContextFactory) : Context(factory) {
        private var deadline = 0L
        private var interruptCounts = false

        fun start(deadline: Long, interruptCounts: Boolean) {
            this.deadline = deadline
            this.interruptCounts = interruptCounts
        }

        /** An interrupt is the caller leaving: it goes ahead of the time limit when both hold. */
        fun observe() {
            if (interruptCounts && Thread.currentThread().isInterrupted) throw RunInterrupted()
            if (System.nanoTime() - deadline > 0) throw RunLimitReached()
        }
    }

    // hasFeature is not overridden: FEATURE_ENHANCED_JAVA_ACCESS stays off, which is what keeps a stop out of
    // reach of script try/catch/finally. TvPlayerSolverLimitTest pins it.
    private class LimitedFactory : ContextFactory() {
        override fun makeContext(): Context =
            LimitedContext(this).also { it.setInstructionObserverThreshold(OBSERVER_THRESHOLD) }

        override fun observeInstructionCount(cx: Context, instructionCount: Int) {
            (cx as LimitedContext).observe()
        }
    }
}
