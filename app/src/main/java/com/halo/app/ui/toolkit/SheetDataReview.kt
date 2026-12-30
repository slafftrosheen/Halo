package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.*
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.ui.workspace.WorkspaceFileToolsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.halo.app.cross.ExportCopy
import java.math.BigDecimal
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun SheetDataReview(
    kind: SheetInsight, document: WorkspaceTextDocument, table: WorkspaceCsv, header: Boolean, rows: Set<Int>,
    initialColumn: Int, model: WorkspaceFileToolsViewModel, onClose: () -> Unit, onCell: (HaloSheetCell) -> Unit,
) {
    val original = remember { document }
    val stale = original.id != document.id || original.revision != document.revision
    val split = kind == SheetInsight.EQUAL_SHARES
    val grouped = kind != SheetInsight.SERIES
    val width = table.rows.maxOf { it.size }
    val first = remember { if (grouped && initialColumn == 0 && width > 1 &&
        rows.take(8).none { sheetNumber(table.rows[it].getOrNull(0)) != null }) 1 else initialColumn }
    var column by rememberSaveable { mutableIntStateOf(first) }
    var group by rememberSaveable { mutableIntStateOf(if (first == 0) 1 else 0) }
    var operation by rememberSaveable { mutableStateOf(SheetCalculation.TOTAL) }
    var exporting by remember { mutableStateOf(false) }
    val output = key(table, rows, header, kind, column, group, operation) {
        produceState<Result<SheetInsightResult>?>(null) {
            value = withContext(Dispatchers.Default) {
                runCatching { table.insight(kind, column, group.takeIf { grouped }, header, operation, rows) }
            }
        }.value
    }
    val result = output?.getOrNull()
    val title = stringResource(when (kind) {
        SheetInsight.PIVOT -> R.string.editor_pivot
        SheetInsight.SERIES -> R.string.editor_trend
        SheetInsight.EQUAL_SHARES -> R.string.editor_settle
    })
    EditorReview(title, onClose, busy = exporting) {
        if (stale) {
            Text(stringResource(R.string.sheet_nav_stale), color = MaterialTheme.colorScheme.error)
            return@EditorReview
        }
        if (grouped) ColumnChoice(table, header, width, group, !exporting, if (split) R.string.editor_person else R.string.editor_by_name) {
            if (column == it) column = group
            group = it
        }
        ColumnChoice(table, header, width, column, !exporting, if (split) R.string.editor_paid else R.string.editor_numbers) {
            if (group == it) group = column
            column = it
        }
        if (kind == SheetInsight.PIVOT) {
            EditorStrip {
                listOf(SheetCalculation.TOTAL to R.string.sheets_total, SheetCalculation.AVERAGE to R.string.sheet_find_average,
                    SheetCalculation.HIGHEST to R.string.sheets_highest, SheetCalculation.LOWEST to R.string.sheets_lowest)
                    .forEach { (option, label) -> FilterChip(operation == option, { operation = option },
                        enabled = !exporting, label = { Text(stringResource(label)) }) }
            }
        }
        if (split) Text(stringResource(R.string.editor_settle_help), style = MaterialTheme.typography.bodySmall)
        when {
            output == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            result == null -> Text(stringResource(if (split) R.string.editor_settle_invalid else R.string.editor_pivot_invalid),
                color = MaterialTheme.colorScheme.error)
            result.answer.numbers.isEmpty() -> Text(stringResource(R.string.sheets_no_numbers))
            else -> {
                val answer = result.answer
                Text(stringResource(R.string.editor_data_scope, rows.size, answer.skipped.size),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                if (answer.skipped.isNotEmpty()) {
                    var reveal by remember { mutableStateOf(false) }
                    TextButton({ reveal = !reveal }) { Text(stringResource(R.string.astra_skipped,
                        answer.skipped.keys.take(5).joinToString() + if (answer.skipped.size > 5) " …" else "")) }
                    if (reveal) EditorResultPage(answer.skipped.keys.toList()) { address ->
                        TextButton({ sheetAddressTarget(table, address)?.let(onCell) }, enabled = !exporting) {
                            Text(stringResource(R.string.editor_source_cell, address))
                        }
                    }
                }
                if (!grouped) SheetTrend(answer.numbers, column, !exporting, onCell)
                else SheetGroupedRows(result, split, column, !exporting, onCell)
                val headings = listOf(stringResource(R.string.editor_person), stringResource(R.string.editor_paid),
                    stringResource(R.string.editor_share), stringResource(R.string.editor_data_rows),
                    stringResource(R.string.editor_by_name), stringResource(R.string.editor_amount),
                    stringResource(R.string.editor_transfers))
                val bytes = remember(result, headings, column) { result.csvCopy(kind, column, headings) }
                if (bytes == null) Text(stringResource(R.string.editor_data_limit))
                else ExportCopy(bytes, "Halo-${kind.name.lowercase()}.csv", "text/csv", label = stringResource(R.string.editor_data_export),
                    onBusy = { exporting = it }, checkRevision = { model.tools.text.current(original.id, original.revision) })
            }
        }
    }
}

@Composable
private fun ColumnChoice(table: WorkspaceCsv, header: Boolean, width: Int, selected: Int, enabled: Boolean, title: Int, pick: (Int) -> Unit) {
    Column {
        Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
        EditorStrip {
            for (index in 0 until width) {
                val name = if (header) table.rows.first().getOrNull(index)?.trim()?.take(50).orEmpty() else ""
                FilterChip(index == selected, { pick(index) }, enabled = enabled, label = {
                    Text(sheetColumnName(index) + if (name.isBlank()) "" else " · $name",
                        Modifier.widthIn(max = 164.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                })
            }
        }
    }
}

@Composable
private fun SheetTrend(points: List<SheetNumber>, column: Int, enabled: Boolean, onCell: (HaloSheetCell) -> Unit) {
    var focus by remember(points) { mutableIntStateOf(points.lastIndex) }
    val current = points[focus]
    val address = HaloSheetCell(current.row, column)
    val color = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.outlineVariant
    val values = remember(points) {
        val min = points.minOf { it.value }
        val span = points.maxOf { it.value } - min
        val first = points.first().row
        val length = points.last().row - first
        points.map {
            Offset(if (length == 0) .5f else (it.row - first).toFloat() / length,
                if (span.signum() == 0) .5f else 1f - ((it.value - min).toDouble() / span.toDouble()).toFloat())
        }
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(current.value.display(), style = MaterialTheme.typography.headlineSmall)
            val read = "${address.address} · ${current.value.display()}"
            Canvas(Modifier.fillMaxWidth().height(126.dp).semantics { contentDescription = read }
                .pointerInput(values, enabled) {
                    if (enabled) detectTapGestures { point ->
                        val pad = 8.dp.toPx()
                        val ratio = (point.x - pad) / (size.width - 2 * pad).coerceAtLeast(1f)
                        focus = values.indices.minBy { abs(values[it].x - ratio) }
                    }
                }) {
                val pad = 8.dp.toPx()
                fun point(i: Int) = Offset(pad + (size.width - 2 * pad) * values[i].x, pad + (size.height - 2 * pad) * values[i].y)
                for (i in 0..2) {
                    val y = pad + (size.height - 2 * pad) * i / 2f
                    drawLine(muted, Offset(pad, y), Offset(size.width - pad, y))
                }
                for (i in 1 until values.size) drawLine(color, point(i - 1), point(i), 2.dp.toPx())
                val target = point(focus)
                drawLine(color.copy(alpha = .46f), Offset(target.x, 0f), Offset(target.x, size.height), 1.dp.toPx())
                drawCircle(color.copy(alpha = .2f), pad, target)
                drawCircle(color, pad * .62f, target)
            }
            if (points.size > 1) Slider(focus.toFloat(), { focus = it.roundToInt().coerceIn(points.indices) },
                enabled = enabled, valueRange = 0f..points.lastIndex.toFloat())
            EditorStrip {
                OutlinedButton({ focus-- }, enabled = enabled && focus > 0) { Text(uiText("Previous")) }
                Button({ onCell(address) }, enabled = enabled) { Text(stringResource(R.string.editor_source_cell, address.address)) }
                OutlinedButton({ focus++ }, enabled = enabled && focus < points.lastIndex) { Text(uiText("Next")) }
            }
        }
    }
}

private fun BigDecimal.display() = stripTrailingZeros().toPlainString()

@Composable
private fun SheetGroupedRows(result: SheetInsightResult, split: Boolean, column: Int,
    enabled: Boolean, onCell: (HaloSheetCell) -> Unit) {
    val largest = remember(result) { result.groups.maxOf { it.value.abs() }.toDouble() }
    if (split) {
        Text(stringResource(R.string.sheets_together, requireNotNull(result.answer.value).display()),
            style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.editor_transfers), style = MaterialTheme.typography.titleMedium)
        if (result.transfers.isEmpty()) Text(stringResource(R.string.editor_balanced))
        EditorResultPage(result.transfers) { transfer ->
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("${transfer.from} → ${transfer.to}", style = MaterialTheme.typography.titleSmall)
                    Text(transfer.amount.setScale(2).toPlainString(), fontFamily = FontFamily.Monospace)
                }
            }
        }
        HorizontalDivider()
    }
    var expanded by remember(result) { mutableStateOf<String?>(null) }
    EditorResultPage(result.groups) { group ->
        Surface(onClick = { expanded = group.name.takeUnless { expanded == it } }, enabled = enabled,
            shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(group.name, style = MaterialTheme.typography.titleSmall)
                Text(if (split) stringResource(R.string.editor_paid) + "  " + group.total.setScale(2).toPlainString() +
                    "  ·  " + stringResource(R.string.editor_share) + "  " + result.shares.getValue(group.name).toPlainString()
                    else group.value.display(), fontFamily = FontFamily.Monospace)
                if (largest > 0) LinearProgressIndicator(progress = { (group.value.abs().toDouble() / largest).toFloat() },
                    color = if (group.value.signum() < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.sheets_count, group.values.size) + if (expanded == group.name) "  −" else "  +",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (expanded == group.name) EditorResultPage(group.values) { number ->
            val cell = HaloSheetCell(number.row, column)
            TextButton({ onCell(cell) }, enabled = enabled) {
                Text(stringResource(R.string.editor_source_cell, cell.address) + " · " + number.value.display())
            }
        }
    }
}

private fun SheetInsightResult.csvCopy(kind: SheetInsight, column: Int, headings: List<String>): ByteArray? {
    fun literal(value: String) = if (value.trimStart { it.isWhitespace() || it == '\uFEFF' }.firstOrNull() in setOf('=', '+', '-', '@', '＝', '＋', '－', '＠')) "'$value" else value
    val data = mutableListOf<List<String>>()
    when (kind) {
        SheetInsight.SERIES -> {
            data.add(listOf(headings[3], sheetColumnName(column)))
            answer.numbers.forEach { data.add(listOf((it.row + 1).toString(), it.value.display())) }
        }
        SheetInsight.PIVOT -> {
            data.add(listOf(headings[4], answer.operation.name, headings[3]))
            groups.forEach { data.add(listOf(literal(it.name), it.value.display(), it.values.size.toString())) }
        }
        SheetInsight.EQUAL_SHARES -> {
            data.add(headings.take(3))
            groups.forEach { data.add(listOf(literal(it.name), it.total.setScale(2).toPlainString(), shares.getValue(it.name).toPlainString())) }
            data.add(listOf(headings[6] + " →", headings[0], headings[5]))
            transfers.forEach { data.add(listOf(literal(it.from), literal(it.to), it.amount.setScale(2).toPlainString())) }
        }
    }
    return runCatching { WorkspaceCsv(data).encode().toByteArray(Charsets.UTF_8) }.getOrNull()
}
