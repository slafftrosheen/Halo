package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private fun CanvasVectorKind.title() = when (this) {
    CanvasVectorKind.COMBINE -> R.string.editor_vector_join
    CanvasVectorKind.LETTERING -> R.string.editor_vector_letter
    CanvasVectorKind.DIMENSION -> R.string.editor_vector_dim
    CanvasVectorKind.TRACE -> R.string.editor_vector_trace
    CanvasVectorKind.STROKE -> R.string.editor_vector_paint
}

@Composable
internal fun CanvasVectorReview(
    request: CanvasVectorSource,
    state: CanvasEditorUiState,
    onClose: () -> Unit,
    save: (CanvasVisualShape, (Boolean) -> Unit) -> Unit,
) = key(request) {
    var shape by remember { mutableStateOf(request.shape) }
    var text by remember { mutableStateOf(request.vector.label) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var tolerance by remember { mutableIntStateOf(if (request.vector.kind == CanvasVectorKind.TRACE && !request.editing) 7 else 0) }
    val raw = request.vector.paths
    val simplified by produceState(0 to raw, tolerance) {
        value = if (tolerance == 0) 0 to raw else withContext(Dispatchers.Default) {
            val level = tolerance
            level to raw.map { ensureActive(); tracePath(it, level) }
        }
    }
    val path = requireNotNull(shape.vector)
    val wording = path.kind == CanvasVectorKind.LETTERING || path.kind == CanvasVectorKind.DIMENSION
    val styled = remember(path, text, simplified) {
        path.copy(label = text.ifBlank { path.label }, paths = simplified.second)
    }
    val result = shape.copy(vector = styled)
    val box = request.box
    val visible = remember(styled, box) { styled.drawable(box.width, box.height) }
    val same = state.selectedNodeIds == request.cards.mapTo(hashSetOf()) { it.id } &&
        state.nodes.filter { it.id in state.selectedNodeIds } == request.cards &&
        state.selectedNodeIds.none { it in canvasLockedIds(state.nodes, state.edges) }
    val add = if (request.cards.isEmpty()) uiText("Add") else stringResource(R.string.editor_vector_copy)
    EditorReview(stringResource(path.kind.title()), onClose, if (request.editing) uiText("Apply") else add,
        enabled = state.canEditBoard() && same && visible && (!wording || text.isNotBlank()) && tolerance == simplified.first &&
            (!request.editing || request.shape != result), busy = busy,
        onApply = {
            failed = false
            busy = true
            save(result) { ok ->
                busy = false
                failed = !ok
                if (ok) onClose()
            }
        }) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(166.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.shapes.large).padding(10.dp), contentAlignment = Alignment.Center) {
            val factor = minOf(maxWidth.value / box.width, maxHeight.value / box.height)
            if (visible && (!wording || text.isNotBlank())) {
                CanvasVisualShapeContent(result, Modifier.size((box.width * factor).dp, (box.height * factor).dp), box.width)
            } else if (!visible) Text(stringResource(R.string.editor_vector_empty), color = MaterialTheme.colorScheme.error)
        }
        if (!same || failed) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        if (path.kind == CanvasVectorKind.DIMENSION) Text(stringResource(R.string.editor_vector_units),
            style = MaterialTheme.typography.bodySmall)
        else if (!request.editing && request.cards.isNotEmpty())
            Text(stringResource(R.string.editor_vector_desc), style = MaterialTheme.typography.bodySmall)
        if (wording) OutlinedTextField(text, { input ->
            if (input.length <= 120 && input.none { it.isISOControl() }) text = input
        }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(uiText("Text")) }, isError = text.isBlank(), enabled = !busy)
        if (path.kind == CanvasVectorKind.TRACE) {
            val title = stringResource(R.string.editor_vector_simplify, styled.paths.sumOf { it.size })
            Text(title, style = MaterialTheme.typography.labelLarge)
            Slider(tolerance.toFloat(), { tolerance = it.roundToInt() }, valueRange = 0f..60f, enabled = !busy,
                modifier = Modifier.semantics { contentDescription = title })
        }
        if (!busy) CanvasVectorControls(shape) { shape = it }
    }
}

