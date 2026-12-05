package com.halo.app.di.tools.host

import com.halo.cognition.language.NativeRepeatReplyFeedback
import com.halo.cognition.language.NativeRepeatReplyIntent
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import org.json.JSONObject

/** Dispatches the same current-answer replay as the Home control. */
class ReplyReplayTools(
    private val isForeground: () -> Boolean,
    private val replay: suspend (conversationId: String, interactionId: String?) -> String?,
) : ToolExecutor {
    override fun definitions() = listOf(ToolDefinition(NativeRepeatReplyIntent.TOOL, NativeRepeatReplyIntent.TOOL,
        "Repeat the current chat’s last spoken answer on its verified original endpoint. Requires a direct user command. No text, device or chat arguments. A queued repeat does not confirm playback.",
        mapOf("type" to "object", "properties" to emptyMap<String, Any>(), "additionalProperties" to false)))

    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult = execute(toolCall, ToolExecutionContext())

    override suspend fun execute(toolCall: ToolCall, context: ToolExecutionContext): ToolExecutionResult {
        fun deny(reason: String, kind: ToolRejectionKind) =
            ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, reason, kind)
        if (toolCall.functionName != NativeRepeatReplyIntent.TOOL)
            return deny("Unknown audio control", ToolRejectionKind.TOOL_UNKNOWN)
        if (toolCall.arguments.isNotEmpty())
            return deny("Repeat reply accepts no arguments", ToolRejectionKind.INVALID_ARGUMENTS)
        if (!context.directUserAuthority || !isForeground())
            return deny("Say or type the repeat command directly in the open chat.", ToolRejectionKind.PERMISSION_REQUIRED)
        val conversation = context.conversationId?.takeIf(String::isNotBlank)
        val transaction = conversation?.let { replay(it, context.interactionId) }
            ?: return deny(NativeRepeatReplyFeedback.UNAVAILABLE.reply, ToolRejectionKind.RESOURCE_UNAVAILABLE)
        return ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
            JSONObject().put("status", "QUEUED").put("transactionId", transaction).toString(), ActionTruth.DISPATCHED)
    }

    companion object {
        fun descriptor(definition: ToolDefinition): ToolDescriptor {
            val contract = operability()
            return ToolDescriptor(ToolId(definition.name), definition, ToolCategory.MEDIA,
                keywords = setOf("repeat", "last answer", "speech", "voice"),
                requirements = setOf(ToolRequirement.Capability(contract.capabilityId)),
                security = ToolSecurityPolicy(ToolRiskClass.EXTERNAL_SIDE_EFFECT,
                    ConfirmationPolicy.USER_POLICY, ReplaySafety.NEVER_REPLAY),
                presentation = ToolPresentation(title = "Repeat reply", actionVerb = "Repeat"),
                operability = contract)
        }

        fun operability() = ToolOperability(
            capabilityId = CapabilityId(NativeRepeatReplyIntent.CAPABILITY),
            owner = "CompletedAnswerReplay / HomeViewModel / HaloSpeechOutputCoordinator",
            operation = ToolOperation.PRESENT,
            resultEncoding = ToolResultEncoding.JSON,
            resultSchema = mapOf("type" to "object", "additionalProperties" to false,
                "required" to listOf("status", "transactionId"), "properties" to mapOf(
                    "status" to mapOf("type" to "string", "enum" to listOf("QUEUED")),
                    "transactionId" to mapOf("type" to "string", "maxLength" to 36))),
            resultIdFields = setOf("transactionId"),
            limitations = setOf("Requires direct user authority and the current chat’s committed spoken reply.",
                "The playback owner rechecks source identity and keeps the verified route. Dispatch is unconfirmed."),
        )
    }
}
