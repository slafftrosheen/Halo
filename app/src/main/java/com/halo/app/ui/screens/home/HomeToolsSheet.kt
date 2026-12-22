package com.halo.app.ui.screens.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** A discovery sheet. Only a deliberate Use action can open an editor or prepare intent. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun HomeToolsSheet(snapshot: HomeToolCatalogSnapshot, voiceModeActive: Boolean,
    onRefresh: () -> Unit, resolve: suspend (String) -> HomeToolAction?,
    onAction: (HomeToolAction) -> Unit, onRecovery: (HomeToolRecovery) -> Unit,
    onDismiss: () -> Unit, initialGroup: HomeToolGroup = HomeToolGroup.CREATE, initialEntry: String? = null,
    onDraft: ((String) -> Unit)? = null, localActionsOnly: Boolean = false, suggestedTool: String? = null) {
    var groupName by rememberSaveable(initialGroup, initialEntry) { mutableStateOf(initialGroup.name) }
    var localOnly by rememberSaveable(initialGroup, initialEntry, localActionsOnly) { mutableStateOf(localActionsOnly) }
    var query by remember(initialGroup, initialEntry, localActionsOnly) { mutableStateOf("") }
    var selectedId by rememberSaveable(initialGroup, initialEntry, localActionsOnly) { mutableStateOf(initialEntry) }
    var using by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val group = HomeToolGroup.entries.firstOrNull { it.name == groupName } ?: HomeToolGroup.CREATE
    val selected = snapshot.entries.firstOrNull {
        it.descriptor.id == selectedId && (!localActionsOnly || it.descriptor.examples != null)
    }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentDraft by rememberUpdatedState(onDraft)
    var useJob by remember { mutableStateOf<Job?>(null) }
    fun useTool(prompt: String? = null) {
        if (selected == null || !selected.canUse || using || snapshot.loading) return
        val descriptor = selected.descriptor
        val local = descriptor.action == HomeToolAction.LOCAL_DRAFT
        if (local && (prompt == null || currentDraft == null || descriptor.examples?.accepts(prompt) != true)) {
            failed = true
            return
        }
        val requestedAction = if (descriptor.action == HomeToolAction.VOICE_MODE) {
            if (voiceModeActive) HomeToolAction.END_VOICE else HomeToolAction.START_VOICE
        } else descriptor.action
        failed = false
        using = true
        useJob = scope.launch {
            try {
                val action = resolve(descriptor.id)
                coroutineContext.ensureActive()
                if (action != descriptor.action || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    failed = true
                } else if (local) {
                    currentDraft?.invoke(requireNotNull(prompt)) ?: run { failed = true }
                } else onAction(requestedAction)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
            finally { using = false }
        }
    }
    fun dismiss() {
        useJob?.cancel()
        onDismiss()
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) useJob?.cancel()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); useJob?.cancel() }
    }
    ModalBottomSheet(onDismissRequest = ::dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // A native dialog has its own Compose owner. Preserve the app's enlarged text preference.
        CompositionLocalProvider(LocalDensity provides density) {
        val focus = LocalFocusManager.current
        val listScroll = rememberScrollState()
        BackHandler(enabled = selected != null && !using) { selectedId = null; failed = false }
        Column(Modifier.fillMaxWidth().imePadding().heightIn(max = 680.dp)
            .verticalScroll(if (selected == null) listScroll else rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (localActionsOnly && selected != null) {
                    IconButton(onClick = { selectedId = null; failed = false }, enabled = !using,
                        modifier = Modifier.size(48.dp)) {
                        HaloIcon(R.drawable.halo_ic_back, stringResource(R.string.chat_shortcut_back))
                    }
                }
                val headingId = if (localActionsOnly) selected?.descriptor?.title ?: R.string.local_tools_group
                    else R.string.home_tools_title
                Text(stringResource(headingId), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onRefresh, enabled = !snapshot.loading && !using, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.halo_ic_retry, stringResource(R.string.home_tools_refresh))
                }
                if (localActionsOnly) IconButton(onClick = ::dismiss, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.home_tools_close))
                }
            }
            if (snapshot.loading || using) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (selected == null) {
                OutlinedTextField(query, { query = it.take(80) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(if (localActionsOnly) R.string.chat_shortcut_filter else R.string.local_tools_search)) },
                    leadingIcon = { HaloIcon(HaloGlyph.SEARCH, null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { query = "" }) {
                            HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.local_tools_clear))
                        } }
                    } else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
                val resources = LocalResources.current
                val matches = remember(snapshot.entries, query, group, localOnly, resources, localActionsOnly) {
                    snapshot.entries.mapNotNull { entry ->
                        val descriptor = entry.descriptor
                        if (localActionsOnly && descriptor.examples == null) return@mapNotNull null
                        val inGroup = if (localOnly) descriptor.examples != null else descriptor.group == group
                        if (query.isBlank() && !inGroup) return@mapNotNull null
                        val preview = descriptor.catalogPreview(query) { resources.getString(it) } ?: return@mapNotNull null
                        entry to preview
                    }
                }
                if (!localActionsOnly && query.isBlank()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(selected = localOnly, onClick = { localOnly = true; focus.clearFocus() },
                            leadingIcon = { HaloIcon(HaloGlyph.LOCAL, null, Modifier.size(18.dp)) },
                            label = { Text(stringResource(R.string.local_tools_group)) }, modifier = Modifier.heightIn(min = 48.dp))
                        HomeToolGroup.entries.forEach { item ->
                            FilterChip(selected = !localOnly && item == group,
                                onClick = { localOnly = false; groupName = item.name; focus.clearFocus() },
                                label = { Text(stringResource(item.title)) }, modifier = Modifier.heightIn(min = 48.dp))
                        }
                    }
                    if (localOnly) Text(stringResource(R.string.local_tools_intro),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (snapshot.entries.isEmpty() && !snapshot.loading) Text(stringResource(R.string.home_tools_unavailable))
                else if (query.isNotBlank() && matches.isEmpty() && !snapshot.loading)
                    Text(stringResource(R.string.local_tools_empty))
                Column {
                    val suggested = if (localActionsOnly && query.isBlank()) matches.firstOrNull { (entry, _) ->
                        entry.canUse && suggestedTool in entry.descriptor.toolIds
                    } else null
                    if (suggested != null) {
                        Text(com.halo.app.language.uiText("Suggested for this chat"), Modifier.semantics { heading() })
                        HomeToolRow(suggested.first, suggested.second, compact = true) {
                            focus.clearFocus(); selectedId = suggested.first.descriptor.id; failed = false
                        }
                        HorizontalDivider()
                    }
                    matches.filterNot { it == suggested }.forEach { (entry, preview) ->
                        HomeToolRow(entry, preview, compact = localActionsOnly) {
                            focus.clearFocus()
                            selectedId = entry.descriptor.id; failed = false
                        }
                    }
                }
            } else {
                if (!localActionsOnly) {
                    TextButton(onClick = { selectedId = null; failed = false }, enabled = !using,
                        modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.home_tools_back)) }
                    Text(stringResource(selected.descriptor.title), Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleLarge)
                }
                if (!localActionsOnly || selected.status != HomeToolStatus.READY)
                    Text(stringResource(selected.status.label), style = MaterialTheme.typography.labelLarge)
                Text(stringResource(selected.descriptor.description))
                if (selected.reason != HomeToolReason.READY && selected.reason.text != selected.descriptor.description)
                    Text(stringResource(selected.reason.text), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (selected.descriptor.needsAnswers) snapshot.answerProviderName?.let { provider ->
                    Text(stringResource(if (snapshot.answerOffDevice) R.string.home_tools_remote_route else R.string.home_tools_local_route,
                        provider), style = MaterialTheme.typography.bodySmall)
                }
                if (selected.descriptor.action == HomeToolAction.WEB)
                    Text(stringResource(R.string.home_tools_web_route), style = MaterialTheme.typography.bodySmall)
                if (selected.canUse && selected.descriptor.action == HomeToolAction.LOCAL_DRAFT) {
                    val add = stringResource(R.string.home_read_draft_action)
                    Text(add, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(if (onDraft == null) R.string.local_tools_busy else R.string.local_tools_draft_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    selected.descriptor.examples?.prompts?.forEach { resource ->
                        val prompt = stringResource(resource)
                        OutlinedButton(onClick = { useTool(prompt) }, enabled = !using && !snapshot.loading && onDraft != null,
                            shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(12.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .semantics { onClick(label = add, action = null) }) {
                            Text(prompt, Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            HaloIcon(R.drawable.halo_ic_use_in_chat, null, Modifier.size(20.dp))
                        }
                    }
                } else if (selected.canUse) {
                    Text(stringResource(R.string.home_tools_intent_notice), style = MaterialTheme.typography.bodySmall)
                    Button(enabled = !using && !snapshot.loading, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        onClick = { useTool() }) {
                        Text(stringResource(homeToolActionLabel(selected.descriptor.action, voiceModeActive)))
                    }
                } else if (selected.recovery != HomeToolRecovery.NONE) {
                    OutlinedButton(onClick = { onRecovery(selected.recovery) }, enabled = !using,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.home_tools_setup)) }
                }
                if (failed) Text(stringResource(R.string.home_tools_changed), color = MaterialTheme.colorScheme.error)
            }
            if (!localActionsOnly) TextButton(onClick = ::dismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.home_tools_close))
            }
            Spacer(Modifier.height(12.dp))
        }
        }
    }
}

