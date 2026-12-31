package com.halo.app.ui.workspace

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import com.halo.app.ui.screens.notebook.InkWorkspace
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.screens.notebook.CanvasInkSurface
import com.halo.app.ui.screens.notebook.InkMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

@Composable
internal fun StudioInkDialog(service: StudioService, session: StudioInkSession,
    onSaveCopy: () -> Unit, onDismiss: (Boolean) -> Unit, initialMode: InkMode = InkMode.DRAW,
    turning: Boolean = false, actionFailed: Boolean = false, onFrame: ((StudioStackEdit) -> Unit)? = null,
    reference: @Composable BoxScope.() -> Unit = {}) {
    // Freeze the input owner's initial state. Background Room emissions must not reset a contact in progress.
    val scope = rememberCoroutineScope()
    val project = session.initial
    val layer = requireNotNull(project.session.current.layers.find { it.id == session.layerId })
    val startingInk = remember(session) { session.currentInk }
    var previewInk by remember(session) { mutableStateOf(startingInk) }
    val failed by session.failed.collectAsStateWithLifecycle()
    val delayed by session.delayed.collectAsStateWithLifecycle()
    var confirmDiscard by remember(session) { mutableStateOf(false) }
    fun close() {
        if (turning) return
        if (session.failed.value) confirmDiscard = true else onDismiss(false)
    }
    var selectionJob by remember(session) { mutableStateOf<Job?>(null) }
    var previewFailed by remember(session) { mutableStateOf(false) }
    val background by produceState<Bitmap?>(null, session) {
        try { value = service.inkBackdrop(project.session.current, layer) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { previewFailed = true }
        catch (_: OutOfMemoryError) { previewFailed = true }
    }
    DisposableEffect(session) {
        service.attachInkSelectionOwner(project.id, session.ownerToken)
        onDispose { selectionJob?.cancel(); service.detachInkSelectionOwner(session.ownerToken) }
    }
    // The renderer may still hold published pixels after this composition leaves.
    var symmetryPreview by remember(session) { mutableStateOf(false) }
    InkWorkspace(layer.name, secure = true, onDismiss = ::close, actions = {
        TextButton(onClick = ::close, enabled = !turning) { Text(stringResource(R.string.studio_close)) }
        if (!failed && !previewFailed && onFrame != null && layer.group?.cel == layer.id) {
            FrameShortcuts(project.session.current, layer, !turning && background != null, onFrame)
        }
        if (failed) TextButton(onClick = onSaveCopy, enabled = !turning) { Text(stringResource(R.string.studio_save_as)) }
        if (layer.symmetry != null) FilterChip(symmetryPreview, { symmetryPreview = !symmetryPreview },
            label = { Text(com.halo.app.language.uiText("Symmetry preview")) })
    }) { expanded ->
        if (turning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (failed) Text(stringResource(R.string.studio_failed_ink), color = MaterialTheme.colorScheme.error)
        if (delayed && !failed) Text(stringResource(R.string.desk_ink_wait))
        if (actionFailed && !turning) Text(stringResource(R.string.desk_ink_retry), color = MaterialTheme.colorScheme.error)
        when {
            previewFailed -> Text(stringResource(R.string.studio_preview_error), color = MaterialTheme.colorScheme.error)
            background == null -> CircularProgressIndicator()
            else -> Box(if (expanded) Modifier.weight(1f) else Modifier) {
                CanvasInkSurface(initial = startingInk, onChanged = { encoded ->
                    session.submit(encoded)
                    if (layer.symmetry != null) previewInk = encoded
                }, background = background?.asImageBitmap(),
                selectionOwnerId = project.id, selectionPageId = layer.id, selectionBaseRevision = project.revision.toString(),
                strokeColor = Color(layer.color), strokeWidthFraction = service.inkWidthFraction(project.session.current, layer),
                initialMode = initialMode, readOnly = turning || failed,
                hardPencil = layer.pencil,
                showBrushes = true, brushChoice = session.brush, immersive = expanded,
                onSelectionChanged = { context ->
                    selectionJob?.cancel()
                    if (context == null) service.clearSelection(project.id, session.ownerToken)
                    else selectionJob = scope.launch {
                        if (!session.awaitPersisted() || !service.publishSelection(project.id, layer.id, project.revision,
                                session.ownerToken, context, session.persistedRevision))
                            service.clearSelection(project.id, session.ownerToken)
                    }
                })
                reference()
            }
        }
        if (symmetryPreview && layer.symmetry != null) {
            StudioSymmetryPreview(service, project.session.current, layer.copy(ink = previewInk))
        }
    }
    if (confirmDiscard && failed) {
        StudioAlertDialog(onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.desk_ink_discard)) },
            text = { Text(stringResource(R.string.desk_ink_discard_detail)) },
            confirmButton = {
                TextButton({ confirmDiscard = false; onDismiss(true) }, enabled = !turning) {
                    Text(stringResource(R.string.desk_ink_leave), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton({ confirmDiscard = false }) { Text(stringResource(android.R.string.cancel)) }
            })
    }
}

/** Keep the drawing surface in charge of one contact at a time. Adjacent image and locked frames
 * remain available in the timeline but can never be opened as an editable pen page. */
@Composable
private fun FrameShortcuts(document: StudioDocument, layer: StudioLayer, enabled: Boolean,
    onFrame: (StudioStackEdit) -> Unit) {
    val group = requireNotNull(layer.group)
    val frames = document.members(group).filter { it.visible && it.opacity > 0 }
    val index = frames.indexOfFirst { it.id == layer.id }
    for (delta in listOf(-1, 1)) {
        val next = frames.getOrNull(index + delta)
        val allowed = next != null && next.kind == StudioLayerKind.INK && !next.editLocked
        val label = stringResource(if (delta < 0) R.string.desk_prev_frame else R.string.desk_next_frame)
        IconButton(onClick = {
            if (next != null) onFrame(StudioStackEdit.Frames(group.id, next.id, group.onion, group.fps))
        }, enabled = enabled && allowed, modifier = Modifier.size(48.dp)) {
            HaloIcon(if (delta < 0) R.drawable.halo_control_arrow_down else R.drawable.halo_control_arrow_up,
                if (next == null) label else "$label · ${next.name}")
        }
        if (delta < 0) Text("${index + 1}/${frames.size}", style = MaterialTheme.typography.labelLarge)
    }
    val name = stringResource(R.string.desk_frame_name, frames.size + 1)
    TextButton(onClick = {
        onFrame(StudioStackEdit.AddFrame(layer.id, studioCopyName(name, document.layers), duplicate = false))
    }, enabled = enabled && document.layers.size < StudioDocument.MAX_LAYERS,
        modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.desk_blank_frame)) }
}
