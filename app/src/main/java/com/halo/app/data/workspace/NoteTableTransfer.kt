package com.halo.app.data.workspace

import com.halo.app.cross.DataGrid
import com.halo.app.data.notebook.NoteTable
import org.json.JSONObject

/** The CSV copy and editable sheet share one exact, literal projection. Only the chosen block
 * travels. The creation receipt records counts and identity, never cell contents. */
internal data class NoteTableTransfer(
    val rows: List<List<String>>,
    val csv: String,
    val escaped: Int,
) {
    fun metadata(blockId: String, request: String, editable: Boolean): String =
        JSONObject().put("operation", if (editable) "note-table-sheet-v1" else "note-table-csv-v1")
            .put("tableBlockId", blockId).put("noteTableRequest", request)
            .put("rows", rows.size).put("columns", rows.first().size).put("literalPrefixes", escaped).toString()

    companion object {
        fun from(table: NoteTable): NoteTableTransfer {
            val source = table.rows
            val data = DataGrid(source.first(), source.drop(1))
            val encoded = data.safeCsv().let { csv ->
                // Preserve a final single empty cell. A separator by itself ends the previous row.
                if (table.width == 1 && source.last().single().isEmpty()) csv + "\"\"" else csv
            }
            val decoded = WorkspaceCsv.parse(encoded).rows
            check(decoded.size == table.height && decoded.all { it.size == table.width })
            var escaped = 0
            decoded.forEachIndexed { row, values ->
                values.forEachIndexed { column, value ->
                    val before = source[row][column]
                    if (value != before) {
                        check(value == "'$before")
                        escaped++
                    }
                }
            }
            return NoteTableTransfer(decoded, encoded, escaped)
        }
    }
}
