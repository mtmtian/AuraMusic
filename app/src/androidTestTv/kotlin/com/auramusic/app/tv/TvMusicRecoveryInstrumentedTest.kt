/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.tv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.datastore.preferences.core.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.auramusic.app.constants.PersistentQueueKey
import com.auramusic.app.models.MediaMetadata
import com.auramusic.app.playback.MusicService
import com.auramusic.app.playback.queues.ListQueue
import com.auramusic.app.ui.tv.seekWithinTvItem
import com.auramusic.app.ui.tv.tvDurationMs
import com.auramusic.app.utils.dataStore
import com.auramusic.app.utils.get
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class TvMusicRecoveryInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun main(action: () -> Unit) {
        var failure: Throwable? = null
        instrumentation.runOnMainSync { failure = runCatching(action).exceptionOrNull() }
        failure?.let { throw it }
    }

    @Test
    fun pausedRestoreAndCancelledNetworkRetryKeepTheSelectedSong() {
        val context = instrumentation.targetContext
        val connected = CountDownLatch(1)
        lateinit var service: MusicService
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                service = (binder as MusicService.MusicBinder).service
                connected.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName) = Unit
        }

        // Keep the synthetic queue out of the debug app's saved session.
        val previous = context.dataStore.get(PersistentQueueKey)
        var bound = false
        try {
            runBlocking { context.dataStore.edit { it[PersistentQueueKey] = false } }
            bound = context.bindService(Intent(context, MusicService::class.java), connection, Context.BIND_AUTO_CREATE)
            assertTrue(bound && connected.await(15, TimeUnit.SECONDS))
            val ids = listOf("first", "second", "third")
            val items = ids.map { id ->
                MediaItem.Builder().setMediaId(id).setUri("asset:///unused")
                    .setTag(MediaMetadata(id, id, emptyList(), 130)).build()
            }
            val restored = CountDownLatch(1)
            val listener = object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    if (mediaItem?.mediaId == "second") restored.countDown()
                }
            }
            main {
                service.player.addListener(listener)
                service.playQueue(ListQueue(items = items, startIndex = 1, position = 88_357L), playWhenReady = false)
            }
            assertTrue(restored.await(10, TimeUnit.SECONDS))
            main {
                val player = service.player
                player.removeListener(listener)
                assertEquals(Player.STATE_IDLE, player.playbackState)
                assertFalse(player.playWhenReady)
                val timeout = PlaybackException("timeout", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
                player.play()
                service.onPlayerError(timeout)
                assertTrue(service.waitingForNetworkConnection.value)
                player.pause()
                assertFalse(service.waitingForNetworkConnection.value)
                service.onPlayerError(timeout)
                service.onPlayerError(PlaybackException("srcPos=", null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
                assertFalse(service.waitingForNetworkConnection.value)
                assertEquals(ids, (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId })
                assertEquals(1, player.currentMediaItemIndex)
                assertEquals(88_357L, player.currentPosition)
                assertFalse(player.playWhenReady)
                assertEquals(Player.STATE_IDLE, player.playbackState)
                assertEquals(130_000L, player.tvDurationMs())
                player.seekWithinTvItem(forward = true)
                assertEquals(98_357L, player.currentPosition)
                assertEquals(1, player.currentMediaItemIndex)
                assertFalse(player.playWhenReady)
                assertEquals(Player.STATE_IDLE, player.playbackState)
                // A terminal stream failure while actively requested must not
                // follow the phone's default auto-skip policy.
                player.play()
                service.onPlayerError(PlaybackException("srcPos=", null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
                assertFalse(player.playWhenReady)
                assertEquals("second", player.currentMediaItem?.mediaId)
                assertEquals(98_357L, player.currentPosition)
                assertEquals(ids, (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId })
                player.clearMediaItems()
            }
        } finally {
            if (bound) context.unbindService(connection)
            runBlocking {
                context.dataStore.edit {
                    if (previous == null) it.remove(PersistentQueueKey) else it[PersistentQueueKey] = previous
                }
            }
        }
    }
}
