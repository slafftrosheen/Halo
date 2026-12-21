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
    val answer = table.calculate(selection.column, false, SheetCalculation.TOTAL, displayed = true, selected = selection.rows.toSet())
    return SheetChartData(selection, answer.numbers)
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
        val now = System.currentTimeMillis()
        val blocks = chart.reportBlocks(kind, labels, now)
        check(text.documents.commit(note.id, 1, blocks, title, pageSettings = NotePageSettings(
            header = title, pageNumbers = NotePageNumbers.FOOTER_RIGHT)) is CommitOutcome.Committed)
        val saved = requireNotNull(text.documents.load(note.id))
        val result = receipt(saved.noteId, saved.revision, chart, kind, true)
        database.workspaceContextDao().provenance(ObjectProvenance(saved.noteId, selection.noteId, selection.revision.toString(),
            JSONObject(result.toString()).put("calculatedAt", now).put("computedIds", JSONArray(blocks.map { it.id })).put("labels", JSONObject(labels.fields())).put("tableBlockId", blocks.last().id).put("operation", "sheet-chart-report-v1").put("sheetReportKey", key(selection, kind, labels)).toString()))
        result
    }

    /** Creation receipt stays immutable so an old interrupted save can still be reconciled. */
    suspend fun compare(reportId: String): ReportComparison? = database.withTransaction {
        val origin = database.workspaceContextDao().provenanceFor(reportId) ?: return@withTransaction null
        val meta = JSONObject(origin.metadata)
        if (meta.optString("operation") != "sheet-chart-report-v1") return@withTransaction null
        check(policy?.permitsObject(origin.sourceId, true) != false && policy?.permitsObject(reportId, true) != false)
        val report = requireNotNull(text.documents.load(reportId))
        check(report.lifecycle == WorkspaceLifecycle.ACTIVE)
        val source = requireNotNull(text.get(origin.sourceId))
        check(source.format == WorkspaceTextFormat.CSV)
        val data = meta.optJSONObject("lastSnapshot") ?: meta.getJSONObject("source")
        val rows = data.getJSONArray("rows")
        val selection = SheetChartSelection(origin.sourceId, data.getLong("revision"), data.getInt("column"),
            List(rows.length()) { rows.getInt(it) })
        val points = data.getJSONArray("points")
        val previous = SheetChartData(selection, List(points.length()) {
            val p = points.getJSONObject(it)
            SheetNumber(p.getInt("row"), p.getString("value").toBigDecimal())
        })
        val latest = sheetChartData(WorkspaceCsv.parse(source.text), selection.copy(revision = source.revision))
        val labels = meta.getJSONObject("labels")
        ReportComparison(reportId, report.revision, previous, latest, SheetChartKind.valueOf(meta.getString("chartKind")),
            SheetReportLabels(labels.optString("chartTitle").ifEmpty { null }, labels.optString("seriesName").ifEmpty { null }),
            meta.optLong("calculatedAt", 0), meta.optJSONArray("computedIds")?.let { ids -> List(ids.length()) { ids.getString(it) } }.orEmpty())
    }

    suspend fun refresh(expected: ReportComparison, authorize: () -> Unit) = database.withTransaction {
        authorize()
        val current = requireNotNull(compare(expected.id))
        check(current == expected && current.canRefresh)
        val report = requireNotNull(text.documents.load(current.id))
        val origin = requireNotNull(database.workspaceContextDao().provenanceFor(current.id))
        val now = System.currentTimeMillis()
        val before = current.previous.reportBlocks(current.kind, current.labels, current.timestamp)
        val after = current.latest.reportBlocks(current.kind, current.labels, now)
        check(current.blockIds.distinct().size == before.size)
        val blocks = report.blocks.map { block ->
            val idx = current.blockIds.indexOf(block.id)
            if (idx < 0) block else {
                check(block.text == before[idx].text && block.type == before[idx].type && block.language == before[idx].language)
                block.copy(text = after[idx].text)
            }
        }
        check(blocks.count { it.id in current.blockIds } == before.size)
        authorize()
        check(text.documents.commit(current.id, current.revision, blocks, report.title,
            pageSettings = report.pageSettings) is CommitOutcome.Committed)
        val updated = JSONObject(origin.metadata).put("lastSnapshot", current.latest.json()).put("calculatedAt", now)
        database.workspaceContextDao().provenance(origin.copy(metadata = updated.toString()))
        authorize()
    }

    private fun receipt(id: String, revision: Long, chart: SheetChartData, kind: SheetChartKind, created: Boolean) =
        JSONObject().put("reportId", id).put("reportRevision", revision).put("source", chart.json())
            .put("chartKind", kind.name).put("created", created)
}

internal data class ReportComparison(
    val id: String, val revision: Long, val previous: SheetChartData, val latest: SheetChartData,
    val kind: SheetChartKind, val labels: SheetReportLabels, val timestamp: Long, val blockIds: List<String>,
) {
    val changed get() = previous.selection.revision != latest.selection.revision
    val canRefresh get() = changed && timestamp > 0 && blockIds.size == 5 && latest.points.isNotEmpty()
}
