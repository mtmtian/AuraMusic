package com.auramusic.app.tv

import android.graphics.Bitmap
import android.view.Choreographer
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import com.auramusic.app.ui.tv.TvLyricRest
import com.auramusic.app.ui.tv.TvLyricCurrent
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.auramusic.app.TvMainActivity
import com.auramusic.app.models.MediaMetadata
import com.auramusic.app.ui.theme.DefaultThemeColor
import com.auramusic.app.ui.tv.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class TvSplitStageInstrumentedTest {
    // Original offline fixture. Each cue has its own timestamp, including the last line.
    private val verse = listOf(
        "A window opens" to "推开窗",
        "The street is pale and still" to "长街还没有醒来",
        "A bicycle rolls past the empty station and the last lights of the night" to "一辆单车驶过空荡的车站，穿过夜里最后一片灯光",
        "A blackbird leaves the sill" to "乌鸫飞离窗台",
        "I count the boats below" to "我数着河上的船",
        "The paper lanterns fade" to "纸灯笼渐渐暗了",
        "The tide is turning now" to "潮水正在转向",
        "Meet me where the river bends" to "在河流拐弯的地方等我",
        "Meet me where the river bends" to "在河流拐弯的地方等我",
        "Beyond the roofs of blue" to "越过蓝色的屋顶",
        "Above the market square" to "飞过集市的广场",
        "A bell rings out for you beneath the willow branches by the quay" to "一声钟响为你而来",
        "The last boat slips away" to "最后一条船离岸",
        "The hills come into view" to "远山渐渐清晰",
        "The air is full of light" to "空气里洒满阳光",
        "I close the window too" to "我也轻轻关上窗",
    )

    @Test
    fun bothWeightsKeepEveryRowAndBaseline() {
        val done = CountDownLatch(1)
        val rows = mutableListOf<String>()
        ActivityScenario.launch(TvMainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val measurer = rememberTextMeasurer()
                    LaunchedEffect(measurer) {
                        for ((width, size, height) in listOf(Triple(912, 30, 38), Triple(936, 28, 36), Triple(1072, 28, 36), Triple(1344, 38, 48), Triple(720, 32, 40))) {
                            val style = TextStyle(fontFamily = TvManrope, fontSize = size.sp,
                                lineHeight = height.sp, lineBreak = LineBreak.Heading)
                            val constraints = Constraints(maxWidth = width)
                            for (line in listOf(verse[2].first, verse[7].first, verse[11].first,
                                "山间的月亮 shines over the river 春天回来了", "W".repeat(48))) {
                                val locked = measurer.tvWrapLyric(line, style, width)
                                assertEquals(line, locked.text.replace("\n", ""))
                                val layouts = listOf(TvLyricRest, TvLyricCurrent).map { weight ->
                                    measurer.measure(locked, style.copy(fontWeight = weight), constraints = constraints)
                                }
                                val (normal, current) = layouts
                                assertEquals(normal.size.height, current.size.height)
                                assertEquals(normal.lineCount, current.lineCount)
                                assertEquals(locked.text.count { it == '\n' } + 1, normal.lineCount)
                                for (i in 0 until current.lineCount) {
                                    assertEquals(normal.getLineStart(i), current.getLineStart(i))
                                    assertEquals(normal.getLineEnd(i), current.getLineEnd(i))
                                    assertEquals(normal.getLineBaseline(i), current.getLineBaseline(i), .01f)
                                    assertEquals(normal.getLineLeft(i), current.getLineLeft(i), .01f)
                                    assertTrue(layouts.all { it.getLineRight(i) <= width + 1 && !it.isLineEllipsized(i) })
                                    rows += "$width $size $i ${current.getLineStart(i)} ${current.getLineEnd(i)} " +
                                        "${current.getLineLeft(i)} ${current.getLineBaseline(i)} " +
                                        "${normal.getLineRight(i)} ${current.getLineRight(i)}"
                                }
                            }
                        }
                        done.countDown()
                    }
                }
            }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            if (InstrumentationRegistry.getArguments().getString("tvFrames") == "true") {
                File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "motion-weights.txt")
                    .writeText(rows.joinToString("\n"))
            }
        }
    }

    @Test
    fun openingChorusEndAndInterruptedControls() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val record = InstrumentationRegistry.getArguments().getString("tvFrames") == "true"
        val longTitle = mutableStateOf(false)
        val renderedTitle = mutableStateOf<Boolean?>(null)
        val full = mutableStateOf(false)
        val show = mutableStateOf(true)
        val bilingual = mutableStateOf(false)
        val position = mutableLongStateOf(0L)
        val alpha = mutableFloatStateOf(-1f)
        val list = LazyListState()
        val anchors = mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
        val seekBounds = mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
        val fixture = verse.mapIndexed { i, (line, translation) ->
            val stamp = "[00:${(i * 3).toString().padStart(2, '0')}.00]"
            "$stamp$line" to "$stamp$translation"
        }
        val mono = fixture.joinToString("\n") { it.first }
        val sample = mutableStateOf<String?>(null)
        val dual = fixture.joinToString("\n") { it.first + "\n" + it.second }
        fun capture(name: String) {
            instrumentation.waitForIdleSync()
            if (!record) return
            // LayoutInfo can describe a placement before the compositor presents it.
            val presented = CountDownLatch(1)
            instrumentation.runOnMainSync {
                val clock = Choreographer.getInstance()
                clock.postFrameCallback {
                    clock.postFrameCallback { clock.postFrameCallback { presented.countDown() } }
                }
            }
            assertTrue(presented.await(3, TimeUnit.SECONDS))
            val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            val dest = File(instrumentation.targetContext.cacheDir, "motion-$name.png")
            dest.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            image.recycle()
        }
        fun await(predicate: () -> Boolean) = runBlocking {
            withTimeout(10_000) { snapshotFlow(predicate).first { it } }
        }

        ActivityScenario.launch(TvMainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                if (record) {
                    androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                        .hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                }
                activity.setContent {
                    TvProjectorTheme(true, false, DefaultThemeColor, 1f) {
                        val visibility = tvControlOpacity(show.value)
                        LaunchedEffect(visibility) {
                            snapshotFlow { visibility.value }.collect { alpha.floatValue = it }
                        }
                        val title = if (longTitle.value) "Through the hills and over the river" else "Daybreak"
                        SideEffect { renderedTitle.value = title != "Daybreak" }
                        val track = MediaMetadata("fixture", title, listOf(MediaMetadata.Artist(null, "Studio")), 48)
                        val lyrics = sample.value ?: if (bilingual.value) dual else mono
                        Surface(Modifier.fillMaxSize(), color = TvFocusInk) {
                            if (full.value) {
                                Box(contentAlignment = Alignment.TopCenter) {
                                    TvLyricLines(lyrics, position.longValue,
                                        Modifier.fillMaxWidth(0.7f).fillMaxHeight().padding(vertical = 48.dp),
                                        true, FocusRequester.Default, list)
                                }
                            } else {
                                TvSplitStage(
                                    rememberTvTrackLabel(track), position.longValue, 48_000, opacity = { visibility.value },
                                    progressModifier = Modifier.onGloballyPositioned { seekBounds.value = it.boundsInRoot() },
                                    controls = { TvPrimaryButton("Play", Modifier.align(Alignment.CenterHorizontally)) {} },
                                    tabs = { TvTab("Lyrics", true) {} },
                                ) {
                                    TvLyricLines(lyrics, position.longValue, Modifier.fillMaxSize()
                                        .onGloballyPositioned { anchors.value = it.boundsInRoot() },
                                        false, FocusRequester.Default, list)
                                }
                            }
                        }
                    }
                }
            }
            await { list.layoutInfo.totalItemsCount == verse.size && seekBounds.value.width > 0 && alpha.floatValue == 1f }
            // The first API 28 layout may precede the immersive window's inset callback.
            if (record) {
                val window = instrumentation.targetContext.resources.displayMetrics
                if (window.widthPixels == 1920 && window.density == 2f) {
                    await { anchors.value.left == 896f && anchors.value.bottom == 880f }
                }
            }
            val pane = anchors.value
            assertTrue(pane.height > 0)
            capture("first")
            for (long in listOf(false, true)) {
                val tag = if (long) "long" else "short"
                val old = seekBounds.value
                longTitle.value = long
                // The new bottom alignment keeps the transport fixed even when the title wraps.
                await { renderedTitle.value == long }
                instrumentation.waitForIdleSync()
                assertEquals(old, seekBounds.value)
                val seek = seekBounds.value
                capture("$tag-shown")
                show.value = false
                await { alpha.floatValue < 1f }
                if (record) {
                    val interrupted = alpha.floatValue
                    assertTrue(interrupted > 0f)
                    File(instrumentation.targetContext.cacheDir, "motion-$tag.txt")
                        .writeText("reverse=$interrupted pane=$pane seek=$seek")
                }
                show.value = true
                await { alpha.floatValue == 1f }
                assertEquals(pane, anchors.value)
                assertEquals(seek, seekBounds.value)
                show.value = false
                await { alpha.floatValue == 0f }
                assertEquals(pane, anchors.value)
                assertEquals(seek, seekBounds.value)
                capture("$tag-hidden")
                show.value = true
                await { alpha.floatValue == 1f }
            }
            position.longValue = 21_000
            fun atChorus(): Boolean {
                val layout = list.layoutInfo
                val row = layout.visibleItemsInfo.firstOrNull { it.index == 7 } ?: return false
                return abs(row.offset * 2 + row.size - layout.viewportStartOffset - layout.viewportEndOffset) <= 4
            }
            await { atChorus() }
            capture("chorus")
            show.value = false
            await { alpha.floatValue == 0f }
            capture("chorus-hidden")
            show.value = true
            await { alpha.floatValue == 1f }
            val originalHeight = list.layoutInfo.visibleItemsInfo.first { it.index == 7 }.size
            position.longValue = 45_000
            await { !list.canScrollForward && list.layoutInfo.visibleItemsInfo.last().index == 15 }
            capture("mono-last")
            position.longValue = 21_000
            await { atChorus() }
            bilingual.value = true
            await { atChorus() && list.layoutInfo.visibleItemsInfo.first { it.index == 7 }.size > originalHeight }
            capture("bilingual")
            val seventh = list.layoutInfo.visibleItemsInfo.first { it.index == 7 }.size
            position.longValue = 24_000
            await {
                val frame = list.layoutInfo
                val current = frame.visibleItemsInfo.firstOrNull { it.index == 8 }
                current != null && abs(current.offset * 2 + current.size -
                    frame.viewportStartOffset - frame.viewportEndOffset) <= 4
            }
            assertEquals(seventh, list.layoutInfo.visibleItemsInfo.first { it.index == 7 }.size)
            assertEquals(seventh, list.layoutInfo.visibleItemsInfo.first { it.index == 8 }.size)
            capture("repeat")
            position.longValue = 45_000
            await { !list.canScrollForward && list.layoutInfo.visibleItemsInfo.last().index == 15 }
            capture("last")
            full.value = true
            position.longValue = 21_000
            await { atChorus() && list.layoutInfo.viewportSize.width > pane.width }
            capture("full")
            if (record) {
                full.value = false
                longTitle.value = false
                for ((tag, line) in listOf("latin" to "The morning opens very slow", "mixed" to "窗外晨光微亮 a soft sky of blue")) {
                    sample.value = fixture.mapIndexed { i, pair ->
                        pair.first.substringBefore("]") + "]" + if (i == 7) line else "The day begins"
                    }.joinToString("\n")
                    await { atChorus() && list.layoutInfo.viewportSize.width == pane.width.toInt() && renderedTitle.value == false }
                    // The previous cue can also satisfy atChorus() before the new text is laid out.
                    // Record its arrival separately and compare only the same settled text.
                    capture("$tag-entering")
                    await { atChorus() && !list.isScrollInProgress }
                    capture(tag)
                    val top = list.layoutInfo.visibleItemsInfo.first { it.index == 7 }.offset
                    show.value = false
                    await { alpha.floatValue == 0f }
                    capture("$tag-hidden")
                    assertEquals(top, list.layoutInfo.visibleItemsInfo.first { it.index == 7 }.offset)
                    show.value = true
                    await { alpha.floatValue == 1f }
                    capture("$tag-return")
                    assertEquals(top, list.layoutInfo.visibleItemsInfo.first { it.index == 7 }.offset)
                }
            }
        }
    }
}
