package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.workspace.HaloSheetCell
import com.halo.app.data.workspace.HaloSheetFormulas
import com.halo.app.data.workspace.WorkspaceCsv
import com.halo.app.data.workspace.WorkspaceTextFormat
import com.halo.app.data.workspace.sheetColumnName
import com.halo.app.ui.saveToolPreview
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
class SheetNavigationTest {
    @Test fun csvPickerAndImporterAgreeOnAndroidDownloadsAndFallbackTypes() {
        assertTrue("text/comma-separated-values" in WorkspaceTextFormat.csvPickerTypes)
        WorkspaceTextFormat.csvPickerTypes.forEach { type ->
            assertEquals(WorkspaceTextFormat.CSV, WorkspaceTextFormat.fromFile("Stock.CSV", type))
        }
        assertNull(WorkspaceTextFormat.fromFile("Stock.xls", "application/vnd.ms-excel"))
        assertFalse("application/octet-stream" in WorkspaceTextFormat.csvPickerTypes)
    }

    @get:Rule val compose = createComposeRule()
    private val table = WorkspaceCsv(listOf(
        listOf("Trip", "Cost", "People"),
        listOf("Train", "26", "2"),
        listOf("Lunch", "14", "2"),
        listOf("Total", "=SUM(B2:B3)"),
    ))

    @Test fun templatesProduceEditableCsvEvenWithQuotedOrLocalizedLabels() {
        SheetTemplate.entries.forEach { option ->
            val csv = WorkspaceCsv.parse(option.initialCsv { "Label,\"$it\"" })
            assertEquals(option.fields.map { "Label,\"$it\"" }, csv.rows.first())
            assertEquals(List(option.fields.size) { "" }, csv.rows.last())
            assertEquals(2, csv.rows.size)
        }
    }

