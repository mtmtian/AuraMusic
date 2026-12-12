package com.auramusic.app.tv

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.auramusic.app.TvMainActivity
import com.auramusic.app.ui.theme.DefaultThemeColor
import com.auramusic.app.ui.tv.TvLyricLines
import com.auramusic.app.ui.tv.TvProjectorTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class TvMotionInstrumentedTest {
    @Test
    fun timedPairsStayTogetherAndStopAtNaturalEdges() {
        val text = (0..14).joinToString("\n") {
            val mark = "[00:${it.toString().padStart(2, '0')}.00]"
            val line = if (it == 7) "The long way home across the sleeping city" else "Clouds over the water"
            "$mark$line\n${mark}湖面上飘过一片云"
        }
        val state = LazyListState()
        val time = mutableStateOf(0L)
        ActivityScenario.launch(TvMainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TvProjectorTheme(true, false, DefaultThemeColor, 1f) {
                        Surface(Modifier.fillMaxSize()) {
                            Box(contentAlignment = Alignment.Center) {
                                TvLyricLines(text, time.value, Modifier.size(536.dp, 428.dp),
                                    false, FocusRequester.Default, state)
                            }
                        }
                    }
                }
            }
            runBlocking {
                withTimeout(10_000) {
                    val first = snapshotFlow { state.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
                    assertEquals(15, first.totalItemsCount)
                    assertTrue(!state.canScrollBackward)
                    val initial = first.visibleItemsInfo.first()
                    assertTrue(initial.offset - first.viewportStartOffset < first.viewportSize.height / 4)
                    time.value = 7_000
                    val middle = snapshotFlow { state.layoutInfo }.first { layout ->
                        val row = layout.visibleItemsInfo.firstOrNull { it.index == 7 } ?: return@first false
                        abs(row.offset * 2 + row.size - layout.viewportStartOffset - layout.viewportEndOffset) <= 4
                    }
                    assertTrue(middle.visibleItemsInfo.first { it.index == 7 }.size > initial.size)
                    time.value = 14_000
                    snapshotFlow { !state.canScrollForward && state.layoutInfo.visibleItemsInfo.last().index == 14 }.first { it }
                    time.value = 0
                    snapshotFlow { !state.canScrollBackward }.first { it }
                }
            }
        }
    }
}
