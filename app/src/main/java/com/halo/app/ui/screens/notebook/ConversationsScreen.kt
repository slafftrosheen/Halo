package com.halo.app.ui.screens.notebook

import com.halo.app.ui.presence.BindShellChildPage
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.language.uiText

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.data.PersistedTurn
import com.halo.app.data.RoomConversationStore
import com.halo.app.data.SavedChatDetail
import com.halo.app.data.MAX_SAVED_CHAT_TITLE
import com.halo.app.data.savedChatTitle
import com.halo.app.ui.workspace.HaloWorkspaceCard
import com.halo.app.ui.workspace.HaloWorkspaceHeader

@Composable
fun ConversationsListScreen(
    conversationStore: RoomConversationStore,
    onOpenConversation: (String, String?) -> Unit,
    onBack: () -> Unit,
    captureMutationAuthority: () -> (() -> Boolean)?,
) {
    val snapshot by produceState<Result<List<SavedChatDetail>>?>(null, conversationStore) {
        try {
            conversationStore.observeSavedChatList().collect { value = Result.success(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            value = Result.failure(failure)
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val movedLabel = uiText("Chat moved to Trash")
    val undoneLabel = uiText("Chat restored")
    val failedLabel = uiText("This chat could not be changed. Try again.")
    val undoLabel = uiText("Undo")
    val shellHosted = BindShellChildPage("Saved chats", onBack, sourceIdentity = "${snapshot != null}:$deleting:$query",
        defaultDisabledActionReason = androidx.compose.ui.res.stringResource(com.halo.app.R.string.action_search_empty),
        actions = listOf(ShellPageAction("chats.clear-search", "Clear search", HaloGlyph.SEARCH, query.isNotBlank()) { query = "" }))
    val conversations = remember(snapshot, query) {
        snapshot?.getOrNull().orEmpty()
            .map { (row, turns) ->
                Triple(row.id, row.title, turns.sortedWith(compareBy(PersistedTurn::timestamp, PersistedTurn::id)))
            }
            .sortedByDescending { (_, _, turns) -> turns.lastOrNull()?.timestamp ?: 0L }
            .mapNotNull { chat -> matchSavedChat(chat.second, chat.third, query)?.let { chat to it } }
    }

    Box(Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        if (!shellHosted) HaloWorkspaceHeader(
            title = uiText("Saved chats"),
            subtitle = uiText("Browse and continue earlier conversations"),
            onBack = onBack
        )

        HaloTextField(
            value = query,
            onValueChange = { query = it.take(200) },
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            placeholder = { Text(uiText("Search chats")) }, kind = VoiceFieldKind.SEARCH, maxChars = 200, clearable = true)

        when {
            snapshot == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            snapshot?.isFailure == true -> Text(uiText("Saved chats couldn’t be loaded. Open Saved chats again."),
                Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.error)

            conversations.isEmpty() -> EmptyConversations(hasQuery = query.isNotBlank())

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(conversations, key = { it.first.first }) { (chat, match) ->
                    val (id, savedTitle, turns) = chat
                    ConversationCard(
                        savedTitle = savedTitle,
                        turns = turns,
                        matchingExcerpt = match.excerpt,
                        onOpen = { onOpenConversation(id, match.turnId) },
                        onDelete = { pendingDelete = id }
                    )
                }
            }
        }
    }
    SnackbarHost(hostState = snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    pendingDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { if (!deleting) pendingDelete = null },
            title = { Text(uiText("Delete this chat?")) },
            text = { Text(uiText("The chat moves to Trash. You can restore it from Notebook.")) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = true
                    scope.launch {
                        try {
                            val canChange = checkNotNull(captureMutationAuthority())
                            val moved = conversationStore.trashSavedConversation(id) { check(canChange()) }
                            if (moved) {
                                pendingDelete = null
                                val result = snackbar.showSnackbar(
                                    movedLabel, actionLabel = undoLabel,
                                    withDismissAction = true, duration = SnackbarDuration.Long
                                )
                                if (result == SnackbarResult.ActionPerformed) {
                                    if (conversationStore.restoreSavedConversation(id) { check(canChange()) }) {
                                        snackbar.showSnackbar(undoneLabel, duration = SnackbarDuration.Short)
                                    } else {
                                        snackbar.showSnackbar(failedLabel, duration = SnackbarDuration.Long)
                                    }
                                }
                            } else {
                                pendingDelete = null
                                snackbar.showSnackbar(failedLabel, duration = SnackbarDuration.Long)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            pendingDelete = null
                            snackbar.showSnackbar(failedLabel, duration = SnackbarDuration.Long)
                        } finally {
                            deleting = false
                        }
                    }
                }, enabled = !deleting, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(uiText("Delete"))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }, enabled = !deleting,
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(uiText("Cancel"))
                }
            }
        )
    }
    }
}

