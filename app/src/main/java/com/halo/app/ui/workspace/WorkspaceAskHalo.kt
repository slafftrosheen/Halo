package com.halo.app.ui.workspace

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.withTransaction
import com.halo.app.R
import com.halo.app.data.workspace.WorkspaceDestination
import com.halo.app.data.notebook.WorkspaceSource
import com.halo.app.data.notebook.NotebookNote
import com.halo.app.data.ObjectProvenance
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.screens.home.ComposerDraftState
import com.halo.app.ui.screens.home.ComposerDraftStore
import com.halo.app.ui.toolkit.requireAdultToolkit
import com.halo.runtime.cognition.context.ContextCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Source text never becomes a command. Home gets a question and a separate versioned Workspace reference. */
internal class WorkspaceAskDraft(
    val conversation: String, private val current: ComposerDraftState, private val question: String,
) {
    val append = current.text.isNotEmpty() && current.text != question
    private val prompt = if (append) current.text + "\n\n" + question else question

    fun ready(store: ComposerDraftStore, active: String?): Boolean =
        active == conversation && conversation.isNotBlank() && current.failure == null &&
            question.isNotBlank() && prompt.length <= 100_000 &&
            store.resolveIdentity(conversation, current.revision, current.text) != null

    fun commit(store: ComposerDraftStore, active: String?) {
        check(ready(store, active))
        checkNotNull(store.replaceIfCurrent(conversation, current.revision, current.text, prompt))
    }
}

private class AskSource(val id: String, val version: String)

internal enum class ToolNoteOrigin(val tool: String) {
    CALC("calc"), SCAN("scan"), TRANSLATE("translate"), RECORD("record"), MEASURE("measure");
    fun sourceId(asked: Boolean) = (if (asked) "halo-ask-" else "halo-") + tool
}

/** Only for a newly created note, in the same transaction. Existing document provenance stays intact. */
internal suspend fun NotebookNote.markToolOrigin(origin: ToolNoteOrigin, asked: Boolean = false): NotebookNote {
    Graph.appDatabase.workspaceContextDao().provenance(
        ObjectProvenance(id, origin.sourceId(asked), revision.toString(), "{}"))
    return this
}

internal fun matchesToolSource(
    reviewedText: String, savedText: String, expectedVersion: String?, actualVersion: String,
) = reviewedText.isNotBlank() && reviewedText == savedText &&
    (expectedVersion == null || actualVersion == expectedVersion)

private fun verifyAskAccess(context: Context, family: Long, chat: String) {
    requireAdultToolkit(context, family)
    check(!Graph.haloPause.isPaused() && Graph.conversationStore.activeConversationId() == chat)
    val home = Graph.homeViewModel
    check(!home.conversationChanging.value && !home.textSubmission.value.busy)
    check(home.captureQuestionDraft.value == null && home.savedArticle.value == null && home.visualAttachment.value == null)
    check(Graph.interactionContext.workspaceDraftEnabled(chat))
    check(Graph.interactionContext.owner.current(chat).none { it.category != ContextCategory.RESULT })
}

/** A saved source is reused in place. Never copy past an exclusion or attach a different revision. */
private suspend fun prepareAskSource(
    existingId: String?, title: String, body: String, source: WorkspaceSource, origin: ToolNoteOrigin?,
    expectedVersion: String?, checkSaved: suspend () -> Boolean, verify: () -> Unit,
): AskSource = Graph.appDatabase.withTransaction {
    verify()
    val note = if (existingId == null) {
        Graph.notebookRepository.createNote(body, source, title).also {
            if (origin != null) it.markToolOrigin(origin, asked = true)
        }
    } else {
        check(checkSaved())
        checkNotNull(Graph.notebookRepository.getNote(existingId))
    }
    val item = Graph.workspaceContinuity.describe(note.id)
    check(matchesToolSource(body, note.body, expectedVersion, item.version))
    check(WorkspaceDestination.CHAT in item.destinations)
    verify()
    AskSource(item.objectId, item.version)
}

