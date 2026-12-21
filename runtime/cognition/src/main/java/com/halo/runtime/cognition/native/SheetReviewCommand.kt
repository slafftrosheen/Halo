package com.halo.runtime.cognition.native

import com.halo.runtime.cognition.blackboard.Interpretation
import com.halo.sdk.runtime.Source

/** A literal user request, never authority to choose cells or a previous answer. */
data class SheetReviewCommand(val tool: String, val kind: String? = null, val title: String? = null, val series: String? = null,
    val range: String? = null, val point: ChartPointMove? = null)

enum class ChartPointMove { FIRST, LAST, NEXT, PREVIOUS, HIGHEST, LOWEST, CURRENT }

private fun pointMove(text: String): ChartPointMove? = when (text) {
    "first point", "show the first point", "первая точка", "покажи первую точку", "pierwszy punkt", "pirmais punkts" -> ChartPointMove.FIRST
    "last point", "show the last point", "последняя точка", "покажи последнюю точку", "ostatni punkt", "pēdējais punkts" -> ChartPointMove.LAST
    "next point", "next value", "show the next point", "следующая точка", "следующее значение", "покажи следующую точку", "następny punkt", "nākamais punkts" -> ChartPointMove.NEXT
    "previous point", "previous value", "show the previous point", "предыдущая точка", "предыдущее значение", "покажи предыдущую точку", "poprzedni punkt", "iepriekšējais punkts" -> ChartPointMove.PREVIOUS
    "highest point", "highest value", "show the highest point", "what is the highest value", "покажи максимум", "максимум на графике", "самое большое значение", "najwyższy punkt", "lielākā vērtība" -> ChartPointMove.HIGHEST
    "lowest point", "lowest value", "show the lowest point", "what is the lowest value", "покажи минимум", "минимум на графике", "самое маленькое значение", "najniższy punkt", "mazākā vērtība" -> ChartPointMove.LOWEST
    "read this point", "read this value", "current point", "прочитай значение", "текущая точка", "odczytaj wartość", "nolasi vērtību" -> ChartPointMove.CURRENT
    else -> null
}
data class BoundSheetReview(val arguments: Map<String, Any>, val planId: String)

internal fun Interpretation.sheetReviewCommand(): SheetReviewCommand? {
    if (source !in setOf(Source.USER, Source.MICROPHONE) || confidence !in .8f..1f || metadata["nativeSequence"] == "true" || "nativeWorkflowId" in metadata) return null
    return parseSheetReview(transcript)
}

private val spokenRows = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
    .zip(listOf("один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять", "десять"))
    .flatMapIndexed { i, pair -> listOf(pair.first to i + 1, pair.second to i + 1) }.toMap()
private val spokenCells = Regex("""(?:plot|chart|draw (?:a |the )?chart|sum|построй график|покажи график|посчитай сумму|сумма)\s+(?:(?:from|с|от)\s+)?([a-z]{1,2}|би|бэ|б|эй|а|си)\s*([a-zа-яё]+|[1-9]\d{0,3})(?:\s*(?:-|–|:)\s*|\s+(?:to|through|по|до)\s+)([a-z]{1,2}|би|бэ|б|эй|а|си)\s*([a-zа-яё]+|[1-9]\d{0,3})""")
private fun spokenRange(text: String): String? {
    val parts = spokenCells.matchEntire(text)?.groupValues ?: return null
    fun cell(at: Int): String? {
        val col = when (val input = parts[at]) {
            "би", "бэ", "б" -> "B"
            "эй", "а" -> "A"
            "си" -> "C"
            else -> input.uppercase()
        }
        val row = spokenRows[parts[at + 1]] ?: parts[at + 1].toIntOrNull() ?: return null
        return "$col$row"
    }
    val first = cell(1) ?: return null
    val last = cell(3) ?: return null
    return "$first:$last"
}

