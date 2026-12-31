@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.data.workspace.NoteTableTransfer
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.data.workspace.WorkspaceTextDocument
import com.halo.app.data.workspace.WorkspaceTextFormat
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.*
import com.halo.app.ui.workspace.WorkspaceContinueButton
import com.halo.app.ui.workspace.WorkspaceExportButton
import java.util.UUID
import kotlinx.coroutines.*

internal class NoteTableOutput(state: NoteEditorUiState, val block: NoteBlock, val table: NoteTable) {
    val revision = state.revision
    val transfer = NoteTableTransfer.from(table)
    val sheetRequest = UUID.randomUUID().toString()
    val fileRequest = UUID.randomUUID().toString()
    var title by mutableStateOf(state.title.take(100).trimEnd().ifBlank { "Halo" })
    var editable by mutableStateOf(true)
    var busy by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var openedFailed by mutableStateOf(false)
    var sheet by mutableStateOf<WorkspaceTextDocument?>(null)
    var csv by mutableStateOf<WorkspaceFile?>(null)
    val saved get() = if (editable) sheet != null else csv != null

    fun current(state: NoteEditorUiState) = state.status == SaveStatus.SAVED && !state.isGenerating &&
        state.mode != EditorMode.SOURCE && !state.sourceDirty && state.revision == revision &&
        !state.recoveryPending && state.recoveryCandidate == null && state.blocks.any { it == block }

