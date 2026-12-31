package com.halo.app.ui.screens.notebook

import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.data.notebook.NoteTableAction.*
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.*

@Composable
internal fun NoteTableReview(model: NoteEditorViewModel, state: NoteEditorUiState, draft: NoteTableDraft,
    enabled: Boolean, canTransfer: Boolean, afterSave: (String) -> Unit) {
    val current = enabled && model.accepts(draft.target) && draft.current(state)
    if (draft.importing) {
        TableImport(draft, current)
        return
    }
    val table = draft.table
    val cell = draft.cell
    val inserting = draft.source == null
    val focus = remember { FocusRequester() }
    var follow by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<NoteTableAction?>(null) }
    LaunchedEffect(cell) {
        if (follow) {
            follow = false
            focus.requestFocus()
        }
    }
    fun step(amount: Int, addRow: Boolean = false) {
        val old = draft.cell
        draft.step(amount, addRow)
        follow = old != draft.cell
    }
    val removal = confirm
    if (removal != null) {
        val row = removal == REMOVE_ROW
        val entries = if (row) table.rows[cell.row] else table.rows.map { it[cell.column] }
        EditorReview(stringResource(if (row) R.string.desk_remove_row else R.string.desk_remove_column),
            { confirm = null }, uiText("Remove"), enabled = current, onApply = {
                if (current) { draft.edit(removal); confirm = null }
            }) {
            Text(stringResource(R.string.desk_review_delete))
            EditorResultPage(entries.mapIndexed { i, value ->
                val address = if (row) NoteCell(cell.row, i) else NoteCell(i, cell.column)
                address.name + "   " + value
            }) { Text(it) }
        }
        return
    }
    EditorReview(if (inserting) uiText("Insert table") else stringResource(R.string.desk_edit_table),
        { model.tableReview.value = null }, if (inserting) uiText("Insert") else stringResource(R.string.desk_review_apply),
        enabled = current && draft.changed && !draft.failed, onApply = {
            if (current && model.keepTable(draft)) model.uiState.value.selection?.blockId?.let(afterSave)
        }) {
        if (!current) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.desk_grid_size, table.bodyRows, table.width), Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge)
            IconButton(draft::undo, enabled = draft.canUndo) { HaloIcon(R.drawable.halo_ic_undo, uiText("Undo")) }
            IconButton(draft::redo, enabled = draft.canRedo) { HaloIcon(R.drawable.halo_ic_redo, uiText("Redo")) }
        }
        val header = if (cell.row == 0) stringResource(R.string.desk_header) else table.rows.first()[cell.column]
        val field = cell.name + if (header.isBlank()) "" else "  ·  " + header.take(32)
        key(cell) {
            HaloTextField(table[cell], { if (draft.cell == cell && current) draft.edit(SET_CELL, it) },
                kind = VoiceFieldKind.SHORT, maxChars = NoteTable.MAX_CELL, singleLine = true,
                label = { Text(field, maxLines = 1) }, clearable = true, enabled = current,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { step(1, true) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { key ->
                    val event = key.nativeKeyEvent
                    if (event.action != KeyEvent.ACTION_DOWN || event.isAltPressed) false else when {
                        event.keyCode == KeyEvent.KEYCODE_TAB -> { step(if (event.isShiftPressed) -1 else 1); true }
                        event.keyCode == KeyEvent.KEYCODE_ENTER -> { step(1, true); true }
                        (event.isCtrlPressed || event.isMetaPressed) && event.keyCode == KeyEvent.KEYCODE_Z -> {
                            if (event.isShiftPressed) draft.redo() else draft.undo()
                            true
                        }
                        else -> false
                    }
                })
        }
        if (draft.failed) Text(stringResource(R.string.desk_table_limit),
            color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        NoteInstrumentTable(table, cell, draft::focus, pageSize = 4)
        EditorStrip {
            for ((i, title) in listOf(R.string.desk_cells, R.string.desk_rows, R.string.desk_columns, R.string.desk_size).withIndex()) {
                FilterChip(draft.category == i, { draft.category = i }, label = { Text(stringResource(title)) },
                    modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        if (draft.category == 3) ResizeTable(draft, current)
        else EditTableActions(draft, current) { confirm = it }
        if (canTransfer && draft.source != null && !draft.changed) {
            OutlinedButton({
                if (current && model.startTableCopy(state, draft.source)) model.tableReview.value = null
            }, Modifier.fillMaxWidth(), enabled = current && state.status == SaveStatus.SAVED &&
                table.rows.any { row -> row.any(String::isNotBlank) }) {
                Text(stringResource(R.string.desk_table_copy))
            }
        }
        if (draft.changed && !inserting) {
            HorizontalDivider()
            Text(stringResource(R.string.desk_original_table), style = MaterialTheme.typography.titleSmall)
            var show by remember { mutableStateOf(false) }
            TextButton({ show = !show }) { Text(stringResource(if (show) R.string.desk_hide_original else R.string.desk_before)) }
            if (show) NoteInstrumentTable(draft.original, pageSize = 4)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditTableActions(draft: NoteTableDraft, current: Boolean, remove: (NoteTableAction) -> Unit) {
    val table = draft.table
    val at = draft.cell
    val r = at.row
    val c = at.column
    val rowSpace = table.bodyRows < NoteTable.MAX_ROWS
    val columnSpace = table.width < NoteTable.MAX_COLUMNS
    @Composable fun action(label: Int, kind: NoteTableAction, enabled: Boolean = true) {
        OutlinedButton(onClick = {
            if (kind == REMOVE_ROW || kind == REMOVE_COLUMN) remove(kind) else draft.edit(kind)
        }, enabled = current && enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(label)) }
    }
    EditorActions {
        when (draft.category) {
            0 -> {
                FilledTonalButton(onClick = { draft.importing = true }, enabled = current) {
                    Text(stringResource(R.string.desk_paste_table))
                }
                action(R.string.desk_add_row, INSERT_ROW, rowSpace)
                action(R.string.desk_add_column, INSERT_COLUMN, columnSpace)
                action(R.string.desk_flip_table, TRANSPOSE, table.height <= NoteTable.MAX_COLUMNS)
            }
            1 -> {
                action(R.string.desk_add_row, INSERT_ROW, rowSpace)
                action(R.string.desk_duplicate, COPY_ROW, rowSpace)
                action(R.string.desk_earlier, ROW_UP, r > 1)
                action(R.string.desk_later, ROW_DOWN, r in 1 until table.bodyRows)
                action(R.string.desk_remove_row, REMOVE_ROW, r > 0)
            }
            2 -> {
                action(R.string.desk_add_column, INSERT_COLUMN, columnSpace)
                action(R.string.desk_duplicate, COPY_COLUMN, columnSpace)
                action(R.string.desk_earlier, COLUMN_LEFT, c > 0)
                action(R.string.desk_later, COLUMN_RIGHT, c < table.width - 1)
                action(R.string.desk_remove_column, REMOVE_COLUMN, table.width > 1)
            }
        }
    }
    if (draft.category == 2) {
        Text(stringResource(R.string.desk_align_column), style = MaterialTheme.typography.labelLarge)
        EditorStrip {
            for ((align, label, action) in listOf(
                Triple(NoteColumn.LEFT, R.string.editor_anchor_left, ALIGN_LEFT),
                Triple(NoteColumn.CENTER, R.string.editor_anchor_center, ALIGN_CENTER),
                Triple(NoteColumn.RIGHT, R.string.editor_anchor_right, ALIGN_RIGHT))) {
                FilterChip(table.columns[c] == align, { draft.edit(action) }, enabled = current,
                    label = { Text(stringResource(label)) }, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        Text(stringResource(R.string.desk_sort_hint), style = MaterialTheme.typography.bodyMedium)
        EditorActions {
            action(R.string.desk_sort_asc, SORT_ASC, table.bodyRows > 1)
            action(R.string.desk_sort_desc, SORT_DESC, table.bodyRows > 1)
        }
    }
}

@Composable
private fun ResizeTable(draft: NoteTableDraft, ready: Boolean) {
    val source = draft.table
    var rows by remember(source) { mutableStateOf(source.bodyRows.toString()) }
    var columns by remember(source) { mutableStateOf(source.width.toString()) }
    val next = remember(rows, columns, source, draft.cell) {
        draft.resized(rows.toIntOrNull() ?: -1, columns.toIntOrNull() ?: -1)
    }
    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
    OutlinedTextField(rows, { rows = it.filter(Char::isDigit).take(2) }, keyboardOptions = keyboard, singleLine = true,
        label = { Text(stringResource(R.string.desk_body_count)) }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(columns, { columns = it.filter(Char::isDigit).take(2) }, keyboardOptions = keyboard, singleLine = true,
        label = { Text(uiText("Columns (1–20)")) }, modifier = Modifier.fillMaxWidth())
    if (next == null) Text(stringResource(R.string.desk_size_guard), color = MaterialTheme.colorScheme.error)
    OutlinedButton({ if (next != null) { draft.accept(next); draft.category = 0 } },
        enabled = ready && next != null && next.table != source) { Text(stringResource(R.string.desk_resize)) }
}

@Composable
private fun TableImport(draft: NoteTableDraft, current: Boolean) {
    val preview = remember(draft.paste, draft.format, draft.replace, draft.table, draft.cell) { draft.importPreview() }
    EditorReview(stringResource(R.string.desk_paste_table), { draft.importing = false },
        stringResource(R.string.desk_use_rows), enabled = current && preview != null, onApply = {
            if (current && preview != null) draft.accept(preview)
        }) {
        EditorStrip {
            for (file in NoteTableFormat.entries) FilterChip(file == draft.format, { draft.format = file },
                label = { Text(if (file == NoteTableFormat.MARKDOWN) "Markdown" else file.name) })
        }
        OutlinedTextField(draft.paste, { draft.paste = it }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.desk_paste_data)) }, minLines = 3, maxLines = 6)
        EditorStrip {
            FilterChip(!draft.replace, { draft.replace = false }, label = { Text(stringResource(R.string.desk_paste_at, draft.cell.name)) })
            FilterChip(draft.replace, { draft.replace = true }, label = { Text(stringResource(R.string.desk_replace_grid)) })
        }
        Text(stringResource(R.string.desk_paste_hint))
        if (preview != null) {
            Text(stringResource(R.string.desk_grid_size, preview.table.bodyRows, preview.table.width),
                style = MaterialTheme.typography.titleMedium)
            NoteInstrumentTable(preview.table, pageSize = 5)
        } else if (draft.paste.isNotBlank()) Text(stringResource(R.string.desk_table_limit), color = MaterialTheme.colorScheme.error)
    }
}
