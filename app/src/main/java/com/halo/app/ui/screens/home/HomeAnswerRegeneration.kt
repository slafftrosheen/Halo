package com.halo.app.ui.screens.home

import com.halo.runtime.cognition.agent.*
import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.runtime.cognition.conversation.isPlaybackControl

/** Positive evidence only. A missing journal or an unfamiliar checkpoint is not an answer-only run. */
internal fun canRegenerateAnswer(turn: ConversationTurn, run: AgentRun): Boolean {
    val provider = turn.metadata["providerId"] ?: return false
    val request = turn.metadata["requestId"]?.takeIf(String::isNotBlank) ?: return false
    if (turn.isPlaybackControl || provider.isBlank() || provider == "native" || turn.userText.isBlank() ||
        turn.assistantText.isBlank() || turn.metadata["runId"] != run.id.value || run.parentRunId != null ||
        run.state != AgentRunState.COMPLETED || run.interactionId.value != turn.metadata["interactionId"]) return false
    val steps = run.steps
    if (steps.any { it.runId != run.id || when (it) {
        is AgentStep.RunPrepared, is AgentStep.ProviderTurnStarted, is AgentStep.ProviderTurnCompleted,
        is AgentStep.ResponseProduced, is AgentStep.ResponseCommitted -> false
        is AgentStep.ContinuityBound -> it.conversationId != turn.conversationId
        else -> true
    } }) return false
    val prepared = steps.filterIsInstance<AgentStep.RunPrepared>().singleOrNull() ?: return false
    val start = steps.filterIsInstance<AgentStep.ProviderTurnStarted>().singleOrNull() ?: return false
    val end = steps.filterIsInstance<AgentStep.ProviderTurnCompleted>().singleOrNull() ?: return false
    val reply = steps.filterIsInstance<AgentStep.ResponseProduced>().singleOrNull() ?: return false
    val commit = steps.filterIsInstance<AgentStep.ResponseCommitted>().singleOrNull() ?: return false
    return run.request == turn.userText && end.assistantText == turn.assistantText && reply.text == turn.assistantText &&
        end.payloadRefId == null && reply.payloadRefId == null && end.finishReason == "stop" &&
        prepared.kind == AgentRunKind.INTERACTIVE && prepared.conversationId == turn.conversationId &&
        start.providerId == provider && start.toolUseMode == "NONE" && start.workloadKind == "CONVERSATION" &&
        start.exposedToolIds.isEmpty() && start.requiredToolIds.isEmpty() && start.contextRequirements.isEmpty() &&
        start.turnId == end.turnId && end.toolCalls.isEmpty() && reply.responseId == request &&
        commit.commitId == "${run.id.value}:$request" && turn.metadata["commitId"] == commit.commitId &&
        commit.interactionId == run.interactionId.value && listOf(prepared, start, end, reply, commit).map(steps::indexOf).zipWithNext().all { (a,b) -> a < b }
}
