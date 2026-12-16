package com.auramusic.app.utils

import com.auramusic.innertube.models.YouTubeClient.Companion.VISIONOS
import com.auramusic.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.auramusic.app.playback.TvAudioAction
import com.auramusic.app.playback.tvAudioAction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import timber.log.Timber
import kotlinx.coroutines.runBlocking

/**
 * TV-008: the TV resolver must not pass upstream playability reasons on to logs or to the
 * playback failure. Synthetic responses only; no network and no real identifiers.
 */
class TvPlaybackReasonPrivacyTest {
    private val logged = mutableListOf<String>()
    private val recorder = object : Timber.Tree() {
        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            synchronized(logged) { logged += message }
        }
    }

    @Before
    fun plant() = Timber.plant(recorder)

    @After
    fun uproot() = Timber.uproot(recorder)

    @Test
    fun errorMainResponseIsNeverBuiltAndEndsAsGeneralError() {
        val transport = TvPlaybackGuardTransport().apply {
            playerResponse = { _, _ -> tvPlaybackGuardResponse(TRACK, "ERROR", MAIN_REASON) }
        }
        val failure = runBlocking { transport.resolve(TRACK).exceptionOrNull()!! }

        assertTrue("an ERROR response reached signed URL resolution", transport.signedUrlCalls.isEmpty())
        assertTrue("an ERROR response reached stream probes", transport.probes.isEmpty())
        assertTrue("an ERROR response reached the independent lookup", transport.independentLookups.isEmpty())
        assertEquals(TvAudioDenied.Reason.GENERAL_ERROR, (failure as TvAudioDenied).reason)
        assertReasonHidden(MAIN_REASON, failure)
    }

    @Test
    fun reasonOfAnApprovedBackupWithoutAReadableStreamStaysOutOfTheFailure() {
        val transport = TvPlaybackGuardTransport().apply {
            playerResponse = { client, _ ->
                when (client) {
                    WEB_REMIX -> null
                    VISIONOS -> tvPlaybackGuardResponse(TRACK, "OK", BACKUP_REASON, withDirectAudio = true)
                    else -> tvPlaybackGuardResponse(TRACK, "ERROR")
                }
            }
            status = { 404 }
        }
        val failure = runBlocking { transport.resolve(TRACK).exceptionOrNull()!! }

        assertEquals(2, transport.calls.count { it.client == WEB_REMIX })
        assertTrue("the approved backup was not requested", transport.calls.any { it.client == VISIONOS })
        assertTrue("the approved backup did not reach stream probing", transport.probes.isNotEmpty())
        assertEquals("unexpected failure: $failure", Exception::class.java, failure.javaClass)
        assertReasonHidden(BACKUP_REASON, failure)
        assertEquals(TvAudioAction.NORMAL, failure.tvAudioAction(TRACK))
    }

    private fun assertReasonHidden(reason: String, failure: Throwable) {
        val messages = generateSequence(failure) { it.cause }.mapNotNull { it.message }.toList()
        assertFalse("reason in failure: $messages", messages.any { reason in it })
        assertFalse("reason in logs", synchronized(logged) { logged.any { reason in it } })
    }

    private companion object {
        const val TRACK = "synthetic-track"
        const val MAIN_REASON = "synthetic-main-reason"
        const val BACKUP_REASON = "synthetic-backup-reason"
    }
}
