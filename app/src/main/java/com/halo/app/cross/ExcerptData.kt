package com.halo.app.cross

import android.util.JsonReader
import android.util.JsonToken
import com.halo.app.data.workspace.WorkspaceCsv
import java.io.StringReader
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.pow

internal const val EXCERPT_LIMIT = 16384

internal enum class TextPass(val label: String) {
    CLEAN("Clean spacing"), UNIQUE("Unique lines"), SORT("Sort lines"), LINKS("Extract links"),
    MASK("Hide sensitive lines"), CHECKLIST("Checklist")
}

internal data class CleanExcerpt(val result: String, val words: Int, val lines: Int, val duplicates: Int,
    val privateLines: List<Int>, val minutes: Int)

private val linkPattern = Regex("""(?i)\bhttps?://[^\s<>"']+""")
private val spaces = Regex("""[\p{Zs}\t]+""")
private val checkbox = Regex("""^[-*] \[[ xX]\] """)

internal fun cleanExcerpt(source: String, pass: TextPass): CleanExcerpt {
    require(source.length in 1..EXCERPT_LIMIT && source.isNotBlank())
    val raw = source.lines()
    val lines = raw.map { it.trim().replace(spaces," ") }.filter(String::isNotEmpty)
    val words = Regex("""\S+""").findAll(source).count()
    val distinct = lines.distinct()
    val hits = if (pass == TextPass.MASK) raw.indices.filter { privateLine(raw[it]) } else emptyList()
    val result = when (pass) {
        TextPass.CLEAN -> lines
        TextPass.UNIQUE -> distinct
        TextPass.SORT -> lines.sortedWith(String.CASE_INSENSITIVE_ORDER)
        TextPass.LINKS -> linkPattern.findAll(source).map { it.value.trimEnd('.',',',';',':','!') }.distinct().toList()
        TextPass.MASK -> {
            val hidden = hits.toSet()
            raw.mapIndexed { index, line -> if (index in hidden) "[…]" else line }
        }
        TextPass.CHECKLIST -> lines.map { if (checkbox.containsMatchIn(it)) it else "- [ ] " + it.removePrefix("- ") }
    }
    return CleanExcerpt(result.joinToString("\n"), words, lines.size, lines.size - distinct.size,
        hits.map { it+1 }, (words+199)/200)
}

internal data class DataGrid(val header: List<String>, val rows: List<List<String>>) {
    init {
        require(header.isNotEmpty() && rows.all { it.size == header.size })
        WorkspaceCsv(listOf(header) + rows).requireValid()
    }

    fun view(query: String, column: Int, order: Int): DataGrid {
        require(column in header.indices && order in -1..1 && query.length <= 80)
        val filtered = if (query.isBlank()) rows else rows.filter { row -> row.any { it.contains(query,true) } }
        if (order == 0) return copy(rows = filtered)
        val numeric = filtered.all { it[column].isBlank() || number(it[column]) != null }
        val comparator = Comparator<List<String>> { a,b ->
            val x = a[column]
            val y = b[column]
            when {
                x.isBlank() || y.isBlank() -> x.isBlank().compareTo(y.isBlank())
                numeric -> order * requireNotNull(number(x)).compareTo(requireNotNull(number(y)))
                else -> order * x.compareTo(y, ignoreCase = true)
            }
        }
        return copy(rows = filtered.sortedWith(comparator))
    }

    fun summary(column: Int): List<String> {
        require(column in header.indices)
        val values = rows.map { it[column] }.filter(String::isNotBlank)
        if (values.isEmpty()) return emptyList()
        val numbers = values.map { number(it) ?: return emptyList() }
        val total = numbers.fold(BigDecimal.ZERO, BigDecimal::add)
        return listOf(total, total.divide(numbers.size.toBigDecimal(),6,RoundingMode.HALF_UP),
            numbers.minOrNull()!!,numbers.maxOrNull()!!).map { it.stripTrailingZeros().toPlainString() }
    }

    // Each horizontal bar shares a zero axis, including mixed negative and positive data.
    fun bars(column: Int): List<Pair<Float,Float>> {
        require(column in header.indices)
        val numbers = rows.map { number(it[column])?.toDouble() }
        val low = minOf(numbers.filterNotNull().minOrNull() ?: 0.0,0.0)
        val high = maxOf(numbers.filterNotNull().maxOrNull() ?: 0.0,0.0)
        val span = high - low
        if (span == 0.0) return emptyList()
        val axis = (-low/span).toFloat()
        return numbers.map { axis to (((it ?: 0.0) - low)/span).toFloat().coerceIn(0f,1f) }
    }

    // Treat spreadsheet control prefixes as literals, including when hidden behind spaces.
    fun safeCsv(): String = WorkspaceCsv((listOf(header) + rows).map { row -> row.map { value ->
        if (value.trimStart { it.isWhitespace() || it == '\uFEFF' }.firstOrNull() in formula &&
            number(value) == null) "'$value" else value
    } }).encode()

