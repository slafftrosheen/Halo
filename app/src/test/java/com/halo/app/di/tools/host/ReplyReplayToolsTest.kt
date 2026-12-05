package com.halo.app.di.tools.host

import com.halo.cognition.language.NativeRepeatReplyFeedback
import com.halo.cognition.language.NativeRepeatReplyIntent
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.AiContextPolicy
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReplyReplayToolsTest {
    private val request = ToolCall("repeat", NativeRepeatReplyIntent.TOOL, emptyMap())
    private val authority = ToolExecutionContext(interactionId = "command", directUserAuthority = true, conversationId = "active")

    @Test fun dispatchReturnsOnlyTheQueuedPlaybackId() = runTest {
        val tools = ReplyReplayTools({ true }) { chat, interaction ->
            assertEquals("active", chat)
            assertEquals("command", interaction)
            "87c206f6-093f-491d-ad73-840c0630b1ad"
        }
        val result = tools.execute(request, authority) as ToolExecutionResult.Success
        assertEquals(ActionTruth.DISPATCHED, result.actionTruth)
        val receipt = JSONObject(result.output)
        assertEquals(setOf("status", "transactionId"), receipt.keys().asSequence().toSet())
        assertEquals("QUEUED", receipt.getString("status"))
    }

    @Test fun deniesModelCallsHiddenPlaybackAndCallerSuppliedSources() = runTest {
        val tools = ReplyReplayTools({ true }) { _, _ -> error("Unauthorized playback") }
        val background = ReplyReplayTools({ false }) { _, _ -> error("Background playback") }
        assertEquals(ToolRejectionKind.PERMISSION_REQUIRED, (tools.execute(request) as ToolExecutionResult.Rejected).kind)
        assertEquals(ToolRejectionKind.PERMISSION_REQUIRED, (background.execute(request, authority) as ToolExecutionResult.Rejected).kind)
        assertEquals(ToolRejectionKind.INVALID_ARGUMENTS,
            (tools.execute(request.copy(arguments = mapOf("conversationId" to "different")), authority) as ToolExecutionResult.Rejected).kind)
        assertEquals(NativeRepeatReplyFeedback.UNAVAILABLE.reply,
            (tools.execute(request, authority.copy(conversationId = null)) as ToolExecutionResult.Rejected).reason)
    }

    @Test fun registeredContractRetainsBothInputChannelsAndNeverReplaysTheMutation() {
        val tools = ReplyReplayTools({ true }) { _, _ -> null }
        val descriptor = ReplyReplayTools.descriptor(tools.definitions().single())
        assertEquals(ReplaySafety.NEVER_REPLAY, descriptor.security.replaySafety)
        val registry = ToolRegistry(listOf(tools), listOf(descriptor))
        assertTrue(registry.operabilityReport(listOf(ToolFeatureOperability("repeat spoken reply", setOf(descriptor.name)))).isEmpty())
        val policy = ToolExposureContext(policy = AiContextPolicy(includeAvailableTools = true))
        val gate = DefaultToolExposureGate()
        assertEquals(ToolExposureDecision.Allow, gate.evaluate(descriptor, policy))
        assertEquals(ToolExposureDecision.Deny(ToolExposureDenyReason.POLICY_DENIED),
            gate.evaluate(descriptor, policy.copy(isLocalTarget = false)))
    }
}
