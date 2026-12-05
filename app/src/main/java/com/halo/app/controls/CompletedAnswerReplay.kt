package com.halo.app.controls

import com.halo.runtime.cognition.turn.TtsSanitizer
import com.halo.sdk.host.AccessoryActionOutcome
import com.halo.sdk.host.AccessoryActionResult
import com.halo.sdk.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

/** Repeats a committed answer through the endpoint that actually spoke it. */
class CompletedAnswerReplay(
    private val events: EventBus,
    scope: CoroutineScope,
    private val activeConversation: () -> String?,
    private val isCurrentAnswer: (AssistantResponsePublished) -> Boolean,
    private val actualTarget: (TtsStarted) -> SpeechOutputTarget? =
        { it.target.takeUnless { target -> target == SpeechOutputTarget.HostDefault } },
) {
    internal data class Plan(val originalPolicy: TtsRequested, val playback: TtsRequested)
    private data class Evidence(val policy: TtsRequested? = null, val started: TtsStarted? = null,
        val target: SpeechOutputTarget? = null)
    private data class Answer(val reply: AssistantResponsePublished, val evidence: Evidence)

    private val lock = Any()
    private var visible: AssistantResponsePublished? = null
    private var repeating: String? = null
    private val receipts = linkedMapOf<String, Evidence>()
    private val available = MutableStateFlow<String?>(null)
    val availableConversation = available.asStateFlow()

    init {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            events.events().collect { event ->
                when (event) {
                    is AssistantResponsePublished, is TtsRequested, is TtsStarted,
                    is TtsCompleted, is TtsFailed, is TtsCancelled -> synchronized(lock) {
                        observe(event)
                        refresh()
                    }
                    else -> Unit
                }
            }
        }
    }

    internal fun prepare(conversationId: String): Plan? = synchronized(lock) {
        val answer = candidate()?.takeIf { it.reply.conversationId == conversationId } ?: return null
        val policy = requireNotNull(answer.evidence.policy)
        val repeat = policy.copy(
            id = UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            transactionId = UUID.randomUUID().toString(),
            interactionId = UUID.randomUUID().toString(),
            target = requireNotNull(answer.evidence.target),
            fallback = SpeechOutputFallback.DISALLOW_PHONE,
            sourceCaptureId = null,
            replayOfTransactionId = answer.reply.transactionId,
        )
        Plan(policy, repeat)
    }

    internal suspend fun dispatch(plan: Plan): Boolean {
        synchronized(lock) {
            val answer = candidate() ?: return false
            if (answer.evidence.policy != plan.originalPolicy ||
                answer.reply.conversationId != plan.playback.conversationId ||
                answer.evidence.target != plan.playback.target) return false
            repeating = plan.playback.transactionId
            refresh()
        }
        try {
            events.publish(plan.playback)
            return true
        } catch (failure: Exception) {
            synchronized(lock) { finished(plan.playback.transactionId); refresh() }
            if (failure is CancellationException) throw failure
            return false
        }
    }

    internal fun invalidate(conversationId: String?) = synchronized(lock) {
        if (visible?.conversationId == conversationId) {
            receipts.remove(visible?.transactionId)
            visible = null
        }
        refresh()
    }

    suspend fun repeat(): AccessoryActionResult {
        val plan = activeConversation()?.let(::prepare) ?: return unavailable()
        return coroutineScope {
            val transaction = plan.playback.transactionId
            val completion = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeoutOrNull(120_000) {
                    events.events().first {
                        (it is TtsCompleted && it.transactionId == transaction) ||
                            (it is TtsFailed && it.transactionId == transaction) ||
                            (it is TtsCancelled && it.transactionId == transaction)
                    }
                }
            }
            if (!dispatch(plan)) {
                completion.cancel()
                return@coroutineScope unavailable()
            }
            val terminal = completion.await()
            if (terminal == null) synchronized(lock) { finished(transaction); refresh() }
            when (terminal) {
                is TtsCompleted -> AccessoryActionResult(AccessoryActionOutcome.EXECUTED, "Answer repeated")
                is TtsCancelled -> AccessoryActionResult(AccessoryActionOutcome.IGNORED, "Repeat stopped")
                else -> AccessoryActionResult(AccessoryActionOutcome.FAILED, "Repeat playback unavailable")
            }
        }
    }

    private fun observe(event: HaloEvent) {
        when (event) {
            is AssistantResponsePublished -> if (!event.playbackControl && !event.conversationId.isNullOrBlank() &&
                event.conversationId == activeConversation()) {
                visible = event.takeIf { !it.continuationPending && it.delivery == ResponseDelivery.SPEECH_AND_VISUAL }
            }
            is TtsRequested -> if (!event.conversationId.isNullOrBlank() && event.conversationId == activeConversation() &&
                !event.interactionId.isNullOrBlank() && event.replayOfTransactionId == null && !event.readAloudInSegments) {
                record(event.transactionId) { copy(policy = event) }
            }
            is TtsStarted -> if (event.transactionId != repeating && !event.interactionId.isNullOrBlank()) {
                val endpoint = actualTarget(event)?.takeUnless { it == SpeechOutputTarget.HostDefault }
                if (endpoint != null) record(event.transactionId) { copy(started = event, target = endpoint) }
            }
            is TtsFailed -> { receipts.remove(event.transactionId); finished(event.transactionId) }
            is TtsCompleted -> finished(event.transactionId)
            is TtsCancelled -> finished(event.transactionId)
            else -> Unit
        }
    }

    private fun record(id: String, change: Evidence.() -> Evidence) {
        receipts[id] = (receipts[id] ?: Evidence()).change()
        if (receipts.size > 12) receipts.remove(receipts.keys.first())
    }

    private fun candidate(): Answer? {
        if (repeating != null) return null
        val reply = visible ?: return null
        val chat = activeConversation()?.takeIf(String::isNotBlank) ?: return null
        if (reply.conversationId != chat || reply.interactionId.isNullOrBlank() || !isCurrentAnswer(reply)) return null
        val evidence = receipts[reply.transactionId] ?: return null
        val policy = evidence.policy ?: return null
        if (evidence.target == null || evidence.started?.interactionId != reply.interactionId ||
            policy.conversationId != chat || policy.interactionId != reply.interactionId ||
            policy.text.isBlank() || policy.text != TtsSanitizer.sanitize(reply.text)) return null
        return Answer(reply, evidence)
    }

    private fun finished(transactionId: String) {
        if (repeating == transactionId) repeating = null
    }

    private fun refresh() { available.value = candidate()?.reply?.conversationId }
    private fun unavailable() = AccessoryActionResult(AccessoryActionOutcome.UNAVAILABLE, "No repeatable reply in this chat")
}
