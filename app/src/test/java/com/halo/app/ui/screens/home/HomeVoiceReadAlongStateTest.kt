package com.halo.app.ui.screens.home

import com.halo.sdk.runtime.SpeechActivationKind
import com.halo.sdk.runtime.SpeechInterruptionAccepted
import com.halo.sdk.runtime.TtsCancelled
import com.halo.sdk.runtime.TtsCompleted
import com.halo.sdk.runtime.TtsFailed
import com.halo.sdk.runtime.TtsRangeStarted
import com.halo.sdk.runtime.TtsRequested
import com.halo.sdk.runtime.TtsStarted
import org.junit.Assert.*
import org.junit.Test

class HomeVoiceReadAlongStateTest {
    private val request = TtsRequested(text = "Read these words", transactionId = "request",
        sourceCaptureId = "mic", interactionId = "voice", conversationId = "chat")
    private val reply = PresentedAssistantResponse("chat", "turn", "voice", "request", "Read **these** words",
        ResponsePresentationSource.COMMITTED_CONVERSATION)
    private val verified = TtsStarted(transactionId = "request", interactionId = "voice", textLength = request.text.length)
    private val range = TtsRangeStarted("request", 5, 10)

    @Test fun verifiedPlaybackProjectsTheSpokenRangeForTheExactReply() {
        val playback = started(request)
        val excerpt = homeVoiceExcerpt(reply, advanceHomeVoiceReadAlong(playback, range))
        assertNotNull(excerpt)
        assertEquals("these", excerpt?.let { it.text.substring(it.highlight) })
        val highlighted = advanceHomeVoiceReadAlong(playback, range)
        assertNull(homeVoiceExcerpt(reply.copy(conversationId = "other"), highlighted))
        assertNull(homeVoiceExcerpt(reply.copy(interactionId = "other"), highlighted))
        assertNull(homeVoiceExcerpt(reply.copy(requestId = "other"), highlighted))
    }

    @Test fun noTextForUnverifiedRangesOrUnrelatedSpeech() {
        val pending = advanceHomeVoiceReadAlong(null, request)
        assertNull(homeVoiceExcerpt(reply, advanceHomeVoiceReadAlong(pending, range)))
        assertNull(advanceHomeVoiceReadAlong(pending, verified.copy(textLength = 4)))
        assertNull(advanceHomeVoiceReadAlong(null, request.copy(sourceCaptureId = null)))
        assertNull(advanceHomeVoiceReadAlong(null, request.copy(conversationId = null)))
        assertNull(homeVoiceExcerpt(reply, advanceHomeVoiceReadAlong(started(request), range.copy(transactionId = "other"))))
        assertNull(homeVoiceExcerpt(reply, advanceHomeVoiceReadAlong(started(request), range.copy(end = 50))))
    }

    @Test fun interruptionAndTerminalReceiptsClearTheHighlight() {
        val playing = advanceHomeVoiceReadAlong(started(request), range)
        assertNull(advanceHomeVoiceReadAlong(playing, TtsCancelled(transactionId = "request")))
        assertNull(advanceHomeVoiceReadAlong(playing, TtsCompleted(transactionId = "request")))
        assertNull(advanceHomeVoiceReadAlong(playing, TtsFailed(transactionId = "request", reason = "route")))
        assertNull(advanceHomeVoiceReadAlong(playing,
            SpeechInterruptionAccepted("mic", "request", SpeechActivationKind.EXPLICIT_USER)))
        assertNull(advanceHomeVoiceReadAlong(playing, verified.copy(transactionId = "other")))
        assertEquals(playing, advanceHomeVoiceReadAlong(playing, TtsCancelled(transactionId = "old")))
    }

    @Test fun verifiedReplayUsesTheOriginalReplyCardAndItsOwnPlaybackOffsets() {
        val replay = request.copy(sourceCaptureId = null, transactionId = "repeat", interactionId = "repeat-input",
            replayOfTransactionId = "request")
        val pending = advanceHomeVoiceReadAlong(null, replay)
        val playing = advanceHomeVoiceReadAlong(pending, verified.copy(transactionId = "repeat", interactionId = "repeat-input"))
        assertNull(homeVoiceExcerpt(reply, advanceHomeVoiceReadAlong(playing, range)))
        val highlighted = advanceHomeVoiceReadAlong(playing, range.copy(transactionId = "repeat"))
        assertNotNull(homeVoiceExcerpt(reply, highlighted))
        assertNull(homeVoiceExcerpt(reply.copy(conversationId = "other"), highlighted))
        assertNull(homeVoiceExcerpt(reply.copy(requestId = "another-reply"), highlighted))
    }

    @Test fun longSpokenTextIsBoundedAndSurrogatePairsStayIntact() {
        val text = "a".repeat(150) + "🙂" + "b".repeat(150)
        val playback = started(request.copy(text = text))
        assertNull(homeVoiceExcerpt(reply, advanceHomeVoiceReadAlong(playback, range.copy(start = 151, end = 152))))
        val excerpt = requireNotNull(homeVoiceExcerpt(reply,
            advanceHomeVoiceReadAlong(playback, range.copy(start = 150, end = 152))))
        assertEquals("🙂", excerpt.text.substring(excerpt.highlight))
        assertTrue(excerpt.text.startsWith("… "))
        assertTrue(excerpt.text.endsWith(" …"))
        assertTrue(excerpt.text.length < text.length)
    }

    private fun started(speech: TtsRequested) = advanceHomeVoiceReadAlong(advanceHomeVoiceReadAlong(null, speech),
        verified.copy(textLength = speech.text.length))
}
