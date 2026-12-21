package com.halo.app.di

import com.halo.app.ai.readRuntimeAiContextPolicy
import com.halo.app.data.workspace.*
import com.halo.app.ui.screens.home.*
import com.halo.runtime.cognition.agent.*
import com.halo.runtime.cognition.continuity.RunContinuityResolver
import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.runtime.cognition.native.*
import com.halo.runtime.cognition.tools.*
import kotlinx.coroutines.flow.first

internal fun sheetPlanPrefix(turn: String, args: Map<String, Any>) = "sheet-review:$turn:${ToolArgumentCanonicalizer.digest(ToolArgumentCanonicalizer.canonicalize(args))}:"

/** Used at dispatch and approval continuation, never authenticated by a model-supplied turn ID. */
internal object SheetReviewBinding {
    private val graph get() = ManualDependencyGraph
    internal data class Style(val turn: String, val chat: String, val selection: SheetChartSelection,
        val kind: SheetChartKind, val labels: SheetReportLabels, val focusRow: Int? = null)
    private val draft = java.util.concurrent.atomic.AtomicReference<Style?>()
    fun show(style: Style) { draft.set(style) }
    fun clear(style: Style) { draft.compareAndSet(style, null) }
    suspend fun active(chat: String, token: String, range: String): BoundSheetReview? {
        if (graph.isHaloPaused() || graph.conversationStore.activeConversationId() != chat) return null
        val screen = graph.currentScreenContext.read(token)?.metadata ?: return null
        if (screen.activeTool != "sheets" || screen.selectionTruncated || SHEET_CHART !in screen.canonicalToolIds) return null
        val id = screen.objectId ?: return null
        val version = screen.sourceVersion?.toLongOrNull() ?: return null
        val global = graph.storage.readRuntimeAiContextPolicy()
        val policy = graph.conversationContextPolicies.get(chat)?.applyTo(global) ?: global
        if (!policy.includeConversation || !policy.includeWorkspace || !policy.includeAvailableTools ||
            !graph.workspaceMediaAiPolicy.permitsObject(id, true)) return null
        val gate = ToolExposureContext(graph.toolExposurePlanner.enabledSkillIds(), policy, graph.cognitiveModeRepository.mode.value, isLocalTarget = true)
        val descriptor = graph.toolRegistry.descriptor(SHEET_CHART) ?: return null
        if (graph.toolExposureGate.evaluate(descriptor, gate) != ToolExposureDecision.Allow) return null
        val selection = sheetRange(id, version, range, screen.selectionIds) ?: return null
        if (graph.currentScreenContext.read(token) == null) return null
        return BoundSheetReview(selection.arguments(), "sheet-preview:$token")
    }
    private suspend fun evidence(turn: ConversationTurn, tool: String): HomeSheetEvidence? {
        if (graph.isHaloPaused() || graph.conversationStore.activeConversationId() != turn.conversationId) return null
        val original = turn.metadata["runId"]?.let { graph.agentRunStore.get(AgentRunId(it)) } ?: return null
        val e = sheetEvidence(turn, original) ?: return null
        val global = graph.storage.readRuntimeAiContextPolicy()
        val policy = graph.conversationContextPolicies.get(turn.conversationId)?.applyTo(global) ?: global
        if (!policy.includeConversation || !policy.includeAvailableTools || !policy.includeWorkspace ||
            !graph.workspaceMediaAiPolicy.permitsObject(e.selection.noteId, true) ||
            e.reportId?.let { !graph.workspaceMediaAiPolicy.permitsObject(it, true) } == true) return null
        val gate = ToolExposureContext(graph.toolExposurePlanner.enabledSkillIds(), policy, graph.cognitiveModeRepository.mode.value, isLocalTarget = true)
        return e.takeIf { listOf(SHEET_CHART, tool).all { id ->
            graph.toolRegistry.descriptor(id)?.let { graph.toolExposureGate.evaluate(it, gate) } == ToolExposureDecision.Allow
        } }
    }
    suspend fun bind(turn: ConversationTurn, cmd: SheetReviewCommand): BoundSheetReview? {
        val e = evidence(turn, cmd.tool) ?: return null
        if (cmd.tool != SHEET_STATUS && (e.state != "PREVIEW" || e.chart?.points.isNullOrEmpty())) return null
        // A gesture can change labels/style only. The committed receipt is still the sole source of cells.
        val live = draft.get()?.takeIf { e.state == "PREVIEW" && it.turn == turn.id &&
            it.chat == turn.conversationId && it.selection == e.selection }
        val kind = cmd.kind?.let { SheetChartKind.valueOf(it) } ?: live?.kind ?: e.kind ?: SheetChartKind.BAR
        if (e.state != "PREVIEW" && e.kind != null && kind != e.kind) return null
        val current = graph.currentScreenContext.read()?.metadata
        if (current?.activeTool == "sheets" && cmd.tool != SHEET_STATUS &&
            (current.objectId != e.selection.noteId || current.sourceVersion != e.selection.revision.toString() ||
                current.selectionTruncated || (current.selectionIds.isNotEmpty() &&
                    current.selectionIds != e.selection.rows.map { HaloSheetCell(it, e.selection.column).address }))) return null
        val displayed = live?.labels ?: e.labels
        val labels = SheetReportLabels(cmd.title ?: displayed.chartTitle, cmd.series ?: displayed.seriesName)
        val currentRow = live?.focusRow ?: e.focusRow
        val focusRow = when {
            cmd.tool != SHEET_CHART -> null
            cmd.point == null -> currentRow
            else -> e.chart?.moveFocus(cmd.point ?: return null, currentRow) ?: return null
        }
        val args = e.selection.arguments() + labels.fields() + ("reviewTurnId" to turn.id) +
            (focusRow?.let { mapOf("focusRow" to it) } ?: emptyMap()) +
            (if (cmd.tool == SHEET_CHART && cmd.kind == null && e.kind == null && live == null) emptyMap() else mapOf("chartKind" to kind.name))
        val prefix = sheetPlanPrefix(turn.id, args)
        if (cmd.tool == SHEET_SAVE && graph.agentRunStore.observeRuns().first().any { prior ->
            RunContinuityResolver.conversationId(prior) == turn.conversationId && prior.steps.filterIsInstance<AgentStep.PlanCreated>().any {
                it.steps == listOf(SHEET_SAVE) && it.planId.startsWith(prefix)
            }
        }) return null
        val family = graph.kidsPreferences.adultActionRevision()
        return BoundSheetReview(args, "$prefix$family")
    }
    suspend fun allowed(run: AgentRun, tool: String, canonical: String): Boolean {
        val chat = RunContinuityResolver.conversationId(run) ?: return false
        val plan = run.steps.filterIsInstance<AgentStep.PlanCreated>().singleOrNull() ?: return false
        if (plan.steps != listOf(tool) || tool !in setOf(SHEET_CHART, SHEET_SAVE, SHEET_STATUS)) return false
        val fields = ToolArgumentCanonicalizer.parseToArgumentsMap(canonical).filterValues { it != null }.mapValues { it.value!! }
        val turnId = fields["reviewTurnId"] as? String ?: return false
        val family = plan.planId.substringAfterLast(':').toLongOrNull() ?: return false
        if (plan.planId != sheetPlanPrefix(turnId, fields) + family) return false
        val turn = graph.conversationStore.turnsForConversation(chat).singleOrNull { it.id == turnId } ?: return false
        val e = evidence(turn, tool) ?: return false
        if (tool != SHEET_STATUS && (e.state != "PREVIEW" || e.chart?.points.isNullOrEmpty())) return false
        val kind = fields["chartKind"]
        if ((tool != SHEET_CHART || kind != null) && SheetChartKind.entries.none { it.name == kind }) return false
        if (e.state != "PREVIEW" && e.kind != null && e.kind.name != kind) return false
        val labels = SheetReportLabels(fields["chartTitle"] as? String, fields["seriesName"] as? String)
        if (e.state != "PREVIEW" && labels != e.labels) return false
        val focus = if ("focusRow" in fields) {
            if (tool != SHEET_CHART) return false
            val row = (fields["focusRow"] as? Number)?.toString()?.toIntOrNull() ?: return false
            if (e.chart?.points?.none { it.row == row } != false) return false
            mapOf("focusRow" to row)
        } else emptyMap()
        val expected = e.selection.arguments() + labels.fields() + focus + ("reviewTurnId" to turnId) +
            (if (tool == SHEET_CHART && kind == null) emptyMap() else mapOf("chartKind" to requireNotNull(kind)))
        if (ToolArgumentCanonicalizer.canonicalize(expected) != canonical) return false
        if (runCatching { graph.kidsPreferences.requireAdultAction(family) }.isFailure) return false
        return graph.conversationStore.activeConversationId() == chat
    }
}

internal fun sheetRange(id: String, revision: Long, range: String, visible: List<String>): SheetChartSelection? {
    fun cell(name: String): HaloSheetCell? {
        val col = name.takeWhile { it in 'A'..'Z' }
        val index = (0 until WorkspaceCsv.MAX_COLUMNS).firstOrNull { sheetColumnName(it) == col } ?: return null
        val row = name.drop(col.length).toIntOrNull()?.takeIf { it in 1..WorkspaceCsv.MAX_ROWS } ?: return null
        return HaloSheetCell(row - 1, index)
    }
    val cells = if (range == "selection") visible.map { cell(it) ?: return null } else {
        val pair = range.split(':').takeIf { it.size == 2 } ?: return null
        val first = cell(pair.first()) ?: return null
        val last = cell(pair.last()) ?: return null
        if (first.column != last.column || last.row - first.row !in 0 until SheetChartSelection.MAX_ROWS) return null
        (first.row..last.row).map { HaloSheetCell(it, first.column) }
    }
    val column = cells.firstOrNull()?.column ?: return null
    if (cells.any { it.column != column } || visible.isNotEmpty() && visible != cells.map { it.address }) return null
    return runCatching { SheetChartSelection(id, revision, column, cells.map { it.row }) }.getOrNull()
}
