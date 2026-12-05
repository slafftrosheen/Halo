package com.halo.app.ui.screens.home

import com.halo.app.language.uiText

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.halo.sdk.provider.CognitiveSessionState
import com.halo.app.ui.theme.HaloDeepMint
import com.halo.app.ui.theme.HaloMint
import androidx.compose.ui.graphics.luminance
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.glass.components.HaloMarkdownText
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.nativeactions.NativeActivityRequests
import com.halo.app.nativeactions.stringRes
import com.halo.cognition.language.NativePhotoStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeResponseCard(uiState: HomeUiState, responseText: String, isActiveSession: Boolean,
    cloudReply: Boolean = false, onCopy: () -> Unit, onSave: () -> Unit, onEdit: (() -> Unit)? = null,
    origin: HomeAnswerOrigin = if (cloudReply) HomeAnswerOrigin.ONLINE else HomeAnswerOrigin.UNKNOWN,
    answerCards: (@Composable () -> Unit)? = null, providerName: String? = null,
    onOpenCapture: ((String) -> Unit)? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val photoTarget = uiState.nativePhotoTarget
    val observedPhoto = key(photoTarget) {
        val photoResults: Flow<NativeActivityRequests.PhotoResult?> = remember {
            photoTarget?.let { NativeActivityRequests.watchPhoto(it.requestId, it.conversationId, it.captureInteractionId) }
                ?: flowOf(null)
        }
        photoResults.collectAsStateWithLifecycle(initialValue = null).value
    }
    val photo = observedPhoto?.takeIf { photoTarget != null && (it.requestId == null || it.requestId == photoTarget.requestId) }
    val photoStatus = photo?.status?.takeUnless { it == NativePhotoStatus.UNKNOWN && photoTarget?.captureInteractionId == null }
    val displayedText = photoStatus?.let { stringResource(it.stringRes) }
        ?: uiState.nativeReceiptCopy?.let { uiText(it.english) } ?: responseText
    val identityKey = uiState.conversationId to (uiState.presentedIdentity?.turnId ?: uiState.presentedIdentity?.requestId)
    var readRequest by remember(identityKey) { mutableLongStateOf(0) }
    var shareFailed by remember(identityKey) { mutableStateOf(false) }
    var shareReview by remember(identityKey) { mutableStateOf(false) }
    var showFullReply by remember(identityKey) { mutableStateOf(false) }
    val canAct = photoTarget == null && !isActiveSession && uiState.sessionState !is CognitiveSessionState.Failed &&
        uiState.presentedIdentity?.turnId != null
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 0.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HaloIcon(
                        glyph = HaloGlyph.HALO,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = uiText("halo"),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                val answer = uiState.presentedIdentity
                HomeAnswerOriginChip(origin, providerName ?: answer?.providerId, answer?.modelId,
                    answer?.turnId?.let(uiState.replyActions::get).orEmpty())

                if (canAct) HomeMessageActions(onCopy = onCopy,
                    onShare = { shareReview = true },
                    onSave = onSave, onRead = { readRequest++ }, onEdit = onEdit, identityKey = identityKey)
            }
            Spacer(Modifier.height(4.dp))
            val status = when {
                uiState.presentedIdentity?.continuationPending == true -> "Needs your review"
                uiState.presentedIdentity?.source == ResponsePresentationSource.COMMITTED_CONVERSATION && isActiveSession -> "Previous reply"
                uiState.presentedIdentity?.source == ResponsePresentationSource.STREAMING -> "Replying…"
                else -> null
            }
            status?.let {
                Text(uiText(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
            }
            if (uiState.presentedIdentity?.source == ResponsePresentationSource.INCOMPLETE) {
                Text(uiText("This reply is incomplete."), color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(8.dp))
            }
            if (photoTarget != null) {
                Text(displayedText, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })
                val objectId = photo?.takeIf { it.status == NativePhotoStatus.SAVED }?.objectId
                if (objectId != null && onOpenCapture != null) {
                    TextButton(onClick = { onOpenCapture(objectId) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        HaloIcon(HaloGlyph.CAMERA, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.halo_photo_open))
                    }
                }
            } else if (uiState.sessionState is CognitiveSessionState.Streaming) {
                Text(responseText, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
            } else {
                val prose = if (answerCards != null) remember(displayedText) { com.halo.app.ui.cards.cardPlainReply(displayedText) }
                    else displayedText
                HaloMarkdownText(markdown = if (showFullReply) displayedText else prose, textColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(), allowWebContent = true)
                if (prose != displayedText) TextButton(onClick = { showFullReply = !showFullReply }) {
                    Text(androidx.compose.ui.res.stringResource(if (showFullReply) com.halo.app.R.string.halo_chat_show_cards
                        else com.halo.app.R.string.halo_chat_show_full_answer))
                }
            }
            if (photoTarget == null) {
                if (answerCards != null) {
                    if (!showFullReply) answerCards()
                } else uiState.structuredPresentation?.let { presentation ->
                    Spacer(Modifier.height(12.dp))
                    com.halo.app.interaction.StructuredPresentationRenderer(presentation, Modifier.fillMaxWidth())
                }
            }
        }
    }
    if (shareReview && canAct) HomeShareReview({ shareReview = false }) {
        shareReview = false
        shareFailed = !shareHomeMessage(context, responseText)
    }
    if (shareFailed) Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.home_share_failed),
        color = MaterialTheme.colorScheme.error)
    if (readRequest > 0) com.halo.app.ui.components.HaloVoiceTextActions(text = "", onText = {},
        allowDictation = false, readText = responseText, readRequest = readRequest, showReadAction = false)
}
