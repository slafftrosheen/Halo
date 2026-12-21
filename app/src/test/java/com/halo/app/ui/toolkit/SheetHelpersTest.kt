package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsProperties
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
class SheetHelpersTest {
    @get:Rule val compose = createComposeRule()
    private val table = WorkspaceCsv(listOf(
        listOf("Trip", "Price", "Total"),
        listOf("Train", "26", "=B2*2"),
        listOf("Food", "60", "=B3/0"),
        listOf("#ERROR", "=B2+2", "=B4"),
    ))
    private val rule = HaloSheetEntryRule(1, HaloSheetEntryKind.NUMBER, "0", "50")

    @Test fun rangeTargetsNormalizeCornersAndRejectOutOfBoundsOrAmbiguousInput() {
        val range = requireNotNull(sheetAddressRange(table, "c2 : b4"))
        assertEquals("B2:C4", range.address)
        assertEquals(1..3, range.rows)
        assertEquals(1..2, range.columns)
        assertFalse(range.allVisible(setOf(0, 1, 3)))
        assertTrue(range.allVisible(setOf(1, 2, 3)))
        for (invalid in listOf("B2", "A1:B2:C3", "A0:A1", "C4:C4", "A2:D2", "B2:B5", "A1:", "=B2:B4")) {
            assertNull(invalid, sheetAddressRange(table, invalid))
        }
    }

    @Test fun issueFinderChecksDisplayedResultsSkipsHeaderAndIgnoresLiteralErrorText() = runBlocking {
        val before = table.encode()
        val issues = findSheetIssues(table, rule)
        assertEquals(listOf("B3", "C3"), issues.map { it.location.address })
        assertEquals(listOf(SheetIssue.RULE, SheetIssue.FORMULA), issues.map { it.issue })
        assertEquals("=B3/0", issues.last().raw)
        assertEquals("#ERROR", issues.last().displayed)
        assertTrue(findSheetIssues(table, rule, setOf(0, 3)).isEmpty())
        assertEquals("C3", findSheetIssues(table, null).single().location.address)
        assertEquals(before, table.encode())
    }

    @Test fun liveReviewOnlySumsVisibleNumbersAndNeverBuildsAFill() = runBlocking {
        val summary = table.reviewRange(1..3, 1..2, listOf(0, 1, 3), rule, withFill = false)
        assertEquals(1, summary.hiddenRows)
        assertEquals(4, summary.numeric)
        assertEquals("134", summary.sum)
        assertNull(summary.preview)
        assertNull(table.reviewRange(1..3, 1..2, table.rows.indices.toList(), rule, withFill = false).preview)
    }

    @Test fun previewBlocksUnchangedInvalidAndOversizedDraftsWithoutTruncatingOrMutating() {
        val before = table.encode()
        fun check(value: String) = checkSheetCell(table, HaloSheetCell(1, 1), value, rule)
        assertFalse(check("26").canSave)
        assertTrue(check("").canSave)
        assertEquals("30", check("=B3/2").calculation)
        assertTrue(check("=B3/2").canSave)
        assertEquals(SheetIssue.RULE, check("=B3+1").issue)
        assertEquals(SheetIssue.FORMULA, check("=B2").issue)
        assertFalse(check("=1/0").canSave)
        assertTrue(check("a".repeat(WorkspaceCsv.MAX_CELL_CHARS + 1)).limit)
        assertTrue(check("x\u0000").limit)
        assertTrue(check("x\uD800").limit)
        assertEquals(before, table.encode())
    }

    @Test fun advanceNeverCrossesFiltersEndOfSheetOrRaggedRows() {
        val selected = HaloSheetCell(1, 1)
        assertEquals(HaloSheetCell(2, 1), nextSheetEntry(table, selected, ""))
        assertNull(nextSheetEntry(table, selected, "train"))
        assertNull(nextSheetEntry(table, HaloSheetCell(3, 1), ""))
        assertNull(nextSheetEntry(WorkspaceCsv(table.rows.take(2) + listOf(listOf("End"))), selected, ""))
    }

