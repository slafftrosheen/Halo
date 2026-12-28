package com.halo.app.ui.screens.home

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.glass.components.HaloMarkdownText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon

internal fun shareHomeMessage(context: Context, text: String): Boolean = try {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
    }, null))
    true
} catch (_: android.content.ActivityNotFoundException) { false }
catch (_: SecurityException) { false }

@Composable
internal fun HomeTranscriptMessage(identity: String, text: String, user: Boolean,
    onEdit: (() -> Unit)? = null, onSave: (() -> Unit)? = null, canRead: Boolean = false,
    origin: HomeAnswerOrigin = HomeAnswerOrigin.UNKNOWN, answerCards: (@Composable () -> Unit)? = null,
    providerName: String? = null, modelId: String? = null, actions: List<HomeReplyAction> = emptyList(),
    photoReply: (@Composable () -> Unit)? = null, voiceReadAlong: (@Composable () -> Unit)? = null,
    playbackControl: Boolean = false, nativeReply: Boolean = false, cardQuestion: String? = null) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var readRequest by remember(identity) { mutableLongStateOf(0) }
    var shareFailed by remember(identity) { mutableStateOf(false) }
    var shareReview by remember(identity) { mutableStateOf(false) }
    var showFullReply by remember(identity) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = if (user) 28.dp else 0.dp)) {
        val colors = MaterialTheme.colorScheme
        CompositionLocalProvider(com.halo.app.ui.cards.LocalChatTableOwner provides identity) {
        Surface(shape = MaterialTheme.shapes.large,
            color = if (user) colors.primaryContainer else colors.surfaceContainerLow,
            contentColor = if (user) colors.onPrimaryContainer else colors.onSurface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                val messageActions: @Composable () -> Unit = {
                    if (photoReply == null && !playbackControl) HomeMessageActions(
                        onCopy = { clipboard.setText(AnnotatedString(text)) },
                        onShare = { shareReview = true },
                        onSave = onSave, onRead = if (!user && canRead) ({ readRequest++ }) else null,
                        onEdit = onEdit, identityKey = identity, reading = text)
                }
                if (user) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(uiText("You"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                    messageActions()
                } else HomeReplyHeading(origin, providerName, modelId, actions, messageActions)
                if (user || nativeReply && photoReply == null) SelectionContainer {
                    Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 12.dp))
                }
                else if (photoReply != null) {
                    photoReply()
                } else {
                    val prose = if (answerCards != null && cardQuestion != null) remember(text, cardQuestion) { com.halo.app.ui.cards.cardPlainReply(text, cardQuestion) } else text
                    SelectionContainer {
                        HaloMarkdownText(if (showFullReply) text else prose, textColor = colors.onSurface,
                            modifier = Modifier.padding(bottom = 12.dp), allowWebContent = true,
                            interactivePlots = !nativeReply && !playbackControl)
                    }
                    if (prose != text) TextButton(onClick = { showFullReply = !showFullReply }) {
                        Text(stringResource(if (showFullReply) R.string.halo_chat_show_cards else R.string.halo_chat_show_full_answer))
                    }
                }
                if (!user && nativeReply && photoReply == null && !playbackControl)
                    com.halo.app.cross.NativeScenarioCard(cardQuestion,text)
                if (photoReply == null && !showFullReply) answerCards?.invoke()
                voiceReadAlong?.invoke()
            }
        }
        }
        if (shareReview) HomeShareReview({ shareReview = false }) {
            shareReview = false
            shareFailed = !shareHomeMessage(context, text)
        }
        if (shareFailed) Text(stringResource(R.string.home_share_failed), color = MaterialTheme.colorScheme.error)
        if (readRequest > 0) com.halo.app.ui.components.HaloVoiceTextActions(text = "", onText = {},
            allowDictation = false, readText = text, readRequest = readRequest, showReadAction = false,
            readCategory = com.halo.sdk.provider.RemoteDataCategory.CONVERSATION)
    }
}
