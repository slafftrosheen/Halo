package com.halo.runtime.cognition.agent.recovery

import com.halo.cognition.language.InteractionId
import com.halo.runtime.cognition.agent.*
import com.halo.runtime.cognition.tools.ReplaySafety
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ToolRecoveryTruthTest {
    private val id = AgentRunId("run-1")
    private val time = Instant.parse("2026-10-10T12:00:00Z")
    private val invocationId = ToolInvocationId("inv-1")
    private val planner = DefaultAgentRecoveryPlanner()

    private fun prepared() = AgentStep.ToolInvocationPrepared(
        AgentStepId("prep"), id, time, invocationId, "call-1", "halo_read",
        "{}", "digest", "key-1", 1, ReplaySafety.SAFE.name)

    private fun claimed() = AgentStep.ToolExecutionClaimed(
        AgentStepId("claim"), id, time, invocationId, "call-1", "halo_read",
        "key-1", ReplaySafety.SAFE.name)

    private fun run(vararg evidence: AgentStep) = AgentRun(
        id, InteractionId("interaction-1"), "Read status", AgentRunState.SUSPENDED,
        createdAt = time, updatedAt = time,
        steps = listOf(AgentStep.RunPrepared(AgentStepId("start"), id, time,
            AgentRunKind.INTERACTIVE, RunRecoveryPolicy.USER_RESUME)) + evidence)

    private fun plan(run: AgentRun) = planner.plan(run, null, CapabilitySnapshot())

    @Test fun safeClaimUsesOriginalKeyAndInteraction() {
        val p = plan(run(prepared(), claimed()))
        assertTrue(p is RecoveryPlan.RetryTool)
        p as RecoveryPlan.RetryTool
        assertEquals("key-1", p.invocation.idempotencyKey)
        assertEquals(InteractionId("interaction-1"), p.invocation.interactionId)
    }

    @Test fun legacyCompletionMustNotReplay() {
        val legacy = AgentStep.ToolCompleted(AgentStepId("completed"), id, time,
            "call-1", "halo_read", "done", true)
        assertFalse(plan(run(prepared(), claimed(), legacy)) is RecoveryPlan.RetryTool)
    }

    @Test fun unknownModernResultDoesNotBecomeSuccess() {
        val outcome = AgentStep.ToolOutcomeRecorded(AgentStepId("unknown"), id, time,
            invocationId, "call-1", "halo_read", true, "unverified", ActionTruth.UNKNOWN, null)
        assertTrue(plan(run(prepared(), claimed(), outcome)) is RecoveryPlan.UncertainExternalAction)
        assertEquals(ToolCallResolution.COMPLETION_UNKNOWN,
            resolveToolCalls(listOf("call-1"), listOf(prepared(), claimed(), outcome))["call-1"])
    }

    @Test fun unknownLegacyResultDoesNotBecomeSuccess() {
        val outcome = AgentStep.ToolCompleted(AgentStepId("legacy"), id, time,
            "call-1", "halo_read", "unsure", true, ActionTruth.UNKNOWN)
        assertTrue(plan(run(prepared(), claimed(), outcome)) is RecoveryPlan.UncertainExternalAction)
        assertEquals(ToolCallResolution.COMPLETION_UNKNOWN,
            resolveToolCalls(listOf("call-1"), listOf(prepared(), claimed(), outcome))["call-1"])
    }

    @Test fun orphanClaimCannotGuessReplaySafety() {
        assertTrue(plan(run(claimed())) is RecoveryPlan.UnsupportedLegacyState)
    }

    @Test fun mismatchedIdempotencyKeyIsBlocked() {
        assertTrue(plan(run(prepared(), claimed().copy(idempotencyKey = "wrong"))) is RecoveryPlan.UnsupportedLegacyState)
    }

    @Test fun sameEvidenceCannotBeClaimedAgain() {
        val first = run(prepared(), claimed())
        val result = plan(first)
        val claim = AgentStep.RecoveryClaimed(AgentStepId("recovery"), id, time,
            result::class.simpleName ?: "Unknown", recoveryEvidenceStepId(first))
        assertTrue(plan(first.copy(steps = first.steps + claim)) is RecoveryPlan.UncertainExternalAction)
    }

    @Test fun earlierOutcomeWithReusedToolCallIdDoesNotResolveLaterClaim() {
        val oldOutcome = AgentStep.ToolOutcomeRecorded(
            AgentStepId("old-outcome"), id, time, ToolInvocationId("prior-invocation"),
            "call-1", "halo_read", true, "previous result", ActionTruth.CONFIRMED, null)
        val result = plan(run(oldOutcome, prepared(), claimed()))
        assertTrue(result is RecoveryPlan.RetryTool)
    }

    @Test fun unrelatedInvocationCannotResolveAnActiveClaim() {
        val other = AgentStep.ToolOutcomeRecorded(
            AgentStepId("other-outcome"), id, time, ToolInvocationId("other-invocation"),
            "call-1", "halo_read", true, "different action", ActionTruth.CONFIRMED, null)
        val result = plan(run(prepared(), claimed(), other))
        assertTrue(result is RecoveryPlan.RetryTool)
    }

    @Test fun completedRetrySupersedesAbandonedProviderStartAndUsesDurableActionEvidence() {
        val original = AgentStep.ProviderTurnStarted(AgentStepId("original"), id, time, ProviderTurnId("first"),
            "provider", "model", "digest", emptySet(), setOf("TEXT"), toolUseMode = "REQUIRED")
        val retry = original.copy(id = AgentStepId("retry"), turnId = ProviderTurnId("retry"))
        val completed = AgentStep.ProviderTurnCompleted(AgentStepId("reply"), id, time, retry.turnId,
            "I completed your action.", emptyList(), "stop")
        val receipt = AgentStep.ToolCompleted(AgentStepId("handoff"), id, time, "handoff-call", "halo_open_settings",
            "Handed off to Android", true, ActionTruth.DISPATCHED)
        val recorded = run(original, retry, receipt, completed)

        assertNull(AgentCheckpointAssembler().assemble(recorded).openProviderTurn)
        val result = plan(recorded) as RecoveryPlan.CompleteFromRecordedResponse
        assertTrue(result.responseText.contains("completion is unverified"))
        assertNotEquals(completed.assistantText, result.responseText)

        val direct = recorded.copy(steps = recorded.steps.map {
            if (it == retry) retry.copy(toolUseMode = "NONE") else it
        })
        assertEquals(completed.assistantText, (plan(direct) as RecoveryPlan.CompleteFromRecordedResponse).responseText)
    }

    @Test fun requiredReadSurvivesRetryAndCannotBeReplacedBySupportingClock() {
        val start = AgentStep.ProviderTurnStarted(AgentStepId("question"), id, time, ProviderTurnId("question-turn"),
            "provider", "model", "digest", setOf("halo_current_time", "halo_study_current"),
            setOf("TOOLS"), toolUseMode = "REQUIRED", requiredToolIds = setOf("halo_study_current"))
        val answer = AgentStep.ProviderTurnCompleted(AgentStepId("answer"), id, time, start.turnId,
            "The lesson is finished.", emptyList(), "stop")
        val clock = AgentStep.ToolCompleted(AgentStepId("clock"), id, time, "clock", "halo_current_time",
            "Clock returned its current time", true, ActionTruth.CONFIRMED)
        val oldStop = AgentStep.RunGuardTriggered(AgentStepId("old-guard"), id, time,
            RunGuardReason.DEADLINE_EXCEEDED, 1, null, null, 1000, "Earlier attempt stopped")
        val unsupported = plan(run(oldStop, clock, start, answer)) as RecoveryPlan.CompleteFromRecordedResponse
        assertTrue(unsupported.responseText.contains("couldn’t verify"))
        assertNotEquals(answer.assistantText, unsupported.responseText)

        val lesson = AgentStep.ToolCompleted(AgentStepId("read"), id, time, "read", "halo_study_current",
            "Returned the saved lesson state", true, ActionTruth.ACKNOWLEDGED)
        val supported = plan(run(clock, start, lesson, answer)) as RecoveryPlan.CompleteFromRecordedResponse
        assertEquals(answer.assistantText, supported.responseText)
        assertTrue(run(clock).unverifiedRequiredAction(setOf("halo_study_current")) != null)
        assertNull(run(clock, lesson).unverifiedRequiredAction(setOf("halo_study_current")))
    }

    @Test fun confirmedReadCannotMaskFailedWriteAndOnlyConfirmedReceiptsAdvanceChecklist() {
        val read = AgentStep.ToolCompleted(AgentStepId("read"), id, time, "read", "halo_study_current",
            "Read result", true, ActionTruth.ACKNOWLEDGED)
        val failed = AgentStep.ToolFailed(AgentStepId("write"), id, time, "write", "halo_note_create", "Write failed")
        val handoff = AgentStep.ToolCompleted(AgentStepId("open"), id, time, "open", "halo_open_settings",
            "Dispatched", true, ActionTruth.DISPATCHED)
        assertTrue(run(read, failed).unverifiedRequiredAction()?.contains("one action failed") == true)
        assertEquals("1 / 2 steps complete", com.halo.runtime.cognition.interaction.PlanPresentationProjector
            .progressLine(listOf(read, handoff)))
        val unknownWrite = handoff.copy(id = AgentStepId("unknown-open"), actionTruth = ActionTruth.UNKNOWN)
        assertEquals(UNKNOWN_TOOL_OUTCOME_MESSAGE, run(read, unknownWrite).unverifiedRequiredAction())
    }
}
