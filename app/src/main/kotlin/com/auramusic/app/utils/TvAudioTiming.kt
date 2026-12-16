/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.utils

import com.auramusic.app.utils.TvEvidence.Stage
import com.auramusic.app.utils.YTPlayerUtils.AudioTransport
import com.auramusic.app.utils.YTPlayerUtils.PlaybackData
import com.auramusic.innertube.PoTokenProvider
import com.auramusic.innertube.TvScriptLoad
import com.auramusic.innertube.models.response.PlayerResponse
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Bounds TV-only work without changing source order or holding a cancelled caller. */
internal object TvAudioTiming {
    private const val TV_SIGNED_LOOKUP_TIMEOUT_MS = 4_000L

    /**
     * Everything a signed-in main does in a turn it leads only through its signed shape: the
     * signature lookup, the streaming PO token and both probes. The guests behind it served
     * such songs first before that turn existed, so the turn may cost them this much at most,
     * plus only a signature lookup that waited for the player script (TV_SCRIPT_LOAD_WAIT_MS).
     */
    private const val SIGNED_LEAD_BUDGET_MS = 5_000L

    /**
     * How long a signed main's leading turn may still wait for the player script past
     * TV_SIGNED_LOOKUP_TIMEOUT_MS. A lookup that needs the script fetches it on its own thread (iframe
     * and base.js), then it is evaluated once per process. On the projector the cap fell while the
     * evaluation still ran (r4b), then while the lookup was still loading with no evaluation yet (r5):
     * main gave up and a guest's refusal ended the song, and the cap's cancellation dropped any fetch.
     * The evaluation is shared, so the window runs from its start and a play that comes during it only
     * waits for what is left of it; a fetch is the lookup's own, so the window runs from that lookup's ask.
     */
    private const val TV_SCRIPT_LOAD_WAIT_MS = 18_000L

    /** What a budgeted turn produced. A null in its place can then only mean that the budget ran out. */
    class LeadTurn(val played: PlaybackData?)

    private const val NANOS_PER_MILLI = 1_000_000L

    /**
     * The end of a signed main's leading turn, SIGNED_LEAD_BUDGET_MS after it began. tvSignedUrl holds it
     * while its lookup runs. A lookup that waited for the player script (its load) gives the turn its
     * whole time back on release, so the streaming token and both probes keep what a warm lookup would
     * have left them; any other lookup counts as before. A signed lead starts with its only lookup
     * (no direct alternates), so holding cannot pause the budget again later. Every change wakes leadTurn.
     */
    private class LeadBudget : AbstractCoroutineContextElement(LeadBudget) {
        companion object Key : CoroutineContext.Key<LeadBudget>

        private var endsAt = System.nanoTime() + SIGNED_LEAD_BUDGET_MS * NANOS_PER_MILLI
        private var held = false
        val changed = Channel<Unit>(Channel.CONFLATED)

        /** Milliseconds left, rounded up. Null while held. */
        @Synchronized fun leftMillis(): Long? =
            if (held) null else (endsAt - System.nanoTime() + NANOS_PER_MILLI - 1) / NANOS_PER_MILLI

        @Synchronized fun hold() {
            held = true
            changed.trySend(Unit)
        }

        @Synchronized fun release(creditNanos: Long) {
            endsAt += creditNanos
            held = false
            changed.trySend(Unit)
        }
    }

    /** [turn] under a LeadBudget. Null when the budget ran out first; a failure of the turn is thrown. */
    suspend fun leadTurn(turn: suspend () -> PlaybackData?): LeadTurn? = coroutineScope {
        val budget = LeadBudget()
        val work = async(budget) { LeadTurn(turn()) }
        while (!work.isCompleted) {
            val left = budget.leftMillis()
            if (left != null && left <= 0) break
            val next: suspend () -> Unit = {
                select {
                    work.onJoin {}
                    budget.changed.onReceive {}
                }
            }
            if (left == null) next() else withTimeoutOrNull(left) { next() }
        }
        if (work.isCompleted) {
            work.await()
        } else {
            work.cancel()
            null
        }
    }

