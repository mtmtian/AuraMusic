/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import com.auramusic.app.playback.tvReadLength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvReadRangeTest {
    @Test fun unknownLengthCannotUseAPrefixAsACompleteCacheHit() {
        assertNull(tvReadLength(64, -1, -1))
        assertNull(tvReadLength(512, -1, 512))
        assertNull(tvReadLength(520, -1, 512))
        assertEquals(900_000L, tvReadLength(100_000, -1, 1_000_000))
    }

    @Test fun explicitLengthIsRelativeToTheCurrentRead() {
        assertEquals(1_024L, tvReadLength(800_000, 1_024, -1))
        assertNull(tvReadLength(800_000, 0, 900_000))
    }
}
