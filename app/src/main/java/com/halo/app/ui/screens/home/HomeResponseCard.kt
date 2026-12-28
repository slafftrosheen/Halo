package com.halo.app.ui.screens.home

import com.halo.app.language.uiText

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.halo.sdk.provider.CognitiveSessionState
import com.halo.app.R
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.glass.components.HaloMarkdownText
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun HomeResponseCard(uiState: HomeUiState, responseText: String, isActiveSession: Boolean,
    modifier: Modifier = Modifier,
    choices: HomeReadChoices? = null, onDraftRead: ((String) -> Unit)? = null,
    cloudReply: Boolean = false, onCopy: () -> Unit, onSave: () -> Unit, onEdit: (() -> Unit)? = null,
    onRegenerate: (() -> Unit)? = null, cardQuestion: String? = null,
    origin: HomeAnswerOrigin = if (cloudReply) HomeAnswerOrigin.ONLINE else HomeAnswerOrigin.UNKNOWN,
    answerCards: (@Composable () -> Unit)? = null, providerName: String? = null,
    photoReply: (@Composable () -> Unit)? = null, voiceReadAlong: StateFlow<HomeVoiceReadAlongState?>? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val displayedText = uiState.nativeReceiptCopy?.let { uiText(it.english) } ?: responseText
    val answer = uiState.presentedIdentity
    val identityKey = uiState.conversationId to (answer?.turnId ?: answer?.requestId)
    var readRequest by remember(identityKey) { mutableLongStateOf(0) }
    var shareFailed by remember(identityKey) { mutableStateOf(false) }
    var shareReview by remember(identityKey) { mutableStateOf(false) }
    var showFullReply by remember(identityKey) { mutableStateOf(false) }
    val canAct = photoReply == null && answer?.playbackControl != true &&
        !isActiveSession && uiState.sessionState !is CognitiveSessionState.Failed &&
        uiState.presentedIdentity?.turnId != null
    CompositionLocalProvider(com.halo.app.ui.cards.LocalChatTableOwner provides identityKey) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
            HomeReplyHeading(origin, providerName ?: answer?.providerId, answer?.modelId,
                answer?.turnId?.let(uiState.replyActions::get).orEmpty()) {
                if (canAct) HomeMessageActions(onCopy = onCopy,
                    onShare = { shareReview = true },
                    onSave = onSave, onRead = { readRequest++ }, onEdit = onEdit, identityKey = identityKey, onRegenerate = onRegenerate, reading = displayedText)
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
            if (photoReply != null) {
                photoReply()
            } else if (uiState.presentedIdentity?.providerId == "native") {
                // Feed titles and reminder text are data, never Markdown, image URLs or generated checklists.
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(displayedText, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
                }
                if (answer?.source == ResponsePresentationSource.COMMITTED_CONVERSATION && !answer.playbackControl)
                    com.halo.app.cross.NativeScenarioCard(cardQuestion,displayedText)
            } else if (uiState.sessionState is CognitiveSessionState.Streaming) {
                Text(responseText, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
            } else {
                val prose = if (answerCards != null && cardQuestion != null) remember(displayedText, cardQuestion) { com.halo.app.ui.cards.cardPlainReply(displayedText, cardQuestion) }
                    else displayedText
                HaloMarkdownText(markdown = if (showFullReply) displayedText else prose, textColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(), allowWebContent = true,
                    interactivePlots = answer?.source == ResponsePresentationSource.COMMITTED_CONVERSATION && !answer.playbackControl)
                if (prose != displayedText) TextButton(onClick = { showFullReply = !showFullReply }) {
                    Text(androidx.compose.ui.res.stringResource(if (showFullReply) com.halo.app.R.string.halo_chat_show_cards
                        else com.halo.app.R.string.halo_chat_show_full_answer))
                }
            }
            if (photoReply == null) {
                if (answerCards != null) {
                    if (!showFullReply) answerCards()
                } else uiState.structuredPresentation?.let { presentation ->
                    Spacer(Modifier.height(12.dp))
                    com.halo.app.interaction.StructuredPresentationRenderer(presentation, Modifier.fillMaxWidth())
                }
            }
            if (answer != null && voiceReadAlong != null) HomeVoiceReadAlong(answer, voiceReadAlong)
            if (canAct && answer?.providerId == "native" && choices != null && onDraftRead != null) {
                Spacer(Modifier.height(8.dp))
                key(identityKey) { HomeReadActions(choices, answer.turnId?.let(uiState.calculations::get), onDraftRead) }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeReadActions(choices: HomeReadChoices, source: com.halo.runtime.cognition.native.NativeCalculationCard? = null,
    onDraft: (String) -> Unit) {
    var searchMode by remember(choices) { mutableStateOf<SearchMode?>(null) }
    var calculating by remember(choices) { mutableStateOf(false) }
    if (choices.calculate && calculating && source != null) HomeCalculationSheet(source, onDismiss = { calculating = false }) {
        calculating = false
        onDraft(it)
    }
    val area = choices.searchArea
    if (searchMode != null && area != null) HomeSavedSearch(area, sameTopic = searchMode == SearchMode.ELSEWHERE,
        onDismiss = { searchMode = null }, onDraft = {
            searchMode = null
            onDraft(it)
        })
    val draftAction = stringResource(R.string.home_read_draft_action)
    val target = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .semantics { onClick(label = draftAction, action = null) }
    val navigation = buildList {
        if (choices.previous) add(R.string.home_read_previous_part to HaloGlyph.PREVIOUS)
        if (choices.more) add(R.string.home_read_next_part to HaloGlyph.READ_MODE)
        if (choices.backToResults) add(R.string.home_read_back_to_results to HaloGlyph.SEARCH)
        if (choices.moreResults) add(R.string.home_read_more_results to HaloGlyph.NEXT)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (choices.slotCount > 0) HomeSlotActions(choices.slotCount, onDraft)
        if (choices.keepResult) {
            Text(stringResource(R.string.astra_memory_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val toMemory = stringResource(R.string.home_result_memory_request)
            val toNotes = stringResource(R.string.home_result_note_request)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (choices.calculate && source != null) SuggestionChip(onClick = { calculating = true },
                    label = { Text(stringResource(R.string.home_calculate_next)) },
                    icon = { HaloIcon(R.drawable.ic_workspace_calc, null, Modifier.size(20.dp)) }, modifier = target)
                SuggestionChip(onClick = { onDraft(toMemory) },
                    label = { Text(stringResource(R.string.home_result_remember)) },
                    icon = { HaloIcon(HaloGlyph.MEMORY, null, Modifier.size(20.dp)) }, modifier = target)
                SuggestionChip(onClick = { onDraft(toNotes) },
                    label = { Text(stringResource(R.string.home_result_note)) },
                    icon = { HaloIcon(HaloGlyph.NOTE, null, Modifier.size(20.dp)) }, modifier = target)
                if (choices.roomUnits) {
                    val areaPrompt = stringResource(R.string.home_convert_area_request)
                    val lengthPrompt = stringResource(R.string.home_convert_perimeter_request)
                    SuggestionChip(onClick = { onDraft(areaPrompt) },
                        label = { Text(stringResource(R.string.home_convert_area)) },
                        icon = { HaloIcon(R.drawable.ic_workspace_measure, null, Modifier.size(20.dp)) }, modifier = target)
                    SuggestionChip(onClick = { onDraft(lengthPrompt) },
                        label = { Text(stringResource(R.string.home_convert_perimeter)) },
                        icon = { HaloIcon(R.drawable.ic_workspace_measure, null, Modifier.size(20.dp)) }, modifier = target)
                }
            }
        }
        if (choices.positions.isNotEmpty()) {
            val single = choices.positions.size == 1
            if (!single) Text(stringResource(
                if (choices.backToResults) R.string.home_read_from_list else R.string.home_read_draft_hint),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.positions.forEach { index ->
                    val prompt = stringResource(R.string.home_read_item, index)
                    if (single) {
                        SuggestionChip(onClick = { onDraft(prompt) }, modifier = target,
                            icon = { HaloIcon(HaloGlyph.READ_MODE, null, Modifier.size(20.dp)) },
                            label = { Text(prompt) })
                    } else {
                        SuggestionChip(onClick = { onDraft(prompt) }, modifier = target, label = {
                            Text(index.toString(), textAlign = TextAlign.Center,
                                modifier = Modifier.widthIn(min = 16.dp).clearAndSetSemantics { contentDescription = prompt })
                        })
                    }
                }
            }
        }
        if (navigation.isNotEmpty() || area != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                navigation.forEach { (message, glyph) ->
                    val prompt = stringResource(message)
                    SuggestionChip(onClick = { onDraft(prompt) }, label = { Text(prompt) },
                        icon = { HaloIcon(glyph, null, Modifier.size(20.dp)) }, modifier = target)
                }
                if (area != null) SuggestionChip(onClick = { searchMode = SearchMode.REFINE },
                    label = { Text(stringResource(R.string.home_search_refine)) },
                    icon = { HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(20.dp)) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp))
                if (area != null && choices.sameTopic) SuggestionChip(onClick = { searchMode = SearchMode.ELSEWHERE },
                    label = { Text(stringResource(R.string.home_search_elsewhere)) },
                    icon = { HaloIcon(R.drawable.halo_ic_link, null, Modifier.size(20.dp)) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp))
            }
        }
    }
}

private enum class SearchMode { REFINE, ELSEWHERE }
