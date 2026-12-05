package com.halo.app.ui.screens.home

import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.runtime.cognition.conversation.PLAYBACK_CONTROL_METADATA
import com.halo.sdk.provider.AiResponse
import com.halo.sdk.provider.CognitiveSessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeResponseProjectionTest {
    @Test fun automaticSpeechRetainsOriginalCategoriesAndRevisionAndRejectsUnknownMetadata() {
        val metadata = mapOf("speechRemoteCategories" to "TEXT,WORKSPACE", "speechRemoteRevision" to "17")
        for (state in listOf(CognitiveSessionState.Idle, CognitiveSessionState.Completed(AiResponse("reply", providerId = "fixture")))) {
            val reply = HomeResponseProjector.project("active", state, null, listOf(committed.copy(metadata = metadata)))
            assertEquals(17L, reply?.remoteSpeechProvenance?.revision)
            assertEquals(setOf(com.halo.sdk.provider.RemoteDataCategory.TEXT, com.halo.sdk.provider.RemoteDataCategory.WORKSPACE),
                reply?.remoteSpeechProvenance?.categories)
        }
        val unknown = HomeResponseProjector.project("active", CognitiveSessionState.Idle, null,
            listOf(committed.copy(metadata = metadata + ("speechRemoteCategories" to "FUTURE_PRIVATE"))))
        assertNull(unknown?.remoteSpeechProvenance)
        assertNull(project(CognitiveSessionState.Idle)?.remoteSpeechProvenance)
    }

    @Test fun incompleteResponseKeepsExactIdentityAndDoesNotMoveConversations() {
        val failed = CognitiveSessionState.Failed("Transport interrupted", "Partial answer", "active", "i", "r")
        val result = project(failed)
        assertEquals(ResponsePresentationSource.INCOMPLETE, result?.source)
        assertEquals("Partial answer", result?.text)
        assertEquals("r", result?.requestId)
        assertNull(result?.turnId)
        assertNull(HomeResponseProjector.project("other", failed, null, emptyList()))
    }
    private val committed = ConversationTurn(
        id = "turn-1",
        userText = "question",
        assistantText = "durable answer",
        timestamp = 1L,
        conversationId = "active",
        metadata = mapOf("interactionId" to "interaction-1", "requestId" to "request-1"),
    )

    @Test fun completedWhileHomeObservingUsesDurableIdentity() {
        val result = project(CognitiveSessionState.Completed(AiResponse(text = "session answer", providerId = "provider")))
        assertEquals(ResponsePresentationSource.COMMITTED_CONVERSATION, result?.source)
        assertEquals("durable answer", result?.text)
        assertEquals("turn-1", result?.turnId)
    }

    @Test fun completedBeforeHomeSubscribesComesFromCommittedConversation() {
        val result = project(CognitiveSessionState.Idle)
        assertEquals(ResponsePresentationSource.COMMITTED_CONVERSATION, result?.source)
        assertEquals("durable answer", result?.text)
        assertEquals("request-1", result?.requestId)
    }

    @Test fun committedPlaybackControlStaysVisualAfterHomeRestoresTheChat() {
        val receipt = committed.copy(id = "receipt", timestamp = 2L, assistantText = "Repeat queued.",
            metadata = mapOf("providerId" to "native", PLAYBACK_CONTROL_METADATA to "true"))
        for (state in listOf(CognitiveSessionState.Idle,
            CognitiveSessionState.Completed(AiResponse(receipt.assistantText, providerId = "native")))) {
            val result = HomeResponseProjector.project("active", state, null, listOf(committed, receipt))
            assertEquals(receipt.id, result?.turnId)
            assertTrue(result?.playbackControl == true)
        }
    }

    @Test fun activityNavigationRoundTripUsesSameDurableTurn() {
        assertEquals(project(CognitiveSessionState.Idle), project(CognitiveSessionState.Idle))
    }

    @Test fun viewModelStyleReconstructionUsesSameDurableTurn() {
        val first = HomeResponseProjector.project("active", CognitiveSessionState.Idle, null, listOf(committed))
        val reconstructed = HomeResponseProjector.project("active", CognitiveSessionState.Idle, null, listOf(committed))
        assertEquals(first, reconstructed)
    }

    @Test fun committedCloudProvenanceIsDurableAndNeverUsesSelectedProvider() {
        val remoteTurn = committed.copy(metadata = committed.metadata +
            mapOf("providerId" to "openrouter", "modelId" to "chosen-model", "resolvedModelId" to "actual-model"))
        val result = HomeResponseProjector.project("active", CognitiveSessionState.Idle,
            null, listOf(remoteTurn))
        assertEquals("openrouter", result?.providerId)
        assertEquals("actual-model", result?.modelId)
        assertNull(project(CognitiveSessionState.Idle)?.providerId)
    }

    @Test fun uncommittedCompletionUsesActualResponseProvider() {
        val result = HomeResponseProjector.project("new",
            CognitiveSessionState.Completed(AiResponse(text = "fresh answer", providerId = "provider-actual", modelId = "actual")),
            null, emptyList())
        assertEquals("provider-actual", result?.providerId)
        assertEquals("actual", result?.modelId)
    }

    @Test fun processStyleReconstructionDoesNotRequirePublishedEvent() {
        val result = HomeResponseProjector.project("active", CognitiveSessionState.Idle, null, listOf(committed))
        assertEquals("durable answer", result?.text)
    }

    @Test fun newConversationDoesNotReplayPreviousConversation() {
        assertNull(HomeResponseProjector.project("new", CognitiveSessionState.Idle, null, listOf(committed)))
    }

    @Test fun clearConversationDisplaysNothing() {
        assertNull(HomeResponseProjector.project("active", CognitiveSessionState.Idle, null, emptyList()))
    }

    @Test fun identicalAnswersKeepTheLatestExactTurnIdentity() {
        val latest = committed.copy(id = "turn-2", timestamp = 2L,
            metadata = mapOf("interactionId" to "interaction-2", "requestId" to "request-2"))
        val result = HomeResponseProjector.project("active",
            CognitiveSessionState.Completed(AiResponse(text = "durable answer", providerId = "provider")),
            null, listOf(committed, latest))
        assertEquals("turn-2", result?.turnId)
        assertEquals("interaction-2", result?.interactionId)
        assertEquals("request-2", result?.requestId)
    }

    @Test fun pendingApprovalIsMoreRecentThanPreviousCommittedConversationAnswer() {
        val published = PresentedAssistantResponse(
            conversationId = "active", interactionId = "native-now", requestId = "native:now",
            text = "Please review permission in Activity.",
            source = ResponsePresentationSource.SESSION_COMPLETED, continuationPending = true
        )
        val result = HomeResponseProjector.project(
            "active", CognitiveSessionState.Idle, published, listOf(committed)
        )
        assertEquals("Please review permission in Activity.", result?.text)
        assertEquals("native-now", result?.interactionId)
        assertEquals(true, result?.continuationPending)
        assertNull(result?.turnId)
    }

    @Test fun pendingApprovalCannotLeakIntoAnotherConversationOrOverwriteItsOwnCommit() {
        val published = PresentedAssistantResponse(
            conversationId = "active", interactionId = "native-now", requestId = "native:now",
            text = "Approve the action",
            source = ResponsePresentationSource.SESSION_COMPLETED, continuationPending = true
        )
        assertNull(HomeResponseProjector.project("other", CognitiveSessionState.Idle, published, emptyList()))
        val terminal = committed.copy(metadata = mapOf(
            "interactionId" to "native-now", "requestId" to "native:now"
        ))
        val result = HomeResponseProjector.project("active", CognitiveSessionState.Idle, published, listOf(terminal))
        assertEquals("durable answer", result?.text)
        assertEquals(ResponsePresentationSource.COMMITTED_CONVERSATION, result?.source)
    }

    @Test fun streamingHasHighestPriority() {
        val result = project(CognitiveSessionState.Streaming("partial"))
        assertEquals(ResponsePresentationSource.STREAMING, result?.source)
        assertEquals("partial", result?.text)
    }

    private fun project(state: CognitiveSessionState) =
        HomeResponseProjector.project("active", state, null, listOf(committed))
}
