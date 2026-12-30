package com.halo.app.ui.screens.notebook

import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.notebook.CanvasLayerMove
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.instruments.EditorDock
import kotlin.math.roundToInt

@Composable
internal fun CanvasLayers(
    state: CanvasEditorUiState, locked: Set<String>, modifier: Modifier,
    close: () -> Unit, select: (CanvasNode) -> Unit, order: () -> Unit, follow: () -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    val ordered = remember(state.nodes, filter) {
        val query = filter.trim()
        state.nodes.asSequence().filter { query.isEmpty() || it.readableText().contains(query, ignoreCase = true) }
            .sortedWith(canvasPaintOrder(null)).toList().asReversed()
    }
    EditorDock(stringResource(R.string.f13_canvas_layers), close, modifier) {
        if (state.nodes.isEmpty()) Text(stringResource(R.string.f13_canvas_layers_empty), Modifier.padding(16.dp))
        else {
            if (state.nodes.size > 6 || filter.isNotEmpty()) OutlinedTextField(
                value = filter, onValueChange = { filter = it.take(100) },
                label = { Text(stringResource(R.string.editor_canvas_filter)) },
                modifier = Modifier.fillMaxWidth().padding(10.dp), singleLine = true,
                trailingIcon = if (filter.isEmpty()) null else ({
                    IconButton(onClick = { filter = "" }) { HaloIcon(R.drawable.halo_ic_close, uiText("Clear")) }
                }))
            val chosenIds = state.layerSelection
            if (chosenIds.isNotEmpty()) {
                EditorStrip(Modifier.padding(horizontal = 8.dp)) {
                    FilledTonalButton(order, enabled = state.canEditBoard() && state.saveState == CanvasSaveState.SAVED,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.editor_layer_order))
                    }
                    TextButton(follow, enabled = !state.missing) { Text(stringResource(R.string.editor_layer_follow)) }
                }
            } else Text(stringResource(R.string.editor_layer_select_hint),
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
            val list = rememberLazyListState()
            LaunchedEffect(filter, state.selectedNodeId, ordered.map { it.id }) {
                val index = ordered.indexOfFirst { it.id == state.selectedNodeId }
                if (index >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
                else if (index < 0 && ordered.isNotEmpty()) list.scrollToItem(0)
            }
            if (ordered.isEmpty()) Text(stringResource(R.string.editor_canvas_empty_filter), Modifier.padding(16.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list, contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(ordered, key = { it.id }) { node ->
                    val chosen = node.id in chosenIds
                    Surface(onClick = { select(node) }, modifier = Modifier.fillMaxWidth().semantics { selected = chosen },
                        color = if (chosen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.medium) {
                        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (node.type == CanvasNodeType.SKETCH || node.type == CanvasNodeType.SHAPE) {
                                CanvasPresentedCard(node, state, Modifier.size(44.dp))
                            } else if (chosen) HaloIcon(HaloGlyph.SUCCESS, null, Modifier.size(22.dp))
                            else HaloIcon(R.drawable.halo_ic_card, null, Modifier.size(22.dp))
                            Column(Modifier.weight(1f)) {
                                CanvasLayerKind(node, chosen)
                                Text(canvasNodeLabel(node), style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (node.id in locked) Text(uiText("Position locked"), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** An excerpt and its source often share the same title. Keep their roles visible in both views. */
@Composable
internal fun CanvasLayerKind(node: CanvasNode, chosen: Boolean) {
    val kind = if (node.isLinkedPosterFrame) stringResource(R.string.poster_frame_kind) else canvasKindName(node.type)
    Text(kind, style = MaterialTheme.typography.labelSmall,
        color = if (chosen) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun CanvasInspectorPane(
    state: CanvasEditorUiState, locked: Set<String>, modifier: Modifier, close: () -> Unit,
    fit: (() -> Unit)?, act: (List<CanvasNode>, CanvasCardAction) -> Unit,
) {
    val cards = remember(state.nodes, state.selectedNodeIds) { state.nodes.filter { it.id in state.selectedNodeIds } }
    EditorDock(if (cards.isEmpty()) stringResource(R.string.editor_inspect)
        else stringResource(R.string.editor_selected_count, cards.size), close, modifier) {
        key(state.selectedNodeIds) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cards.isEmpty()) Text(stringResource(R.string.editor_canvas_pick_card))
                else {
                    if (fit != null) OutlinedButton(fit, Modifier.fillMaxWidth()) { Text(stringResource(R.string.editor_canvas_recenter)) }
                    CanvasSelectedTools(state, cards, locked) { act(cards, it) }
                }
                HorizontalDivider()
                Text(stringResource(R.string.editor_canvas_keyboard), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun CanvasScaleControl(
    scale: Float, modifier: Modifier, compact: Boolean, zoom: (Float) -> Unit, controls: () -> Unit,
) {
    val percent = (scale * 100).roundToInt()
    val explanation = stringResource(R.string.editor_canvas_open_controls, percent)
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.extraLarge,
        shadowElevation = 2.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!compact) {
                val label = stringResource(R.string.canvas_zoom_out)
                IconButton(onClick = { zoom(.8f) }, enabled = scale > .35f,
                    modifier = Modifier.semantics { contentDescription = label }) {
                    Text("−", style = MaterialTheme.typography.titleLarge)
                }
            }
            TextButton(onClick = controls, modifier = Modifier.heightIn(min = 48.dp)
                .semantics { contentDescription = explanation }) {
                Text("$percent%", style = MaterialTheme.typography.labelLarge)
            }
            if (!compact) {
                val label = stringResource(R.string.canvas_zoom_in)
                IconButton(onClick = { zoom(1.25f) }, enabled = scale < 2.5f,
                    modifier = Modifier.semantics { contentDescription = label }) {
                    Text("+", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

/** Called only when the board surface itself owns focus. Inline editors keep native keyboard editing. */
internal fun CanvasEditorViewModel.boardKey(event: KeyEvent, find: () -> Unit, inspect: () -> Unit): Boolean {
    if (event.action != KeyEvent.ACTION_DOWN || event.isAltPressed || event.isMetaPressed || !event.isCtrlPressed) return false
    val current = uiState.value
    if (!current.canEditBoard() || current.aiDraft != null) return false
    val arrow = event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
    if (!arrow && (event.repeatCount != 0 || event.isShiftPressed && event.keyCode !in
            setOf(KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_PLUS,
                KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.KEYCODE_RIGHT_BRACKET))) return false
    val id = current.selectedNodeId
    when (event.keyCode) {
        KeyEvent.KEYCODE_LEFT_BRACKET -> return moveLayer(if (event.isShiftPressed) CanvasLayerMove.TO_BACK else CanvasLayerMove.BACKWARD_ONE)
        KeyEvent.KEYCODE_RIGHT_BRACKET -> return moveLayer(if (event.isShiftPressed) CanvasLayerMove.TO_FRONT else CanvasLayerMove.FORWARD_ONE)
        KeyEvent.KEYCODE_F -> find()
        KeyEvent.KEYCODE_0 -> fitToContent()
        KeyEvent.KEYCODE_1 -> if (id == null) return false else fitSelection()
        KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS -> scaleAtCenter(1.25f)
        KeyEvent.KEYCODE_MINUS -> scaleAtCenter(.8f)
        KeyEvent.KEYCODE_A -> selectAll()
        KeyEvent.KEYCODE_Z -> if (event.isShiftPressed) {
            if (current.redoAvailable) redo() else return false
        } else if (current.undoAvailable) undo() else return false
        KeyEvent.KEYCODE_Y -> if (current.redoAvailable) redo() else return false
        KeyEvent.KEYCODE_D -> if (current.selectedNodeIds.size == 1 &&
            current.nodes.any { it.id == id && !it.isLinkedPosterFrame }) duplicateSelected() else return false
        KeyEvent.KEYCODE_ENTER -> if (id == null) return false else inspect()
        else -> {
            if (!arrow || id == null || current.movableTargets(id).isEmpty()) return false
            val step = (if (event.isShiftPressed) 10f else 1f) * current.viewportScale
            val dx = when (event.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -step; KeyEvent.KEYCODE_DPAD_RIGHT -> step; else -> 0f }
            moveNode(id, dx, when (event.keyCode) { KeyEvent.KEYCODE_DPAD_UP -> -step; KeyEvent.KEYCODE_DPAD_DOWN -> step; else -> 0f })
        }
    }
    return true
}
