package com.halo.app.ui.workspace

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import android.graphics.RectF
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.language.uiText
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioVectorDialog(
    doc: StudioDocument,
    original: StudioLayer?,
    initialShape: StudioShape,
    onApply: (StudioLayer) -> Unit,
    onDismiss: () -> Unit,
) {
    val layer = remember(original, initialShape) {
        original ?: StudioLayer(name = initialShape.label(),
            kind = StudioLayerKind.RECTANGLE, bounds = StudioRect(200, 200, 600, 600))
    }
    val initial = remember(layer, initialShape) {
        layer.vector ?: StudioVectorGeometry.default(initialShape).let {
            if (original != null && initialShape == StudioShape.ROUNDED_RECT) it.copy(corners = List(4) { 0f }) else it
        }
    }
    var unit by remember(layer) { mutableStateOf(StudioLengthUnit.MM) }
    var vector by remember(layer) { mutableStateOf(initial) }
    val shape = vector.shape
    var failure by remember(layer) { mutableStateOf(false) }
    var geometryTab by remember(layer) { mutableStateOf(true) }
    val axes = remember(doc) { listOf(doc.width, doc.height, doc.width, doc.height) }
    val bounds = remember(layer) { listOf(layer.bounds.x, layer.bounds.y, layer.bounds.width, layer.bounds.height) }
    fun fields(unit: StudioLengthUnit) = bounds.mapIndexed { i, value ->
        java.math.BigDecimal.valueOf(unit.fromPixels(value * axes[i] / 1000.0, doc.dpi))
            .setScale(5, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }
    var position by remember(layer) { mutableStateOf(fields(unit)) }
    fun measure(index: Int) = studioQuantity(position[index], unit.fromPixels(bounds[index] * axes[index] / 1000.0, doc.dpi))
    val width = measure(2)
    val height = measure(3)
    val ratio = if (width != null && height != null && width > 0 && height > 0) (width / height).toFloat() else 1f
    StudioAlertDialog(onDismissRequest = onDismiss, title = {
        Text(uiText(if (original == null) "Vector studio" else "Edit vector shape"), style = MaterialTheme.typography.titleLarge)
    }, text = {
        Column {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(geometryTab, { geometryTab = true }, label = { Text(uiText("Shape")) },
                    modifier = Modifier.heightIn(min = 48.dp))
                FilterChip(!geometryTab, { geometryTab = false }, label = { Text(uiText("Position & size")) },
                    modifier = Modifier.heightIn(min = 48.dp))
            }
            key(geometryTab) {
                Column(Modifier.heightIn(max = 600.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!geometryTab || shape != StudioShape.PATH) StudioVectorPreview(vector, ratio, Color(layer.color), Color(doc.background))
                    if (geometryTab) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            StudioShape.entries.forEach { option ->
                                FilterChip(option == shape, {
                                    if (option != shape) vector = StudioVectorGeometry.default(option)
                                }, label = { Text(uiText(option.label())) }, modifier = Modifier.heightIn(min = 48.dp))
                            }
                        }
                        when (shape) {
                            StudioShape.ROUNDED_RECT, StudioShape.FRAME -> {
                                val labels = listOf("Top left", "Top right", "Bottom right", "Bottom left")
                                vector.corners.forEachIndexed { i, radius ->
                                    Text(uiText(labels[i]) + " · " + (radius * 100).roundToInt().toString() + "%")
                                    Slider(radius, { value -> vector = vector.copy(corners = vector.corners.toMutableList().also { it[i] = value }) },
                                        valueRange = 0f..0.5f)
                                }
                            }
                            StudioShape.POLYGON, StudioShape.STAR -> {
                                Text(uiText("Points") + " · " + vector.sides)
                                Slider(vector.sides.toFloat(), { vector = vector.copy(sides = it.roundToInt()) }, valueRange = 3f..60f, steps = 56)
                                if (shape == StudioShape.STAR) {
                                    Text(uiText("Inner radius"))
                                    Slider(vector.innerRadius, { vector = vector.copy(innerRadius = it) }, valueRange = .05f..1f)
                                }
                            }
                            StudioShape.ARC -> {
                                Text(uiText("Start angle") + " · " + vector.startAngle.roundToInt() + "°")
                                Slider(vector.startAngle, { vector = vector.copy(startAngle = it) }, valueRange = -360f..360f)
                                Text(uiText("Sweep") + " · " + vector.sweep.roundToInt() + "°")
                                Slider(kotlin.math.abs(vector.sweep), { vector = vector.copy(sweep = if (vector.sweep < 0) -it else it) },
                                    valueRange = 1f..360f)
                                FilterChip(vector.sweep < 0, { vector = vector.copy(sweep = -vector.sweep) },
                                    label = { Text(uiText("Counterclockwise")) })
                            }
                            StudioShape.PATH -> {
                                StudioPathControls(vector, ratio.coerceIn(.05f, 20f)) { vector = it }
                                FilterChip(vector.closed, { vector = vector.copy(closed = !vector.closed) },
                                    enabled = vector.additionalContours.isEmpty(),
                                    label = { Text(stringResource(R.string.vec_close_path)) })
                            }
                            else -> Unit
                        }
                        if (vector.outlineOnly) {
                            Text(stringResource(R.string.studio_stroke_width))
                            Slider(vector.stroke, { vector = vector.copy(stroke = it) }, valueRange = .001f..0.5f)
                            FilterChip(vector.dash, { vector = vector.copy(dash = !vector.dash) }, label = { Text(uiText("Dashed")) })
                        }
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            StudioLengthUnit.entries.forEach { option ->
                                FilterChip(option == unit, {
                                    val converted = position.indices.map { index ->
                                        measure(index)?.let { option.fromPixels(unit.toPixels(it, doc.dpi), doc.dpi) }
                                    }
                                    if (converted.all { it != null }) {
                                        unit = option
                                        position = converted.map { value -> java.math.BigDecimal.valueOf(requireNotNull(value))
                                            .setScale(5, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() }
                                        failure = false
                                    } else failure = true
                                }, label = { Text(option.label) }, modifier = Modifier.heightIn(min = 48.dp))
                            }
                        }
                        listOf(R.string.studio_x, R.string.studio_y, R.string.studio_width, R.string.studio_height).forEachIndexed { i, label ->
                            StudioNumberField(stringResource(label), position[i], { value ->
                                position = position.toMutableList().also { it[i] = value }
                                failure = false
                            }, suffix = unit.label)
                        }
                    }
                    if (failure) Text(stringResource(R.string.studio_invalid_fields), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }, confirmButton = {
        TextButton(onClick = {
            runCatching {
                val values = position.indices.map { i ->
                    val raw = requireNotNull(measure(i))
                    (unit.toPixels(raw, doc.dpi) * 1000.0 / axes[i]).roundToInt()
                }
                layer.copy(name = original?.name ?: shape.label(), bounds = StudioRect(values[0], values[1], values[2], values[3]),
                    vector = vector).also(StudioLayer::requireValid)
            }.onSuccess(onApply).onFailure {
                geometryTab = false
                failure = true
            }
        }) { Text(stringResource(R.string.studio_apply)) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.studio_cancel)) } })
}

