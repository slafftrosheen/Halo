package com.halo.app.data.notebook

import com.halo.app.data.workspace.WorkspaceCsv
import java.util.Locale

internal enum class NoteColumn(val marker: String) {
    PLAIN("---"), LEFT(":---"), CENTER(":---:"), RIGHT("---:")
}

internal enum class NoteTableFormat { CSV, TSV, MARKDOWN }

internal enum class NoteTableAction {
    READ, SET_CELL, PASTE, INSERT_ROW, COPY_ROW, REMOVE_ROW, ROW_UP, ROW_DOWN,
    INSERT_COLUMN, COPY_COLUMN, REMOVE_COLUMN, COLUMN_LEFT, COLUMN_RIGHT,
    ALIGN_LEFT, ALIGN_CENTER, ALIGN_RIGHT, SORT_ASC, SORT_DESC, TRANSPOSE
}

internal data class NoteCell(val row: Int, val column: Int) {
    val name get() = ('A' + column).toString() + (row + 1)
}

internal data class NoteTableChange(val table: NoteTable, val cell: NoteCell)

/** The single source of truth is one ordinary Markdown paragraph. Nothing here evaluates a value
 * as a spreadsheet formula, renderer instruction or workspace reference. Row zero is the header. */
internal data class NoteTable(val rows: List<List<String>>, val columns: List<NoteColumn>) {
    val width get() = columns.size
    val height get() = rows.size
    val bodyRows get() = height - 1
    val markdown: String
    init {
        require(width in 1..MAX_COLUMNS && height in 1..MAX_ROWS + 1)
        require(rows.all { it.size == width && it.all(::validCell) })
        require(rows.sumOf { it.sumOf(String::length) } <= MAX_TEXT)
        fun line(row: List<String>) = row.joinToString(" | ", "| ", " |") { value ->
            value.replace("\\", "\\\\").replace("|", "\\|")
        }
        markdown = buildString {
            appendLine(line(rows.first()))
            append(line(columns.map { it.marker }))
            rows.drop(1).forEach { append('\n'); append(line(it)) }
        }
        require(markdown.length <= MAX_TEXT)
    }

    operator fun get(cell: NoteCell) = rows[cell.row][cell.column]

    /** Non-destructive shape changes. Removing non-empty cells requires explicit row/column edits. */
    fun resize(dataRows: Int, count: Int): NoteTable {
        require(dataRows in 0..MAX_ROWS && count in 1..MAX_COLUMNS)
        require(rows.drop(dataRows + 1).all { it.all(String::isEmpty) } &&
            rows.all { it.drop(count).all(String::isEmpty) })
        return NoteTable(List(dataRows + 1) { r ->
            List(count) { c -> rows.getOrNull(r)?.getOrNull(c).orEmpty() }
        }, List(count) { columns.getOrNull(it) ?: NoteColumn.PLAIN })
    }

    fun change(action: NoteTableAction, at: NoteCell, value: String = "",
        format: NoteTableFormat = NoteTableFormat.TSV): NoteTableChange {
        require(at.row in rows.indices && at.column in columns.indices)
        val r = at.row
        val c = at.column
        val data = rows.map { it.toMutableList() }.toMutableList()
        val alignment = columns.toMutableList()
        var target = at
        when (action) {
            NoteTableAction.READ -> return NoteTableChange(this, at)
            NoteTableAction.SET_CELL -> data[r][c] = value
            NoteTableAction.PASTE -> {
                val incoming = read(value, format)
                val expanded = resize(maxOf(bodyRows, r + incoming.bodyRows), maxOf(width, c + incoming.width))
                val result = expanded.rows.map { it.toMutableList() }
                for ((i, row) in incoming.rows.withIndex()) for ((j, text) in row.withIndex()) result[r + i][c + j] = text
                return NoteTableChange(NoteTable(result, expanded.columns), at)
            }
            NoteTableAction.INSERT_ROW, NoteTableAction.COPY_ROW -> {
                require(bodyRows < MAX_ROWS)
                data.add(r + 1, if (action == NoteTableAction.COPY_ROW) data[r].toMutableList() else MutableList(width) { "" })
                target = NoteCell(r + 1, c)
            }
            NoteTableAction.REMOVE_ROW -> {
                require(r > 0)
                data.removeAt(r)
                target = NoteCell(minOf(r, data.lastIndex), c)
            }
            NoteTableAction.ROW_UP, NoteTableAction.ROW_DOWN -> {
                val next = r + if (action == NoteTableAction.ROW_UP) -1 else 1
                require(r > 0 && next in 1..data.lastIndex)
                data.add(next, data.removeAt(r))
                target = NoteCell(next, c)
            }
            NoteTableAction.INSERT_COLUMN, NoteTableAction.COPY_COLUMN -> {
                require(width < MAX_COLUMNS)
                val copy = action == NoteTableAction.COPY_COLUMN
                data.forEach { row -> row.add(c + 1, if (copy) row[c] else "") }
                alignment.add(c + 1, if (copy) columns[c] else NoteColumn.PLAIN)
                target = NoteCell(r, c + 1)
            }
            NoteTableAction.REMOVE_COLUMN -> {
                require(width > 1)
                data.forEach { it.removeAt(c) }
                alignment.removeAt(c)
                target = NoteCell(r, minOf(c, alignment.lastIndex))
            }
            NoteTableAction.COLUMN_LEFT, NoteTableAction.COLUMN_RIGHT -> {
                val next = c + if (action == NoteTableAction.COLUMN_LEFT) -1 else 1
                require(next in columns.indices)
                data.forEach { it.add(next, it.removeAt(c)) }
                alignment.add(next, alignment.removeAt(c))
                target = NoteCell(r, next)
            }
            NoteTableAction.ALIGN_LEFT -> alignment[c] = NoteColumn.LEFT
            NoteTableAction.ALIGN_RIGHT -> alignment[c] = NoteColumn.RIGHT
            NoteTableAction.ALIGN_CENTER -> alignment[c] = NoteColumn.CENTER
            NoteTableAction.SORT_ASC, NoteTableAction.SORT_DESC -> {
                val keys = rows.map { it[c].trim() }
                val numeric = keys.drop(1).filter(String::isNotEmpty).all { decimal.matches(it) }
                val ordering = (1 until height).sortedWith { i, j ->
                    val first = keys[i]
                    val second = keys[j]
                    when {
                        first.isEmpty() || second.isEmpty() -> first.isEmpty().compareTo(second.isEmpty())
                        else -> {
                            val result = if (numeric) first.toBigDecimal().compareTo(second.toBigDecimal())
                                else first.lowercase(Locale.ROOT).compareTo(second.lowercase(Locale.ROOT))
                            if (action == NoteTableAction.SORT_ASC) result else -result
                        }
                    }
                }
                val sorted = listOf(rows.first()) + ordering.map { rows[it] }
                return NoteTableChange(NoteTable(sorted, columns), NoteCell(if (r == 0) 0 else ordering.indexOf(r) + 1, c))
            }
            NoteTableAction.TRANSPOSE -> {
                require(height <= MAX_COLUMNS)
                val swapped = columns.indices.map { x -> rows.map { it[x] } }
                return NoteTableChange(NoteTable(swapped, List(height) { NoteColumn.PLAIN }), NoteCell(c, r))
            }
        }
        return NoteTableChange(NoteTable(data, alignment), target)
    }

