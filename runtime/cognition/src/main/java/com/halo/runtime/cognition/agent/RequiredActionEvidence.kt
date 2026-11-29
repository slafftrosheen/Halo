package com.halo.runtime.cognition.agent

internal const val UNKNOWN_TOOL_OUTCOME_MESSAGE =
    "I could not determine whether an action finished. Check the original outcome before trying it again."

private val coordinationTools = setOf(
    "halo_workflow_plan", "halo_discover_tools", "halo_use_skill", "halo_present", "halo_read_payload", "halo_think",
)

/** Older journals lack query metadata. These tools already returned acknowledged read data. */
private val acknowledgedReadTools = setOf(
    "halo_knowledge_catalogue", "halo_knowledge_search", "halo_day_context", "halo_source_get",
    "halo_source_query", "halo_source_image", "halo_organizer_query", "halo_organizer_get",
    "halo_get_workspace_object", "halo_search_notebook", "halo_web_search", "halo_saved_chat_get",
    "halo_library_view", "halo_today_weather_read", "halo_list_notifications", "halo_saved_devices",
    "halo_device_files_status", "halo_study_current", "halo_current_time", "halo_discover_tools", "halo_use_skill",
)

data class RecordedToolReceipt(
    val toolCallId: String,
    val toolId: String,
    val truth: ActionTruth,
    val returnedReadData: Boolean = false,
) {
    val confirmsResult: Boolean get() = truth == ActionTruth.CONFIRMED ||
        truth == ActionTruth.ACKNOWLEDGED && (returnedReadData || toolId in acknowledgedReadTools)

    val unverifiedEffect: Boolean get() = truth == ActionTruth.UNKNOWN ||
        truth == ActionTruth.DISPATCHED || truth == ActionTruth.ACKNOWLEDGED && !confirmsResult
}

fun AgentStep.recordedToolReceipt(): RecordedToolReceipt? = when (this) {
    is AgentStep.ToolOutcomeRecorded -> RecordedToolReceipt(toolCallId, toolId,
        actionTruth.normalized(success), returnedReadData)
    is AgentStep.ToolCompleted -> RecordedToolReceipt(toolCallId, toolId, actionTruth.normalized(success))
    is AgentStep.ToolRejected -> RecordedToolReceipt(toolCallId, toolId, ActionTruth.FAILED)
    is AgentStep.ToolFailed -> RecordedToolReceipt(toolCallId, toolId, ActionTruth.FAILED)
    else -> null
}

private fun ActionTruth.normalized(success: Boolean): ActionTruth =
    if (success || this == ActionTruth.UNKNOWN) this else ActionTruth.FAILED

fun List<AgentStep>.recordedToolReceipts(): List<RecordedToolReceipt> = asReversed()
    .mapNotNull { it.recordedToolReceipt() }.distinctBy { it.toolCallId to it.toolId }.asReversed()

/** Only the required operation can satisfy a named request. Other actions never cover gaps in that evidence. */
internal fun AgentRun?.unverifiedRequiredAction(requiredTools: Set<String> = emptySet()): String? {
    val receipts = this?.steps.orEmpty().recordedToolReceipts()
    val relevant = if (requiredTools.isEmpty()) receipts.filterNot { it.toolId in coordinationTools }
        else receipts.filter { it.toolId in requiredTools }
    if (receipts.any { it.truth == ActionTruth.UNKNOWN && it.toolId !in coordinationTools }) {
        return UNKNOWN_TOOL_OUTCOME_MESSAGE
    }
    if (relevant.any { it.unverifiedEffect }) {
        return "I handed off an action. Its completion is unverified."
    }
    if (requiredTools.isNotEmpty()) {
        val latestByTool = relevant.associateBy { it.toolId }
        if (requiredTools.all { latestByTool[it]?.confirmsResult == true }) return null
        return "Halo couldn’t verify all the results needed for this request. Check Activity for the steps it ran."
    }
    val confirmed = relevant.any { it.confirmsResult }
    val failures = relevant.any { it.truth == ActionTruth.FAILED }
    return when {
        confirmed && failures ->
            "Some tool results were confirmed, and at least one action failed or was rejected. Check Activity for the individual outcomes."
        confirmed -> null
        failures -> "I was unable to complete the requested action."
        else -> "I could not confirm completion of the requested action."
    }
}

/** Used when inference fails after a tool round. Do not replace a real receipt with provider error copy. */
internal fun AgentRun?.recordedActionOutcome(): String? {
    val results = this?.steps.orEmpty().recordedToolReceipts().filterNot { it.toolId in coordinationTools }
    return when {
        results.any { it.truth == ActionTruth.UNKNOWN } ->
            "An action’s outcome is unknown. Check Activity before trying it again."
        results.any { it.unverifiedEffect } ->
            "An action was handed off and its completion is unverified. Check Activity before trying it again."
        results.any { it.confirmsResult } ->
            "Some tool results are already recorded. Check Activity before repeating the request."
        results.any { it.truth == ActionTruth.FAILED } ->
            "One or more actions failed or were rejected. Their outcomes are in Activity."
        else -> null
    }
}

/** A restored execution attempt takes precedence over a stop from an earlier attempt. */
fun List<AgentStep>.currentRunGuardStop(): AgentStep.RunGuardTriggered? {
    val index = indexOfLast { it is AgentStep.RunGuardTriggered }
    if (index < 0) return null
    val resumed = drop(index + 1).any { it is AgentStep.RecoveryClaimed ||
        it is AgentStep.ProviderTurnStarted || it is AgentStep.ToolExecutionClaimed ||
        it is AgentStep.ToolDispatched || it is AgentStep.PlanCreated }
    return if (resumed) null else this[index] as AgentStep.RunGuardTriggered
}
