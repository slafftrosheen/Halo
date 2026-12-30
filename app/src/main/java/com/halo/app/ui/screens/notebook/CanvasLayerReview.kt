package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.instruments.*

internal val CanvasEditorUiState.layerSelection get() = selectedNodeIds.ifEmpty { setOfNotNull(selectedNodeId) }

internal class CanvasOrderSession(state: CanvasEditorUiState, val ids: Set<String>) {
    val initial = CanvasLayerPlan.start(state.nodes, state.edges, ids)
    var proposal by mutableStateOf(initial)
    var saving by mutableStateOf(false)
    var failed by mutableStateOf(false)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CanvasLayerReview(state: CanvasEditorUiState, model: CanvasEditorViewModel, session: CanvasOrderSession) {
    val plan = session.proposal
    val current = state.layerSelection == session.ids && plan?.current(state.nodes, state.edges) == true
    val ready = current && state.canEditBoard() && state.saveState == CanvasSaveState.SAVED && !session.saving
    EditorReview(stringResource(R.string.editor_layer_order), { model.layerReview.value = null },
        confirm = stringResource(R.string.editor_layer_save), enabled = ready && plan?.changed == true,
        busy = session.saving, onApply = { model.applyLayers(session) }) {
        if (plan == null) {
            Text(stringResource(R.string.editor_layer_type))
            return@EditorReview
        }
        if (!current) {
            Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = {
                model.layerReview.value = null
                model.reviewLayers(state.layerSelection)
            }, enabled = !session.saving && state.canEditBoard() && state.layerSelection.isNotEmpty()) {
                Text(stringResource(R.string.editor_refresh))
            }
            return@EditorReview
        }
        Text(stringResource(R.string.editor_selected_count, plan.selected.size), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.editor_layer_hint), style = MaterialTheme.typography.bodyMedium)
        val moves = remember(plan) { CanvasLayerMove.entries.associateWith { plan.move(it) } }
        if (moves.values.all { it == null })
            Text(stringResource(R.string.editor_layer_fixed), color = MaterialTheme.colorScheme.primary)
        EditorActions {
            moves.forEach { (direction, next) ->
                val label = when (direction) {
                    CanvasLayerMove.FORWARD_ONE -> R.string.editor_layer_raise
                    CanvasLayerMove.BACKWARD_ONE -> R.string.editor_layer_lower
                    CanvasLayerMove.TO_FRONT -> R.string.editor_layer_front
                    CanvasLayerMove.TO_BACK -> R.string.editor_layer_back
                }
                OutlinedButton(onClick = {
                    if (next != null) {
                        session.failed = false
                        session.proposal = next
                    }
                }, enabled = ready && next != null, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(label))
                }
            }
        }
        if (session.failed) Text(stringResource(R.string.editor_layer_failed), color = MaterialTheme.colorScheme.error)
        else if (!ready && !session.saving) Text(stringResource(R.string.editor_need_saved))
        key(plan) {
            EditorCompare {
                val rows = (if (it) plan.after else plan.before).asReversed()
                val target = rows.indexOfFirst { item -> item.id in plan.selected }.coerceAtLeast(0)
                val list = rememberLazyListState(initialFirstVisibleItemIndex = (target - 1).coerceAtLeast(0))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 278.dp), state = list,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(rows, key = { _, node -> node.id }) { index, node ->
                        val active = node.id in plan.selected
                        val label = stringResource(R.string.editor_layer_num, rows.size - index, rows.size)
                        Surface(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                            selected = active
                            stateDescription = label
                        }, shape = MaterialTheme.shapes.medium, color = if (active) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text((rows.size - index).toString(), Modifier.clearAndSetSemantics { },
                                    style = MaterialTheme.typography.labelLarge)
                                if (node.type == CanvasNodeType.SKETCH || node.type == CanvasNodeType.SHAPE)
                                    CanvasPresentedCard(node, state, Modifier.size(36.dp))
                                Column(Modifier.weight(1f)) {
                                    CanvasLayerKind(node, active)
                                    Text(canvasNodeLabel(node), style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (node.id in plan.fixed) Text(uiText("Position locked"), style = MaterialTheme.typography.labelSmall)
                                }
                                if (active) HaloIcon(HaloGlyph.SUCCESS, null, Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
        if (plan.changed) TextButton(onClick = { session.proposal = session.initial; session.failed = false },
            enabled = ready, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.editor_layer_reset))
        }
        Text(stringResource(R.string.editor_layer_band), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.editor_layer_keys), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
