package com.halo.runtime.cognition.context

import com.halo.sdk.provider.AIMessage
import com.halo.sdk.provider.AiContext
import com.halo.sdk.provider.AiContextPolicy
import com.halo.sdk.provider.AiRequest
import com.halo.sdk.provider.ProviderTurnKind
import com.halo.sdk.provider.Role
import com.halo.sdk.provider.ToolCall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CognitiveContextPlannerTest {

    @Test
    fun `context planner computes valid token layer budgets`() {
        val planner = CognitiveContextPlanner()
        val policy = AiContextPolicy(includeAvailableTools = true, includeMemories = true)

        val plan = planner.computePlan(
            modelContextWindowTokens = 8192,
            mode = CognitiveOperatingMode.AUTO,
            policy = policy
        )

        assertEquals(8192, plan.totalTokens)
        assertTrue(plan.responseReserveTokens in 256..2048)
        assertTrue(plan.framingReserveTokens in 128..1024)
        assertTrue(plan.toolBudgetTokens > 0)
        assertTrue(plan.memoryBudgetTokens > 0)
        assertTrue(plan.conversationBudgetTokens >= 512)

        val sum = plan.responseReserveTokens + plan.framingReserveTokens +
            plan.toolBudgetTokens + plan.explicitContextBudgetTokens +
            plan.memoryBudgetTokens + plan.conversationBudgetTokens

        assertTrue("Layer budgets sum $sum must not exceed total window ${plan.totalTokens}", sum <= plan.totalTokens)
    }

    @Test fun continuationReservesLatestRoundAndRequiredToolResultsAsCompleteGroups() {
        fun round(id: String, tool: String, result: String): List<AIMessage> = listOf(
            AIMessage(Role.ASSISTANT, "", toolCalls = listOf(ToolCall(id, tool, emptyMap()))),
            AIMessage(Role.TOOL, result, toolCallId = id),
        )
        val question = "Read the glasses catalogue"
        val input = AiContext(conversation = listOf(AIMessage(Role.SYSTEM, "Use tool results"),
            AIMessage(Role.USER, question)) +
            round("devices", "halo_saved_devices", "Actual saved device") +
            round("old", "halo_discover_tools", "old inventory ".repeat(2000)) +
            round("files", "halo_device_files_status", "Current catalogue") +
            round("latest", "halo_read_payload", "Current catalogue detail"))

        val fitted = CognitiveContextPlanner().fitProviderContext(1024,
            AiRequest(text = question, maxOutputTokens = 64, appendTextAsUserMessage = false,
                turnKind = ProviderTurnKind.TOOL_CONTINUATION), input,
            requiredToolIds = setOf("halo_saved_devices", "halo_device_files_status"))

        assertEquals(listOf("devices", "files", "latest"), fitted.conversation
            .filter { it.role == Role.TOOL }.map { it.toolCallId })
        assertEquals(listOf("devices", "files", "latest"), fitted.conversation.flatMap { it.toolCalls }.map { it.id })
    }
}
