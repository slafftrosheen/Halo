package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.data.workspace.*
import com.halo.app.ui.theme.HostlessHaloTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class SheetSelectionTest {
    @get:Rule val compose = createComposeRule()
    private val table = WorkspaceCsv(listOf(
        listOf("Trip", "Cost", "Notes"),
        listOf("Train", "26"),
        listOf("Lunch", "14", "Paid"),
        listOf("Total", "=SUM(B2:B3)"),
    ))

    @Test fun previewCountsChangedAndClearedCellsWithoutWriting() = runBlocking {
        val original = table.encode()
        val review = table.reviewRange(1..3, 1..2, table.rows.indices.toList(), null)
        assertEquals(3, review.numeric)
        assertEquals("80", review.sum)
        val fill = requireNotNull(review.preview)
        assertTrue(fill.allowed)
        assertEquals(3, fill.changed)
        assertEquals(3, fill.replaced)
        assertEquals(1, fill.cleared)
        assertEquals("B3   14 → 26", fill.sample)
        assertEquals(original, table.encode())
    }

    @Test fun filteredSelectionOnlySummarizesVisibleValuesAndCannotFill() = runBlocking {
        val review = table.reviewRange(1..3, 1..1, listOf(0, 1, 3), null)
        assertEquals(1, review.hiddenRows)
        assertEquals("66", review.sum)
        assertEquals(2, review.numeric)
        assertNull(review.preview)
    }

    @Test fun headingRangesExcludeHeadersAndKeepInternalFilterGaps() {
        assertEquals(IntRange.EMPTY, sheetDataRows(emptyList(), false))
        assertEquals(IntRange.EMPTY, sheetDataRows(listOf(0), true))
        assertEquals(0..0, sheetDataRows(listOf(0), false))
        assertEquals(2..7, sheetDataRows(listOf(0, 2, 4, 7), true))
        assertEquals(2..7, sheetDataRows(listOf(2, 4, 7), false))
    }

    @Test fun summaryJumpsUseVisibleExtremesAndFirstActualFormulaError() = runBlocking {
        val source = WorkspaceCsv(listOf(
            listOf("Name", "Price", "Extra"),
            listOf("#ERROR", "-2,5", "4"),
            listOf("=1/0", "999"),
            listOf("6", "=1/0", "=A4+2"),
            listOf("8", "=6/0"),
        ))
        val visible = listOf(0, 1, 3, 4)
        val review = source.reviewRange(sheetDataRows(visible, true), 0..2, visible, null)
        assertEquals(5, review.numeric)
        assertEquals("23.5", review.sum)
        assertEquals("4.7", review.average)
        assertEquals("B2", review.low?.cell?.address)
        assertEquals("C4", review.high?.cell?.address)
        assertEquals(2, review.errors)
        assertEquals("B4", review.firstError?.address)
        assertNull(review.preview)
    }

    @Test fun summaryHandlesNoNumbersAndUsesSameRoundingAsSheetFormulas() = runBlocking {
        val empty = table.reviewRange(0..0, 0..2, listOf(0), null)
        assertNull(empty.average)
        assertNull(empty.low)
        assertNull(empty.high)
        val thirds = WorkspaceCsv.parse("0,0,1,=AVERAGE(A1:C1)")
        val review = thirds.reviewRange(0..0, 0..2, listOf(0), null)
        assertEquals(HaloSheetFormulas(thirds).display(0, 3), review.average)
    }

    @Test fun headingAndSummaryShortcutsRespectBusyStateAndOpenTheRequestedCell() {
        val summary = runBlocking { table.reviewRange(1..3, 1..1, table.rows.indices.toList(), null) }
        val actions = mutableListOf<String>()
        var enabled by mutableStateOf(false)
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.3f) {
                Column {
                    SheetAxisLabel("B", 96, false, "Review column B", enabled) { actions += "review" }
                    SheetStatistics(summary, enabled) { actions += it.address }
                }
            }
        }
        compose.onNodeWithContentDescription("Review column B").assertIsNotEnabled()
        compose.onNodeWithText("Go to B3").assertIsNotEnabled()
        compose.runOnIdle { enabled = true }
        compose.onNodeWithContentDescription("Review column B").performClick()
        compose.onNodeWithText("Go to B3").performClick()
        compose.onNodeWithText("Go to B4").performClick()
        assertEquals(listOf("review", "B3", "B4"), actions)
    }

    @Test fun previewRejectsViolationsNoOpsAndExcessiveRaggedExpansion() = runBlocking {
        val rule = HaloSheetEntryRule(1, HaloSheetEntryKind.NUMBER, "0", "20")
        val invalid = table.reviewRange(1..3, 1..1, table.rows.indices.toList(), rule)
        assertEquals(HaloSheetCell(2, 1), invalid.preview?.invalid)
        assertFalse(requireNotNull(invalid.preview).allowed)
        val blank = WorkspaceCsv(listOf(listOf(""), listOf("")))
        assertFalse(requireNotNull(blank.reviewRange(0..1, 0..0, listOf(0, 1), null).preview).allowed)
        val ragged = WorkspaceCsv(List(200) { List(if (it == 0) 64 else 1) { "" } })
        assertTrue(requireNotNull(ragged.reviewRange(0..199, 63..63, ragged.rows.indices.toList(), null).preview).limit)
    }

    @Test fun formulaRequestsUseAllFourLanguagesAndNeverGuessInvalidRanges() {
        val target = HaloSheetCell(3, 1)
        fun ask(words: String) = sheetFormulaFromWords(words, target, 1, true, 4, 3)
        assertEquals("=SUM(B2:B3)", ask("add up B2 to B3"))
        assertEquals("=SUM(B2:B3)", ask("saskaiti B3 līdz B2"))
        assertEquals("=AVERAGE(B2:B3)", ask("średnia od B2 do B3"))
        assertEquals("=COUNT(B2:B3)", ask("количество от B2 до B3"))
        assertEquals("=MAX(B2:B3)", ask("максимум"))
        assertEquals("=MIN(B2:B3)", ask("mazākā vērtība"))
        for (invalid in listOf("sum B2", "sum A1 to D3", "sum A1 to B4", "sum A1 to A5", "sum A1 A2 A3", "address")) {
            assertNull(invalid, ask(invalid))
        }
        assertEquals("B2:B3", sheetFormulaRange(target, true))
        assertEquals("B1:B3", sheetFormulaRange(target, false))
        assertNull(sheetFormulaRange(HaloSheetCell(1, 0), true))
    }

    @Test fun phoneSelectionGuidesBothCornersBeforeReviewAndHonorsBusyState() {
        var anchor by mutableStateOf<HaloSheetCell?>(null)
        var cursor by mutableStateOf<HaloSheetCell?>(null)
        var ready by mutableStateOf(true)
        var reviews = 0
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.3f) {
                SheetNavigator(table, 1, cursor, anchor, true, "", ready, {}, {}, {}, {}, {},
                    selecting = true, onReview = { reviews++ })
            }
        }
        compose.onNodeWithText("Tap the first cell").assertIsDisplayed()
        compose.runOnIdle { anchor = HaloSheetCell(1, 1); cursor = anchor }
        compose.onNodeWithText("Tap the last cell").assertIsDisplayed()
        compose.onNodeWithText("Summary and fill options").assertDoesNotExist()
        compose.runOnIdle { cursor = HaloSheetCell(3, 1); ready = false }
        compose.onNodeWithText("B2:B4").assertIsDisplayed()
        compose.onNodeWithText("Summary and fill options").assertIsNotEnabled()
        compose.runOnIdle { ready = true }
        compose.onNodeWithText("Summary and fill options").performClick()
        assertEquals(1, reviews)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun formulaPickerOnlyProposesAfterExplicitChoice() {
        val actions = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                Column { SheetFormulaPicker("B2:B3", true) { actions += it } }
            }
        }
        compose.onNodeWithText("Use cells above · B2:B3").performClick()
        assertTrue(actions.isEmpty())
        compose.onNodeWithText("Count numbers").assertExists()
        compose.onNodeWithText("=SUM(B2:B3)").performClick()
        assertEquals(listOf("=SUM(B2:B3)"), actions)
    }
}
