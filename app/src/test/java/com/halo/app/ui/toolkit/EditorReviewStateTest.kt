package com.halo.app.ui.toolkit

import com.halo.app.ui.screens.study.describeSpeech
import org.junit.Assert.*
import org.junit.Test

class EditorReviewStateTest {
    @Test fun switchingTablesKeepsTheExactVersionAndHidesFilteredRowsFromTools() {
        val tabs = SheetTabs()
        val point = com.halo.app.data.workspace.HaloSheetCell(2, 0)
        val view = SheetTab(1L, 0, point, point.copy(row = 0), true, false, "show", false)
        tabs.keep("a", view)
        tabs.keep("b", view.copy(revision = 2L))
        assertEquals("A1:A3", tabs.restore("a", 1L)?.label)
        assertNull(tabs.restore("a", 2L))
        assertEquals(listOf("b", "a"), tabs.recent())
        val table = com.halo.app.data.workspace.WorkspaceCsv.parse("show one,1\nhidden,2\nshow three,3")
        assertEquals("\"show one\"\r\n\"show three\"", sheetToolText(table, listOf(0, 2), 0..2, 0..0))
    }

    @Test fun clippingRejectsInvertedRangesAndKeepsMilliseconds() {
        for (t in listOf(0, 1, 999, 60000, 7251031, Int.MAX_VALUE)) assertEquals(t, clipTime(clipClock(t)))
        assertNull(clipWindow("00:01.100", "00:00.010", 2000, 500))
        assertNull(clipWindow("00:01.010", "00:01.509", 2000, 500))
        assertNull(clipTime("00:60"))
        assertEquals(500, clipWindow("00:01,01", "00:01.51", 1510, 500)?.durationMs)
        assertEquals(listOf(0, 2), ScanPaperSelection(3).toggle(1).toggle(0).toggle(0).ordered)
    }

    @Test fun translationLeavesWhitespaceCodeAndNumberColumnsAlone() {
        val template = "  - [x] Hello  \r\n\r\n1. Hello\t42\tWorld\r\n~~~py\r\nprint('Hello')\r\n~~~"
        val layout = TranslationLayout.parse(template)
        assertEquals(listOf("Hello", "World"), layout.terms)
        val output = layout.render(mapOf("Hello" to "Labrīt", "World" to "Pasaule"))
        assertEquals(template.replace(" Hello", " Labrīt").replace("World", "Pasaule"), output)
        assertTrue(runCatching { layout.render(mapOf("Hello" to "Hi", "World" to "one\ttwo")) }.isFailure)
    }

    @Test fun stopHistoryIsOneOperationAndNeverReordersEndpoints() {
        val route = MapItinerary(listOf("start", "a", "b", "end"), 2)
        val moved = route.shift(2, -1)
        assertEquals(listOf("start", "b", "a", "end"), moved.fields)
        assertEquals(1, moved.target)
        assertEquals(route, route.reverse().reverse())
        val changed = MapEdits(route).change(route.withField(1, "z"), 1).change(route.withField(1, "zz"), 1)
        assertEquals(route, changed.undo().current)
        assertEquals(changed.current, changed.undo().redo().current)
    }

    @Test fun vaultCanOnlyShortenAnExistingLeaseAndSilenceIsNotSpeech() {
        var time = 10L
        val limit = VaultLimit(5) { time }
        time += 60000
        limit.shorten(2)
        limit.shorten(10)
        assertEquals(60000L, limit.left())
        time += 60000
        assertTrue(runCatching { limit.verify() }.isFailure)
        val quiet = describeSpeech(ShortArray(16000))
        assertEquals(0, quiet.activeMs)
        assertNull(quiet.medianHz)
        assertNull(quiet.wordsPerMinute(10))
    }
}
