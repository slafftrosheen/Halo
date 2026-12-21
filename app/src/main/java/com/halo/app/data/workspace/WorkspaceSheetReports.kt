package com.halo.app.data.workspace

import androidx.room.withTransaction
import com.halo.app.data.AppDatabase
import com.halo.app.data.ObjectProvenance
import com.halo.app.data.notebook.*
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest


internal enum class SheetChartKind { BAR, LINE }

/** Indices are absolute (never positions in a filtered grid). No implicit sort, header or truncation. */
internal data class SheetChartSelection(val noteId: String, val revision: Long, val column: Int, val rows: List<Int>) {
    init {
        require(WorkspaceActionIds.isValid(noteId) && revision > 0 && column in 0 until WorkspaceCsv.MAX_COLUMNS)
        require(rows.size in 1..MAX_ROWS && rows.all { it in 0 until WorkspaceCsv.MAX_ROWS } && rows.zipWithNext().all { (a,b) -> a < b })
    }
    companion object { const val MAX_ROWS = 40 }
}

internal data class SheetChartData(val selection: SheetChartSelection, val points: List<SheetNumber>) {
    fun json(): JSONObject = JSONObject().put("noteId", selection.noteId).put("revision", selection.revision)
        .put("column", selection.column).put("rows", JSONArray(selection.rows)).put("points", JSONArray().apply {
            points.forEach { put(JSONObject().put("row", it.row).put("value", it.value.toPlainString())) }
        })
}

internal fun sheetChartData(table: WorkspaceCsv, selection: SheetChartSelection): SheetChartData {
    require(selection.column < table.rows.maxOf { it.size } && selection.rows.all { it in table.rows.indices })
    val grid = HaloSheetFormulas(table)
    return SheetChartData(selection, selection.rows.mapNotNull { r -> sheetNumber(grid.display(r, selection.column))?.let { SheetNumber(r, it) } })
}

/** The editable document and its creation receipt are written in one Room transaction. */
internal class WorkspaceSheetReports(private val database: AppDatabase, private val text: WorkspaceTextDocuments,
    private val notes: NotebookRepository, private val policy: WorkspaceMediaAiPolicy?) {
    suspend fun preview(selection: SheetChartSelection): SheetChartData = database.withTransaction {
        val source = text.current(selection.noteId, selection.revision)
        require(source.format == WorkspaceTextFormat.CSV)
        sheetChartData(WorkspaceCsv.parse(source.text), selection)
    }

    // Look up a creation receipt by its original selection, not by title or current cell contents.
    private fun key(selection: SheetChartSelection, kind: SheetChartKind, labels: SheetReportLabels): String {
        val identity = "sheet-report:v1/${selection.noteId}/${selection.revision}/${selection.column}/${selection.rows.joinToString(",")}/${kind.name}"
        return MessageDigest.getInstance("SHA-256").digest((identity + labels.fields().entries.joinToString("") { "/${it.key}:${it.value.length}:${it.value}" }).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    suspend fun lookup(selection: SheetChartSelection, kind: SheetChartKind, labels: SheetReportLabels = SheetReportLabels()): JSONObject = database.withTransaction {
        val previous = database.workspaceContextDao().handoffResults("%\"sheetReportKey\":\"${key(selection, kind, labels)}\"%")
        if (previous.isEmpty()) return@withTransaction JSONObject().put("state", "NO_RECEIPT")
        val origin = previous.single()
        check(origin.sourceId == selection.noteId && origin.revision == selection.revision.toString())
        val saved = text.documents.load(origin.objectId)
        if (saved == null || saved.lifecycle != WorkspaceLifecycle.ACTIVE) return@withTransaction JSONObject().put("state", "UNAVAILABLE")
        JSONObject().put("state", "SAVED").put("reportId", saved.noteId).put("reportRevision", saved.revision)
    }

    suspend fun save(selection: SheetChartSelection, kind: SheetChartKind, labels: SheetReportLabels = SheetReportLabels()): JSONObject = database.withTransaction {
        val chart = preview(selection)
        require(chart.points.isNotEmpty()) { "No numeric cells in selection" }
        val old = lookup(selection, kind, labels)
        if (old.getString("state") == "SAVED") return@withTransaction receipt(old.getString("reportId"), old.getLong("reportRevision"), chart, kind, false)
        check(old.getString("state") == "NO_RECEIPT")
        val col = sheetColumnName(selection.column)
        val sourceTitle = requireNotNull(notes.getNote(selection.noteId)).title
        val title = labels.chartTitle ?: "${sourceTitle.take(85)} · $col · ${kind.name.lowercase(java.util.Locale.ROOT)} report"
        val note = notes.createNote(title = title)
        // A derived local note must not acquire cloud permission from the current mode's default.
        policy?.setAccess(note.id, if (policy.access(selection.noteId) == WorkspaceAiAccess.EXCLUDE_FROM_AI)
            WorkspaceAiAccess.EXCLUDE_FROM_AI else WorkspaceAiAccess.LOCAL_ONLY)
        val blocks = chart.reportBlocks(kind, labels)
        check(text.documents.commit(note.id, 1, blocks, title, pageSettings = NotePageSettings(
            header = title, pageNumbers = NotePageNumbers.FOOTER_RIGHT)) is CommitOutcome.Committed)
        val saved = requireNotNull(text.documents.load(note.id))
        val result = receipt(saved.noteId, saved.revision, chart, kind, true)
        database.workspaceContextDao().provenance(ObjectProvenance(saved.noteId, selection.noteId, selection.revision.toString(),
            JSONObject(result.toString()).put("labels", JSONObject(labels.fields())).put("tableBlockId", blocks.last().id).put("operation", "sheet-chart-report-v1").put("sheetReportKey", key(selection, kind, labels)).toString()))
        result
    }

    private fun receipt(id: String, revision: Long, chart: SheetChartData, kind: SheetChartKind, created: Boolean) =
        JSONObject().put("reportId", id).put("reportRevision", revision).put("source", chart.json())
            .put("chartKind", kind.name).put("created", created)
}
