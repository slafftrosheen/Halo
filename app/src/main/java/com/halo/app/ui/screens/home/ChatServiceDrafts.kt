package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.nativeactions.NativeActivityRequests
import com.halo.app.nativeactions.stringRes
import com.halo.cognition.language.*

internal val LocalServiceDraft = compositionLocalOf<((String) -> Unit)?> { null }

private val ChatServiceCommand.label: Int get() = when (this) {
    ChatServiceCommand.WALK -> R.string.service_walk
    ChatServiceCommand.DRIVE -> R.string.service_drive
    ChatServiceCommand.TRANSIT -> R.string.service_transit
    ChatServiceCommand.BIKE -> R.string.service_bike
    ChatServiceCommand.GMAIL -> R.string.service_gmail_review
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteModes(mode: ChatServiceCommand, select: (ChatServiceCommand) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ChatServiceCommand.entries.filter { it.mode != null }.forEach { item ->
            FilterChip(mode == item, { select(item) }, { Text(stringResource(item.label)) },
                modifier = Modifier.heightIn(min = 48.dp))
        }
    }
}

/** Input lives only while the editor is visible. The normal composer owns the draft after an explicit tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatServiceDrafts(initialMap: Boolean = false, close: (() -> Unit)? = null, draft: (String) -> Unit) {
    val language = LocalConfiguration.current.locales[0].language
    var mode by remember { mutableStateOf(if (initialMap) ChatServiceCommand.WALK else null) }
    var searching by remember { mutableStateOf(false) }
    val chosen = mode
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(chosen?.mode != null, {
            searching = false
            if (chosen?.mode != null) { if (close == null) mode = null else close() }
            else mode = ChatServiceCommand.WALK
        }, label = { Text(stringResource(R.string.service_routes)) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
        FilterChip(chosen == ChatServiceCommand.GMAIL, {
            searching = false
            if (chosen == ChatServiceCommand.GMAIL) { if (close == null) mode = null else close() }
            else mode = ChatServiceCommand.GMAIL
        }, label = { Text("Gmail") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
    }
    if (!initialMap) {
        FilterChip(searching, { mode = null; searching = !searching }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            leadingIcon = { com.halo.app.ui.icons.HaloIcon(com.halo.app.ui.icons.HaloGlyph.SEARCH, null, Modifier.size(20.dp)) },
            label = { Text(stringResource(R.string.search_service_open)) })
        if (searching) SearchDraftEditor(draft)
    }
    if (chosen == null) return
    val mail = chosen == ChatServiceCommand.GMAIL
    var input by remember(mail) { mutableStateOf("") }
    val prompt = remember(input, chosen, language) { chosen.draft(input, language) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(if (mail) R.string.service_gmail_hint else R.string.service_route_hint),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (mail) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(R.string.service_unread to "in:inbox is:unread", R.string.service_attach to "has:attachment",
                        R.string.service_star to "is:starred").forEach { (title, query) ->
                        FilterChip(input == query, { input = if (input == query) "" else query },
                            label = { Text(stringResource(title)) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
            } else RouteModes(chosen) { mode = it }
            val invalid = input.isNotBlank() && prompt == null
            OutlinedTextField(input, { if (it.length <= 300 && it.none(Char::isISOControl)) input = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true, isError = invalid,
                label = { Text(stringResource(if (mail) R.string.service_query else R.string.service_place)) })
            if (invalid) Text(stringResource(R.string.service_invalid), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
            Button({ if (prompt != null) { focus.clearFocus(); draft(prompt) } },
                Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = prompt != null) {
                Text(stringResource(R.string.service_draft))
            }
            if (close != null) TextButton(close, Modifier.fillMaxWidth()) { Text(uiText("Close")) }
        }
    }
}

@Composable
internal fun ServiceDraftReview(text: String, edit: (String) -> Unit) {
    val intent = remember(text) { NativeCommandParser.match(text).deterministicIntent }
    if (intent is NativeServiceSearchIntent) {
        SearchDraftReview(intent, edit)
        return
    }
    val service = when (intent) {
        is NativeMapDirectionsIntent -> ChatServiceCommand.entries.find { it.mode == intent.mode }
        is NativeGoogleMailIntent -> ChatServiceCommand.GMAIL
        else -> null
    } ?: return
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(stringResource(service.label) + " · " + stringResource(if (service.mode == null)
            R.string.service_gmail_hint else R.string.service_route_hint),
            Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun ChatPinDirections(lat: Float, lon: Float) {
    val draft = LocalServiceDraft.current ?: return
    val language = LocalConfiguration.current.locales[0].language
    var mode by remember(lat, lon) { mutableStateOf<ChatServiceCommand?>(null) }
    val chosen = mode
    if (chosen == null) {
        OutlinedButton({ mode = ChatServiceCommand.WALK }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.service_pin))
        }
    } else {
        RouteModes(chosen) { mode = it }
        // Only numeric coordinates enter the command. Labels are untrusted presentation text.
        val command = remember(lat, lon, chosen, language) { chosen.draft("$lat,$lon", language) }
        Button({ if (command != null) { draft(command); mode = null } }, Modifier.fillMaxWidth(), enabled = command != null) {
            Text(stringResource(R.string.service_draft))
        }
        TextButton({ mode = null }) { Text(uiText("Cancel")) }
    }
}

@Composable
internal fun ChatImportReceipt(target: HomeImportTarget, enabled: Boolean, draft: (String) -> Unit, open: ((String) -> Unit)?) {
    val owner = remember(target) { NativeActivityRequests.ImportOwner(target.conversationId, target.interactionId) }
    val stream = remember(target) { NativeActivityRequests.watchImport(target.requestId, owner) }
    key(target) {
        val state by stream.collectAsStateWithLifecycle(NativeActivityRequests.importStatus(target.requestId, owner))
        val action = ChatPhoneAction.entries.find { it.destination == target.destination }
        val language = LocalConfiguration.current.locales[0].language
        Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (action != null) Text(stringResource(action.title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(state.stringRes), style = MaterialTheme.typography.bodyLarge)
            if (state == NativeImportStatus.SAVED && open != null) {
                FilledTonalButton({ open("notebook") }, enabled = enabled) { Text(uiText("Open Workspace")) }
            } else if (state == NativeImportStatus.CANCELLED || state == NativeImportStatus.FAILED) {
                val retry = remember(action, language) { action?.draft(language) }
                if (retry != null) OutlinedButton({ draft(retry) }, enabled = enabled) {
                    Text(stringResource(R.string.service_retry))
                }
            }
        }
    }
}
