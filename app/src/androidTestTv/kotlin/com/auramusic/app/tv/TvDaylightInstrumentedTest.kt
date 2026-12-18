package com.auramusic.app.tv

import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.auramusic.app.TvMainActivity
import com.auramusic.app.ui.screens.settings.DarkMode
import com.auramusic.app.ui.theme.DefaultThemeColor
import com.auramusic.app.ui.tv.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class TvDaylightInstrumentedTest {
    @Test fun nightBitAndManualChoiceSurviveResumeWithoutWritingSystemSettings() {
        val input = mutableStateOf(DarkMode.AUTO to false)
        val rendered = mutableStateOf<Pair<Pair<DarkMode, Boolean>, Boolean>?>(null)
        ActivityScenario.launch(TvMainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val request = input.value
                    val config = Configuration(LocalConfiguration.current).apply {
                        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                            (if (request.second) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
                    }
                    CompositionLocalProvider(LocalConfiguration provides config) {
                        val dark = tvDarkTheme(request.first, LocalTime.NOON.let(::isTvNightTime))
                        TvProjectorTheme(dark, false, DefaultThemeColor, 1f) {
                            val canvas = MaterialTheme.colorScheme.background
                            val fill = tvFocusSurface
                            val content = tvFocusContent
                            SideEffect {
                                check(fill != canvas && content == canvas)
                                rendered.value = request to dark
                            }
                        }
                    }
                }
            }
            for (mode in listOf(DarkMode.AUTO, DarkMode.ON, DarkMode.OFF, DarkMode.AUTO)) {
                for (night in listOf(false, true)) {
                    val request = mode to night
                    scenario.moveToState(Lifecycle.State.CREATED)
                    input.value = request
                    scenario.moveToState(Lifecycle.State.RESUMED)
                    val result = runBlocking {
                        withTimeout(10_000) { snapshotFlow { rendered.value }.first { it?.first == request } }
                    }
                    assertEquals(mode == DarkMode.ON || (mode == DarkMode.AUTO && night), result?.second)
                }
            }

            assertEquals(false, isTvNightTime(LocalTime.of(21, 59)))
            assertEquals(true, isTvNightTime(LocalTime.of(22, 0)))
            assertEquals(true, isTvNightTime(LocalTime.of(4, 59)))
            assertEquals(false, isTvNightTime(LocalTime.of(5, 0)))
        }
    }
}
