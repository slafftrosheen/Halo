package com.halo.app.nativeactions

import com.halo.cognition.language.InteractionId
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.agent.AgentRun
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.agent.AgentRunKind
import com.halo.runtime.cognition.agent.AgentRunState
import com.halo.runtime.cognition.agent.AgentStep
import com.halo.runtime.cognition.agent.AgentStepId
import com.halo.runtime.cognition.agent.RunRecoveryPolicy
import com.halo.runtime.cognition.agent.ToolInvocationId
import com.halo.runtime.cognition.tools.ToolResultEnvelope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class NativePhotoEvidenceTest {
    private val first = "332ab22a-4b79-4afb-9e7d-a5e87cb56f56"
    private val second = "ff5d52ef-c614-42af-92cf-48b71642d616"

    @Test fun archivedResultsBindToExactCaptureAndChat() {
        val runs = listOf(cameraRun("chat", 1, first), cameraRun("chat", 2, second), cameraRun("other", 3, first))
        assertEquals(second, archivedPhonePhotoRequest(runs, "chat", null))
        assertEquals(first, archivedPhonePhotoRequest(runs, "chat", first))
        assertNull(archivedPhonePhotoRequest(runs, "other", second))
        assertNull(archivedPhonePhotoRequest(runs, "new-chat", null))
    }

    @Test fun claimedCaptureWithoutOutcomeBlocksFallbackToOlderPhoto() {
        val earlier = cameraRun("chat", 1, first)
        val interrupted = cameraRun("chat", 2)
        assertNull(archivedPhonePhotoRequest(listOf(earlier, interrupted), "chat", null))
        assertEquals(first, archivedPhonePhotoRequest(listOf(earlier, interrupted), "chat", first))
    }

    @Test fun rebindingAfterDispatchDoesNotMoveThePhotoToAnotherChat() {
        val original = cameraRun("chat", 1, first)
        val moved = original.copy(steps = original.steps + AgentStep.ContinuityBound(
            AgentStepId("move"), original.id, Instant.ofEpochMilli(2), "other"))
        assertEquals(first, archivedPhonePhotoRequest(listOf(moved), "chat", null))
        assertNull(archivedPhonePhotoRequest(listOf(moved), "other", null))
    }

    @Test fun receiptMustBelongToAClaimedCameraInvocation() {
        val original = cameraRun("chat", 1, first)
        val unclaimed = original.copy(steps = original.steps.filterNot { it is AgentStep.ToolExecutionClaimed })
        assertNull(archivedPhonePhotoRequest(listOf(unclaimed), "chat", null))
        val mismatched = original.copy(steps = original.steps.map {
            if (it is AgentStep.ToolOutcomeRecorded) it.copy(toolCallId = "another-call") else it
        })
        assertNull(archivedPhonePhotoRequest(listOf(mismatched), "chat", first))
    }

    private fun cameraRun(chat: String, time: Long, request: String? = null): AgentRun {
        val id = AgentRunId("run-$time")
        val now = Instant.ofEpochMilli(time)
        val invocation = AgentStep.ToolInvocationPrepared(AgentStepId("prepared-$time"), id, now,
            ToolInvocationId("invocation-$time"), "call-$time", "halo_native_destination",
            """{"destination":"photo_capture"}""", "digest", "key-$time", 1, "NEVER_REPLAY")
        val steps = buildList {
            add(AgentStep.RunPrepared(AgentStepId("run-$time"), id, now, AgentRunKind.NATIVE,
                RunRecoveryPolicy.USER_RESUME, chat))
            add(invocation)
            add(AgentStep.ToolExecutionClaimed(AgentStepId("claim-$time"), id, now, invocation.invocationId,
                invocation.toolCallId, invocation.toolId, invocation.idempotencyKey, invocation.replaySafety))
            if (request != null) add(AgentStep.ToolOutcomeRecorded(AgentStepId("outcome-$time"), id, now,
                invocation.invocationId, invocation.toolCallId, invocation.toolId, true,
                ToolResultEnvelope.ensureEnveloped("""{"requestId":"$request"}""", ActionTruth.DISPATCHED),
                ActionTruth.DISPATCHED, null))
        }
        return AgentRun(id, InteractionId("interaction-$time"), "Take a photo", AgentRunState.COMPLETED,
            createdAt = now, updatedAt = now, steps = steps)
    }
}
