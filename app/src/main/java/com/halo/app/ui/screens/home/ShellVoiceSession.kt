package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.audio.HaloAudioSessionState
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.language.uiText
import com.halo.app.ui.glass.material.HaloRuntimeState
import com.halo.runtime.cognition.agent.AgentRunState
import com.halo.sdk.provider.CognitiveSessionState
import com.halo.sdk.runtime.SpeechInputRoute
import com.halo.sdk.runtime.SpeechOutputTarget

@Composable
internal fun ShellVoiceSession(home: HomeViewModel, requestPermission: () -> Unit, open: (String) -> Unit) {
    val requested by home.voiceModeStartRequested.collectAsStateWithLifecycle()
    val active by home.voiceModeActive.collectAsStateWithLifecycle()
    if (!active && !requested) return
    val ui by home.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(requested, ui.microphonePermissionGranted, ui.speechReady) {
        if (!requested) return@LaunchedEffect
        when {
            !ui.microphonePermissionGranted -> requestPermission()
            !ui.speechReady -> if (home.consumeVoiceModeStartRequest()) open("voice_settings")
            else -> if (home.consumeVoiceModeStartRequest()) home.startVoiceMode()
        }
    }
    if (!active) return
    val session = ManualDependencyGraph.haloSpeechOutputCoordinator.session
    val audio by session.state.collectAsStateWithLifecycle()
    val affinity by session.affinity.collectAsStateWithLifecycle()
    val paused by home.voiceModeListeningPaused.collectAsStateWithLifecycle()
    val muted by home.speechOutputPaused.collectAsStateWithLifecycle()
    val starting by home.listeningRequested.collectAsStateWithLifecycle()
    val review = ui.runtimeWaitingState in setOf(AgentRunState.WAITING_FOR_APPROVAL, AgentRunState.WAITING_FOR_CLARIFICATION)
    val speaking = ui.runtimeState == HaloRuntimeState.Speaking
    val recognizing = ui.speechProcessing || ui.runtimeState == HaloRuntimeState.Recognizing
    val working = ui.sessionState != CognitiveSessionState.Idle && ui.sessionState !is CognitiveSessionState.Completed &&
        ui.sessionState !is CognitiveSessionState.Failed
    val failure = audio is HaloAudioSessionState.Failed
    val needsTranscript = ui.rejectionNotice?.transcriptReview == true
    val canRetry = paused && ui.rejectionNotice?.outputFailure == false
    val status = when {
        review -> "Review needed"
        failure -> "Choose audio output"
        needsTranscript -> "Check the transcript"
        canRetry -> "Ready to retry"
        muted -> "Reply paused"
        speaking -> "Halo is speaking"
        recognizing -> "Recognizing speech"
        ui.inputStatus.capturing -> "Listening"
        working -> "Working on your request"
        paused -> "Listening paused"
        else -> "Opening microphone"
    }
    val phone = uiText("Phone")
    val mic = when (val input = (audio as? HaloAudioSessionState.Listening)?.source ?: affinity?.inputRoute) {
        SpeechInputRoute.Phone -> phone
        is SpeechInputRoute.Device -> input.displayName ?: ui.orb.source
        null -> ui.orb.source
    }
    val output = (audio as? HaloAudioSessionState.Speaking)?.route?.androidDeviceName ?: when (val target = affinity?.intendedTarget) {
        SpeechOutputTarget.Phone -> phone
        is SpeechOutputTarget.Device -> target.displayName ?: uiText("Device")
        else -> uiText("System default")
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ when {
                failure -> { home.stopVoiceMode(); open("devices") }
                review -> open("activity")
                needsTranscript -> open("home")
                else -> expanded = !expanded
            } }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                Column(Modifier.fillMaxWidth()) {
                    Text(if (failure) stringResource(R.string.astra_reconnect) else uiText(status),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.astra_route, mic, if (failure) "—" else output),
                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!review && !failure && !recognizing && !needsTranscript && !expanded) {
                val quick = when {
                    speaking || muted -> R.string.flow_interrupt to home::stopSpeakingAndListen
                    paused && !working -> R.string.flow_resume to home::toggleVoiceModeListening
                    ui.inputStatus.capturing && !paused -> R.string.flow_finish to home::finishVoiceModeInput
                    else -> null
                }
                if (quick != null) TextButton({ quick.second() }, Modifier.widthIn(max = 94.dp).heightIn(min = 48.dp)) {
                    Text(stringResource(quick.first), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            FilledTonalButton(home::stopVoiceMode, Modifier.padding(end = 4.dp).heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text(uiText("Stop")) }
        }
    }
    if (expanded) HomeVoiceSessionBar(home, ui.conversationId, ui.inputStatus.capturing, starting, recognizing,
        speaking, muted, paused, working, review, ui.rejectionNotice?.transcriptReview == true,
        ui.rejectionNotice?.let { !it.outputFailure } == true, mic)
}