    @Test fun formulaDefaultsRespectTheFilterAndNeverOverwriteAHeaderImplicitly() {
        val hidden = HaloSheetCell(1, 1)
        assertEquals(HaloSheetCell(3, 1), sheetFormulaTarget(hidden, listOf(0, 3), true, 4, 1))
        assertNull(sheetFormulaTarget(hidden, listOf(0), true, 4, 1))
        assertNull(sheetFormulaTarget(null, emptyList(), false, 4, 1))
        val selected = HaloSheetCell(0, 2)
        assertEquals(selected, sheetFormulaTarget(selected, listOf(0, 3), true, 4, 2))
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun hiddenInteriorRowsRequireExplicitFilterRemovalEvenWithVisibleEndpoints() {
        val selected = mutableListOf<String>()
        var open by mutableStateOf(false)
        compose.setContent {
            HostlessHaloTheme {
                SheetNavigator(table, 0, null, null, true, "train", true,
                    {}, { open = true }, {}, {}, {})
                if (open) SheetFinder(table, listOf(0, 1, 3), true, { open = false }, rule, { selected += it.address }) {
                    error("A range cannot open a single cell")
                }
            }
        }
        compose.onNodeWithContentDescription("Find a cell").performClick()
        compose.layoutSearchDialog()
        compose.onNode(hasSetTextAction()).performTextInput("c4:b2")
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.onNodeWithText("Visible rows only").performClick().assertIsOn()
        compose.onNodeWithText("Clear filter and select B2:C4").assertDoesNotExist()
        compose.onNodeWithText("Visible rows only").performClick()
        assertTrue(selected.isEmpty())
        compose.onNodeWithText("Clear filter and select B2:C4").performClick()
        assertEquals(listOf("B2:C4"), selected)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun issueReviewJumpsOnlyWhenAResultIsChosen() {
        val selected = mutableListOf<String>()
        var open by mutableStateOf(false)
        compose.setContent {
            HostlessHaloTheme {
                SheetNavigator(table, 0, null, null, true, "", true,
                    {}, { open = true }, {}, {}, {})
                if (open) SheetFinder(table, table.rows.indices.toList(), true, { open = false }, rule, null) {
                    selected += it.address
                }
            }
        }
        compose.onNodeWithContentDescription("Find a cell").performClick()
        compose.layoutSearchDialog()
        compose.onNodeWithText("Find formula and entry errors").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Formula error").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Value does not meet the column rule.").assertExists()
        assertTrue(selected.isEmpty())
        compose.onNodeWithText("Formula error").performClick()
        assertEquals(listOf("C3"), selected)
    }

    @Test fun holdingAnErrorCellStartsSelectionWithoutOpeningAnEditor() {
        var held = false
        compose.setContent {
            HostlessHaloTheme {
                SheetGridCell(HaloSheetCell(2, 2), "#ERROR", 120, numeric = false, active = false,
                    invalid = false, highlight = false, enabled = true, formulaError = true,
                    onStartRange = { held = true }) { error("Holding a cell must not start an edit") }
            }
        }
        compose.onNodeWithContentDescription("C3, #ERROR")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Formula error"))
            .performTouchInput { longClick() }
        assertTrue(held)
    }

    @Test fun originalValueCanBeRestoredAndAdvanceIsOptIn() {
        var ready by mutableStateOf(false)
        var draft by mutableStateOf("")
        var advance by mutableStateOf(false)
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.6f) {
                Column {
                    SheetDraftChanges("26", draft, ready) { draft = "26" }
                    SheetAdvanceChoice(HaloSheetCell(2, 1), advance, ready) { advance = it }
                }
            }
        }
        compose.onNodeWithText("Saving will clear this cell").assertIsDisplayed()
        compose.onNodeWithContentDescription("Restore original value").assertIsNotEnabled()
        compose.onNodeWithText("Edit B3 after saving").assertIsNotEnabled().assertIsOff()
        compose.runOnIdle { ready = true }
        compose.onNodeWithText("Edit B3 after saving").performClick().assertIsOn()
        compose.onNodeWithContentDescription("Restore original value").performClick()
        compose.onNodeWithText("Saving will clear this cell").assertDoesNotExist()
        compose.runOnIdle { assertEquals("26", draft) }
    }
}
