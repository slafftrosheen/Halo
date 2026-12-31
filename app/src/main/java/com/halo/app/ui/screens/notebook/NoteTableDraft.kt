package com.halo.app.ui.screens.notebook

import androidx.compose.runtime.*
import com.halo.app.data.notebook.*

/** Lives with this editor, survives configuration changes, never enters the Activity bundle, a
 * clipboard or a provider. The document owner receives exactly one reviewed command. */
internal class NoteTableDraft(val target: NoteInsertTarget, val source: NoteBlock?,
    val original: NoteTable = source?.let { requireNotNull(it.editableTable()) } ?: NoteTable.empty(),
    initial: NoteCell = NoteCell(0, 0),
) {
    private var snapshot by mutableStateOf(NoteTableChange(original, initial))
    val table get() = snapshot.table
    val cell get() = snapshot.cell
    val changed get() = source == null || table != original
    var importing by mutableStateOf(false)
    var paste by mutableStateOf("")
    var format by mutableStateOf(NoteTableFormat.TSV)
    var replace by mutableStateOf(source == null)
    var failed by mutableStateOf(false)
    var category by mutableIntStateOf(0)
    private val past = mutableStateListOf<NoteTableChange>()
    private val future = mutableStateListOf<NoteTableChange>()
    private var typing: NoteCell? = null
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun current(state: NoteEditorUiState) = if (source == null) state.blocks.size < DocumentReducer.MAX_BLOCKS
        else source in state.blocks && source.editableTable() == original

    fun focus(next: NoteCell) {
        if (next.row !in table.rows.indices || next.column !in table.columns.indices) return
        snapshot = snapshot.copy(cell = next)
        typing = null
        failed = false
    }

    fun step(amount: Int, addRow: Boolean = false) {
        val next = cell.row * table.width + cell.column + amount
        if (next == table.height * table.width && addRow && table.bodyRows < NoteTable.MAX_ROWS) {
            edit(NoteTableAction.INSERT_ROW)
        }
        if (next in 0 until table.height * table.width) focus(NoteCell(next / table.width, next % table.width))
    }

    fun undo() {
        if (past.isEmpty()) return
        future.add(snapshot)
        snapshot = past.removeAt(past.lastIndex)
        typing = null
        failed = false
    }

    fun redo() {
        if (future.isEmpty()) return
        past.add(snapshot)
        snapshot = future.removeAt(future.lastIndex)
        typing = null
        failed = false
    }

    private fun record(next: NoteTableChange, input: Boolean = false) {
        failed = false
        if (snapshot == next) return
        if (!input || typing != cell) {
            if (past.size == 24) past.removeAt(0)
            past.add(snapshot)
        }
        typing = if (input) cell else null
        future.clear()
        snapshot = next
    }

    fun edit(action: NoteTableAction, value: String = "") {
        val next = runCatching { table.change(action, cell, value) }.getOrNull()
        if (next == null) { failed = true; return }
        record(next, action == NoteTableAction.SET_CELL)
    }

    fun resized(dataRows: Int, width: Int): NoteTableChange? = runCatching {
        NoteTableChange(table.resize(dataRows, width), NoteCell(minOf(cell.row, dataRows), minOf(cell.column, width - 1)))
    }.getOrNull()

    fun importPreview(): NoteTableChange? = runCatching {
        if (replace) NoteTableChange(NoteTable.read(paste, format), NoteCell(0, 0))
        else table.change(NoteTableAction.PASTE, cell, paste, format)
    }.getOrNull()

    fun accept(next: NoteTableChange) {
        record(next)
        importing = false
        paste = ""
    }
}
