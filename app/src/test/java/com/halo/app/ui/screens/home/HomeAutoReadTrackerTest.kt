package com.halo.app.ui.screens.home

import org.junit.Assert.*
import org.junit.Test

class HomeAutoReadTrackerTest {
    private val answer = PresentedAssistantResponse("chat", "turn", "typed", "request", "Reply",
        ResponsePresentationSource.COMMITTED_CONVERSATION)
    private val typed = TextSubmissionState(TextSubmissionPhase.COMPLETED, "typed", "chat", requestId = "request")

    @Test fun restoredAndDelayedHistoryAreSilent() {
        assertNull(HomeAutoReadTracker().take("chat", answer, typed, busy = false))
        val tracker = fresh()
        assertNull(tracker.take("chat", answer, TextSubmissionState(), busy = false))
        assertNull(tracker.take("other", answer.copy(conversationId = "other"), typed, busy = false))
        val returning = HomeAutoReadTracker()
        returning.take("chat", null, typed, busy = false)
        assertNull(returning.take("chat", answer, typed, busy = false))
    }

    @Test fun completedTextAnswerReadsOnceWithoutAnObservableBusyFrame() {
        val tracker = fresh()
        assertEquals(answer, tracker.take("chat", answer, typed, busy = false))
        assertNull(tracker.take("chat", answer, typed, busy = false))
        assertNull(tracker.take("chat", answer.copy(turnId = "duplicate"), typed, busy = false))
    }

    @Test fun microphoneAnswerIsNotReadAgainAfterSpeechOrAFormerTypedTurn() {
        val tracker = fresh()
        val voiceAnswer = answer.copy(interactionId = "microphone", requestId = "voice")
        assertNull(tracker.take("chat", voiceAnswer, typed, busy = true))
        assertNull(tracker.take("chat", voiceAnswer, typed, busy = false))
    }

    @Test fun aTypedReplayAcknowledgementDoesNotTriggerAnotherReadAloud() {
        assertNull(fresh().take("chat", answer.copy(playbackControl = true), typed, busy = false))
    }

    @Test fun waitsForMatchingTextReceiptEvenWhenChatCommitsFirst() {
        val tracker = fresh()
        assertNull(tracker.take("chat", answer, typed.copy(phase = TextSubmissionPhase.WAITING_FOR_INPUT), busy = false))
        assertNull(tracker.take("chat", answer, typed.copy(requestId = "earlier"), busy = false))
        assertEquals(answer, tracker.take("chat", answer, typed, busy = false))
    }

    @Test fun failedTextOrSwitchingChatsDoesNotTriggerReading() {
        assertNull(fresh().take("chat", answer, typed.copy(phase = TextSubmissionPhase.FAILED), busy = false))
        val tracker = fresh()
        tracker.take("chat", answer, typed, busy = true)
        assertNull(tracker.take("other", null, typed, busy = false))
        assertNull(tracker.take("chat", answer, typed, busy = false))
    }

    private fun fresh() = HomeAutoReadTracker().also {
        it.take("chat", null, TextSubmissionState(), busy = false)
    }
}
