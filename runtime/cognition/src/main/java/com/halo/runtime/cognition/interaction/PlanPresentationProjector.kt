package com.halo.runtime.cognition.interaction

import com.halo.runtime.cognition.ExecutionPlan
import com.halo.runtime.cognition.Task
import com.halo.runtime.cognition.TaskState
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.agent.AgentInputRequest
import com.halo.runtime.cognition.agent.AgentStep
import com.halo.runtime.cognition.agent.currentRunGuardStop
import com.halo.runtime.cognition.agent.recordedToolReceipt

/**
 * MINING-P2-001 plan projection.
 *
 * Halo already owns the planner, `ExecutionPlan`, `Task`/`TaskState` and the durable `AgentRun`
 * journal. This projector does not create a second plan truth: it *reads* them and produces a
 * checklist.
 *
 * Harvested conceptually from Android-Agent's visible plan steps (PENDING / IN_PROGRESS / COMPLETED
 * progress projection). Their plan store was not copied — Halo's journal remains canonical, and the
 * agentic path derives **only verified execution phases** from journal evidence.
 */
object PlanPresentationProjector {

    /** From an explicit plan. Step text is derived from the task, never from model prose. */
    fun fromExecutionPlan(
        plan: ExecutionPlan,
        title: String? = null,
        conclusion: String? = null,
    ): StructuredPresentation {
        val items = plan.tasks.mapIndexed { index, task ->
            PresentationDirectiveItem(
                text = describe(task),
                state = mapTaskState(task.state),
            )
        }
        return PresentationTemplates.checklist(
            title = title ?: plan.goal.type.name,
            items = items.ifEmpty { listOf(PresentationDirectiveItem("Nothing to do", PresentationStepState.SKIPPED)) },
            conclusion = conclusion,
        )
    }

    /**
     * From the durable journal, for an agentic tool loop where no explicit plan exists.
     *
     * Each action uses its latest recorded phase. Only a confirmed effect or a returned
     * read result counts as completed.
     */
    fun fromJournal(
        steps: List<AgentStep>,
        title: String? = null,
        summary: String? = null,
    ): StructuredPresentation {
        val transactions = steps.filterIsInstance<AgentStep.UiTransactionRecorded>().map { it.transaction }
        if (transactions.isNotEmpty()) {
            val items = transactions.groupBy { it.toolCallId }.values.toList().takeLast(PresentationLimits.MAX_CHECKLIST_ITEMS).map { history ->
                val latest = history.last()
                val receipt = history.mapNotNull { it.receipt }.lastOrNull()
                val preview = history.mapNotNull { it.preview }.lastOrNull()
                val phase = (latest.searchStatus?.name ?: latest.phase.name).lowercase().replace('_', ' ')
                PresentationDirectiveItem(
                    text = "${preview?.description ?: "Observe screen"} · $phase".take(PresentationLimits.MAX_LIST_ITEM_CHARS),
                    state = when {
                        receipt?.actionTruth == com.halo.runtime.cognition.agent.ActionTruth.CONFIRMED -> PresentationStepState.COMPLETED
                        receipt?.actionTruth == com.halo.runtime.cognition.agent.ActionTruth.FAILED -> PresentationStepState.FAILED
                        receipt != null -> PresentationStepState.SKIPPED
                        latest.searchStatus != null -> PresentationStepState.COMPLETED
                        latest.phase == com.halo.runtime.cognition.ui.UiWorkflowPhase.WAITING_FOR_APPROVAL -> PresentationStepState.PENDING
                        latest.operation == null && latest.observation != null -> PresentationStepState.COMPLETED
                        else -> PresentationStepState.ACTIVE
                    })
            }
            return PresentationTemplates.checklist(title ?: "Phone operator", items, conclusion = summary)
        }
        val outcomes = steps.mapNotNull { step ->
            step.recordedToolReceipt()?.let { (it.toolCallId to it.toolId) to step.id }
        }.toMap()
        val claims = steps.filterIsInstance<AgentStep.ToolExecutionClaimed>()
            .associateBy { it.toolCallId to it.toolId }
        val currentStop = steps.currentRunGuardStop()
        val items = mutableListOf<PresentationDirectiveItem>()
        for (step in steps) {
            when (step) {
                is AgentStep.PlanCreated -> items += PresentationDirectiveItem(
                    text = "Plan recorded: ${step.summary}".take(300),
                    state = PresentationStepState.PENDING,
                )
                is AgentStep.ToolInvocationPrepared -> {
                    val key = step.toolCallId to step.toolId
                    if (key !in outcomes && key !in claims)
                        items += PresentationDirectiveItem("${step.toolId}: prepared", PresentationStepState.PENDING)
                }
                is AgentStep.ToolExecutionClaimed -> {
                    val key = step.toolCallId to step.toolId
                    if (key !in outcomes && claims[key]?.id == step.id)
                        items += PresentationDirectiveItem("${step.toolId}: running", PresentationStepState.ACTIVE)
                }
                is AgentStep.ToolOutcomeRecorded, is AgentStep.ToolCompleted,
                is AgentStep.ToolFailed, is AgentStep.ToolRejected -> {
                    val receipt = requireNotNull(step.recordedToolReceipt())
                    if (outcomes[receipt.toolCallId to receipt.toolId] == step.id) {
                        val (label, state) = when {
                            step is AgentStep.ToolRejected -> "not run" to PresentationStepState.SKIPPED
                            receipt.confirmsResult -> "completed" to PresentationStepState.COMPLETED
                            receipt.truth == ActionTruth.FAILED -> "failed" to PresentationStepState.FAILED
                            else -> "completion unverified" to PresentationStepState.SKIPPED
                        }
                        items += PresentationDirectiveItem("${receipt.toolId}: $label", state)
                    }
                }
                is AgentStep.ResourceBlocked -> items += PresentationDirectiveItem(
                    text = "${step.toolId}: waiting for a resource",
                    state = PresentationStepState.PENDING,
                )
                is AgentStep.InputRequested -> {
                    val resolved = steps.any { later ->
                        later is AgentStep.InputResolved && later.requestId == step.requestId
                    }
                    if (!resolved) {
                        items += PresentationDirectiveItem(
                            text = "Waiting for your input",
                            state = PresentationStepState.PENDING,
                        )
                    }
                }
                is AgentStep.RunGuardTriggered -> if (step == currentStop) items += PresentationDirectiveItem(
                    text = step.summary.take(300),
                    state = PresentationStepState.SKIPPED,
                )
                else -> Unit
            }
        }
        val bounded = items.take(PresentationLimits.MAX_CHECKLIST_ITEMS)
        return PresentationTemplates.checklist(
            title = title,
            items = bounded.ifEmpty { listOf(PresentationDirectiveItem("No recorded steps", PresentationStepState.SKIPPED)) },
            conclusion = summary,
        )
    }

