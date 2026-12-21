package com.halo.app.ui.workspace

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.halo.app.data.studio.StudioCommand
import com.halo.app.data.studio.StudioDocument
import com.halo.app.data.studio.StudioHorizontalAlignment
import com.halo.app.data.studio.StudioLayer
import com.halo.app.data.studio.StudioVerticalAlignment
import com.halo.app.language.uiText
import com.halo.app.R
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioMoveDialog(
    document: StudioDocument,
    layer: StudioLayer,
    valid: Boolean,
    onApply: (StudioCommand.Position) -> Unit,
    onDismiss: () -> Unit,
) {
    val (width, height) = document
    var horizontal by remember(layer) { mutableStateOf<StudioHorizontalAlignment?>(null) }
    var vertical by remember(layer) { mutableStateOf<StudioVerticalAlignment?>(null) }
    var dx by remember(layer) { mutableIntStateOf(0) }
    var dy by remember(layer) { mutableIntStateOf(0) }
    var coordinates by remember(layer) { mutableStateOf(false) }
    val baseX = (layer.bounds.x * width / 1000f).roundToInt().toString()
    val baseY = (layer.bounds.y * height / 1000f).roundToInt().toString()
    var x by remember(layer) { mutableStateOf(baseX) }
    var y by remember(layer) { mutableStateOf(baseY) }
    var snap by remember(layer) { mutableStateOf(false) }
    val alignment = StudioCommand.Position(layer.id, horizontal, vertical, dx, dy)
    val offsetX = studioCoordinateOffset(x, baseX, width, layer.bounds.x, layer.bounds.width, snap)
    val offsetY = studioCoordinateOffset(y, baseY, height, layer.bounds.y, layer.bounds.height, snap)
    val command = if (!coordinates) alignment else if (offsetX != null && offsetY != null)
        StudioCommand.Position(layer.id, offsetX = offsetX, offsetY = offsetY) else null
    fun candidate(position: StudioCommand.Position?) = runCatching { position?.boundsFor(layer.bounds) }.getOrNull()
        ?.takeIf { !document.fixedPoster || it.insidePoster() }
    val proposed = candidate(command)
    val preview = proposed ?: layer.bounds
    val colors = MaterialTheme.colorScheme
    StudioAlertDialog(onDismiss, title = { Text(uiText("Position layer"), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(layer.name, style = MaterialTheme.typography.titleSmall)
                Text(uiText(if (coordinates) "Set the frame’s position in artboard pixels." else
                    "Align the layer’s unrotated frame to the artboard, then nudge it in 1% steps."),
                    style = MaterialTheme.typography.bodySmall)
                Canvas(Modifier.fillMaxWidth().height(104.dp)) {
                    val scale = minOf(size.width / width, size.height / height)
                    val board = Size(width * scale, height * scale)
                    val origin = Offset((size.width - board.width) / 2, (size.height - board.height) / 2)
                    drawRect(colors.surfaceContainerHighest, origin, board)
                    clipRect(origin.x, origin.y, origin.x + board.width, origin.y + board.height) {
                        val topLeft = origin + Offset(preview.x / 1000f * board.width, preview.y / 1000f * board.height)
                        val frame = Size(preview.width / 1000f * board.width, preview.height / 1000f * board.height)
                        drawRect(colors.primary.copy(alpha = .23f), topLeft, frame)
                        drawRect(colors.primary, topLeft, frame, style = Stroke(2.dp.toPx()))
                    }
                    drawRect(colors.outline, origin, board, style = Stroke(1.dp.toPx()))
                }
                Text(uiText("Position X %s%% · Y %s%%", preview.x / 10f, preview.y / 10f),
                    Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { coordinates = !coordinates }) {
                    Text(uiText(if (coordinates) "Use alignment and nudge" else "Enter coordinates"))
                }
                if (coordinates) {
                    StudioNumberField(stringResource(R.string.studio_x), x, { x = it }, "px", valid)
                    StudioNumberField(stringResource(R.string.studio_y), y, { y = it }, "px", valid)
                    FilterChip(snap, { snap = !snap }, label = { Text(uiText("Snap to edges")) }, enabled = valid)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            StudioHorizontalAlignment.LEFT to "Left",
                            StudioHorizontalAlignment.CENTER to "Center horizontally",
                            StudioHorizontalAlignment.RIGHT to "Right",
                        ).forEach { (value, label) ->
                            FilterChip(horizontal == value, { horizontal = value.takeUnless { it == horizontal } },
                                label = { Text(uiText(label)) }, enabled = valid)
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            StudioVerticalAlignment.TOP to "Top",
                            StudioVerticalAlignment.CENTER to "Center vertically",
                            StudioVerticalAlignment.BOTTOM to "Bottom",
                        ).forEach { (value, label) ->
                            FilterChip(vertical == value, { vertical = value.takeUnless { it == vertical } },
                                label = { Text(uiText(label)) }, enabled = valid)
                        }
                    }
                    FlowRow {
                        listOf("Nudge left" to (-10 to 0), "Nudge right" to (10 to 0),
                            "Nudge up" to (0 to -10), "Nudge down" to (0 to 10)).forEach { (label, delta) ->
                            val next = alignment.copy(offsetX = dx + delta.first, offsetY = dy + delta.second)
                            val canNudge = candidate(next) != null ||
                                next == StudioCommand.Position(layer.id)
                            TextButton(onClick = { dx = next.offsetX; dy = next.offsetY }, enabled = valid && canNudge) {
                                Text(uiText(label))
                            }
                        }
                    }
                }
                if (!valid) Text(uiText("The layer changed. Reopen positioning to work from the latest version."),
                    color = colors.error)
                else if (command == null) {
                    Text(uiText("Enter X and Y within the artboard’s position limits."), color = colors.error)
                } else if (command != StudioCommand.Position(layer.id) && proposed == null) {
                    Text(uiText("This frame goes beyond Studio’s position limits."), color = colors.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { command?.let(onApply) }, enabled = valid && proposed != null && proposed != layer.bounds) {
                Text(uiText("Apply position"))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(uiText("Cancel")) } })
}

private fun studioCoordinateOffset(value: String, original: String, dimension: Int, origin: Int, extent: Int, snap: Boolean): Int? {
    val pixels = value.toIntOrNull()?.takeIf { it in -dimension..(dimension * 2) } ?: return null
    val position = if (value == original) origin else (pixels * 1000f / dimension).roundToInt()
    val snapped = if (snap) listOf(0, 1000 - extent).firstOrNull { abs(it - position) <= 15 } ?: position else position
    return snapped.coerceIn(-1000, 2000) - origin
}
