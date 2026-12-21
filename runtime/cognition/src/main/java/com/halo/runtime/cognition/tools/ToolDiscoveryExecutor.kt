package com.halo.runtime.cognition.tools

import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import kotlin.coroutines.coroutineContext

/**
 * AGENTIC-001 `halo_discover_tools`.
 *
 * A small local model should be able to ask "alarm" and receive `halo_set_alarm`
 * instead of already knowing Halo's internal ids. Discovery is searchable by plain
 * words, accepts explicit ids, and its result declares exactly which tools become
 * callable on the next turn.
 */
class ToolDiscoveryExecutor(
    private val discoveryProvider: () -> ToolDiscoveryService,
) : ToolExecutor {

    constructor(discovery: ToolDiscoveryService) : this({ discovery })

    override fun definitions(): List<ToolDefinition> =
        listOf(ToolDiscoveryService.discoveryToolDefinition())

    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
        val discovery = discoveryProvider()

        val requested = toolCall.arguments["toolIds"]?.let { value ->
            when (value) {
                is List<*> -> value.filterIsInstance<String>()
                is String -> listOf(value)
                else -> emptyList()
            }
        }.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }

        val query = (toolCall.arguments["query"] as? String)?.trim().orEmpty()

        val allows = coroutineContext[ToolDiscoveryScope]?.allows ?: { _: ToolDescriptor -> true }
        if (toolCall.arguments["catalogue"] == true) {
            return ToolExecutionResult.Success(
                toolCallId = toolCall.id,
                toolId = toolCall.functionName,
                output = ToolResultEnvelope.success(actionTruth = ActionTruth.ACKNOWLEDGED,
                    details = discovery.skillSummary(allows)),
                actionTruth = ActionTruth.ACKNOWLEDGED,
            )
        }
        if (requested.isEmpty() && query.isEmpty()) {
            val catalogue = discovery.catalogueSummary(allows)
            return ToolExecutionResult.Success(
                toolCallId = toolCall.id,
                toolId = toolCall.functionName,
                output = ToolResultEnvelope.success(
                    actionTruth = ActionTruth.ACKNOWLEDGED,
                    details = "status=needs_input\nProvide query or toolIds.\n$catalogue",
                ),
                actionTruth = ActionTruth.ACKNOWLEDGED,
            )
        }

        val candidates = discovery.discover(query, requested, allows)
        if (candidates.isEmpty()) {
            return ToolExecutionResult.Success(
                toolCallId = toolCall.id,
                toolId = toolCall.functionName,
                output = ToolResultEnvelope.success(
                    actionTruth = ActionTruth.ACKNOWLEDGED,
                    reasonCode = "NO_MATCHES",
                    details = buildString {
                        append("status=no_matches\n")
                        append("next=TRY_DIFFERENT_WORDS_OR_ANSWER_WITHOUT_A_TOOL")
                    },
                ),
                actionTruth = ActionTruth.ACKNOWLEDGED,
            )
        }

        val expandable = candidates.map { it.name }

        val details = buildString {
            append("status=discovered\n")
            append("count=").append(candidates.size).append('\n')
            append(discovery.describe(candidates)).append('\n')
            append("next=USE_MATCHING_ACTION_OR_REFINE_SEARCH\n")
            append("Use an action only if it satisfies the requested effect and relationship. Otherwise search again with those details; discovered matches are not proof that the requested work is complete.")
        }

        return ToolExecutionResult.Success(
            toolCallId = toolCall.id,
            toolId = toolCall.functionName,
            output = ToolResultEnvelope.success(
                actionTruth = ActionTruth.ACKNOWLEDGED,
                details = details,
            ),
            actionTruth = ActionTruth.ACKNOWLEDGED,
            exposureToolNames = expandable,
        )
    }
}