    // TV signature lookups run outside the caller's Job. Script parsing and a stalled socket read
    // ignore interruption, so a lookup awaited in place holds its turn until that work ends.
    private val tvLookups by lazy { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    // A delayed cap observation must not move the deadline past the original ask plus 22 seconds.
    private fun evaluationWaitMillis(load: TvScriptLoad, sinceAsked: Long) = minOf(
        TV_SCRIPT_LOAD_WAIT_MS - load.stepMillis.coerceAtLeast(0L),
        TV_SIGNED_LOOKUP_TIMEOUT_MS + TV_SCRIPT_LOAD_WAIT_MS - sinceAsked,
    )

    /**
     * A TV signature lookup under a hard cap. The caller stops waiting at the cap, on its own
     * cancellation and at the deadline. The abandoned lookup is cancelled and never joined, and
     * whatever it produces later is dropped. A lookup that ends in time returns or throws as before.
     *
     * In a signed main's leading turn only, a lookup still running at the cap while the player script
     * is loading (being fetched by a lookup, or evaluated) is most likely waiting for that load, and the
     * guests behind main may refuse the song. The turn waits on for it, TV_SCRIPT_LOAD_WAIT_MS from the
     * start of the evaluation when one runs, else from this lookup's ask (if that window ends with an
     * evaluation running, on from its start, up to cap + window after the ask), and its budget does not count
     * such a lookup at all (LeadBudget). Waiting keeps this lookup, and so its own fetch, going; the cap
     * would have cancelled it and dropped what it fetched.
     *
     * Every lookup that runs past the cap leaves a SCRIPT_LOAD line, and one that waited another when the
     * wait ends: where the load was, in closed values and counts only.
     */
    suspend fun tvSignedUrl(
        transport: AudioTransport, format: Format, videoId: String, response: PlayerResponse, attempt: Int,
    ): String? {
        // The caller's context without its Job and dispatcher, so the diagnostics element stays in reach.
        val caller = currentCoroutineContext().minusKey(Job).minusKey(ContinuationInterceptor)
        val asked = System.nanoTime()
        // When the lookup itself began to run, 0 before: the queue of the IO threads, for the diagnostics.
        val began = java.util.concurrent.atomic.AtomicLong()
        val lookup = tvLookups.async(caller) {
            began.set(System.nanoTime())
            transport.signedUrl(format, videoId, response)
        }
        val lead = currentCoroutineContext()[LeadBudget]
        lead?.hold()
        var waited = false
        fun sinceAsked() = (System.nanoTime() - asked) / NANOS_PER_MILLI
        suspend fun note(at: TvEvidence.ScriptAt, load: TvScriptLoad?) = tvDailyObservation()?.scriptLoad(at, lead != null,
            lookup.isCompleted, sinceAsked(), began.get().takeIf { it != 0L }?.let { (it - asked) / NANOS_PER_MILLI }, load)
        try {
            withTimeoutOrNull(TV_SIGNED_LOOKUP_TIMEOUT_MS) { lookup.join() }
            if (!lookup.isCompleted) {
                val seen = transport.playerScriptLoad()
                note(TvEvidence.ScriptAt.CAP, seen)
                val load = seen?.takeIf { it.step.running }
                val wait = when {
                    lead == null || load == null -> 0L
                    load.step == TvScriptLoad.Step.EVAL -> evaluationWaitMillis(load, sinceAsked())
                    else -> TV_SCRIPT_LOAD_WAIT_MS - sinceAsked()
                }
                if (wait > 0) {
                    observeTvPlayback(attempt, Stage.SCRIPT_WAIT)
                    waited = true
                    withTimeoutOrNull(wait) { lookup.join() }
                    // When the fetch's window ends while an evaluation runs (this lookup's own, or one it will join),
                    // wait on for that evaluation as if it had been running at the cap: 18 s from its start, never
                    // past cap + window from the ask.
                    if (!lookup.isCompleted && load?.step != TvScriptLoad.Step.EVAL) {
                        val more = transport.playerScriptLoad()?.takeIf { it.step == TvScriptLoad.Step.EVAL }?.let {
                            evaluationWaitMillis(it, sinceAsked())
                        } ?: 0L
                        if (more > 0) withTimeoutOrNull(more) { lookup.join() }
                    }
                    note(TvEvidence.ScriptAt.END, transport.playerScriptLoad())
                }
            }
            return if (lookup.isCompleted) lookup.await() else null
        } finally {
            lookup.cancel()
            lead?.release(if (waited) System.nanoTime() - asked else 0L)
        }
    }

    // WebViewPoTokenProvider takes any TimeoutCancellationException for its own 12 s cap: it closes
    // its WebView and backs off from minting for 60 s. The resolution deadline cancels with one, and
    // so does any caller's withTimeout. On TV the call runs in its own Job, so a caller that stops waiting,
    // for whatever reason, ends it with a plain cancellation, as a track change does. A provider
    // that stops when cancelled has finished before the caller moves on; one that does not is
    // waited for at most TV_TOKEN_STOP_GRACE_MS and its late answer is dropped.
    private val tvTokenCalls by lazy { CoroutineScope(SupervisorJob()) }
    private const val TV_TOKEN_STOP_GRACE_MS = 250L

    suspend fun tvStreamingToken(provider: PoTokenProvider, videoId: String): String? {
        val call = tvTokenCalls.async(currentCoroutineContext().minusKey(Job)) { provider.getStreamingPoToken(videoId) }
        try {
            return call.await()
        } finally {
            if (!call.isCompleted) {
                call.cancel()
                withContext(NonCancellable) { withTimeoutOrNull(TV_TOKEN_STOP_GRACE_MS) { call.join() } }
            }
        }
    }
}
