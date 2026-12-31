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
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.verticalScroll
import com.halo.app.ui.instruments.editorLabel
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

/** A brush follows the pen across pages of one open drawing. No per-document defaults are changed. */
internal class InkBrushSelection(var style: InkBrushStyle? = null)

@Composable
internal fun CanvasBrushOptions(initialColor: Int, visible: Boolean = true, choice: InkBrushSelection? = null,
    onChange: (InkBrushStyle?) -> Unit) {
    val brushes = remember { InkBrushPresets.drawingBrushes() }
    val seed = remember(choice) { choice?.style?.takeIf { InkBrushPresets.find(it) != null } }
    var id by rememberSaveable { mutableStateOf(seed?.id) }
    var showAll by remember { mutableStateOf(false) }
    var tune by remember { mutableStateOf(false) }
    var chooseColor by remember { mutableStateOf(false) }
    var color by rememberSaveable(initialColor) { mutableIntStateOf(seed?.argb ?: initialColor) }
    var size by rememberSaveable { mutableIntStateOf(seed?.size ?: 6000) }
    var flow by rememberSaveable { mutableIntStateOf(seed?.flow ?: 1000) }
    var recent by remember { mutableStateOf(emptyList<Int>()) }
    val preset = brushes.firstOrNull { it.id == id }
    val style = preset?.style(color, size, flow)
    var recentBrushes by remember { mutableStateOf(emptyList<InkBrushPreset>()) }
    fun pick(brush: InkBrushPreset?) {
        id = brush?.id
        if (brush != null) recentBrushes = (listOf(brush) + recentBrushes).distinctBy { it.id }.take(4)
        showAll = false
        tune = false
    }
    SideEffect {
        if (visible) choice?.style = style
        onChange(if (visible) style else null)
    }
    if (!visible) return
    Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = { showAll = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.draw_brushes))
            }
            if (preset != null) {
                TextButton(onClick = { tune = true }) { Text(uiText(preset.name)) }
                OutlinedButton(onClick = { chooseColor = true }) {
                    Surface(Modifier.size(20.dp), shape = androidx.compose.foundation.shape.CircleShape, color = Color(color),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {}
                    Spacer(Modifier.width(6.dp))
                    Text(uiText("Colour"))
                }
            }
            val favourites = remember(brushes) {
                listOf("sketch.hb-pencil", "ink.brush-pen", "paint.watercolour-wash", "marker.felt-marker",
                    "air-texture.crayon-kids").mapNotNull { key -> brushes.firstOrNull { it.id == key } }
            }
            (recentBrushes + favourites).distinctBy { it.id }.filter { it != preset }.forEach { brush ->
                SuggestionChip(onClick = { pick(brush) }, label = { Text(uiText(brush.name)) })
            }
        }
    }
    if (showAll) BrushLibrary(brushes, preset, color, recentBrushes, ::pick) { showAll = false }
    if (preset != null && tune) StudioAlertDialog(onDismissRequest = { tune = false },
        title = { Text(uiText(preset.name)) }, text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                BrushSwatch(preset, color, Modifier.fillMaxWidth().height(104.dp),
                    (size * 5).coerceAtMost(125000), flow)
                Text(stringResource(R.string.draw_size) + "  ·  " + (size / 1000f).toString() + "‰")
                Slider(value = size.toFloat(), onValueChange = { size = it.roundToInt() }, valueRange = 1200f..80000f)
                Text(stringResource(R.string.draw_flow) + "  ·  " + (flow / 10f).toString() + "%")
                Slider(value = flow.toFloat(), onValueChange = { flow = it.roundToInt() }, valueRange = 1f..1000f)
                TextButton(onClick = { chooseColor = true }) { Text(uiText("Colour")) }
            }
        }, confirmButton = {
            Button(onClick = { tune = false }) { Text(editorLabel("Close")) }
        }, dismissButton = {
            TextButton(onClick = { size = 6000; flow = 1000; color = initialColor }) { Text(editorLabel("Reset brush")) }
        })
    if (chooseColor) StudioColourWheel(color, recent.joinToString(","), onUse = {
        recent = (listOf(it) + recent).distinct().take(8)
        color = it
        chooseColor = false
    }, onDismiss = { chooseColor = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrushLibrary(brushes: List<InkBrushPreset>, current: InkBrushPreset?, color: Int,
    recent: List<InkBrushPreset>, onPick: (InkBrushPreset?) -> Unit, onDismiss: () -> Unit) {
    val families = remember(brushes) { brushes.groupBy { it.family } }
    var family by remember { mutableStateOf(current?.family) }
    var query by remember { mutableStateOf("") }
    val all = (recent + brushes).distinctBy { it.id }
    val resources = androidx.compose.ui.platform.LocalResources.current
    val visible = if (query.isBlank()) family?.let { families[it] } ?: all else all.filter {
        (it.name + " " + it.family + " " + com.halo.app.language.resolveUiText(resources, it.name)).contains(query.trim(), ignoreCase = true)
    }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(query, family) { list.scrollToItem(0) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.85f), state = list,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.draw_brushes), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { onPick(null) }) { Text(stringResource(R.string.ink_draw)) }
                    TextButton(onClick = onDismiss) { Text(editorLabel("Close")) }
                }
                OutlinedTextField(query, { query = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.dailytool_find)) })
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(family == null || query.isNotBlank(), { family = null; query = "" }, label = { Text(editorLabel("All")) })
                    families.keys.forEach { choice ->
                        FilterChip(choice == family && query.isBlank(), { family = choice; query = "" },
                            label = { Text(uiText(choice.replace('-', ' ').replaceFirstChar(Char::uppercase))) })
                    }
                }
                if (visible.isEmpty()) Text(editorLabel("No matching tools"))
            }
            items(visible, key = { it.id }) { brush ->
                val selected = brush == current
                val tone = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                Surface(selected = selected, onClick = { onPick(brush) }, color = tone, shape = MaterialTheme.shapes.large) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(uiText(brush.name), style = MaterialTheme.typography.titleSmall)
                            Text(uiText(brush.family.replace('-', ' ').replaceFirstChar(Char::uppercase)),
                                style = MaterialTheme.typography.labelSmall)
                        }
                        BrushSwatch(brush, color, Modifier.weight(.85f).height(48.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun BrushSwatch(brush: InkBrushPreset, color: Int, modifier: Modifier, width: Int = 125000, flow: Int = 1000) {
    val stroke = remember(brush, color, width, flow) {
        InkStroke(InkTool.STYLUS, listOf(InkPoint(80, 710, pressure = 180), InkPoint(275, 310, 45, 560),
            InkPoint(480, 485, 90, 950), InkPoint(700, 670, 150, 730), InkPoint(920, 320, 190, 200)),
            brush = brush.style(color, width, flow))
    }
    Surface(modifier, shape = MaterialTheme.shapes.medium,
        color = if (Color(color).luminance() > .38f) Color(0xFF262629) else Color(0xFFF7F4EE)) {
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { drawStyledInk(it.nativeCanvas, stroke, RectF(0f, 0f, size.width, size.height)) }
        }
    }
}
