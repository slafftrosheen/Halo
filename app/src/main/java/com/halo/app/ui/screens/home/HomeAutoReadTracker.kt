package com.halo.app.ui.screens.home

/** Automatic reading is an opt-in for newly completed text submissions owned by Home. */
internal class HomeAutoReadTracker {
    private var conversation: String? = null
    private var observed: String? = null
    private var spokenInteraction: String? = null
    private var completedOnEntry: String? = null

    fun take(conversationId: String?, reply: PresentedAssistantResponse?, submission: TextSubmissionState,
        busy: Boolean): PresentedAssistantResponse? {
        val committed = reply?.takeIf {
            it.conversationId == conversationId && it.source == ResponsePresentationSource.COMMITTED_CONVERSATION &&
                it.turnId != null && it.text.isNotBlank() && !it.playbackControl
        }
        val turnId = committed?.turnId
        if (conversationId != conversation) {
            conversation = conversationId
            observed = turnId
            completedOnEntry = submission.interactionId.takeIf {
                submission.conversationId == conversationId && submission.phase == TextSubmissionPhase.COMPLETED
            }
            return null
        }
        if (committed == null || conversationId.isNullOrBlank() || turnId == null || turnId == observed || busy) return null
        val owned = submission.conversationId == conversationId &&
            !submission.interactionId.isNullOrBlank() && submission.interactionId == committed.interactionId
        // The committed reply and the text submission receipt may arrive in either order.
        if (owned && (submission.busy || submission.phase == TextSubmissionPhase.WAITING_FOR_INPUT ||
                submission.phase == TextSubmissionPhase.COMPLETED && submission.requestId != null &&
                submission.requestId != committed.requestId)) return null
        observed = turnId
        return committed.takeIf {
            owned && submission.phase == TextSubmissionPhase.COMPLETED &&
                submission.interactionId != completedOnEntry && submission.interactionId != spokenInteraction
        }?.also { spokenInteraction = submission.interactionId }
    }
}
