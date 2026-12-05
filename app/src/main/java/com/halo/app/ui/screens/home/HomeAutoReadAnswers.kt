package com.halo.app.ui.screens.home

import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.components.VoiceFieldCancellation
import java.util.UUID

/** Observe newly committed answers, never replay a restored answer; the app-wide mode governs speech. */
@Composable
internal fun HomeAutoReadAnswers(state: HomeUiState, busy: Boolean, submission: TextSubmissionState) {
    val reader = remember { Graph.readAloud }
    val enabled by reader.autoReadAnswers.collectAsStateWithLifecycle()
    val reply = state.presentedIdentity?.takeIf { it.source == ResponsePresentationSource.COMMITTED_CONVERSATION }
    val tracker = remember { HomeAutoReadTracker() }
    LaunchedEffect(state.conversationId, reply, busy, submission.phase, submission.interactionId, submission.requestId, submission.conversationId) {
        val answer = tracker.take(state.conversationId, reply, submission, busy) ?: return@LaunchedEffect
        if (!enabled || VoiceFieldCancellation.activeFields.value.isNotEmpty()) return@LaunchedEffect
        val registry = Graph.speechSynthesisRegistry
        val provider = registry.selector.ttsSelection.value.id
        VoiceFieldCancellation.stop()
        val provenance = answer.remoteSpeechProvenance
        reader.start(UUID.randomUUID().toString(), answer.text, provider,
            Graph.powerModeEnabled() && provenance != null, null, remoteProvenance = provenance)
    }
}
