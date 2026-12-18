package com.auramusic.app.ui.tv

import com.auramusic.app.ui.screens.settings.DarkMode
import java.time.LocalTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvNightThemeTest {
    @Test
    fun automaticModeCombinesSystemAndLocalNightWhileManualModesWin() {
        assertFalse(tvDarkTheme(DarkMode.AUTO, systemNight = false, localNight = false))
        assertTrue(tvDarkTheme(DarkMode.AUTO, systemNight = true, localNight = false))
        assertTrue(tvDarkTheme(DarkMode.AUTO, systemNight = false, localNight = true))
        assertTrue(tvDarkTheme(DarkMode.AUTO, systemNight = true, localNight = true))
        assertTrue(tvDarkTheme(DarkMode.ON, systemNight = false, localNight = false))
        assertFalse(tvDarkTheme(DarkMode.OFF, systemNight = true, localNight = true))
    }

    @Test
    fun localNightWindowStartsAtTenAndEndsAtFiveAcrossMidnight() {
        assertFalse(isTvNightTime(LocalTime.of(21, 59)))
        assertTrue(isTvNightTime(LocalTime.of(22, 0)))
        assertTrue(isTvNightTime(LocalTime.MIDNIGHT))
        assertTrue(isTvNightTime(LocalTime.of(4, 59, 59)))
        assertFalse(isTvNightTime(LocalTime.of(5, 0)))
    }

}
