package com.halo.app.ui.screens.home

import com.halo.sdk.runtime.HaloEvent
import com.halo.sdk.runtime.SpeechInterruptionAccepted
import com.halo.sdk.runtime.TtsCancelled
import com.halo.sdk.runtime.TtsCompleted
import com.halo.sdk.runtime.TtsFailed
import com.halo.sdk.runtime.TtsRangeStarted
import com.halo.sdk.runtime.TtsRequested
import com.halo.sdk.runtime.TtsStarted

internal data class HomeVoiceReadAlongState(
    val conversationId: String,
    val interactionId: String,
    val transactionId: String,
    val text: String,
    val playing: Boolean = false,
    val range: IntRange? = null,
    val replayOfTransactionId: String? = null,
)

internal fun advanceHomeVoiceReadAlong(current: HomeVoiceReadAlongState?, event: HaloEvent): HomeVoiceReadAlongState? {
    if (event is TtsRequested) {
        val conversation = event.conversationId?.takeIf(String::isNotBlank) ?: return current
        val interaction = event.interactionId?.takeIf(String::isNotBlank) ?: return current
        if (event.transactionId == current?.transactionId ||
            (event.sourceCaptureId.isNullOrBlank() && event.replayOfTransactionId.isNullOrBlank()) ||
            event.text.isBlank() || event.readAloudInSegments) return current
        return HomeVoiceReadAlongState(conversation, interaction, event.transactionId, event.text,
            replayOfTransactionId = event.replayOfTransactionId)
    }
    if (current == null) return null
    return when (event) {
        is TtsStarted -> when {
            event.transactionId != current.transactionId -> current.takeUnless { it.playing }
            event.interactionId == current.interactionId && event.textLength == current.text.length -> current.copy(playing = true)
            else -> null
        }
        is TtsRangeStarted -> if (event.transactionId == current.transactionId && current.playing &&
            event.start in 0 until event.end && event.end <= current.text.length &&
            current.text.isCharacterBoundary(event.start) && current.text.isCharacterBoundary(event.end))
            current.copy(range = event.start until event.end) else current
        is SpeechInterruptionAccepted -> current.takeUnless { event.outputTransactionId == current.transactionId }
        is TtsCancelled -> current.takeUnless { event.transactionId == current.transactionId }
        is TtsCompleted -> current.takeUnless { event.transactionId == current.transactionId }
        is TtsFailed -> current.takeUnless { event.transactionId == current.transactionId }
        else -> current
    }
}

internal data class HomeVoiceExcerpt(val text: String, val highlight: IntRange)

internal fun homeVoiceExcerpt(reply: PresentedAssistantResponse, playback: HomeVoiceReadAlongState?): HomeVoiceExcerpt? {
    if (playback == null || !playback.playing || reply.source != ResponsePresentationSource.COMMITTED_CONVERSATION ||
        reply.conversationId != playback.conversationId) return null
    if (playback.replayOfTransactionId == null) {
        if (reply.interactionId != playback.interactionId || reply.requestId != playback.transactionId) return null
    } else if (reply.requestId != playback.replayOfTransactionId) return null
    val range = playback.range ?: return null
    val text = playback.text
    val visibleStart = (range.first - 72).coerceAtLeast(0).let { if (text.isCharacterBoundary(it)) it else it - 1 }
    val visibleEnd = (minOf(range.last + 1, range.first + 120) + 72).coerceAtMost(text.length)
        .let { if (text.isCharacterBoundary(it)) it else it + 1 }
    val prefix = if (visibleStart > 0) "… " else ""
    val suffix = if (visibleEnd < text.length) " …" else ""
    val offset = prefix.length - visibleStart
    return HomeVoiceExcerpt(prefix + text.substring(visibleStart, visibleEnd) + suffix,
        (range.first + offset)..(minOf(range.last, visibleEnd - 1) + offset))
}

private fun String.isCharacterBoundary(index: Int): Boolean =
    index == 0 || index == length || !(this[index - 1].isHighSurrogate() && this[index].isLowSurrogate())
