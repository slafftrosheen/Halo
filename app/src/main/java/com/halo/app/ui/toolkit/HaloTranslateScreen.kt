package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.workspace.WorkspaceAskHaloButton
import com.halo.app.ui.workspace.ToolNoteOrigin
import com.halo.app.ui.workspace.markToolOrigin
import androidx.room.withTransaction
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.HaloInstrumentAction
import com.halo.app.ui.instruments.HaloInstrumentBar
import com.halo.app.ui.screens.notebook.ToolZoneHeader
import com.halo.app.ui.theme.v13.Halo13Animation
import com.halo.app.ui.theme.v13.Halo13Motion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal const val TRANSLATION_INPUT_LIMIT = 4000
internal fun translationInputReady(value: String) = value.isNotBlank() && value.length <= TRANSLATION_INPUT_LIMIT

internal suspend fun missingTranslationPacks(from: String, to: String, isReady: suspend (String) -> Boolean): Set<String> =
    setOf(from, to).filterTo(mutableSetOf()) { it != "en" && !isReady(it) }

internal data class TranslationTurn(val original: String, val translated: String, val language: String, val fromFarSide: Boolean)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HaloTranslateScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val reader = Graph.readAloud
    var readerToken by remember { mutableStateOf<String?>(null) }
    DisposableEffect(reader) { onDispose { readerToken?.let(reader::stopSession) } }
    var from by rememberSaveable { mutableStateOf("en") }
    var to by rememberSaveable { mutableStateOf("ru") }
    var conversation by rememberSaveable { mutableStateOf(false) }
    var faceToFace by rememberSaveable { mutableStateOf(false) }
    var sayTurns by rememberSaveable { mutableStateOf(false) }
    var cloudVoice by rememberSaveable { mutableStateOf(false) }
    var translateSpoken by rememberSaveable { mutableStateOf(true) }
    var voiceSettings by rememberSaveable { mutableStateOf(false) }
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    val retained: TranslationDrafts = androidx.lifecycle.viewmodel.compose.viewModel()
    val pause by Graph.haloPause.state.collectAsState()
    val family by Graph.kidsPreferences.enabled.collectAsState()
    val owner = remember(pause.version, family) {
        if (pause.paused || family) null else runCatching { HaloRecordAuthority.current(Graph.haloPause) }.getOrNull()
    }
    val drafts = remember(owner, retained) { retained.apply { bind(owner) } }
    var input by drafts.first
    var replyInput by drafts.second
    var result by drafts.last
    var turns by drafts.history
    var savedId by drafts.saved
    val talkScroll = rememberScrollState()
    val textScroll = rememberScrollState()
    var busy by remember { mutableStateOf(false) }
    var missing by remember(from, to) { mutableStateOf<Set<String>?>(null) }
    var checkFailed by remember(from, to) { mutableStateOf(false) }
    val installed = missing?.isEmpty()
    val forward = remember(from, to) { quickPhrasePairs(context.resources, from, to) }
    val backward = remember(from, to) { quickPhrasePairs(context.resources, to, from) }
    val knownInput = from != to && forward.phraseTranslation(input) != null
    val knownReply = from != to && backward.phraseTranslation(replyInput) != null
    var checked by remember { mutableIntStateOf(0) }
    var packs by remember { mutableStateOf(false) }
    var keep by remember(owner) { mutableStateOf<TranslationTurn?>(null) }
    val keptPhrases = remember(owner) { mutableStateMapOf<TranslationTurn, String>() }
    var pendingQuickSave by remember(owner) { mutableStateOf<TranslationTurn?>(null) }
    var quickPhrases by rememberSaveable { mutableStateOf(false) }
    var pendingPhrase by remember(from, to, conversation, owner) { mutableStateOf<PhraseDraft?>(null) }
    var error by remember { mutableIntStateOf(0) }
    LaunchedEffect(from, to, checked) {
        missing = null
        checkFailed = false
        try {
            val unavailable = missingTranslationPacks(from, to) { code -> scanTranslationReady("en", code) }
            ensureActive()
            missing = unavailable
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { checkFailed = true }
    }
    fun select(source: String, target: String) {
        if (from == source && to == target) return
        com.halo.app.ui.components.VoiceFieldCancellation.stop()
        readerToken?.let(reader::stopSession)
        readerToken = null
        error = 0
        if (source == to && target == from) {
            val swapped = swapTranslationDrafts(input, replyInput, conversation,
                result?.takeIf { !it.fromFarSide && it.original == input.trim() }?.translated)
            input = swapped.first
            replyInput = swapped.second
        }
        drafts.invalidateDirection()
        from = source
        to = target
        result = null
        turns = emptyList()
        savedId = null
        checked++
    }
    fun applyPhrase(draft: PhraseDraft) {
        if (busy) return
        pendingPhrase = null
        quickPhrases = false
        if (draft.swap) select(to, from)
        readerToken?.let(reader::stopSession)
        readerToken = null
        if (draft.reply) replyInput = draft.text else input = draft.text
        result = null
        savedId = null
        error = 0
    }
    fun perform(failure: Int, operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = 0
        scope.launch {
            try { checkNotNull(owner).verify(context, Graph.haloPause); requireAdultToolkit(context); operation() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = failure }
            finally { busy = false }
        }
    }
    fun read(turn: TranslationTurn) {
        readerToken?.let(reader::stopSession)
        readerToken = reader.start("translate", turn.translated,
            Graph.speechSynthesisRegistry.selector.ttsSelection.value.id,
            cloudApproved = cloudVoice && Graph.powerModeEnabled(), language = turn.language)
    }
    fun translate(reverse: Boolean, speech: String? = null) {
        val draft = speech ?: if (reverse) replyInput else input
        if (!translationInputReady(draft)) return
        val original = draft.trim()
        focus.clearFocus()
        val source = if (reverse) to else from
        val target = if (reverse) from else to
        val isConversation = conversation
        val say = sayTurns && isConversation
        perform(R.string.halo11_translate_failed) {
            val family = requireAdultToolkit(context)
            val output = (if (reverse) backward else forward).phraseTranslation(original)
                ?: translateScanLines(listOf(HaloScanLine(original, null, 0)), source, target, download = false).single().text
            requireAdultToolkit(context, family)
            checkNotNull(owner).verify(context, Graph.haloPause)
            val turn = TranslationTurn(original, output, target, reverse)
            result = turn
            drafts.cards = null
            savedId = null
            if (isConversation) {
                turns = (turns + turn).takeLast(12)
                if (reverse) replyInput = "" else input = ""
                if (say) read(turn)
            }
        }
    }
    val latest = result
    val currentResult by rememberUpdatedState(result)
    val keptId = savedId
    val openPhrase: () -> Unit = {
        if (keptId != null) onOpen("notebook/note/${android.net.Uri.encode(keptId)}")
        else if (latest != null) keep = latest
        else onOpen("notebook")
    }
    val deckName = stringResource(R.string.editor_trans_cards) + " · ${from.uppercase()} → ${to.uppercase()}"
    fun resetVoice() {
        focus.clearFocus()
        com.halo.app.ui.components.VoiceFieldCancellation.stop()
        readerToken?.let(reader::stopSession)
        readerToken = null
    }
    fun openPanel(target: TranslationPanel) {
        if (busy || owner == null) return
        resetVoice()
        when (target) {
            TranslationPanel.DOCUMENT -> if (drafts.document == null) drafts.document = TranslationDocument(input)
            TranslationPanel.CARDS -> if (drafts.cards == null) {
                val recent = vocabularyPairs(from, to, listOfNotNull(result) + turns.asReversed()).take(12)
                drafts.cards = TranslationDeck((recent + forward).distinct(), false, recent.size, deckName)
            }
            TranslationPanel.PICTURES -> if (drafts.pictures == null)
                drafts.pictures = TranslationDeck(forward, true, 0, deckName)
        }
        drafts.panel = target
    }
    val pairReady = !busy && from != to && owner != null
    Column(Modifier.fillMaxSize()) {
        ToolZoneHeader(stringResource(R.string.halo11_translate_title), onBack) {}
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(if (conversation) talkScroll else textScroll).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HaloInstrumentBar("translate", mapOf(
                "translate.conversation" to HaloInstrumentAction({
                    resetVoice()
                    conversation = true
                    faceToFace = true
                    historyOpen = false
                }, !busy, selected = conversation && faceToFace),
                "translate.offline_packs" to HaloInstrumentAction({ packs = true }, !busy),
                "translate.document_layout" to HaloInstrumentAction({ openPanel(TranslationPanel.DOCUMENT) },
                    pairReady, unavailableReason = R.string.editor_trans_no_pair),
                "translate.picture_cards_kids" to HaloInstrumentAction({ openPanel(TranslationPanel.PICTURES) },
                    pairReady, unavailableReason = R.string.editor_trans_no_pair),
                "translate.vocabulary_cards" to HaloInstrumentAction({ openPanel(TranslationPanel.CARDS) },
                    pairReady, unavailableReason = R.string.editor_trans_no_pair),
                "translate.talk" to HaloInstrumentAction({
                    resetVoice()
                    faceToFace = false
                    conversation = true
                }, !busy, selected = conversation && !faceToFace),
                "translate.camera" to HaloInstrumentAction({
                    onOpen("scan?translate=true&from=${android.net.Uri.encode(from)}&to=${android.net.Uri.encode(to)}")
                }, !busy),
                "translate.type" to HaloInstrumentAction({
                    resetVoice()
                    if (result?.fromFarSide == true || result?.original != input.trim()) {
                        result = null
                        savedId = null
                    }
                    conversation = false
                    faceToFace = false
                }, !busy, selected = !conversation),
                "translate.offline" to HaloInstrumentAction({ packs = true }, !busy),
                "translate.phrasebook" to HaloInstrumentAction(openPhrase, !busy),
            ), primary = if (conversation) "translate.talk" else "translate.type")
            TranslationDirection(from, to, !busy, ::select)
            if (conversation) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(faceToFace, {
                        com.halo.app.ui.components.VoiceFieldCancellation.stop()
                        faceToFace = !faceToFace
                        historyOpen = false
                    }, enabled = !busy, label = { Text(stringResource(R.string.mk13_face_to_face)) })
                    TextButton(onClick = { voiceSettings = true }, enabled = !busy) { Text(uiText("Voice")) }
                    if (faceToFace && turns.isNotEmpty()) TextButton(onClick = { historyOpen = !historyOpen }) {
                        Text(uiText(if (historyOpen) "Hide history" else "History"))
                    }
                }
            }
            if (voiceSettings) AlertDialog(onDismissRequest = { voiceSettings = false }, title = { Text(uiText("Voice")) }, text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                com.halo.app.ui.workspace.HaloWorkspaceToggleRow(
                    title = stringResource(R.string.halo11_translate_spoken_turns), checked = translateSpoken,
                    onCheckedChange = { translateSpoken = it })
                com.halo.app.ui.workspace.HaloWorkspaceToggleRow(
                    title = stringResource(R.string.halo11_translate_say_turns), checked = sayTurns,
                    onCheckedChange = { sayTurns = it })
                if (Graph.powerModeEnabled()) com.halo.app.ui.workspace.HaloWorkspaceToggleRow(
                    title = stringResource(R.string.halo11_translate_cloud_voice), checked = cloudVoice,
                    onCheckedChange = { cloudVoice = it })
                }
            }, confirmButton = { TextButton(onClick = { voiceSettings = false }) { Text(uiText("Done")) } })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (from != to && !faceToFace) {
                    FilledTonalButton(onClick = {
                        focus.clearFocus()
                        com.halo.app.ui.components.VoiceFieldCancellation.stop()
                        quickPhrases = true
                    }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        HaloIcon(R.drawable.halo_ic_phrasebook, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.translate_quick_phrases))
                    }
                }
                Text(stringResource(when {
                    knownInput && !conversation -> R.string.translate_quick_ready
                    checkFailed -> R.string.translate_pack_check_failed
                    installed == true -> R.string.halo11_translate_local
                    installed == false -> R.string.halo11_translate_pack_needed
                    else -> R.string.halo11_translate_checking
                }), style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterVertically))
            }
            if (checkFailed) TextButton({ checked++ }, enabled = !busy) { Text(stringResource(R.string.translate_recheck)) }
            if (conversation && installed == false) TextButton({ packs = true }, enabled = !busy) { Text(stringResource(R.string.halo11_translate_packs)) }
            if (from == to) Text(stringResource(R.string.dailytool_same))
            val ready = !busy && installed == true && from != to
            if (conversation) {
                val near: @Composable () -> Unit = {
                    TranslationSpeaker(
                        language = from, value = input, onChange = { input = it }, busy = busy,
                        canTranslate = ready || (!busy && knownInput), onTranslate = { translate(false) },
                        onSpeech = if (ready && translateSpoken) ({ spoken -> input = spoken; translate(false, spoken) }) else null,
                        received = if (faceToFace) turns.lastOrNull { it.fromFarSide }?.translated else null,
                        compact = faceToFace,
                    )
                }
                val far: @Composable () -> Unit = {
                    TranslationSpeaker(
                        language = to, value = replyInput, onChange = { replyInput = it }, busy = busy,
                        canTranslate = ready || (!busy && knownReply), onTranslate = { translate(true) },
                        onSpeech = if (ready && translateSpoken) ({ spoken -> replyInput = spoken; translate(true, spoken) }) else null,
                        received = if (faceToFace) turns.lastOrNull { !it.fromFarSide }?.translated else null,
                        compact = faceToFace,
                    )
                }
                val privateSpeech = faceToFace || com.halo.app.ui.components.LocalPrivateSpeech.current
                CompositionLocalProvider(com.halo.app.ui.components.LocalPrivateSpeech provides privateSpeech) {
                    if (faceToFace) Column(Modifier.fillMaxWidth().height(384.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f).fillMaxWidth().rotate(180f).clipToBounds().verticalScroll(rememberScrollState())) { far() }
                        Halo13Animation(Halo13Motion.FACE_TO_FACE, Modifier.fillMaxWidth().height(20.dp))
                        Column(Modifier.weight(1f).fillMaxWidth().clipToBounds().verticalScroll(rememberScrollState())) { near() }
                    } else { near(); far() }
                }
            } else {
                TranslationTextEditor(input, from, !busy) {
                    input = it
                    result = null
                    savedId = null
                    error = 0
                }
                val offerPacks = installed == false && !knownInput
                Button({ if (offerPacks) packs = true else translate(false) },
                    enabled = !busy && (offerPacks || knownInput || (ready && translationInputReady(input))),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    HaloIcon(if (offerPacks) R.drawable.halo_ic_download else R.drawable.ic_workspace_translate,
                        null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (offerPacks) R.string.halo11_translate_packs else R.string.halo11_translate_title))
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (latest != null && (!faceToFace || historyOpen)) OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(uiText(scanLanguages.first { it.code == latest.language }.name), style = MaterialTheme.typography.labelLarge)
                    SelectionContainer { Text(latest.translated, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    FlowRow {
                        CopyTranslation(latest.translated, !busy)
                        TextButton({ read(latest) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                            HaloIcon(R.drawable.halo_ic_speaker, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.halo11_translate_listen))
                        }
                        TextButton(openPhrase, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                            HaloIcon(if (keptId == null) R.drawable.ic_halo_action_bookmark else R.drawable.halo_ic_notebook,
                                null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (keptId == null) R.string.halo11_translate_keep else R.string.halo11_translate_saved))
                        }
                        if (!faceToFace) {
                            val source = if (latest.fromFarSide) to else from
                            val pair = stringResource(R.string.translate_quick_pair,
                                uiText(scanLanguages.first { it.code == source }.name),
                                uiText(scanLanguages.first { it.code == latest.language }.name))
                            WorkspaceAskHaloButton(pair, "${latest.original}\n\n${latest.translated}",
                                stringResource(R.string.ask_tool_translation, pair), enabled = !busy,
                                existingId = keptId ?: keptPhrases[latest],
                                origin = ToolNoteOrigin.TRANSLATE,
                                onCreated = { id ->
                                    if (currentResult === latest) savedId = id
                                    keptPhrases[latest] = id
                                }, onOpen = { route ->
                                    readerToken?.let(reader::stopSession)
                                    readerToken = null
                                    onOpen(route)
                                })
                        }
                    }
                    HaloReviewedDeviceText(latest.translated, latest.language, enabled = !busy) { currentResult === latest }
                }
            }
            if (conversation && (!faceToFace || historyOpen)) for (turn in turns.asReversed().filter { it !== latest }) {
                ListItem(headlineContent = { Text(turn.translated) }, supportingContent = { Text(turn.original) },
                    trailingContent = { TextButton({ read(turn) }) { Text(stringResource(R.string.halo11_translate_listen)) } })
            }
        }
    }
    val dismissPanel = { drafts.panel = null }
    when (drafts.panel) {
        TranslationPanel.DOCUMENT -> drafts.document?.let {
            TranslationDocumentReview(it, from, to, forward, owner, installed, busy,
                checkFailed || error == R.string.halo11_translate_pack_failed, { packs = true }, onOpen, dismissPanel)
        }
        TranslationPanel.CARDS -> drafts.cards?.let { TranslationCardReview(it, from, to, owner, onOpen, dismissPanel) }
        TranslationPanel.PICTURES -> drafts.pictures?.let { TranslationCardReview(it, from, to, owner, onOpen, dismissPanel) }
        null -> Unit
    }
    if (packs) AlertDialog(onDismissRequest = { packs = false },
        title = { Text(stringResource(R.string.halo11_translate_packs)) },
        text = { TranslationPackDetails(from, to, missing, checkFailed) },
        confirmButton = { TextButton({
            when {
                checkFailed -> checked++
                installed == true -> packs = false
                installed == false -> {
                    packs = false
                    perform(R.string.halo11_translate_pack_failed) {
                        try { translateScanLines(emptyList(), from, to, download = true) }
                        finally { checked++ }
                    }
                }
            }
        }, enabled = !busy && (installed != null || checkFailed)) {
            Text(stringResource(when {
                checkFailed -> R.string.translate_recheck
                installed == true -> android.R.string.ok
                else -> R.string.halo11_translate_download
            }))
        } },
        dismissButton = { if (installed != true) TextButton({ packs = false }) { Text(stringResource(android.R.string.cancel)) } })
    if (quickPhrases) QuickPhraseSheet(
        from = from, to = to, busy = busy, saved = keptPhrases,
        failedSave = pendingQuickSave.takeIf { error == R.string.halo11_translate_keep_failed },
        onRead = ::read, onKeep = { keep = it },
        onEdit = { turn ->
            val draft = turn.asPhraseDraft(from, conversation)
            if (draft.wouldReplace(input, replyInput)) pendingPhrase = draft else applyPhrase(draft)
        },
        onOpen = { id ->
            quickPhrases = false
            onOpen("notebook/note/${android.net.Uri.encode(id)}")
        },
        onDismiss = { quickPhrases = false },
    )
    pendingPhrase?.let { draft ->
        AlertDialog(onDismissRequest = { pendingPhrase = null },
            title = { Text(stringResource(R.string.translate_phrase_replace)) },
            text = { Text(draft.text, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({ applyPhrase(draft) }, enabled = !busy) { Text(uiText("Replace")) } },
            dismissButton = { TextButton({ pendingPhrase = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
    keep?.let { turn ->
        AlertDialog(onDismissRequest = { keep = null }, title = { Text(stringResource(R.string.halo11_translate_phrasebook)) },
            text = { SelectionContainer {
                Text(stringResource(R.string.halo11_translate_review, turn.original, turn.translated),
                    modifier = Modifier.verticalScroll(rememberScrollState()))
            } },
            confirmButton = { TextButton({
                keep = null
                pendingQuickSave = turn.takeUnless { it === result }
                perform(R.string.halo11_translate_keep_failed) {
                    val authority = requireAdultToolkit(context)
                    val id = Graph.appDatabase.withTransaction {
                        val note = Graph.notebookRepository.createNote(
                            title = turn.original.lineSequence().first().take(100).trimEnd { it.isHighSurrogate() },
                            body = "${turn.original}\n\n${turn.translated}").markToolOrigin(ToolNoteOrigin.TRANSLATE)
                        requireAdultToolkit(context, authority)
                        check(!Graph.haloPause.isPaused())
                        note.id
                    }
                    checkNotNull(owner).verify(context, Graph.haloPause)
                    if (turn === result) savedId = id else keptPhrases[turn] = id
                    pendingQuickSave = null
                }
            }) { Text(stringResource(R.string.halo11_translate_keep)) } },
            dismissButton = { TextButton({ keep = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
}

@Composable
internal fun TranslationTextEditor(input: String, from: String, enabled: Boolean, change: (String) -> Unit) {
    // Keep recovery local to the active editor. Never persist potentially private phrases to saved state.
    var cleared by remember(from) { mutableStateOf<String?>(null) }
    LaunchedEffect(input) { if (input.isNotEmpty()) cleared = null }
    HaloTextField(input, { cleared = null; change(it) }, kind = VoiceFieldKind.TEXT,
        modifier = Modifier.fillMaxWidth(), enabled = enabled, language = from,
        voiceEnabled = false, maxChars = TRANSLATION_INPUT_LIMIT, readText = null,
        isError = input.length > TRANSLATION_INPUT_LIMIT,
        trailingIcon = {
            val previous = cleared
            if (input.isNotEmpty()) IconButton(onClick = { cleared = input; change("") }, enabled = enabled) {
                HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.translate_clear_text))
            } else if (previous != null) IconButton(onClick = { cleared = null; change(previous) }, enabled = enabled) {
                HaloIcon(R.drawable.halo_ic_undo, stringResource(R.string.translate_restore_text))
            }
        },
        supportingText = { TranslationLength(input.length) },
        label = { Text(stringResource(R.string.halo11_translate_input)) }, minLines = 3, maxLines = 7)
}

@Composable
private fun TranslationSpeaker(language: String, value: String, onChange: (String) -> Unit, busy: Boolean,
    canTranslate: Boolean, onTranslate: () -> Unit, onSpeech: ((String) -> Unit)?,
    received: String? = null, compact: Boolean = false) {
    val name = uiText(scanLanguages.first { it.code == language }.name)
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            received?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.titleLarge) } }
            HaloTextField(value, onChange, kind = VoiceFieldKind.TEXT,
                modifier = Modifier.fillMaxWidth(), enabled = !busy, language = language,
                voiceEnabled = canTranslate, maxChars = TRANSLATION_INPUT_LIMIT, readText = null, minLines = if (compact) 1 else 2, maxLines = if (compact) 2 else 5,
                isError = value.length > TRANSLATION_INPUT_LIMIT,
                supportingText = if (value.length > TRANSLATION_INPUT_LIMIT) ({ TranslationLength(value.length) }) else null,
                recognitionLanguage = language,
                onFinalSpeech = onSpeech,
                holdToTalk = onSpeech != null,
                label = { Text(stringResource(R.string.halo11_translate_speaker, name)) })
            if (onSpeech != null) Text(stringResource(R.string.mk13_hold_hint), style = MaterialTheme.typography.bodySmall)
            TextButton(onTranslate, enabled = canTranslate && translationInputReady(value), modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.halo11_translate_title))
            }
        }
    }
}

@Composable
private fun TranslationLength(length: Int) {
    val message = if (length > TRANSLATION_INPUT_LIMIT) stringResource(R.string.translate_too_long, TRANSLATION_INPUT_LIMIT)
    else "$length / $TRANSLATION_INPUT_LIMIT"
    Text(message, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun TranslationPackDetails(from: String, to: String, missing: Set<String>?, failed: Boolean) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (failed) {
            Text(stringResource(R.string.translate_pack_check_failed), color = MaterialTheme.colorScheme.error)
            return@Column
        }
        for (code in setOf(from, to)) {
            Column {
                Text(uiText(scanLanguages.first { it.code == code }.name), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(when {
                    missing == null -> R.string.halo11_translate_checking
                    code in missing -> R.string.translate_pack_missing
                    else -> R.string.translate_pack_ready
                }), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!missing.isNullOrEmpty()) Text(stringResource(R.string.halo11_translate_packs_explain))
    }
}

internal fun swapTranslationDrafts(input: String, reply: String, conversation: Boolean, translated: String?): Pair<String, String> =
    if (conversation) reply to input
    else (translated?.takeIf(::translationInputReady) ?: input) to reply

@Composable
internal fun TranslationDirection(from: String, to: String, enabled: Boolean, select: (String, String) -> Unit) {
    val swap = { select(to, from) }
    val start: @Composable () -> Unit = {
        Column {
            Text(stringResource(R.string.dailytool_from), style = MaterialTheme.typography.labelMedium)
            TranslateLanguageMenu(from, enabled, stringResource(R.string.dailytool_from), to) {
                if (it == to) swap() else select(it, to)
            }
        }
    }
    val end: @Composable () -> Unit = {
        Column {
            Text(stringResource(R.string.dailytool_to), style = MaterialTheme.typography.labelMedium)
            TranslateLanguageMenu(to, enabled, stringResource(R.string.dailytool_to), from) {
                if (it == from) swap() else select(from, it)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth.value / LocalDensity.current.fontScale < 300f
        val middle: @Composable () -> Unit = {
            TextButton(onClick = swap, enabled = enabled && from != to, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (compact) R.string.dailytool_swap else R.string.halo11_translate_swap))
            }
        }
        if (compact) Column { start(); middle(); end() }
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.weight(1f)) { start() }
            middle()
            Box(Modifier.weight(1f), contentAlignment = Alignment.BottomEnd) { end() }
        }
    }
}

@Composable
internal fun CopyTranslation(text: String, enabled: Boolean) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(text) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1900); copied = false } }
    TextButton(onClick = { clipboard.setText(AnnotatedString(text)); copied = true }, enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        HaloIcon(if (copied) R.drawable.halo_ic_check else R.drawable.ic_halo_action_copy, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(if (copied) R.string.dailytool_copied else R.string.dailytool_copy))
    }
}
