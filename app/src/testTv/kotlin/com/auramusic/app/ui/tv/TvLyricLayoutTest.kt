/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvLyricLayoutTest {
    @Test
    fun fullScreenKeepsTheSameBrightnessFloor() {
        val alpha = listOf(1f, .88f, .78f, .68f, .68f)
        alpha.forEachIndexed { index, expected ->
            assertEquals(expected, 1f - tvLyricContext(index, 0), .0001f)
        }
    }

    @Test
    fun reducedOrUnknownDurationScaleKeepsFeedbackStatic() {
        assertFalse(tvMotionEnabled(null))
        assertFalse(tvMotionEnabled(0f))
        assertFalse(tvMotionEnabled(.5f))
        assertTrue(tvMotionEnabled(1f))
        assertTrue(tvMotionEnabled(2f))
    }

    @Test
    fun activeAndContextRemainDistinctOnEitherSide() {
        assertEquals(0f, tvLyricContext(index = 6, active = 6), 0f)
        val near = tvLyricContext(index = 5, active = 6)
        val middle = tvLyricContext(index = 4, active = 6)
        val far = tvLyricContext(index = 3, active = 6)
        assertTrue(near > 0f && near < middle && middle < far)
        assertEquals(near, tvLyricContext(index = 7, active = 6), 0f)
        assertEquals(middle, tvLyricContext(index = 8, active = 6), 0f)
        assertEquals(far, tvLyricContext(index = 9, active = 6), 0f)
    }

    @Test
    fun untimedAndPrerollHaveUniformReadableContext() {
        val context = tvLyricContext(index = 0, active = -1)
        assertTrue(context > 0f && context < tvLyricContext(index = 3, active = 0))
        assertEquals(context, tvLyricContext(index = 4, active = -1), 0f)
    }

    @Test
    fun visibleWrappedLineCanBecomeCurrentWithoutScrolling() {
        assertTrue(tvLyricFitsViewport(offset = 70, height = 130, viewportStart = 0, viewportEnd = 200))
        assertFalse(tvLyricFitsViewport(offset = 71, height = 130, viewportStart = 0, viewportEnd = 200))
        assertFalse(tvLyricFitsViewport(offset = -1, height = 130, viewportStart = 0, viewportEnd = 200))
    }

    @Test
    fun oversizedLyricStaysAtStartOfItsWrappedText() {
        assertTrue(tvLyricFitsViewport(offset = 12, height = 400, viewportStart = 12, viewportEnd = 250))
        assertFalse(tvLyricFitsViewport(offset = 13, height = 400, viewportStart = 12, viewportEnd = 250))
        assertFalse(tvLyricFitsViewport(offset = 11, height = 400, viewportStart = 12, viewportEnd = 250))
    }
}
