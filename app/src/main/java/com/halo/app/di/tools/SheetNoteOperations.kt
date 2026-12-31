package com.halo.app.di.tools

import com.halo.app.data.notebook.NoteTable
import com.halo.app.data.workspace.*
import org.json.JSONArray
import org.json.JSONObject

/** One selection schema, an exact read projection, and a separate proof-bound write. */
internal object SheetNoteOperations {
    private val id = mapOf("type" to "string", "pattern" to WorkspaceActionIds.PATTERN)
    private val revision = mapOf("type" to "integer", "minimum" to 1, "maximum" to Int.MAX_VALUE)
    private val flag = mapOf("type" to "boolean")
    private val proof = mapOf("type" to "string", "pattern" to "^[a-f0-9]{64}$")
    private fun index(max: Int) = mapOf("type" to "integer", "minimum" to 0, "maximum" to max)
    private val rows = mapOf("type" to "array", "items" to index(WorkspaceCsv.MAX_ROWS - 1),
        "minItems" to 1, "maxItems" to NoteTable.MAX_ROWS + 1, "uniqueItems" to true)
    val source = mapOf<String, Any>("noteId" to id, "revision" to revision, "rows" to rows,
        "firstColumn" to index(WorkspaceCsv.MAX_COLUMNS - 1), "lastColumn" to index(WorkspaceCsv.MAX_COLUMNS - 1),
        "header" to flag, "displayed" to flag, "title" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 120))
    val preview = source + ("offset" to index(NoteTable.MAX_TEXT))
    val save = source + ("proof" to proof)

    fun receipt(write: Boolean): Map<String, Any> {
        val fields = mutableMapOf<String, Any>("noteId" to id, "revision" to revision, "proof" to proof)
        if (write) fields.putAll(mapOf("blockId" to id, "created" to flag, "sourceId" to id, "sourceRevision" to revision))
        else fields.putAll(mapOf("rows" to rows, "columns" to index(NoteTable.MAX_COLUMNS), "header" to flag,
            "displayed" to flag, "formulas" to index(1020), "offset" to index(NoteTable.MAX_TEXT),
            "markdown" to mapOf("type" to "string", "maxLength" to 2000), "hasMore" to flag, "nextOffset" to index(NoteTable.MAX_TEXT)))
        return mapOf("type" to "object", "properties" to fields, "required" to fields.keys.toList(), "additionalProperties" to false)
    }

    suspend fun apply(owner: WorkspaceTextDocuments, args: Map<String, *>, write: Boolean,
        integer: (Any?, Int, Int) -> Int, access: suspend (String) -> Unit): JSONObject {
        require(if (write) args.keys == save.keys else args.keys == preview.keys || args.keys == source.keys)
        val indices = args["rows"] as? List<*> ?: error("Choose rows")
        require(indices.size in 1..(NoteTable.MAX_ROWS + 1))
        val input = SheetNoteSelection(args["noteId"] as String, integer(args["revision"], 1, Int.MAX_VALUE).toLong(),
            indices.map { integer(it, 0, WorkspaceCsv.MAX_ROWS - 1) },
            integer(args["firstColumn"], 0, WorkspaceCsv.MAX_COLUMNS - 1), integer(args["lastColumn"], 0, WorkspaceCsv.MAX_COLUMNS - 1),
            args["header"] as Boolean, args["displayed"] as Boolean, args["title"] as String)
        access(input.noteId)
        if (write) {
            val token = args["proof"] as String
            val result = owner.saveRangeNote(input, token, access)
            return JSONObject().put("noteId", result.noteId).put("revision", result.revision).put("blockId", result.blockId)
                .put("created", result.created).put("proof", token)
                .put("sourceId", input.noteId).put("sourceRevision", input.revision)
        }
        val projection = owner.previewRangeNote(input)
        val text = projection.table.markdown
        val start = if ("offset" in args) integer(args["offset"], 0, text.length) else 0
        val page = text.editorExcerpt(start, 2000, 2600)
        val next = start + page.length
        access(input.noteId)
        return JSONObject().put("noteId", input.noteId).put("revision", input.revision).put("proof", projection.proof)
            .put("rows", JSONArray(input.rows)).put("columns", input.width).put("header", input.header)
            .put("displayed", input.displayed).put("formulas", projection.formulas)
            .put("markdown", page).put("offset", start).put("hasMore", next < text.length).put("nextOffset", next)
    }
}
