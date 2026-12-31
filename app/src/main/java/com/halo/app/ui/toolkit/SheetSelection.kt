package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.*
import com.halo.app.ui.icons.HaloIcon
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun SheetQuickActions(
    enabled: Boolean, capacity: SheetCapacity, history: WorkspaceTextDocuments.HistoryStatus,
    onRange: () -> Unit, onFormula: () -> Unit, addRow: () -> Unit, addColumn: () -> Unit,
    undo: () -> Unit, redo: () -> Unit, formulaEnabled: Boolean,
) {
    var open by remember(enabled) { mutableStateOf(false) }
    Box {
        IconButton({ open = true }, enabled = enabled) {
            HaloIcon(R.drawable.ic_halo_action_more, stringResource(R.string.sheet_actions))
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.sheet_select_range)) },
                leadingIcon = { HaloIcon(R.drawable.ic_halo_action_select_all, null) }, onClick = { open = false; onRange() })
            DropdownMenuItem(text = { Text(stringResource(R.string.sheet_formula_edit)) }, enabled = formulaEnabled,
                leadingIcon = { HaloIcon(R.drawable.halo_control_formula, null) }, onClick = { open = false; onFormula() })
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(R.string.sheets_add_row)) }, enabled = capacity.addRow,
                leadingIcon = { HaloIcon(R.drawable.halo_control_add_row, null) }, onClick = { open = false; addRow() })
            DropdownMenuItem(text = { Text(stringResource(R.string.sheet_append_column)) }, enabled = capacity.addColumn,
                leadingIcon = { HaloIcon(R.drawable.halo_control_add_column, null) }, onClick = { open = false; addColumn() })
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(R.string.file52_undo)) }, enabled = history.canUndo,
                leadingIcon = { HaloIcon(R.drawable.ic_halo_action_undo, null) }, onClick = { open = false; undo() })
            DropdownMenuItem(text = { Text(stringResource(R.string.file52_redo)) }, enabled = history.canRedo,
                leadingIcon = { HaloIcon(R.drawable.ic_halo_action_redo, null) }, onClick = { open = false; redo() })
        }
    }
}

internal fun sheetFormulaRange(target: HaloSheetCell, header: Boolean): String? {
    val first = if (header) 1 else 0
    if (target.row <= first) return null
    return target.copy(row = first).address + ":" + target.copy(row = target.row - 1).address
}

@Composable
internal fun SheetFormulaPicker(range: String, enabled: Boolean, onChoose: (String) -> Unit) {
    var open by remember(enabled, range) { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
            HaloIcon(R.drawable.halo_control_formula, null)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.sheet_formula_above, range), Modifier.weight(1f))
            HaloIcon(R.drawable.halo_ic_chevron_down, null)
        }
        DropdownMenu(open, { open = false }) {
            listOf("SUM" to R.string.sheets_total, "AVERAGE" to R.string.sheet_find_average,
                "COUNT" to R.string.sheet_count_numbers, "MIN" to R.string.sheets_lowest,
                "MAX" to R.string.sheets_highest).forEach { (function, label) ->
                val formula = "=$function($range)"
                DropdownMenuItem(text = {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
                        Text(formula, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }, onClick = { open = false; onChoose(formula) })
            }
        }
    }
}

internal data class SheetFillPreview(
    val changed: Int = 0, val replaced: Int = 0, val cleared: Int = 0, val limit: Boolean = false,
    val invalid: HaloSheetCell? = null, val sample: String = "",
) {
    val allowed get() = changed > 0 && !limit && invalid == null
}

/** Axis shortcuts omit the header. Keep gaps inside the span so hidden rows still prevent fills. */
internal fun sheetDataRows(visibleRows: List<Int>, header: Boolean): IntRange {
    val first = visibleRows.firstOrNull { !header || it > 0 } ?: return IntRange.EMPTY
    return first..visibleRows.last()
}

internal data class SheetExtreme(val cell: HaloSheetCell, val value: BigDecimal)

internal data class SheetRangeReview(
    val hiddenRows: Int, val numeric: Int, val sum: String, val preview: SheetFillPreview?,
    val average: String?, val low: SheetExtreme?, val high: SheetExtreme?,
    val errors: Int, val firstError: HaloSheetCell?,
)

