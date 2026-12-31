package com.halo.app.di.tools

import com.halo.app.data.notebook.*
import org.json.JSONObject
import java.util.UUID

/** An extension of the existing versioned Note operations. No alternate write path. */
internal object NoteStructureOperations {
    private val removals = setOf(NoteTableAction.REMOVE_COLUMN, NoteTableAction.REMOVE_ROW)
    private fun choices(names: List<String>) = mapOf("type" to "string", "enum" to names)
    private fun bounded(max: Int) = mapOf("type" to "integer", "minimum" to 0, "maximum" to max)
    private val identity = setOf("noteId", "version", "blockId")
    private val read = "halo_note_read_block"
    private val insert = "halo_note_insert_block"
    private val sectionKey = "sectionAction"
    private val formatKey = "tableFormat"
    private val actionKey = "tableAction"
    private val fields = setOf(actionKey, "tableRow", "tableColumn", formatKey, sectionKey)
    private val coordinates = mapOf("tableRow" to bounded(NoteTable.MAX_ROWS),
        "tableColumn" to bounded(NoteTable.MAX_COLUMNS - 1))
    private val formats = mapOf(formatKey to choices(NoteTableFormat.entries.map { it.name }))
    private val sectionActions = NoteSectionAction.entries.filter { it != NoteSectionAction.DUPLICATE }
    val sections = mapOf(sectionKey to choices(sectionActions.map { it.name }))
    val duplicate = mapOf(sectionKey to choices(listOf("DUPLICATE")))
    val preview = formats + coordinates + mapOf(actionKey to choices(NoteTableAction.entries.map { it.name }),
        sectionKey to choices(NoteSectionAction.entries.map { it.name }))
    val edit = formats + coordinates + mapOf(actionKey to choices(NoteTableAction.entries.filter {
        it != NoteTableAction.READ && it !in removals
    }.map { it.name }))
    val remove = coordinates + mapOf(actionKey to choices(removals.map { it.name }))
    val input = formats
    const val HELP = " Tables use zero-based tableRow (0 is header) and tableColumn. Supply both for cell, row, column, sort and alignment actions. SET_CELL needs literal text, PASTE also needs tableFormat (CSV, TSV or MARKDOWN). Values never execute. TRANSPOSE takes no coordinates. Keep the header when sorting. Never combine with other edits."

    data class Plan(val command: DocumentCommand?, val result: JSONObject)

    fun plan(name: String, args: Map<String, Any?>, saved: NotebookDocument, selected: NoteBlock?): Plan? {
        if (fields.none { it in args }) return null
        val preview = name == read
        val keyset = if (preview) args.keys - "offset" else args.keys
        fun integer(key: String): Int {
            val value = (args[key] as Number).toDouble()
            require(value.isFinite() && value in 0.0..12000.0 && value % 1 == 0.0)
            return value.toInt()
        }
        fun format() = NoteTableFormat.valueOf(args[formatKey] as String)
        fun text() = (args["text"] as String).also { require(it.length <= NoteTable.MAX_TEXT) }
        fun tableResult(table: NoteTable, cell: NoteCell, changed: Boolean, label: String): JSONObject {
            val json = JSONObject().put("tableAction", label).put("columns", table.width)
                .put("bodyRows", table.bodyRows).put("tableRow", cell.row).put("tableColumn", cell.column)
                .put("cell", cell.name).put("changed", changed)
            if (preview) {
                val offset = if ("offset" in args) integer("offset") else 0
                val source = table.markdown
                require(offset <= source.length && source.getOrNull(offset)?.isLowSurrogate() != true)
                val page = source.editorExcerpt(offset, 2000, 1420)
                json.put("tablePreview", page).put("offset", offset)
                    .put("literalPrefixes", com.halo.app.data.workspace.NoteTableTransfer.from(table).escaped)
                    .put("nextOffset", (offset + page.length).takeIf { it < source.length } ?: JSONObject.NULL)
                    .put("cellText", table[cell]).put("alignment", table.columns[cell.column].name)
            }
            return json
        }
        if (sectionKey in args) {
            require(args.keys == identity + sectionKey)
            val action = NoteSectionAction.valueOf(args[sectionKey] as String)
            require(preview || name == if (action == NoteSectionAction.DUPLICATE)
                "halo_note_duplicate_block" else "halo_note_move_block")
            val section = requireNotNull(NoteSectionEdit.prepare(saved.blocks, requireNotNull(selected).id, action) {
                UUID.randomUUID().toString()
            })
            val json = JSONObject().put(sectionKey, action.name).put("sourceBlockId", section.section.headingId)
                .put("sourcePosition", section.section.start).put("blockCount", section.section.blockCount)
                .put("resultPosition", section.result.position).put("headingLevel", section.result.type.headingLevel)
            if (!preview) json.put("blockId", section.focusId)
            return Plan(if (preview) null else DocumentCommand.ReplaceAll(section.after), json)
        }
        if (formatKey in args && actionKey !in args) {
            val anchor = if (preview) requireNotNull(selected).id else args["afterBlockId"] as? String
            if (preview) require(keyset == identity + setOf("text", formatKey))
            else {
                require(name == insert && args["blockType"] == "PARAGRAPH")
                require(keyset.all { it in setOf("noteId", "version", "afterBlockId", "blockType", "text", formatKey) })
                require("afterBlockId" !in args || anchor != null)
            }
            require(saved.blocks.size < DocumentReducer.MAX_BLOCKS)
            if (anchor != null) require(saved.blocks.any { it.id == anchor && !it.isPendingDeletion() })
            val table = NoteTable.read(text(), format())
            val command = if (preview) null else DocumentCommand.InsertBlock(anchor, NoteBlockType.PARAGRAPH, table.markdown)
            return Plan(command, tableResult(table, NoteCell(0, 0), true, "INSERT"))
        }
        val action = NoteTableAction.valueOf(args[actionKey] as String)
        require(preview || (action != NoteTableAction.READ && name == if (action in removals)
            "halo_note_delete_block" else "halo_note_edit_block"))
        val source = requireNotNull(selected)
        val table = if (action == NoteTableAction.READ) {
            require(source.type == NoteBlockType.PARAGRAPH && !source.isPendingDeletion())
            requireNotNull(NoteTable.parse(source.text))
        } else requireNotNull(source.editableTable())
        val keys = (identity + actionKey).toMutableSet()
        val at = if (action == NoteTableAction.TRANSPOSE ||
            action == NoteTableAction.READ && "tableRow" !in args && "tableColumn" !in args) NoteCell(0, 0)
        else {
            keys += coordinates.keys
            NoteCell(integer("tableRow"), integer("tableColumn"))
        }
        val value = if (action == NoteTableAction.SET_CELL || action == NoteTableAction.PASTE) {
            keys += "text"
            text()
        } else ""
        val file = if (action == NoteTableAction.PASTE) {
            keys += formatKey
            format()
        } else NoteTableFormat.TSV
        require(keyset == keys)
        val result = table.change(action, at, value, file)
        require(preview || result.table != table)
        val info = tableResult(result.table, result.cell, result.table != table, action.name)
            .put("blockId", source.id).put("editable", source.editableTable() != null)
        return Plan(if (preview) null else DocumentCommand.SetText(source.id, result.table.markdown), info)
    }
}
