package com.halo.runtime.cognition.turn

import com.halo.cognition.language.ConversationSemantics
import com.halo.cognition.language.HaloRequest
import com.halo.cognition.language.HaloRequests
import com.halo.cognition.language.HaloToolLanguage
import com.halo.runtime.cognition.agent.AgentRun
import com.halo.runtime.cognition.agent.AgentRunState
import com.halo.runtime.cognition.agent.AgentStep
import com.halo.runtime.cognition.agent.recordedToolReceipts
import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.sdk.provider.ToolUseMode

private const val PRIOR_READ = "haloReadDomain"
private val followUp = Regex(
    """(?:(?:read|show|summari[sz]e|open|tell me more about|what about)(?: me)? (?:the )?(?:first|second|third|fourth|fifth|next|last|other|1st|2nd|3rd|4th|5th|that|this)(?: one| item| article| headline| note| result| project| board)?(?: in full)?|(?:read|summari[sz]e) (?:it|that|them)(?: in full)?|show me more|what else did you find|прочитай (?:первую|вторую|следующую) статью|izlasi (?:pirmo|otro|nākamo) rakstu|przeczytaj (?:pierwszy|drugi|następny) artykuł)""",
    RegexOption.IGNORE_CASE,
)

private val repeatableReads = setOf(HaloRequest.ARTICLES, HaloRequest.SOURCES, HaloRequest.LIBRARY,
    HaloRequest.CANVAS, HaloRequest.STUDIO, HaloRequest.STUDY_SESSIONS, HaloRequest.MEMORIES,
    HaloRequest.PLANNER, HaloRequest.CLOCKS, HaloRequest.MAPS, HaloRequest.ROUTINES, HaloRequest.CHATS)

internal fun CognitiveTurnRequest.lookupKind(): HaloRequest? {
    if (metadata["agenticHint"] !in setOf("WORKSPACE_LOOKUP", "SOURCE_LOOKUP", "ACTION_INTENT")) return null
    val text = request.text.orEmpty()
    val kind = HaloRequests.match(text)
    if (kind != null) return kind
    if (followUp.matches(ConversationSemantics.commandText(text))) {
        return repeatableReads.firstOrNull { it.name == metadata[PRIOR_READ] }
    }
    return if (metadata["agenticHint"] == "SOURCE_LOOKUP") HaloRequest.ARTICLES else null
}

/** Persist only a closed domain tag, never results, arguments, or access grants. */
internal fun priorReadMetadata(run: AgentRun?, domain: String?): Map<String, String> {
    val kind = repeatableReads.firstOrNull { it.name == domain } ?: return emptyMap()
    val id = kind.readPlan()?.requiredTools?.singleOrNull() ?: return emptyMap()
    if (run == null || run.state in setOf(AgentRunState.FAILED, AgentRunState.CANCELLED) ||
        run.steps.recordedToolReceipts().lastOrNull { it.toolId == id }?.confirmsResult != true) return emptyMap()
    val localKind = HaloToolLanguage.localRead(run.request)?.kind
    val direct = run.steps.filterIsInstance<AgentStep.RunPrepared>().singleOrNull()?.kind ==
        com.halo.runtime.cognition.agent.AgentRunKind.NATIVE &&
        (localKind == kind || (kind == HaloRequest.LIBRARY && localKind in setOf(HaloRequest.STUDIO, HaloRequest.CANVAS)))
    if (!direct && run.steps.filterIsInstance<AgentStep.ProviderTurnStarted>().none {
            it.requiredToolIds == setOf(id) && it.scopedReadToolIds?.contains(id) == true
        }) return emptyMap()
    return mapOf(PRIOR_READ to kind.name)
}

internal suspend fun CognitiveTurnRequest.withReadFollowUp(
    lastTurn: suspend (String) -> ConversationTurn?,
): CognitiveTurnRequest {
    val chat = conversationId?.takeIf { it.isNotBlank() } ?: return this
    if (!policy.includeConversation || !policy.includeAvailableTools || !policy.includeWorkspace ||
        metadata["executionRoute"] != "DIRECT_RESPONSE" || contextReferences.isNotEmpty() ||
        request.image != null || request.video != null || explicitWorkspaceText != null ||
        request.toolUseMode != ToolUseMode.NONE || !followUp.matches(ConversationSemantics.commandText(request.text.orEmpty()))) return this
    val last = lastTurn(chat)?.takeIf { it.conversationId == chat } ?: return this
    val domain = repeatableReads.firstOrNull { it.name == last.metadata[PRIOR_READ] } ?: return this
    return copy(request = request.copy(toolUseMode = ToolUseMode.REQUIRED),
        metadata = metadata + mapOf("executionRoute" to "AGENTIC", "requiresTools" to "true",
            "preferredRole" to "AGENTIC", "agenticHint" to domain.reason.name, PRIOR_READ to domain.name))
}
