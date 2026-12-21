package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.*
import com.halo.app.ui.icons.HaloIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class SheetAddressRange(val first: HaloSheetCell, val last: HaloSheetCell) {
    val rows get() = first.row..last.row
    val columns get() = first.column..last.column
    val address get() = first.address + ":" + last.address
    fun allVisible(visible: Set<Int>) = rows.all { it in visible }
}

internal fun sheetAddressRange(table: WorkspaceCsv, query: String): SheetAddressRange? {
    val endpoints = query.split(':', limit = 3)
    if (endpoints.size != 2) return null
    val a = sheetAddressTarget(table, endpoints.first()) ?: return null
    val b = sheetAddressTarget(table, endpoints.last()) ?: return null
    if (a == b) return null
    return SheetAddressRange(HaloSheetCell(minOf(a.row, b.row), minOf(a.column, b.column)),
        HaloSheetCell(maxOf(a.row, b.row), maxOf(a.column, b.column)))
}

internal enum class SheetIssue(val label: Int) {
    FORMULA(R.string.sheet_helper_formula), RULE(R.string.sheet_invalid_rule),
}

internal fun sheetIssue(raw: String, displayed: String, location: HaloSheetCell, rule: HaloSheetEntryRule?): SheetIssue? =
    when {
        raw.startsWith('=') && displayed == "#ERROR" -> SheetIssue.FORMULA
        rule != null && location.column == rule.column && (!rule.header || location.row > 0) &&
            !rule.accepts(displayed) -> SheetIssue.RULE
        else -> null
    }

/** Search scope affects results, never references in the formula evaluator. */
internal suspend fun findSheetIssues(table: WorkspaceCsv, rule: HaloSheetEntryRule?,
    allowedRows: Set<Int>? = null): List<SheetMatch> {
    val results = ArrayList<SheetMatch>()
    val grid = HaloSheetFormulas(table)
    for ((row, cells) in table.rows.withIndex()) {
        currentCoroutineContext().ensureActive()
        if (allowedRows != null && row !in allowedRows) continue
        for ((column, raw) in cells.withIndex()) {
            if (!raw.startsWith('=') && column != rule?.column) continue
            currentCoroutineContext().ensureActive()
            val location = HaloSheetCell(row, column)
            val display = grid.display(row, column)
            val issue = sheetIssue(raw, display, location, rule) ?: continue
            results += SheetMatch(location, raw.take(180), display.take(180), issue)
        }
    }
    return results
}

/** Validate a temporary draft through the same bounded CSV, formula and rule implementations as SetCell. */
internal data class SheetCellCheck(
    val changed: Boolean, val calculation: String? = null, val issue: SheetIssue? = null, val limit: Boolean = false,
) {
    val canSave get() = changed && issue == null && !limit
}

internal fun checkSheetCell(table: WorkspaceCsv, location: HaloSheetCell, value: String,
    rule: HaloSheetEntryRule?): SheetCellCheck {
    val original = table.rows.getOrNull(location.row)?.getOrNull(location.column).orEmpty()
    val changed = original != value
    val next = try {
        if (!changed) table else table.set(location.row, location.column, value).also { it.encode() }
    } catch (_: IllegalArgumentException) {
        return SheetCellCheck(changed, limit = true)
    } catch (_: java.nio.charset.CharacterCodingException) {
        return SheetCellCheck(changed, limit = true)
    }
    val result = if (value.startsWith('=')) HaloSheetFormulas(next).display(location.row, location.column) else null
    return SheetCellCheck(changed, result, sheetIssue(value, result ?: value, location, rule))
}

/** A filter can change membership as soon as a value is saved. Never advance through a filtered sheet. */
internal fun nextSheetEntry(table: WorkspaceCsv, location: HaloSheetCell, filter: String): HaloSheetCell? =
    location.copy(row = location.row + 1).takeIf {
        filter.isBlank() && it.row in table.rows.indices && it.column in table.rows[it.row].indices
    }

internal fun sheetFormulaTarget(cursor: HaloSheetCell?, visible: List<Int>, header: Boolean,
    rowCount: Int, column: Int): HaloSheetCell? = cursor?.takeIf { it.row in visible }
    ?: visible.firstOrNull { !header || rowCount == 1 || it > 0 }?.let { HaloSheetCell(it, column) }

@Composable
internal fun SheetAdvanceChoice(next: HaloSheetCell, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(stringResource(R.string.sheet_helper_next, next.address), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun rememberSheetCellCheck(table: WorkspaceCsv, location: HaloSheetCell, draft: String?,
    rule: HaloSheetEntryRule?): SheetCellCheck? = key(table, location, draft, rule) {
    produceState<SheetCellCheck?>(null) {
        if (draft != null) {
            delay(100)
            value = withContext(Dispatchers.Default) { checkSheetCell(table, location, draft, rule) }
        }
    }.value
}

@Composable
internal fun SheetDraftChanges(original: String, draft: String, enabled: Boolean, onRestore: () -> Unit) {
    if (original == draft) return
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (draft.isEmpty()) R.string.sheet_helper_clearing else R.string.sheet_helper_original),
                    color = if (draft.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge)
                Text(original.ifEmpty { stringResource(R.string.sheet_nav_blank) }, fontFamily = FontFamily.Monospace,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(onClick = onRestore, enabled = enabled) {
                HaloIcon(R.drawable.halo_ic_undo, stringResource(R.string.sheet_helper_restore))
            }
        }
    }
}

@Composable
internal fun SheetSelectionSummary(table: WorkspaceCsv, first: HaloSheetCell, last: HaloSheetCell, visible: List<Int>) {
    val review = key(table, first, last, visible) {
        produceState<SheetRangeReview?>(null) {
            delay(100)
            value = withContext(Dispatchers.Default) {
                table.reviewRange(minOf(first.row, last.row)..maxOf(first.row, last.row),
                    minOf(first.column, last.column)..maxOf(first.column, last.column), visible, null, withFill = false)
            }
        }
    }.value
    val summary = when {
        review == null -> stringResource(R.string.beta_adjust_corner)
        review.numeric == 0 -> stringResource(R.string.sheet_range_count, 0)
        else -> stringResource(R.string.sheet_helper_summary, review.numeric, review.sum)
    }
    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
