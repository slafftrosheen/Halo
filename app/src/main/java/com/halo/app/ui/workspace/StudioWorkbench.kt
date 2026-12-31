package com.halo.app.ui.workspace

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected as optionSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.language.uiText
import com.halo.app.ui.zone5.*
import com.halo.app.ui.zone6.BindHaloGestureAlternative
import com.halo.app.ui.zone6.HaloGesture
import com.halo.app.ui.zone6.LocalHaloPageGuidance
import com.halo.app.ui.zone6.haloGestureAnchor
import kotlinx.coroutines.flow.collect

/** The artboard owns the working area; manual tools and the current layer have stable positions. */
@Composable
internal fun StudioWorkbench(service: StudioService, project: StudioProject, busy: Boolean,
    onDraw: () -> Unit, onText: () -> Unit, onShapes: () -> Unit, onImage: () -> Unit,
    onLayers: () -> Unit, onTransform: () -> Unit, onSelect: (String) -> Unit, onEdit: (StudioLayer) -> Unit,
    modifier: Modifier = Modifier, appearance: StudioAppearance = StudioAppearance(), onUndo: () -> Unit = {},
    onRedo: () -> Unit = {},
    focused: Boolean = false,
    pixelSelection: StudioPixelMask? = null,
    reference: @Composable BoxScope.() -> Unit = {}) {
    val document = project.session.current
    val selected = document.layers.firstOrNull { it.id == document.selectedLayerId }
    val viewport = remember(project.id) { StudioViewport() }
    val easy = com.halo.app.ui.theme.rememberVisualPreferences().viewMode == com.halo.app.ui.theme.HaloViewMode.EASY
    if (com.halo.app.ui.presence.LocalShellHaloOrb.current || focused) {
        Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!focused && easy && appearance.leftHanded) StudioEasyActions(busy, project.session.undo.isNotEmpty(), project.session.redo.isNotEmpty(), onDraw, onText, onImage, onUndo, onRedo)
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val showLayers = !focused && !easy && maxWidth >= 740.dp && maxHeight >= 210.dp
                val panel: @Composable () -> Unit = {
                    StudioLayerRail(document, busy, onSelect, onEdit, onLayers)
                }
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showLayers && appearance.leftHanded) panel()
                    val desk = androidx.compose.ui.graphics.Color(0xFF262629)
                    val dot = androidx.compose.ui.graphics.Color.White.copy(alpha = .13f)
                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(22.dp))
                        .background(desk).drawBehind { if (!focused) drawStudioPaper(StudioPaper.DOTS, dot) }
                        .padding(if (focused) 4.dp else 12.dp), contentAlignment = Alignment.Center) {
                        val ratio = document.width.toFloat() / document.height
                        val width = minOf(maxWidth, maxHeight * ratio)
                        if (width > 0.dp) StudioArtworkFrame(service, project, appearance, Modifier.width(width).height(width / ratio)
                            .shadow(9.dp, RoundedCornerShape(2.dp)), pixelSelection, viewport, reference)
                    }
                    if (showLayers && !appearance.leftHanded) panel()
                }
            }
            if (!focused && !easy) StudioControlStrip(document, viewport, busy, project.session.undo.isNotEmpty(),
                project.session.redo.isNotEmpty(), onUndo, onRedo, onLayers, onSelect, onEdit)
            if (!focused && easy && !appearance.leftHanded) StudioEasyActions(busy, project.session.undo.isNotEmpty(), project.session.redo.isNotEmpty(), onDraw, onText, onImage, onUndo, onRedo)
        }
        return
    }
    BoxWithConstraints(modifier) {
    val short = maxHeight < 420.dp || LocalDensity.current.fontScale >= 1.4f
    Column(Modifier.fillMaxSize().then(if (short) Modifier.verticalScroll(rememberScrollState()) else Modifier),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.zone5_graphics_artboard), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.zone5_graphics_dimensions, document.width, document.height, document.layers.size),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        StudioArtworkFrame(service, project, appearance,
            (if (short) Modifier.height(220.dp) else Modifier.weight(1f)).fillMaxWidth().heightIn(min = 120.dp), pixelSelection, viewport, reference)
        if (document.layers.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            document.layers.asReversed().forEach { layer ->
                FilterChip(selected = layer.id == document.selectedLayerId, onClick = { onSelect(layer.id) }, enabled = !busy,
                    label = { Text(layer.name) }, leadingIcon = {
                        Zone5Icon(when (layer.kind) {
                            StudioLayerKind.IMAGE -> "type_image"; StudioLayerKind.TEXT -> "studio_text"
                            StudioLayerKind.INK -> "studio_draw"; else -> "studio_shapes"
                        }, com.halo.app.ui.icons.HaloGlyph.FILE, Modifier.size(20.dp))
                    }, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        selected?.let { layer ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(layer.name + if (layer.editLocked) " · " + uiText("Locked") else "", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { onEdit(layer) }, enabled = !busy) { Text(stringResource(R.string.studio_edit_layer)) }
            }
        }
        HorizontalDivider()
        WorkspaceContinueButton(project.id, project.revision.toString(), enabled = !busy)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Zone5ActionButton(stringResource(R.string.studio_draw), "studio_draw", !busy, onClick = onDraw)
            Zone5ActionButton(stringResource(R.string.studio_text), "studio_text", !busy, onClick = onText)
            Zone5ActionButton(uiText("Vector studio"), "studio_shapes", !busy, onClick = onShapes)
            Zone5ActionButton(stringResource(R.string.studio_import_image), "action_import", !busy, onClick = onImage)
            Zone5ActionButton(stringResource(R.string.studio_layers), "studio_layers", !busy, onClick = onLayers)
            Zone5ActionButton(stringResource(R.string.studio_transforms), "studio_transform", !busy, onClick = onTransform)
        }
    }
    }
}

