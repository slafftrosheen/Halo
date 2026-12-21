package com.halo.app.data.workspace

import com.halo.app.data.notebook.*
import java.util.UUID
import kotlin.math.roundToInt

/** Optional, literal labels. These never change the selected source cells or supply their values. */
internal data class SheetReportLabels(val chartTitle: String? = null, val seriesName: String? = null) {
    init { for (label in listOfNotNull(chartTitle, seriesName)) {
        require(label.isNotBlank() && label == label.trim() && label.length <= 80 && label.none(Char::isISOControl))
        WorkspaceTextEncoding.validate(label)
    } }
    fun fields(): Map<String, String> = listOfNotNull(chartTitle?.let { "chartTitle" to it }, seriesName?.let { "seriesName" to it }).toMap()
}

/** Editable print-safe plot and a separate, machine-readable CSV table. Missing values stay missing. */
internal fun SheetChartData.reportBlocks(kind: SheetChartKind, labels: SheetReportLabels, calculatedAt: Long = System.currentTimeMillis()): List<NoteBlock> {
    val col = sheetColumnName(selection.column)
    val values = points.associate { it.row to it.value }
    val series = labels.seriesName ?: "Column $col"
    val low = minOf(0.0, points.minOf { it.value.toDouble() }); val high = maxOf(0.0, points.maxOf { it.value.toDouble() })
    fun level(value: Double, steps: Int) = if (low == high) 0 else ((value - low) / (high - low) * steps).roundToInt().coerceIn(0, steps)
    val plot = when (kind) {
        SheetChartKind.BAR -> selection.rows.joinToString("\n") { row ->
            val zero = level(0.0, 20); val end = values[row]?.let { level(it.toDouble(), 20) }
            "$col${row + 1}".padEnd(6) + (0..20).joinToString("") { x -> when {
                x == zero -> "│"; end != null && x in minOf(zero,end)..maxOf(zero,end) -> "█"; else -> " "
            } } + "  " + (values[row]?.toPlainString() ?: "—")
        }
        SheetChartKind.LINE -> {
            // Connect successive selected observations; a missing observation breaks the line.
            val grid = Array(8) { CharArray(selection.rows.size * 2 - 1) { ' ' } }
            var previous: Int? = null
            selection.rows.forEachIndexed { i, row ->
                val y = values[row]?.let { 7 - level(it.toDouble(), 7) }
                if (y != null) {
                    grid[y][2 * i] = '●'
                    previous?.let { p -> for (j in minOf(y,p)..maxOf(y,p)) grid[j][2*i-1] = if (p == y) '─' else '│' }
                }; previous = y
            }
            grid.joinToString("\n") { it.concatToString().trimEnd() } + "\nSelected cells, in table order →"
        }
    }
    // This header may be opened in a spreadsheet: never promote a display label to a formula.
    val literalSeries = if (series.first() in "=+-@") "'$series" else series
    val table = WorkspaceCsv(listOf(listOf("Cell", literalSeries)) + selection.rows.map { listOf("$col${it + 1}", values[it]?.toPlainString().orEmpty()) })
    val time = java.time.Instant.ofEpochMilli(calculatedAt).toString()
    val address = selection.rows.let { if (it.last() - it.first() + 1 == it.size) "$col${it.first()+1}:$col${it.last()+1}"
        else it.joinToString { row -> "$col${row+1}" } }
    val total = points.sumOf { it.value }.stripTrailingZeros().toPlainString()
    val snapshot = when (java.util.Locale.getDefault().language) {
        "ru" -> "Снимок"
        "lv" -> "Momentuzņēmums"
        "pl" -> "Migawka"
        else -> "Snapshot"
    }
    return listOf(NoteBlockType.PARAGRAPH to "$snapshot · ${selection.noteId} · v${selection.revision}\n$address · Σ $total · $time",
        NoteBlockType.HEADING_2 to "$series · ${kind.name}", NoteBlockType.CODE to plot,
        NoteBlockType.HEADING_2 to "Selected cells", NoteBlockType.CODE to table.encode()).mapIndexed { i, (type, text) ->
        NoteBlock(UUID.randomUUID().toString(), i, type, text, language = if (i == 4) "csv" else null)
    }
}
