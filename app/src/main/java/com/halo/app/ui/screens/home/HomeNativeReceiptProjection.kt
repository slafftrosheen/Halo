package com.halo.app.ui.screens.home

import com.halo.cognition.language.NativeDestination
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.agent.AgentRun
import com.halo.runtime.cognition.agent.AgentRunKind
import com.halo.runtime.cognition.agent.AgentRunState
import com.halo.runtime.cognition.agent.AgentStep
import com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer
import com.halo.runtime.cognition.conversation.ConversationTurn

/** Host copy derived from an exact native receipt, never from matching response prose. */
enum class HomeNativeReceiptCopy(val english: String) {
    DISPATCHED_UNCONFIRMED("Action dispatched; completion is unconfirmed.")
}

data class HomePhotoTarget(val requestId: String, val conversationId: String, val captureInteractionId: String?)

internal data class HomeNativeReceipt(val copy: HomeNativeReceiptCopy? = null, val photo: HomePhotoTarget? = null)

internal fun projectHomeNativeReceipt(
    response: PresentedAssistantResponse?,
    turns: List<ConversationTurn>,
    runs: List<AgentRun>,
): HomeNativeReceipt? {
    if (response?.source != ResponsePresentationSource.COMMITTED_CONVERSATION || response.providerId != "native") return null
    val turn = turns.singleOrNull { it.id == response.turnId && it.conversationId == response.conversationId } ?: return null
    if (response.text != turn.assistantText) return null
    if (turn.metadata["providerId"] != "native" || turn.metadata["interactionId"].isNullOrBlank() ||
        turn.metadata["interactionId"] != response.interactionId || turn.metadata["requestId"].isNullOrBlank() ||
        turn.metadata["requestId"] != response.requestId) return null
    val runId = turn.metadata["runId"]?.takeIf(String::isNotBlank) ?: return null
    val run = runs.singleOrNull { it.id.value == runId && it.interactionId.value == response.interactionId } ?: return null
    if (run.state != AgentRunState.COMPLETED || run.parentRunId != null || run.steps.any { it.runId != run.id }) return null
    val prepared = run.steps.filterIsInstance<AgentStep.RunPrepared>().singleOrNull() ?: return null
    if (prepared.kind != AgentRunKind.NATIVE || prepared.conversationId != response.conversationId) return null
    if (run.steps.any { it is AgentStep.ProviderTurnStarted ||
            it is AgentStep.ToolRejected || it is AgentStep.ToolFailed }) return null
    val invocation = run.steps.filterIsInstance<AgentStep.ToolInvocationPrepared>().singleOrNull() ?: return null
    // The dispatcher journals a plan even for a single native action. Script checkpoints have a different identity.
    val plans = run.steps.filterIsInstance<AgentStep.PlanCreated>()
    if (plans.size > 1 || plans.any { it.planId != "native-operation:${run.id.value}" ||
            it.steps != listOf(invocation.toolId) }) return null
    if (invocation.toolId.startsWith("halo_ui_") || invocation.toolId in setOf("halo_find_on_screen", "halo_open_settings")) return null
    val receipt = run.steps.filterIsInstance<AgentStep.ToolOutcomeRecorded>().singleOrNull() ?: return null
    if (receipt.invocationId != invocation.invocationId || receipt.toolCallId != invocation.toolCallId ||
        receipt.toolId != invocation.toolId || !receipt.success) return null
    val cameraDispatch = invocation.toolId == "halo_native_destination" && receipt.actionTruth == ActionTruth.DISPATCHED &&
        invocation.argumentsJson == ToolArgumentCanonicalizer.canonicalize(mapOf("destination" to NativeDestination.PHOTO_CAPTURE.wireId))
    val cameraLookup = invocation.toolId == "halo_native_result" &&
        invocation.argumentsJson == ToolArgumentCanonicalizer.canonicalize(mapOf("latestPhoto" to true)) &&
        (receipt.actionTruth == ActionTruth.CONFIRMED || receipt.actionTruth == ActionTruth.DISPATCHED || receipt.returnedReadData)
    if (cameraDispatch || cameraLookup) {
        val requestId = runCatching {
            val payload = receipt.output.substringAfter("details:\n", receipt.output)
            (ToolArgumentCanonicalizer.parseToArgumentsMap(payload)["requestId"] as? String)
                ?.takeIf { it.length == 36 && java.util.UUID.fromString(it).toString() == it }
        }.getOrNull()
        if (requestId != null) return HomeNativeReceipt(photo = HomePhotoTarget(requestId, response.conversationId,
            run.interactionId.value.takeIf { cameraDispatch }))
    }
    if (invocation.toolId == "halo_native_result" || receipt.returnedReadData ||
        receipt.actionTruth !in setOf(ActionTruth.DISPATCHED, ActionTruth.ACKNOWLEDGED)) return null
    return HomeNativeReceipt(copy = HomeNativeReceiptCopy.DISPATCHED_UNCONFIRMED)
}