    @Test fun gridSizingAndAppendRespectLimitsIncludingRaggedRows() {
        assertEquals(145, sheetColumnWidth(290, 2, false))
        assertEquals(96, sheetColumnWidth(290, 3, false))
        assertEquals(96, sheetColumnWidth(290, 4, false))
        assertEquals(145, sheetColumnWidth(290, 4, true))
        assertEquals(SheetCapacity(true, true), table.capacity())
        val ragged = WorkspaceCsv(List(200) { List(if (it == 0) 50 else 1) { "" } })
        assertEquals(SheetCapacity(true, false), ragged.capacity())
        val full = WorkspaceCsv(List(1000) { List(10) { "" } })
        assertEquals(SheetCapacity(false, false), full.capacity())
        assertFalse(WorkspaceCsv(listOf(List(64) { "" })).capacity().addColumn)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun templateSelectionDoesNotWriteAndHistoryReflectsAvailability() {
        val actions = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                Surface {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        var selected by remember { mutableStateOf(SheetTemplate.LIST) }
                        SheetTemplatePicker(selected, true) { selected = it }
                        SheetAppendControls(true, SheetCapacity(true, false), { actions += "add" }, { actions += "column" })
                        Row {
                            SheetHistoryActions(com.halo.app.data.workspace.WorkspaceTextDocuments.HistoryStatus(true, false),
                                true, { actions += "undo" }, { actions += "redo" })
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Inventory").performClick().assertIsSelected()
        compose.onNodeWithText("Simple list").assertIsNotSelected()
        compose.onNodeWithText("Item · Quantity · Price").assertIsDisplayed()
        assertTrue(actions.isEmpty())
        compose.saveToolPreview("sheet-setup")
        compose.onNodeWithText("Add a row").performClick()
        compose.onNodeWithText("Add column").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.onNodeWithContentDescription("Redo").assertIsNotEnabled()
        assertEquals(listOf("add", "undo"), actions)
    }

    @Test fun redoBringsBackTheFourthColumnAfterScrollWasClampedByUndo() {
        var columns by mutableIntStateOf(4)
        var selection by mutableStateOf(HaloSheetCell(0, 3))
        val reveals = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                val scroll = rememberScrollState()
                val density = androidx.compose.ui.platform.LocalDensity.current
                var target by remember { mutableStateOf<HaloSheetCell?>(null) }
                RevealRestoredCell(selection, 1, columns, listOf(0)) { target = it }
                LaunchedEffect(target) {
                    val cell = target ?: return@LaunchedEffect
                    scroll.scrollTo(with(density) { (cell.column * 96).dp.roundToPx() })
                    reveals += cell.address
                    target = null
                }
                Box(Modifier.width(326.dp)) {
                    SheetGridBand(columns, 0, scroll, { SheetAxisLabel("1", 38, false) }) {
                        SheetAxisLabel(sheetColumnName(it), 96, false)
                    }
                }
            }
        }
        compose.runOnIdle { columns = 3 }
        compose.onNodeWithText("D").assertDoesNotExist()
        compose.runOnIdle { columns = 4 }
        compose.onNodeWithText("D").assertIsDisplayed()
        compose.runOnIdle { columns = 3 }
        compose.runOnIdle { selection = HaloSheetCell(0, 1) }
        compose.runOnIdle { columns = 4 }
        compose.runOnIdle { assertEquals(listOf("D1"), reveals) }
    }

    @Test fun addressesUseSheetBoundsAndAllowRaggedRows() {
        assertEquals(HaloSheetCell(3, 2), sheetAddressTarget(table, " c4 "))
        for (invalid in listOf("A0", "D1", "C5", "B2:B3", "A-1", "26")) {
            assertNull(invalid, sheetAddressTarget(table, invalid))
        }
        val wide = WorkspaceCsv(listOf(List(64) { "" }))
        assertEquals(HaloSheetCell(0, 63), sheetAddressTarget(wide, "BL1"))
        assertNull(sheetAddressTarget(wide, "BM1"))
    }

    @Test fun searchMatchesRawAndCalculatedValuesWithoutModifyingCsv() = runBlocking {
        val before = table.encode()
        val result = findSheetCells(table, "40").single()
        assertEquals("B4", result.location.address)
        assertEquals("=SUM(B2:B3)", result.raw)
        assertEquals("40", result.displayed)
        assertEquals(result, findSheetCells(table, "sum").single())
        assertEquals("A2", findSheetCells(table, " TRAin ").single().location.address)
        assertTrue(findSheetCells(table, "missing").isEmpty())
        assertTrue(findSheetCells(table, "").isEmpty())
        assertEquals(before, table.encode())
    }

    @Test fun jumpOffsetsIncludeTheHeaderAndOnlyVisibleUnfrozenRows() {
        val visible = listOf(0, 1, 3, 7)
        assertEquals(1, sheetRowIndex(0, visible, 2))
        assertEquals(2, sheetRowIndex(3, visible, 2))
        assertEquals(3, sheetRowIndex(7, visible, 2))
        assertEquals(5, sheetRowIndex(7, visible, 0))
        assertNull(sheetRowIndex(2, visible, 2))
    }

    @Test fun visibleSearchSkipsHiddenRowsButUsesTheWholeSheetForCalculations() = runBlocking {
        assertTrue(findSheetCells(table, "train", setOf(0, 3)).isEmpty())
        assertEquals("B4", findSheetCells(table, "40", setOf(0, 3)).single().location.address)
        assertTrue(findSheetCells(table, "sum", setOf(0, 1)).isEmpty())
        assertEquals("C2", findSheetCells(table, "2", setOf(1)).last().location.address)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun narrowToolbarKeepsTheFormulaAboveTheActionsAndShowsTheCurrentColumn() {
        val columns = mutableListOf<Int>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.4f) {
                Box(Modifier.width(288.dp)) {
                    SheetNavigator(table, 1, HaloSheetCell(3, 1), null, true, "", true,
                        { columns += it }, {}, {}, {}, {})
                }
            }
        }
        val formula = compose.onNodeWithText("=SUM(B2:B3)").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val edit = compose.onNodeWithContentDescription("Edit B4").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(formula.bottom <= edit.top)
        compose.saveToolPreview("sheet-compact")
        compose.onNodeWithContentDescription("Choose a column").performClick()
        compose.onNodeWithText("B · Cost").assertIsSelected()
        compose.onNodeWithText("C · People").assertIsNotSelected().performClick()
        assertEquals(listOf(2), columns)
    }