@Composable
private fun CanvasVectorControls(shape: CanvasVisualShape, onChange: (CanvasVisualShape) -> Unit) {
    val path = requireNotNull(shape.vector)
    fun update(next: CanvasVector) = onChange(shape.copy(vector = next))
    val combined = path.kind == CanvasVectorKind.COMBINE
    val lettering = path.kind == CanvasVectorKind.LETTERING
    if (combined) {
        EditorStrip {
            CanvasPathJoin.entries.forEach { op ->
                FilterChip(path.join == op, { update(path.copy(join = op)) }, label = { Text(stringResource(when (op) {
                    CanvasPathJoin.UNION -> R.string.editor_vector_union
                    CanvasPathJoin.SUBTRACT -> R.string.editor_vector_subtract
                    CanvasPathJoin.INTERSECT -> R.string.editor_vector_intersect
                    CanvasPathJoin.XOR -> R.string.editor_vector_xor
                })) })
            }
        }
        if (path.join == CanvasPathJoin.SUBTRACT)
            FilterChip(path.reverse, { update(path.copy(reverse = !path.reverse)) },
                label = { Text(stringResource(R.string.editor_vector_swap)) })
        CanvasVectorPalette(shape.fill, fill = true) { onChange(shape.copy(fill = it)) }
    } else if (path.kind != CanvasVectorKind.DIMENSION) {
        if (path.form != CanvasPathForm.FREEHAND) {
            EditorStrip {
                listOf(CanvasPathForm.WAVE to R.string.editor_vector_wave, CanvasPathForm.ARC to R.string.editor_vector_arc,
                    CanvasPathForm.CIRCLE to R.string.editor_vector_circle, CanvasPathForm.LINE to R.string.editor_vector_line)
                    .forEach { (form, title) ->
                        FilterChip(path.form == form, { update(path.copy(form = form)) }, label = { Text(stringResource(title)) })
                    }
            }
        }
        if (lettering) {
            EditorStrip {
                FilterChip(path.reverse, { update(path.copy(reverse = !path.reverse)) }, label = { Text(stringResource(R.string.editor_vector_reverse)) })
                if (path.paths.size > 1) path.paths.forEachIndexed { index, points ->
                    if (points.any { it != points.first() }) FilterChip(path.contour == index, { update(path.copy(contour = index)) },
                        label = { Text(stringResource(R.string.editor_vector_contour, index + 1)) })
                }
            }
        } else {
            EditorStrip {
                CanvasPathBrush.entries.forEach { stroke ->
                    FilterChip(path.brush == stroke, { update(path.copy(brush = stroke)) }, label = { Text(stringResource(when (stroke) {
                        CanvasPathBrush.SOLID -> R.string.editor_vector_solid
                        CanvasPathBrush.DASHES -> R.string.editor_vector_dashes
                        CanvasPathBrush.DOTS -> R.string.editor_vector_dots
                    })) })
                }
            }
        }
    }
    if (!lettering) CanvasVectorSlider(stringResource(R.string.editor_vector_thick), path.weight, 1..24) {
        update(path.copy(weight = it))
    }
    if (lettering || path.kind == CanvasVectorKind.DIMENSION)
        CanvasVectorSlider(stringResource(R.string.editor_vector_size), path.letteringSize, 8..80) {
            update(path.copy(letteringSize = it))
        }
    CanvasVectorPalette(path.ink, fill = false) { update(path.copy(ink = requireNotNull(it))) }
}

@Composable
private fun CanvasVectorSlider(title: String, value: Int, range: IntRange, set: (Int) -> Unit) {
    Text("$title · $value", style = MaterialTheme.typography.labelLarge)
    Slider(value.toFloat(), { set(it.roundToInt()) }, valueRange = range.first.toFloat()..range.last.toFloat(),
        modifier = Modifier.semantics { contentDescription = title })
}

@Composable
private fun CanvasVectorPalette(value: Int?, fill: Boolean, set: (Int?) -> Unit) {
    Text(if (fill) uiText("Fill") else stringResource(R.string.editor_vector_color), style = MaterialTheme.typography.labelLarge)
    EditorStrip {
        if (fill) FilterChip(value == null, { set(null) }, label = { Text(uiText("None")) })
        listOf(0xFF3755B4 to "Blue", 0xFFBDA9F6 to "Lilac", 0xFF218067 to "Green", 0xFFB63D53 to "Red",
            0xFFEDAD87 to "Apricot", 0xFF20232D to "Black", 0xFFFFFFFF to "White").forEach { (color, name) ->
            FilterChip(value == color.toInt(), { set(color.toInt()) }, label = { Text(uiText(name)) },
                leadingIcon = { Box(Modifier.size(16.dp).background(Color(color), CircleShape)) })
        }
    }
}