private fun StudioShape.label() = name.replace('_', ' ').lowercase().replaceFirstChar(Char::uppercase)

@Composable
private fun StudioVectorPreview(vector: StudioVectorGeometry, ratio: Float, ink: Color, paper: Color) {
    val previewPaper = if (paper.alpha == 0f) Color(0xffe4e9f2) else paper
    Surface(color = previewPaper, shape = MaterialTheme.shapes.medium) {
        Canvas(Modifier.fillMaxWidth().height(116.dp)) {
            val padding = 16.dp.toPx()
            val width = minOf(size.width - 2 * padding, (size.height - 2 * padding) * ratio)
            val height = width / ratio
            if (width <= 0 || height <= 0) return@Canvas
            val box = RectF((size.width - width) / 2, (size.height - height) / 2,
                (size.width + width) / 2, (size.height + height) / 2)
            val path = vector.path(box).asComposePath()
            if (vector.outlineOnly) {
                val stroke = (minOf(width, height) * vector.stroke).coerceAtLeast(1f)
                val dash = if (vector.dash) PathEffect.dashPathEffect(floatArrayOf(stroke * 4, stroke * 3)) else null
                drawPath(path, ink, style = Stroke(stroke, pathEffect = dash))
            } else drawPath(path, ink)
        }
    }
}
