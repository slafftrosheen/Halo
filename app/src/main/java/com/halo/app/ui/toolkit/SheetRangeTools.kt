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

@Composable
internal fun SheetRanges(
    document: WorkspaceTextDocument, table: WorkspaceCsv, selection: SheetAddressRange?,
    model: WorkspaceFileToolsViewModel, busy: Boolean, failed: Boolean,
    onClose: () -> Unit, onRange: (SheetAddressRange) -> Unit,
) {
    val original = remember { document }
    val stale = original.id != document.id || original.revision != document.revision
    var names by remember { mutableStateOf(model.tools.text.sheetBookmarks(original.id)) }
    var name by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf(selection?.address.orEmpty()) }
    var remove by remember { mutableStateOf<SheetBookmark?>(null) }
    var saving by remember { mutableStateOf(false) }
    val picked = sheetAddressRange(table, address.trim()) ?: sheetAddressTarget(table, address.trim())?.let {
        SheetAddressRange(it, it)
    }
    val candidate = picked?.let { range ->
        runCatching { SheetBookmark(name.trim(), range.rows.first, range.rows.last, range.columns.first, range.columns.last) }.getOrNull()
    }
    val duplicate = names.size >= 32 || names.any { it.name.equals(name.trim(), true) }
    fun save(item: SheetBookmark, delete: Boolean) {
        saving = true
        model.updateSheetBookmark(original, item, delete) {
            names = model.tools.text.sheetBookmarks(original.id)
            saving = false
            if (delete) remove = null else name = ""
        }
    }
    EditorReview(stringResource(R.string.editor_ranges), onClose, stringResource(
        if (remove != null) R.string.editor_range_remove else R.string.editor_range_add),
        enabled = !stale && (remove != null || candidate != null && !duplicate), busy = busy,
        onApply = { val item = remove ?: candidate
            if (item != null) save(item, remove != null) }) {
        if (stale) Text(stringResource(R.string.sheet_nav_stale), color = MaterialTheme.colorScheme.error)
        if (failed && saving) Text(stringResource(R.string.editor_range_error), color = MaterialTheme.colorScheme.error)
        val deleting = remove
        if (deleting != null) {
            Text(deleting.name, style = MaterialTheme.typography.titleMedium)
            Text(deleting.address, fontFamily = FontFamily.Monospace)
            TextButton({ remove = null }, enabled = !busy) { Text(uiText("Back")) }
            return@EditorReview
        }
        Text(stringResource(R.string.editor_range_hint), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(name, { name = it.take(48) }, Modifier.fillMaxWidth(), singleLine = true,
            enabled = !busy && !stale, label = { Text(stringResource(R.string.editor_range_name)) },
            isError = duplicate || name.isNotBlank() && picked != null && candidate == null)
        if (duplicate) Text(stringResource(R.string.editor_range_conflict), color = MaterialTheme.colorScheme.error)
        OutlinedTextField(address, { address = it.take(24) }, Modifier.fillMaxWidth(), singleLine = true,
            enabled = !busy && !stale, label = { Text(stringResource(R.string.editor_range)) },
            placeholder = { Text("B2:B8") }, isError = address.isNotBlank() && picked == null)
        if (picked == null) Text(stringResource(R.string.editor_range_pick), style = MaterialTheme.typography.bodySmall)
        for (item in names) {
            HorizontalDivider()
            val valid = item.fits(table)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton({
                    onRange(SheetAddressRange(HaloSheetCell(item.firstRow, item.firstColumn),
                        HaloSheetCell(item.lastRow, item.lastColumn)))
                }, modifier = Modifier.weight(1f), enabled = !busy && !stale && valid) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(item.name, style = MaterialTheme.typography.titleSmall)
                        Text(item.address, fontFamily = FontFamily.Monospace)
                        if (!valid) Text(stringResource(R.string.editor_range_broken))
                    }
                }
                TextButton({ remove = item }, enabled = !busy && !stale, modifier = Modifier.weight(.72f, false)) {
                    Text(stringResource(R.string.editor_range_remove))
                }
            }
        }
    }
}

