package com.halo.app.data.workspace

import com.halo.app.data.notebook.NoteColumn
import com.halo.app.data.notebook.NoteTable
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** All coordinates refer to the unfiltered CSV. The caller lists visible rows explicitly.
 * No hidden row or remote formula is fetched to manufacture a heading. */
internal data class SheetNoteSelection(
    val noteId: String,
    val revision: Long,
    val rows: List<Int>,
    val firstColumn: Int,
    val lastColumn: Int,
    val header: Boolean,
    val displayed: Boolean,
    val title: String,
) {
    val width get() = lastColumn - firstColumn + 1
    val address get() = HaloSheetCell(rows.first(), firstColumn).address + ":" +
        HaloSheetCell(rows.last(), lastColumn).address

    init {
        require(WorkspaceActionIds.isValid(noteId) && revision > 0)
        require(title.isNotBlank() && title == title.trim() && title.length <= 120 && title.none(Char::isISOControl))
        require(firstColumn in 0 until WorkspaceCsv.MAX_COLUMNS && lastColumn in firstColumn until WorkspaceCsv.MAX_COLUMNS)
        require(width in 1..NoteTable.MAX_COLUMNS && rows.size in 1..(NoteTable.MAX_ROWS + if (header) 1 else 0))
        require(rows.all { it in 0 until WorkspaceCsv.MAX_ROWS } && rows.zipWithNext().all { (a, b) -> a < b })
    }

    fun project(csv: WorkspaceCsv): SheetNoteTransfer {
        require(rows.last() < csv.rows.size && lastColumn < csv.rows.maxOf { it.size })
        val formulas = HaloSheetFormulas(csv)
        var expressions = 0
        val data = rows.map { y ->
            (firstColumn..lastColumn).map { x ->
                val raw = csv.rows[y].getOrNull(x).orEmpty()
                if (raw.startsWith('=')) expressions++
                if (displayed) formulas.display(y, x) else raw
            }
        }
        require(data.any { row -> row.any { it.isNotBlank() } })
        val cells = if (header) data else listOf((firstColumn..lastColumn).map(::sheetColumnName)) + data
        val table = NoteTable(cells, List(width) { NoteColumn.PLAIN })
        require(NoteTable.parse(table.markdown) == table)
        val identity = JSONArray().put("sheet-range-v1").put(noteId).put(revision).put(JSONArray(rows))
            .put(firstColumn).put(lastColumn).put(header).put(displayed).put(title).put(table.markdown)
        val proof = MessageDigest.getInstance("SHA-256").digest(identity.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return SheetNoteTransfer(this, table, expressions, proof)
    }
}

internal data class SheetNoteTransfer(val selection: SheetNoteSelection, val table: NoteTable, val formulas: Int,
    val proof: String) {
    fun metadata(block: String): String = with(selection) {
        JSONObject().put("operation", "sheet-range-note-v1").put("sheetRangeProof", proof)
            .put("rows", JSONArray(rows)).put("firstColumn", firstColumn).put("lastColumn", lastColumn)
            .put("header", header).put("displayed", displayed).put("tableBlockId", block).toString()
    }
}

internal data class SheetNoteReceipt(val noteId: String, val revision: Long, val blockId: String, val created: Boolean)
