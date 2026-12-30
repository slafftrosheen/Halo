package com.halo.app.di.tools

import com.halo.app.data.workspace.*

internal object SheetReportContract {
    private fun integer(min: Int, max: Int) = mapOf("type" to "integer", "minimum" to min, "maximum" to max)
    private fun obj(fields: Map<String, Any>) = mapOf("type" to "object", "properties" to fields,
        "required" to fields.keys.toList(), "additionalProperties" to false)
    private val id = mapOf("type" to "string", "pattern" to WorkspaceActionIds.PATTERN)
    private val row = integer(0, WorkspaceCsv.MAX_ROWS - 1)
    private val revision = integer(1, Int.MAX_VALUE)
    val source = mapOf("noteId" to id, "revision" to revision, "column" to integer(0, WorkspaceCsv.MAX_COLUMNS - 1),
        "rows" to mapOf("type" to "array", "minItems" to 1, "maxItems" to SheetChartSelection.MAX_ROWS, "uniqueItems" to true, "items" to row))
    val label = mapOf("type" to "string", "minLength" to 1, "maxLength" to 80)
    val labels = mapOf("chartTitle" to label, "seriesName" to label)
    val turn = mapOf("reviewTurnId" to id)
    val focus = mapOf("focusRow" to row)
    val kind = mapOf("type" to "string", "enum" to SheetChartKind.entries.map { it.name })
    private val boolean = mapOf("type" to "boolean")
    private val count = integer(0, WorkspaceCsv.MAX_ROWS)
    private val analysisFields = mapOf(
        "noteId" to id, "revision" to revision, "format" to mapOf("type" to "string", "enum" to listOf("CSV")),
        "title" to mapOf("type" to "string"), "canUndo" to boolean, "canRedo" to boolean,
        "calculation" to mapOf("type" to "string", "enum" to SheetCalculation.entries.map { it.name }),
        "value" to mapOf("type" to listOf("string", "null"), "maxLength" to 80),
        "displayed" to boolean, "numbersCount" to count, "skippedCount" to count,
        "skipped" to mapOf("type" to "object", "maxProperties" to 40, "additionalProperties" to
            mapOf("type" to "string", "enum" to listOf("EMPTY", "TEXT", "FORMULA", "#ERROR", "PRECISION"))),
        "skippedTruncated" to boolean, "matchingRowsTruncated" to boolean,
        "matchingRows" to mapOf("type" to "array", "maxItems" to 100, "items" to row))
    val insight = mapOf("type" to "string", "enum" to SheetInsight.entries.map { it.name })
    private val resultRecord = mapOf("type" to "object", "additionalProperties" to false,
        "required" to listOf("type", "amount"), "properties" to mapOf(
            "type" to mapOf("type" to "string", "enum" to listOf("POINT", "GROUP", "TRANSFER")),
            "amount" to label, "row" to row, "name" to label, "count" to count,
            "share" to label, "from" to label, "to" to label))
    val analysis = obj(analysisFields) + ("properties" to (analysisFields + mapOf(
        "view" to insight, "records" to mapOf("type" to "array", "maxItems" to 20, "items" to resultRecord),
        "nextOffset" to integer(1, WorkspaceCsv.MAX_ROWS * 2))))
    private val pointFields = source + ("points" to mapOf("type" to "array", "maxItems" to SheetChartSelection.MAX_ROWS,
        "items" to obj(mapOf("row" to row, "value" to mapOf("type" to "string", "maxLength" to 52)))))
    val chart = obj(pointFields) + ("properties" to (pointFields + focus))
    val status = mapOf("type" to "object", "additionalProperties" to false, "required" to listOf("state"),
        "properties" to mapOf("state" to mapOf("type" to "string", "enum" to listOf("SAVED", "NO_RECEIPT", "UNAVAILABLE")),
            "reportId" to id, "reportRevision" to revision))
    val receipt = obj(mapOf("reportId" to id, "reportRevision" to revision, "source" to obj(pointFields), "chartKind" to kind,
        "created" to mapOf("type" to "boolean")))
}
