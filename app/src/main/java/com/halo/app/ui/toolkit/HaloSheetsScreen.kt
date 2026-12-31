package com.halo.app.ui.toolkit

import com.halo.app.ui.workspace.WorkspaceAskHaloButton

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.halo.app.R
import com.halo.app.data.notebook.WorkspaceObjectType
import com.halo.app.data.notebook.WorkspaceObjectLifecycle
import com.halo.app.data.workspace.*
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.HaloInstrumentAction
import com.halo.app.ui.instruments.HaloInstrumentBar
import com.halo.app.ui.presence.BindShellPageActions
import com.halo.app.ui.presence.LocalShellHaloOrb
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.presence.ShellPageOwner
import com.halo.app.ui.theme.HaloViewMode
import com.halo.app.ui.theme.rememberVisualPreferences
import com.halo.app.ui.workspace.WorkspaceFileToolsViewModel
import com.halo.app.ui.zone6.Zone6ButtonSheet
import com.halo.app.ui.zone6.haloEditablePageTitle
import com.halo.app.ui.zone6.rememberZone6PageSetting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class SheetDialog { CREATE, SORT, ASK, APPEARANCE, FORMULA, ASK_FORMULA, FILTER, DUPLICATES, TABS, FILE, EXPLAIN, CHART, NUMBER_FORMAT, FREEZE, COLOR_RULE, ENTRY_RULE, FIND, REVIEW, PIVOT, SERIES, SHARES, SPLIT, RANGES, CHECKS }
private data class SelectedCell(val revision: Long, val row: Int, val column: Int)
private data class AxisReview(val rows: IntRange, val columns: IntRange)

