package com.halo.app.ui.screens.home

import com.halo.cognition.language.InteractionId
import com.halo.runtime.cognition.agent.*
import com.halo.runtime.cognition.conversation.ConversationTurn
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class HomeAnswerRegenerationTest {
    private val id = AgentRunId("ordinary")
    private val now = Instant.EPOCH
    private val turn = ConversationTurn("t", "Why?", "Because.", 1, "chat", mapOf("providerId" to "local", "requestId" to "r", "interactionId" to "i", "runId" to "ordinary", "commitId" to "ordinary:r"))
    private val prepared = AgentStep.RunPrepared(AgentStepId("a"), id, now, AgentRunKind.INTERACTIVE, RunRecoveryPolicy.USER_RESUME, "chat")
    private val start = AgentStep.ProviderTurnStarted(AgentStepId("b"), id, now, ProviderTurnId("p"), "local", null, "hash", emptySet(), emptySet(), toolUseMode = "NONE", workloadKind = "CONVERSATION")
    private val end = AgentStep.ProviderTurnCompleted(AgentStepId("c"), id, now, start.turnId, turn.assistantText, emptyList(), "stop")
    private val reply = AgentStep.ResponseProduced(AgentStepId("d"), id, now, "r", turn.assistantText)
    private val commit = AgentStep.ResponseCommitted(AgentStepId("e"), id, now, "ordinary:r", "i")
    private val run = AgentRun(id, InteractionId("i"), turn.userText, AgentRunState.COMPLETED, createdAt = now, updatedAt = now, steps = listOf(prepared, start, end, reply, commit))

    @Test fun exactCompletedOrdinaryAnswerOnly() {
        assertTrue(canRegenerateAnswer(turn, run))
        for (wrong in listOf(turn.copy(conversationId = "other"), turn.copy(userText = "Replay"), turn.copy(assistantText = "Changed"), turn.copy(metadata = turn.metadata + ("providerId" to "native")))) assertFalse(canRegenerateAnswer(wrong, run))
        for (wrong in listOf(run.copy(parentRunId = AgentRunId("parent")), run.copy(steps = run.steps - commit), run.copy(steps = run.steps + commit), run.copy(state = AgentRunState.FAILED))) assertFalse(canRegenerateAnswer(turn, wrong))
    }
    @Test fun actionEvidenceAndEvenUnusedToolOffersAreNotRegenerable() {
        for (steps in listOf(listOf(prepared, start.copy(exposedToolIds = setOf("halo_calc_evaluate")), end, reply, commit),
            listOf(prepared, start.copy(toolUseMode = "REQUIRED"), end, reply, commit), listOf(prepared, start, end.copy(toolCalls = listOf(ProviderToolCallRecord("call", "action", "{}"))), reply, commit),
            run.steps + AgentStep.PlanCreated(AgentStepId("plan"), id, now, "plan", "change", listOf("write")))) assertFalse(canRegenerateAnswer(turn, run.copy(steps = steps)))
    }
}