@Composable
internal fun WorkspaceAskHaloButton(
    title: String, body: String, question: String, enabled: Boolean, existingId: String? = null,
    sourceKind: WorkspaceSource = WorkspaceSource.QUICK_NOTE, verifySource: () -> Boolean = { true },
    origin: ToolNoteOrigin? = null, expectedVersion: String? = null,
    checkSaved: suspend () -> Boolean = { true }, notice: String? = null,
    onCreated: (String) -> Unit = {}, onOpen: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val stillCurrent by rememberUpdatedState(verifySource)
    var review by remember(title, body, existingId, question, expectedVersion) { mutableStateOf(false) }
    var saved by remember(title, body, existingId, expectedVersion) { mutableStateOf<AskSource?>(null) }
    OutlinedButton(onClick = { review = true }, enabled = enabled && body.isNotBlank(),
        modifier = Modifier.heightIn(min = 48.dp)) {
        HaloIcon(HaloGlyph.THINK, null, Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(uiText("Ask Halo"))
    }
    if (!review) return
    val paused by Graph.haloPause.state.collectAsStateWithLifecycle()
    val child by Graph.kidsPreferences.enabled.collectAsStateWithLifecycle()
    val stage by lifecycle.currentStateFlow.collectAsState()
    if (paused.paused || child || !enabled || !stage.isAtLeast(Lifecycle.State.STARTED)) {
        LaunchedEffect(Unit) { review = false }
        return
    }
    val scope = rememberCoroutineScope()
    val privacyRevision = remember { Graph.privacyModes.revision }
    val pauseVersion = remember { paused.version }
    var ticket by remember { mutableStateOf<WorkspaceAskDraft?>(null) }
    var family by remember { mutableLongStateOf(-1L) }
    var failure by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            family = requireAdultToolkit(context)
            Graph.conversationStore.awaitReady()
            val chat = checkNotNull(Graph.conversationStore.activeConversationId())
            if (!Graph.interactionContext.workspaceDraftEnabled(chat)) {
                failure = R.string.ask_tool_disabled
                return@LaunchedEffect
            }
            if (existingId != null && !Graph.interactionContext.permitsWorkspace(existingId, true)) {
                failure = R.string.ask_more_restricted
                return@LaunchedEffect
            }
            if (Graph.interactionContext.owner.current(chat).any { it.category != ContextCategory.RESULT } ||
                Graph.homeViewModel.savedArticle.value != null || Graph.homeViewModel.visualAttachment.value != null) {
                failure = R.string.ask_tool_occupied
                return@LaunchedEffect
            }
            verifyAskAccess(context, family, chat)
            val store = Graph.composerDraftStore
            store.load(chat)
            verifyAskAccess(context, family, chat)
            val draft = WorkspaceAskDraft(chat, checkNotNull(store.current(chat)), question)
            check(draft.ready(store, chat))
            ticket = draft
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failure = R.string.ask_tool_unavailable }
    }
    WorkspaceAskReview(title, body, question, ticket?.append == true, saved != null || existingId != null,
        ready = ticket != null && !busy && failure == 0, busy = busy, failure = failure,
        notice = notice,
        dismiss = { review = false }, confirm = {
            val draft = ticket
            if (draft != null && !busy) {
                busy = true
                scope.launch {
                    try {
                        val chat = draft.conversation
                        val store = Graph.composerDraftStore
                        fun verify() {
                            verifyAskAccess(context, family, chat)
                            check(Graph.privacyModes.revision == privacyRevision && Graph.haloPause.state.value.version == pauseVersion)
                            if (onOpen == null) check(Graph.requestedHaloScreen.value == null)
                            check(stillCurrent())
                            check(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                            check(draft.ready(store, chat))
                        }
                        verify()
                        check(Graph.conversationStore.isConversationAvailable(chat))
                        val source = saved ?: prepareAskSource(existingId, title, body, sourceKind,
                            origin, expectedVersion, checkSaved, ::verify).also {
                            if (existingId == null) saved = it
                        }
                        val route = Graph.workspaceContinuity.route(source.id, source.version, WorkspaceDestination.CHAT)
                        verify()
                        Graph.interactionContext.attachWorkspaceDraft(source.id, source.version, chat) {
                            verify()
                            draft.commit(store, Graph.conversationStore.activeConversationId())
                        }
                        review = false
                        if (existingId == null) onCreated(source.id)
                        if (onOpen != null) onOpen(route) else Graph.requestedHaloScreen.compareAndSet(null, route)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) {
                        failure = if (saved != null && existingId == null) R.string.ask_tool_kept else R.string.ask_tool_unavailable
                    } finally { busy = false }
                }
            }
        })
}

/** Keep individual text layouts bounded, including for a large CSV with one very long line. */
internal fun askPreviewParts(body: String): List<String> = buildList {
    var start = 0
    while (start < body.length) {
        var end = (start + 2000).coerceAtMost(body.length)
        if (end < body.length) {
            val newline = (end - 1 downTo start + 1000).firstOrNull { body[it] == '\n' }
            if (newline != null) end = newline + 1
            else if (body[end - 1].isHighSurrogate()) end--
        }
        add(body.substring(start, end))
        start = end
    }
}

@Composable
internal fun WorkspaceAskReview(
    title: String, body: String, question: String, append: Boolean, saved: Boolean, ready: Boolean,
    busy: Boolean, failure: Int, dismiss: () -> Unit, confirm: () -> Unit,
    notice: String? = null,
) {
    AlertDialog(onDismissRequest = { if (!busy) dismiss() }, title = { Text(uiText("Ask Halo")) }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(if (saved) R.string.ask_tool_use else R.string.ask_tool_keep))
            if (notice != null) Text(notice, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary)
            if (append) Text(stringResource(R.string.ask_tool_append), style = MaterialTheme.typography.bodyMedium)
            if (failure != 0) Text(stringResource(failure), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(question, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            HorizontalDivider()
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (body.length <= 2000) Text(body, style = MaterialTheme.typography.bodyMedium)
            else {
                if (body.length > 8000) Text(stringResource(R.string.ask_more_long),
                    style = MaterialTheme.typography.bodySmall)
                val parts = remember(body) { askPreviewParts(body) }
                LazyColumn(Modifier.fillMaxWidth().height(220.dp)) {
                    items(parts.size) { Text(parts[it], style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }, confirmButton = {
        TextButton(onClick = confirm, enabled = ready && !busy && failure == 0) {
            Text(stringResource(if (saved) R.string.ask_tool_prepare else R.string.ask_tool_save_prepare))
        }
    }, dismissButton = {
        TextButton(onClick = dismiss, enabled = !busy) { Text(stringResource(android.R.string.cancel)) }
    })
}
