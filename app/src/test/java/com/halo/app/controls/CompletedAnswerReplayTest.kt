package com.halo.app.controls

import com.halo.sdk.host.AccessoryActionOutcome
import com.halo.sdk.runtime.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CompletedAnswerReplayTest {
    private val answer = AssistantResponsePublished(text = "Completed answer", delivery = ResponseDelivery.SPEECH_AND_VISUAL,
        transactionId = "reply", interactionId = "voice", conversationId = "chat")
    private val request = TtsRequested(text = answer.text, transactionId = answer.transactionId,
        target = SpeechOutputTarget.HostDefault, sourceCaptureId = "capture", interactionId = "voice",
        conversationId = "chat", remoteDataCategories = setOf("CONVERSATION"), remoteDispatchRevision = 42L)
    private val route = SpeechOutputTarget.Device("connected", 9, "Glasses", AudioDeviceKind.WEARABLE)
    private val audible = TtsStarted(transactionId = "reply", target = route, interactionId = "voice")

    @Test fun sharesTheVerifiedRouteAndOriginalPrivacyPolicyWithASeparatePlaybackId() = runTest {
        val fixture = Fixture(backgroundScope, finishPlayback = true)
        // A streamed reply can start before its full text and final speech request commit.
        fixture.send(audible, answer, request)
        runCurrent()
        assertEquals("chat", fixture.replay.availableConversation.value)
        assertEquals(AccessoryActionOutcome.EXECUTED, fixture.replay.repeat().outcome)
        val repeated = fixture.events.published.filterIsInstance<TtsRequested>().last()
        assertEquals(route, repeated.target)
        assertEquals(SpeechOutputFallback.DISALLOW_PHONE, repeated.fallback)
        assertEquals(request.remoteDataCategories, repeated.remoteDataCategories)
        assertEquals(request.remoteDispatchRevision, repeated.remoteDispatchRevision)
        assertEquals(request.text, repeated.text)
        assertEquals(request.transactionId, repeated.replayOfTransactionId)
        assertNotEquals(request.transactionId, repeated.transactionId)
        assertNotEquals(request.interactionId, repeated.interactionId)
        assertNull(repeated.sourceCaptureId)
    }

    @Test fun requestedOrUnresolvedOutputDoesNotCountAsAVerifiedRoute() = runTest {
        val fixture = Fixture(backgroundScope)
        fixture.send(answer, request, audible.copy(target = SpeechOutputTarget.HostDefault))
        runCurrent()
        assertNull(fixture.replay.prepare("chat"))
        fixture.send(audible.copy(interactionId = "other-voice"))
        runCurrent()
        assertNull(fixture.replay.prepare("chat"))
    }

    @Test fun planCannotDispatchAfterSwitchingChatsOrLosingTheCommittedTurn() = runTest {
        val fixture = Fixture(backgroundScope)
        fixture.send(answer, request, audible)
        runCurrent()
        val plan = requireNotNull(fixture.replay.prepare("chat"))
        fixture.chat = "different"
        assertFalse(fixture.replay.dispatch(plan))
        assertEquals(AccessoryActionOutcome.UNAVAILABLE, fixture.replay.repeat().outcome)
        fixture.chat = "chat"
        fixture.turnExists = false
        assertFalse(fixture.replay.dispatch(plan))
        assertNull(fixture.replay.prepare("chat"))
        assertFalse(fixture.events.published.filterIsInstance<TtsRequested>().any { it.replayOfTransactionId != null })
    }

    @Test fun aPendingOrSupersedingAnswerCannotBeRepeated() = runTest {
        val fixture = Fixture(backgroundScope)
        fixture.send(answer.copy(continuationPending = true), request, audible)
        runCurrent()
        assertNull(fixture.replay.prepare("chat"))
        fixture.send(answer)
        runCurrent()
        val plan = requireNotNull(fixture.replay.prepare("chat"))
        fixture.send(answer.copy(transactionId = "typed", delivery = ResponseDelivery.VISUAL_ONLY))
        runCurrent()
        assertFalse(fixture.replay.dispatch(plan))
        assertNull(fixture.replay.availableConversation.value)
    }

    @Test fun onlyOneRepeatCanBeDispatchedAndTerminalReceiptReleasesIt() = runTest {
        val fixture = Fixture(backgroundScope)
        fixture.send(answer, request, audible)
        runCurrent()
        val first = requireNotNull(fixture.replay.prepare("chat"))
        val second = requireNotNull(fixture.replay.prepare("chat"))
        assertTrue(fixture.replay.dispatch(first))
        assertFalse(fixture.replay.dispatch(second))
        fixture.send(TtsCancelled(transactionId = first.playback.transactionId))
        runCurrent()
        assertNotNull(fixture.replay.prepare("chat"))
    }

    @Test fun unrelatedChatPublishesNoChangeToTheActiveAnswer() = runTest {
        val fixture = Fixture(backgroundScope)
        fixture.send(answer, request, audible, answer.copy(conversationId = "background", transactionId = "background"))
        runCurrent()
        assertNotNull(fixture.replay.prepare("chat"))
        fixture.send(TtsFailed(transactionId = request.transactionId, reason = "Route lost"))
        runCurrent()
        assertNull(fixture.replay.prepare("chat"))
    }

    @Test fun visualRepeatReceiptLeavesTheOriginalAnswerAvailable() = runTest {
        val fixture = Fixture(backgroundScope, finishPlayback = true)
        fixture.send(answer, request, audible)
        runCurrent()
        assertEquals(AccessoryActionOutcome.EXECUTED, fixture.replay.repeat().outcome)
        fixture.send(answer.copy(transactionId = "repeat-control", interactionId = "repeat-tap", text = "Repeat queued.",
            delivery = ResponseDelivery.VISUAL_ONLY, playbackControl = true))
        runCurrent()
        val next = requireNotNull(fixture.replay.prepare("chat"))
        assertEquals(request.transactionId, next.playback.replayOfTransactionId)
        assertEquals(request.text, next.playback.text)
    }

    private class Fixture(scope: CoroutineScope, finishPlayback: Boolean = false) {
        var chat = "chat"
        var turnExists = true
        val events = TestEvents(finishPlayback)
        val replay = CompletedAnswerReplay(events, scope, { chat }, { turnExists })
        suspend fun send(vararg items: HaloEvent) { items.forEach { events.publish(it) } }
    }

    private class TestEvents(private val finishPlayback: Boolean) : EventBus {
        private val flow = MutableSharedFlow<HaloEvent>()
        val published = mutableListOf<HaloEvent>()
        override fun events(): Flow<HaloEvent> = flow
        override suspend fun publish(event: HaloEvent) {
            published += event
            flow.emit(event)
            if (finishPlayback && event is TtsRequested && event.replayOfTransactionId != null)
                flow.emit(TtsCompleted(transactionId = event.transactionId))
        }
        override fun <T : HaloEvent> observe(type: Class<T>): Flow<T> = emptyFlow()
    }
}
