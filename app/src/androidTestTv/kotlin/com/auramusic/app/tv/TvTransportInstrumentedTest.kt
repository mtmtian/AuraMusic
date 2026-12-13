/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.tv

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.PlaybackStatsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.auramusic.app.extensions.getQueueWindows
import com.auramusic.app.playback.SleepTimer
import com.auramusic.app.playback.swapTvSource
import com.auramusic.app.ui.tv.seekToTvQueueWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class TvTransportInstrumentedTest {
    @Test
    fun attachingAndRetiringPictureKeepsPositionAndShuffleOrder() = withFixture { player, main ->
        val factory = DefaultMediaSourceFactory(InstrumentationRegistry.getInstrumentation().targetContext)
        lateinit var original: MediaItem
        main {
            player.setShuffleOrder(DefaultShuffleOrder(intArrayOf(1, 0, 2), 99L))
            player.shuffleModeEnabled = true
            player.seekTo(1, 375L)
            original = player.getMediaItemAt(1)
            val attached = original.buildUpon().build()
            player.addAnalyticsListener(PlaybackStatsListener(false, null))
            val merged = MergingMediaSource(factory.createMediaSource(attached), factory.createMediaSource(original))
            player.swapTvSource(1, merged)
            assertEquals("second", player.currentMediaItem?.mediaId)
            assertTrue(player.currentMediaItem === attached)
            assertEquals(375L, player.currentPosition)
            assertEquals(0, player.nextMediaItemIndex)
        }
        main {
            player.seekToNext()
            player.seekTo(120L)
            player.swapTvSource(1, factory.createMediaSource(original))
            assertEquals(3, player.mediaItemCount)
            assertEquals("first", player.currentMediaItem?.mediaId)
            assertEquals(120L, player.currentPosition)
            assertEquals(2, player.nextMediaItemIndex)
            assertTrue(player.getMediaItemAt(1) === original)
            assertFalse(player.playWhenReady)
        }
    }

    @Test
    fun queueSelectionSkipsRepeatOneAndUnshuffleRestoresOrder() = withFixture { player, main ->
        main {
            player.repeatMode = Player.REPEAT_MODE_ONE
            val target = player.currentTimeline.getWindow(1, Timeline.Window()).uid
            player.pause()
            assertFalse(player.seekToTvQueueWindow(Any()))
            assertFalse(player.playWhenReady)
            assertTrue(player.seekToTvQueueWindow(target))
            assertTrue(player.playWhenReady)
            assertTrue(player.playbackState != Player.STATE_IDLE)
            assertEquals("second", player.currentMediaItem?.mediaId)
            assertEquals(Player.REPEAT_MODE_ONE, player.repeatMode)
            player.seekToNext()
            assertEquals("third", player.currentMediaItem?.mediaId)
            player.shuffleModeEnabled = true
            assertEquals(3, player.getQueueWindows().map { it.mediaItem.mediaId }.toSet().size)
            player.shuffleModeEnabled = false
            assertEquals(listOf("first", "second", "third"), player.getQueueWindows().map { it.mediaItem.mediaId })
        }
    }

    @Test
    fun endOfTrackTimerPausesAndClearsAtTheEndOfTheQueue() = withFixture { player, main ->
        val ended = CountDownLatch(1)
        val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        main {
            val timer = SleepTimer(scope, player)
            player.repeatMode = Player.REPEAT_MODE_OFF
            player.seekTo(2, 0)
            player.addListener(timer)
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) ended.countDown()
                }
            })
            timer.start(-1)
            timer.clear()
            assertFalse(timer.isActive)
            timer.start(-1)
            assertTrue(timer.isActive)
            player.play()
            player.prepare()
        }
        try {
            assertTrue("Last fixture track should end", ended.await(20, TimeUnit.SECONDS))
            main {
                assertEquals("third", player.currentMediaItem?.mediaId)
                assertEquals(Player.STATE_ENDED, player.playbackState)
                assertFalse("The timer should pause playback", player.playWhenReady)
            }
        } finally {
            scope.cancel()
        }
    }

    private fun withFixture(test: (ExoPlayer, (() -> Unit) -> Unit) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val fixture = File.createTempFile("tv-transport-", ".mp3", instrumentation.targetContext.cacheDir)
        instrumentation.context.assets.open("preview_440hz.mp3").use { input ->
            fixture.outputStream().use { output -> input.copyTo(output) }
        }
        val main: (() -> Unit) -> Unit = { action ->
            var failure: Throwable? = null
            instrumentation.runOnMainSync { failure = runCatching(action).exceptionOrNull() }
            failure?.let { throw it }
        }
        lateinit var player: ExoPlayer
        main { player = ExoPlayer.Builder(instrumentation.targetContext).build() }
        try {
            main {
                player.setMediaItems(listOf("first", "second", "third").map { id ->
                    MediaItem.Builder().setUri(android.net.Uri.fromFile(fixture)).setMediaId(id).build()
                })
            }
            test(player, main)
        } finally {
            main { player.release() }
            fixture.delete()
        }
    }
}
