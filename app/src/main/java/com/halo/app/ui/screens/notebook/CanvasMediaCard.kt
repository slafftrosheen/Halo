package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.SecureFlagPolicy
import com.halo.app.data.notebook.CanvasFileMarkupCodec
import com.halo.app.data.studio.StudioProjectFormat
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.roundToInt
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.halo.app.R
import com.halo.app.data.workspace.NoteAttachment
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.data.studio.studioProjectType
import com.halo.app.data.workspace.WorkspaceFileAvailability
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.workspace.WorkspaceAttachmentPreview

internal fun WorkspaceFile.isCanvasPhoto() = mimeType.startsWith("image/") && studioProjectType() == null
internal fun WorkspaceFile.isCanvasVisualSource() =
    mimeType.startsWith("image/") || mimeType == "application/pdf" || studioProjectType() != null

internal fun WorkspaceFile.isCanvasPreviewAvailable() = availability == WorkspaceFileAvailability.AVAILABLE ||
    availability == WorkspaceFileAvailability.OWNED_LOCAL

internal data class CanvasMediaSource(val attachment: NoteAttachment?, val file: WorkspaceFile?)

/** Canonical file/annotation state wins over a secondary attachment projection. */
internal fun canvasMediaSource(attachment: NoteAttachment?, file: WorkspaceFile?): CanvasMediaSource =
    if (file?.isCanvasVisualSource() == true) CanvasMediaSource(null, file) else CanvasMediaSource(attachment, null)

/** The card keeps source selection separate from the explicit inspection action. */
@Composable
internal fun CanvasMediaCard(
    title: String, attachment: NoteAttachment?, file: WorkspaceFile?, markup: String,
    previewEnabled: Boolean, canOpenSource: Boolean, onSelect: () -> Unit, onOpenSource: () -> Unit,
    onShowPage: ((Int) -> Unit)? = null,
) {
    val source = canvasMediaSource(attachment, file)
    // Replacing a source/version or its annotations closes the old read-only view.
    val sourceKey = listOf(source.attachment, source.file?.uri, source.file?.version, source.file?.availability, markup)
    var inspecting by remember(sourceKey) { mutableStateOf(false) }
    val available = source.attachment != null || source.file?.isCanvasPreviewAvailable() == true
    Column(Modifier.fillMaxSize().padding(6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { onSelect(); inspecting = true }, enabled = available) {
                HaloIcon(R.drawable.halo_control_expand, stringResource(R.string.canvas50_inspect))
            }
            IconButton(onClick = onOpenSource, enabled = canOpenSource) {
                HaloIcon(R.drawable.ic_halo_action_external, uiText("Open source"))
            }
        }
        val selectLabel = stringResource(R.string.canvas50_select)
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().testTag("canvas-media-preview")
            .clickable(onClickLabel = selectLabel, onClick = onSelect), contentAlignment = Alignment.Center) {
            when {
                !available -> Text(uiText("Source unavailable"), style = MaterialTheme.typography.bodySmall)
                !previewEnabled -> Text(stringResource(R.string.canvas50_deferred), Modifier.padding(6.dp),
                    style = MaterialTheme.typography.bodySmall)
                source.attachment != null -> WorkspaceAttachmentPreview(source.attachment, Modifier.fillMaxSize(),
                    maxDimension = 512, inspectable = false)
                source.file != null -> CanvasAnnotatedFilePreview(source.file, markup, Modifier.fillMaxSize())
            }
        }
    }
    if (inspecting && available) CanvasMediaInspection(title, source.attachment, source.file, markup,
        canOpenSource, onOpenSource, onDismiss = { inspecting = false }, onShowPage = onShowPage)
}

