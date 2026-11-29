package com.halo.runtime.cognition.agent.recovery

import com.halo.runtime.cognition.agent.*
import com.halo.runtime.cognition.tools.ToolResultEnvelope

/**
 * RUNTIME-018 provider-neutral continuation transcript.
 *
 * Enough provider-neutral information to continue the model conversation after
 * process death, rebuilt from durable evidence — never by asking the provider to
 * "invent" what happened. Provider adapters translate [AgentContinuationMessage]s
 * into their own message types.
 */
data class AgentContinuation(
    val messages: List<AgentContinuationMessage>,
    val exposedToolIds: Set<String>,
    val providerId: String?,
    val modelId: String?,
)

data class AgentContinuationMessage(
    val role: AgentContinuationRole,
    val text: String,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val toolCalls: List<ProviderToolCallRecord> = emptyList(),
)

enum class AgentContinuationRole { USER, ASSISTANT, TOOL }

/**
 * Rebuilds the tool-loop transcript from durable journal evidence:
 * run request -> assistant tool calls (ProviderTurnCompleted) -> tool outcomes
 * (ToolOutcomeRecorded) -> repeated per round.
 */
object AgentContinuationAssembler {

    fun fromJournal(run: AgentRun, excludeLastCompletedTurn: Boolean = false): AgentContinuation {
        val messages = mutableListOf(AgentContinuationMessage(AgentContinuationRole.USER, run.request))
        val turnIndices = run.steps.indices.filter { run.steps[it] is AgentStep.ProviderTurnCompleted }
        val count = if (excludeLastCompletedTurn) (turnIndices.size - 1).coerceAtLeast(0) else turnIndices.size
        for (ordinal in 0 until count) {
            val index = turnIndices[ordinal]
            val turn = run.steps[index] as AgentStep.ProviderTurnCompleted
            val receiptSteps = run.steps.subList(index + 1, turnIndices.getOrElse(ordinal + 1) { run.steps.size })
            messages += AgentContinuationMessage(AgentContinuationRole.ASSISTANT, turn.assistantText, toolCalls = turn.toolCalls)
            for (call in turn.toolCalls) {
                val result = resultFor(receiptSteps, call)
                if (result == null && ordinal == turnIndices.lastIndex) continue
                messages += AgentContinuationMessage(
                    AgentContinuationRole.TOOL,
                    result ?: ToolResultEnvelope.failure("RECOVERY_RESULT_UNAVAILABLE", ActionTruth.UNKNOWN,
                        details = "Do not repeat this action without checking the original outcome."),
                    toolCallId = call.toolCallId,
                    toolName = call.toolName,
                )
            }
        }

        val started = run.steps.filterIsInstance<AgentStep.ProviderTurnStarted>().lastOrNull()
        return AgentContinuation(messages, started?.exposedToolIds.orEmpty(), started?.providerId, started?.modelId)
    }

    /** Only receipts written after this declaration can settle the latest tool batch. */
    internal fun pendingCalls(run: AgentRun): List<ProviderToolCallRecord> {
        val index = run.steps.indexOfLast { it is AgentStep.ProviderTurnCompleted }
        val turn = run.steps.getOrNull(index) as? AgentStep.ProviderTurnCompleted ?: return emptyList()
        val receiptSteps = run.steps.subList(index + 1, run.steps.size)
        return turn.toolCalls.filter { resultFor(receiptSteps, it) == null }
    }

    private fun resultFor(steps: List<AgentStep>, call: ProviderToolCallRecord): String? {
        val step = steps.asReversed().firstOrNull { candidate ->
            when (candidate) {
                is AgentStep.ToolOutcomeRecorded -> candidate.toolCallId == call.toolCallId && candidate.toolId == call.toolName
                is AgentStep.ToolRejected -> candidate.toolCallId == call.toolCallId && candidate.toolId == call.toolName
                is AgentStep.ToolCompleted -> candidate.toolCallId == call.toolCallId && candidate.toolId == call.toolName
                is AgentStep.ToolFailed -> candidate.toolCallId == call.toolCallId && candidate.toolId == call.toolName
                else -> false
            }
        } ?: return null
        return when (step) {
            is AgentStep.ToolOutcomeRecorded -> step.output
            is AgentStep.ToolRejected -> step.modelResult
            is AgentStep.ToolCompleted -> step.resultSummary
            is AgentStep.ToolFailed ->
                "tool_result: status=failed reason_code=PERMANENT retryable=false\nreason: " +
                    step.reason.replace('\n', ' ').take(512)
            else -> null
        }
    }
}

/** A later completed attempt supersedes any abandoned start from a crashed attempt. */
internal fun List<AgentStep>.latestOpenProviderTurn(): AgentStep.ProviderTurnStarted? =
    lastOrNull { it is AgentStep.ProviderTurnStarted || it is AgentStep.ProviderTurnCompleted }
        as? AgentStep.ProviderTurnStarted