fun parseSheetReview(transcript: String): SheetReviewCommand? {
    if (transcript.length !in 1..160 || transcript.any(Char::isISOControl)) return null
    val text = transcript.trim().removeSuffix(".").removeSuffix("?").removeSuffix("!")
    val chart = "halo_sheets_chart"
    pointMove(text.lowercase())?.let { return SheetReviewCommand(chart, point = it) }
    spokenRange(text.lowercase())?.let { return SheetReviewCommand(chart, range = it) }
    Regex("""(?:построй график|покажи график|chart|plot|draw a chart|uzzīmē grafiku|narysuj wykres|сумма|посчитай сумму|sum|summa|suma)\s+([a-z]{1,2}[1-9]\d{0,3}:[a-z]{1,2}[1-9]\d{0,3})""", RegexOption.IGNORE_CASE)
        .matchEntire(text)?.let { return SheetReviewCommand(chart, range = it.groupValues[1].uppercase()) }
    when (text.lowercase()) {
        "сумма выделения", "посчитай сумму выделения", "какая сумма выделенных ячеек",
        "построй график", "построй график по выделению", "sum selection", "sum the selection", "sum selected cells",
        "what is the total of the selected cells", "chart selection", "plot the selection", "chart the selected cells",
        "atlases summa", "suma zaznaczenia" ->
            return SheetReviewCommand(chart, range = "selection")
        "сделай линейным", "make it a line chart", "līniju diagramma", "wykres liniowy" -> return SheetReviewCommand(chart, "LINE")
        "сделай столбчатым", "make it a bar chart", "stabiņu diagramma", "wykres słupkowy" -> return SheetReviewCommand(chart, "BAR")
        "проверь статус отчёта", "проверь статус отчета", "check report status" -> return SheetReviewCommand("halo_sheets_report_status")
        "сохрани в отчёт", "сохрани в отчет", "сохрани график в отчёт", "сохрани график в отчет",
        "save to report", "save this chart as a report", "saglabā pārskatā", "zapisz w raporcie" ->
            return SheetReviewCommand("halo_sheets_save_report")
    }
    Regex("""(?:назови график|назови|title it|name the chart|nosauc|nazwij) (.{1,80})""", RegexOption.IGNORE_CASE).matchEntire(text)?.let {
        return SheetReviewCommand(chart, title = it.groupValues[1].trim())
    }
    Regex("(?:set|change) (?:this |the )?chart (title|series(?: name)?) to (.{1,80})", RegexOption.IGNORE_CASE).matchEntire(text)?.let {
        val label = it.groupValues[2].takeIf { s -> s.isNotBlank() && s.none(Char::isISOControl) } ?: return null
        return if (it.groupValues[1].equals("title", true)) SheetReviewCommand("halo_sheets_chart", title = label)
        else SheetReviewCommand("halo_sheets_chart", series = label)
    }
    val save = Regex("save (?:this |the )(?:reviewed )?(?:(bar|line) )?chart(?: report)?(?: to notebook)?", RegexOption.IGNORE_CASE).matchEntire(text)
    if (save != null) return SheetReviewCommand("halo_sheets_save_report", save.groupValues[1].uppercase(java.util.Locale.ROOT).ifEmpty { null })
    val status = Regex("check (?:this |the )?(?:(bar|line) )?chart report status", RegexOption.IGNORE_CASE).matchEntire(text)
    return status?.let { SheetReviewCommand("halo_sheets_report_status", it.groupValues[1].uppercase(java.util.Locale.ROOT).ifEmpty { null }) }
}

internal fun sheetReply(data: Map<*, *>, request: Map<*, *>): String? {
    fun index(v: Any?) = (v as? Number)?.toString()?.toIntOrNull()?.takeIf { it >= 0 }
    val column = index(request["column"])?.takeIf { it in 0..63 } ?: return null
    val rows = (request["rows"] as? List<*>)?.map { index(it) ?: return null } ?: return null
    if (rows.size !in 1..40 || rows.zipWithNext().any { (a, b) -> a >= b } || data["noteId"] != request["noteId"] ||
        data["revision"].toString() != request["revision"].toString() || data["column"].toString() != column.toString() ||
        data["rows"].toString() != rows.toString()) return null
    val prefix = if (column < 26) ('A' + column).toString() else "${'A' + (column / 26 - 1)}${'A' + column % 26}"
    val points = data["points"] as? List<*> ?: return null
    val values = mutableMapOf<Int, java.math.BigDecimal>()
    for (item in points) {
        val point = item as? Map<*, *> ?: return null
        val row = index(point["row"])?.takeIf { it in rows } ?: return null
        val value = (point["value"] as? String)?.takeIf { it.length <= 52 }?.toBigDecimalOrNull()
            ?.takeIf { it.scale() in 0..12 } ?: return null
        if (values.put(row, value) != null) return null
    }
    if ("focusRow" in request || "focusRow" in data) {
        val row = index(request["focusRow"]) ?: return null
        if (row != index(data["focusRow"])) return null
        val value = values[row] ?: return null
        val previous = rows.lastOrNull { it < row && it in values }
        val difference = previous?.let { value.subtract(values.getValue(it)) }
        return "$prefix${row + 1} · ${value.toPlainString()}" + if (difference == null || previous == null) "" else
            "   Δ ${if (difference.signum() > 0) "+" else ""}${difference.stripTrailingZeros().toPlainString()} ($prefix${previous + 1})"
    }
    val missing = rows.filterNot(values::containsKey)
    val total = if (values.isEmpty()) "—" else values.values.sumOf { it }.stripTrailingZeros().toPlainString()
    val address = if (rows.last() - rows.first() + 1 == rows.size) "$prefix${rows.first()+1}:$prefix${rows.last()+1}"
        else rows.joinToString { "$prefix${it+1}" }
    return "$address · Σ $total · v${request["revision"]}" +
        if (missing.isEmpty()) "" else " · — " + missing.joinToString { "$prefix${it + 1}" }
}
