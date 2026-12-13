package com.auramusic.app.ui.tv

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TvSearchCursorTest {
    @Test fun deletingInTheMiddlePreservesSuffixAndSelections() {
        val query = TextFieldValue("晴天🎵Live", TextRange(5))
        val moved = query.tvMove(false)
        assertEquals(query.text, moved.text)
        assertEquals(4, moved.selection.start)
        assertEquals(2, moved.tvMove(false).selection.start)
        assertEquals(TextFieldValue("晴天Live", TextRange(2)), moved.tvBackspace())
        assertEquals("晴🎵Live", query.copy(selection = TextRange(2, 1)).tvBackspace().text)
        assertEquals("晴天🎵Live", query.copy(selection = TextRange(0)).tvBackspace().text)
        assertEquals(8, query.copy(selection = TextRange(8)).tvMove(true).selection.start)
    }

    @Test fun openingTvKeyboardRestoresOnlyItsInitialJumpToTheEnd() {
        val anchor = TextFieldValue("Offline sudy", TextRange(9))
        val reset = anchor.copy(selection = TextRange(anchor.text.length))
        assertEquals(anchor, reset.tvRestoreCursor(anchor))
        val typed = TextFieldValue("Offline study", TextRange(10))
        val moved = anchor.copy(selection = TextRange(4))
        val marked = reset.copy(composition = TextRange(8, 12))
        assertEquals(marked.copy(selection = anchor.selection), marked.tvRestoreCursor(anchor))
        val composing = TextFieldValue("Offline stian", TextRange(13), TextRange(9, 13))
        for (next in listOf(typed, moved, composing)) assertSame(next, next.tvRestoreCursor(anchor))
        assertSame(marked, marked.tvRestoreCursor(marked))
    }

    @Test fun imeKeepsMarkedText() {
        val active = TextFieldValue("晴tian", TextRange(5), TextRange(1, 5))
        assertSame(active, active.tvMove(false))
        assertSame(active, active.tvBackspace())
    }
}
