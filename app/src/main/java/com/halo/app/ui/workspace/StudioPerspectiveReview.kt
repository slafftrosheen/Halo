package com.halo.app.ui.workspace

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.data.workspace.CanvasImageRecipe
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private class CornerProjection(document: StudioDocument, layer: StudioLayer, size: IntSize) {
    private val scale = minOf(size.width / document.width.toFloat(), size.height / document.height.toFloat())
    private val width = document.width * scale
    private val height = document.height * scale
    private val w = width * layer.bounds.width / 1000f
    private val h = height * layer.bounds.height / 1000f
    private val center = Offset((size.width - width + w) / 2f + layer.bounds.x * width / 1000f,
        (size.height - height + h) / 2f + layer.bounds.y * height / 1000f)
    private val c = cos(Math.toRadians(layer.rotation.toDouble())).toFloat()
    private val s = sin(Math.toRadians(layer.rotation.toDouble())).toFloat()
    fun project(p: StudioCorner): Offset {
        val x = (p.x - 500) * w / 1000f
        val y = (p.y - 500) * h / 1000f
        return center + Offset(c * x - s * y, s * x + c * y)
    }
    fun local(p: Offset): StudioCorner {
        val d = p - center
        fun value(t: Float) = (t * 1000 + 500).roundToInt().coerceIn(0, 1000)
        return StudioCorner(value((c * d.x + s * d.y) / w), value((-s * d.x + c * d.y) / h))
    }
}

@Composable
internal fun StackReview.perspective() {
    val initial = layer.perspective ?: StudioQuad.flat
    var corners by remember { mutableStateOf(initial.corners) }
    var selected by remember { mutableIntStateOf(0) }
    var original by remember { mutableStateOf(false) }
    var x by remember { mutableStateOf(corners[0].x.toString()) }
    var y by remember { mutableStateOf(corners[0].y.toString()) }
    val labels = listOf(R.string.desk_left_top, R.string.desk_right_top, R.string.desk_right_bottom, R.string.desk_left_bottom)
    fun choose(i: Int, points: List<StudioCorner>) {
        selected = i
        x = points[i].x.toString()
        y = points[i].y.toString()
    }
    fun editValue(a: String, b: String) {
        x = a; y = b
        val new = runCatching { StudioCorner(a.toInt(), b.toInt()) }.getOrNull() ?: return
        corners = corners.toMutableList().apply { set(selected, new) }
    }
    val valid = x.toIntOrNull()?.let { it in 0..1000 } == true && y.toIntOrNull()?.let { it in 0..1000 } == true
    val quad = remember(corners, valid) { if (valid) runCatching { StudioQuad(corners) }.getOrNull() else null }
    val change = StudioStackEdit.Perspective(layer.id, quad)
    val draft = remember(target, quad) { if (quad == null || layer.editLocked) null else document.apply(change) }
    val shown = if (original) document else draft ?: document
    val source = if (layer.inPicture && layer.clipTo == null) shown else
        shown.isolated(shown.layers.single { it.id == layer.id }.copy(visible = true, opacity = 1000))
    val preview = source.copy(recipe = CanvasImageRecipe(maxEdge = 1024))
    var rendered by remember(preview) { mutableStateOf(false) }
    val canApply = current && !busy && !original && draft != null && draft != document && rendered
    EditorReview(stringResource(R.string.desk_perspective), close, stringResource(R.string.desk_review_apply),
        enabled = canApply, busy = busy, onApply = { if (canApply) commit(change) }) {
        if (!current) Text(stringResource(R.string.zone5_document_changed), color = MaterialTheme.colorScheme.error)
        else {
            EditorStrip {
                FilterChip(!original, { original = false }, label = { Text(stringResource(R.string.desk_after)) })
                FilterChip(original, { original = true }, label = { Text(stringResource(R.string.desk_before)) })
                TextButton(onClick = {
                    corners = StudioQuad.flat.corners
                    choose(selected, corners)
                    original = false
                }) { Text(stringResource(R.string.desk_reset)) }
            }
            Box(Modifier.fillMaxWidth().height(260.dp)) {
                StudioLivePlate(service, preview, Modifier.fillMaxSize().padding(16.dp),
                    onReady = { rendered = it == preview }, onFailure = { rendered = false })
                if (!original) PerspectiveHandles(document, layer, corners, selected,
                    pick = { choose(it, corners) }, move = { i, point ->
                        val next = corners.toMutableList().apply { set(i, point) }
                        corners = next
                        choose(i, next)
                    }, invalid = quad == null)
            }
            Text(stringResource(if (quad != null) R.string.desk_drag_corners else R.string.desk_bad_quad),
                style = MaterialTheme.typography.bodyMedium, color = if (quad == null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            EditorStrip {
                labels.forEachIndexed { index, label ->
                    FilterChip(index == selected, { choose(index, corners); original = false },
                        label = { Text(stringResource(label)) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            PointEntry(x, y, { original = false; editValue(it, y) }, { original = false; editValue(x, it) }, 0..1000)
        }
    }
}

@Composable
private fun PerspectiveHandles(document: StudioDocument, layer: StudioLayer, corners: List<StudioCorner>, selected: Int,
    pick: (Int) -> Unit, move: (Int, StudioCorner) -> Unit, invalid: Boolean) {
    val points by rememberUpdatedState(corners)
    val select by rememberUpdatedState(pick)
    val update by rememberUpdatedState(move)
    val color = if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize().padding(16.dp).pointerInput(layer.id) {
        var index = -1
        detectDragGestures(onDragStart = { touch ->
            val geometry = CornerProjection(document, layer, size)
            index = points.indices.minBy { (geometry.project(points[it]) - touch).getDistance() }
            select(index)
        }, onDragEnd = { index = -1 }, onDragCancel = { index = -1 }) { change, _ ->
            if (index >= 0) {
                change.consume()
                update(index, CornerProjection(document, layer, size).local(change.position))
            }
        }
    }) {
        val geometry = CornerProjection(document, layer, IntSize(size.width.roundToInt(), size.height.roundToInt()))
        val vertices = corners.map { geometry.project(it) }
        val outline = Path().apply {
            moveTo(vertices.first().x, vertices.first().y)
            vertices.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        drawPath(outline, androidx.compose.ui.graphics.Color.White, style = Stroke(3.dp.toPx()))
        drawPath(outline, color, style = Stroke(1.5.dp.toPx()))
        vertices.forEachIndexed { i, p ->
            drawCircle(androidx.compose.ui.graphics.Color.Black.copy(alpha = .7f), 11.dp.toPx(), p)
            drawCircle(androidx.compose.ui.graphics.Color.White, 9.5.dp.toPx(), p)
            drawCircle(color, (if (i == selected) 7.dp else 4.dp).toPx(), p)
        }
    }
}
