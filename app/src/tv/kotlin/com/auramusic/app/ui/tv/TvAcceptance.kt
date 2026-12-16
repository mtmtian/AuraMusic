package com.auramusic.app.ui.tv

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.luminance
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.Player
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.auramusic.app.playback.PlayerConnection
import com.auramusic.app.ui.screens.settings.DarkMode
import com.auramusic.app.utils.TvEvidence
import com.auramusic.app.utils.TvEvidence.Stage
import java.time.LocalTime
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Observe the same Surface and palette as the TV root, after its draw pass. */
@Composable
internal fun tvAcceptanceModifier(mode: DarkMode, connection: PlayerConnection?): Modifier {
    val background = MaterialTheme.colorScheme.background
    val systemDark = isSystemInDarkTheme()
    var visit by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        visit = TvEvidence.next()
        onPauseOrDispose { visit = 0 }
    }
    connection?.service?.playerFlow?.collectAsState()?.value?.let { player ->
        val scope = rememberCoroutineScope()
        LifecycleResumeEffect(player) {
            val n = TvEvidence.next()
            var samples: Job? = null
            var queueSize = player.mediaItemCount
            fun snapshot(stage: Stage) = TvEvidence.snapshot(n, stage, player)
            fun sampleProgress() {
                samples?.cancel()
                if (!player.isPlaying) return
                samples = scope.launch {
                    delay(3_000)
                    snapshot(Stage.PROGRESS)
                    delay(9_000)
                    snapshot(Stage.PROGRESS)
                }
            }
            val observer = object : AnalyticsListener {
                override fun onEvents(source: Player, events: AnalyticsListener.Events) {
                    if (source !== player) return
                    if (events.contains(AnalyticsListener.EVENT_RENDERED_FIRST_FRAME)) snapshot(Stage.FIRST_FRAME)
                    if (events.contains(AnalyticsListener.EVENT_AUDIO_POSITION_ADVANCING)) snapshot(Stage.AUDIO_OUTPUT)
                    if (events.containsAny(AnalyticsListener.EVENT_MEDIA_ITEM_TRANSITION,
                            AnalyticsListener.EVENT_IS_PLAYING_CHANGED, AnalyticsListener.EVENT_PLAY_WHEN_READY_CHANGED)) {
                        snapshot(Stage.STATE)
                        sampleProgress()
                    } else if (events.contains(AnalyticsListener.EVENT_TIMELINE_CHANGED) && queueSize != player.mediaItemCount) {
                        snapshot(Stage.QUEUE)
                    }
                    queueSize = player.mediaItemCount
                }
            }
            player.addAnalyticsListener(observer)
            snapshot(Stage.OBSERVE)
            sampleProgress()
            onPauseOrDispose {
                samples?.cancel()
                player.removeAnalyticsListener(observer)
                TvEvidence.event(n, Stage.RELEASE)
            }
        }
    }
    val n = visit
    return remember(n, mode, systemDark, background) {
        var drawn = false
        Modifier.drawWithContent {
            drawContent()
            if (!drawn && n != 0 && size.width > 0 && size.height > 0) {
                drawn = true
                val light = background.luminance()
                TvEvidence.drawn(n, LocalTime.now().hour, TvEvidence.Mode.valueOf(mode.name),
                    systemDark, light < 0.5f, (light * 1000).roundToInt())
            }
        }
    }
}
