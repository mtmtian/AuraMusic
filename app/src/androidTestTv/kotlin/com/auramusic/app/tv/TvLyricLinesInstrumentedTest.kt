package com.auramusic.app.tv

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.auramusic.app.TvMainActivity
import com.auramusic.app.ui.tv.TvLyricLines
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class TvLyricLinesInstrumentedTest {
    @Test
    fun fullscreenMeasuredFirstWrappedLastAndBackwardSeekWithResizedViewport() {
        val lyrics = (0..18).joinToString("\n") { index ->
            val line = if (index == 1) "A longer line of text wraps onto multiple rows" else "Line $index"
            "[00:${index.toString().padStart(2, '0')}.00]$line"
        }
        val state = LazyListState()
        val position = mutableStateOf(0L)
        val height = mutableStateOf(420)
        fun centered(index: Int, newHeight: Int = 420): Int = runBlocking {
            val oldHeight = state.layoutInfo.viewportSize.height
            val resizing = height.value != newHeight
            position.value = index * 1000L + 50L
            height.value = newHeight
            withTimeout(8_000L) {
                snapshotFlow { state.layoutInfo }.first { layout ->
                    val item = layout.visibleItemsInfo.firstOrNull { it.index == index } ?: return@first false
                    val centerError = 2 * item.offset + item.size - layout.viewportStartOffset - layout.viewportEndOffset
                    (!resizing || layout.viewportSize.height != oldHeight) && abs(centerError) <= 4
                }.visibleItemsInfo.first { it.index == index }.size
            }
        }
        ActivityScenario.launch(TvMainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TvLyricLines(lyrics, position.value, Modifier.size(440.dp, height.value.dp),
                        true, FocusRequester.Default, state)
                }
            }
            val first = centered(0)
            assertTrue(centered(1) > first)
            centered(18)
            centered(18, 320)
            centered(3)
        }
    }
}
