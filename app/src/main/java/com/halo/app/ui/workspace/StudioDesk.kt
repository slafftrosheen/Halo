package com.halo.app.ui.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import kotlin.math.roundToInt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.data.workspace.CanvasImageFormat
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.editorLabel

internal enum class StudioOutput(val image: CanvasImageFormat? = null, val project: StudioProjectFormat? = null) {
    PNG(CanvasImageFormat.PNG), JPEG(CanvasImageFormat.JPEG),
    HALO(project = StudioProjectFormat.HALO), PDF(project = StudioProjectFormat.PDF),
    SVG(project = StudioProjectFormat.SVG), DXF(project = StudioProjectFormat.DXF);

    fun supports(document: StudioDocument) = project == null || StudioProjectExport.allows(document, project)
}

internal data class StudioExportRequest(val source: StudioProject, val initial: StudioOutput)

@Composable
internal fun StudioDeskHeading(document: StudioDocument, focused: Boolean, toggleFocus: () -> Unit,
    ready: Boolean, pigment: Int?, colors: (() -> Unit)?, export: () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(focused, toggleFocus, label = { Text(editorLabel(if (focused) "Show tools" else "Focus")) })
        if (!focused) {
            FilledTonalButton(onClick = export, enabled = ready) { Text(editorLabel("Export")) }
            if (colors != null) OutlinedButton(onClick = colors, enabled = ready) {
                val swatches = (listOfNotNull(pigment) + document.layers.asReversed().map { it.color } +
                    listOf(document.background, 0xFFF7F4EE.toInt(), 0xFF18203A.toInt())).distinct().take(3)
                Row(horizontalArrangement = Arrangement.spacedBy((-4).dp)) {
                    swatches.forEach {
                        Surface(Modifier.size(18.dp), shape = CircleShape, color = Color(it),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {}
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(editorLabel("Project colors"))
            }
        }
        Text(stringResource(R.string.zone5_graphics_dimensions, document.width, document.height, document.layers.size),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioExportReview(service: StudioService, request: StudioExportRequest, current: Boolean,
    busy: Boolean, close: () -> Unit, commit: (StudioOutput) -> Unit) {
    val source = request.source
    val document = source.session.current
    var choice by remember(request) { mutableStateOf(request.initial) }
    var rendered by remember(request, current) { mutableStateOf(false) }
    val allowed = choice.supports(document)
    val label = when (choice) {
        StudioOutput.PNG -> stringResource(R.string.studio_export_png)
        StudioOutput.JPEG -> stringResource(R.string.studio_export_jpeg)
        else -> editorLabel("Export") + " " + choice.name
    }
    StudioAlertDialog(onDismissRequest = close, title = { Text(uiText("Export project")) }, text = {
        if (!current) Text(stringResource(R.string.zone5_document_changed))
        else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val (w, h) = document.rasterBounds(preview = false)
            val (px, py) = document.recipe.outputDimensions(w, h)
            StudioDocumentPreview(service, document, Modifier.fillMaxWidth().height(190.dp)
                .background(if (choice == StudioOutput.JPEG) Color.White else MaterialTheme.colorScheme.surfaceContainerHigh),
                source = source, onRendered = { rendered = true })
            Text(source.title, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.zone5_graphics_dimensions, document.width, document.height, document.layers.size),
                style = MaterialTheme.typography.bodySmall)
            val size = when (choice) {
                StudioOutput.PNG, StudioOutput.JPEG -> "$px × $py px"
                StudioOutput.PDF -> {
                    val width = (document.width * 72.0 / document.dpi).roundToInt().coerceAtLeast(1)
                    val height = (document.height * 72.0 / document.dpi).roundToInt().coerceAtLeast(1)
                    "$width × $height pt"
                }
                else -> null
            }
            if (size != null && allowed) Text("${choice.name}  ·  $size", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioOutput.entries.forEach { output ->
                    FilterChip(choice == output, { choice = output }, label = { Text(output.name) },
                        trailingIcon = if (output.supports(document)) null else ({
                            Text("!", color = MaterialTheme.colorScheme.error)
                        }))
                }
            }
            if (!allowed) {
                val message = when {
                    choice in listOf(StudioOutput.HALO, StudioOutput.PDF) && document.layers.any { it.source != null } ->
                        "Remove linked images first"
                    document.recipe.run { squareCrop || crop != null || mirrorHorizontal || quarterTurns != 0 } ->
                        "Reset crop, rotation and mirror first"
                    else -> "Only supported vector shapes can be exported"
                }
                Text(editorLabel(message), color = MaterialTheme.colorScheme.error)
            } else Text(when (choice) {
                StudioOutput.HALO -> editorLabel("Editable copy")
                StudioOutput.PNG -> editorLabel("Flattened image")
                StudioOutput.JPEG -> editorLabel("White background instead of transparency")
                else -> uiText("SVG and DXF use vector shapes. PDF uses the document scale. A Halo package keeps editable layers.")
            }, style = MaterialTheme.typography.bodyMedium)
        }
    }, confirmButton = {
        Button(enabled = current && !busy && allowed && rendered, onClick = { commit(choice) }) { Text(label) }
    }, dismissButton = {
        TextButton(onClick = close) { Text(stringResource(R.string.studio_cancel)) }
    })
}

@Composable
internal fun StudioLayerRail(document: StudioDocument, busy: Boolean, select: (String) -> Unit,
    edit: (StudioLayer) -> Unit, manage: () -> Unit) {
    val layers = document.layers.asReversed()
    val list = rememberLazyListState()
    LaunchedEffect(document.selectedLayerId, layers.size) {
        val index = layers.indexOfFirst { it.id == document.selectedLayerId }
        if (index >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
    }
    Surface(Modifier.width(216.dp).fillMaxHeight(), shape = MaterialTheme.shapes.extraLarge, tonalElevation = 2.dp) {
        Column(Modifier.padding(8.dp)) {
            TextButton(onClick = manage, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.studio_layers) + "  ·  " + layers.size)
            }
            LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(layers, key = { it.id }) { layer ->
                    val active = layer.id == document.selectedLayerId
                    Surface(selected = active, onClick = { select(layer.id) }, enabled = !busy,
                        shape = MaterialTheme.shapes.large,
                        color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(Modifier.size(24.dp), shape = MaterialTheme.shapes.small,
                                color = Color(layer.color), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {}
                            Column {
                                Text(layer.name, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text(listOfNotNull(stringResource(layer.kind.studioKindLabel()),
                                    if (!layer.visible) stringResource(R.string.studio_layer_hidden_short) else null,
                                    if (layer.locked) stringResource(R.string.studio_layer_locked_short) else null
                                ).joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            layers.find { it.id == document.selectedLayerId }?.let { layer ->
                FilledTonalButton(onClick = { edit(layer) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.studio_edit_layer))
                }
            }
        }
    }
}