@Composable
private fun EmptyConversations(hasQuery: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = if (hasQuery) Icons.Rounded.Search else Icons.Rounded.Forum,
            contentDescription = null,
            modifier = Modifier.size(44.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = uiText(if (hasQuery) "No matching chats" else "No saved chats yet"),
            modifier = Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = uiText(if (hasQuery) "Try a different word or phrase." else "Chats you start with Halo will appear here."),
            modifier = Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ConversationCard(savedTitle: String, turns: List<PersistedTurn>,
    matchingExcerpt: String?, onOpen: () -> Unit, onDelete: () -> Unit) {
    val firstTurn = turns.firstOrNull()
    val lastTurn = turns.lastOrNull()
    val title = savedTitle.takeIf(String::isNotBlank)
        ?: firstTurn?.userText?.trim()?.take(80)?.ifBlank { null }
        ?: "Conversation"
    val timestamp = lastTurn?.timestamp?.let {
        DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    }

    Surface(
        onClick = onOpen,
        shape = com.halo.app.ui.design.HaloShapes.card,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = com.halo.app.ui.design.HaloShapes.control,
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Icon(
                    imageVector = Icons.Rounded.Forum,
                    contentDescription = null,
                    modifier = Modifier.padding(9.dp).size(22.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                (matchingExcerpt ?: lastTurn?.assistantText?.takeIf { it.isNotBlank() }
                    ?: lastTurn?.userText?.takeIf { it.isNotBlank() })?.let { preview ->
                    Text(
                        text = preview,
                        modifier = Modifier.padding(top = 3.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = listOfNotNull(
                        if (matchingExcerpt != null) uiText("Matching message") else uiText("Exchanges · %d", turns.size),
                        timestamp
                    ).joinToString(" · "),
                    modifier = Modifier.padding(top = 7.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(uiText("Delete"))
            }
        }
    }
}

@Composable
fun ConversationDetailScreen(
    conversationId: String,
    savedTitle: String?,
    turns: List<PersistedTurn>,
    onContinue: () -> Unit,
    onBack: () -> Unit,
    matchedTurnId: String? = null,
    continuing: Boolean = false,
    renameAvailable: Boolean = true,
    onRename: (suspend (expectedTitle: String, newTitle: String) -> Unit)? = null,
) {
    val orderedTurns = remember(conversationId, turns) {
        turns.sortedWith(compareBy(PersistedTurn::timestamp, PersistedTurn::id))
    }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var openedMatch by rememberSaveable(conversationId, matchedTurnId) { mutableStateOf(false) }
    val matchIndex = remember(orderedTurns, matchedTurnId) { orderedTurns.indexOfFirst { it.id == matchedTurnId } }
    LaunchedEffect(matchIndex) {
        if (!openedMatch && matchIndex >= 0) {
            list.scrollToItem(matchIndex)
            openedMatch = true
        }
    }
    val title = savedTitle?.takeIf { it.isNotBlank() && (it != "New conversation" || orderedTurns.isNotEmpty()) }
        ?: orderedTurns.firstOrNull()?.userText?.trim()?.take(60)?.ifBlank { null }
        ?: uiText("Saved chat")
    var renameSource by rememberSaveable(conversationId) { mutableStateOf<String?>(null) }
    var renameDraft by rememberSaveable(conversationId) { mutableStateOf("") }
    var renaming by remember(conversationId) { mutableStateOf(false) }
    var renameFailed by remember(conversationId) { mutableStateOf(false) }
    val canContinue = orderedTurns.isNotEmpty() && !continuing && !renaming
    val canRename = renameAvailable && onRename != null && savedTitle != null && canContinue
    LaunchedEffect(renameAvailable) {
        if (!renameAvailable) renameSource = null
    }
    val launchRename = {
        if (canRename) {
            renameSource = savedTitle
            renameDraft = title.take(MAX_SAVED_CHAT_TITLE)
            renameFailed = false
        }
    }
    val shellHosted = BindShellChildPage(title, onBack, objectId = conversationId, titleIsSource = true,
        sourceIdentity = "$conversationId:${orderedTurns.lastOrNull()?.id}:${orderedTurns.size}",
        defaultDisabledActionReason = androidx.compose.ui.res.stringResource(com.halo.app.R.string.action_no_messages),
        actions = buildList {
            add(ShellPageAction("chat.continue", "Continue", HaloGlyph.CONVERSATION, canContinue, onContinue))
            if (onRename != null) add(ShellPageAction("chat.rename", "Rename chat", HaloGlyph.NOTE, canRename, launchRename))
        })

    val expectedTitle = renameSource
    if (renameAvailable && expectedTitle != null && onRename != null) {
        val validatedTitle = savedChatTitle(renameDraft)
        val dismiss = { if (!renaming) renameSource = null }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(uiText("Rename chat")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HaloTextField(renameDraft, { renameDraft = it }, VoiceFieldKind.SHORT,
                        modifier = Modifier.fillMaxWidth(), enabled = !renaming, label = { Text(uiText("Chat name")) },
                        maxChars = MAX_SAVED_CHAT_TITLE)
                    if (renameFailed) Text(uiText("This chat changed or couldn’t be renamed. Reopen Rename and try again."),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val newTitle = validatedTitle ?: return@TextButton
                        if (renaming || renameFailed) return@TextButton
                        renaming = true
                        scope.launch {
                            try {
                                onRename(expectedTitle, newTitle)
                                renameSource = null
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                renameFailed = true
                            } finally {
                                renaming = false
                            }
                        }
                    },
                    enabled = canRename && validatedTitle != null && validatedTitle != expectedTitle && !renameFailed,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(uiText(if (renaming) "Saving…" else "Save")) }
            },
            dismissButton = {
                TextButton(onClick = dismiss, enabled = !renaming, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(uiText("Cancel"))
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        if (!shellHosted) HaloWorkspaceHeader(
            title = title,
            subtitle = uiText("Messages: %1\$d", orderedTurns.size),
            onBack = onBack,
            trailing = {
                TextButton(onClick = onContinue, enabled = canContinue) { Text(uiText("Continue")) }
            }
        )
        if (!shellHosted && onRename != null) TextButton(onClick = launchRename, enabled = canRename,
            modifier = Modifier.heightIn(min = 48.dp)) {
            Text(uiText("Rename chat"))
        }

        if (orderedTurns.isEmpty()) {
            HaloWorkspaceCard(modifier = Modifier.padding(top = 20.dp)) {
                Text(uiText("This chat is empty"), style = MaterialTheme.typography.titleMedium)
                Text(
                    uiText("There are no saved messages to display."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            if (orderedTurns.size > 1) Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { scope.launch { list.scrollToItem(matchIndex.coerceAtLeast(0)) } }) {
                    Text(uiText(if (matchIndex >= 0) "Go to match" else "First exchange"))
                }
                TextButton(onClick = { scope.launch { list.scrollToItem(orderedTurns.lastIndex) } }) {
                    Text(uiText("Latest exchange"))
                }
            }
            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(orderedTurns, key = { it.id }) { turn ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        // NB08: persisted turns may be incomplete (cancelled /
                        // interrupted), so never render an empty speech bubble.
                        if (turn.userText.isNotBlank()) MessageBubble(
                            text = turn.userText,
                            fromUser = true,
                            modifier = Modifier.align(Alignment.End)
                        )
                        if (turn.assistantText.isNotBlank()) {
                            MessageBubble(
                                text = turn.assistantText,
                                fromUser = false,
                                modifier = Modifier.align(Alignment.Start)
                            )
                            // User-initiated playback uses the shared read-aloud
                            // route and cloud-voice consent, not automatic TTS.
                            com.halo.app.ui.components.HaloReadAloud(
                                turn.assistantText, label = uiText("Read aloud"), compact = true,
                                category = com.halo.sdk.provider.RemoteDataCategory.CONVERSATION)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(text: String, fromUser: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = com.halo.app.ui.design.HaloShapes.control,
        color = if (fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxWidth(0.88f).widthIn(max = 560.dp)
    ) {
        SelectionContainer(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
            if (fromUser) Text(text, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer)
            else com.halo.app.ui.glass.components.HaloMarkdownText(text, textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                allowWebContent = true)
        }
    }
}
