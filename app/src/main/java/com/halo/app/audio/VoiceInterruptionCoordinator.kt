package com.halo.app.audio

import com.halo.engines.speech.ListeningStarted
import com.halo.sdk.runtime.*

/** Content-free policy consumer. Does not own capture or another playback engine. */
class VoiceInterruptionCoordinator(
    private val settings: () -> VoiceExperienceSettings,
    private val stopOutput: (transactionId: String) -> Boolean,
    private val cancelGeneration: (interactionId: String) -> Unit,
    private val classifier: BargeInSemanticClassifier? = null,
    private val stopExternal: () -> Unit = {},
    private val log: (String) -> Unit = {},
    private val onAccepted: suspend (SpeechInterruptionAccepted) -> Unit = {},
    private val ownsOutput: (String) -> Boolean = { true },
) {
    private var output: TtsStarted? = null
    private var captureId: String? = null
    suspend fun onEvent(event: HaloEvent) {
        when (event) {
            is TtsStarted -> if (ownsOutput(event.transactionId)) output = event
            is TtsCompleted -> finished(event.transactionId)
            is TtsCancelled -> finished(event.transactionId)
            is TtsFailed -> finished(event.transactionId)
            is ListeningStarted -> {
                captureId = event.captureId
                if (event.activation == SpeechActivationKind.EXPLICIT_USER && output != null)
                    evaluate(BargeInEvidence(true, false, externalProviderInterrupted = false,
                        timestampMs = event.timestamp), event.activation)
            }
            is SpeechActivityObserved -> if (output != null && event.captureId == captureId) {
                val configuration = settings()
                val semantic = if (configuration.semanticInterruptionEnabled && classifier?.available == true)
                    classifier.classify(event.sustainedSpeechMs, event.voicedSpeech, true) else null
                evaluate(BargeInEvidence(false, event.voicedSpeech, event.voicedSpeech, event.inputRouteValid,
                    false, event.timestamp, event.sustainedSpeechMs,
                    semantic?.probability, semantic?.classification, event.sourceDeviceId), SpeechActivationKind.VOICE_ACTIVITY)
            }
        }
    }
    private fun finished(id: String) { if (output?.transactionId == id) output = null }
    private suspend fun evaluate(evidence: BargeInEvidence, activation: SpeechActivationKind) {
        val configuration = settings()
        val decision = BargeInPolicy.decide(evidence, output != null, configuration.interruptionPolicy())
        log("decision=$decision activation=$activation outputActive=${output != null} " +
            "durationBucket=${(evidence.sustainedSpeechMs ?: 0) / 100} classifierAvailable=${classifier?.available == true} " +
            "semanticModeEnabled=${configuration.semanticInterruptionEnabled} sourceKind=${if (evidence.sourceDeviceId == null) "PHONE" else "DEVICE"}")
        when (decision) {
            BargeInDecision.ACCEPT -> {
                val interrupted = output ?: return
                val capture = captureId ?: return
                output = null
                if (!ownsOutput(interrupted.transactionId)) return
                try { onAccepted(SpeechInterruptionAccepted(capture, interrupted.transactionId, activation)) }
                finally {
                    if (stopOutput(interrupted.transactionId)) interrupted.interactionId?.let(cancelGeneration)
                }
            }
            BargeInDecision.STOP_EXTERNAL_ONLY -> stopExternal()
            BargeInDecision.REJECT_ECHO -> Unit
        }
    }
}
