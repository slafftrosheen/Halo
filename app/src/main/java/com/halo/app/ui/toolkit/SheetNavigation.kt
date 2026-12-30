package com.halo.app.ui.toolkit

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.halo.app.R
import com.halo.app.data.workspace.HaloSheetCell
import com.halo.app.data.workspace.HaloSheetEntryRule
import com.halo.app.data.workspace.HaloSheetFormulas
import com.halo.app.data.workspace.WorkspaceCsv
import com.halo.app.data.workspace.sheetColumnName
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloIcon
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class SheetMatch(val location: HaloSheetCell, val raw: String, val displayed: String,
    val issue: SheetIssue? = null)

/** Undo can temporarily remove the selected row or column and clamp both scroll states.
 * Reveal once when it comes back. Ordinary edits and manual scrolling must not recenter the grid. */
@Composable
internal fun RevealRestoredCell(selection: HaloSheetCell?, rows: Int, columns: Int,
    visibleRows: List<Int>, reveal: (HaloSheetCell) -> Unit) {
    val valid = selection != null && selection.row in 0 until rows && selection.column in 0 until columns
    var missing by remember(selection) { mutableStateOf(false) }
    LaunchedEffect(selection, valid) {
        if (selection == null) return@LaunchedEffect
        if (missing && valid && selection.row in visibleRows) {
            // Wait for the restored grid to publish its new horizontal and vertical bounds.
            withFrameNanos { }
            reveal(selection)
        }
        missing = !valid
    }
}

internal fun sheetAddressTarget(table: WorkspaceCsv, query: String): HaloSheetCell? =
    HaloSheetFormulas.parseCell(query.trim().uppercase(Locale.ROOT))?.takeIf {
        it.row in table.rows.indices && it.column < table.rows.maxOf { row -> row.size }
    }

// Each search owns its formula cache. The grid's cache stays on the UI thread.
internal suspend fun findSheetCells(table: WorkspaceCsv, query: String, allowedRows: Set<Int>? = null): List<SheetMatch> {
    val term = query.trim()
    if (term.isEmpty()) return emptyList()
    val formulas = HaloSheetFormulas(table)
    val results = ArrayList<SheetMatch>()
    val direct = sheetAddressTarget(table, term)
    table.rows.forEachIndexed { row, values ->
        currentCoroutineContext().ensureActive()
        if (allowedRows != null && row !in allowedRows) return@forEachIndexed
        values.forEachIndexed { col, raw ->
            if (raw.isNotEmpty()) {
                if (raw.startsWith('=')) currentCoroutineContext().ensureActive()
                val location = HaloSheetCell(row, col)
                val displayed = formulas.display(row, col)
                if (location != direct && (raw.contains(term, ignoreCase = true) || displayed.contains(term, ignoreCase = true))) {
                    results += SheetMatch(location, raw.take(180), displayed.take(180))
                }
            }
        }
    }
    return results
}

internal fun sheetRowIndex(row: Int, visible: List<Int>, frozen: Int): Int? {
    if (row !in visible) return null
    // The title/instruments and column headings are the first two list items.
    return if (row < frozen) 1 else 2 + visible.count { it >= frozen && it < row }
}

