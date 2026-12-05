package com.halo.app.di.tools.host

import com.halo.app.data.workspace.AdaptiveSlot
import com.halo.app.data.workspace.AdaptiveWidgetDraftEntry
import com.halo.cognition.language.NativeTodayWidgetIntent
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.skills.DefaultSkillRegistry
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.AiContextPolicy
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AdaptiveWidgetDraftToolsTest {
    @Test fun localDirectRequestsPrepareOrderedLocalizedBlocksAndAnEmptyDraftNeedsChoices() = runTest {
        val sent = mutableListOf<AdaptiveWidgetDraftEntry>()
        val tools = AdaptiveWidgetDraftTools(adultRevision = { 7L }) { draft -> sent.add(draft) }
        withContext(RunToolScope(AgentRunId("local"))) {
            for (request in listOf("weather and tasks", "погодой и задачами",
                "laikapstākļiem un uzdevumiem", "pogodą i zadaniami", "")) {
                val result = tools.execute(call(request), toolContext) as ToolExecutionResult.Success
                assertEquals(ActionTruth.DISPATCHED, result.actionTruth)
                assertEquals("REVIEW_REQUESTED", JSONObject(result.output).getString("status"))
                assertEquals(if (request.isEmpty()) emptyList() else listOf(AdaptiveSlot.WEATHER, AdaptiveSlot.TASKS), sent.last().sections)
                assertEquals(7L, sent.last().familyRevision)
                assertEquals(sent.last(), AdaptiveWidgetDraftEntry.parse(sent.last().route()))
                assertFalse(sent.last().route().contains(' '))
            }
        }
    }

    @Test fun noDraftIsDispatchedForUntrustedOrInvalidCalls() = runTest {
        val tools = AdaptiveWidgetDraftTools(adultRevision = { 7L }) { error("Unexpected navigation") }
        assertTrue(tools.execute(call("tasks"), toolContext) is ToolExecutionResult.Rejected)
        withContext(RunToolScope(AgentRunId("remote"), targetIsLocal = false)) {
            assertTrue(tools.execute(call("tasks"), toolContext) is ToolExecutionResult.Rejected)
        }
        withContext(RunToolScope(AgentRunId("local"))) {
            assertTrue(tools.execute(call("tasks")) is ToolExecutionResult.Rejected)
            assertTrue(tools.execute(call("a\nb"), toolContext) is ToolExecutionResult.Rejected)
            assertTrue(tools.execute(call("a").copy(arguments = mapOf("request" to "weather", "title" to "Test")),
                toolContext) is ToolExecutionResult.Rejected)
            val locked = AdaptiveWidgetDraftTools(adultRevision = { null }) { error("Locked navigation") }
            assertTrue(locked.execute(call("tasks"), toolContext) is ToolExecutionResult.Rejected)
            val occupied = AdaptiveWidgetDraftTools(adultRevision = { 7L }) { false }
            assertTrue(occupied.execute(call("tasks"), toolContext) is ToolExecutionResult.Rejected)
        }
    }

    @Test fun routeRejectsDuplicateUnknownAndNoncanonicalInput() {
        for (route in listOf("home/widget-draft/TASKS,TASKS/2", "home/widget-draft/OTHER/2",
            "home/widget-draft/TASKS/-1", "home/widget-draft/TASKS/02",
            "home/widget-draft/TASKS/2?save=true", "home/widget-draft/TASKS,/2")) {
            assertNull(route, AdaptiveWidgetDraftEntry.parse(route))
        }
    }

    @Test fun registeredDraftContractIsPresentAndNeverReplays() {
        val tools = AdaptiveWidgetDraftTools({ null }) { false }
        val definition = tools.definitions().single()
        val descriptor = AdaptiveWidgetDraftTools.descriptor(definition)
        val registry = ToolRegistry(listOf(tools), listOf(descriptor))
        assertTrue(registry.operabilityReport(listOf(ToolFeatureOperability("Today widget draft", setOf(definition.name)))).isEmpty())
        val skill = DefaultSkillRegistry.defaultBuiltInSkills().single { it.id.value == "halo.instruments" }
        assertTrue(definition.name in skill.tools)
        assertEquals(ReplaySafety.NEVER_REPLAY, descriptor.security.replaySafety)
        assertEquals(ToolOperation.PRESENT, descriptor.operability?.operation)
        val local = ToolExposureContext(policy = AiContextPolicy(includeAvailableTools = true, allowCloudWorkspace = true))
        val gate = DefaultToolExposureGate()
        assertEquals(ToolExposureDecision.Allow, gate.evaluate(descriptor, local))
        assertEquals(ToolExposureDecision.Deny(ToolExposureDenyReason.POLICY_DENIED),
            gate.evaluate(descriptor, local.copy(isLocalTarget = false)))
    }

    private val toolContext = ToolExecutionContext(directUserAuthority = true)
    private fun call(request: String) = ToolCall("today-draft", NativeTodayWidgetIntent.TOOL, mapOf("request" to request))
}