    fun save(scope: CoroutineScope, model: NoteEditorViewModel) {
        if (busy || saved || model.tableOutput.value !== this || !current(model.uiState.value)) return
        val targetSheet = editable
        val name = title.trim()
        busy = true
        failed = false
        scope.launch {
            try {
                fun access() {
                    check(Graph.kidsPreferences.loadedState.value && !Graph.kidsPreferences.enabled.value)
                    check(model.tableOutput.value === this@NoteTableOutput && current(model.uiState.value))
                }
                access()
                val owner = Graph.workspaceTextDocuments
                if (targetSheet) {
                    sheet = owner.createTableSheet(model.noteId, revision, block.id, name, sheetRequest) { access() }
                } else {
                    csv = owner.exportTable(model.noteId, revision, block.id, fileRequest) { access() }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }
}

@Composable
internal fun NoteTableCopyReview(model: NoteEditorViewModel, state: NoteEditorUiState, output: NoteTableOutput,
    navigate: (String, Long, Int, IntArray) -> Unit) {
    val scope = rememberCoroutineScope()
    val active = output.current(state)
    val editable = output.editable
    val busy = output.busy
    val table = output.table
    val label = if (editable) R.string.desk_new_sheet else R.string.desk_table_csv
    val canSave = active && (!editable || output.title.isNotBlank()) && table.rows.any { row -> row.any { it.isNotBlank() } }
    fun close() { if (!output.busy) model.tableOutput.value = null }
    EditorReview(stringResource(R.string.desk_table_copy), ::close,
        if (output.saved) null else stringResource(label), enabled = canSave,
        busy = busy, onApply = { model.saveTableCopy(output) }) {
        EditorActions {
            FilterChip(editable, { output.editable = true; output.failed = false }, enabled = !busy,
                label = { Text(uiText("Sheets")) })
            FilterChip(!editable, { output.editable = false; output.failed = false }, enabled = !busy,
                label = { Text("CSV") })
        }
        val sheet = output.sheet
        val file = output.csv
        when {
            editable && sheet != null -> {
                Text(sheet.document.title, style = MaterialTheme.typography.titleLarge)
                FilledTonalButton({
                    scope.launch {
                        try {
                            output.openedFailed = false
                            check(Graph.kidsPreferences.loadedState.value && !Graph.kidsPreferences.enabled.value)
                            val route = Graph.workspaceContinuity.sheetRoute(sheet.id, sheet.revision)
                            check(Graph.kidsPreferences.loadedState.value && !Graph.kidsPreferences.enabled.value)
                            if (model.tableOutput.value === output) {
                                close()
                                navigate(route, sheet.revision, 0, intArrayOf())
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { output.openedFailed = true }
                    }
                }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.desk_open_sheet)) }
                if (output.openedFailed) Text(stringResource(R.string.desk_sheet_saved), color = MaterialTheme.colorScheme.error)
            }
            !editable && file != null -> {
                Text(file.displayName, style = MaterialTheme.typography.titleLarge)
                WorkspaceExportButton(file)
                WorkspaceContinueButton(file.objectId.value, file.version)
            }
            else -> {
                if (editable) OutlinedTextField(output.title, { if (it.length <= 120) output.title = it },
                    Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                    label = { Text(stringResource(R.string.desk_sheet_name)) })
                Text(stringResource(R.string.desk_table_transfer), style = MaterialTheme.typography.bodyMedium)
                if (!active) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
                if (output.failed) Text(stringResource(R.string.note_export_failed), color = MaterialTheme.colorScheme.error)
            }
        }
        if (output.transfer.escaped > 0) Text(stringResource(R.string.desk_literal_count, output.transfer.escaped),
            color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.desk_grid_size, table.bodyRows, table.width), style = MaterialTheme.typography.labelLarge)
        NoteInstrumentTable(table, displayed = output.transfer.rows)
    }
}

@Composable
internal fun NoteTablesForCopy(model: NoteEditorViewModel, state: NoteEditorUiState, enabled: Boolean, onChoose: () -> Unit) {
    val tables = remember(state.blocks) { state.blocks.mapNotNull { block ->
        block.editableTable()?.takeIf { it.rows.any { row -> row.any(String::isNotBlank) } }?.let { block to it }
    } }
    if (tables.isEmpty()) return
    HorizontalDivider()
    Text(stringResource(R.string.desk_table_copy), style = MaterialTheme.typography.titleMedium)
    EditorResultPage(tables.withIndex().toList()) { (i, entry) ->
        val (block, table) = entry
        val name = table.rows.first().filter(String::isNotBlank).joinToString(" · ").take(80)
        OutlinedButton({
            if (model.startTableCopy(state, block)) onChoose()
        }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled) {
            Column(Modifier.fillMaxWidth()) {
                Text("${i + 1}  ·  " + stringResource(R.string.desk_grid_size, table.bodyRows, table.width))
                if (name.isNotBlank()) Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun NoteCopyChoices(model: NoteEditorViewModel, state: NoteEditorUiState, literal: WorkspaceTextFormat?,
    busy: Boolean, failed: Boolean, canTransfer: Boolean, onClose: () -> Unit, onEpub: (() -> Unit)?,
    onPdf: (() -> Unit)?, onCopy: (Long, WorkspaceTextFormat) -> Unit) {
    val expected = remember(model) { state.revision }
    val current = state.revision == expected && !state.isGenerating && !state.sourceDirty &&
        state.mode != EditorMode.SOURCE && state.status == SaveStatus.SAVED
    val enabled = current && !busy
    val formats = literal?.let(::listOf) ?: buildList {
        add(WorkspaceTextFormat.MARKDOWN)
        add(WorkspaceTextFormat.TXT)
        // The owner verifies the report's recorded block ID before exporting anything.
        if (state.blocks.count { it.type == NoteBlockType.CODE && it.language == "csv" } == 1) add(WorkspaceTextFormat.CSV)
    }
    EditorReview(stringResource(R.string.note_export_copy), onClose, busy = busy) {
        Text(state.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!current) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        if (failed) Text(stringResource(R.string.note_export_failed), color = MaterialTheme.colorScheme.error)
        if (literal == null && onPdf != null) FilledTonalButton(onPdf, Modifier.fillMaxWidth(), enabled = enabled) {
            Text(uiText("PDF · print layout"))
        }
        if (literal == null && onEpub != null) FilledTonalButton(onEpub, Modifier.fillMaxWidth(),
            enabled = enabled && state.blocks.any { !it.isPendingDeletion() && it.text.isNotBlank() }) {
            Text(stringResource(R.string.editor_epub_export))
        }
        Text(stringResource(R.string.note_export_format), style = MaterialTheme.typography.labelLarge)
        EditorActions {
            formats.forEach { format ->
                OutlinedButton({ onCopy(expected, format) }, Modifier.heightIn(min = 48.dp), enabled = enabled) {
                    Text(if (format == WorkspaceTextFormat.MARKDOWN) "Markdown" else format.extension.uppercase())
                }
            }
        }
        if (canTransfer && literal == null) NoteTablesForCopy(model, state, enabled, onClose)
    }
}
