/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvInteractionTest {
    @Test fun restoresSecondOccurrenceAfterReorder() {
        val saved = TvFocusBookmark(tvFocusKeys("tracks", listOf("a", "b", "a"))[2], 2)
        val reordered = tvFocusKeys("tracks", listOf("a", "a", "b"))
        assertEquals(reordered[1], saved.targetIn(reordered))
    }

    @Test fun fallsBackToNextOrPreviousNeighbourInSameShelf() {
        val saved = TvFocusBookmark(tvFocusKeys("tracks", listOf("a", "b", "c"))[1], 1)
        val shortened = tvFocusKeys("tracks", listOf("a", "c"))
        assertEquals(shortened[1], saved.targetIn(shortened))
        assertEquals(shortened[0], saved.targetIn(shortened.take(1)))
        assertNull(saved.targetIn(tvFocusKeys("different-shelf", listOf("c"))))
    }

    @Test fun remoteMovementCancelsLateRestore() {
        val saved = TvFocusBookmark(TvFocusKey("tracks", "a", 0), 0)
        val visit = TvFocusVisit(saved) {}
        visit.cancel()
        assertNull(visit.pending)
    }

    @Test fun successfulRestoreIsConsumedOnce() {
        val saved = TvFocusBookmark(TvFocusKey("tracks", "a", 0), 0)
        val visit = TvFocusVisit(saved) {}
        visit.select(saved, saved.key)
        visit.focused(saved)
        assertNull(visit.pending)
    }

    @Test fun backDismissesOnlyTheHighestLayer() {
        val layers = TvBackLayers(dialog = true, keyboard = true, panel = true, detail = true, tab = true)
        assertEquals(TvBackStep.Dialog, layers.step())
        assertEquals(TvBackStep.Keyboard, layers.copy(dialog = false).step())
        assertEquals(TvBackStep.Panel, layers.copy(dialog = false, keyboard = false).step())
        assertEquals(TvBackStep.Detail, TvBackLayers(detail = true, tab = true).step())
        assertEquals(TvBackStep.Home, TvBackLayers(tab = true).step())
        assertEquals(TvBackStep.Exit, TvBackLayers().step())
    }

    @Test fun seekIsRelativeAndStaysInsideTheCurrentItem() {
        assertEquals(30_000L, tvSeekPosition(positionMs = 20_000, durationMs = 60_000, forward = true))
        assertEquals(10_000L, tvSeekPosition(positionMs = 20_000, durationMs = 60_000, forward = false))
        assertEquals(0L, tvSeekPosition(positionMs = 3_000, durationMs = 60_000, forward = false))
        assertEquals(59_000L, tvSeekPosition(positionMs = 55_000, durationMs = 60_000, forward = true))
        assertEquals(59_500L, tvSeekPosition(positionMs = 59_500, durationMs = 60_000, forward = true))
        assertNull(tvSeekPosition(positionMs = 0, durationMs = -1, forward = true))
    }

    @Test fun onlyTheInitialMediaKeyDownCanInvokePlayback() {
        assertTrue(isInitialTvPress(isDown = true, repeatCount = 0))
        assertFalse(isInitialTvPress(isDown = true, repeatCount = 2))
        assertFalse(isInitialTvPress(isDown = false, repeatCount = 0))
    }

    @Test fun returningFromNavigationRestoresTheLastContentItem() {
        val original = TvFocusBookmark(TvFocusKey("tracks", "first", 0), 0)
        val selected = TvFocusBookmark(TvFocusKey("tracks", "third", 0), 2)
        val visit = TvFocusVisit(original) {}
        visit.noteInput()
        visit.focused(selected)
        visit.noteInput()
        assertTrue(visit.restoreLast())
        assertEquals(selected, visit.pending)
    }

    @Test fun foregroundingAfterProgrammaticRestoreKeepsTheContentFocus() {
        val original = TvFocusBookmark(TvFocusKey("home", "second-shelf-card", 0), 0)
        val returned = TvFocusVisit(original) {}
        assertTrue(TvFocusVisit(null) {}.maySetDefaultFocus)
        assertFalse(returned.maySetDefaultFocus)

        returned.select(original, original.key)
        returned.focused(original)
        assertNull(returned.pending)
        assertFalse(returned.usedRemote)
        assertFalse(returned.maySetDefaultFocus)
    }

    @Test fun remoteInputBetweenHomeLoadAndFirstCardLayoutPreventsDefaultFocus() = runBlocking {
        for (moved in listOf(false, true)) {
            val visit = TvFocusVisit(null) {}
            val layout = CompletableDeferred<Unit>()
            val granted = async(start = CoroutineStart.UNDISPATCHED) {
                visit.canFocusHomeAfterLayout { layout.await() }
            }
            assertFalse(granted.isCompleted)
            if (moved) visit.noteInput()
            layout.complete(Unit)
            assertEquals(!moved, granted.await())
            if (moved) assertFalse(visit.canFocusHomeAfterLayout { error("Already moved") })
        }
    }

    @Test fun lateLyricsRespectTheManualQueueChoice() {
        val track = TvPlayerPresentation().trackChanged("current")
        val loaded = track.lyricsResult(track.lyricsRequest, TvLyricsAvailability.Synced)
        val queue = track.choose(TvContent.Queue)
        assertEquals(TvContent.Cover, track.content)
        assertEquals(TvContent.Lyrics, loaded.content)
        assertEquals(TvContent.Queue, queue.lyricsResult(queue.lyricsRequest, TvLyricsAvailability.Synced).content)
        assertEquals(TvContent.Cover, track.choose(TvContent.Lyrics).content)
        assertEquals(TvContent.Lyrics, loaded.choose(TvContent.Queue).choose(TvContent.Lyrics).content)
    }

    @Test fun manualSkipMovesPastRepeatOneAndWrapsOnlyForRepeatAll() {
        assertEquals(2, tvManualQueueIndex(1, 3, forward = true, repeatAll = false))
        assertNull(tvManualQueueIndex(2, 3, forward = true, repeatAll = false))
        assertEquals(0, tvManualQueueIndex(2, 3, forward = true, repeatAll = true))
        assertEquals(2, tvManualQueueIndex(0, 3, forward = false, repeatAll = true))
        assertNull(tvManualQueueIndex(0, 1, forward = true, repeatAll = true))
        assertNull(tvManualQueueIndex(-1, 3, forward = true, repeatAll = false))
    }

    @Test fun repeatedPlayerEntryRequiresOneBack() {
        val navigator = TvNavigator(androidx.compose.runtime.mutableStateOf(listOf(TvDestination.Home)))
        val origin = TvDestination.Playlist("test-playlist")
        navigator.navigate(origin)
        navigator.navigate(TvDestination.Player)
        navigator.navigate(TvDestination.Player)
        assertTrue(navigator.popBack())
        assertEquals(origin, navigator.current)
    }
}
