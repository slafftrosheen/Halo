package com.halo.runtime.cognition.agent

private val coordinationTools = setOf(
    "halo_workflow_plan", "halo_discover_tools", "halo_use_skill", "halo_present", "halo_read_payload", "halo_think",
)

/** Journal evidence bounds what a required-tool turn can say about completion. */
internal fun AgentRun?.unverifiedRequiredAction(): String? {
    val results = this?.steps.orEmpty().mapNotNull { step ->
        when (step) {
            is AgentStep.ToolOutcomeRecorded -> if (step.toolId in coordinationTools) null
                else if (step.success || step.actionTruth == ActionTruth.UNKNOWN) step.actionTruth else ActionTruth.FAILED
            is AgentStep.ToolCompleted -> if (step.toolId in coordinationTools) null
                else if (step.success || step.actionTruth == ActionTruth.UNKNOWN) step.actionTruth else ActionTruth.FAILED
            is AgentStep.ToolRejected -> ActionTruth.FAILED.takeUnless { step.toolId in coordinationTools }
            is AgentStep.ToolFailed -> ActionTruth.FAILED.takeUnless { step.toolId in coordinationTools }
            else -> null
        }
    }
    return when {
        ActionTruth.UNKNOWN in results -> "I could not determine whether an action finished. Check the original outcome before trying it again."
        ActionTruth.DISPATCHED in results -> "I handed off an action. Its completion is unverified."
        ActionTruth.CONFIRMED in results -> null
        ActionTruth.FAILED in results -> "I was unable to complete the requested action."
        else -> "I could not confirm completion of the requested action."
    }
}
