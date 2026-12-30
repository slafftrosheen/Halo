package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.DocumentOperation
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.EditorActions
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import kotlinx.coroutines.CancellationException

internal enum class DraftRoute { BLOCKED, LOCAL, CONFIGURED }

internal suspend fun draftRoute(
    ids: List<String>, permits: suspend (String, Boolean) -> Boolean, cloud: () -> Boolean,
): DraftRoute = try {
    when {
        ids.isEmpty() || !ids.all { permits(it, true) } -> DraftRoute.BLOCKED
        cloud() && ids.all { permits(it, false) } -> DraftRoute.CONFIGURED
        else -> DraftRoute.LOCAL
    }
} catch (cancelled: CancellationException) { throw cancelled }
catch (_: Exception) { DraftRoute.BLOCKED }

@Composable
internal fun CreditLine(credit: EditorDraftCredit) {
    Text(stringResource(if (credit.local) R.string.editor_ai_local_credit else R.string.editor_ai_cloud_credit,
        credit.provider, credit.model), style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DraftPayload(route: DraftRoute?, text: String, localOnly: Boolean, change: (Boolean) -> Unit) {
    if (route == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    if (route == DraftRoute.BLOCKED) {
        Text(stringResource(R.string.editor_ai_permission), color = MaterialTheme.colorScheme.error)
        return
    }
    Text(stringResource(R.string.editor_ai_payload), style = MaterialTheme.typography.labelLarge)
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        key(text) {
            Text(text, Modifier.fillMaxWidth().heightIn(max = 164.dp).verticalScroll(rememberScrollState()).padding(12.dp),
                style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (route == DraftRoute.CONFIGURED) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = localOnly,
            role = Role.Checkbox, onValueChange = change), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Checkbox(localOnly, null)
            Text(stringResource(R.string.editor_ai_restrict), Modifier.weight(1f))
        }
    }
    Text(stringResource(if (route == DraftRoute.LOCAL || localOnly) R.string.editor_ai_prompt_local
        else R.string.editor_ai_prompt_cloud), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteDraftPrompt(
    model: NoteEditorViewModel, state: NoteEditorUiState, close: () -> Unit,
) {
    if (state.proposal != null) {
        LaunchedEffect(model) { close(); model.assistance.visible = true }
        return
    }
    val start = remember(model) { state }
    val selected = start.draftRange() != null
    var operation by rememberSaveable(model.noteId) { mutableStateOf(DocumentOperation.REVIEW) }
    val route by produceState<DraftRoute?>(null, model) { value = model.draftRoute() }
    var local by remember(model) { mutableStateOf(model.assistance.localOnly) }
    val source = remember(start, operation) { NoteDraftSource.capture(start.copy(status = SaveStatus.SAVED), 0L, operation) }
    val unchanged = state.blocks == start.blocks && state.title == start.title && state.pageSettings == start.pageSettings &&
        state.selection == start.selection && (state.revision == start.revision ||
            start.status == SaveStatus.SAVING && state.revision == start.revision + 1)
    val ready = unchanged && state.canReplaceMatches && state.status == SaveStatus.SAVED &&
        source != null && route != null && route != DraftRoute.BLOCKED
    EditorReview(uiText("Ask halo"), close, uiText("Create draft"), enabled = ready,
        onApply = {
            if (ready && model.uiState.value == state) {
                model.assistance.localOnly = local || route != DraftRoute.CONFIGURED
                model.requestAssistance(operation)
                close()
            }
        }) {
        Text(stringResource(if (selected) R.string.editor_ai_note_range else R.string.editor_ai_source_scope),
            style = MaterialTheme.typography.bodyMedium)
        EditorActions {
            DocumentOperation.entries.forEach { action ->
                FilterChip(operation == action, { operation = action },
                    label = { Text(uiText(action.label)) }, enabled = selected || !action.needsPassage)
            }
        }
        when {
            !unchanged -> Text(stringResource(R.string.editor_ai_input_changed), color = MaterialTheme.colorScheme.error)
            state.status == SaveStatus.SAVING -> LinearProgressIndicator(Modifier.fillMaxWidth())
            state.status != SaveStatus.SAVED -> Text(stringResource(R.string.editor_ai_not_ready), color = MaterialTheme.colorScheme.error)
            source == null -> Text(stringResource(R.string.editor_ai_select), color = MaterialTheme.colorScheme.error)
            else -> {
                if (!selected) Text(stringResource(R.string.editor_ai_segment), style = MaterialTheme.typography.bodySmall)
                DraftPayload(route, source.text, local) { local = it }
            }
        }
    }
}

@Composable
internal fun CanvasDraftPrompt(
    model: CanvasEditorViewModel, state: CanvasEditorUiState, close: () -> Unit,
) {
    val original = remember(model) { state }
    val selection = remember(original) { original.selectedNodeIds.ifEmpty { setOfNotNull(original.selectedNodeId) } }
    val all = remember(original) { original.nodes.mapTo(linkedSetOf()) { it.id } }
    var selectedOnly by rememberSaveable(model.canvasId) { mutableStateOf(selection.isNotEmpty()) }
    var action by rememberSaveable(model.canvasId) { mutableStateOf("Review") }
    val rewrite = remember(original) { CanvasDraftInput.create(original, "Rewrite", selection) }
    val input = remember(original, selectedOnly, action) {
        if (action == "Rewrite") rewrite else CanvasDraftInput.create(original, action, if (selectedOnly) selection else all)
    }
    val route = key(input) {
        produceState<DraftRoute?>(null) { value = if (input != null) model.draftRoute(input) else DraftRoute.BLOCKED }.value
    }
    var local by rememberSaveable(model.canvasId) { mutableStateOf(false) }
    val current = input?.current(state) == true
    val enabled = state.canRequestAiDraft() && current && route != null && route != DraftRoute.BLOCKED
    var instructions by model.aiDirection
    EditorReview(uiText("Think with halo"), close, uiText("Create draft"), enabled = enabled, onApply = {
        if (input != null && enabled && input.current(model.uiState.value)) {
            model.requestAi(input, instructions, localOnly = local || route != DraftRoute.CONFIGURED)
            close()
        }
    }) {
        CanvasAiActionPicker(action, { action = it }, rewriteAvailable = rewrite != null)
        if (action != "Rewrite") {
            EditorStrip {
                FilterChip(selectedOnly, { selectedOnly = true }, enabled = selection.isNotEmpty(),
                    label = { Text(stringResource(R.string.editor_ai_scope_set)) })
                FilterChip(!selectedOnly, { selectedOnly = false },
                    label = { Text(stringResource(R.string.editor_ai_scope_board)) })
            }
        }
        if (rewrite == null && (selection.size == 1 || action == "Rewrite")) {
            Text(stringResource(R.string.editor_ai_long_card), style = MaterialTheme.typography.bodySmall)
        }
        when {
            input == null -> Text(stringResource(R.string.editor_ai_empty_scope), color = MaterialTheme.colorScheme.error)
            !current -> Text(stringResource(R.string.editor_ai_reselect), color = MaterialTheme.colorScheme.error)
            else -> {
                Text(stringResource(R.string.editor_ai_count, input.ids.size), style = MaterialTheme.typography.titleSmall)
                if (input.links.isNotEmpty()) Text(stringResource(R.string.editor_ai_link_labels),
                    style = MaterialTheme.typography.bodySmall)
                DraftPayload(route, input.text, local) { local = it }
            }
        }
        HaloTextField(instructions, { if (it.length <= 1_000) instructions = it },
            label = { Text(uiText("Your direction (optional)")) }, minLines = 2,
            maxLines = 5, kind = VoiceFieldKind.TEXT, maxChars = 1_000, modifier = Modifier.fillMaxWidth())
    }
}
