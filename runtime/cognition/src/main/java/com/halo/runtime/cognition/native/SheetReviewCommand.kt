package com.halo.runtime.cognition.native

import com.halo.runtime.cognition.blackboard.Interpretation
import com.halo.sdk.runtime.Source

/** A literal user request, never authority to choose cells or a previous answer. */
data class SheetReviewCommand(val tool: String, val kind: String? = null, val title: String? = null, val series: String? = null)
data class BoundSheetReview(val arguments: Map<String, Any>, val planId: String)

internal fun Interpretation.sheetReviewCommand(): SheetReviewCommand? {
    if (source !in setOf(Source.USER, Source.MICROPHONE) || confidence !in .8f..1f || metadata["nativeSequence"] == "true" || "nativeWorkflowId" in metadata) return null
    val text = transcript.trim().removeSuffix(".").removeSuffix("?")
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
