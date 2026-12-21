package com.halo.app.ui.toolkit

import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Test

class ScanAskSelectionTest {
    @Test fun selectedTextExcludesUnselectedWordsEvenForBackwardSelections() {
        val text = "Private | Selected | Other"
        assertEquals("Selected", scanAskText(text, TextRange(10, 18)))
        assertEquals("Selected", scanAskText(text, TextRange(18, 10)))
        assertEquals(text, scanAskText(text, TextRange(5)))
        assertEquals("", scanAskText(text, TextRange(10, 100)))
    }

    @Test fun brokenSelectionsNeverFallBackToSharingTheWholePage() {
        val text = "X😀Y"
        assertEquals("😀", scanAskText(text, TextRange(1, 3)))
        assertEquals("", scanAskText(text, TextRange(1, 2)))
        assertEquals("", scanAskText(text, TextRange(2, 4)))
        assertEquals(" ", scanAskText("X Y", TextRange(1, 2)))
    }
}