@Composable
internal fun SheetBookmarkFormulas(bookmarks: List<SheetBookmark>, table: WorkspaceCsv, target: HaloSheetCell,
    enabled: Boolean, choose: (String) -> Unit) {
    val available = bookmarks.filter { it.fits(table) && (target.row !in it.firstRow..it.lastRow ||
        target.column !in it.firstColumn..it.lastColumn) }
    if (available.isEmpty()) return
    var picked by remember(available) { mutableStateOf<SheetBookmark?>(null) }
    Text(stringResource(R.string.editor_ranges), style = MaterialTheme.typography.labelLarge)
    EditorStrip {
        available.forEach { item ->
            FilterChip(selected = picked == item, onClick = { picked = item.takeUnless { picked == item } },
                enabled = enabled, label = { Text("${item.name} · ${item.address}", maxLines = 1) })
        }
    }
    picked?.let { item ->
        EditorStrip {
            for (function in listOf("SUM", "AVERAGE", "COUNT", "MIN", "MAX")) {
                AssistChip(onClick = { choose("=$function(${item.address})") }, enabled = enabled, label = { Text(function) })
            }
        }
    }
}

@Composable
internal fun SheetSplitText(
    document: WorkspaceTextDocument, table: WorkspaceCsv, column: Int, rows: Set<Int>,
    model: WorkspaceFileToolsViewModel, busy: Boolean, failed: Boolean,
    onClose: () -> Unit, onAdded: (HaloSheetCell) -> Unit,
) {
    val original = remember { document }
    val stale = original.id != document.id || original.revision != document.revision
    var separator by rememberSaveable { mutableStateOf(",") }
    var applying by remember { mutableStateOf(false) }
    val command = WorkspaceCsvCommand.SplitText(column, rows, separator)
    val result = key(command, table) {
        produceState<Result<SheetSplitPreview>?>(null) {
            value = withContext(Dispatchers.Default) { runCatching { table.splitText(command) } }
        }.value
    }
    val preview = result?.getOrNull()
    EditorReview(stringResource(R.string.editor_split), onClose, stringResource(R.string.editor_append_columns),
        enabled = !stale && preview != null, busy = busy, onApply = {
            if (preview != null) {
                applying = true
                model.editCsv(original.id, original.revision, command) {
                    onAdded(HaloSheetCell(preview.parts.keys.first(), preview.appendedAt))
                }
            }
        }) {
        Text(stringResource(R.string.editor_split_desc, sheetColumnName(column), rows.size))
        EditorStrip {
            for (token in listOf(",", ";", "|", "\t", " ", ":", "/", "-")) {
                FilterChip(token == separator, { separator = token }, enabled = !busy && !stale, label = {
                    Text(when (token) {
                        "\t" -> stringResource(R.string.editor_tab)
                        " " -> stringResource(R.string.editor_space)
                        else -> token
                    }, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
                }, modifier = Modifier.widthIn(min = 48.dp))
            }
        }
        when {
            stale -> Text(stringResource(R.string.sheet_nav_stale), color = MaterialTheme.colorScheme.error)
            failed && applying -> Text(stringResource(R.string.editor_range_error), color = MaterialTheme.colorScheme.error)
            result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            preview == null -> Text(stringResource(R.string.editor_split_failed), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                val list = remember(preview) { preview.parts.entries.toList() }
                EditorResultPage(list) { (row, cells) ->
                    Text("${HaloSheetCell(row, column).address}  ${table.rows[row][column]}",
                        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    EditorStrip {
                        cells.forEachIndexed { index, value ->
                            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                                Column(Modifier.padding(10.dp).widthIn(max = 220.dp)) {
                                    Text(HaloSheetCell(row, preview.appendedAt + index).address,
                                        style = MaterialTheme.typography.labelSmall)
                                    Text(value.ifBlank { "—" }, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
