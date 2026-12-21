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
        val kind = cmd.kind?.let { SheetChartKind.valueOf(it) } ?: e.kind ?: SheetChartKind.BAR
        if (e.kind != null && kind != e.kind) return null
        val labels = SheetReportLabels(cmd.title ?: e.labels.chartTitle, cmd.series ?: e.labels.seriesName)
        val args = e.selection.arguments() + labels.fields() + ("reviewTurnId" to turn.id) +
            (if (cmd.tool == SHEET_CHART) emptyMap() else mapOf("chartKind" to kind.name))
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
        if (tool != SHEET_CHART && (SheetChartKind.entries.none { it.name == kind } || e.kind?.let { it.name != kind } == true)) return false
        val labels = SheetReportLabels(fields["chartTitle"] as? String, fields["seriesName"] as? String)
        if (e.kind != null && labels != e.labels) return false
        val expected = e.selection.arguments() + labels.fields() + ("reviewTurnId" to turnId) +
            (if (tool == SHEET_CHART) emptyMap() else mapOf("chartKind" to requireNotNull(kind)))
        if (ToolArgumentCanonicalizer.canonicalize(expected) != canonical) return false
        if (runCatching { graph.kidsPreferences.requireAdultAction(family) }.isFailure) return false
        return graph.conversationStore.activeConversationId() == chat
    }
}