    companion object {
        private val formula = setOf('=', '+', '-', '@', '＝', '＋', '－', '＠')
        private val decimal = Regex("""[+-]?(?:\d+(?:\.\d*)?|\.\d+)""")
        private fun number(value: String) = value.trim().takeIf { it.length <= 48 && decimal.matches(it) }?.toBigDecimalOrNull()
        fun csv(source: String): DataGrid {
            require(source.length in 1..EXCERPT_LIMIT)
            val parsed = WorkspaceCsv.parse(source.removePrefix("\uFEFF")).rows
            return DataGrid(parsed.first(),parsed.drop(1))
        }
    }
}

internal data class JsonEntry(val path: String, val type: String, val value: String)
internal data class JsonReview(val entries: List<JsonEntry>,val formatted: String,val table: DataGrid?)

// Strict, bounded traversal. Preserve numeric lexemes and use JSON Pointer escaping for keys.
internal fun reviewJson(source: String): JsonReview {
    require(source.length in 1..EXCERPT_LIMIT && source.trimStart().firstOrNull() in setOf('{','['))
    val entries = mutableListOf<JsonEntry>()
    val pretty = StringBuilder()
    var nodes = 0
    var pathChars = 0
    val records = mutableListOf<Map<String,String>>()
    var tabular = source.trimStart().startsWith("[")
    fun newline(level: Int) { pretty.append('\n').append("  ".repeat(level)) }
    fun quote(value: String): String {
        require(value.encodeToByteArray(throwOnInvalidSequence = true).size <= 65536)
        return org.json.JSONObject.quote(value)
    }
    JsonReader(StringReader(source)).use { reader ->
        fun visit(path: String, depth: Int): String? {
            require(depth <= 16 && ++nodes <= 1500)
            pathChars += path.length
            require(pathChars <= 131072)
            val token = reader.peek()
            if (token == JsonToken.BEGIN_OBJECT || token == JsonToken.BEGIN_ARRAY) {
                val obj = token == JsonToken.BEGIN_OBJECT
                if (depth == 1 && !obj || depth > 1) tabular = false
                if (obj) reader.beginObject() else reader.beginArray()
                pretty.append(if (obj) '{' else '[')
                val keys = linkedSetOf<String>()
                val record = linkedMapOf<String,String>()
                var index = 0
                while (reader.hasNext()) {
                    if (index > 0) pretty.append(',')
                    newline(depth+1)
                    val key = if (obj) reader.nextName() else index.toString()
                    if (obj) {
                        require(keys.add(key))
                        pretty.append(quote(key)).append(": ")
                    }
                    val child = path + "/" + key.replace("~","~0").replace("/","~1")
                    val value = visit(child, depth + 1)
                    if (tabular && depth == 1 && value != null) record[key] = value
                    index++
                }
                if (depth == 1 && tabular) records.add(record)
                if (index > 0) newline(depth)
                else entries.add(JsonEntry(path, if (obj) "object" else "array", if (obj) "{}" else "[]"))
                if (obj) reader.endObject() else reader.endArray()
                pretty.append(if (obj) '}' else ']')
                return null
            }
            if (depth == 1) tabular = false
            val value = when (token) {
                JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
                JsonToken.BOOLEAN -> reader.nextBoolean().toString()
                JsonToken.NULL -> { reader.nextNull(); "null" }
                else -> error("Invalid JSON")
            }
            pretty.append(if (token == JsonToken.STRING) quote(value) else value)
            entries.add(JsonEntry(path,token.name.lowercase(Locale.ROOT),value))
            return value
        }
        visit("",0)
        require(reader.peek() == JsonToken.END_DOCUMENT)
    }
    val keys = records.flatMap { it.keys }.distinct()
    val table = if (tabular && keys.size in 1..64 && records.size < 1000 && keys.size*(records.size+1) <= 10000)
        runCatching { DataGrid(keys,records.map { row -> keys.map { row[it].orEmpty() } }) }.getOrNull() else null
    return JsonReview(entries,pretty.toString(),table)
}

private val hexToken = Regex("""(?i)#[a-f0-9]{6}(?![\p{L}\d_])""")
internal fun paletteValues(text: String, distinct: Boolean = true): List<Int> {
    require(text.length <= EXCERPT_LIMIT)
    val tokens = hexToken.findAll(text).map { it.value.drop(1).toInt(16) or 0xff000000.toInt() }
    return (if (distinct) tokens.distinct() else tokens).take(12).toList()
}

internal fun colorLabel(color: Int) = String.format(Locale.ROOT,"#%06X",color and 0xffffff)

internal fun contrastRatio(first: Int, second: Int): Double {
    fun light(color: Int): Double {
        fun channel(shift: Int): Double {
            val c = ((color shr shift) and 255) / 255.0
            return if (c <= .04045) c / 12.92 else ((c + .055) / 1.055).pow(2.4)
        }
        return .2126 * channel(16) + .7152 * channel(8) + .0722 * channel(0)
    }
    val a = light(first)
    val b = light(second)
    return (maxOf(a,b)+.05)/(minOf(a,b)+.05)
}
