package com.auramusic.app.utils

import com.auramusic.app.playback.TvAudioAction
import com.auramusic.app.playback.tvAudioAction
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class TvAudioErrorRouteTest {
    @Test
    fun wrappedDenialOnlyStopsTheCurrentTvTrack() {
        val failure = IOException("loader", IOException("media",
            TvAudioDenied("current", TvAudioDenied.Reason.LOGIN_REQUIRED)))
        assertEquals(TvAudioAction.NORMAL, failure.tvAudioAction("current", isTv = false))
        assertEquals(TvAudioAction.STOP, failure.tvAudioAction("current", isTv = true))
        assertEquals(TvAudioAction.IGNORE, failure.tvAudioAction("next", isTv = true))
        assertEquals(TvAudioAction.NORMAL, IOException().tvAudioAction("current", isTv = true))
    }
}
