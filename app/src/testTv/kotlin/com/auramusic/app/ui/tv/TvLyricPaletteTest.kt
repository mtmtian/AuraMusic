package com.auramusic.app.ui.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvLyricPaletteTest {
    @Test fun coloredLinesAndContextHaveContrastAcrossTheWash() {
        for (background in listOf(TvFocusInk, TvFocusFill, Color.Black)) {
            val ink = if (background == TvFocusFill) TvFocusInk else TvFocusFill
            for (hue in 0 until 360 step 10) {
                val colors = tvLyricPalette(background, hue.toFloat(), 0.75f)
                for ((a, b) in colors.stops.zipWithNext()) {
                    for (step in 0..10) {
                        val surface = lerp(a, b, step / 10f)
                        assertTrue(ratio(surface, colors.active) >= 4.5f)
                        val neighbor = ink.copy(alpha = tvSplitLineAlpha(1, 0)).compositeOver(surface)
                        assertTrue(ratio(surface, neighbor) >= 4.5f)
                        assertTrue(ratio(surface, lerp(ink, background, tvLyricContext(4, 0))) >= 3f)
                    }
                }
            }
        }
    }

    @Test fun missingAndGrayCoversKeepNeutralInkAndBlackRemainsBlack() {
        assertEquals(TvActiveLyric, tvLyricPalette(TvFocusInk, null, 0f).active)
        assertEquals(TvFocusInk, tvLyricPalette(TvFocusFill, 40f, 0.01f).active)
        assertTrue(tvLyricPalette(Color.Black, 122f, 1f).stops.all { it == Color.Black })
    }

    @Test fun coloredSecondarySwatchLeadsWhenTheDominantSwatchIsGray() {
        for (background in listOf(TvFocusInk, TvFocusFill)) {
            val palette = tvLyricPalette(background, 24f, 0.04f, 214f, 0.72f)
            assertTrue(palette.stops.any { it != background })
            assertTrue(palette.active != if (background == TvFocusFill) TvFocusInk else TvActiveLyric)
            for ((start, end) in palette.stops.zipWithNext()) {
                for (step in 0..20) {
                    val surface = lerp(start, end, step / 20f)
                    assertTrue("contrast at $step for $background", ratio(surface, palette.active) >= 5f)
                }
            }
        }
    }

    @Test fun twoCoversChangeBothBackgroundAndCurrentLine() {
        for (background in listOf(TvFocusInk, TvFocusFill)) {
            val blue = tvLyricPalette(background, 214f, 0.72f, 195f)
            val amber = tvLyricPalette(background, 32f, 0.8f, 15f)
            assertTrue(blue.stops != amber.stops)
            assertTrue(blue.active != amber.active)
            assertTrue(blue.stops.distinct().size > 1 && amber.stops.distinct().size > 1)
        }
    }

    private fun ratio(a: Color, b: Color): Float {
        val x = a.luminance()
        val y = b.luminance()
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }
}
