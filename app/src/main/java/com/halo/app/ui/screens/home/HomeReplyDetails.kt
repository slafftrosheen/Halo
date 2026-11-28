package com.halo.app.ui.screens.home

import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.agent.AgentRun
import com.halo.runtime.cognition.agent.AgentStep
import com.halo.runtime.cognition.continuity.RunContinuityResolver
import com.halo.runtime.cognition.conversation.ConversationTurn

enum class HomeReplyActionStatus(val label: String) {
    CONFIRMED("Confirmed"),
    UNVERIFIED("Completion unverified"),
    FAILED("Failed"),
    BLOCKED("Blocked"),
    ATTENTION("Needs your review"),
}

data class HomeReplyAction(val toolId: String, val status: HomeReplyActionStatus)

internal fun homeReplyModel(metadata: Map<String, String>): String? =
    safeReplyIdentity(metadata["resolvedModelId"]) ?: safeReplyIdentity(metadata["modelId"])

internal fun safeReplyIdentity(value: String?): String? =
    value?.trim()?.takeIf { it.isNotEmpty() && it.length <= 160 && it.none(Char::isISOControl) }

/** Confine receipts to a committed reply's exact run and surface only a name and journal status. */
internal fun homeReplyActions(turns: List<ConversationTurn>, runs: List<AgentRun>, conversationId: String): Map<String, List<HomeReplyAction>> {
    if (conversationId.isBlank() || runs.isEmpty()) return emptyMap()
    val runsById = runs.associateBy { it.id.value }
    return buildMap {
        for (turn in turns) {
            if (turn.conversationId != conversationId || turn.assistantText.isBlank()) continue
            val run = runsById[turn.metadata["runId"]] ?: continue
            if (run.interactionId.value != turn.metadata["interactionId"] ||
                RunContinuityResolver.conversationId(run) != conversationId) continue
            val actions = linkedMapOf<String, HomeReplyAction>()
            for (step in run.steps) {
                if (step.runId != run.id) continue
                when (step) {
                    is AgentStep.ToolOutcomeRecorded -> actions[step.toolCallId] =
                        HomeReplyAction(step.toolId, journalActionStatus(step.success, step.actionTruth))
                    is AgentStep.ToolRejected -> actions.putIfAbsent(step.toolCallId,
                        HomeReplyAction(step.toolId, if (step.requiresUserAction) HomeReplyActionStatus.ATTENTION else HomeReplyActionStatus.BLOCKED))
                    is AgentStep.ToolCompleted -> actions.putIfAbsent(step.toolCallId,
                        HomeReplyAction(step.toolId, journalActionStatus(step.success, step.actionTruth)))
                    is AgentStep.ToolFailed -> actions.putIfAbsent(step.toolCallId, HomeReplyAction(step.toolId, HomeReplyActionStatus.FAILED))
                    else -> Unit
                }
            }
            if (actions.isNotEmpty()) put(turn.id, actions.values.toList())
        }
    }
}

private fun journalActionStatus(success: Boolean, truth: ActionTruth): HomeReplyActionStatus = when {
    !success || truth == ActionTruth.FAILED -> HomeReplyActionStatus.FAILED
    truth == ActionTruth.CONFIRMED -> HomeReplyActionStatus.CONFIRMED
    else -> HomeReplyActionStatus.UNVERIFIED
}
