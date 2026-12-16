package com.auramusic.innertube

import com.auramusic.innertube.TvLookupNote.Cause
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * The run limit of the solver itself, with no lookup around it. The limit is enforced inside Rhino (an
 * instruction observer), so a script that loops, backtracks or hides its loop in try/catch/finally is stopped
 * by the engine and not by the caller giving up. The fixtures are synthetic (resources/tvplayer).
 * The limits are seams: milliseconds here, 60 s for an evaluation and 2 s for a call in the app.
 */
class TvPlayerSolverLimitTest {
    private fun resource(name: String) =
        TvPlayerSolverLimitTest::class.java.getResourceAsStream("/tvplayer/$name")!!.bufferedReader().use { it.readText() }

    private fun load(name: String) = TvPlayerSolver.load(resource(name))

    private fun failureOf(block: () -> Any?): Throwable {
        try { block() } catch (e: Throwable) { return e }
        throw AssertionError("expected a failure")
    }

    private fun reasonOf(failure: Throwable): Cause {
        assertTrue(failure.toString(), failure is TvScriptFailure)
        return (failure as TvScriptFailure).reason
    }

    private fun chainOf(e: Throwable) = generateSequence(e) { it.cause }.take(10).toList()

    // The holder's call has begun when it has the lock. A bound, so that a holder that never starts fails the test.
    private fun awaitBusy(solver: TvPlayerSolver) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!solver.busy && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue("the holder never took the lock", solver.busy)
    }

    private fun elapsedMillis(since: Long) = (System.nanoTime() - since) / 1_000_000

    @Before fun setUp() {
        TvPlayerSolver.resetLimits()
    }

    @After fun tearDown() {
        Thread.interrupted()
        TvPlayerSolver.resetLimits()
    }

    // ---- an evaluation ----

    @Test(timeout = 20_000) fun anEndlessTopLevelLoopIsEvalTime() {
        TvPlayerSolver.evaluationLimitMillis = 300
        val started = System.nanoTime()
        val failure = failureOf { load("player-runaway.js") }
        assertEquals(Cause.EVAL_TIME, reasonOf(failure))
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) in 250..5_000)
    }

    @Test(timeout = 20_000) fun theScriptCannotCatchTheStopOrRunAFinallyAfterIt() {
        // try{for(;;){}}catch(e){}finally{for(;;){}}: if the stop were a script exception, the catch would
        // take it and the finally would loop for good. Rhino gives an Error no script handler unless
        // FEATURE_ENHANCED_JAVA_ACCESS is on, so this also pins that the feature stays off.
        TvPlayerSolver.evaluationLimitMillis = 300
        val started = System.nanoTime()
        assertEquals(Cause.EVAL_TIME, reasonOf(failureOf { load("player-trap.js") }))
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) < 5_000)
    }

    @Test(timeout = 20_000) fun anInterruptDoesNotStopAnEvaluationAndTheFlagStaysSet() {
        // The shared cold start goes on after the waiters have left, so an interrupt is not a stop here.
        Thread.currentThread().interrupt()
        val solver = load("player-slow.js")
        assertTrue(Thread.currentThread().isInterrupted)
        Thread.interrupted()
        assertEquals("hijgfedcb", solver.signature("abcdefghij"))
    }

    // ---- a call ----

    @Test(timeout = 20_000) fun aCallThatFinishesInTimeIsAnsweredAsBefore() {
        val solver = load("player-calls.js")
        assertEquals("hijgfedcb", solver.signature("abcdefghij"))
        assertEquals("4321n_", solver.n("n1234"))
    }

    @Test(timeout = 20_000) fun anEndlessSignatureCallIsRunTimeAndTheNextCallAnswers() {
        val solver = load("player-calls.js")
        TvPlayerSolver.callLimitMillis = 300
        val started = System.nanoTime()
        val failure = failureOf { solver.signature("loopabcdefgh") }
        assertEquals(Cause.RUN_TIME, reasonOf(failure))
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) in 250..5_000)
        // The lock was released and the solver is intact.
        assertEquals("hijgfedcb", solver.signature("abcdefghij"))
    }

    @Test(timeout = 20_000) fun anEndlessNCallIsRunTimeAndTheNextCallAnswers() {
        val solver = load("player-calls.js")
        TvPlayerSolver.callLimitMillis = 300
        assertEquals(Cause.RUN_TIME, reasonOf(failureOf { solver.n("loopxyz") }))
        assertEquals("4321n_", solver.n("n1234"))
    }

    @Test(timeout = 30_000) fun aCatastrophicRegularExpressionIsRunTime() {
        val solver = load("player-calls.js")
        TvPlayerSolver.callLimitMillis = 300
        val started = System.nanoTime()
        assertEquals(Cause.RUN_TIME, reasonOf(failureOf { solver.signature("redosabcdef") }))
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) < 10_000)
        assertEquals("hijgfedcb", solver.signature("abcdefghij"))
    }

    @Test(timeout = 30_000) fun aCallCannotCatchTheStopEither() {
        val solver = load("player-calls.js")
        TvPlayerSolver.callLimitMillis = 300
        val started = System.nanoTime()
        assertEquals(Cause.RUN_TIME, reasonOf(failureOf { solver.signature("trapabcdefg") }))
        assertEquals(Cause.RUN_TIME, reasonOf(failureOf { solver.n("trapxyz") }))
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) < 10_000)
    }

    // ---- an interrupted call ----

    @Test(timeout = 30_000) fun anInterruptedLongCallEndsPromptlyWithAnInterruptedExceptionInTheChain() {
        val solver = load("player-calls.js")
        TvPlayerSolver.callLimitMillis = 60_000
        val target = Thread.currentThread()
        val interrupter = thread(isDaemon = true) { Thread.sleep(300); target.interrupt() }
        val started = System.nanoTime()
        val failure = failureOf { solver.signature("loopabcdefgh") }
        interrupter.join()
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) < 5_000)
        assertTrue(failure.toString(), chainOf(failure).any { it is InterruptedException })
        // The flag stays set, for the code that owns the thread.
        assertTrue(Thread.interrupted())
        assertEquals("hijgfedcb", solver.signature("abcdefghij"))
    }

    @Test(timeout = 30_000) fun aCallOnAThreadThatIsAlreadyInterruptedDoesNotRun() {
        val solver = load("player-calls.js")
        Thread.currentThread().interrupt()
        val failure = failureOf { solver.signature("abcdefghij") }
        assertTrue(failure.toString(), chainOf(failure).any { it is InterruptedException })
        Thread.interrupted()
        assertEquals("hijgfedcb", solver.signature("abcdefghij"))
    }

    // ---- the lock ----

    @Test(timeout = 30_000) fun aWaiterForTheLockLeavesOnInterrupt() {
        val solver = load("player-calls.js")
        TvPlayerSolver.callLimitMillis = 60_000
        val outcome = AtomicReference<Throwable>()
        val holder = thread(isDaemon = true, name = "long-call") {
            try { solver.signature("loopabcdefgh") } catch (e: Throwable) { outcome.set(e) }
        }
        awaitBusy(solver) // the holder is inside its call, with the lock

        val target = Thread.currentThread()
        val interrupter = thread(isDaemon = true) { Thread.sleep(200); target.interrupt() }
        val started = System.nanoTime()
        val failure = failureOf { solver.signature("abcdefghij") }
        interrupter.join()
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) < 5_000)
        assertTrue(failure.toString(), chainOf(failure).any { it is InterruptedException })
        assertTrue("the holder must still be in its call", holder.isAlive)

        // Stop the holder too: an interrupt counts in a call, and ends it promptly.
        Thread.interrupted()
        holder.interrupt()
        holder.join(5_000)
        assertFalse(holder.isAlive)
        assertNotNull(outcome.get())
        assertTrue(outcome.get().toString(), chainOf(outcome.get()).any { it is InterruptedException })
        assertEquals("hijgfedcb", solver.signature("abcdefghij"))
    }

    @Test(timeout = 30_000) fun aWaiterForTheLockGivesUpWithRunTimeAtTheLimit() {
        val solver = load("player-calls.js")
        TvPlayerSolver.callLimitMillis = 60_000
        val holder = thread(isDaemon = true, name = "long-call") {
            try { solver.signature("loopabcdefgh") } catch (e: Throwable) { }
        }
        awaitBusy(solver)

        // The holder's own limit was read when its call began. The waiter's is the new, short one.
        TvPlayerSolver.callLimitMillis = 300
        val started = System.nanoTime()
        val failure = failureOf { solver.signature("abcdefghij") }
        assertEquals(Cause.RUN_TIME, reasonOf(failure))
        assertTrue("took ${elapsedMillis(started)} ms", elapsedMillis(started) in 250..5_000)
        assertTrue("the holder must still be in its call", holder.isAlive)

        holder.interrupt()
        holder.join(5_000)
        assertFalse(holder.isAlive)
        TvPlayerSolver.resetLimits()
        assertEquals("hijgfedcb", solver.signature("abcdefghij"))
    }
}
