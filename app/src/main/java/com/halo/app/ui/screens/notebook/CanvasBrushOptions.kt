package com.halo.app.ui.screens.notebook

import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.InkBrushPresets
import com.halo.app.data.workspace.InkBrushPreset
import com.halo.app.data.workspace.drawStyledInk
import com.halo.app.language.uiText
import com.halo.app.ui.workspace.StudioColourWheel
import com.halo.app.ui.workspace.StudioAlertDialog
import com.halo.sdk.runtime.ink.InkBrushStyle
import com.halo.sdk.runtime.ink.InkPoint
import com.halo.sdk.runtime.ink.InkStroke
import com.halo.sdk.runtime.ink.InkTool
import kotlin.math.roundToInt

@Composable
internal fun CanvasBrushOptions(initialColor: Int, onChange: (InkBrushStyle?) -> Unit) {
    val brushes = remember { InkBrushPresets.drawingBrushes() }
    var id by rememberSaveable { mutableStateOf<String?>(null) }
    var showAll by remember { mutableStateOf(false) }
    var tune by remember { mutableStateOf(false) }
    var chooseColor by remember { mutableStateOf(false) }
    var color by rememberSaveable(initialColor) { mutableIntStateOf(initialColor) }
    var size by rememberSaveable { mutableIntStateOf(6000) }
    var flow by rememberSaveable { mutableIntStateOf(1000) }
    var recent by remember { mutableStateOf(emptyList<Int>()) }
    val preset = brushes.firstOrNull { it.id == id }
    val style = preset?.style(color, size, flow)
    SideEffect { onChange(style) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledTonalButton(onClick = { showAll = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.draw_brushes))
        }
        val favourites = remember(brushes) {
            listOf("sketch.hb-pencil", "ink.brush-pen", "paint.watercolour-wash", "marker.felt-marker",
                "air-texture.crayon-kids").mapNotNull { key -> brushes.firstOrNull { it.id == key } }
        }
        (listOfNotNull(preset) + favourites).distinctBy { it.id }.forEach {
            FilterChip(selected = it == preset, onClick = { id = it.id }, modifier = Modifier.heightIn(min = 48.dp),
                label = { Text(uiText(it.name)) })
        }
    }
    if (showAll) BrushLibrary(brushes, preset, onPick = {
        id = it?.id
        showAll = false
        if (it == null) tune = false
    }, onDismiss = { showAll = false })
    if (preset != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { tune = !tune }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.draw_brush_editor))
            }
            TextButton(onClick = { chooseColor = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(Modifier.size(14.dp), shape = MaterialTheme.shapes.extraSmall, color = Color(color),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {}
                    Text(uiText("Colour"))
                }
            }
        }
        if (tune) {
            Text(stringResource(R.string.draw_size))
            Slider(value = size.toFloat(), onValueChange = { size = it.roundToInt() }, valueRange = 1200f..80000f)
            Text(stringResource(R.string.draw_flow))
            Slider(value = flow.toFloat(), onValueChange = { flow = it.roundToInt() }, valueRange = 1f..1000f)
        }
        if (chooseColor) StudioColourWheel(color, recent.joinToString(","), onUse = {
            recent = (listOf(it) + recent).distinct().take(8)
            color = it
            chooseColor = false
        }, onDismiss = { chooseColor = false })
    }
}

@Composable
private fun BrushLibrary(brushes: List<InkBrushPreset>, current: InkBrushPreset?,
    onPick: (InkBrushPreset?) -> Unit, onDismiss: () -> Unit) {
    val families = remember(brushes) { brushes.groupBy { it.family } }
    var family by remember { mutableStateOf(current?.family ?: families.keys.firstOrNull()) }
    StudioAlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.draw_brushes),
        style = MaterialTheme.typography.titleLarge) }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                families.keys.forEach { choice ->
                    FilterChip(choice == family, { family = choice }, modifier = Modifier.heightIn(min = 48.dp),
                        label = { Text(uiText(choice.replace('-', ' ').replaceFirstChar(Char::uppercase))) })
                }
            }
            key(family) {
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(families[family].orEmpty(), key = { it.id }) { brush ->
                        val tone = if (brush == current) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainer
                        Card(onClick = { onPick(brush) }, colors = CardDefaults.cardColors(containerColor = tone)) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(uiText(brush.name), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                BrushSwatch(brush)
                            }
                        }
                    }
                }
            }
        }
    }, confirmButton = {}, dismissButton = {
        TextButton(onClick = { onPick(null) }) { Text(stringResource(R.string.ink_draw)) }
    })
}

@Composable
private fun BrushSwatch(brush: InkBrushPreset) {
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    val stroke = remember(brush, color) {
        InkStroke(InkTool.STYLUS, listOf(InkPoint(120, 750, pressure = 180), InkPoint(330, 370, 45, 560),
            InkPoint(600, 470, 90, 950), InkPoint(845, 580, 150, 300)),
            brush = brush.style(color, 125000, 1000))
    }
    Canvas(Modifier.width(86.dp).height(38.dp)) {
        drawIntoCanvas { drawStyledInk(it.nativeCanvas, stroke, RectF(0f, 0f, size.width, size.height)) }
    }
}
