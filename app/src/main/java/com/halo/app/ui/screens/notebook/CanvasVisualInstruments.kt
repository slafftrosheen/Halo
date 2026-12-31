package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.data.notebook.CanvasFramePreset
import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.data.notebook.CanvasShapeKind
import com.halo.app.data.notebook.CanvasVisualShape
import com.halo.app.language.uiText
import kotlin.math.roundToInt

@Composable
internal fun CanvasVisualShapeContent(shape: CanvasVisualShape, modifier: Modifier = Modifier, boardWidth: Float? = null) {
    val line = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    Canvas(modifier) {
        val scale = boardWidth?.takeIf { it > 0f }?.let { size.width / it } ?: density
        drawIntoCanvas { drawCanvasShape(it.nativeCanvas, shape, size.width, size.height, scale, line) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CanvasShapeDialog(initial: CanvasVisualShape, editing: Boolean, ready: Boolean,
    onApply: (CanvasVisualShape) -> Unit, onDismiss: () -> Unit) {
    var shape by remember(initial) { mutableStateOf(initial) }
    val fills = listOf(null to "None", 0xFFBDA9F6.toInt() to "Lilac", 0xFF95BEEA.toInt() to "Blue",
        0xFFEDAD87.toInt() to "Apricot", 0xFFECB8CD.toInt() to "Pink", 0xFFE7D0A2.toInt() to "Sand")
    AlertDialog(onDismissRequest = onDismiss, title = { Text(uiText(if (editing) "Shape properties" else "Add shape")) }, text = {
        Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CanvasVisualShapeContent(shape, Modifier.align(Alignment.CenterHorizontally).size(130.dp, 82.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CanvasShapeKind.entries.forEach { kind ->
                    FilterChip(shape.kind == kind, { shape = shape.copy(kind = kind) }, label = { Text(uiText(kind.label)) })
                }
            }
            Text(uiText("Fill"), style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                fills.forEach { (fill, label) -> FilterChip(shape.fill == fill, { shape = shape.copy(fill = fill) }, label = { Text(uiText(label)) }) }
            }
            Text(uiText("Outline: %1\$d", shape.outline))
            Slider(shape.outline.toFloat(), { shape = shape.copy(outline = it.roundToInt()) }, valueRange = 0f..12f, steps = 11)
            if (shape.kind == CanvasShapeKind.RECTANGLE) {
                Text(uiText("Corner: %1\$d", shape.corner))
                Slider(shape.corner.toFloat(), { shape = shape.copy(corner = it.roundToInt()) }, valueRange = 0f..60f)
            }
        }
    }, confirmButton = {
        TextButton(onClick = { onApply(shape) }, enabled = ready && (shape.fill != null || shape.outline > 0)) {
            Text(uiText(if (editing) "Apply" else "Add"))
        }
    }, dismissButton = { TextButton(onDismiss) { Text(uiText("Cancel")) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CanvasFrameDialog(ready: Boolean, onInsert: (String, CanvasFramePreset) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var frame by remember { mutableStateOf(CanvasFramePreset.WIDE) }
    val untitled = uiText("Untitled frame")
    AlertDialog(onDismissRequest = onDismiss, title = { Text(uiText("Add frame")) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it.take(80) }, singleLine = true, label = { Text(uiText("Title")) })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CanvasFramePreset.entries.forEach { preset ->
                    FilterChip(frame == preset, { frame = preset }, label = { Text(uiText(preset.label)) })
                }
            }
        }
    }, confirmButton = {
        TextButton(onClick = { onInsert(name.trim().ifBlank { untitled }, frame) }, enabled = ready) { Text(uiText("Add")) }
    }, dismissButton = { TextButton(onDismiss) { Text(uiText("Cancel")) } })
}

@Composable
internal fun CanvasPresentedCard(card: CanvasNode, state: CanvasEditorUiState, modifier: Modifier) {
    when (card.type) {
        CanvasNodeType.SHAPE -> CanvasVisualShapeContent(CanvasVisualShape.decode(card.text) ?: CanvasVisualShape(), modifier, card.width)
        CanvasNodeType.SKETCH -> CanvasSketchPreview(card.text, modifier)
        else -> {
            val file = card.refObjectId?.let { state.files[it] }
            val image = card.refObjectId?.let { state.images[it] }
            val visual = card.type in setOf(CanvasNodeType.FILE, CanvasNodeType.IMAGE)
            if (visual && image != null) com.halo.app.ui.workspace.WorkspaceAttachmentPreview(image, modifier,
                maxDimension = 384, inspectable = false)
            else if (visual && file != null && file.isCanvasVisualSource() && file.isCanvasPreviewAvailable())
                CanvasAnnotatedFilePreview(file, card.text, modifier, maxDimension = 384)
            else Surface(modifier, shape = MaterialTheme.shapes.small, color = if (card.type == CanvasNodeType.STICKY)
                MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
                Text(card.readableText(), Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
