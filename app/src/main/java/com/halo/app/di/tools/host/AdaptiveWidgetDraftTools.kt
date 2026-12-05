package com.halo.app.di.tools.host

import com.halo.app.data.workspace.AdaptivePlanner
import com.halo.app.data.workspace.AdaptiveSlot
import com.halo.app.data.workspace.AdaptiveWidgetDraftEntry
import com.halo.cognition.language.NativeTodayWidgetIntent
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import kotlinx.coroutines.currentCoroutineContext
import org.json.JSONArray
import org.json.JSONObject

internal class AdaptiveWidgetDraftTools(
    private val adultRevision: () -> Long?,
    private val dispatch: suspend (AdaptiveWidgetDraftEntry) -> Boolean,
) : ToolExecutor {
    override fun definitions() = listOf(ToolDefinition(NativeTodayWidgetIntent.TOOL, NativeTodayWidgetIntent.TOOL,
        "Prepare an editable Today widget draft in Halo from a direct voice or typed request. " +
            "The draft uses built-in blocks and requires the user to save it in Today. Launcher placement is a separate review.",
        mapOf("type" to "object", "additionalProperties" to false, "required" to listOf("request"),
            "properties" to mapOf("request" to mapOf("type" to "string", "maxLength" to NativeTodayWidgetIntent.MAX_REQUEST_LENGTH)))))

    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult = execute(toolCall, ToolExecutionContext())

    override suspend fun execute(toolCall: ToolCall, context: ToolExecutionContext): ToolExecutionResult {
        fun reject(reason: String, kind: ToolRejectionKind) =
            ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, reason, kind)
        if (toolCall.functionName != NativeTodayWidgetIntent.TOOL)
            return reject("Unknown Today action", ToolRejectionKind.TOOL_UNKNOWN)
        val request = toolCall.arguments["request"] as? String
        if (toolCall.arguments.size != 1 || request == null || request.length > NativeTodayWidgetIntent.MAX_REQUEST_LENGTH ||
            request.any(Char::isISOControl))
            return reject("Supply one short description of the Today blocks.", ToolRejectionKind.INVALID_ARGUMENTS)
        if (!context.directUserAuthority || currentCoroutineContext()[RunToolScope]?.targetIsLocal != true)
            return reject("Ask directly in Halo to create a Today widget.", ToolRejectionKind.PERMISSION_REQUIRED)
        val revision = adultRevision()
            ?: return reject("Open Halo in the unlocked grown-up space.", ToolRejectionKind.PERMISSION_REQUIRED)
        val sections = AdaptivePlanner.select(request, AdaptiveSlot.entries.toSet(), AdaptiveWidgetDraftEntry.MAX_SECTIONS)
        if (!dispatch(AdaptiveWidgetDraftEntry(sections, revision)))
            return reject("Today’s widget editor is unavailable. Try again from the open Halo app.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
        return ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
            JSONObject().put("status", "REVIEW_REQUESTED").put("sections", JSONArray(sections.map { it.name })).toString(),
            ActionTruth.DISPATCHED)
    }

    companion object {
        fun descriptor(definition: ToolDefinition): ToolDescriptor {
            val capability = CapabilityId(NativeTodayWidgetIntent.CAPABILITY)
            return ToolDescriptor(ToolId(definition.name), definition, ToolCategory.HOST_CONTROL,
                keywords = setOf("widget", "today", "create widget", "custom widget", "виджет", "logrīks", "widżet"),
                requirements = setOf(ToolRequirement.Capability(capability)),
                security = ToolSecurityPolicy(ToolRiskClass.REVERSIBLE, ConfirmationPolicy.USER_POLICY, ReplaySafety.NEVER_REPLAY),
                presentation = ToolPresentation(title = "Review Today widget", actionVerb = "Review"),
                operability = ToolOperability(version = 1, capabilityId = capability,
                    owner = "AdaptivePlanner / Today page editor", operation = ToolOperation.PRESENT,
                    resultEncoding = ToolResultEncoding.JSON,
                    resultSchema = mapOf("type" to "object", "additionalProperties" to false, "required" to listOf("status", "sections"),
                        "properties" to mapOf("status" to mapOf("type" to "string", "enum" to listOf("REVIEW_REQUESTED")),
                            "sections" to mapOf("type" to "array", "maxItems" to AdaptiveWidgetDraftEntry.MAX_SECTIONS,
                                "uniqueItems" to true, "items" to mapOf("type" to "string", "enum" to AdaptiveSlot.entries.map { it.name })))),
                    limitations = setOf("Direct local use in the unlocked grown-up space.",
                        "The draft contains only native block IDs. Saving and launcher placement require review in the app.")))
        }
    }
}
