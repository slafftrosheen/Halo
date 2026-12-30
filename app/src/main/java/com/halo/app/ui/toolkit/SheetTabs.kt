package com.halo.app.ui.toolkit

import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import com.halo.app.R
import com.halo.app.data.notebook.WorkspaceObject
import com.halo.app.data.workspace.HaloSheetCell
import com.halo.app.data.workspace.WorkspaceCsv
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.*

/** Only this screen's live session retains filters. Never persist search terms or old cell contents. */
internal data class SheetTab(
    val revision: Long, val column: Int, val cell: HaloSheetCell?, val anchor: HaloSheetCell?,
    val selecting: Boolean, val formulas: Boolean, val filter: String, val header: Boolean?,
) {
    val label: String? get() = cell?.let { active ->
        if (selecting && anchor != null) "${anchor.address}:${active.address}" else active.address
    }
}

internal class SheetTabs : ViewModel() {
    private val saved = linkedMapOf<String, SheetTab>()

    fun keep(id: String, view: SheetTab) {
        if (saved[id] == view && saved.keys.lastOrNull() == id) return
        saved.remove(id)
        saved[id] = view
        if (saved.size > 12) saved.remove(saved.keys.first())
    }

    fun restore(id: String, revision: Long): SheetTab? = saved[id]?.takeIf { it.revision == revision }
    fun recent(): List<String> = saved.keys.toList().asReversed()
}

/** CSV on the tool shelf is scoped by visible rows. An unfiltered whole file keeps its exact bytes. */
internal fun sheetToolText(table: WorkspaceCsv, visibleRows: List<Int>, rows: IntRange, columns: IntRange): String {
    if (rows.isEmpty() || columns.isEmpty()) return ""
    return buildString {
        for (row in visibleRows) {
            if (row !in rows || row !in table.rows.indices) continue
            if (isNotEmpty()) append("\r\n")
            for (col in columns) {
                if (col != columns.first) append(',')
                val value = table.rows[row].getOrNull(col).orEmpty()
                append('"').append(value.replace("\"", "\"\"")).append('"')
            }
            // Pass an over-limit excerpt to the workbench, which blocks partial export.
            if (length > com.halo.app.cross.EXCERPT_LIMIT) break
        }
    }
}

internal fun Modifier.sheetTabKeys(enabled: Boolean, pick: () -> Unit, previous: () -> Unit): Modifier =
    onPreviewKeyEvent { key ->
        val event = key.nativeKeyEvent
        if (!enabled || !event.isCtrlPressed || event.isAltPressed || event.isMetaPressed ||
            event.keyCode != KeyEvent.KEYCODE_TAB) false else {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (event.isShiftPressed) pick() else previous()
            }
            true
        }
    }

@Composable
internal fun SheetTabStrip(
    current: String, sheets: List<WorkspaceObject>, tabs: SheetTabs, enabled: Boolean,
    choose: () -> Unit, open: (String) -> Unit,
) {
    val recent = remember(sheets, current) {
        val byId = sheets.associateBy { it.id.value }
        (listOf(current) + tabs.recent()).distinct().mapNotNull(byId::get)
    }
    EditorStrip(Modifier.semantics { isTraversalGroup = true }) {
        TextButton(choose, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            HaloIcon(R.drawable.halo_ic_grid_view, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.editor_sheet_tabs))
        }
        if (recent.size > 1) recent.forEach { sheet ->
            val id = sheet.id.value
            FilterChip(selected = id == current,
                onClick = { if (id == current) choose() else open(id) }, enabled = enabled,
                label = { Text(sheet.title.ifBlank { uiText("Untitled sheet") }, modifier = Modifier.widthIn(max = 180.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis) })
        }
    }
}

@Composable
internal fun SheetSwitcher(
    current: String?, sheets: List<WorkspaceObject>, tabs: SheetTabs,
    enabled: Boolean, close: () -> Unit, create: () -> Unit, open: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val recent = remember(current) { tabs.recent().withIndex().associate { it.value to it.index } }
    val rows = remember(sheets, recent, query) {
        sheets.filter { matchesTableTitle(it.title, query) }.sortedBy { recent[it.id.value] ?: Int.MAX_VALUE }
    }
    EditorReview(stringResource(R.string.editor_sheet_tabs), close) {
        OutlinedTextField(query, { query = it.take(100) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.instrument_sheet_find)) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton({ query = "" }) {
                    HaloIcon(R.drawable.ic_halo_action_close, uiText("Clear"))
                }
            })
        Text(stringResource(R.string.editor_sheet_restore), style = MaterialTheme.typography.bodySmall)
        OutlinedButton(create, enabled = enabled) { Text(stringResource(R.string.sheets_create)) }
        if (rows.isEmpty()) Text(stringResource(R.string.instrument_sheet_none))
        EditorResultPage(rows) { item ->
            val id = item.id.value
            val active = current == id
            Surface(onClick = { if (active) close() else open(id) }, enabled = enabled,
                shape = MaterialTheme.shapes.medium,
                color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().semantics { selected = active }) {
                Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title.ifBlank { uiText("Untitled sheet") }, style = MaterialTheme.typography.titleSmall)
                        if (id in recent) Text(stringResource(if (active) R.string.editor_sheet_current else R.string.editor_sheet_recent),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (active) HaloIcon(R.drawable.ic_halo_action_check, null)
                }
            }
        }
    }
}