internal fun StudioLayerKind.studioKindLabel() = when (this) {
    StudioLayerKind.TEXT -> R.string.studio_text
    StudioLayerKind.RECTANGLE -> R.string.studio_rectangle
    StudioLayerKind.ELLIPSE -> R.string.studio_ellipse
    StudioLayerKind.IMAGE -> R.string.alive_studio_picture
    StudioLayerKind.INK -> R.string.studio_layer_drawing
}

@Composable
internal fun StudioControlStrip(
    document: StudioDocument, viewport: StudioViewport, busy: Boolean, canUndo: Boolean, canRedo: Boolean,
    onUndo: () -> Unit, onRedo: () -> Unit, onLayers: () -> Unit, onSelect: (String) -> Unit,
    onEdit: ((StudioLayer) -> Unit)? = null,
) {
    val selected = document.layers.firstOrNull { it.id == document.selectedLayerId }
    var layersOpen by remember(busy) { mutableStateOf(false) }
    var zoomOpen by remember { mutableStateOf(false) }
    val layerLabel = stringResource(R.string.studio_layers)
    val layerControls: @Composable RowScope.() -> Unit = {
        Box(Modifier.weight(1f)) {
            FilledTonalButton(onClick = { if (document.layers.isEmpty()) onLayers() else layersOpen = true },
                enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(horizontal = 8.dp)) {
                Zone5Icon("studio_layers", HaloGlyph.FILE, Modifier.size(22.dp),
                    contentDescription = if (selected != null) stringResource(R.string.studio_select) else null)
                Spacer(Modifier.width(6.dp))
                Text(selected?.name ?: layerLabel, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (document.layers.isNotEmpty()) Zone5Icon("action_down", HaloGlyph.NEXT, Modifier.size(16.dp))
            }
            DropdownMenu(expanded = layersOpen && !busy, onDismissRequest = { layersOpen = false }) {
                if (selected != null && onEdit != null) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.studio_edit_layer)) },
                        leadingIcon = { Zone5Icon("action_edit", HaloGlyph.TOOL, Modifier.size(22.dp)) },
                        onClick = { layersOpen = false; onEdit(selected) })
                }
                DropdownMenuItem(text = { Text(layerLabel) }, onClick = { layersOpen = false; onLayers() },
                    leadingIcon = { Zone5Icon("studio_layers", HaloGlyph.FILE, Modifier.size(22.dp)) })
                HorizontalDivider()
                document.layers.asReversed().forEach { layer ->
                    val current = selected?.id == layer.id
                    DropdownMenuItem(text = {
                        Column {
                            Text(layer.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(layer.kind.studioKindLabel()), style = MaterialTheme.typography.bodySmall)
                            if (layer.group?.cel == layer.id) Text(stringResource(R.string.desk_active_frame),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            if (layer.editLocked || !layer.inPicture) Text(listOfNotNull(
                                stringResource(R.string.studio_layer_locked_short).takeIf { layer.editLocked },
                                stringResource(R.string.studio_layer_hidden_short).takeIf { !layer.inPicture },
                            ).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        }
                    }, leadingIcon = { RadioButton(selected = current, onClick = null) },
                        modifier = Modifier.heightIn(min = 48.dp).semantics { optionSelected = current },
                        onClick = { layersOpen = false; if (!current) onSelect(layer.id) })
                }
            }
        }
        if (selected != null && onEdit != null) {
            IconButton(onClick = { onEdit(selected) }, enabled = !busy, modifier = Modifier.size(48.dp)) {
                Zone5Icon("action_edit", HaloGlyph.TOOL, Modifier.size(22.dp),
                    contentDescription = stringResource(R.string.studio_edit_layer))
            }
        }
    }
    val viewControls: @Composable RowScope.() -> Unit = {
        Box {
            val percent = (viewport.zoom * 100).toInt()
            val zoomLabel = stringResource(R.string.studio_zoom_level, percent)
            TextButton(onClick = { zoomOpen = true }, modifier = Modifier.heightIn(min = 48.dp)
                .semantics { contentDescription = zoomLabel }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text("$percent%", maxLines = 1)
            }
            DropdownMenu(expanded = zoomOpen, onDismissRequest = { zoomOpen = false }) {
                listOf(100, 150, 200, 300, 400).forEach { target ->
                    val current = viewport.zoom == target / 100f
                    DropdownMenuItem(text = { Text(if (target == 100) stringResource(R.string.studio_fit_view) else "$target%") },
                        modifier = Modifier.heightIn(min = 48.dp).semantics { optionSelected = current },
                        leadingIcon = { RadioButton(selected = current, onClick = null) },
                        onClick = { zoomOpen = false; viewport.setScale(target / 100f) })
                }
            }
        }
        val undoLabel = stringResource(R.string.studio_undo)
        val redoLabel = stringResource(R.string.studio_redo)
        IconButton(onClick = onUndo, enabled = !busy && canUndo,
            modifier = Modifier.size(48.dp).semantics { contentDescription = undoLabel }) {
            Zone5Icon("action_undo", HaloGlyph.PREVIOUS, Modifier.size(22.dp))
        }
        IconButton(onClick = onRedo, enabled = !busy && canRedo,
            modifier = Modifier.size(48.dp).semantics { contentDescription = redoLabel }) {
            Zone5Icon("action_redo", HaloGlyph.NEXT, Modifier.size(22.dp))
        }
    }
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val splitAt = if (selected != null && onEdit != null) 360.dp else 320.dp
            if (maxWidth < splitAt || LocalDensity.current.fontScale >= 1.3f) {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = layerControls)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly, content = viewControls)
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    layerControls()
                    viewControls()
                }
            }
        }
    }
}

