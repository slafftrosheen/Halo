package com.halo.app.ui.screens.home

import androidx.compose.foundation.clickable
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
    val startId by home.voiceModeStartRequestId.collectAsStateWithLifecycle()
    val active by home.voiceModeActive.collectAsStateWithLifecycle()
    if (!active && !requested) return
    val ui by home.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(requested, startId, ui.microphonePermissionGranted, ui.speechReady) {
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
        failure -> "Choose audio output"
        review -> "Review needed"
        needsTranscript -> "Check the transcript"
        canRetry -> "Ready to retry"
        muted -> "Reply paused"
        speaking -> "Halo is speaking"
        recognizing -> "Recognizing speech"
        ui.inputStatus.capturing && !paused -> "Listening"
        working -> "Working on your request"
        paused -> "Listening paused"
        starting -> "Opening microphone"
        else -> "Voice Mode"
    }
    val phone = uiText("Phone")
    val mic = when (val input = ui.inputStatus.turn?.takeIf { ui.inputStatus.capturing }?.route
        ?: (audio as? HaloAudioSessionState.Listening)?.source ?: affinity?.inputRoute) {
        SpeechInputRoute.Phone -> phone
        is SpeechInputRoute.Device -> input.displayName ?: ui.orb.source
        null -> ui.orb.source
    }
    val output = (audio as? HaloAudioSessionState.Speaking)?.route?.androidDeviceName ?: when (val target = affinity?.intendedTarget) {
        SpeechOutputTarget.Phone -> phone
        is SpeechOutputTarget.Device -> target.displayName ?: uiText("Device")
        else -> uiText("System default")
    }
    val lastReply by home.lastVoiceResponseConversation.collectAsStateWithLifecycle()
    val controls = voiceControls(failure, review, needsTranscript, recognizing, speaking, muted,
        working, paused, ui.inputStatus.capturing, starting,
        !ui.conversationId.isNullOrBlank() && lastReply == ui.conversationId,
        ui.inputStatus.turn?.boundary == com.halo.sdk.runtime.CaptureBoundary.VOICE_ACTIVITY &&
            !ManualDependencyGraph.audioPipeline.usesLiveRecognition)
    key(ui.conversationId) {
        VoiceSessionPanel(if (failure) stringResource(R.string.astra_reconnect) else uiText(status),
            stringResource(R.string.astra_route, mic, if (failure) "—" else output), controls,
            ui.inputStatus.inputLevel.takeIf { VoiceAction.FINISH in controls }) { action ->
            when (action) {
                VoiceAction.OUTPUT -> { home.stopVoiceMode(); open("devices") }
                VoiceAction.REVIEW -> open("activity")
                VoiceAction.TRANSCRIPT -> open("home")
                VoiceAction.FINISH -> home.finishVoiceModeInput()
                VoiceAction.INTERRUPT -> home.stopSpeakingAndListen()
                VoiceAction.LISTEN -> home.setVoiceListeningPaused(false)
                VoiceAction.MUTE -> home.setVoiceListeningPaused(true)
                VoiceAction.PAUSE -> home.pauseVoiceModeReply()
                VoiceAction.RESUME -> home.resumeVoiceModeReply()
                VoiceAction.REPEAT -> home.repeatLastVoiceResponse()
                VoiceAction.STOP -> home.stopVoiceMode()
            }
        }
    }
}

internal enum class VoiceAction { OUTPUT, REVIEW, TRANSCRIPT, FINISH, INTERRUPT, LISTEN, MUTE, PAUSE, RESUME, REPEAT, STOP }

internal fun voiceControls(failed: Boolean, review: Boolean, transcript: Boolean, recognizing: Boolean,
    speaking: Boolean, muted: Boolean, working: Boolean, paused: Boolean, capturing: Boolean,
    starting: Boolean, repeat: Boolean, buffered: Boolean): List<VoiceAction> = buildList {
    when {
        failed -> add(VoiceAction.OUTPUT)
        review -> add(VoiceAction.REVIEW)
        transcript -> add(VoiceAction.TRANSCRIPT)
        recognizing -> Unit
        speaking || muted -> {
            add(if (muted) VoiceAction.RESUME else VoiceAction.INTERRUPT)
            add(if (muted) VoiceAction.INTERRUPT else VoiceAction.PAUSE)
            if (!paused && capturing) add(VoiceAction.MUTE)
        }
        working -> Unit
        else -> {
            if (paused) add(VoiceAction.LISTEN)
            else {
                if (capturing && buffered) add(VoiceAction.FINISH)
                if (capturing || starting) add(VoiceAction.MUTE)
            }
            if (repeat && !starting) add(VoiceAction.REPEAT)
        }
    }
    add(VoiceAction.STOP)
}

@Composable
private fun VoiceAction.label(): String = when (this) {
    VoiceAction.OUTPUT -> uiText("Devices")
    VoiceAction.REVIEW -> uiText("Review")
    VoiceAction.TRANSCRIPT -> uiText("Chat")
    VoiceAction.FINISH -> stringResource(R.string.flow_finish)
    VoiceAction.INTERRUPT -> stringResource(R.string.flow_interrupt)
    VoiceAction.LISTEN -> uiText("Resume listening")
    VoiceAction.MUTE -> uiText("Pause listening")
    VoiceAction.PAUSE -> uiText("Pause reply")
    VoiceAction.RESUME -> uiText("Resume reply")
    VoiceAction.REPEAT -> uiText("Repeat reply")
    VoiceAction.STOP -> uiText("Stop")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoiceSessionPanel(status: String, route: String, controls: List<VoiceAction>, level: Float? = null,
    act: (VoiceAction) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val more = controls.size > 2
    val isOpen = expanded && more
    val hint = stringResource(if (isOpen) R.string.voice_fewer else R.string.voice_more)
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            val stacked = maxWidth < 342.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f
            val primary = controls.firstOrNull { it != VoiceAction.STOP }
            @Composable fun action(a: VoiceAction) {
                TextButton({ act(a) }, Modifier.heightIn(min = 48.dp)) { Text(a.label()) }
            }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val toggle = if (more) Modifier.clickable(onClickLabel = hint,
                        role = Role.Button) { expanded = !expanded } else Modifier
                    Column(Modifier.weight(1f).then(toggle).heightIn(min = 52.dp).padding(6.dp),
                        verticalArrangement = Arrangement.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(status, Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.titleSmall)
                            if (more) Text(if (isOpen) "  −" else "  +", Modifier.clearAndSetSemantics {})
                        }
                        Text(route, style = MaterialTheme.typography.bodySmall, maxLines = if (isOpen) 4 else 2,
                            overflow = TextOverflow.Ellipsis)
                        if (level != null && level.isFinite()) LinearProgressIndicator(
                            progress = { level.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(3.dp).clearAndSetSemantics {})
                    }
                    if (!stacked && primary != null) action(primary)
                    FilledTonalButton({ act(VoiceAction.STOP) }, Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text(VoiceAction.STOP.label()) }
                }
                val actions = controls.dropLast(1).filter { if (it == primary) stacked else isOpen }
                if (actions.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    actions.forEach { action(it) }
                }
            }
        }
    }
}