/** Use the same literal copy and entry validation as WorkspaceTextDocuments.editCsv.
 * Never propose a write through filtered-out rows. Statistics describe visible cells only. */
internal suspend fun WorkspaceCsv.reviewRange(
    rows: IntRange, columns: IntRange, visibleRows: List<Int>, rule: HaloSheetEntryRule?,
    withFill: Boolean = true,
): SheetRangeReview {
    val visible = visibleRows.toHashSet()
    val grid = HaloSheetFormulas(this)
    var numeric = 0
    var sum = BigDecimal.ZERO
    var low: SheetExtreme? = null
    var high: SheetExtreme? = null
    var errors = 0
    var firstError: HaloSheetCell? = null
    val hidden = rows.count { it !in visible }
    for (row in rows) {
        currentCoroutineContext().ensureActive()
        if (row !in visible) continue
        for (col in columns) {
            val value = grid.display(row, col)
            val formula = this.rows[row].getOrNull(col)?.startsWith('=') == true
            val number = if (formula) value.toBigDecimalOrNull() else sheetNumber(value)
            if (number != null) {
                numeric++
                sum += number
                if (low == null || number < low.value) low = SheetExtreme(HaloSheetCell(row, col), number)
                if (high == null || number > high.value) high = SheetExtreme(HaloSheetCell(row, col), number)
            } else if (formula) {
                errors++
                if (firstError == null) firstError = HaloSheetCell(row, col)
            }
        }
    }
    suspend fun preview(): SheetFillPreview? {
        if (rows.first >= rows.last || hidden > 0) return null
        val next = try {
            fillDown(rows.first, rows.last, columns.first, columns.last)
        } catch (_: IllegalArgumentException) {
            return SheetFillPreview(limit = true)
        }
        val formulas = HaloSheetFormulas(next)
        var changed = 0
        var replaced = 0
        var cleared = 0
        var sample = ""
        for (row in rows.first + 1..rows.last) {
            currentCoroutineContext().ensureActive()
            if (rule != null && rule.column in columns && !rule.accepts(formulas.display(row, rule.column))) {
                return SheetFillPreview(invalid = HaloSheetCell(row, rule.column))
            }
            for (col in columns) {
                val before = this@reviewRange.rows[row].getOrNull(col).orEmpty()
                val after = next.rows[row][col]
                if (before == after) continue
                if (changed == 0) sample = HaloSheetCell(row, col).address + "   " +
                    before.ifEmpty { "∅" }.take(50) + " → " + after.ifEmpty { "∅" }.take(50)
                changed++
                if (before.isNotEmpty()) replaced++
                if (after.isEmpty()) cleared++
            }
        }
        return SheetFillPreview(changed, replaced, cleared, sample = sample)
    }
    val average = sheetAverage(sum, numeric)?.toPlainString()
    return SheetRangeReview(hidden, numeric, sum.stripTrailingZeros().toPlainString(), if (withFill) preview() else null,
        average, low, high, errors, firstError)
}

@Composable
internal fun SheetStatistics(review: SheetRangeReview, enabled: Boolean, onJump: (HaloSheetCell) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.sheet_range_count, review.numeric))
            if (review.average != null) {
                Text(stringResource(R.string.sheet_range_sum, review.sum), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.sheet_axis_average, review.average))
            }
        }
    }
    @Composable fun Destination(label: String, cell: HaloSheetCell, error: Boolean = false) {
        Surface(onClick = { onJump(cell) }, enabled = enabled, shape = MaterialTheme.shapes.medium,
            color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.sheet_nav_jump, cell.address),
                    color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    review.firstError?.let { Destination(stringResource(R.string.sheet_axis_errors, review.errors), it, error = true) }
    if (review.low != null && review.high != null) {
        if (review.low.cell == review.high.cell) {
            Destination(stringResource(R.string.sheet_axis_value, review.low.value.stripTrailingZeros().toPlainString()), review.low.cell)
        } else {
            Destination(stringResource(R.string.sheet_axis_min, review.low.value.stripTrailingZeros().toPlainString()), review.low.cell)
            Destination(stringResource(R.string.sheet_axis_max, review.high.value.stripTrailingZeros().toPlainString()), review.high.cell)
        }
    }
}