/** Preview is read-only. Only the explicit card pin action goes back to the board owner. */
@Composable
internal fun CanvasMediaInspection(
    title: String, attachment: NoteAttachment?, file: WorkspaceFile?, markup: String,
    canOpenSource: Boolean, onOpenSource: () -> Unit, onDismiss: () -> Unit,
    onShowPage: ((Int) -> Unit)? = null,
) {
    val source = canvasMediaSource(attachment, file)
    val sourceKey = listOf(source.attachment, source.file?.uri, source.file?.version, markup)
    val cover = remember(sourceKey) {
        if (source.file?.mimeType == "application/pdf") CanvasFileMarkupCodec.decode(markup).displayPage else 1
    }
    var page by remember(sourceKey) { mutableIntStateOf(cover) }
    var pageCount by remember(sourceKey) { mutableIntStateOf(0) }
    var ready by remember(sourceKey, page) { mutableStateOf(false) }
    var jump by remember(sourceKey) { mutableStateOf(false) }
    var playing by remember(sourceKey) { mutableStateOf(false) }
    var aspect by remember(sourceKey, page) { mutableFloatStateOf(1f) }
    var transform by remember(sourceKey, page) { mutableStateOf(CanvasInspectionTransform()) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    // Keep the part being read under the viewport center, including after panning.
    fun zoomBy(factor: Float) {
        transform = transformCanvasInspection(transform, viewport.width.toFloat(), viewport.height.toFloat(), aspect, zoom = factor)
    }
    val hostDensity = LocalDensity.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        // Android Dialog has its own density; retain the user's app text scale.
        CompositionLocalProvider(LocalDensity provides hostDensity) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                    val useHeader = maxHeight < 420.dp || hostDensity.fontScale > 1.4f
                    val wideHeader = maxWidth >= 500.dp && hostDensity.fontScale <= 1.3f
                    val canPin = source.file?.mimeType == "application/pdf" && onShowPage != null && page != cover
                    val pin = stringResource(R.string.desk_show_page, page)
                    val activate = { onShowPage?.invoke(page); onDismiss() }
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (canPin && useHeader) {
                                if (wideHeader) {
                                    FilledTonalButton(activate, enabled = ready,
                                        modifier = Modifier.heightIn(min = 48.dp)) { Text(pin) }
                                } else FilledIconButton(activate, enabled = ready,
                                    modifier = Modifier.size(48.dp)) { HaloIcon(R.drawable.ic_halo_action_bookmark, pin) }
                            }
                            IconButton(onClick = onOpenSource, enabled = canOpenSource) {
                                HaloIcon(R.drawable.ic_halo_action_external, uiText("Open source"))
                            }
                            IconButton(onClick = onDismiss) { HaloIcon(R.drawable.ic_halo_action_close, uiText("Close")) }
                        }
                        if (source.file?.studioProjectType() == StudioProjectFormat.APNG) {
                            TextButton({ playing = !playing }, Modifier.align(Alignment.CenterHorizontally)) {
                                Text(stringResource(if (playing) R.string.desk_show_cover else R.string.desk_play_card))
                            }
                        }
                        if (playing && source.file != null) {
                            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(12.dp)) {
                                com.halo.app.ui.cards.StudioFileCard(source.file)
                            }
                        } else {
                            CanvasInspectionViewport(source, markup, page, transform,
                                resize = { viewport = it }, transformChanged = { transform = it },
                                loaded = { pageCount = it; ready = true },
                                viewport = viewport, aspect = aspect, updateAspect = { aspect = it })
                        }
                        if (source.file?.mimeType == "application/pdf" && pageCount > 1) {
                            val maximum = minOf(9999, pageCount)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                IconButton({ page-- }, enabled = page > 1) {
                                    HaloIcon(R.drawable.halo_ic_back, stringResource(R.string.canvas50_previous_page))
                                }
                                val pageLabel = stringResource(R.string.canvas50_page, page, pageCount)
                                val jumpLabel = stringResource(R.string.desk_pdf_go)
                                TextButton({ jump = true }, Modifier.weight(1f).heightIn(min = 48.dp)
                                    .semantics { stateDescription = pageLabel; onClick(label = jumpLabel, action = null) }) {
                                    Text(if (useHeader) "$page / $pageCount" else pageLabel,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                                IconButton({ page++ }, enabled = page < maximum) {
                                    HaloIcon(R.drawable.halo_control_chevron_right, stringResource(R.string.canvas50_next_page))
                                }
                            }
                            if (canPin && !useHeader) {
                                FilledTonalButton(activate,
                                    Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 12.dp), enabled = ready) {
                                    Text(pin)
                                }
                            }
                            if (jump) CanvasPageJump(page, maximum, { jump = false }) { page = it; jump = false }
                        }
                        if (!playing) CanvasZoomControls(transform.scale, uiText("Zoom out"), uiText("Zoom in"),
                            stringResource(R.string.canvas50_fit), { zoomBy(1f / 1.5f) }, { zoomBy(1.5f) },
                            { transform = CanvasInspectionTransform() }, Modifier.align(Alignment.CenterHorizontally))
                    }
                }
            }
        }
    }
}

