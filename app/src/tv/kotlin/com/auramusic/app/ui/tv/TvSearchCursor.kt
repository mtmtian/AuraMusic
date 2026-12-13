package com.auramusic.app.ui.tv

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import java.text.BreakIterator
import java.util.Locale

// Keep UTF-16 offsets for the IME but move by user-perceived characters.
private fun TextFieldValue.boundary(forward: Boolean): Int {
    val cursor = selection.start
    val iterator = BreakIterator.getCharacterInstance(Locale.ROOT).also { it.setText(text) }
    val next = if (forward) iterator.following(cursor) else iterator.preceding(cursor)
    return if (next == BreakIterator.DONE) cursor else next
}

internal fun TextFieldValue.tvMove(forward: Boolean): TextFieldValue {
    if (composition != null) return this
    val offset = when {
        selection.collapsed -> boundary(forward)
        forward -> selection.max
        else -> selection.min
    }
    return copy(selection = TextRange(offset))
}

// A floating TV IME can reset the selection twice, including when it marks
// the existing word for suggestions. Preserve that mark and every actual edit.
internal fun TextFieldValue.tvRestoreCursor(anchor: TextFieldValue): TextFieldValue {
    if (text != anchor.text || anchor.composition != null || selection != TextRange(text.length) ||
        !anchor.selection.collapsed || anchor.selection.end == anchor.text.length) return this
    return copy(selection = anchor.selection)
}

internal fun TextFieldValue.tvBackspace(): TextFieldValue {
    if (composition != null) return this
    val start = if (selection.collapsed) boundary(false) else selection.min
    return TextFieldValue(text.removeRange(start, selection.max), TextRange(start))
}