@Composable
private fun HomeToolRow(entry: HomeToolEntry, preview: Int, compact: Boolean, onSelect: () -> Unit) {
    val examples = entry.descriptor.examples
    val colors = MaterialTheme.colorScheme
    val status = stringResource(entry.status.label)
    val ready = entry.status == HomeToolStatus.READY
    val announce = if (compact && ready) Modifier.semantics { stateDescription = status } else Modifier
    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(role = Role.Button, onClick = onSelect)
        .then(announce).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (examples == null) HaloIcon(entry.descriptor.icon, null, Modifier.size(24.dp), colors.onSurfaceVariant)
        else HaloIcon(examples.icon, null, Modifier.size(24.dp), if (ready) colors.primary else colors.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(entry.descriptor.title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(preview), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (!compact || !ready) Text(status, style = MaterialTheme.typography.labelLarge,
                color = if (ready) colors.primary else colors.onSurfaceVariant)
        }
        HaloIcon(R.drawable.halo_control_chevron_right, null, Modifier.size(18.dp), colors.onSurfaceVariant)
    }
    HorizontalDivider(Modifier.padding(start = 36.dp), color = colors.outlineVariant)
}

internal fun homeToolActionLabel(action: HomeToolAction, voiceModeActive: Boolean): Int = when (action) {
    HomeToolAction.NEW_NOTE -> R.string.home_tools_create_note
    HomeToolAction.ATTACH -> R.string.home_tools_attach
    HomeToolAction.WEB -> R.string.home_tools_open_search
    HomeToolAction.RESEARCH_DRAFT, HomeToolAction.MAPS_DRAFT -> R.string.home_tools_prepare
    HomeToolAction.FILE_TOOLS -> R.string.file52_title
    HomeToolAction.CODING -> R.string.coding_open
    HomeToolAction.STUDIO -> R.string.studio_open
    HomeToolAction.NOTEBOOK -> R.string.home_tools_open_notebook
    HomeToolAction.STUDY -> R.string.home_tools_open_study
    HomeToolAction.CONNECTIONS -> R.string.home_tools_open_connections
    HomeToolAction.TIMER -> R.string.home_tools_timer
    HomeToolAction.OPEN_APP -> R.string.home_tools_app
    HomeToolAction.VOICE_MODE -> if (voiceModeActive) R.string.home_tools_end_voice else R.string.home_tools_start_voice
    HomeToolAction.START_VOICE -> R.string.home_tools_start_voice
    HomeToolAction.END_VOICE -> R.string.home_tools_end_voice
    HomeToolAction.INBOX -> R.string.home_tools_open_inbox
    HomeToolAction.REPEAT_VOICE -> R.string.home_tool_repeat
    HomeToolAction.LOCAL_DRAFT -> R.string.home_read_draft_action
    HomeToolAction.PLANNED -> R.string.home_tools_close
}
