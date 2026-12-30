package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorCompare
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import kotlin.math.roundToInt

private fun Float.boardNumber() = if (this == toInt().toFloat()) toInt().toString() else toString()
private fun String.boardFloat() = replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() }

@Composable
internal fun CanvasPositionReview(
    node: CanvasNode, state: CanvasEditorUiState, close: () -> Unit, apply: (CanvasGeometry) -> Unit,
) {
    val snapshot = remember(node) { state }
    val fresh = state.nodes == snapshot.nodes && state.edges == snapshot.edges &&
        state.selectedNodeIds == setOf(node.id) && state.nodes.any { it == node }
    var x by remember(node) { mutableStateOf(node.x.boardNumber()) }
    var y by remember(node) { mutableStateOf(node.y.boardNumber()) }
    var width by remember(node) { mutableStateOf(node.width.boardNumber()) }
    var height by remember(node) { mutableStateOf(node.height.boardNumber()) }
    var ratio by remember(node) { mutableStateOf(node.type == CanvasNodeType.SKETCH || node.type == CanvasNodeType.IMAGE) }
    val bounds = if (listOf(x, y, width, height).all { it.boardFloat() != null }) CanvasBox(
        x.boardFloat()!!, y.boardFloat()!!, width.boardFloat()!!, height.boardFloat()!!) else null
    var anchors by remember(node) { mutableStateOf(CanvasAnchors()) }
    val plan = remember(snapshot, bounds, anchors) {
        bounds?.let { canvasGeometry(snapshot.nodes, snapshot.edges, node.id, it, anchors) }
    }
    EditorReview(stringResource(R.string.editor_geometry), close, uiText("Apply"),
        enabled = state.canEditBoard() && fresh && plan != null, onApply = { if (fresh && plan != null) apply(plan) }) {
        Text(canvasNodeLabel(node), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Coordinate(x, "X") { x = it }
            Coordinate(y, "Y") { y = it }
        }
        if (node.supportsBoxResize()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Coordinate(width, stringResource(R.string.editor_width)) { value ->
                    width = value
                    if (ratio) value.boardFloat()?.takeIf { it in 1f..4096f }?.let {
                        height = (it * node.height / node.width).roundToInt().toString()
                    }
                }
                Coordinate(height, stringResource(R.string.editor_height)) { value ->
                    height = value
                    if (ratio) value.boardFloat()?.takeIf { it in 1f..4096f }?.let {
                        width = (it * node.width / node.height).roundToInt().toString()
                    }
                }
            }
        }
        EditorStrip {
            if (node.supportsBoxResize()) FilterChip(ratio, {
                ratio = !ratio
                if (ratio) width.boardFloat()?.takeIf { it in 1f..4096f }?.let {
                    height = (it * node.height / node.width).roundToInt().toString()
                }
            }, label = { Text(stringResource(R.string.editor_aspect)) })
            TextButton(onClick = {
                x = node.x.boardNumber(); y = node.y.boardNumber()
                width = node.width.boardNumber(); height = node.height.boardNumber(); anchors = CanvasAnchors()
            }) { Text(uiText("Reset")) }
        }
        if (node.type.isCanvasContainer() && node.refObjectId == null) {
            Text(stringResource(R.string.editor_anchors), style = MaterialTheme.typography.titleSmall)
            for (horizontal in listOf(true, false)) EditorStrip {
                Text(if (horizontal) "X" else "Y", style = MaterialTheme.typography.labelLarge)
                for (choice in CanvasAnchor.entries) {
                    val label = when (choice) {
                        CanvasAnchor.START -> if (horizontal) R.string.editor_anchor_left else R.string.editor_anchor_top
                        CanvasAnchor.CENTER -> R.string.editor_anchor_center
                        CanvasAnchor.END -> if (horizontal) R.string.editor_anchor_right else R.string.editor_anchor_bottom
                        CanvasAnchor.SCALE -> R.string.editor_anchor_scale
                    }
                    FilterChip(choice == (if (horizontal) anchors.x else anchors.y), {
                        anchors = if (horizontal) anchors.copy(x = choice) else anchors.copy(y = choice)
                    }, label = { Text(stringResource(label)) })
                }
            }
            Text(stringResource(R.string.editor_anchor_hint), style = MaterialTheme.typography.bodySmall)
        }
        when {
            !fresh -> Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
            plan != null -> {
                val before = remember(snapshot) { snapshot.nodes.associate { it.id to it.bounds() } }
                EditorCompare { after ->
                    CanvasPositionPreview(snapshot, after, plan.targets.keys, before, plan.targets, plan.targets.keys)
                }
                Text(stringResource(R.string.editor_cards, plan.targets.size), style = MaterialTheme.typography.labelLarge)
            }
            bounds != node.bounds() -> Text(stringResource(R.string.editor_geometry_invalid), color = MaterialTheme.colorScheme.error)
        }
        if (node.supportsBoxResize()) Text(stringResource(R.string.editor_geometry_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RowScope.Coordinate(value: String, label: String, change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 14 && it.all { c -> c.isDigit() || c in "-., " }) change(it.trim()) },
        Modifier.weight(1f), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (label == "X" || label == "Y") KeyboardType.Text else KeyboardType.Decimal))
}

