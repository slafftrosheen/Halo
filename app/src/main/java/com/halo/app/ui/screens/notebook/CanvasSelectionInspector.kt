@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorActions
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import kotlin.math.roundToInt

internal enum class CanvasCardAction {
    EDIT, REVIEW_POSTER, IMAGE, PALETTE, PDF, MARK, TRANSCRIPT, OPEN, COMBINE, GROUP, ALIGN, LAYOUT,
    POSITION, TRACE, LETTERING, STROKE, JOIN, DIMENSION, CONNECT, ORDER, DUPLICATE, REMOVE, MORE,
}

@Composable
internal fun canvasNodeLabel(node: CanvasNode): String = when (node.type) {
    CanvasNodeType.SKETCH -> uiText("Sketch")
    CanvasNodeType.INK_SELECTION -> uiText("Ink selection")
    CanvasNodeType.COMMENT -> uiText("Comment")
    CanvasNodeType.SHAPE -> uiText(node.readableText().ifEmpty { "Shape" })
    CanvasNodeType.FRAME -> node.readableText().ifBlank { stringResource(R.string.editor_frame) }
    else -> node.readableText().ifBlank { uiText("Untitled card") }
}.take(120)

@Composable
internal fun CanvasSelectionInspector(
    state: CanvasEditorUiState, target: List<CanvasNode>, locked: Set<String>,
    close: () -> Unit, run: (CanvasCardAction) -> Unit,
) {
    EditorReview(stringResource(R.string.editor_selected_count, target.size), close) {
        CanvasSelectedTools(state, target, locked, run)
    }
}

@Composable
internal fun CanvasSelectedTools(
    state: CanvasEditorUiState, target: List<CanvasNode>, locked: Set<String>, run: (CanvasCardAction) -> Unit,
) {
    val ids = target.mapTo(linkedSetOf()) { it.id }
    val valid = state.selectedNodeIds == ids && state.nodes.filter { it.id in ids } == target
    val enabled = valid && state.canEditBoard()
    val fixed = ids.any { it in locked }
    val one = target.singleOrNull()
    val attached = one?.refObjectId?.let(state.files::get)
    val frame = one?.type == CanvasNodeType.FRAME && one.refObjectId == null
    val visuals = target.filter { card ->
        card.refObjectId?.let { state.files[it]?.isCanvasPhoto() == true ||
            state.images[it]?.type == "IMAGE" || state.references.any { ref -> ref.id.value == it && ref.type == WorkspaceObjectType.NOTE } } == true
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!valid) {
            Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
            return@Column
        }
        if (one != null) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.large) {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (one.type == CanvasNodeType.SKETCH || one.type == CanvasNodeType.SHAPE ||
                        attached?.isCanvasVisualSource() == true && attached.isCanvasPreviewAvailable()) {
                        CanvasPresentedCard(one, state, Modifier.size(88.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(canvasNodeLabel(one), style = MaterialTheme.typography.titleMedium, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text("${one.width.roundToInt()} × ${one.height.roundToInt()}  ·  X ${one.x.roundToInt()}  Y ${one.y.roundToInt()}",
                            style = MaterialTheme.typography.bodySmall)
                        if (fixed) Text(uiText("Position locked"), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        } else {
            EditorStrip {
                target.take(8).forEach { card ->
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Column(Modifier.width(116.dp).padding(8.dp)) {
                            CanvasPresentedCard(card, state, Modifier.fillMaxWidth().height(64.dp))
                            Text(canvasNodeLabel(card), style = MaterialTheme.typography.labelMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (target.size > 8) Text("+${target.size - 8}")
            }
        }
        @Composable fun action(type: CanvasCardAction, label: String, allowed: Boolean = true) {
            FilledTonalButton(onClick = { run(type) }, enabled = enabled && allowed,
                modifier = Modifier.heightIn(min = 48.dp)) { Text(label) }
        }
        if (one != null) {
            EditorActions {
                if (one.canEditListText() || one.type == CanvasNodeType.SKETCH || one.type == CanvasNodeType.SHAPE) {
                    action(CanvasCardAction.EDIT, if (one.type == CanvasNodeType.SKETCH) uiText("Edit sketch") else uiText("Edit"), !fixed)
                }
                if (one.isLinkedPosterFrame) action(CanvasCardAction.REVIEW_POSTER, uiText("Review"))
                if (one.refObjectId != null) action(CanvasCardAction.OPEN, uiText("Open source"))
                if (attached?.isCanvasPhoto() == true) {
                    action(CanvasCardAction.IMAGE, uiText("Image tools"))
                    action(CanvasCardAction.PALETTE, uiText("Extract color palette"))
                }
                if (attached?.mimeType == "application/pdf") action(CanvasCardAction.PDF, uiText("Extract PDF pages"))
                if (attached?.isCanvasVisualSource() == true) action(CanvasCardAction.MARK, uiText("Annotate"))
                if (attached?.mimeType?.startsWith("audio/") == true) action(CanvasCardAction.TRANSCRIPT, uiText("Write transcript"))
            }
        }
        if (one != null && one.vectorPaths().isNotEmpty()) {
            EditorActions {
                if (one.type == CanvasNodeType.SKETCH)
                    action(CanvasCardAction.TRACE, stringResource(R.string.editor_vector_trace), !fixed)
                action(CanvasCardAction.STROKE, stringResource(R.string.editor_vector_paint), !fixed)
                action(CanvasCardAction.LETTERING, stringResource(R.string.editor_vector_letter), !fixed &&
                    CanvasVectorSource.derive(CanvasVectorKind.LETTERING, target) != null)
            }
        }
        if (target.size == 2 && CanvasVectorSource.derive(CanvasVectorKind.COMBINE, target) != null)
            action(CanvasCardAction.JOIN, stringResource(R.string.editor_vector_join), !fixed)
        if (visuals.isNotEmpty() && target.size <= 6) {
            TextButton(onClick = { run(CanvasCardAction.COMBINE) }, enabled = enabled) { Text(uiText("Combine images")) }
        }
        Text(stringResource(R.string.zone5_arrange), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        EditorActions {
            if (frame || ids.size >= 2) {
                action(CanvasCardAction.LAYOUT, if (frame) stringResource(R.string.editor_inside_frame)
                    else stringResource(R.string.canvas_tidy_selection), !fixed)
                action(CanvasCardAction.ALIGN, uiText("Align and distribute"), !fixed)
            }
            if (one != null) action(CanvasCardAction.POSITION, stringResource(R.string.editor_geometry), !fixed)
            if (one != null) action(CanvasCardAction.DIMENSION, stringResource(R.string.editor_vector_dim), !fixed)
            action(CanvasCardAction.GROUP, uiText("Group and lock"))
            action(CanvasCardAction.ORDER, stringResource(R.string.editor_layer_order), !fixed && state.saveState == CanvasSaveState.SAVED)
        }
        EditorActions {
            if (ids.size <= 2 && state.nodes.size > 1) action(CanvasCardAction.CONNECT, uiText("Connect"))
            if (one != null && !one.isLinkedPosterFrame) action(CanvasCardAction.DUPLICATE, uiText("Duplicate"))
            TextButton(onClick = { run(CanvasCardAction.MORE) }, enabled = enabled) { Text(uiText("More tools")) }
        }
        HorizontalDivider()
        TextButton(onClick = { run(CanvasCardAction.REMOVE) }, enabled = enabled && !fixed) {
            Text(uiText("Remove selected cards"), color = if (enabled && !fixed) MaterialTheme.colorScheme.error else LocalContentColor.current)
        }
    }
}
