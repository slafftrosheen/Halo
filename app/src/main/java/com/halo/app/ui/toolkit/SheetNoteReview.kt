@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.NoteCell
import com.halo.app.data.notebook.WorkspaceLifecycle
import com.halo.app.data.workspace.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.*
import com.halo.app.ui.screens.notebook.NoteInstrumentTable
import com.halo.app.ui.workspace.WorkspaceFileToolsViewModel
import kotlinx.coroutines.*

/** A rotation may change the visible filter, so retain the reviewed absolute row list separately. */
internal class SheetNoteDraft(document: WorkspaceTextDocument, val rows: List<Int>, val columns: IntRange,
    val skipped: Int, useFirst: Boolean, showFormulas: Boolean, val lease: HaloRecordAuthority) {
    val id = document.id
    val revision = document.revision
    val range = HaloSheetCell(rows.first(), columns.first).address + ":" +
        HaloSheetCell(rows.last(), columns.last).address
    var title by mutableStateOf(document.document.title.trim().take(91).dropLastWhile { it.isHighSurrogate() } + " · " + range)
    var header by mutableStateOf(useFirst)
    var values by mutableStateOf(!showFormulas)
    var saved by mutableStateOf<SheetNoteReceipt?>(null)
    var failed by mutableStateOf(false)

    fun selection() = runCatching {
        SheetNoteSelection(id, revision, rows, columns.first, columns.last, header, values, title.trim())
    }.getOrNull()
}

@Composable
internal fun SheetNoteReview(model: WorkspaceFileToolsViewModel, draft: SheetNoteDraft,
    document: WorkspaceTextDocument?, busy: Boolean, open: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active = document?.id == draft.id && document.revision == draft.revision
    val selection = draft.selection()
    val receipt = draft.saved
    var invalid by remember(draft, selection, active) { mutableStateOf(false) }
    val preview = key(draft, selection, active) {
        produceState<SheetNoteTransfer?>(null) {
            if (active && selection != null && receipt == null) try {
                draft.lease.verify(context, Graph.haloPause)
                val result = model.tools.text.previewRangeNote(selection)
                draft.lease.verify(context, Graph.haloPause)
                value = result
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { invalid = true }
        }
    }.value
    fun close() { if (!busy && model.rangeNote.value === draft) model.rangeNote.value = null }
    EditorReview(stringResource(R.string.desk_sheet_note), ::close,
        if (receipt == null) stringResource(R.string.desk_make_note) else stringResource(R.string.desk_open_note),
        enabled = receipt != null || active && preview != null, busy = busy, onApply = {
            if (receipt != null) {
                scope.launch {
                    try {
                        draft.lease.verify(context, Graph.haloPause)
                        val note = requireNotNull(model.tools.text.documents.load(receipt.noteId))
                        check(note.lifecycle == WorkspaceLifecycle.ACTIVE && note.revision == receipt.revision)
                        draft.lease.verify(context, Graph.haloPause)
                        if (model.rangeNote.value === draft) {
                            close()
                            open("notebook/note/${android.net.Uri.encode(receipt.noteId)}")
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { draft.failed = true }
                }
            } else if (active && preview != null && draft.selection() == preview.selection) {
                model.saveRangeNote(draft, preview)
            }
        }) {
        if (receipt == null) {
            Text(draft.range + "  ·  " + stringResource(R.string.desk_grid_size, draft.rows.size, draft.columns.count()),
                style = MaterialTheme.typography.titleSmall)
            if (draft.skipped > 0) Text(stringResource(R.string.desk_rows_skipped, draft.skipped),
                color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.desk_range_copy), style = MaterialTheme.typography.bodyMedium)
            HaloTextField(draft.title, { draft.title = it; draft.failed = false },
                kind = VoiceFieldKind.SHORT, maxChars = 120, singleLine = true,
                label = { Text(uiText("Title")) }, clearable = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            EditorActions {
                FilterChip(draft.header, { draft.header = !draft.header; draft.failed = false }, enabled = !busy,
                    label = { Text(stringResource(R.string.desk_first_header)) }, modifier = Modifier.heightIn(min = 48.dp))
            }
            if (preview == null || preview.formulas > 0) EditorActions {
                FilterChip(draft.values, { draft.values = true; draft.failed = false }, enabled = !busy,
                    label = { Text(stringResource(R.string.desk_cell_values)) }, modifier = Modifier.heightIn(min = 48.dp))
                FilterChip(!draft.values, { draft.values = false; draft.failed = false }, enabled = !busy,
                    label = { Text(stringResource(R.string.desk_cell_formulas)) }, modifier = Modifier.heightIn(min = 48.dp))
            }
            when {
                !active -> Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
                draft.title.isBlank() -> Unit
                invalid || selection == null -> {
                    Text(stringResource(R.string.desk_range_limit), color = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.desk_table_limit))
                }
                preview == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> {
                    val table = preview.table
                    var cursor by remember(draft, draft.header) { mutableStateOf<NoteCell?>(null) }
                    NoteInstrumentTable(table, cursor, { cursor = it }, pageSize = 6)
                    cursor?.let { cell ->
                        val row = draft.rows.getOrNull(cell.row - if (draft.header) 0 else 1)
                        val column = draft.columns.first + cell.column
                        val address = if (row == null) sheetColumnName(column) else HaloSheetCell(row, column).address
                        Text("$address   →   ${cell.name}", fontFamily = FontFamily.Monospace)
                        SelectionContainer { Text(table[cell]) }
                    }
                }
            }
        } else {
            Text(draft.title.trim(), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(if (receipt.created) R.string.desk_range_saved else R.string.desk_range_exists))
        }
        if (draft.failed) Text(stringResource(if (receipt == null) R.string.desk_range_failed else R.string.editor_changed),
            color = MaterialTheme.colorScheme.error)
    }
}
