package com.halo.app.ui.toolkit

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.WorkspaceCsv
import com.halo.app.data.workspace.WorkspaceTextDocuments
import com.halo.app.ui.icons.HaloIcon

internal enum class SheetTemplate(@param:StringRes val label: Int, val fields: List<Int>) {
    LIST(R.string.sheet_template_list, listOf(R.string.sheets_header_name, R.string.sheets_header_amount)),
    EXPENSES(R.string.sheet_template_expenses, listOf(R.string.sheet_field_date, R.string.sheet_field_category, R.string.sheets_header_amount)),
    TASKS(R.string.sheet_template_tasks, listOf(R.string.sheet_field_task, R.string.sheet_field_status, R.string.sheet_field_due)),
    STOCK(R.string.sheet_template_stock, listOf(R.string.sheet_field_item, R.string.sheet_field_qty, R.string.sheet_field_price));

    fun initialCsv(text: (Int) -> String): String =
        WorkspaceCsv(listOf(fields.map(text), List(fields.size) { "" })).encode()
}

@Composable
internal fun SheetTemplatePicker(current: SheetTemplate, enabled: Boolean, choose: (SheetTemplate) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SheetTemplate.entries.forEach { option ->
            val selected = option == current
            val colors = MaterialTheme.colorScheme
            Surface(shape = MaterialTheme.shapes.medium,
                color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp)
                    .selectable(selected, enabled = enabled, role = Role.RadioButton) { choose(option) }
                    .padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RadioButton(selected, onClick = null, enabled = enabled)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(option.label), style = MaterialTheme.typography.titleSmall)
                        val names = option.fields.map { stringResource(it) }
                        Text(names.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
internal fun NewSheetDialog(enabled: Boolean, dismiss: () -> Unit, create: (String, String) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf(SheetTemplate.LIST) }
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(R.string.sheets_create)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.sheets_name)) }, enabled = enabled)
            SheetTemplatePicker(selected, enabled) { selected = it }
        }
    }, confirmButton = {
        Button({ create(title.trim(), selected.initialCsv { resources.getString(it) }) },
            enabled = title.isNotBlank() && enabled) { Text(stringResource(R.string.sheets_create)) }
    }, dismissButton = { TextButton(dismiss) { Text(stringResource(android.R.string.cancel)) } })
}

internal data class SheetCapacity(val addRow: Boolean, val addColumn: Boolean)

internal fun WorkspaceCsv.capacity(): SheetCapacity {
    val width = rows.maxOf { it.size }
    // A row adds one cell per column. A column also pads every ragged row up to the new width.
    return SheetCapacity(rows.size < WorkspaceCsv.MAX_ROWS && rows.sumOf { it.size } + width <= WorkspaceCsv.MAX_CELLS,
        width < WorkspaceCsv.MAX_COLUMNS && rows.size * (width + 1) <= WorkspaceCsv.MAX_CELLS)
}

internal fun sheetColumnWidth(available: Int, columns: Int, easy: Boolean): Int {
    val minimum = if (easy) 142 else 94
    // Fit complete columns at either end of the grid, including a typical three-field template.
    val visible = minOf(columns, available / minimum).coerceAtLeast(1)
    return (available / visible).coerceIn(minimum, 320)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SheetAppendControls(ready: Boolean, capacity: SheetCapacity, addRow: () -> Unit, addColumn: () -> Unit) {
    @Composable fun Append(@StringRes label: Int, @DrawableRes icon: Int, allowed: Boolean, action: () -> Unit) {
        OutlinedButton(action, enabled = ready && allowed, modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            HaloIcon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(label))
        }
    }
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Append(R.string.sheets_add_row, R.drawable.halo_control_add_row, capacity.addRow, addRow)
        Append(R.string.sheet_append_column, R.drawable.halo_control_add_column, capacity.addColumn, addColumn)
    }
}

@Composable
internal fun SheetHistoryActions(history: WorkspaceTextDocuments.HistoryStatus, ready: Boolean,
    undo: () -> Unit, redo: () -> Unit) {
    IconButton(undo, enabled = ready && history.canUndo) {
        HaloIcon(R.drawable.ic_halo_action_undo, stringResource(R.string.file52_undo))
    }
    IconButton(redo, enabled = ready && history.canRedo) {
        HaloIcon(R.drawable.ic_halo_action_redo, stringResource(R.string.file52_redo))
    }
}
