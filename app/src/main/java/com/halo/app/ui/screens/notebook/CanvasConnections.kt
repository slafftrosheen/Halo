package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.CanvasConnectionTarget
import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.notebook.CanvasLinkEdit
import com.halo.app.data.notebook.CanvasEdge
import com.halo.app.data.notebook.connectionLabel
import com.halo.app.data.notebook.structuralLink
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorActions
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip

/** Keep following a connection separate from editing it. The original source opens through its owner. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CanvasConnections(
    state: CanvasEditorUiState,
    selection: CanvasNode,
    locked: Set<String>,
    onFollow: (String) -> Unit,
    onOpen: (String) -> Unit,
    onRemove: (CanvasConnectionTarget) -> Unit,
    onEdit: (CanvasConnectionTarget) -> Unit,
) {
    val links = remember(selection.id, state.nodes, state.edges) {
        val adjacent = state.edges.filter { it.fromNodeId == selection.id || it.toNodeId == selection.id }
        if (adjacent.isEmpty()) emptyList() else {
            val nodes = state.nodes.associateBy(CanvasNode::id)
            adjacent.mapNotNull { edge ->
                val from = nodes[edge.fromNodeId] ?: return@mapNotNull null
                val to = nodes[edge.toNodeId] ?: return@mapNotNull null
                if (from.id == to.id) null else CanvasConnectionTarget(edge, from, to)
            }
        }
    }
    var open by remember(selection.id) { mutableStateOf(false) }
    var pending by remember(selection.id) { mutableStateOf<CanvasConnectionTarget?>(null) }
    val count = stringResource(R.string.canvas_reader_connections, links.size)
    val single = links.singleOrNull()?.other(selection.id)
    val source = when {
        selection.refObjectId != null && !selection.isLinkedPosterFrame -> selection
        single?.refObjectId != null && !single.isLinkedPosterFrame -> single
        else -> null
    }
    val ready = state.canEditBoard() && state.saveState == CanvasSaveState.SAVED
    if (links.isNotEmpty()) EditorStrip(Modifier.padding(horizontal = 10.dp)) {
        if (source != null) FilledTonalButton(onClick = { onOpen(source.id) }, enabled = ready,
            modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.next_action_open_source))
        }
        TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(count) }
    }
    if (!open) return
    val target = pending
    if (target != null) {
        val current = target in links && target.from.id !in locked && target.to.id !in locked
        EditorReview(uiText("Remove connection"), { pending = null }, uiText("Remove"),
            enabled = ready && current,
            onApply = {
                if (ready && current) {
                    pending = null
                    open = false
                    onRemove(target)
                }
            }) {
            Text(stringResource(R.string.editor_connection_keep))
            LinkEndpoint(target.from, R.string.canvas_presentation_linked_from)
            LinkEndpoint(target.to, R.string.canvas_presentation_linked_to)
            target.edge.label?.takeIf(String::isNotBlank)?.let { Text(it) }
            if (target.edge.label == "group") Text(stringResource(R.string.editor_connection_group))
            if (!current) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        }
    } else EditorReview(count, { open = false }) {
        if (links.isEmpty()) Text(stringResource(R.string.editor_changed))
        EditorResultPage(links) { item ->
            val to = item.to.id != selection.id
            val card = if (to) item.to else item.from
            val fixed = item.from.id in locked || item.to.id in locked
            LinkEndpoint(card, if (to) R.string.canvas_presentation_linked_to else R.string.canvas_presentation_linked_from)
            item.edge.label?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            EditorActions {
                FilledTonalButton(onClick = { open = false; onFollow(card.id) }, enabled = ready) {
                    Text(stringResource(R.string.editor_connection_follow))
                }
                if (card.refObjectId != null && !card.isLinkedPosterFrame) OutlinedButton(
                    onClick = { open = false; onOpen(card.id) }, enabled = ready,
                ) { Text(stringResource(R.string.next_action_open_source)) }
                if (!item.edge.label.structuralLink()) TextButton(
                    onClick = { open = false; onEdit(item) }, enabled = ready && !fixed,
                ) { Text(stringResource(R.string.desk_edit_link)) }
                TextButton(onClick = { pending = item }, enabled = ready && !fixed) {
                    Text(uiText("Remove connection"))
                }
            }
            if (fixed) Text(stringResource(R.string.canvas_view_locked_selection), style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
        }
    }
}

@Composable
private fun LinkEndpoint(node: CanvasNode, direction: Int) {
    Text(stringResource(direction, canvasKindName(node.type)), style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary)
    Text(canvasNodeLabel(node), style = MaterialTheme.typography.titleMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun CanvasLineReview(state: CanvasEditorUiState, from: CanvasNode, to: CanvasNode, locked: Set<String>,
    model: CanvasEditorViewModel, existing: CanvasConnectionTarget? = null, close: () -> Unit) {
    // Capture once. A later selection or Room emission must never turn a new link into an edit.
    val first = remember { existing?.from ?: from }
    val last = remember { existing?.to ?: to }
    val target = remember {
        existing ?: state.edges.firstOrNull { it.fromNodeId == first.id && it.toNodeId == last.id }?.let {
            CanvasConnectionTarget(it, first, last)
        }
    }
    var name by remember { mutableStateOf(target?.edge?.label.orEmpty()) }
    var reverse by remember { mutableStateOf(false) }
    val a = if (reverse) last else first
    val b = if (reverse) first else last
    val change = target?.let { CanvasLinkEdit(it, name, reverse) }
    val conflict = state.edges.any { it.fromNodeId == a.id && it.toNodeId == b.id && it.id != target?.edge?.id }
    val current = first == from && last == to && first in state.nodes && last in state.nodes &&
        (target == null || target.edge in state.edges)
    val fixed = a.id in locked || b.id in locked
    val reserved = target?.edge?.label.structuralLink() || runCatching { name.connectionLabel() }.isFailure
    val valid = state.canEditBoard() && current && !fixed && !reserved && !conflict &&
        (change == null || change.proposed(state.nodes, state.edges) != null)
    EditorReview(stringResource(if (target == null) R.string.z6_connect_label_title else R.string.desk_edit_link),
        close, if (target == null) uiText("Connect") else stringResource(R.string.desk_review_apply), enabled = valid,
        onApply = {
            if (valid) {
                close()
                if (change == null) model.addConnection(a, b, name) else model.reviseConnection(change)
            }
        }) {
        LinkEndpoint(a, R.string.canvas_presentation_linked_from)
        OutlinedButton(onClick = { reverse = !reverse }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.desk_reverse))
        }
        LinkEndpoint(b, R.string.canvas_presentation_linked_to)
        HorizontalDivider()
        HaloTextField(name, { name = it.take(100) }, label = { Text(uiText("Connection label (optional)")) },
            singleLine = true, kind = VoiceFieldKind.SHORT, maxChars = 100)
        EditorStrip {
            FilterChip(name.isBlank(), { name = "" }, label = { Text(stringResource(R.string.z6_connect_label_none)) })
            for (key in listOf("part of", "leads to", "inspired by", "needs")) {
                val text = uiText(key)
                FilterChip(name == text, { name = text }, label = { Text(text) })
            }
        }
        val issue = when {
            !current -> R.string.editor_changed
            fixed -> R.string.canvas_view_locked_selection
            conflict -> R.string.desk_link_exists
            reserved -> R.string.desk_link_reserved
            else -> null
        }
        if (issue != null) Text(stringResource(issue), color = MaterialTheme.colorScheme.error)
    }
}
