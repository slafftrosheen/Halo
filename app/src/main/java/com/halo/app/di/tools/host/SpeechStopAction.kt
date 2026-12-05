package com.halo.app.di.tools.host

import com.halo.cognition.language.NativeStopSpeechIntent
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import kotlinx.coroutines.currentCoroutineContext

/** One direct command to the app reader and speech owner. */
internal object SpeechStopAction {
    val definition = ToolDefinition(NativeStopSpeechIntent.TOOL, NativeStopSpeechIntent.TOOL,
        "Stop Halo’s prepared or playing speech and clear its current read-aloud session. Requires a direct local user command. " +
            "Returns a stop request receipt. The action is scoped to Halo’s reader and speech output.",
        mapOf("type" to "object", "properties" to emptyMap<String, Any>(), "additionalProperties" to false))

    suspend fun execute(call: ToolCall, context: ToolExecutionContext, isForeground: () -> Boolean,
        stop: suspend () -> Unit): ToolExecutionResult {
        if (call.arguments.isNotEmpty())
            return ToolExecutionResult.Rejected(call.id, call.functionName, "Stop speech accepts no arguments.", ToolRejectionKind.INVALID_ARGUMENTS)
        if (!context.directUserAuthority || currentCoroutineContext()[RunToolScope]?.targetIsLocal != true || !isForeground())
            return ToolExecutionResult.Rejected(call.id, call.functionName, "Ask directly in open Halo to stop speech.", ToolRejectionKind.PERMISSION_REQUIRED)
        stop()
        return ToolExecutionResult.Success(call.id, call.functionName, """{"status":"STOP_REQUESTED"}""", ActionTruth.DISPATCHED)
    }

    fun descriptor(definition: ToolDefinition): ToolDescriptor {
        val capability = CapabilityId(NativeStopSpeechIntent.CAPABILITY)
        return ToolDescriptor(ToolId(definition.name), definition, ToolCategory.MEDIA,
            keywords = setOf("speech", "stop reading", "stop speaking", "stop voice"),
            requirements = setOf(ToolRequirement.Capability(capability)),
            security = ToolSecurityPolicy(ToolRiskClass.REVERSIBLE, ConfirmationPolicy.USER_POLICY, ReplaySafety.NEVER_REPLAY),
            presentation = ToolPresentation(title = "Stop Halo speech", actionVerb = "Stop"),
            operability = ToolOperability(version = 1, capabilityId = capability,
                owner = "HaloReadAloudController / HaloSpeechOutputCoordinator", operation = ToolOperation.PRESENT,
                resultEncoding = ToolResultEncoding.JSON,
                resultSchema = mapOf("type" to "object", "required" to listOf("status"), "additionalProperties" to false,
                    "properties" to mapOf("status" to mapOf("type" to "string", "enum" to listOf("STOP_REQUESTED")))),
                limitations = setOf("Direct local use in foreground Halo.",
                    "Stopping clears Halo reader preparation and dispatches cancellation of Halo output. The receipt is visual.")))
    }
}