/** Attach the canonical CSV note. A filtered grid is a view, never an implicit smaller source. */
@Composable
private fun AskAboutSavedSheet(document: WorkspaceTextDocument, enabled: Boolean) {
    val projection = remember(document) {
        com.halo.app.data.notebook.NotebookDocumentCodec.serialize(document.document.blocks)
    }
    WorkspaceAskHaloButton(document.document.title, projection, stringResource(R.string.ask_more_sheet),
        enabled = enabled && document.text.isNotBlank(), existingId = document.id,
        expectedVersion = document.revision.toString(), notice = stringResource(R.string.ask_more_sheet_scope),
        checkSaved = {
            val latest = ManualDependencyGraph.workspaceTextDocuments.current(document.id, document.revision)
            latest.format == WorkspaceTextFormat.CSV && latest.text == document.text &&
                latest.document.title == document.document.title
        })
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun HaloSheetsRoute(savedState: SavedStateHandle, objectId: String?, sourceVersion: String?,
    open: (String) -> Unit, onBack: () -> Unit) {
    val model: WorkspaceFileToolsViewModel = viewModel(factory = WorkspaceFileToolsViewModel.Factory(
        ManualDependencyGraph.workspaceFileTools, null, savedState))
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(objectId, sourceVersion) {
        val id = objectId ?: return@LaunchedEffect
        val version = sourceVersion ?: return@LaunchedEffect
        if (savedState.get<Boolean>("sheets_handoff_claimed") == true) return@LaunchedEffect
        try {
            val source = ManualDependencyGraph.workspaceContinuity.current(id, version)
            check(WorkspaceDestination.SHEETS in source.destinations)
            savedState["sheets_handoff_claimed"] = true
            model.open(id)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { model.reportError() }
    }
    val objects by model.objects.collectAsStateWithLifecycle()
    val files by model.files.collectAsStateWithLifecycle()
    val sheetIds by model.sheetIds.collectAsStateWithLifecycle()
    val library by model.libraryStatus.collectAsStateWithLifecycle()
    val sheets = remember(objects, sheetIds) {
        objects.filter { it.type == WorkspaceObjectType.NOTE && it.lifecycle == WorkspaceObjectLifecycle.ACTIVE &&
            it.id.value in sheetIds }
    }
    val sourceFiles = remember(objects, files) {
        val active = objects.filter { it.type == WorkspaceObjectType.FILE && it.lifecycle == WorkspaceObjectLifecycle.ACTIVE }
            .mapTo(HashSet()) { it.id }
        files.filter { it.objectId in active && WorkspaceTextFormat.fromFile(it.displayName, it.mimeType) == WorkspaceTextFormat.CSV }
    }
    val document = state.text?.takeIf { it.format == WorkspaceTextFormat.CSV }
    val table = remember(document?.text) {
        try { document?.let { WorkspaceCsv.parse(it.text) } }
        catch (_: IllegalArgumentException) { null }
    }
    val capacity = remember(table) { table?.capacity() ?: SheetCapacity(false, false) }
    val formulaGrid = remember(table) { table?.let(::HaloSheetFormulas) }
    val scope = rememberCoroutineScope()
    val setting = rememberZone6PageSetting("sheets.headers.v1")
    val freezeSetting = rememberZone6PageSetting("sheets.freeze.v1.${document?.id.orEmpty()}")
    val colorSetting = rememberZone6PageSetting("sheets.colour.v1.${document?.id.orEmpty()}")
    val numberSetting = rememberZone6PageSetting("sheets.number.v1.${document?.id.orEmpty()}")
    val frozenRows = freezeSetting.value?.substringBefore('/')?.toIntOrNull()?.coerceIn(0, 5) ?: 0
    val frozenColumns = freezeSetting.value?.substringAfter('/')?.toIntOrNull()?.coerceIn(0, 3) ?: 0
    val colorRule = remember(colorSetting.value) { HaloSheetColorRule.decode(colorSetting.value) }
    val numberFields = remember(numberSetting.value) { numberSetting.value.orEmpty().split('/') }
    val context = androidx.compose.ui.platform.LocalContext.current
    val tabs: SheetTabs = viewModel()
    val resume = remember(document?.id) {
        document?.takeUnless { it.id == objectId && savedState.contains("report.cells") }?.let {
            tabs.restore(it.id, it.revision)
        }
    }
    var scanned by remember(document?.id) { mutableStateOf<ScanSheetSource?>(null) }
    var scanHeader by remember(document?.id) { mutableStateOf(resume?.header) }
    val header = scanHeader ?: scanned?.header ?: (setting.value != "false")
    val shell = LocalShellHaloOrb.current
    val easy = rememberVisualPreferences().viewMode == HaloViewMode.EASY
    var dialog by remember { mutableStateOf<SheetDialog?>(null) }
    val noteDraft = model.rangeNote.value
    var cell by remember(document?.id) { mutableStateOf<SelectedCell?>(null) }
    var activeCell by remember(document?.id) { mutableStateOf(resume?.cell) }
    var rangeAnchor by remember(document?.id, document?.revision) { mutableStateOf(resume?.takeIf { it.revision == document?.revision }?.anchor) }
    var rangeMode by remember(document?.id, document?.revision) { mutableStateOf(resume?.revision == document?.revision && resume?.selecting == true) }
    var showFormulas by remember(document?.id) { mutableStateOf(resume?.formulas == true) }
    var visibleFilter by remember(document?.id) { mutableStateOf(resume?.filter.orEmpty()) }
    val numberFormat = HaloSheetNumberFormat.entries.firstOrNull { it.name == numberFields.getOrNull(0) } ?: HaloSheetNumberFormat.RAW
    val formatDecimals = numberFields.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 6) ?: 2
    val formattedColumn = numberFields.getOrNull(2)?.toIntOrNull() ?: -1
    var column by remember(document?.id) { mutableIntStateOf(resume?.column ?: 0) }
    var rowFilter by rememberSaveable(document?.id) { mutableStateOf("") }
    var operation by rememberSaveable(document?.id) { mutableStateOf<SheetCalculation?>(null) }
    var savedError by remember { mutableStateOf(false) }
    var entryRule by remember(document?.id) { mutableStateOf(document?.id?.let(model.tools.text::sheetEntryRule)) }
    val scroll = key(document?.id) { rememberScrollState() }
    val vertical = key(document?.id) { rememberLazyListState() }
    val sheetWidthDp = (LocalConfiguration.current.screenWidthDp - 32).coerceAtLeast(120)
    val columnCount = table?.rows?.maxOf { it.size } ?: 0
    val activeColumn = column.coerceIn(0, (columnCount - 1).coerceAtLeast(0))
    val pinnedColumns = frozenColumns.coerceAtMost(columnCount)
    val density = LocalDensity.current
    val rowNumberWidth = (38 * density.fontScale).toInt().coerceIn(48, 72)
    val defaultWidth = sheetColumnWidth(sheetWidthDp - rowNumberWidth, columnCount, easy)
    fun widthOf(col: Int) = if (col < pinnedColumns)
        minOf(defaultWidth, ((sheetWidthDp - rowNumberWidth) / (pinnedColumns + if (columnCount > pinnedColumns) 1 else 0)).coerceAtLeast(32))
        else defaultWidth
    val visibleRows = remember(table, header, frozenRows, visibleFilter) {
        table?.rows?.indices?.filter { row ->
            row < frozenRows || (header && row == 0) || visibleFilter.isBlank() || (0 until columnCount).any { col ->
                formulaGrid?.display(row, col).orEmpty().contains(visibleFilter, ignoreCase = true)
            }
        }.orEmpty()
    }
    var headingHeight by remember(document?.id) { mutableIntStateOf(0) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    val stickHeadings = viewportHeight == 0 || headingHeight < viewportHeight * .65f
    var jump by remember(document?.id) { mutableStateOf(resume?.cell) }
    var photoUnavailable by remember(document?.id) { mutableStateOf(false) }
    var restored by remember(document?.id) { mutableStateOf(resume != null) }
    LaunchedEffect(document?.id) {
        val source = document ?: return@LaunchedEffect
        val info = try { model.tools.text.scanOrigin(source.id) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null } ?: return@LaunchedEffect
        scanned = info
        if (restored || source.revision != info.revision || info.column !in 0 until columnCount ||
            activeCell != null || savedState.contains("report.cells") || table == null) return@LaunchedEffect
        restored = true
        column = info.column
        val first = if (info.header) 1 else 0
        if (table.rows.size - first in 1..SheetChartSelection.MAX_ROWS) {
            rangeAnchor = HaloSheetCell(first, info.column)
            activeCell = HaloSheetCell(table.rows.lastIndex, info.column)
            rangeMode = true
        }
    }
    LaunchedEffect(document?.id, document?.revision) {
        if (document == null || document.id != objectId || table == null) return@LaunchedEffect
        val target = savedState.remove<LongArray>("report.cells") ?: return@LaunchedEffect
        if (target.size != 4 || target[0] != document.revision) return@LaunchedEffect
        val col = target[1].toInt()
        val first = target[2].toInt()
        val last = target[3].toInt()
        if (col !in 0 until columnCount || first !in table.rows.indices || last !in first until table.rows.size ||
            last - first >= SheetChartSelection.MAX_ROWS || (first..last).any { it !in visibleRows }) return@LaunchedEffect
        column = col
        rangeAnchor = HaloSheetCell(first, col)
        activeCell = HaloSheetCell(last, col)
        rangeMode = true
        jump = rangeAnchor
    }
    key(document?.id) {
        RevealRestoredCell(activeCell, table?.rows?.size ?: 0, columnCount, visibleRows) { jump = it }
    }
    suspend fun revealColumn(col: Int) {
        if (col < pinnedColumns) return
        val offset = (col - pinnedColumns).coerceAtLeast(0) * with(density) { defaultWidth.dp.roundToPx() }
        scroll.scrollTo(offset)
    }
    LaunchedEffect(jump, visibleRows, headingHeight, stickHeadings) {
        val target = jump ?: return@LaunchedEffect
        val index = sheetRowIndex(target.row, visibleRows, frozenRows)
        if (index == null || target.column !in 0 until columnCount) {
            jump = null
            return@LaunchedEffect
        }
        if (headingHeight == 0) {
            vertical.scrollToItem(1)
            return@LaunchedEffect
        }
        vertical.scrollToItem(index, if (index > 1 && stickHeadings) -headingHeight else 0)
        revealColumn(target.column)
        jump = null
    }
    val cursor = activeCell?.takeIf { it.row in visibleRows && it.column in 0 until columnCount }
    val anchor = rangeAnchor?.takeIf { it.row in visibleRows && it.column in 0 until columnCount }
    val selectedRows = if (cursor != null && anchor != null) minOf(cursor.row, anchor.row)..maxOf(cursor.row, anchor.row) else IntRange.EMPTY
    val selectedColumns = if (cursor != null && anchor != null) minOf(cursor.column, anchor.column)..maxOf(cursor.column, anchor.column) else IntRange.EMPTY
    fun stopRange() {
        rangeMode = false
        rangeAnchor = null
    }
    val dataRows = remember(visibleRows, header) { sheetDataRows(visibleRows, header) }
    // Reviewing a heading must not move the cursor or replace a range the user was adjusting.
    var axis by remember(document?.id) { mutableStateOf<AxisReview?>(null) }
    val reviewRows = axis?.rows ?: selectedRows
    val reviewColumns = axis?.columns ?: selectedColumns
    fun reviewAxis(rows: IntRange, columns: IntRange) {
        if (state.busy || rows.isEmpty() || columns.isEmpty()) return
        axis = AxisReview(rows, columns)
        dialog = SheetDialog.REVIEW
    }
    fun closeReview() {
        axis = null
        dialog = null
    }
    fun reviewNote(rows: IntRange, columns: IntRange) {
        if (state.busy || document == null || rows.isEmpty() || columns.isEmpty() || noteDraft != null) return
        val chosen = visibleRows.filter { it in rows }
        if (chosen.isEmpty()) return
        try {
            val lease = HaloRecordAuthority.current(ManualDependencyGraph.haloPause)
            lease.verify(context, ManualDependencyGraph.haloPause)
            model.rangeNote.value = SheetNoteDraft(document, chosen, columns, rows.count() - chosen.size,
                header && chosen.first() == 0, showFormulas, lease)
            closeReview()
        } catch (_: Exception) { model.reportError() }
    }
    fun toggleRange() {
        if (rangeMode) stopRange() else {
            rangeMode = true
            rangeAnchor = cursor
        }
    }
    val formulaTarget = sheetFormulaTarget(cursor, visibleRows, header, table?.rows?.size ?: 0, activeColumn)
    fun openFormula(next: SheetDialog) {
        if (document == null || table == null || state.busy) return
        val target = formulaTarget ?: return
        activeCell = target
        cell = SelectedCell(document.revision, target.row, target.column)
        dialog = next
    }
    val selectedData = if (reviewRows.isEmpty()) null else visibleRows.filter { it in reviewRows && (!header || it != 0) }.toSet()
    val analysisColumn = if (reviewColumns.isEmpty()) activeColumn else reviewColumns.last
    val answer = remember(table, analysisColumn, header, operation, rowFilter, selectedData) {
        if (table != null && operation != null) table.calculate(analysisColumn, header, requireNotNull(operation), rowFilter, displayed = true, selected = selectedData)
        else null
    }

    val openCreate = { dialog = SheetDialog.CREATE }
    val openCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.importCsv(uri)
    }
    val chooseCsv = {
        openCsv.launch(WorkspaceTextFormat.csvPickerTypes.toTypedArray())
    }
    var libraryQuery by rememberSaveable { mutableStateOf("") }
    val matchingSheets = remember(sheets, libraryQuery) {
        sheets.filter { matchesTableTitle(it.title, libraryQuery) }
    }
    val matchingFiles = remember(sourceFiles, libraryQuery) {
        sourceFiles.filter { matchesTableTitle(it.displayName, libraryQuery) }
    }
    fun append(command: WorkspaceCsvCommand, target: HaloSheetCell) {
        if (document == null || state.busy) return
        model.editCsv(document.id, document.revision, command) {
            // Reveal only a committed edit. Failed writes leave the view and selection alone.
            visibleFilter = ""
            rangeMode = false
            rangeAnchor = null
            activeCell = target
            column = target.column
            jump = target
        }
    }
    val addRow = { append(WorkspaceCsvCommand.AddRow, HaloSheetCell(table?.rows?.size ?: 0, activeColumn)) }
    val addColumn = { append(WorkspaceCsvCommand.InsertColumn(columnCount), HaloSheetCell(0, columnCount)) }
    val goBack = {
        if (document == null || document.id == objectId) onBack() else model.closeSelection()
    }
    val toolbar = buildList {
        if (document == null || table == null) add(ShellPageAction("page.sheets.create", stringResource(R.string.sheets_create),
            HaloGlyph.FILE, !state.busy, openCreate))
        else {
            add(ShellPageAction("page.sheets.add", stringResource(R.string.sheets_add_row), HaloGlyph.FILE,
                !state.busy && capacity.addRow, addRow))
            add(ShellPageAction("page.sheets.sum", stringResource(R.string.sheets_total), HaloGlyph.ACTION) {
                rowFilter = ""; operation = SheetCalculation.TOTAL
            })
            add(ShellPageAction("page.sheets.find", uiText("Find"), HaloGlyph.SEARCH, !state.busy) {
                dialog = SheetDialog.FIND
            })
            add(ShellPageAction("page.sheets.sort", stringResource(R.string.sheets_sort), HaloGlyph.TOOL, !state.busy) {
                dialog = SheetDialog.SORT
            })
            add(ShellPageAction("page.sheets.ask", stringResource(R.string.sheets_ask), HaloGlyph.QUESTION) {
                dialog = SheetDialog.ASK
            })
        }
        add(ShellPageAction("page.sheets.appearance", stringResource(R.string.coach_edit_page), HaloGlyph.SETTINGS) {
            savedError = false; dialog = SheetDialog.APPEARANCE
        })
        add(ShellPageAction("page.sheets.back", stringResource(R.string.sheets_back), HaloGlyph.PREVIOUS, !state.busy, goBack))
    }
    BindShellPageActions(ShellPageOwner("sheets", objectId = document?.id,
        selectionIds = if (document == null || reviewColumns.isEmpty() || selectedData == null) emptyList()
            else if (reviewColumns.first != reviewColumns.last) listOf("multi")
            else selectedData.map { HaloSheetCell(it, analysisColumn).address },
        sourceIdentity = document?.let { "${it.id}:${it.revision}" },
        canonicalSourceVersion = document?.revision?.toString(), activeToolId = "sheets",
        canonicalToolIds = listOf("halo_text_create", "halo_text_import", "halo_text_get", "halo_text_edit", "halo_sheets_analyze", "halo_sheets_chart", "halo_sheets_save_report", "halo_sheets_report_status", "halo_sheets_note_preview", "halo_sheets_note_save", "halo_sheets_delete"),
        helpDescription = stringResource(R.string.sheets_help), guidanceBlocked = state.busy || dialog != null || cell != null || noteDraft != null), toolbar)
    BackHandler(enabled = document != null && dialog == null && cell == null && noteDraft == null) {
        if (!state.busy) { if (rangeMode) stopRange() else goBack() }
    }

    val canSwitch = !state.busy && dialog == null && cell == null && noteDraft == null
    if (document != null && table != null) SideEffect {
        tabs.keep(document.id, SheetTab(document.revision, activeColumn, cursor, anchor, rangeMode,
            showFormulas, visibleFilter, scanHeader))
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)
        .sheetTabKeys(canSwitch && document != null, { dialog = SheetDialog.TABS }) {
            val previous = tabs.recent().firstOrNull { id -> id != document?.id && sheets.any { it.id.value == id } }
            if (previous != null) model.open(previous) else dialog = SheetDialog.TABS
        }) {
        if (document != null && table != null) {
            SheetNavigator(table, activeColumn, cursor, anchor, header, visibleFilter, !state.busy,
                onChoose = { index ->
                    column = index
                    activeCell = cursor?.copy(column = index)
                    rangeAnchor = null
                    rangeMode = false
                    scope.launch { revealColumn(index) }
                },
                onFind = { dialog = SheetDialog.FIND },
                onEdit = { cursor?.let { cell = SelectedCell(document.revision, it.row, it.column) } },
                onClearFilter = { visibleFilter = "" },
                onExitRange = { stopRange() }, selecting = rangeMode, onReview = { dialog = SheetDialog.REVIEW },
                visibleRows = visibleRows) {
                SheetQuickActions(!state.busy, capacity, state.textHistory, { toggleRange() },
                    { openFormula(SheetDialog.FORMULA) }, addRow, addColumn,
                    { model.undoText(document) }, { model.redoText(document) }, formulaEnabled = formulaTarget != null)
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewportHeight = it.height }, state = vertical,
            verticalArrangement = Arrangement.spacedBy(if (table == null) 12.dp else 2.dp), contentPadding = PaddingValues(vertical = 14.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(document?.document?.title ?: stringResource(R.string.toolkit_sheets),
                        modifier = Modifier.weight(1f).haloEditablePageTitle().semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (document != null && table != null) SheetHistoryActions(state.textHistory, !state.busy,
                        undo = { model.undoText(document) }, redo = { model.redoText(document) })
                }
                if (document != null && table == null) Text(stringResource(R.string.sheet_invalid_csv),
                    color = MaterialTheme.colorScheme.error)
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.error) Text(stringResource(R.string.file52_error), color = MaterialTheme.colorScheme.error)
                if (document != null && table != null) {
                    key(document.id) { SheetTabStrip(document.id, sheets, tabs, canSwitch, { dialog = SheetDialog.TABS }, { model.open(it) }) }
                    val ready = !state.busy
                    if (scanned != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            if (scanned?.original != null) TextButton({
                                scope.launch {
                                    try {
                                        val family = requireAdultToolkit(context)
                                        val photo = model.tools.text.scanPhoto(document.id, document.revision)
                                        requireAdultToolkit(context, family)
                                        open("notebook/note/${android.net.Uri.encode(photo)}")
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (_: Exception) { photoUnavailable = true }
                                }
                            }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = ready) { Text(stringResource(R.string.flow_photo)) }
                            Button({ dialog = SheetDialog.CHART }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = ready) {
                                Text(stringResource(R.string.flow_chart, sheetColumnName(analysisColumn)))
                            }
                        }
                        if (photoUnavailable) Text(stringResource(R.string.flow_scan_failed))
                    }
                    val hasData = table.rows.size > (if (header) 1 else 0)
                    val totalFirst = if (header) 2 else 1
                    val totalColumn = sheetColumnName(activeColumn)
                    val totalFormula = "=SUM($totalColumn$totalFirst:$totalColumn${table.rows.size})"
                    val previousTotal = "=SUM($totalColumn$totalFirst:$totalColumn${table.rows.size - 1})"
                    val alreadyTotalled = table.rows.lastOrNull()?.getOrNull(activeColumn) == previousTotal
                    val useRange = rangeMode && !selectedRows.isEmpty() && !selectedColumns.isEmpty() &&
                        selectedRows.first >= 0 && selectedRows.last < table.rows.size &&
                        selectedColumns.first >= 0 && selectedColumns.last < columnCount
                    HaloInstrumentBar("sheets", mapOf(
                        "sheets.cell_select_range" to HaloInstrumentAction({ toggleRange() }, ready, selected = rangeMode),
                        "sheets.range_to_note" to HaloInstrumentAction({
                            reviewNote(selectedRows, selectedColumns)
                        }, ready && useRange, working = state.busy,
                            unavailableReason = R.string.editor_sheet_need_range.takeIf { ready }),
                        "sheets.formula_bar" to HaloInstrumentAction({ openFormula(SheetDialog.FORMULA) }, ready && formulaTarget != null,
                            unavailableReason = R.string.editor_sheet_need_cell.takeIf { ready }),
                        "sheets.ask_in_words" to HaloInstrumentAction({ openFormula(SheetDialog.ASK_FORMULA) }, ready && hasData && formulaTarget != null,
                            unavailableReason = R.string.editor_sheet_need_cell.takeIf { ready }),
                        "sheets.fill_down_series" to HaloInstrumentAction({
                            dialog = SheetDialog.REVIEW
                        }, ready && selectedRows.first < selectedRows.last, working = state.busy,
                            unavailableReason = R.string.editor_sheet_need_range.takeIf { ready }),
                        "sheets.number_format" to HaloInstrumentAction({ dialog = SheetDialog.NUMBER_FORMAT }, ready),
                        "sheets.sort" to HaloInstrumentAction({ dialog = SheetDialog.SORT }, ready && hasData,
                            unavailableReason = R.string.editor_sheet_need_rows.takeIf { ready }),
                        "sheets.filter" to HaloInstrumentAction({ dialog = SheetDialog.FILTER }, ready && hasData, selected = visibleFilter.isNotBlank(),
                            unavailableReason = R.string.editor_sheet_need_rows.takeIf { ready }),
                        "sheets.colour_rules" to HaloInstrumentAction({ dialog = SheetDialog.COLOR_RULE }, ready && hasData, selected = colorRule != null,
                            unavailableReason = R.string.editor_sheet_need_rows.takeIf { ready }),
                        "sheets.pivot_table" to HaloInstrumentAction({ dialog = SheetDialog.PIVOT }, ready && hasData && columnCount > 1,
                            unavailableReason = R.string.editor_sheet_need_two.takeIf { ready }),
                        "sheets.sparklines" to HaloInstrumentAction({ dialog = SheetDialog.SERIES }, ready && hasData,
                            unavailableReason = R.string.editor_sheet_need_rows.takeIf { ready }),
                        "sheets.who_owes_whom" to HaloInstrumentAction({ dialog = SheetDialog.SHARES }, ready && hasData && columnCount > 1,
                            unavailableReason = R.string.editor_sheet_need_two.takeIf { ready }),
                        "sheets.split_text" to HaloInstrumentAction({ dialog = SheetDialog.SPLIT }, ready && columnCount < WorkspaceCsv.MAX_COLUMNS - 1,
                            unavailableReason = R.string.editor_sheet_need_space.takeIf { ready }),
                        "sheets.named_ranges" to HaloInstrumentAction({ dialog = SheetDialog.RANGES }, ready),
                        "sheets.show_formula" to HaloInstrumentAction({ showFormulas = !showFormulas }, ready, selected = showFormulas),
                        "sheets.data_checks" to HaloInstrumentAction({ dialog = SheetDialog.CHECKS }, ready && hasData,
                            unavailableReason = R.string.editor_sheet_need_rows.takeIf { ready }),
                        "sheets.conditional_colours" to HaloInstrumentAction({ dialog = SheetDialog.COLOR_RULE }, ready && hasData, selected = colorRule != null,
                            unavailableReason = R.string.editor_sheet_need_rows.takeIf { ready }),
                        "sheets.freeze_panes" to HaloInstrumentAction({ dialog = SheetDialog.FREEZE }, ready, selected = frozenRows > 0 || frozenColumns > 0),
                        "sheets.ask_the_table" to HaloInstrumentAction({ dialog = SheetDialog.ASK }, ready && hasData,
                            unavailableReason = R.string.editor_sheet_need_rows.takeIf { ready }),
                        "sheets.charts" to HaloInstrumentAction({ dialog = SheetDialog.CHART }, ready && hasData,
                            unavailableReason = R.string.editor_sheet_need_rows.takeIf { ready }),
                        "sheets.freeze_rows_columns" to HaloInstrumentAction({ dialog = SheetDialog.FREEZE }, ready, selected = frozenRows > 0 || frozenColumns > 0),
                        "sheets.add_up_button" to HaloInstrumentAction({
                            append(WorkspaceCsvCommand.AddTotal(activeColumn, totalFormula), HaloSheetCell(table.rows.size, activeColumn))
                        }, ready && hasData && !alreadyTotalled && capacity.addRow, working = state.busy,
                            unavailableReason = when {
                                !hasData -> R.string.editor_sheet_need_rows
                                alreadyTotalled -> R.string.editor_sheet_totalled
                                !capacity.addRow -> R.string.editor_sheet_need_room
                                else -> null
                            }),
                        "sheets.explain_this_sheet" to HaloInstrumentAction({ dialog = SheetDialog.EXPLAIN }, ready),
                        "sheets.check_entries" to HaloInstrumentAction({ dialog = SheetDialog.ENTRY_RULE }, ready && hasData, selected = entryRule != null,
                            unavailableReason = R.string.editor_sheet_need_rows.takeIf { ready }),
                        "sheets.remove_duplicates" to HaloInstrumentAction({ dialog = SheetDialog.DUPLICATES }, ready && table.rows.size > (if (header) 2 else 1),
                            unavailableReason = R.string.editor_sheet_need_pair.takeIf { ready }),
                        "sheets.sheet_tabs" to HaloInstrumentAction({ dialog = SheetDialog.TABS }, ready),
                        "sheets.import_export" to HaloInstrumentAction({ dialog = SheetDialog.FILE }, ready),
                    ), primary = "sheets.add_up_button", selectionOnly = useRange || visibleFilter.isNotBlank(),
                        textSource = if (!ready || !hasData || rangeMode && !useRange || dataRows.isEmpty()) null else ({
                            if (!useRange && visibleFilter.isBlank()) document.text else sheetToolText(
                                table, visibleRows, if (useRange) selectedRows else table.rows.indices,
                                if (useRange) selectedColumns else 0 until columnCount)
                        }))
                } else SheetStartActions(state.busy, openCreate, chooseCsv)
                state.output?.let { saved -> Text(uiText("Saved a copy of %1\$s in Workspace.", saved.displayName)) }
                if (!shell) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    toolbar.filter { it.id != "page.sheets.create" && (!easy || it.id.substringAfterLast('.') in setOf("add","sum","sort","ask")) }
                        .forEach { TextButton(it.onInvoke, enabled = it.enabled) { Text(it.title) } }
                }
            }
            if (table == null || document == null) {
                item("daily-expenses") {
                    com.halo.app.cross.DailyBookButton(com.halo.app.cross.BookKind.EXPENSE) { title, csv ->
                        model.create(title, WorkspaceTextFormat.CSV, csv)
                    }
                }
                item("calculation-sheet") {
                    if (!state.busy) com.halo.app.cross.ScenarioButton(toSheet = { title,csv ->
                        model.create(title,WorkspaceTextFormat.CSV,csv)
                    })
                }
                item("sheet-library") {
                    if (library.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (library.failed) {
                        Text(stringResource(R.string.file52_error), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = model::retryLibrary, enabled = !library.refreshing) { Text(uiText("Try again")) }
                    }
                    if (sheets.isEmpty() && sourceFiles.isEmpty() && libraryQuery.isEmpty()) {
                        if (!library.refreshing && !library.failed) Text(stringResource(R.string.sheets_help))
                    } else {
                        InstrumentLibrarySearch(libraryQuery, { libraryQuery = it }, R.string.instrument_sheet_find,
                            if (matchingSheets.isEmpty() && matchingFiles.isEmpty()) R.string.instrument_sheet_none else null)
                    }
                }
                if (matchingSheets.isNotEmpty()) item {
                    Text(stringResource(R.string.instrument_tables), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                }
                itemsIndexed(matchingSheets, key = { _, sheet -> sheet.id.value }) { _, sheet ->
                    OutlinedButton({ model.open(sheet.id.value) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(sheet.title.ifBlank { uiText("Untitled sheet") })
                    }
                }
                if (matchingFiles.isNotEmpty()) item {
                    Text(stringResource(R.string.instrument_files), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                }
                itemsIndexed(matchingFiles, key = { _, file -> "file:" + file.objectId.value }) { _, file ->
                    val available = file.version != null && file.availability in setOf(
                        WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL)
                    TextButton({ model.importText(file) }, enabled = !state.busy && available,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (available) stringResource(R.string.sheets_open_copy, file.displayName)
                            else file.displayName + " · " + stringResource(R.string.file_flow_relink))
                    }
                }
            } else {
                val colorMatches = colorRule?.let { rule ->
                    val values = table.rows.indices.filterNot { header && it == 0 }.associateWith { formulaGrid?.display(it, rule.column).orEmpty() }
                    rule.matches(values)
                }.orEmpty()
                @Composable fun SheetRow(index: Int) {
                    @Composable fun Cell(col: Int) {
                        val location = HaloSheetCell(index, col)
                        val selected = cursor == location || index in selectedRows && col in selectedColumns
                        val calculated = formulaGrid?.display(index, col).orEmpty()
                        val source = table.rows[index].getOrNull(col).orEmpty()
                        val value = if (showFormulas && source.startsWith('=')) source else if (col == formattedColumn)
                            formatHaloSheetNumber(calculated, numberFormat, formatDecimals) else calculated
                        val issue = sheetIssue(table.rows[index].getOrNull(col).orEmpty(), calculated, location, entryRule)
                        SheetGridCell(location, value, widthOf(col), sheetNumber(calculated) != null, selected,
                            invalid = issue == SheetIssue.RULE, formulaError = issue == SheetIssue.FORMULA,
                            highlight = colorRule?.column == col && index in colorMatches,
                            enabled = !state.busy, onStartRange = {
                                rangeMode = true
                                rangeAnchor = location
                                activeCell = location
                                column = col
                            }) {
                            activeCell = location
                            column = col
                            if (rangeMode) {
                                if (anchor == null) rangeAnchor = location
                            } else cell = SelectedCell(document.revision, index, col)
                        }
                    }
                    Box(Modifier.fillMaxWidth()
                        .background(if (index in answer?.matchingRows.orEmpty()) MaterialTheme.colorScheme.secondaryContainer
                            else if (index == 0 && header || index < frozenRows) MaterialTheme.colorScheme.surfaceContainerHigh
                            else MaterialTheme.colorScheme.surface)) {
                        SheetGridBand(columnCount, pinnedColumns, scroll, leading = {
                            SheetAxisLabel((index + 1).toString(), rowNumberWidth,
                                cursor?.row == index || index in reviewRows,
                                stringResource(R.string.sheet_axis_row, index + 1), !state.busy) {
                                reviewAxis(index..index, 0 until columnCount)
                            }
                        }) { Cell(it) }
                    }
                }
                @Composable fun Headings() {
                    Column(Modifier.onSizeChanged { headingHeight = it.height }.background(MaterialTheme.colorScheme.surface)) {
                        SheetGridBand(columnCount, pinnedColumns, scroll, leading = {
                            SheetAxisLabel("#", rowNumberWidth, false, stringResource(R.string.sheet_axis_all),
                                !state.busy && !dataRows.isEmpty()) {
                                reviewAxis(dataRows, 0 until columnCount)
                            }
                        }) { col ->
                            val label = sheetColumnName(col)
                            SheetAxisLabel(label, widthOf(col), col == activeColumn || col in reviewColumns,
                                stringResource(R.string.sheet_axis_column, label), !state.busy && !dataRows.isEmpty()) {
                                reviewAxis(dataRows, col..col)
                            }
                        }
                        visibleRows.filter { it < frozenRows }.forEach { SheetRow(it) }
                    }
                }
                if (stickHeadings) stickyHeader(key = "sheet-frozen-rows") { Headings() }
                else item(key = "sheet-frozen-rows") { Headings() }
                itemsIndexed(visibleRows.filter { it >= frozenRows }, key = { _, row -> row }) { _, index -> SheetRow(index) }
                item("sheet-append") {
                    SheetAppendControls(!state.busy, capacity, addRow, addColumn)
                }
                if (answer != null) item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val value = answer.value?.stripTrailingZeros()?.toPlainString()
                            Text(if (value == null) stringResource(R.string.sheets_no_numbers) else stringResource(
                                when (answer.operation) {
                                    SheetCalculation.TOTAL -> R.string.sheets_together
                                    SheetCalculation.AVERAGE -> R.string.sheet_axis_average
                                    SheetCalculation.HIGHEST -> R.string.sheets_highest_answer
                                    SheetCalculation.LOWEST -> R.string.sheets_lowest_answer
                                }, value), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.sheets_count, answer.numbers.size))
                            if (answer.skipped.isNotEmpty()) {
                                val reasons = mapOf("EMPTY" to stringResource(R.string.astra_skip_empty),
                                    "TEXT" to stringResource(R.string.astra_skip_text),
                                    "PRECISION" to stringResource(R.string.astra_skip_range),
                                    "#ERROR" to stringResource(R.string.astra_skip_error))
                                Text(stringResource(R.string.astra_skipped, answer.skipped.entries.groupBy { it.value }
                                    .entries.joinToString { group -> reasons[group.key].orEmpty() + " · " +
                                        group.value.joinToString { it.key } }), style = MaterialTheme.typography.bodySmall)
                            }
                            val bars = answer.numbers.take(8)
                            val range = bars.maxOfOrNull { it.value.abs().toDouble() }?.coerceAtLeast(1.0) ?: 1.0
                            if (answer.matchingRows.isNotEmpty()) bars.forEach { point ->
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(stringResource(R.string.sheets_row, point.row + 1), Modifier.width(78.dp))
                                    Box(Modifier.weight(1f)) {
                                        Box(Modifier.fillMaxWidth((point.value.abs().toDouble() / range).toFloat()).height(10.dp)
                                            .background(MaterialTheme.colorScheme.tertiary))
                                    }
                                    Text(point.value.stripTrailingZeros().toPlainString())
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (dialog != null && table != null && document != null) {
        fun openRange(range: SheetAddressRange) {
            if (!range.allVisible(visibleRows.toSet())) visibleFilter = ""
            rangeMode = true
            rangeAnchor = range.first
            activeCell = range.last
            column = range.last.column
            jump = range.last
            closeReview()
        }
        fun goToCell(target: HaloSheetCell) {
            stopRange()
            if (target.row !in visibleRows) visibleFilter = ""
            activeCell = target
            column = target.column
            jump = target
            closeReview()
        }
        val selection = if (rangeMode && !selectedRows.isEmpty() && !selectedColumns.isEmpty())
            SheetAddressRange(HaloSheetCell(selectedRows.first, selectedColumns.first),
                HaloSheetCell(selectedRows.last, selectedColumns.last)) else null
        val kind = when (dialog) {
            SheetDialog.PIVOT -> SheetInsight.PIVOT
            SheetDialog.SHARES -> SheetInsight.EQUAL_SHARES
            SheetDialog.SERIES -> SheetInsight.SERIES
            else -> null
        }
        if (kind != null) SheetDataReview(kind, document, table, header,
            visibleRows.filter { (!header || it != 0) && (selection == null || it in selection.rows) }.toSet(),
            activeColumn, model, ::closeReview, ::goToCell)
        if (dialog == SheetDialog.RANGES) SheetRanges(document, table, selection ?: cursor?.let { SheetAddressRange(it, it) },
            model, state.busy, state.error, ::closeReview, ::openRange)
        if (dialog == SheetDialog.SPLIT) SheetSplitText(document, table, activeColumn,
            visibleRows.filter { selection == null || it in selection.rows }.toSet(), model,
            state.busy, state.error, ::closeReview, ::goToCell)
    }

    if ((dialog == SheetDialog.FIND || dialog == SheetDialog.CHECKS) && table != null && document != null) {
        key(document.id, document.revision) {
            SheetFinder(table, visibleRows, enabled = !state.busy, dismiss = { dialog = null }, rule = entryRule, showIssues = dialog == SheetDialog.CHECKS,
                onRange = { range ->
                    if (!range.allVisible(visibleRows.toSet())) visibleFilter = ""
                    rangeMode = true
                    rangeAnchor = range.first
                    activeCell = range.last
                    column = range.last.column
                    jump = range.last
                    dialog = null
                }) { target ->
                if (target.row !in visibleRows) visibleFilter = ""
                activeCell = target
                column = target.column
                if (rangeMode && anchor == null) rangeAnchor = target
                jump = target
                dialog = null
            }
        }
    }
    if (dialog == SheetDialog.CREATE) NewSheetDialog(!state.busy, { dialog = null }) { title, csv ->
        model.create(title, WorkspaceTextFormat.CSV, csv)
        dialog = null
    }
    if (dialog == SheetDialog.SORT && document != null) Zone6ButtonSheet(stringResource(R.string.sheets_sort), { dialog = null }) {
        listOf(false to R.string.sheets_ascending, true to R.string.sheets_descending).forEach { (descending, label) ->
            TextButton({
                model.editCsv(document.id, document.revision, WorkspaceCsvCommand.SortRows(activeColumn, header, descending))
                dialog = null
            }, enabled = !state.busy) { Text(stringResource(label)) }
        }
    }
    if (dialog == SheetDialog.ASK) {
        var query by remember { mutableStateOf(rowFilter) }
        Zone6ButtonSheet(stringResource(R.string.sheets_ask), { dialog = null }) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                if (document != null) AskAboutSavedSheet(document, !state.busy)
                OutlinedTextField(query, { query = it.take(120) }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text(stringResource(R.string.sheets_filter)) })
                Text(stringResource(R.string.astra_displayed), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                listOf(SheetCalculation.TOTAL to R.string.sheets_total, SheetCalculation.AVERAGE to R.string.sheet_find_average,
                    SheetCalculation.HIGHEST to R.string.sheets_highest, SheetCalculation.LOWEST to R.string.sheets_lowest)
                    .forEach { (kind, label) ->
                        TextButton({ operation = kind; rowFilter = query; dialog = null }) { Text(stringResource(label)) }
                    }
            }
        }
    }
    if (dialog == SheetDialog.APPEARANCE) Zone6ButtonSheet(stringResource(R.string.coach_edit_page), { dialog = null }) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.sheets_use_headers), Modifier.weight(1f))
            Switch(header, { next ->
                if (scanned != null) scanHeader = next
                else scope.launch { savedError = !setting.apply(setting.value, next.toString(), "true") }
            })
        }
        if (savedError) Text(stringResource(R.string.page_layout_error))
    }
    if (dialog == SheetDialog.FILTER) {
        var query by remember { mutableStateOf(visibleFilter) }
        AlertDialog(onDismissRequest = { dialog = null }, title = { Text(uiText("Filter rows")) }, text = {
            OutlinedTextField(query, { query = it.take(120) }, singleLine = true, label = { Text(uiText("Contains text")) })
        }, confirmButton = { TextButton(onClick = {
            if (query.trim() != visibleFilter) {
                activeCell = null
                rangeAnchor = null
                rangeMode = false
            }
            visibleFilter = query.trim()
            dialog = null
        }) { Text(uiText("Apply")) } },
            dismissButton = { TextButton(onClick = { visibleFilter = ""; dialog = null }) { Text(uiText("Clear filter")) } })
    }
    if (dialog == SheetDialog.DUPLICATES && document != null && table != null) {
        var compareColumn by remember(document.revision) { mutableStateOf(false) }
        val compare = activeColumn.takeIf { compareColumn }
        val removalCount = table.rows.size - table.removeDuplicates(compare, header).rows.size
        AlertDialog(onDismissRequest = { dialog = null }, title = { Text(uiText("Remove duplicates")) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(uiText("The first occurrence is kept. %1\$d repeated rows would be removed.", removalCount))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(uiText("Compare only column %1\$s", sheetColumnName(activeColumn)), Modifier.weight(1f))
                    Switch(compareColumn, { compareColumn = it })
                }
            }
        }, confirmButton = { TextButton(onClick = {
            model.editCsv(document.id, document.revision, WorkspaceCsvCommand.RemoveDuplicates(compare, header)) { dialog = null }
        }, enabled = !state.busy && removalCount > 0) { Text(uiText("Remove %1\$d rows", removalCount)) } },
            dismissButton = { TextButton(onClick = { dialog = null }, enabled = !state.busy) { Text(uiText("Cancel")) } })
    }
    if (dialog == SheetDialog.TABS) SheetSwitcher(document?.id, sheets, tabs, !state.busy,
        close = { dialog = null }, create = openCreate, open = { id -> dialog = null; model.open(id) })
    if (dialog == SheetDialog.FILE) Zone6ButtonSheet(uiText("Import / export"), { dialog = null }) {
        TextButton(onClick = {
            dialog = null
            chooseCsv()
        }, enabled = !state.busy) { Text(uiText("Import CSV")) }
        val source = document?.let { doc -> state.selected?.takeIf { it.id == doc.id && it.version == doc.revision.toString() } }
        TextButton(onClick = { source?.let { model.exportText(it, WorkspaceTextFormat.CSV) }; dialog = null },
            enabled = !state.busy && source != null) { Text(uiText("Save CSV copy")) }
    }
    if (dialog == SheetDialog.NUMBER_FORMAT) HaloSheetNumberFormatSheet(numberFormat, formatDecimals, { (format, decimals) ->
        scope.launch {
            savedError = !numberSetting.apply(numberSetting.value, "${format.name}/$decimals/$activeColumn", "")
            if (savedError) model.reportError() else dialog = null
        }
    }, { dialog = null })
    if (dialog == SheetDialog.FREEZE) HaloSheetFreezeSheet(frozenRows, frozenColumns, { rows, columns ->
        scope.launch {
            savedError = !freezeSetting.apply(freezeSetting.value, "$rows/$columns", "0/0")
            if (savedError) model.reportError() else dialog = null
        }
    }, { dialog = null })
    if (dialog == SheetDialog.COLOR_RULE) HaloSheetColorRuleSheet(activeColumn, colorRule, onDismiss = { dialog = null }) { next ->
        scope.launch {
            savedError = !colorSetting.apply(colorSetting.value, next?.encode().orEmpty(), "")
            if (savedError) model.reportError() else dialog = null
        }
    }
    if (dialog == SheetDialog.ENTRY_RULE && document != null) HaloSheetEntryRuleSheet(activeColumn, header, entryRule,
        !state.busy, onApply = { rule -> model.setSheetEntryRule(document, rule) { entryRule = rule; dialog = null } },
        onDismiss = { if (!state.busy) dialog = null })
    if (dialog == SheetDialog.EXPLAIN && table != null) Zone6ButtonSheet(uiText("About this sheet"), { dialog = null }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(uiText("%1\$d data rows and %2\$d columns.", table.rows.size - (if (header) 1 else 0), columnCount))
            if (header) Text(uiText("Columns: %1\$s", table.rows.first().filter(String::isNotBlank).joinToString().take(220)))
            val formulaCount = table.rows.sumOf { row -> row.count { it.startsWith('=') } }
            if (formulaCount > 0) Text(uiText("%1\$d cells contain calculations.", formulaCount))
            val count = table.rows.indices.count { sheetNumber(formulaGrid?.display(it, activeColumn)) != null }
            Text(uiText("Column %1\$s contains %2\$d numbers.", sheetColumnName(activeColumn), count))
            if (document != null) AskAboutSavedSheet(document, !state.busy)
        }
    }
    if (noteDraft != null) SheetNoteReview(model, noteDraft, document, state.busy, open)
    if (dialog == SheetDialog.REVIEW && table != null && document != null) {
        val originalRevision = remember { document.revision }
        if (reviewRows.isEmpty() || reviewColumns.isEmpty() || originalRevision != document.revision) {
            LaunchedEffect(Unit) { closeReview() }
        } else SheetReviewDialog(table, reviewRows, reviewColumns, visibleRows, entryRule, !state.busy, state.error,
            onDismiss = ::closeReview,
            onChart = { dialog = SheetDialog.CHART },
            onNote = { reviewNote(reviewRows, reviewColumns) },
            onJump = { target ->
                stopRange()
                activeCell = target
                column = target.column
                jump = target
                closeReview()
            }) { command ->
            model.editCsv(document.id, originalRevision, command) {
                closeReview()
                stopRange()
            }
        }
    }
    if (dialog == SheetDialog.CHART && table != null && document != null) {
        val rows = if (reviewRows.isEmpty()) table.rows.indices else reviewRows
        val chartColumn = if (reviewColumns.isEmpty()) activeColumn else reviewColumns.last
        val indices = visibleRows.filter { it in rows && !(header && it == 0) }
        val selection = remember { indices.takeIf { it.size in 1..SheetChartSelection.MAX_ROWS }?.let {
            SheetChartSelection(document.id, document.revision, chartColumn, it)
        } }
        val values = remember { selection?.let { sheetChartData(table, it) } }
        var savedId by remember { mutableStateOf<String?>(null) }
        var savedVersion by remember { mutableStateOf<Long?>(null) }
        if (selection != null && (document.id != selection.noteId || document.revision != selection.revision ||
                chartColumn != selection.column || indices != selection.rows)) LaunchedEffect(Unit) { closeReview() }
        else HaloSheetChartSheet(listOfNotNull(sheetColumnName(chartColumn), table.rows.first().getOrNull(chartColumn)?.take(80)?.takeIf { header && it.isNotBlank() }).joinToString(" · "),
            values, indices, state.busy, savedId, state.error,
            onSave = { line, labels -> selection?.let { model.saveSheetReport(it, if (line) SheetChartKind.LINE else SheetChartKind.BAR, labels) { id, version ->
                savedId = id
                savedVersion = version
            } } },
            onReport = { id ->
                scope.launch {
                    try {
                        val family = requireAdultToolkit(context)
                        val current = requireNotNull(model.tools.text.documents.load(id))
                        check(current.revision == savedVersion && current.lifecycle == com.halo.app.data.notebook.WorkspaceLifecycle.ACTIVE)
                        requireAdultToolkit(context, family)
                        closeReview()
                        open("notebook/note/${android.net.Uri.encode(id)}")
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { model.reportError() }
                }
            },
            onDismiss = ::closeReview)
    }
    val selected = cell
    if (selected != null && document != null && table != null) {
        val original = remember(selected) { table.rows.getOrNull(selected.row)?.getOrNull(selected.column).orEmpty() }
        var value by remember(selected, dialog) { mutableStateOf(original) }
        val asking = dialog == SheetDialog.ASK_FORMULA
        val editingFormula = dialog == SheetDialog.FORMULA || asking
        var phrase by remember(selected, dialog) { mutableStateOf("") }
        var proposal by remember(selected, dialog) { mutableStateOf<String?>(null) }
        val location = HaloSheetCell(selected.row, selected.column)
        val finalValue = if (asking) proposal?.takeIf { it.isNotBlank() } else value
        val stale = selected.revision != document.revision
        val review = rememberSheetCellCheck(table, location, finalValue?.takeUnless { stale }, entryRule)
        val title = if (asking) stringResource(R.string.sheet_nav_ask, location.address)
            else if (editingFormula) uiText("Formula for %1\$s", location.address)
            else stringResource(R.string.sheet_nav_edit, location.address)
        val liveRule = entryRule?.takeIf { it.column == selected.column && (!it.header || selected.row > 0) }
        val invalid = review?.issue != null || review?.limit == true
        val editable = !state.busy && !stale
        val next = if (editingFormula || rangeMode) null else nextSheetEntry(table, location, visibleFilter)
        var advance by remember(document.id) { mutableStateOf(false) }
        val close = { cell = null; dialog = null }
        AlertDialog(onDismissRequest = { if (!state.busy) close() }, title = { Text(title) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (asking) {
                    OutlinedTextField(phrase, { phrase = it.take(120); proposal = null }, enabled = editable,
                        label = { Text(stringResource(R.string.sheet_formula_example)) })
                    TextButton(onClick = { proposal = sheetFormulaFromWords(phrase, location, activeColumn, header, table.rows.size, columnCount) ?: "" },
                        enabled = phrase.isNotBlank() && editable) { Text(stringResource(R.string.sheet_formula_preview)) }
                    if (proposal == "") Text(stringResource(R.string.sheet_formula_help))
                    else proposal?.let { Text(it) }
                } else {
                    val choices = liveRule?.takeIf { it.kind == HaloSheetEntryKind.LIST }?.choices.orEmpty()
                    if (choices.isNotEmpty()) {
                        var choosing by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton({ choosing = true }, enabled = editable) { Text(value.ifBlank { uiText("Choose an entry") }) }
                            DropdownMenu(choosing && editable, { choosing = false }) {
                                DropdownMenuItem(text = { Text(uiText("Clear entry")) }, onClick = { value = ""; choosing = false })
                                choices.forEach { choice -> DropdownMenuItem(text = { Text(choice) }, onClick = { value = choice; choosing = false }) }
                            }
                        }
                    } else {
                        OutlinedTextField(value, { value = it },
                            label = { Text(stringResource(R.string.sheet_nav_content)) }, enabled = editable,
                            trailingIcon = {
                                if (value.isNotEmpty()) IconButton(onClick = { value = "" }, enabled = editable) {
                                    HaloIcon(R.drawable.ic_halo_action_close, stringResource(R.string.sheet_helper_clear))
                                }
                            },
                            maxLines = 6, isError = invalid)
                        if (liveRule != null) {
                            Text(stringResource(if (liveRule.kind == HaloSheetEntryKind.DATE) R.string.sheet_helper_dates
                                else R.string.sheet_helper_numbers, liveRule.lower, liveRule.upper),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        sheetFormulaRange(location, header)?.let { range ->
                            SheetFormulaPicker(range, editable) { value = it }
                        }
                        if (editingFormula) SheetBookmarkFormulas(remember(document.id, dialog) {
                            model.tools.text.sheetBookmarks(document.id) }, table, location, editable) { value = it }
                        if (editingFormula) Text(uiText("For example, =SUM(B2:B8) or =B2+B3."))
                    }
                }
                if (finalValue != null) SheetDraftChanges(original, finalValue, editable) {
                    if (asking) proposal = null else value = original
                }
                if (stale) {
                    Text(stringResource(R.string.sheet_nav_stale), color = MaterialTheme.colorScheme.error)
                } else if (review?.limit == true) {
                    Text(if (value.length > WorkspaceCsv.MAX_CELL_CHARS)
                        stringResource(R.string.sheet_helper_too_long, WorkspaceCsv.MAX_CELL_CHARS)
                        else stringResource(R.string.sheet_helper_limit), color = MaterialTheme.colorScheme.error)
                } else if (review?.issue == SheetIssue.FORMULA) {
                    Text(stringResource(R.string.sheet_nav_formula_error), color = MaterialTheme.colorScheme.error)
                } else if (review?.issue == SheetIssue.RULE) {
                    Text(stringResource(R.string.sheet_invalid_rule), color = MaterialTheme.colorScheme.error)
                } else review?.calculation?.let { Text(uiText("Preview: %1\$s", it)) }
                if (next != null) SheetAdvanceChoice(next, advance, editable) { advance = it }
                if (state.error) Text(stringResource(R.string.file52_error), color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = {
            Button({ model.editCsv(document.id, selected.revision,
                WorkspaceCsvCommand.SetCell(selected.row, selected.column, requireNotNull(finalValue))) {
                // editCsv calls back only after committing and refreshing the owner's document.
                val latest = model.state.value.text
                if (advance && next != null && latest != null && latest.id == document.id &&
                    latest.revision > selected.revision && latest.format == WorkspaceTextFormat.CSV) {
                    activeCell = next
                    column = next.column
                    jump = next
                    cell = SelectedCell(latest.revision, next.row, next.column)
                } else close()
            } },
                enabled = editable && finalValue != null && review?.canSave == true) {
                Text(stringResource(R.string.sheet_nav_save))
            }
        }, dismissButton = { TextButton(close, enabled = !state.busy) { Text(stringResource(android.R.string.cancel)) } })
    }
}