/** View-only transforms. Clamp the stored displacement too, so reversing at an edge moves immediately. */
internal class StudioViewport {
    var zoom by mutableFloatStateOf(1f)
        private set
    var pan by mutableStateOf(Offset.Zero)
        private set
    private var size = IntSize.Zero

    fun resize(value: IntSize) { size = value; setScale(zoom) }

    fun setScale(value: Float, movement: Offset = Offset.Zero) {
        val next = value.coerceIn(1f, 4f)
        val delta = pan * (next / zoom) + movement
        val dx = size.width * (next - 1f) / 2f
        val dy = size.height * (next - 1f) / 2f
        zoom = next
        pan = if (next == 1f) Offset.Zero else Offset(delta.x.coerceIn(-dx, dx), delta.y.coerceIn(-dy, dy))
    }
}

@Composable
private fun StudioArtworkFrame(
    service: StudioService, project: StudioProject, appearance: StudioAppearance, modifier: Modifier,
    pixelSelection: StudioPixelMask?,
    viewport: StudioViewport,
    reference: @Composable BoxScope.() -> Unit,
) {
    val guidance = LocalHaloPageGuidance.current
    val visual = com.halo.app.ui.theme.rememberVisualPreferences()
    val reduced by com.halo.app.ui.theme.rememberReducedMotion()
    val ink = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f)
    val zoom = viewport.zoom
    val transform = rememberTransformableState { ratio, movement, _ ->
        viewport.setScale(viewport.zoom * ratio, movement)
    }
    LaunchedEffect(transform, guidance, appearance.snapZoom) {
        var moving = false
        snapshotFlow { transform.isTransformInProgress }.collect { active ->
            if (active && !moving) guidance?.gestureUsed(HaloGesture.STUDIO_MOVE)
            if (!active && moving && appearance.snapZoom && viewport.zoom < 1.12f) viewport.setScale(1f)
            moving = active
        }
    }
    BindHaloGestureAlternative(HaloGesture.STUDIO_MOVE) {
        viewport.setScale(if (viewport.zoom == 1f) 1.5f else 1f)
    }
    val shownZoom by animateFloatAsState(zoom, animationSpec = if (transform.isTransformInProgress || reduced)
        snap() else spring(dampingRatio = visual.motionLevel.damping), label = "Studio view")
    Surface(modifier.haloGestureAnchor(HaloGesture.STUDIO_MOVE),
        shape = RoundedCornerShape(2.dp), color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Box(Modifier.fillMaxSize().onSizeChanged(viewport::resize).clipToBounds().transformable(transform)) {
            val document = project.session.current
            Box(Modifier.fillMaxSize().graphicsLayer {
                scaleX = shownZoom
                scaleY = shownZoom
                val horizontalLimit = size.width * (shownZoom - 1f).coerceAtLeast(0f) / 2f
                val verticalLimit = size.height * (shownZoom - 1f).coerceAtLeast(0f) / 2f
                translationX = viewport.pan.x.coerceIn(-horizontalLimit, horizontalLimit)
                translationY = viewport.pan.y.coerceIn(-verticalLimit, verticalLimit)
            }) {
                StudioDocumentPreview(service, document, Modifier.matchParentSize()
                    .drawWithContent { drawContent(); drawStudioPaper(appearance.paper, ink) }, source = project)
                if (pixelSelection != null) StudioSelectionOverlay(pixelSelection, Modifier.matchParentSize(), document.recipe)
            }
            if (zoom != 1f) TextButton(onClick = { viewport.setScale(1f) },
                modifier = Modifier.align(if (appearance.leftHanded) Alignment.BottomStart else Alignment.BottomEnd)
                    .heightIn(min = 48.dp)) {
                Text(stringResource(R.string.studio_fit_view))
            }
            reference()
        }
    }
}

@Composable
internal fun StudioEasyActions(
    busy: Boolean, canUndo: Boolean, canRedo: Boolean, onDraw: () -> Unit, onText: () -> Unit, onImage: () -> Unit,
    onUndo: () -> Unit, onRedo: () -> Unit,
) {
    val actions = listOf(R.string.studio_draw to onDraw, R.string.alive_studio_words to onText,
        R.string.alive_studio_picture to onImage, R.string.studio_undo to onUndo, R.string.studio_redo to onRedo)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.forEach { (label, action) ->
            OutlinedButton(onClick = action, enabled = !busy && when (label) {
                R.string.studio_undo -> canUndo
                R.string.studio_redo -> canRedo
                else -> true
            },
                modifier = Modifier.defaultMinSize(minWidth = 84.dp, minHeight = 84.dp)) {
                Text(stringResource(label))
            }
        }
    }
}
