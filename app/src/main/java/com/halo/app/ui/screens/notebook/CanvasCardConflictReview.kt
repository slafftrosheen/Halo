package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.data.notebook.CanvasCardDecision
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorCompare
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorStrip

@Composable
internal fun CanvasCardConflictReview(model: CanvasEditorViewModel, state: CanvasEditorUiState) {
    val conflict by model.textConflict.collectAsStateWithLifecycle()
    val current = conflict ?: return
    if (state.missing) return
    var show by remember(current) { mutableStateOf(true) }
    var choice by remember(current) { mutableStateOf<CanvasCardDecision?>(null) }
    val valid = current.edit.accepts(current.stored)
    val separate = stringResource(R.string.editor_card_separate)
    val mine = uiText("Keep mine")
    val theirs = if (valid) uiText("Use stored") else uiText("Discard")
    val message = stringResource(if (valid) R.string.editor_card_conflict else R.string.editor_card_gone)
    if (!show) {
        OutlinedButton({ show = true }, Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(min = 48.dp)) {
            Text(stringResource(R.string.editor_compare_versions))
        }
        return
    }
    EditorReview(stringResource(R.string.editor_compare_versions), onClose = { show = false },
        confirm = when (choice) {
            CanvasCardDecision.SEPARATE -> separate
            CanvasCardDecision.LOCAL -> mine
            CanvasCardDecision.STORED -> theirs
            else -> uiText("Apply")
        }, enabled = choice != null, busy = state.applyingHistory,
        onApply = { choice?.let { model.resolveInline(current, it) } }) {
        Text(message, style = MaterialTheme.typography.bodyMedium)
        if (valid) EditorCompare(stringResource(R.string.editor_card_remote),
            stringResource(R.string.editor_card_local)) { local ->
            SelectedTextPreview(if (local) current.edit.after else current.stored?.text.orEmpty(), null)
        } else SelectedTextPreview(current.edit.after, null)
        EditorStrip {
            if (current.edit.after.isNotBlank()) FilterChip(choice == CanvasCardDecision.SEPARATE,
                { choice = CanvasCardDecision.SEPARATE }, enabled = !state.applyingHistory, label = { Text(separate) })
            if (valid) FilterChip(choice == CanvasCardDecision.LOCAL, { choice = CanvasCardDecision.LOCAL },
                enabled = !state.applyingHistory, label = { Text(mine) })
            FilterChip(choice == CanvasCardDecision.STORED, { choice = CanvasCardDecision.STORED },
                enabled = !state.applyingHistory, label = { Text(theirs) })
        }
        choice?.let {
            Text(stringResource(when (it) {
                CanvasCardDecision.SEPARATE -> R.string.editor_card_keep_both
                CanvasCardDecision.LOCAL -> R.string.editor_card_overwrite
                CanvasCardDecision.STORED -> R.string.editor_card_drop
            }))
        }
        state.notice?.let { Text(uiText(it), color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
internal fun CanvasMoveConflictReview(model: CanvasEditorViewModel, state: CanvasEditorUiState) {
    val conflict by model.moveConflict.collectAsStateWithLifecycle()
    val current = conflict ?: return
    if (state.missing) return
    var show by remember(current) { mutableStateOf(true) }
    var chooseMine by remember(current) { mutableStateOf<Boolean?>(if (current.canPlace) null else false) }
    val title = stringResource(R.string.editor_move_review)
    if (!show) {
        OutlinedButton({ show = true }, Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(min = 48.dp)) {
            Text(title)
        }
        return
    }
    val saved = stringResource(R.string.editor_move_saved)
    val mine = stringResource(R.string.editor_move_mine)
    val labels = remember(state.nodes) { state.nodes.associateBy { it.id } }
    EditorReview(title, { show = false }, confirm = when (chooseMine) {
        true -> stringResource(R.string.editor_move_apply)
        false -> stringResource(R.string.editor_move_keep)
        else -> uiText("Apply")
    }, enabled = chooseMine != null, busy = state.applyingHistory,
        onApply = { chooseMine?.let { model.resolveMove(current, it) } }) {
        Text(stringResource(if (current.canPlace) R.string.editor_move_clash else R.string.editor_move_blocked))
        if (current.canPlace) {
            val ids = current.desired.keys
            EditorCompare(saved, mine) { after ->
                CanvasPositionPreview(state, after, ids, current.before, current.desired, ids)
            }
            EditorStrip {
                FilterChip(chooseMine == false, { chooseMine = false }, label = { Text(saved) })
                FilterChip(chooseMine == true, { chooseMine = true }, label = { Text(mine) })
            }
        }
        EditorResultPage(current.desired.keys.toList()) { id ->
            val start = current.before[id]
            val target = current.desired.getValue(id)
            val index = state.nodes.indexOfFirst { it.id == id } + 1
            val label = labels[id]?.let { node ->
                if (node.type == com.halo.app.data.notebook.CanvasNodeType.TEXT ||
                    node.type == com.halo.app.data.notebook.CanvasNodeType.STICKY) node.text.lineSequence().first().take(64) else null
            }
            Text(label?.takeIf { it.isNotBlank() } ?: if (index > 0) "#$index" else stringResource(R.string.editor_not_in_version),
                style = MaterialTheme.typography.labelLarge)
            if (start != null) Text("$saved   x ${start.x}   y ${start.y}", style = MaterialTheme.typography.bodyMedium)
            if (current.canPlace) Text("$mine   x ${target.x}   y ${target.y}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
