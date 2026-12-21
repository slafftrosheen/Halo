package com.halo.app.ui.cards

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val chartDecimal = Regex("""[+-]?(?:\d+(?:[.,]\d*)?|[.,]\d+)(?:[eE][+-]?\d+)?""")
internal fun String.chartNumber(): Double? = takeIf(chartDecimal::matches)?.replace(',', '.')?.toDoubleOrNull()?.takeIf(Double::isFinite)

internal fun HaloCardBody.Compare.series(column: Int) =
    rows.map { it.first() to requireNotNull(it[column].chartNumber()) }

// Console data is inert. Accept one complete, unquoted rectangular CSV only.
internal fun consoleChart(output: String): HaloCardBody.Compare? {
    if (output.length !in 1..16384 || '"' in output) return null
    val lines = output.trimEnd('\r', '\n').lines()
    if (lines.size !in 3..23) return null
    val cells = lines.map { line -> line.split(',').map(String::trim) }
    val header = cells.first()
    if (header.size !in 2..4 || header.distinct().size != header.size ||
        header.any { it.chartNumber() != null } || cells.any { row ->
            row.size != header.size || row.any { cell ->
                cell.length !in 1..48 || cell.any { it.isISOControl() || it.category == CharCategory.FORMAT }
            }
        }) return null
    val rows = cells.drop(1)
    if (rows.any { row -> row.drop(1).any { it.chartNumber() == null } }) return null
    return HaloCardBody.Compare(header, rows)
}

@Composable
internal fun SeriesPlot(table: HaloCardBody.Compare) {
    var selected by rememberSaveable(LocalChatTableOwner.current, table) { mutableIntStateOf(1) }
    val column = selected.coerceIn(1, table.columns.lastIndex)
    Text(table.columns.first() + " · " + table.columns[column], style = MaterialTheme.typography.labelLarge)
    if (table.columns.size > 2) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 1 until table.columns.size) {
                FilterChip(column == i, { selected = i }, {
                    Text(table.columns[i], Modifier.widthIn(max = 160.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                })
            }
        }
    }
    TablePlot(remember(table, column) { table.series(column) })
}
