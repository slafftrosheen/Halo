package com.halo.app.ui.screens.notebook

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.*
import org.junit.Test

class NoteFieldSynchronizationTest {
    @Test fun splitIgnoresRepeatedEnterAndLateCompositionUntilRefocused() {
        val input = NoteFieldInputSession()
        val text = "Review the layers"
        val typed = TextFieldValue(text, TextRange(text.length), TextRange(11, text.length))
        val lines = mutableListOf<TextFieldValue>()
        input.focusChanged(true)
        input.split(typed) { lines.add(it) }
        input.split(typed) { lines.add(it) }
        assertEquals(listOf(TextFieldValue(text, TextRange(text.length))), lines)
        assertFalse(input.acceptsEdits())
        input.focusChanged(false)
        assertFalse(input.acceptsEdits())
        input.focusChanged(true)
        assertTrue(input.acceptsEdits())
        input.split(TextFieldValue("")) { false } // Enter exits the list in the same row.
        assertTrue(input.acceptsEdits())
    }

    @Test fun directImeEnterReplacesSelectionButMultilinePasteDoesNotSplit() {
        val selected = TextFieldValue("Plan and review", TextRange(9, 4))
        assertTrue(selected.isEnterEdit(TextFieldValue("Plan\nreview", TextRange(5))))
        assertFalse(selected.isEnterEdit(TextFieldValue("Plan\nthen review", TextRange(10))))
        val input = NoteFieldInputSession()
        input.focusChanged(true)
        var submitted: TextFieldValue? = null
        input.split(selected) { submitted = it; true }
        assertEquals(TextFieldValue("Planreview", TextRange(4)), submitted)
    }

    @Test fun delayedTypingEchoCannotRemoveNewerCharactersOrMoveCaret() {
        val typed = TextFieldValue("Basil in sunlight", TextRange(17), TextRange(9, 17))
        assertSame(typed, reconcileNoteField(typed, "Basil in sun", "Basil in sunlight"))
        assertSame(typed, reconcileNoteField(typed, typed.text, typed.text))
    }

    @Test fun currentUndoAndExternalReplacementStillReachTheEditor() {
        val typed = TextFieldValue("Basil in sunlight", TextRange(17))
        val undone = reconcileNoteField(typed, "Basil", "Basil")
        assertEquals("Basil", undone.text)
        assertEquals(TextRange(5), undone.selection)
        val applied = reconcileNoteField(undone, "A reviewed source", "A reviewed source")
        assertEquals("A reviewed source", applied.text)
        assertNull(applied.composition)
    }
}
