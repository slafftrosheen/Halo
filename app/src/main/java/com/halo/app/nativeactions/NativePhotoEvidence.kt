package com.halo.app.nativeactions

import com.halo.cognition.language.NativeDestination
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.agent.AgentRun
import com.halo.runtime.cognition.agent.AgentStep
import com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer
import java.util.UUID

data class SavedPhonePhoto(val requestId: String, val objectId: String)

private val captureArguments = ToolArgumentCanonicalizer.canonicalize(
    mapOf("destination" to NativeDestination.PHOTO_CAPTURE.wireId))

internal val AgentStep.ToolInvocationPrepared.isPhonePhotoDispatch: Boolean
    get() = toolId == "halo_native_destination" && argumentsJson == captureArguments

internal fun AgentStep.ToolOutcomeRecorded.phonePhotoRequestId(): String? = runCatching {
    val payload = output.substringAfter("details:\n", output)
    (ToolArgumentCanonicalizer.parseToArgumentsMap(payload)["requestId"] as? String)
        ?.takeIf { it.length == 36 && UUID.fromString(it).toString() == it }
}.getOrNull()

/** Match dispatch evidence within the conversation before reading any stored capture. */
internal fun archivedPhonePhotoRequest(runs: List<AgentRun>, conversationId: String, requestId: String?): String? {
    if (conversationId.isBlank()) return null
    val dispatches = runs.flatMap { run ->
        val invocations = run.steps.filterIsInstance<AgentStep.ToolInvocationPrepared>().filter {
            it.runId == run.id && it.isPhonePhotoDispatch
        }.groupBy { it.invocationId }
        val outcomes = run.steps.filterIsInstance<AgentStep.ToolOutcomeRecorded>().groupBy { it.invocationId }
        buildList {
            var boundChat: String? = null
            for (step in run.steps) {
                if (step.runId != run.id) continue
                when (step) {
                    is AgentStep.RunPrepared -> boundChat = step.conversationId
                    is AgentStep.ContinuityBound -> boundChat = step.conversationId
                    is AgentStep.ToolExecutionClaimed -> {
                        if (boundChat != conversationId) continue
                        val invocation = invocations[step.invocationId]?.singleOrNull() ?: continue
                        if (step.toolId != invocation.toolId || step.toolCallId != invocation.toolCallId ||
                            step.idempotencyKey != invocation.idempotencyKey) continue
                        val outcome = outcomes[step.invocationId]?.singleOrNull()?.takeIf {
                            it.runId == run.id && it.toolId == step.toolId && it.toolCallId == step.toolCallId &&
                                it.success && it.actionTruth == ActionTruth.DISPATCHED
                        }
                        add(step.createdAt to outcome?.phonePhotoRequestId())
                    }
                    else -> Unit
                }
            }
        }
    }
    if (requestId != null) return dispatches.singleOrNull { it.second == requestId }?.second
    val latest = dispatches.maxOfOrNull { it.first } ?: return null
    return dispatches.singleOrNull { it.first == latest }?.second
}
