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
    val kind = mapOf("type" to "string", "enum" to SheetChartKind.entries.map { it.name })
    val chart = obj(source + ("points" to mapOf("type" to "array", "maxItems" to SheetChartSelection.MAX_ROWS,
        "items" to obj(mapOf("row" to row, "value" to mapOf("type" to "string", "maxLength" to 52))))))
    val status = mapOf("type" to "object", "additionalProperties" to false, "required" to listOf("state"),
        "properties" to mapOf("state" to mapOf("type" to "string", "enum" to listOf("SAVED", "NO_RECEIPT", "UNAVAILABLE")),
            "reportId" to id, "reportRevision" to revision))
    val receipt = obj(mapOf("reportId" to id, "reportRevision" to revision, "source" to chart, "chartKind" to kind,
        "created" to mapOf("type" to "boolean")))
}