@Composable
internal fun SheetReviewDialog(
    table: WorkspaceCsv, rows: IntRange, columns: IntRange, visibleRows: List<Int>,
    rule: HaloSheetEntryRule?, enabled: Boolean, failed: Boolean,
    onDismiss: () -> Unit, onChart: () -> Unit, onNote: () -> Unit, onJump: (HaloSheetCell) -> Unit,
    onFill: (WorkspaceCsvCommand.FillDown) -> Unit,
) {
    val start = HaloSheetCell(rows.first, columns.first)
    val end = HaloSheetCell(rows.last, columns.last)
    val review = key(table, rows, columns, visibleRows, rule) {
        produceState<SheetRangeReview?>(null) {
            value = withContext(Dispatchers.Default) { table.reviewRange(rows, columns, visibleRows, rule) }
        }
    }.value
    val fill = review?.preview
    var confirmReplace by remember(fill, rows, columns) { mutableStateOf(false) }
    if (confirmReplace && fill != null && fill.allowed && fill.replaced > 0) {
        AlertDialog(onDismissRequest = { if (enabled) confirmReplace = false },
            title = { Text(stringResource(R.string.sheet_axis_replace)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(start.address + ":" + end.address, fontFamily = FontFamily.Monospace)
                    Text(stringResource(R.string.sheet_fill_copy, rows.first + 1, fill.changed))
                    Text(stringResource(R.string.sheet_fill_replace, fill.replaced, fill.cleared),
                        color = MaterialTheme.colorScheme.error)
                    if (failed) Text(stringResource(R.string.file52_error), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(onClick = { onFill(WorkspaceCsvCommand.FillDown(rows.first, rows.last, columns.first, columns.last)) },
                    enabled = enabled, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.sheet_axis_confirm))
                }
            },
            dismissButton = {
                TextButton({ confirmReplace = false }, enabled = enabled) { Text(stringResource(android.R.string.cancel)) }
            })
        return
    }
    AlertDialog(onDismissRequest = { if (enabled) onDismiss() },
        title = { Text(start.address + ":" + end.address, fontFamily = FontFamily.Monospace) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (review == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    SheetStatistics(review, enabled, onJump)
                    OutlinedButton(onClick = onNote, modifier = Modifier.fillMaxWidth(), enabled = enabled &&
                        visibleRows.any { it in rows }) {
                        Text(stringResource(R.string.desk_sheet_note))
                    }
                    TextButton(onClick = onChart, enabled = enabled) {
                        HaloIcon(R.drawable.halo_control_chart, null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.sheet_range_chart, sheetColumnName(columns.last)))
                    }
                    HorizontalDivider()
                    Text(stringResource(R.string.sheet_fill), style = MaterialTheme.typography.titleMedium)
                    when {
                        review.hiddenRows > 0 -> Text(stringResource(R.string.sheet_fill_hidden, review.hiddenRows))
                        fill == null -> Text(stringResource(R.string.sheet_fill_more))
                        fill.limit -> Text(stringResource(R.string.sheet_fill_limit), color = MaterialTheme.colorScheme.error)
                        fill.invalid != null -> Text(stringResource(R.string.sheet_fill_invalid, fill.invalid.address),
                            color = MaterialTheme.colorScheme.error)
                        fill.changed == 0 -> Text(stringResource(R.string.sheet_fill_no_change))
                        else -> {
                            Text(stringResource(R.string.sheet_fill_copy, rows.first + 1, fill.changed))
                            Text(fill.sample, fontFamily = FontFamily.Monospace, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            if (fill.replaced > 0) Text(stringResource(R.string.sheet_fill_replace, fill.replaced, fill.cleared),
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                if (failed) Text(stringResource(R.string.file52_error), color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = {
            if (fill?.allowed == true) Button({
                if (fill.replaced > 0) confirmReplace = true
                else onFill(WorkspaceCsvCommand.FillDown(rows.first, rows.last, columns.first, columns.last))
            }, enabled = enabled) { Text(stringResource(R.string.sheet_fill)) }
        }, dismissButton = {
            TextButton(onDismiss, enabled = enabled) { Text(stringResource(android.R.string.cancel)) }
        })
}
