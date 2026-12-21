package com.halo.app.ui.screens.notebook

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

// The old BasicTextField can deliver one last composition update or repeat the newline
// while the next block waits for layout. Close this session as soon as the split succeeds.
internal class NoteFieldInputSession {
    private var focused = false
    private var handedOff = false

    fun focusChanged(active: Boolean) {
        if (active && !focused) handedOff = false
        focused = active
    }

    fun acceptsEdits() = focused && !handedOff

    fun split(field: TextFieldValue, apply: (TextFieldValue) -> Boolean) {
        if (!acceptsEdits()) return
        val start = field.selection.min
        val text = field.text.removeRange(start, field.selection.max)
        handedOff = apply(TextFieldValue(text, TextRange(start)))
    }
}

/** Soft keyboards can commit a newline directly, including over selected text. */
internal fun TextFieldValue.isEnterEdit(next: TextFieldValue): Boolean {
    val start = selection.min
    if (next.selection.end != start + 1 || next.text.getOrNull(start) != '\n' ||
        next.text.length != text.length - selection.length + 1) return false
    return next.text == text.replaceRange(start, selection.max, "\n")
}

/** Ignore a delayed render echo without blocking current owner replacements such as undo. */
internal fun reconcileNoteField(
    field: TextFieldValue,
    renderedText: String,
    ownerText: String?,
): TextFieldValue {
    if (renderedText != ownerText || field.text == renderedText) return field
    return TextFieldValue(renderedText, TextRange(field.selection.end.coerceIn(0, renderedText.length)))
}
