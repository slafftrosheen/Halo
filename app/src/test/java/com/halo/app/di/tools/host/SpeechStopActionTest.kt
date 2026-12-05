package com.halo.app.di.tools.host

import com.halo.cognition.language.NativeStopSpeechIntent
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.skills.DefaultSkillRegistry
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.AiContextPolicy
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SpeechStopActionTest {
    private val request = ToolCall("stop", NativeStopSpeechIntent.TOOL, emptyMap())
    private val direct = ToolExecutionContext(directUserAuthority = true)

    @Test fun exactLocalDirectStopCallsTheOutputOwnerOnce() = runTest {
        var stops = 0
        withContext(RunToolScope(AgentRunId("stop-local"))) {
            val result = SpeechStopAction.execute(request, direct, { true }) { stops++ } as ToolExecutionResult.Success
            assertEquals(ActionTruth.DISPATCHED, result.actionTruth)
            assertEquals("""{"status":"STOP_REQUESTED"}""", result.output)
        }
        assertEquals(1, stops)
    }

    @Test fun stopRejectsRemoteBackgroundIndirectAndOverSpecifiedRequests() = runTest {
        val failStop: suspend () -> Unit = { error("Unexpected stop") }
        assertTrue(SpeechStopAction.execute(request, direct, { true }, failStop) is ToolExecutionResult.Rejected)
        withContext(RunToolScope(AgentRunId("remote"), targetIsLocal = false)) {
            assertTrue(SpeechStopAction.execute(request, direct, { true }, failStop) is ToolExecutionResult.Rejected)
        }
        withContext(RunToolScope(AgentRunId("local"))) {
            assertTrue(SpeechStopAction.execute(request, ToolExecutionContext(), { true }, failStop) is ToolExecutionResult.Rejected)
            assertTrue(SpeechStopAction.execute(request, direct, { false }, failStop) is ToolExecutionResult.Rejected)
            assertTrue(SpeechStopAction.execute(request.copy(arguments = mapOf("deviceId" to "other")),
                direct, { true }, failStop) is ToolExecutionResult.Rejected)
        }
    }

    @Test fun stopContractIsVersionedLocalAndNeverReplays() {
        val definition = SpeechStopAction.definition
        val descriptor = SpeechStopAction.descriptor(definition)
        val skill = DefaultSkillRegistry.defaultBuiltInSkills().single { it.id.value == "halo.assistant" }
        assertTrue(definition.name in skill.tools)
        assertEquals(emptyList<ToolOperabilityProblem>(), ToolOperabilityReview.inspect(
            listOf(ToolFeatureOperability("Halo speech stop", setOf(definition.name))), listOf(descriptor)))
        assertEquals(ReplaySafety.NEVER_REPLAY, descriptor.security.replaySafety)
        val local = ToolExposureContext(policy = AiContextPolicy(includeAvailableTools = true))
        val gate = DefaultToolExposureGate()
        assertEquals(ToolExposureDecision.Allow, gate.evaluate(descriptor, local))
        assertEquals(ToolExposureDecision.Deny(ToolExposureDenyReason.POLICY_DENIED),
            gate.evaluate(descriptor, local.copy(isLocalTarget = false)))
    }
}
