/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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
                            else -> TvContent.Queue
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
    fun lateLyricsDoNotDisplacePlayingVideo() {
        val video = track.withVideo()
        assertEquals(TvContent.Video, video.lyricsResult(video.lyricsRequest, TvLyricsAvailability.Plain).content)
    }

    @Test
    fun failureAfterStartFallsToLyricsBeforeQueueAndIgnoresMoreFrames() {
        val video = track.withVideo().choose(TvContent.Video)
        val failed = video.videoResult(video.videoRequest, TvVideoAvailability.Failed)
        assertEquals(TvContent.Queue, failed.content)
        assertFalse(failed.canChooseVideo)
        assertSame(failed, failed.videoResult(video.videoRequest, TvVideoAvailability.Ready))
        assertEquals(TvContent.Lyrics, failed.lyricsResult(failed.lyricsRequest, TvLyricsAvailability.Plain).content)
    }

    @Test
    fun failureBeforeFirstFrameNeverShowsVideo() {
        val available = track.videoResult(track.videoRequest, TvVideoAvailability.Available)
        val failed = available.videoResult(available.videoRequest, TvVideoAvailability.Failed)
        assertEquals(TvContent.Queue, failed.content)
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
        assertEquals(TvContent.Queue, stale.content)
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
    fun noMediaOrContentHasAnHonestFallback() {
        val empty = track.trackChanged(null)
        assertEquals(TvContent.Empty, empty.content)
        assertEquals(TvContent.Queue, empty.copy(hasQueue = true).content)
        assertEquals(TvContent.Queue, track.videoResult(track.videoRequest, TvVideoAvailability.Unavailable)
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