    companion object {
        const val MAX_COLUMNS = 20
        const val MAX_ROWS = 50
        const val MAX_CELL = 500
        const val MAX_TEXT = 12_000
        private val divider = Regex(":?-{3,}:?")
        private val decimal = Regex("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")

        private fun validCell(value: String) = value.length <= MAX_CELL && value.none(Char::isISOControl) &&
            value.withIndex().all { (i, ch) -> when {
                ch.isHighSurrogate() -> value.getOrNull(i + 1)?.isLowSurrogate() == true
                ch.isLowSurrogate() -> value.getOrNull(i - 1)?.isHighSurrogate() == true
                else -> true
            } }

        fun empty(width: Int = 2, rows: Int = 2): NoteTable {
            require(width in 1..MAX_COLUMNS && rows in 0..MAX_ROWS)
            return NoteTable(List(rows + 1) { List(width) { "" } }, List(width) { NoteColumn.PLAIN })
        }

        /** Column separators are unescaped pipes. Preserve literal pipes, backslashes, empty cells,
         * and user whitespace beyond the one space of markup padding on either side. */
        private fun cells(line: String): List<String> {
            val value = line.trim()
            require(value.length >= 2 && value.first() == '|' && value.last() == '|')
            val row = mutableListOf<String>()
            val cell = StringBuilder()
            var i = 1
            while (i < value.length) {
                val ch = value[i++]
                when {
                    ch == '\\' && i < value.length && (value[i] == '|' || value[i] == '\\') -> {
                        require(i < value.lastIndex)
                        cell.append(value[i++])
                    }
                    ch == '|' -> {
                        require(row.size < MAX_COLUMNS)
                        val part = cell.toString()
                        row.add(if (part.length >= 2 && part.first() == ' ' && part.last() == ' ')
                            part.substring(1, part.lastIndex) else part)
                        cell.clear()
                    }
                    else -> cell.append(ch)
                }
            }
            return row
        }

        fun parse(source: String): NoteTable? {
            if (source.length !in 3..MAX_TEXT || source.firstOrNull { !it.isWhitespace() } != '|' || '\n' !in source) return null
            return runCatching {
                val lines = source.trim().lines()
                require(lines.size in 2..MAX_ROWS + 2)
                val columns = cells(lines[1]).map { field ->
                    val mark = field.trim()
                    require(divider.matches(mark))
                    when {
                        mark.startsWith(':') && mark.endsWith(':') -> NoteColumn.CENTER
                        mark.startsWith(':') -> NoteColumn.LEFT
                        mark.endsWith(':') -> NoteColumn.RIGHT
                        else -> NoteColumn.PLAIN
                    }
                }
                NoteTable(lines.filterIndexed { index, _ -> index != 1 }.map(::cells), columns)
            }.getOrNull()
        }

        fun read(raw: String, format: NoteTableFormat): NoteTable {
            require(raw.isNotEmpty() && raw.length <= MAX_TEXT)
            val text = raw.removePrefix("\uFEFF")
            val grid = when (format) {
                NoteTableFormat.MARKDOWN -> return requireNotNull(parse(text))
                NoteTableFormat.CSV -> WorkspaceCsv.parse(text).rows
                NoteTableFormat.TSV -> text.replace("\r\n", "\n").replace('\r', '\n').removeSuffix("\n")
                    .split('\n').map { it.split('\t') }
            }
            require(grid.isNotEmpty() && grid[0].size in 1..MAX_COLUMNS)
            return NoteTable(grid, List(grid[0].size) { NoteColumn.PLAIN })
        }
    }
}

internal fun NoteBlock.editableTable(): NoteTable? {
    if (type != NoteBlockType.PARAGRAPH || refObjectId != null || isPendingDeletion() ||
        presentation.comments.isNotEmpty() || presentation.fonts.isNotEmpty() || presentation.drawing != null) return null
    return NoteTable.parse(text)
}
