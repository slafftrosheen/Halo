package com.halo.app.ui.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.*
import com.halo.app.ui.instruments.EditorReview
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
    FLAT_PDF(project = StudioProjectFormat.FLAT_PDF),
    HALO(project = StudioProjectFormat.HALO), PDF(project = StudioProjectFormat.PDF),
    SVG(project = StudioProjectFormat.SVG), DXF(project = StudioProjectFormat.DXF),
    ORA(project = StudioProjectFormat.ORA), PSD(project = StudioProjectFormat.PSD), APNG(project = StudioProjectFormat.APNG);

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

private val studioFormatGroups = listOf(
    R.string.desk_raster_label to listOf(StudioOutput.PNG, StudioOutput.JPEG, StudioOutput.PDF, StudioOutput.FLAT_PDF),
    R.string.desk_layers_label to listOf(StudioOutput.HALO, StudioOutput.ORA, StudioOutput.PSD),
    R.string.desk_shape_label to listOf(StudioOutput.SVG, StudioOutput.DXF),
    R.string.desk_anim_label to listOf(StudioOutput.APNG)
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioExportReview(service: StudioService, request: StudioExportRequest, current: Boolean,
    busy: Boolean, close: () -> Unit, commit: (StudioOutput, Boolean, Boolean, StudioOutputProof?) -> Unit) {
    val source = request.source
    val document = source.session.current
    var choice by remember(request) { mutableStateOf(request.initial) }
    val hidden = remember(document) { document.hiddenLayerCount() }
    val confirmAll = hidden > 0 && choice.project?.keepsHidden == true
    var include by remember(request, choice) { mutableStateOf(false) }
    val photos = remember(document) { document.layers.filter { it.source != null }.distinctBy { it.source to it.archiveIndex } }
    val confirmSources = choice == StudioOutput.HALO && photos.isNotEmpty()
    var sources by remember(request, choice) { mutableStateOf(false) }
    val animation = remember(document) { document.animation() }
    val allowed = choice.supports(document)
    val exact = choice !in setOf(StudioOutput.SVG, StudioOutput.DXF)
    val consent = (!confirmAll || include) && (!confirmSources || sources)
    var rendered by remember(request, current, choice) { mutableStateOf(false) }
    var prepared by remember(request, current, choice, consent) { mutableStateOf<StudioOutputProof?>(null) }
    var failed by remember(request, current, choice, consent) { mutableStateOf(false) }
    var retry by remember(request, choice) { mutableIntStateOf(0) }
    LaunchedEffect(service, request, current, choice, retry, consent) {
        if (current && allowed && exact && consent) {
            val selection = choice
            failed = false
            try {
                kotlinx.coroutines.delay(120)
                prepared = service.prepareOutput(source.id, source.revision, selection.image, selection.project,
                    includeHidden = confirmAll && include, includeSources = confirmSources && sources)
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
            catch (_: OutOfMemoryError) { failed = true }
        }
    }
    val proof = prepared?.takeIf { it.project == choice.project && it.image == choice.image &&
        it.includeHidden == (confirmAll && include) && it.includeSources == (confirmSources && sources) }
    val ready = current && allowed && consent && (if (exact) proof != null else rendered)
    EditorReview(stringResource(R.string.desk_save_as), close,
        stringResource(R.string.desk_format_save, choice.outputLabel()),
        enabled = ready, busy = busy,
        onApply = { if (ready) commit(choice, confirmAll && include, confirmSources && sources, proof) }) {
        if (!current) Text(stringResource(R.string.zone5_document_changed), color = MaterialTheme.colorScheme.error)
        else {
            Text(source.title, style = MaterialTheme.typography.titleMedium)
            OutputPicker(choice, document) { choice = it }
            StudioFormatDetails(document, choice, allowed, animation)
            if (allowed && confirmSources) {
                Text(stringResource(R.string.desk_archive_detail, photos.size), style = MaterialTheme.typography.bodyMedium)
                StudioConsent(sources, stringResource(R.string.desk_archive_sources)) { sources = it }
            }
            if (allowed && confirmAll)
                StudioConsent(include, stringResource(R.string.desk_layer_ack)) { include = it }
            if (allowed) key(choice, proof, consent) {
                when {
                    !exact || !consent -> StudioDocumentPreview(service, document,
                        Modifier.fillMaxWidth().height(180.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        source = source, onRendered = { rendered = true })
                    proof != null -> {
                        val label = stringResource(R.string.desk_encoded_output)
                        if (proof.movie != null) StudioLoopPlayer(proof.movie, label, !busy)
                        else com.halo.app.cross.ZoomableProof(proof.preview, label, !busy)
                    }
                    failed -> {
                        Text(stringResource(if (choice.project?.keepsHidden == true) R.string.desk_archive_failed
                            else R.string.desk_copy_failed), color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = { retry++ }) { Text(uiText("Retry")) }
                    }
                    else -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                val detail = when {
                    proof != null && proof.mime == "application/pdf" -> "${proof.width} × ${proof.height} pt"
                    proof != null -> stringResource(R.string.desk_dimensions, proof.width, proof.height)
                    !exact || !consent -> stringResource(R.string.desk_dimensions, document.width, document.height)
                    else -> null
                }
                val weight = proof?.let { android.text.format.Formatter.formatShortFileSize(
                    androidx.compose.ui.platform.LocalContext.current, it.bytes.size.toLong()) }
                Text(listOfNotNull(choice.outputLabel(), detail, weight, stringResource(R.string.desk_layer_summary, document.layers.size, hidden))
                    .joinToString("  ·  "), style = MaterialTheme.typography.labelLarge)
            }

        }
    }
}

@Composable
private fun StudioOutput.outputLabel() = if (this == StudioOutput.FLAT_PDF)
    stringResource(R.string.desk_print_image) else name

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutputPicker(current: StudioOutput, document: StudioDocument, select: (StudioOutput) -> Unit) {
    val group = studioFormatGroups.first { current in it.second }
    val chosen = remember { mutableStateMapOf<Int, StudioOutput>() }
    val roomy = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    val groups: @Composable () -> Unit = {
        studioFormatGroups.forEach { (key, formats) ->
            val active = key == group.first
            FilterChip(active, onClick = {
                if (!active) {
                    chosen[group.first] = current
                    select(chosen[key] ?: formats.firstOrNull { it.supports(document) } ?: formats.first())
                }
            }, label = { Text(stringResource(key)) }, modifier = Modifier.heightIn(min = 48.dp))
        }
    }
    Column(Modifier.fillMaxWidth()) {
        if (roomy) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { groups() }
        else com.halo.app.ui.instruments.EditorStrip { groups() }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            group.second.forEach { output ->
                val supported = output.supports(document)
                val status = if (!supported) stringResource(R.string.desk_format_unavailable) else ""
                FilterChip(current == output, { select(output) }, label = { Text(output.outputLabel()) },
                    modifier = Modifier.heightIn(min = 48.dp).semantics { if (!supported) stateDescription = status },
                    leadingIcon = if (supported) null else ({
                        Text("!", color = MaterialTheme.colorScheme.error)
                    }))
            }
        }
    }
}

@Composable
private fun StudioConsent(value: Boolean, label: String, onChange: (Boolean) -> Unit) {
    Surface(checked = value, onCheckedChange = onChange, shape = MaterialTheme.shapes.large,
        color = if (value) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = value, onCheckedChange = null)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun StudioFormatDetails(document: StudioDocument, choice: StudioOutput, allowed: Boolean, animation: StudioAnimation?) {
    val message = when {
        !allowed -> when {
            choice == StudioOutput.APNG -> stringResource(R.string.desk_frame_export)
            choice == StudioOutput.PDF -> stringResource(R.string.desk_use_print_image)
            document.recipe.run { squareCrop || crop != null || mirrorHorizontal || quarterTurns != 0 } ->
                editorLabel("Reset crop, rotation and mirror first")
            choice.project?.layered == true -> stringResource(if (document.planeCount == 0)
                R.string.desk_layer_count_empty else R.string.desk_layer_budget)
            else -> editorLabel("Only supported vector shapes can be exported")
        }
        choice == StudioOutput.APNG && animation != null ->
            stringResource(R.string.desk_animation_desc, animation.frames.size, animation.group.fps) +
                " " + stringResource(R.string.desk_run_time, animation.durationMs)
        choice.project?.layered == true -> stringResource(R.string.desk_layer_copy) + " " +
            stringResource(if (choice == StudioOutput.ORA) R.string.desk_ora_hint else R.string.desk_psd_hint)
        choice == StudioOutput.HALO -> editorLabel("Editable copy")
        choice == StudioOutput.FLAT_PDF -> stringResource(R.string.desk_flat_copy)
        choice == StudioOutput.PNG -> editorLabel("Flattened image")
        choice == StudioOutput.JPEG -> editorLabel("White background instead of transparency")
        else -> uiText("SVG and DXF use vector shapes. PDF uses the document scale. A Halo package keeps editable layers.")
    }
    Text(message, style = MaterialTheme.typography.bodyMedium,
        color = if (allowed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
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
                                Text(listOfNotNull(layer.group?.name, stringResource(layer.kind.studioKindLabel()),
                                    if (!layer.inPicture) stringResource(R.string.studio_layer_hidden_short) else null,
                                    if (layer.editLocked) stringResource(R.string.studio_layer_locked_short) else null
                                ).joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            layers.find { it.id == document.selectedLayerId }?.let { layer ->
                FilledTonalButton(onClick = { edit(layer) }, enabled = !busy && !layer.editLocked, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.studio_edit_layer))
                }
            }
        }
    }
}