@Composable
internal fun SheetNavigator(
    table: WorkspaceCsv, activeColumn: Int, cursor: HaloSheetCell?, anchor: HaloSheetCell?,
    header: Boolean, filter: String, enabled: Boolean, onChoose: (Int) -> Unit, onFind: () -> Unit,
    onEdit: () -> Unit, onClearFilter: () -> Unit, onExitRange: () -> Unit,
    selecting: Boolean = anchor != null, onReview: () -> Unit = {}, visibleRows: List<Int>? = null,
    actions: @Composable () -> Unit = {},
) {
    var columnsOpen by remember(enabled) { mutableStateOf(false) }
    val name = if (header) table.rows.first().getOrNull(activeColumn).orEmpty() else ""
    val raw = cursor?.let { table.rows[it.row].getOrNull(it.column) }.orEmpty()
    val range = if (anchor != null && cursor != null)
        HaloSheetCell(minOf(anchor.row, cursor.row), minOf(anchor.column, cursor.column)).address + ":" +
            HaloSheetCell(maxOf(anchor.row, cursor.row), maxOf(anchor.column, cursor.column)).address
        else null
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
            if (filter.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                HaloIcon(R.drawable.ic_halo_action_filter, null, Modifier.padding(start = 8.dp).size(18.dp),
                    tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.sheet_nav_filtered, filter), Modifier.weight(1f).padding(start = 8.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                IconButton(onClick = onClearFilter, enabled = enabled) {
                    HaloIcon(R.drawable.ic_halo_action_close, stringResource(R.string.sheet_nav_clear))
                }
            }
            @Composable fun SelectionStatus(modifier: Modifier) {
                Column(modifier) {
                    Text(if (selecting && range == null) stringResource(R.string.sheet_select_range)
                        else range ?: cursor?.address ?: name.ifBlank { stringResource(R.string.sheet_nav_hint) },
                        style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (selecting && anchor != null && cursor != null && cursor != anchor && visibleRows != null) {
                        SheetSelectionSummary(table, anchor, cursor, visibleRows)
                    } else if (selecting) Text(stringResource(when {
                        anchor == null -> R.string.sheet_pick_start
                        cursor == null || cursor == anchor -> R.string.sheet_pick_end
                        else -> R.string.beta_adjust_corner
                    }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    else if (cursor != null) Text(raw.ifBlank { stringResource(R.string.sheet_nav_blank) },
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else Text(stringResource(R.string.sheet_axis_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Reserve the entire line for the formula or instructions when the actions crowd it out.
                val stacked = maxWidth < 320.dp || LocalDensity.current.fontScale > 1.25f
                Column {
                    if (stacked) SelectionStatus(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            FilledTonalButton(onClick = { columnsOpen = true }, modifier = Modifier.heightIn(min = 48.dp),
                                enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text(sheetColumnName(activeColumn), fontFamily = FontFamily.Monospace)
                                HaloIcon(R.drawable.halo_ic_chevron_down, stringResource(R.string.sheet_nav_column), Modifier.size(20.dp))
                            }
                            DropdownMenu(columnsOpen && enabled, { columnsOpen = false }) {
                                repeat(table.rows.maxOf { it.size }) { index ->
                                    val label = if (header) table.rows.first().getOrNull(index).orEmpty() else ""
                                    DropdownMenuItem(text = {
                                        Text(listOf(sheetColumnName(index), label).filter(String::isNotBlank).joinToString(" · "),
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }, modifier = Modifier.semantics { selected = index == activeColumn },
                                        trailingIcon = { if (index == activeColumn) HaloIcon(R.drawable.ic_halo_action_check, null) },
                                        onClick = { columnsOpen = false; onChoose(index) })
                                }
                            }
                        }
                        if (stacked) Spacer(Modifier.weight(1f))
                        else SelectionStatus(Modifier.weight(1f).padding(start = 8.dp))
                        if (selecting) IconButton(onClick = onExitRange, enabled = enabled) {
                            HaloIcon(R.drawable.ic_halo_action_close, stringResource(R.string.sheet_nav_exit_range))
                        } else if (cursor != null) IconButton(onClick = onEdit, enabled = enabled) {
                            HaloIcon(R.drawable.halo_control_edit, stringResource(R.string.sheet_nav_edit, cursor.address))
                        }
                        IconButton(onClick = onFind, enabled = enabled) {
                            HaloIcon(R.drawable.ic_halo_action_search, stringResource(R.string.sheet_nav_find))
                        }
                        if (!selecting) actions()
                    }
                }
            }
            if (selecting && range != null && cursor != anchor) {
                FilledTonalButton(onClick = onReview, enabled = enabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    HaloIcon(R.drawable.ic_halo_action_select_all, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.sheet_review_range))
                }
            }
        }
    }
}

@Composable
internal fun SheetFinder(table: WorkspaceCsv, visibleRows: List<Int>, enabled: Boolean,
    dismiss: () -> Unit, onJump: (HaloSheetCell) -> Unit) {
    SheetFinder(table, visibleRows, enabled, dismiss, null, null, onJump = onJump)
}

@Composable
internal fun SheetFinder(table: WorkspaceCsv, visibleRows: List<Int>, enabled: Boolean,
    dismiss: () -> Unit, rule: HaloSheetEntryRule?,
    onRange: ((SheetAddressRange) -> Unit)?, showIssues: Boolean = false, onJump: (HaloSheetCell) -> Unit) {
    var query by remember { mutableStateOf("") }
    var issuesOnly by remember(showIssues) { mutableStateOf(showIssues) }
    val term = query.trim()
    val visible = remember(visibleRows) { visibleRows.toHashSet() }
    val filtered = visible.size < table.rows.size
    var visibleOnly by remember(filtered) { mutableStateOf(false) }
    val scope = if (visibleOnly) visible else null
    val target = remember(term, table, scope) {
        sheetAddressTarget(table, term)?.takeIf { scope == null || it.row in scope }
    }
    val range = remember(term, table, scope, onRange != null) {
        if (onRange == null) null else sheetAddressRange(table, term)?.takeIf { scope == null || it.allVisible(scope) }
    }
    val matches = key(term, table, scope, issuesOnly, rule) {
        produceState<List<SheetMatch>?>(null) {
            if (issuesOnly) {
                value = withContext(Dispatchers.Default) { findSheetIssues(table, rule, scope) }
            } else if (term.isNotBlank()) {
                delay(180)
                value = withContext(Dispatchers.Default) { findSheetCells(table, term, scope) }
            }
        }
    }.value
    Dialog(onDismissRequest = dismiss) {
        val focus = LocalFocusManager.current
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.fillMaxWidth().heightIn(max = 540.dp).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.sheet_nav_find), Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = dismiss) { HaloIcon(R.drawable.ic_halo_action_close, stringResource(android.R.string.cancel)) }
                }
                // Only an explicit tap may clear the row filter. A keyboard search must never do so.
                val directJump = target?.takeIf { enabled && it.row in visible }
                val directRange = range?.takeIf { enabled && it.allVisible(visible) }
                HaloTextField(query, { query = it.take(100); issuesOnly = false }, VoiceFieldKind.SEARCH, Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = if (directJump == null && directRange == null) ImeAction.Search else ImeAction.Go),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() },
                        onGo = {
                            when {
                                directJump != null -> onJump(directJump)
                                directRange != null && onRange != null -> onRange(directRange)
                                else -> focus.clearFocus()
                            }
                        }),
                    label = { Text(stringResource(R.string.sheet_nav_query)) }, clearable = true, singleLine = true)
                val results = key(term, scope, issuesOnly) { rememberLazyListState() }
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = results,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (filtered) item("scope") {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(visibleOnly, role = Role.Checkbox, onValueChange = { visibleOnly = it }),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Checkbox(visibleOnly, onCheckedChange = null)
                            Text(stringResource(R.string.sheet_visible_only), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (target != null) item("direct") {
                        Button(onClick = { onJump(target) }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(if (target.row in visible) R.string.sheet_nav_jump
                                else R.string.sheet_nav_unhide, target.address))
                        }
                    }
                    if (range != null && onRange != null) item("range") {
                        Button(onClick = { onRange(range) }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            HaloIcon(R.drawable.ic_halo_action_select_all, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (range.allVisible(visible)) R.string.sheet_helper_select
                                else R.string.sheet_helper_unhide, range.address))
                        }
                    }
                    if (term.isBlank()) item("issues") {
                        OutlinedButton(onClick = { issuesOnly = !issuesOnly; focus.clearFocus() },
                            enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            contentPadding = PaddingValues(8.dp)) {
                            HaloIcon(if (issuesOnly) R.drawable.ic_halo_action_search else R.drawable.ic_halo_status_warning,
                                null, Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (issuesOnly) R.string.sheet_helper_search else R.string.sheet_helper_issues))
                        }
                    }
                    when {
                        term.isBlank() && !issuesOnly -> item {
                            Text(stringResource(if (onRange != null) R.string.sheet_helper_hint else R.string.sheet_nav_explain),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        matches == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        matches.isEmpty() && issuesOnly -> item {
                            Text(stringResource(if (visibleOnly) R.string.sheet_helper_visible_clean else R.string.sheet_helper_clean))
                        }
                        matches.isEmpty() && target == null && range == null -> item {
                            Text(stringResource(if (visibleOnly) R.string.sheet_visible_none else R.string.sheet_nav_none))
                            TextButton(onClick = { query = "" }) { Text(stringResource(R.string.find_clear)) }
                        }
                        matches.isNotEmpty() -> {
                            item { Text(stringResource(R.string.sheet_nav_count, matches.size),
                                Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.labelLarge) }
                            items(matches, key = { it.location.address }) { match ->
                                Surface(onClick = { onJump(match.location) }, enabled = enabled,
                                    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        Text(if (match.location.row in visible) match.location.address
                                            else stringResource(R.string.sheet_nav_unhide, match.location.address),
                                            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                                        if (match.issue != null) Text(stringResource(match.issue.label),
                                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                                        Text(match.displayed, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        if (match.raw != match.displayed) Text(match.raw, maxLines = 1, fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun SheetGridCell(location: HaloSheetCell, value: String, width: Int, numeric: Boolean, active: Boolean,
    invalid: Boolean, highlight: Boolean, enabled: Boolean, formulaError: Boolean = false,
    onStartRange: (() -> Unit)? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val spoken = value.ifBlank { stringResource(R.string.sheet_nav_blank) }
    val issue = when {
        formulaError -> stringResource(R.string.sheet_helper_formula)
        invalid -> stringResource(R.string.sheet_invalid_rule)
        else -> null
    }
    val outline = when {
        issue != null -> colors.error
        active -> colors.primary
        else -> colors.outlineVariant
    }
    val cell = Modifier.width(width.dp).heightIn(min = 48.dp)
        .semantics {
            contentDescription = "${location.address}, $spoken"
            selected = active
            if (issue != null) error(issue)
        }
        .then(if (highlight) Modifier.background(colors.tertiaryContainer) else Modifier)
        .then(if (active) Modifier.background(colors.primary.copy(alpha = .09f)) else Modifier)
        .border(if (active || issue != null) 2.dp else .5.dp, outline)
        .combinedClickable(enabled = enabled, role = Role.Button, onClick = onClick,
            onLongClick = onStartRange, onLongClickLabel = stringResource(R.string.sheet_helper_start_range, location.address))
        .padding(8.dp)
    @Composable fun Value(modifier: Modifier) {
        Text(value, modifier = modifier,
            color = if (highlight) colors.onTertiaryContainer else colors.onSurface,
            textAlign = if (numeric) TextAlign.End else TextAlign.Start,
            style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
            maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    if (issue != null && width >= 84) {
        Row(cell, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            HaloIcon(R.drawable.ic_halo_status_warning, null, Modifier.size(16.dp), tint = colors.error)
            Value(Modifier.weight(1f))
        }
    } else Value(cell)
}

@Composable
internal fun SheetAxisLabel(label: String, width: Int, active: Boolean,
    action: String? = null, enabled: Boolean = true, onReview: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    val interaction = if (action == null) Modifier else Modifier
        .semantics { contentDescription = action; selected = active }
        .clickable(enabled = enabled, role = Role.Button, onClick = onReview)
    Surface(Modifier.width(width.dp).heightIn(min = if (action == null) 34.dp else 48.dp).then(interaction),
        color = if (active) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace, maxLines = 1)
        }
    }
}

@Composable
internal fun SheetGridBand(columnCount: Int, pinnedColumns: Int, scroll: ScrollState,
    leading: @Composable () -> Unit, cell: @Composable (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        leading()
        repeat(pinnedColumns) { cell(it) }
        if (pinnedColumns < columnCount) {
            Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
                for (col in pinnedColumns until columnCount) cell(col)
            }
        }
    }
}