@Composable
internal fun CanvasArtboards(state: CanvasEditorUiState, close: () -> Unit, add: () -> Unit, print: () -> Unit, open: (String, Boolean) -> Unit) {
    val frames = remember(state.nodes) { state.nodes.filter { it.type == CanvasNodeType.FRAME }.sortedBy { it.zIndex } }
    val colors = MaterialTheme.colorScheme
    EditorReview(stringResource(R.string.editor_artboards), close) {
        if (frames.isEmpty()) Text(stringResource(R.string.editor_no_frames))
        EditorStrip {
            FilledTonalButton(onClick = add, enabled = state.canEditBoard()) { Text(stringResource(R.string.editor_add_frame)) }
            OutlinedButton(onClick = print, enabled = state.canEditBoard() && canvasPrintFrames(state).isNotEmpty()) {
                Text(stringResource(R.string.editor_print))
            }
        }
        for ((i, frame) in frames.withIndex()) key(frame.id) {
            val cards = remember(state.nodes, frame) {
                state.nodes.filter { !it.type.isCanvasContainer() && frame.containsCenter(it) }.sortedBy { it.zIndex }
            }
            Surface(shape = MaterialTheme.shapes.large,
                color = if (state.selectedNodeId == frame.id) colors.secondaryContainer else colors.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Canvas(Modifier.size(84.dp, 66.dp)) {
                            val scale = minOf(size.width / frame.width, size.height / frame.height)
                            val w = frame.width * scale
                            val h = frame.height * scale
                            val left = (size.width - w) / 2f
                            val top = (size.height - h) / 2f
                            drawRect(colors.surface, Offset(left, top), Size(w, h))
                            clipRect(left, top, left + w, top + h) {
                                cards.forEach { card ->
                                    drawRect(if (card.type == CanvasNodeType.IMAGE) colors.tertiary else colors.primary,
                                        Offset(left + (card.x - frame.x) * scale, top + (card.y - frame.y) * scale),
                                        Size(card.width * scale, card.height * scale))
                                }
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text("${i + 1}  " + canvasNodeLabel(frame), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium)
                            Text("${frame.width.boardNumber()} × ${frame.height.boardNumber()}  ·  " +
                                stringResource(R.string.editor_cards, cards.size), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    EditorStrip {
                        TextButton({ open(frame.id, false) }) { Text(stringResource(R.string.editor_focus_selection)) }
                        TextButton({ open(frame.id, true) }) { Text(stringResource(R.string.editor_present_here)) }
                    }
                }
            }
        }
    }
}
