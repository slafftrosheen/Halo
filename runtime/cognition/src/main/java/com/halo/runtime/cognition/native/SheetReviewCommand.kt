package com.halo.runtime.cognition.native

import com.halo.runtime.cognition.blackboard.Interpretation
import com.halo.sdk.runtime.Source

/** A literal user request, never authority to choose cells or a previous answer. */
data class SheetReviewCommand(val tool: String, val kind: String? = null, val title: String? = null, val series: String? = null,
    val range: String? = null)
data class BoundSheetReview(val arguments: Map<String, Any>, val planId: String)

internal fun Interpretation.sheetReviewCommand(): SheetReviewCommand? {
    if (source !in setOf(Source.USER, Source.MICROPHONE) || confidence !in .8f..1f || metadata["nativeSequence"] == "true" || "nativeWorkflowId" in metadata) return null
    return parseSheetReview(transcript)
}

fun parseSheetReview(transcript: String): SheetReviewCommand? {
    if (transcript.length !in 1..160 || transcript.any(Char::isISOControl)) return null
    val text = transcript.trim().removeSuffix(".").removeSuffix("?")
    val chart = "halo_sheets_chart"
    Regex("""(?:построй график|покажи график|chart|plot|draw a chart|uzzīmē grafiku|narysuj wykres|сумма|посчитай сумму|sum|summa|suma)\s+([a-z]{1,2}[1-9]\d{0,3}:[a-z]{1,2}[1-9]\d{0,3})""", RegexOption.IGNORE_CASE)
        .matchEntire(text)?.let { return SheetReviewCommand(chart, range = it.groupValues[1].uppercase()) }
    when (text.lowercase()) {
        "сумма выделения", "построй график", "sum selection", "chart selection", "atlases summa", "suma zaznaczenia" ->
            return SheetReviewCommand(chart, range = "selection")
        "сделай линейным", "make it a line chart", "līniju diagramma", "wykres liniowy" -> return SheetReviewCommand(chart, "LINE")
        "сделай столбчатым", "make it a bar chart", "stabiņu diagramma", "wykres słupkowy" -> return SheetReviewCommand(chart, "BAR")
        "сохрани в отчёт", "сохрани в отчет", "save to report", "saglabā pārskatā", "zapisz w raporcie" ->
            return SheetReviewCommand("halo_sheets_save_report")
    }
    Regex("""(?:назови|title it|nosauc|nazwij) (.{1,80})""", RegexOption.IGNORE_CASE).matchEntire(text)?.let {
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
    val column = (request["column"] as? Number)?.toInt()?.takeIf { it in 0..63 } ?: return null
    val rows = (request["rows"] as? List<*>)?.map { (it as? Number)?.toInt() ?: return null } ?: return null
    if (rows.size !in 1..40 || data["noteId"] != request["noteId"] ||
        data["revision"].toString() != request["revision"].toString() || data["column"].toString() != column.toString() ||
        data["rows"].toString() != rows.toString()) return null
    val prefix = if (column < 26) ('A' + column).toString() else "${'A' + (column / 26 - 1)}${'A' + column % 26}"
    val points = data["points"] as? List<*> ?: return null
    val values = mutableMapOf<Int, java.math.BigDecimal>()
    for (item in points) {
        val point = item as? Map<*, *> ?: return null
        val row = (point["row"] as? Number)?.toInt()?.takeIf { it in rows } ?: return null
        val value = (point["value"] as? String)?.takeIf { it.length <= 52 }?.toBigDecimalOrNull()
            ?.takeIf { it.scale() in 0..12 } ?: return null
        if (values.put(row, value) != null) return null
    }
    val missing = rows.filterNot(values::containsKey)
    val total = if (values.isEmpty()) "—" else values.values.sumOf { it }.stripTrailingZeros().toPlainString()
    val address = if (rows.last() - rows.first() + 1 == rows.size) "$prefix${rows.first()+1}:$prefix${rows.last()+1}"
        else rows.joinToString { "$prefix${it+1}" }
    return "$address · Σ $total · v${request["revision"]}" +
        if (missing.isEmpty()) "" else " · — " + missing.joinToString { "$prefix${it + 1}" }
}
