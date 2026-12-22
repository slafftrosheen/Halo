package com.halo.app.ui.screens.home

import com.halo.cognition.language.NativePhotoStatus
import com.halo.cognition.language.NativeDestination
import com.halo.cognition.language.inboxPicker
import com.halo.cognition.language.NativeTodayWidgetIntent
import com.halo.app.nativeactions.NativeActivityRequests.PhotoResult
import com.halo.app.nativeactions.isPhonePhotoDispatch
import com.halo.app.nativeactions.phonePhotoRequestId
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

data class HomeImportTarget(val requestId: String, val conversationId: String, val interactionId: String,
    val destination: NativeDestination)

internal data class HomeNativeReceipt(val copy: HomeNativeReceiptCopy? = null, val photo: HomePhotoTarget? = null,
    val picker: HomeImportTarget? = null)

internal fun projectHomeNativeReceipt(
    response: PresentedAssistantResponse?,
    turns: List<ConversationTurn>,
    runs: List<AgentRun>,
): HomeNativeReceipt? {
    if (response?.source != ResponsePresentationSource.COMMITTED_CONVERSATION || response.providerId != "native" ||
        response.playbackControl) return null
    val turn = turns.singleOrNull { it.id == response.turnId && it.conversationId == response.conversationId } ?: return null
    if (response.text != turn.assistantText) return null
    if (turn.metadata["providerId"] != "native" || turn.metadata["interactionId"].isNullOrBlank() ||
        turn.metadata["interactionId"] != response.interactionId || turn.metadata["requestId"].isNullOrBlank() ||
        turn.metadata["requestId"] != response.requestId) return null
    val runId = turn.metadata["runId"]?.takeIf(String::isNotBlank) ?: return null
    val run = runs.singleOrNull { it.id.value == runId && it.interactionId.value == response.interactionId } ?: return null
    return projectNativeRun(turn, run)
}

internal fun projectHomePhotoHistory(
    conversationId: String,
    turns: List<ConversationTurn>,
    runs: List<AgentRun>,
): Map<String, HomePhotoTarget> = projectNativeHistory(conversationId, turns, runs).mapNotNull { (id, receipt) ->
    receipt.photo?.let { id to it }
}.toMap()

internal fun projectNativeHistory(conversationId: String, turns: List<ConversationTurn>,
    runs: List<AgentRun>): Map<String, HomeNativeReceipt> {
    if (conversationId.isBlank()) return emptyMap()
    val nativeTurns = turns.filter { it.conversationId == conversationId && it.metadata["providerId"] == "native" &&
        !it.metadata["requestId"].isNullOrBlank() && it.assistantText.isNotBlank() }
    if (nativeTurns.isEmpty()) return emptyMap()
    val runIds = nativeTurns.mapNotNull { it.metadata["runId"] }.toSet()
    val byId = runs.asSequence().filter { it.id.value in runIds }.groupBy { it.id.value }
    return buildMap {
        for (turn in nativeTurns) {
            val run = byId[turn.metadata["runId"]]?.singleOrNull() ?: continue
            projectNativeRun(turn, run)?.let { put(turn.id, it) }
        }
    }
}

internal fun availableHomePhoto(target: HomePhotoTarget, live: PhotoResult, savedObjectId: String?): PhotoResult {
    if (live.requestId != null && live.requestId != target.requestId) return PhotoResult(NativePhotoStatus.UNKNOWN)
    if (savedObjectId != null && (live.objectId == null || live.objectId == savedObjectId)) {
        return PhotoResult(NativePhotoStatus.SAVED, target.requestId, savedObjectId)
    }
    return live.copy(objectId = null)
}

private fun projectNativeRun(turn: ConversationTurn, run: AgentRun): HomeNativeReceipt? {
    if (run.interactionId.value != turn.metadata["interactionId"]) return null
    if (run.state != AgentRunState.COMPLETED || run.parentRunId != null || run.steps.any { it.runId != run.id }) return null
    val prepared = run.steps.filterIsInstance<AgentStep.RunPrepared>().singleOrNull() ?: return null
    if (prepared.kind != AgentRunKind.NATIVE || prepared.conversationId != turn.conversationId) return null
    if (run.steps.filterIsInstance<AgentStep.ContinuityBound>().any { it.conversationId != turn.conversationId }) return null
    if (run.steps.any { it is AgentStep.ProviderTurnStarted ||
            it is AgentStep.ToolRejected || it is AgentStep.ToolFailed }) return null
    val invocation = run.steps.filterIsInstance<AgentStep.ToolInvocationPrepared>().singleOrNull() ?: return null
    // The dispatcher journals a plan even for a single native action. Script checkpoints have a different identity.
    val plans = run.steps.filterIsInstance<AgentStep.PlanCreated>()
    if (plans.size > 1 || plans.any { it.planId != "native-operation:${run.id.value}" ||
            it.steps != listOf(invocation.toolId) }) return null
    // Keep owner-specific receipts, including the requested time and repeat days sent to Clock.
    if (invocation.toolId.startsWith("halo_ui_") ||
        invocation.toolId in setOf("halo_find_on_screen", "halo_open_settings", "halo_set_alarm",
            "halo_organizer_create", "halo_source_query", "halo_discover_tools", NativeTodayWidgetIntent.TOOL)) return null
    val receipt = run.steps.filterIsInstance<AgentStep.ToolOutcomeRecorded>().singleOrNull() ?: return null
    if (receipt.invocationId != invocation.invocationId || receipt.toolCallId != invocation.toolCallId ||
        receipt.toolId != invocation.toolId || !receipt.success) return null
    if (invocation.toolId == "halo_native_destination" && receipt.actionTruth == ActionTruth.DISPATCHED) {
        val picker = NativeDestination.entries.singleOrNull { it.inboxPicker &&
            invocation.argumentsJson == ToolArgumentCanonicalizer.canonicalize(mapOf("destination" to it.wireId)) }
        val id = receipt.phonePhotoRequestId()
        if (picker != null && id != null) return HomeNativeReceipt(picker =
            HomeImportTarget(id, turn.conversationId, run.interactionId.value, picker))
    }
    val cameraDispatch = invocation.isPhonePhotoDispatch && receipt.actionTruth == ActionTruth.DISPATCHED
    val cameraLookup = invocation.toolId == "halo_native_result" &&
        invocation.argumentsJson == ToolArgumentCanonicalizer.canonicalize(mapOf("latestPhoto" to true)) &&
        (receipt.actionTruth == ActionTruth.CONFIRMED || receipt.actionTruth == ActionTruth.DISPATCHED || receipt.returnedReadData)
    if (cameraDispatch || cameraLookup) {
        val requestId = receipt.phonePhotoRequestId()
        if (requestId != null) return HomeNativeReceipt(photo = HomePhotoTarget(requestId, turn.conversationId,
            run.interactionId.value.takeIf { cameraDispatch }))
    }
    if (invocation.toolId in setOf("halo_google_mail", "halo_service_search") || (invocation.toolId == "halo_native_map" &&
        runCatching { ToolArgumentCanonicalizer.parseToArgumentsMap(invocation.argumentsJson)["action"] }.getOrNull() == "directions"))
        return null
    if (invocation.toolId == "halo_native_result" || receipt.returnedReadData ||
        receipt.actionTruth !in setOf(ActionTruth.DISPATCHED, ActionTruth.ACKNOWLEDGED)) return null
    return HomeNativeReceipt(copy = HomeNativeReceiptCopy.DISPATCHED_UNCONFIRMED)
}
