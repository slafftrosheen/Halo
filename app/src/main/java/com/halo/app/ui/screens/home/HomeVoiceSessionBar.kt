package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.language.uiText
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeVoiceSessionBar(
    viewModel: HomeViewModel,
    conversationId: String?,
    listening: Boolean,
    starting: Boolean,
    recognizing: Boolean,
    replying: Boolean,
    replyPaused: Boolean,
    listeningPaused: Boolean,
    working: Boolean,
    reviewPending: Boolean,
    transcriptNeedsReview: Boolean,
    inputNeedsRetry: Boolean,
    route: String,
) {
    val lastReplyConversation by viewModel.lastVoiceResponseConversation.collectAsStateWithLifecycle()
    val status = when {
        reviewPending -> "Review needed"
        transcriptNeedsReview -> "Check the transcript"
        listeningPaused && inputNeedsRetry -> "Ready to retry"
        replyPaused -> "Reply paused"
        replying -> "Halo is speaking"
        listening && !listeningPaused -> "Listening"
        recognizing -> "Recognizing speech"
        working -> "Working on your request"
        listeningPaused -> "Listening paused"
        starting -> "Opening microphone"
        else -> "Voice Mode"
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(start = 12.dp, top = 8.dp, end = 8.dp)) {
            Text(uiText(status), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleSmall)
            if (listening && !listeningPaused) {
                val label = if (route == "Built-in microphone") uiText("Built-in microphone") else route
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (listening && !listeningPaused && !replying && !recognizing) {
                    TextButton(viewModel::finishVoiceModeInput, Modifier.heightIn(min = 48.dp)) { Text(uiText("Finish speaking")) }
                }
                if (replying || replyPaused) {
                    TextButton(if (replyPaused) viewModel::resumeVoiceModeReply else viewModel::pauseVoiceModeReply,
                        Modifier.heightIn(min = 48.dp)) { Text(uiText(if (replyPaused) "Resume reply" else "Pause reply")) }
                    TextButton(viewModel::stopSpeakingAndListen, Modifier.heightIn(min = 48.dp), enabled = !reviewPending) {
                        Text(uiText("Interrupt and speak"))
                    }
                } else if (!conversationId.isNullOrBlank() && conversationId == lastReplyConversation &&
                    !working && !recognizing && !reviewPending && !transcriptNeedsReview) {
                    TextButton(viewModel::repeatLastVoiceResponse, Modifier.heightIn(min = 48.dp)) { Text(uiText("Repeat reply")) }
                }
                TextButton(viewModel::toggleVoiceModeListening, Modifier.heightIn(min = 48.dp),
                    enabled = !listeningPaused || !(working || recognizing || replying || replyPaused || reviewPending)) {
                    Text(uiText(when {
                        listeningPaused && (transcriptNeedsReview || inputNeedsRetry) -> "Try speaking again"
                        listeningPaused -> "Resume listening"
                        else -> "Pause listening"
                    }))
                }
                TextButton(viewModel::stopVoiceMode, Modifier.heightIn(min = 48.dp)) { Text(uiText("End Voice Mode")) }
            }
        }
    }
}

@Composable
internal fun HomeSpeechDraftDialog(onDismiss: () -> Unit, onUse: (append: Boolean) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(uiText("Add recognized words?")) },
        text = {
            Column {
                Text(uiText("Your message box already has a draft. Add the recognized words to it or replace its text."))
                TextButton(onClick = { onUse(false) }) { Text(uiText("Replace draft")) }
            }
        },
        confirmButton = { TextButton(onClick = { onUse(true) }) { Text(uiText("Add to draft")) } },
        dismissButton = { TextButton(onDismiss) { Text(uiText("Keep my draft")) } })
}
