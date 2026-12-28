package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun scanRows(text: String): String {
    val rows = text.lineSequence().filter { it.isNotBlank() }.map { line ->
        line.trim().split(Regex("""\t+|\s{2,}|\s+(?=[+-]?\d+(?:[.,]\d+)?$)"""))
            .map { it.trim().let { value -> if (value.startsWith('=')) "'$value" else value } }
    }.toMutableList()
    if (rows.isEmpty()) return ""
    if (rows.first().size == 1 && rows.size > 1 && rows.drop(1).all { it.size == 2 }) {
        val fields = rows.first().first().split(' ')
        if (fields.size == 2 && fields.none { it.startsWith('=') }) rows[0] = fields
    }
    return WorkspaceCsv(rows).encode().replace("\r\n", "\n")
}

internal fun WorkspaceCsv.scanColumn(): Int = (0 until rows.maxOf { it.size }).maxBy { index ->
    rows.count { sheetNumber(it.getOrNull(index)) != null }
}

@Composable
internal fun ScanSheetReview(text: String, enabled: Boolean, open: (String) -> Unit, source: ScanOriginal? = null,
    expectedFamily: Long? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(source != null) }
    val initial = remember(text) { runCatching { scanRows(text) }.getOrNull() }
    var draft by remember(text) { mutableStateOf(initial.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var attempted by androidx.compose.runtime.saveable.rememberSaveable(source?.digest) { mutableStateOf(false) }
    var savedRoute by androidx.compose.runtime.saveable.rememberSaveable(source?.digest) { mutableStateOf<String?>(null) }
    val request = androidx.compose.runtime.saveable.rememberSaveable(source?.digest) { java.util.UUID.randomUUID().toString() }
    val title = stringResource(R.string.astra_scan)
    if (enabled && !busy && !attempted && text.isNotBlank()) {
        val createReviewedSheet: (String,String) -> Unit = { monthTitle, csv ->
            if (!busy && !attempted) {
                val grant = HaloRecordAuthority.current(Graph.haloPause)
                grant.verify(context,Graph.haloPause)
                requireAdultToolkit(context,expectedFamily)
                expanded = true
                attempted = true
                busy = true
                scope.launch {
                    try {
                        grant.verify(context,Graph.haloPause)
                        val sheet = Graph.workspaceTextDocuments.create(monthTitle,
                            com.halo.app.data.workspace.WorkspaceTextFormat.CSV,csv)
                        grant.verify(context,Graph.haloPause)
                        check(Graph.workspaceTextDocuments.current(sheet.id,sheet.revision).text == csv)
                        val route = Graph.workspaceContinuity.sheetRoute(sheet.id,sheet.revision)
                        grant.verify(context,Graph.haloPause)
                        savedRoute = route
                        open(route)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* The same Library recovery applies to both sheet paths. */ }
                    finally { busy = false }
                }
            }
        }
        com.halo.app.cross.DailyBookButton(com.halo.app.cross.BookKind.EXPENSE,receipt = text,toSheet = createReviewedSheet)
        com.halo.app.cross.ScenarioButton(receipt = text,toSheet = createReviewedSheet)
    }
    if (source == null) OutlinedButton({ expanded = !expanded }, enabled = enabled && !busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(if (expanded) uiText("Close") else title)
    }
    if (!expanded) return
    if (attempted) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        else savedRoute?.let { route ->
            Button(onClick = { open(route) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.toolkit_sheets))
            }
        } ?: Text(stringResource(R.string.astra_check_library))
        return
    }
    Text(stringResource(when {
        initial == null -> R.string.flow_invalid
        text.isBlank() -> R.string.astra_manual
        else -> R.string.flow_check
    }))
    val table = remember(draft) { runCatching { WorkspaceCsv.parse(draft).also { csv ->
        require(csv.rows.flatten().none { it.trimStart().startsWith('=') })
        require(csv.rows.flatten().any { it.isNotBlank() })
    } }.getOrNull() }
    var header by remember(text) { mutableStateOf(runCatching {
        val csv = WorkspaceCsv.parse(initial.orEmpty())
        csv.rows.size > 1 && csv.rows.first().none { sheetNumber(it) != null }
    }.getOrDefault(false)) }
    var selected by remember(text) { mutableStateOf<Int?>(null) }
    var editing by remember(text) { mutableStateOf(text.isBlank() || initial == null) }
    if (editing) OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 7,
        enabled = enabled, isError = draft.isNotEmpty() && table == null, label = { Text(uiText("Rows")) },
        supportingText = { Text(stringResource(if (table == null && draft.isNotBlank()) R.string.flow_invalid else R.string.flow_csv)) })
    if (table == null) return
    val size = table.rows.maxOf { it.size }
    var editCell by remember { mutableStateOf<HaloSheetCell?>(null) }
    editCell?.let { cell ->
        var value by remember(cell) { mutableStateOf(table.rows[cell.row].getOrNull(cell.column).orEmpty()) }
        val valid = !value.trimStart().startsWith('=') && value.length <= WorkspaceCsv.MAX_CELL_CHARS &&
            value.none { it == '\u0000' }
        val next = remember(value) { if (valid) runCatching { table.set(cell.row, cell.column, value).encode() }.getOrNull() else null }
        AlertDialog(onDismissRequest = { editCell = null },
            title = { Text(stringResource(R.string.flow_edit_cell, cell.address)) },
            text = { OutlinedTextField(value, { value = it }, singleLine = true, isError = next == null,
                supportingText = { if (next == null) Text(stringResource(R.string.flow_invalid)) }) },
            confirmButton = { TextButton({ draft = requireNotNull(next); editCell = null }, enabled = next != null) {
                Text(uiText("Done"))
            } }, dismissButton = { TextButton({ editCell = null }) { Text(uiText("Cancel")) } })
    }
    val column = selected?.takeIf { it < size } ?: remember(table) { table.scanColumn() }
    val total = remember(table, column, header) { table.calculate(column, header, SheetCalculation.TOTAL) }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(stringResource(R.string.sheets_use_headers), Modifier.weight(1f))
        Switch(header, { header = it }, enabled = enabled)
    }
    var row by remember { mutableIntStateOf(0) }
    val page = row.coerceAtMost(table.rows.lastIndex / 5 * 5)
    val scroll = androidx.compose.foundation.rememberScrollState()
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(8.dp)) {
            Row {
                Spacer(Modifier.width(40.dp))
                repeat(size) { col ->
                    FilterChip(column == col, { selected = col }, enabled = enabled, modifier = Modifier.width(120.dp).padding(horizontal = 4.dp),
                        label = { Text(sheetColumnName(col)) })
                }
            }
            for (i in page until minOf(page + 5, table.rows.size)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text((i + 1).toString(), Modifier.width(40.dp), style = MaterialTheme.typography.labelMedium)
                    repeat(size) { col ->
                        TextButton({ editCell = HaloSheetCell(i, col) }, Modifier.width(120.dp).heightIn(min = 48.dp), enabled = enabled) {
                            Text(table.rows[i].getOrNull(col).orEmpty().ifBlank { "—" }, maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                color = if (col == column) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(stringResource(R.string.astra_rows, table.rows.size.toString()), Modifier.weight(1f))
        if (table.rows.size > 5) {
            TextButton({ row = page - 5 }, enabled = page > 0) { Text(uiText("Previous")) }
            TextButton({ row = page + 5 }, enabled = page + 5 < table.rows.size) { Text(uiText("Next")) }
        }
        TextButton({ editing = !editing }) { Text(uiText(if (editing) "Done" else "Edit")) }
    }
    Text(stringResource(R.string.flow_column, sheetColumnName(column), total.value?.stripTrailingZeros()?.toPlainString() ?: "—"),
        style = MaterialTheme.typography.titleMedium)
    if (total.skipped.isNotEmpty()) Text(stringResource(R.string.astra_skipped, total.skipped.keys.joinToString()),
        style = MaterialTheme.typography.bodySmall)
    Button({
        if (!attempted) {
            attempted = true
            busy = true
            scope.launch {
                try {
                    val family = requireAdultToolkit(context, expectedFamily)
                    val sheet = Graph.workspaceTextDocuments.createReviewedScan(title, table, header, column, source, request) {
                        requireAdultToolkit(context, family)
                        Graph.haloPause.requireActive()
                    }
                    val route = Graph.workspaceContinuity.sheetRoute(sheet.id, sheet.revision)
                    requireAdultToolkit(context, family)
                    savedRoute = route
                    open(route)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Inspect Library before any further write. */ }
                finally { busy = false }
            }
        }
    }, enabled = enabled && (!header || table.rows.size > 1), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(stringResource(R.string.sheets_create))
    }
}
