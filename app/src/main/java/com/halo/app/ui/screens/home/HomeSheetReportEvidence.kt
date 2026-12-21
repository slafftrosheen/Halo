package com.halo.app.ui.screens.home

import com.halo.app.data.workspace.*
import com.halo.runtime.cognition.agent.*
import com.halo.runtime.cognition.continuity.RunContinuityResolver
import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.runtime.cognition.conversation.isPlaybackControl
import com.halo.runtime.cognition.tools.ToolResultEnvelope
import org.json.JSONObject

internal const val SHEET_CHART = "halo_sheets_chart"
internal const val SHEET_SAVE = "halo_sheets_save_report"
internal const val SHEET_STATUS = "halo_sheets_report_status"
private val operations = setOf(SHEET_CHART, SHEET_SAVE, SHEET_STATUS)

internal data class HomeSheetEvidence(val selection: SheetChartSelection, val kind: SheetChartKind?,
    val chart: SheetChartData?, val state: String, val reportId: String? = null, val reportRevision: Long? = null,
    val labels: SheetReportLabels = SheetReportLabels(), val focusRow: Int? = null)

internal fun SheetChartSelection.arguments(): Map<String, Any> = mapOf("noteId" to noteId, "revision" to revision,
    "column" to column, "rows" to rows)

/** Join a single committed reply to its own run. No answer text, card JSON, titles or latest-run lookup. */
internal fun sheetEvidence(turn: ConversationTurn, run: AgentRun): HomeSheetEvidence? {
    val request = turn.metadata["requestId"]?.takeIf(String::isNotBlank) ?: return null
    val commit = "${run.id.value}:$request"
    if (turn.isPlaybackControl || turn.metadata["runId"] != run.id.value || turn.metadata["commitId"] != commit ||
        turn.metadata["interactionId"] != run.interactionId.value || RunContinuityResolver.conversationId(run) != turn.conversationId ||
        run.parentRunId != null || run.state != AgentRunState.COMPLETED || run.steps.any { it.runId != run.id }) return null
    val committed = run.steps.filterIsInstance<AgentStep.ResponseCommitted>().singleOrNull() ?: return null
    if (committed.commitId != commit || committed.interactionId != run.interactionId.value) return null
    val steps = run.steps.takeWhile { it != committed }
    // Multiple chart attempts in one answer have no unique target. Never guess which one was presented.
    if (steps.filterIsInstance<AgentStep.ToolInvocationPrepared>().count { it.toolId in operations } != 1 ||
        steps.filterIsInstance<AgentStep.ToolOutcomeRecorded>().count { it.toolId in operations } != 1 ||
        steps.filterIsInstance<AgentStep.ToolRejected>().any { it.toolId in operations } ||
        steps.filterIsInstance<AgentStep.ToolFailed>().any { it.toolId in operations }) return null
    val last = steps.lastOrNull { when (it) {
        is AgentStep.ToolOutcomeRecorded -> it.toolId in operations
        is AgentStep.ToolInvocationPrepared -> it.toolId in operations
        is AgentStep.ToolRejected -> it.toolId in operations
        is AgentStep.ToolFailed -> it.toolId in operations
        else -> false
    } } as? AgentStep.ToolOutcomeRecorded ?: return null
    val invocation = steps.filterIsInstance<AgentStep.ToolInvocationPrepared>().singleOrNull { it.toolCallId == last.toolCallId } ?: return null
    if (invocation.toolId != last.toolId || invocation.invocationId != last.invocationId ||
        steps.indexOf(invocation) >= steps.indexOf(last) ||
        ToolArgumentCanonicalizer.digest(invocation.argumentsJson) != invocation.argumentsDigest) return null
    return decodeSheetReceipt(last, invocation.argumentsJson)
}

internal fun decodeSheetReceipt(result: AgentStep.ToolOutcomeRecorded, arguments: String): HomeSheetEvidence? = runCatching {
    require(result.success && result.failureKind == null && result.toolId in operations && arguments.length <= 2048)
    require(result.actionTruth == ActionTruth.CONFIRMED || (result.toolId != SHEET_SAVE && result.returnedReadData && result.actionTruth == ActionTruth.ACKNOWLEDGED))
    val payload = result.output.substringAfter("\n\ndetails:\n", "")
    require(payload.length in 2..4096 && ToolResultEnvelope.ensureEnveloped(payload, result.actionTruth) == result.output)
    val args = JSONObject(arguments)
    val selection = args.selection()
    val kind = if (result.toolId == SHEET_CHART && !args.has("chartKind")) null else SheetChartKind.valueOf(args.get("chartKind") as String)
    val labels = SheetReportLabels(if (args.has("chartTitle")) args.get("chartTitle") as String else null,
        if (args.has("seriesName")) args.get("seriesName") as String else null)
    val review = if (args.has("reviewTurnId")) setOf("reviewTurnId").also { require(WorkspaceActionIds.isValid(args.get("reviewTurnId") as String)) } else emptySet()
    val focus = if (args.has("focusRow")) {
        require(result.toolId == SHEET_CHART)
        args.integer("focusRow")
    } else null
    require(args.keys().asSequence().toSet() == selection.arguments().keys + labels.fields().keys + review +
        (if (kind == null) emptySet() else setOf("chartKind")) + (if (focus != null) setOf("focusRow") else emptySet()))
    val body = JSONObject(payload)
    require(body.has("focusRow") == (focus != null))
    val chart = if (result.toolId == SHEET_STATUS) null else {
        val data = if (result.toolId == SHEET_SAVE) body.getJSONObject("source") else body
        require(data.selection() == selection)
        val points = data.getJSONArray("points"); require(points.length() <= selection.rows.size)
        SheetChartData(selection, List(points.length()) { i -> points.getJSONObject(i).let { p ->
            val row = p.integer("row"); require(row in selection.rows)
            SheetNumber(row, requireNotNull(sheetNumber(p.get("value") as String)))
        } }.also { require(it.zipWithNext().all { (a,b) -> a.row < b.row }) })
    }
    if (focus != null) require(body.integer("focusRow") == focus && chart?.points?.any { it.row == focus } == true)
    val state = when (result.toolId) {
        SHEET_CHART -> "PREVIEW"
        SHEET_SAVE -> { require(body.get("chartKind") == kind?.name && body.get("created") is Boolean); "SAVED" }
        else -> (body.get("state") as String).also { require(it in setOf("SAVED", "NO_RECEIPT", "UNAVAILABLE")) }
    }
    if (state == "SAVED") HomeSheetEvidence(selection, kind, chart, state,
        (body.get("reportId") as String).also { require(WorkspaceActionIds.isValid(it)) },
        body.integer("reportRevision").toLong().also { require(it > 0) }, labels)
    else HomeSheetEvidence(selection, kind, chart, state, labels = labels, focusRow = focus)
}.getOrNull()

private fun JSONObject.integer(key: String) = (get(key) as Number).toString().toBigDecimal().intValueExact()
private fun JSONObject.selection(): SheetChartSelection {
    val rows = getJSONArray("rows"); require(rows.length() in 1..SheetChartSelection.MAX_ROWS)
    return SheetChartSelection(get("noteId") as String, integer("revision").toLong(), integer("column"),
        List(rows.length()) { (rows.get(it) as Number).toString().toBigDecimal().intValueExact() })
}