@Composable
private fun CanvasPageJump(page: Int, maximum: Int, close: () -> Unit, go: (Int) -> Unit) {
    var input by remember(page) { mutableStateOf(page.toString()) }
    val next = input.toIntOrNull()?.takeIf { it in 1..maximum }
    AlertDialog(close, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.desk_pdf_go)) },
        text = {
            OutlinedTextField(input, { if (it.length <= 4 && it.all(Char::isDigit)) input = it },
                singleLine = true, isError = input.isNotEmpty() && next == null, label = { Text("1 – $maximum") },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { next?.let(go) }))
        },
        confirmButton = { TextButton({ next?.let(go) }, enabled = next != null) { Text(stringResource(R.string.desk_pdf_go)) } },
        dismissButton = { TextButton(close) { Text(uiText("Cancel")) } })
}

@Composable
private fun ColumnScope.CanvasInspectionViewport(
    source: CanvasMediaSource, markup: String, page: Int, transform: CanvasInspectionTransform,
    resize: (IntSize) -> Unit, transformChanged: (CanvasInspectionTransform) -> Unit, loaded: (Int) -> Unit,
    viewport: IntSize, aspect: Float, updateAspect: (Float) -> Unit,
) {
    val liveTransform by rememberUpdatedState(transform)
    val sourceKey = listOf(source, markup)
    val zoomDescription = stringResource(R.string.canvas50_zoom_level, (transform.scale * 100).roundToInt())
    Box(Modifier.fillMaxWidth().weight(1f).onSizeChanged(resize)
        .clipToBounds().testTag("canvas-inspection-viewport")
        .semantics { stateDescription = zoomDescription }) {
        val width = viewport.width.toFloat()
        val height = viewport.height.toFloat()
        LaunchedEffect(width, height, aspect) {
            transformChanged(transformCanvasInspection(liveTransform, width, height, aspect))
        }
        Box(Modifier.fillMaxSize().pointerInput(sourceKey, page, width, height, aspect) {
            detectTransformGestures { center, pan, zoom, _ ->
                transformChanged(transformCanvasInspection(liveTransform, width, height, aspect, zoom,
                    pan.x, pan.y, center.x - width / 2, center.y - height / 2))
            }
        }) {
            val mediaModifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = transform.scale; scaleY = transform.scale
                translationX = transform.x; translationY = transform.y
            }
            if (source.attachment != null) WorkspaceAttachmentPreview(source.attachment, mediaModifier,
                maxDimension = 1536, inspectable = false, onAspectRatio = updateAspect)
            else if (source.file?.isCanvasPreviewAvailable() == true) CanvasAnnotatedFilePreview(source.file, markup, mediaModifier,
                page = page, maxDimension = 1536,
                onPageCount = loaded, onAspectRatio = updateAspect)
        }
    }
}

@Composable
internal fun CanvasZoomControls(
    scale: Float, outLabel: String, inLabel: String, fitLabel: String,
    onZoomOut: () -> Unit, onZoomIn: () -> Unit, onFit: () -> Unit, modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onZoomOut, enabled = scale > 1f) {
            HaloIcon(R.drawable.halo_control_zoom_out, outLabel)
        }
        Text(stringResource(R.string.notebook_zoom_percent, (scale * 100).roundToInt()),
            Modifier.widthIn(min = 60.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.labelLarge)
        IconButton(onClick = onZoomIn, enabled = scale < 4f) {
            HaloIcon(R.drawable.halo_ic_zoom_in, inLabel)
        }
        IconButton(onClick = onFit, enabled = scale > 1f) {
            HaloIcon(R.drawable.halo_ic_fit_all, fitLabel)
        }
    }
}
