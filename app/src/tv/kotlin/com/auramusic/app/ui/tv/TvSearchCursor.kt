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

// Some TV keyboards move selection to the end when their window opens.
// Restore only that startup change, never a new edit or an IME composition.
internal fun TextFieldValue.tvRestoreCursor(anchor: TextFieldValue): TextFieldValue {
    if (composition != null || anchor.composition != null || selection != TextRange(text.length) ||
        !anchor.selection.collapsed || anchor.selection.end == anchor.text.length) return this
    if (text == anchor.text) return anchor
    // An IME may batch the reset with its first commit. Keep the untouched
    // suffix after that commit. Never rewrite a replacement or composing text.
    if (!text.startsWith(anchor.text)) return this
    val inserted = text.substring(anchor.text.length)
    val offset = anchor.selection.start
    return TextFieldValue(anchor.text.replaceRange(offset, offset, inserted), TextRange(offset + inserted.length))
}

internal fun TextFieldValue.tvBackspace(): TextFieldValue {
    if (composition != null) return this
    val start = if (selection.collapsed) boundary(false) else selection.min
    return TextFieldValue(text.removeRange(start, selection.max), TextRange(start))
}