    @Test fun gridExposesRuleViolationsAndKeepsTheCellAddress() {
        compose.setContent {
            HostlessHaloTheme {
                SheetGridCell(HaloSheetCell(1, 1), "26", 96, numeric = true, active = true,
                    invalid = true, highlight = true, enabled = false) {}
            }
        }
        compose.onNodeWithContentDescription("B2, 26").assertIsSelected().assertIsNotEnabled().assert(
            SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Error,
                "Value does not meet the column rule."))
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun navigationStripShowsFormulaAndWaitsForExplicitAction() {
        val actions = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                Surface {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val scroll = rememberScrollState()
                        val formulas = remember { HaloSheetFormulas(table) }
                        SheetNavigator(table, 1, HaloSheetCell(3, 1), null, true, "", true,
                            {}, { actions += "find" }, { actions += "edit" }, {}, {})
                        SheetGridBand(3, 1, scroll, { SheetAxisLabel("#", 38, false) }) {
                            SheetAxisLabel(sheetColumnName(it), 96, it == 1)
                        }
                        table.rows.indices.forEach { row ->
                            SheetGridBand(3, 1, scroll, { SheetAxisLabel((row + 1).toString(), 38, row == 3) }) { col ->
                                SheetGridCell(HaloSheetCell(row, col), formulas.display(row, col), 96,
                                    numeric = row > 0 && col > 0, active = row == 3 && col == 1,
                                    invalid = false, highlight = false, enabled = true) { actions += "cell" }
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("B4").assertIsDisplayed()
        compose.onNodeWithText("=SUM(B2:B3)").assertIsDisplayed()
        compose.onNodeWithContentDescription("B4, 40").assertIsSelected()
        compose.saveToolPreview("sheets")
        assertTrue(actions.isEmpty())
        // Material draws a 40 dp icon button inside the larger pointer target.
        compose.onNodeWithContentDescription("Edit B4").assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp).performClick()
        compose.onNodeWithContentDescription("Find a cell").assertTouchHeightIsEqualTo(48.dp).performClick()
        assertEquals(listOf("edit", "find"), actions)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun directJumpMakesFilterRemovalExplicit() {
        val jumps = mutableListOf<HaloSheetCell>()
        var open by mutableStateOf(false)
        compose.setContent {
            HostlessHaloTheme {
                SheetNavigator(table, 0, null, null, true, "train", true,
                    {}, { open = true }, {}, {}, {})
                if (open) SheetFinder(table, listOf(0, 1), true, { open = false }, { jumps += it; open = false })
            }
        }
        compose.onNodeWithContentDescription("Find a cell").performClick()
        compose.layoutSearchDialog()
        compose.onNode(hasSetTextAction()).performTextInput("b4")
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.onNodeWithText("Visible rows only").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("Clear filter and go to B4").assertDoesNotExist()
        compose.onNodeWithText("Visible rows only").performClick()
        assertTrue(jumps.isEmpty())
        compose.onNodeWithText("Clear filter and go to B4").assertIsDisplayed().performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(listOf(HaloSheetCell(3, 1)), jumps)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun keyboardGoSelectsAVisibleAddressWithoutOpeningTheEditor() {
        val jumps = mutableListOf<HaloSheetCell>()
        var open by mutableStateOf(false)
        compose.setContent {
            HostlessHaloTheme {
                SheetNavigator(table, 0, null, null, true, "train", true,
                    {}, { open = true }, { fail("A jump should only select the cell") }, {}, {})
                if (open) SheetFinder(table, listOf(0, 1), true, { open = false }) {
                    jumps += it
                    open = false
                }
            }
        }
        compose.onNodeWithContentDescription("Find a cell").performClick()
        compose.layoutSearchDialog()
        compose.onNode(hasSetTextAction()).performTextInput("b2")
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(listOf(HaloSheetCell(1, 1)), jumps)
    }

    @Test fun rangeControlsStayAccessibleAndRespectBusyState() {
        var enabled by mutableStateOf(false)
        var exited = false
        var cleared = false
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                SheetNavigator(table, 0, HaloSheetCell(1, 0), HaloSheetCell(3, 1), true, "train", enabled,
                    {}, {}, { error("Range selection cannot open edit") }, { cleared = true }, { exited = true })
            }
        }
        compose.onNodeWithText("A2:B4").assertExists()
        compose.onNodeWithContentDescription("Exit range selection").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Clear row filter").assertIsNotEnabled()
        compose.runOnIdle { enabled = true }
        compose.onNodeWithContentDescription("Clear row filter").performClick()
        compose.onNodeWithContentDescription("Exit range selection").performClick()
        assertTrue(exited && cleared)
    }
}
