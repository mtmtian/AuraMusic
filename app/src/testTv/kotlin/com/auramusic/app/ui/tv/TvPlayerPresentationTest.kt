/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPlayerPresentationTest {
    private val track = TvPlayerPresentation().trackChanged("song")

    @Test
    fun defaultPriorityForEveryAvailabilityAndPreference() {
        for (video in TvVideoAvailability.entries) {
            for (lyrics in TvLyricsAvailability.entries) {
                for (enabled in listOf(false, true)) {
                    for (hasQueue in listOf(false, true)) {
                        val state = track.copy(video = video, lyrics = lyrics, videoEnabled = enabled, hasQueue = hasQueue)
                        val expected = when {
                            enabled && video == TvVideoAvailability.Ready -> TvContent.Video
                            lyrics in listOf(TvLyricsAvailability.Synced, TvLyricsAvailability.Plain) -> TvContent.Lyrics
                            else -> TvContent.Cover
                        }
                        assertEquals(state.toString(), expected, state.content)
                    }
                }
            }
        }
    }

    @Test
    fun lateVideoPromotesOnlyAfterTheFirstFrame() {
        val lyrics = track.lyricsResult(track.lyricsRequest, TvLyricsAvailability.Synced)
        val available = lyrics.videoResult(track.videoRequest, TvVideoAvailability.Available)
        assertEquals(TvContent.Lyrics, available.content)
        assertTrue(available.wantsVideo)
        assertEquals(TvContent.Video, available.videoResult(track.videoRequest, TvVideoAvailability.Ready).content)
    }

    @Test
    fun lyricsAreTheDefaultPlayerContentWithoutPlayableVideo() {
        for (availability in listOf(TvLyricsAvailability.Synced, TvLyricsAvailability.Plain)) {
            val state = track.videoResult(track.videoRequest, TvVideoAvailability.Unavailable)
                .lyricsResult(track.lyricsRequest, availability)
            assertEquals(TvContent.Lyrics, state.content)
            assertEquals(TvContent.Lyrics, state.trackChanged("next")
                .lyricsResult(state.trackChanged("next").lyricsRequest, availability).content)
        }
    }

    @Test
    fun fullscreenWaitsForVideoToBeTerminalBeforeAutoShowingLyrics() {
        val state = track.lyricsResult(track.lyricsRequest, TvLyricsAvailability.Plain)
        val fullscreen = TvPlayerFullscreenState(state.track)
        assertFalse(fullscreen.visible(state))
        val available = state.videoResult(state.videoRequest, TvVideoAvailability.Available)
        assertFalse(fullscreen.visible(available))
        val unavailable = state.videoResult(state.videoRequest, TvVideoAvailability.Unavailable)
        assertTrue(fullscreen.visible(unavailable))
        val failure = state.videoResult(state.videoRequest, TvVideoAvailability.Available)
            .videoResult(state.videoRequest, TvVideoAvailability.Failed)
        assertTrue(fullscreen.visible(failure))
    }

    @Test
    fun fullscreenVideoFailureFallsBackToLyricsOrCoverWithoutAFlash() {
        val lyrics = track.lyricsResult(track.lyricsRequest, TvLyricsAvailability.Synced)
        val fullscreen = TvPlayerFullscreenState(lyrics.track)
        val available = lyrics.videoResult(lyrics.videoRequest, TvVideoAvailability.Available)
        assertFalse(fullscreen.visible(available))
        val failed = available.videoResult(available.videoRequest, TvVideoAvailability.Failed)
        assertTrue(fullscreen.visible(failed))

        val noLyrics = track.videoResult(track.videoRequest, TvVideoAvailability.Available)
            .videoResult(track.videoRequest, TvVideoAvailability.Failed)
        assertFalse(TvPlayerFullscreenState(noLyrics.track).visible(noLyrics))
        val absent = noLyrics.lyricsResult(noLyrics.lyricsRequest, TvLyricsAvailability.None)
        assertTrue(TvPlayerFullscreenState(absent.track).visible(absent))
    }

    @Test
    fun fullscreenCanExitAndReenterPerTrackAndQueueChoiceLocksSplitMode() {
        val lyrics = track.videoResult(track.videoRequest, TvVideoAvailability.Unavailable)
            .lyricsResult(track.lyricsRequest, TvLyricsAvailability.Synced)
        val auto = TvPlayerFullscreenState(lyrics.track)
        assertTrue(auto.visible(lyrics))
        val split = auto.exit()
        assertFalse(split.visible(lyrics))
        assertTrue(split.enter().visible(lyrics))

        val queue = lyrics.choose(TvContent.Queue)
        val queueMode = auto.choose(TvContent.Queue)
        assertFalse(queueMode.visible(queue))
        val lyricsAgain = queue.choose(TvContent.Lyrics)
        assertTrue(queueMode.choose(TvContent.Lyrics).visible(lyricsAgain))

        val repeatOccurrence = lyrics.trackChanged("song", newOccurrence = true)
            .videoResult(TvPlayerPresentation().trackChanged("song").videoRequest, TvVideoAvailability.Unavailable)
        val fresh = lyrics.trackChanged("song", newOccurrence = true)
            .let { it.videoResult(it.videoRequest, TvVideoAvailability.Unavailable) }
            .let { it.lyricsResult(it.lyricsRequest, TvLyricsAvailability.Synced) }
        assertFalse(auto.visible(repeatOccurrence))
        assertTrue(TvPlayerFullscreenState(fresh.track).visible(fresh))
    }

    @Test
    fun manualLyricsSelectionAndQueueFocusPreventLateVideoFromTakingOver() {
        val withLyrics = track.videoResult(track.videoRequest, TvVideoAvailability.Available)
            .lyricsResult(track.lyricsRequest, TvLyricsAvailability.Synced)
        val manualLyrics = withLyrics.choose(TvContent.Lyrics)
        val state = TvPlayerFullscreenState(manualLyrics.track).choose(TvContent.Lyrics)
        val lateReady = manualLyrics.videoResult(manualLyrics.videoRequest, TvVideoAvailability.Ready)
        assertEquals(TvContent.Lyrics, lateReady.content)
        assertTrue(state.visible(lateReady)) // an explicit lyric choice is the requested presentation
        assertTrue(state.enter().visible(lateReady))

        val terminal = withLyrics.videoResult(withLyrics.videoRequest, TvVideoAvailability.Failed)
        val auto = TvPlayerFullscreenState(terminal.track)
        assertFalse(auto.visible(terminal, userBrowsing = true))
        assertTrue(auto.visible(terminal, userBrowsing = false))
    }

    @Test
    fun choosingVideoFromSplitRestoresFullscreenAndQualityChangesKeepIt() {
        val video = track.withVideo().choose(TvContent.Video)
        val mode = TvPlayerFullscreenState(video.track).exit().choose(TvContent.Video)
        assertTrue(mode.visible(video, userBrowsing = true))
        val pending = video.newVideoRequest().let { it.videoResult(it.videoRequest, TvVideoAvailability.Available) }
        assertTrue(mode.visible(pending, changingQuality = true))
        assertFalse(mode.visible(pending.videoResult(pending.videoRequest, TvVideoAvailability.Failed), changingQuality = true))
        assertFalse(mode.visible(video.choose(TvContent.Queue)))
        assertFalse(mode.visible(track.withVideo(), userBrowsing = true))
    }

    @Test
    fun newOccurrenceAfterManualQueueUsesFreshLyricsEvenWhenTheMediaIdRepeats() {
        val queue = track.choose(TvContent.Queue)
        val browsing = TvPlayerFullscreenState(queue.track).choose(TvContent.Queue)
        val next = queue.trackChanged("song", newOccurrence = true)
        val ready = next.videoResult(next.videoRequest, TvVideoAvailability.Unavailable)
            .lyricsResult(next.lyricsRequest, TvLyricsAvailability.Synced)
        assertFalse(browsing.visible(ready))
        val fresh = TvPlayerFullscreenState(ready.track)
        assertTrue(fresh.visible(ready))
        assertFalse(fresh.visible(ready, userBrowsing = true))
    }

    @Test
    fun lateLyricsDoNotDisplacePlayingVideo() {
        val video = track.withVideo()
        assertEquals(TvContent.Video, video.lyricsResult(video.lyricsRequest, TvLyricsAvailability.Plain).content)
    }

    @Test
    fun failureAfterStartFallsToCoverThenLyricsAndIgnoresMoreFrames() {
        val video = track.withVideo().choose(TvContent.Video)
        val failed = video.videoResult(video.videoRequest, TvVideoAvailability.Failed)
        assertEquals(TvContent.Cover, failed.content)
        assertFalse(failed.canChooseVideo)
        assertSame(failed, failed.videoResult(video.videoRequest, TvVideoAvailability.Ready))
        assertEquals(TvContent.Lyrics, failed.lyricsResult(failed.lyricsRequest, TvLyricsAvailability.Plain).content)
    }

    @Test
    fun failureBeforeFirstFrameNeverShowsVideo() {
        val available = track.videoResult(track.videoRequest, TvVideoAvailability.Available)
        val failed = available.videoResult(available.videoRequest, TvVideoAvailability.Failed)
        assertEquals(TvContent.Cover, failed.content)
        assertSame(failed, failed.videoResult(failed.videoRequest, TvVideoAvailability.Ready))
    }

    @Test
    fun manualQueueSurvivesLateVideoAndLateLyricsInEitherOrder() {
        val queue = track.choose(TvContent.Queue)
        val videoFirst = queue.withVideo().lyricsResult(queue.lyricsRequest, TvLyricsAvailability.Synced)
        val lyricsFirst = queue.lyricsResult(queue.lyricsRequest, TvLyricsAvailability.Plain).withVideo()
        for (state in listOf(videoFirst, lyricsFirst)) {
            assertEquals(TvContent.Queue, state.content)
            assertFalse(state.wantsVideo)
            assertTrue(state.canChooseVideo)
            assertEquals(TvContent.Video, state.choose(TvContent.Video).content)
            assertEquals(TvContent.Lyrics, state.choose(TvContent.Lyrics).content)
        }
    }

    @Test
    fun manualLyricsSurviveLateVideoAndUserCanSwitchBack() {
        val lyrics = track.lyricsResult(track.lyricsRequest, TvLyricsAvailability.Synced).choose(TvContent.Lyrics)
        val video = lyrics.withVideo()
        assertEquals(TvContent.Lyrics, video.content)
        assertFalse(video.wantsVideo)
        assertEquals(TvContent.Video, video.choose(TvContent.Video).content)
        assertEquals(TvContent.Queue, video.choose(TvContent.Queue).content)
    }

    @Test
    fun nextTrackChoosesAgainAndRejectsPreviousResults() {
        val chosen = track.withVideo().choose(TvContent.Queue)
        val next = chosen.trackChanged("next")
        assertSame(next, next.videoResult(chosen.videoRequest, TvVideoAvailability.Available))
        assertSame(next, next.lyricsResult(chosen.lyricsRequest, TvLyricsAvailability.Synced))
        assertEquals(TvContent.Video, next.withVideo().content)
    }

    @Test
    fun goingBackToTheSameMediaIdStillRejectsOldWork() {
        val back = track.trackChanged("next").trackChanged("song")
        assertSame(back, back.videoResult(track.videoRequest, TvVideoAvailability.Available))
        assertSame(back, back.lyricsResult(track.lyricsRequest, TvLyricsAvailability.Synced))
    }

    @Test
    fun repeatOnePreservesChoiceButAnotherQueueOccurrenceChoosesAgain() {
        val repeat = track.withVideo().choose(TvContent.Queue)
        assertSame(repeat, repeat.trackChanged("song"))
        assertEquals(TvContent.Video, repeat.trackChanged("song", newOccurrence = true).withVideo().content)
    }

    @Test
    fun requestsFromEarlierAttemptsForTheSameTrackAreIgnored() {
        val retried = track.newVideoRequest().retryLyrics()
        assertSame(retried, retried.videoResult(track.videoRequest, TvVideoAvailability.Available))
        assertSame(retried, retried.lyricsResult(track.lyricsRequest, TvLyricsAvailability.Plain))
        assertEquals(TvContent.Lyrics, retried.lyricsResult(retried.lyricsRequest, TvLyricsAvailability.Synced).content)
    }

    @Test
    fun lyricsFromPreviousQueueOccurrenceCannotLeakToTheSameMediaId() {
        val next = track.trackChanged("song", newOccurrence = true)
        val stale = next.lyricsResult(track.lyricsRequest, TvLyricsAvailability.Synced)
        assertEquals(TvContent.Cover, stale.content)
        assertEquals(TvContent.Lyrics, next.lyricsResult(next.lyricsRequest, TvLyricsAvailability.Plain).content)
    }

    @Test
    fun disabledVideoRejectsPendingWorkAndKeepsLyrics() {
        val disabled = track.withVideo().lyricsResult(track.lyricsRequest, TvLyricsAvailability.Plain).videoPreference(false)
        assertEquals(TvContent.Lyrics, disabled.content)
        assertFalse(disabled.canChooseVideo)
        assertSame(disabled, disabled.videoResult(track.videoRequest, TvVideoAvailability.Ready))
        assertEquals(TvContent.Video, disabled.videoPreference(true).withVideo().content)
    }

    @Test
    fun artworkWaitsForTerminalAbsenceAndAllowsExplicitChoice() {
        assertTrue(track.resolvingCover)
        val mode = TvPlayerFullscreenState(track.track)
        assertFalse(mode.visible(track))
        assertTrue(mode.visible(track.choose(TvContent.Cover)))
        val missing = track.lyricsResult(track.lyricsRequest, TvLyricsAvailability.None)
        assertTrue(missing.resolvingCover)
        assertFalse(missing.videoPreference(false).resolvingCover)
        assertFalse(missing.videoResult(missing.videoRequest, TvVideoAvailability.Unavailable).resolvingCover)
        val starting = missing.videoResult(missing.videoRequest, TvVideoAvailability.Available)
        assertTrue(starting.resolvingCover)
        assertFalse(starting.videoResult(starting.videoRequest, TvVideoAvailability.Failed).resolvingCover)
        assertFalse(track.choose(TvContent.Cover).resolvingCover)
        assertNull(track.choose(TvContent.Cover).retryLyrics().manual)
        assertEquals(TvContent.Queue, track.choose(TvContent.Queue).retryLyrics().manual)
        assertFalse(track.choose(TvContent.Queue).resolvingCover)
    }

    @Test
    fun manualQueueAndCoverSurviveLateRepliesUntilTrackChanges() {
        val cover = track.choose(TvContent.Cover)
        val queue = track.choose(TvContent.Queue)
        assertEquals(TvContent.Cover, cover.withVideo().lyricsResult(cover.lyricsRequest, TvLyricsAvailability.Plain).content)
        assertEquals(TvContent.Queue, queue.withVideo().content)
        assertEquals(TvContent.Video, cover.trackChanged("next").withVideo().content)
        assertFalse(TvPlayerFullscreenState(track.track).exit().visible(track))
    }

    @Test
    fun noMediaOrContentHasAnHonestFallback() {
        val empty = track.trackChanged(null)
        assertEquals(TvContent.Empty, empty.content)
        assertEquals(TvContent.Queue, empty.copy(hasQueue = true).content)
        assertEquals(TvContent.Cover, track.videoResult(track.videoRequest, TvVideoAvailability.Unavailable)
            .lyricsResult(track.lyricsRequest, TvLyricsAvailability.None).content)
        for (choice in listOf(TvContent.Lyrics, TvContent.Video, TvContent.Empty)) {
            assertSame(track, track.choose(choice))
        }
    }

    @Test
    fun matchingRequiresExactTitleCompleteArtistCreditsAndDuration() {
        val recording = TvMusicRecording("Song", listOf("artist", "guest"), 213)
        assertTrue(recording.matches(TvMusicRecording(" song ", listOf("guest", "artist"), 213)))
        assertFalse(recording.matches(recording.copy(title = "Song (Live)")))
        assertFalse(recording.matches(recording.copy(artistIds = listOf("different", "guest"))))
        assertFalse(recording.matches(recording.copy(artistIds = listOf("artist"))))
        assertFalse(recording.copy(artistIds = listOf(null)).matches(recording.copy(artistIds = listOf(null))))
        assertFalse(recording.matches(recording.copy(seconds = 214)))
        assertFalse(recording.copy(seconds = -1).matches(recording.copy(seconds = -1)))
    }

    private fun TvPlayerPresentation.withVideo(): TvPlayerPresentation =
        videoResult(videoRequest, TvVideoAvailability.Available).videoResult(videoRequest, TvVideoAvailability.Ready)
}