    /** Compact "3 / 4 steps complete" line for collapsed Activity rows. */
    fun progressLine(steps: List<AgentStep>): String? {
        val presentation = fromJournal(steps)
        val checklist = presentation.root.childChecklist() ?: return null
        val total = checklist.items.size
        if (total == 0) return null
        val done = checklist.items.count { it.state == PresentationStepState.COMPLETED }
        val resolvedIds = steps.filterIsInstance<AgentStep.InputResolved>().map { it.requestId }.toSet()
        val waiting = steps.filterIsInstance<AgentStep.InputRequested>().any {
            it.input is AgentInputRequest.Approval && it.requestId !in resolvedIds
        }
        return buildString {
            append("$done / $total steps complete")
            if (waiting) append(" · Waiting for approval")
        }
    }

    private fun describe(task: Task): String = when (task) {
        is com.halo.runtime.cognition.ApplicationTask -> task.displayName.ifBlank { task.packageName }
        is com.halo.runtime.cognition.DeviceTask -> task.action
        is com.halo.runtime.cognition.MediaTask -> task.mediaAction
        is com.halo.runtime.cognition.NavigationTask -> "Navigate"
        is com.halo.runtime.cognition.CommunicationTask -> "Send message"
        is com.halo.runtime.cognition.MemoryTask -> task.memoryAction
        is com.halo.runtime.cognition.WebTask -> "Read web page"
        is com.halo.runtime.cognition.SystemTask -> task.command
        else -> "Step"
    }.take(PresentationLimits.MAX_LIST_ITEM_CHARS)

    private fun mapTaskState(state: TaskState): PresentationStepState = when (state) {
        TaskState.PENDING -> PresentationStepState.PENDING
        TaskState.RUNNING -> PresentationStepState.ACTIVE
        TaskState.COMPLETED -> PresentationStepState.COMPLETED
        TaskState.FAILED -> PresentationStepState.FAILED
        TaskState.CANCELLED -> PresentationStepState.SKIPPED
    }

    private fun PresentationNode.childChecklist(): PresentationNode.Checklist? = when (this) {
        is PresentationNode.Checklist -> this
        is PresentationNode.Card -> children.firstNotNullOfOrNull { it.childChecklist() }
        is PresentationNode.Column -> children.firstNotNullOfOrNull { it.childChecklist() }
        is PresentationNode.Row -> children.firstNotNullOfOrNull { it.childChecklist() }
        else -> null
    }
}
