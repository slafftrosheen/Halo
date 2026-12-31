package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.cross.ExportCopy
import com.halo.app.cross.ImagePdfPreview
import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.context.CanvasPdfPlan
import com.halo.app.ui.workspace.WorkspaceExportButton
import com.halo.app.ui.workspace.WorkspaceContinueButton
import com.halo.app.ui.toolkit.SCAN_PAGE_LIMIT
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@Composable
internal fun CanvasPrintReview(model: CanvasEditorViewModel, state: CanvasEditorUiState,
    linkStyle: CanvasLinkStyle = CanvasLinkStyle.STRAIGHT, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val desk = model.printDesk
    val initial = desk.proof
    val frames = remember(state.nodes) { canvasPrintFrames(state) }
    val start = remember { frames.filter { it.id in state.selectedNodeIds }.ifEmpty { frames.take(1) } }
    var order by remember { mutableStateOf(initial?.ticket?.pages?.map { it.frame.id } ?: start.take(SCAN_PAGE_LIMIT).map { it.id }) }
    var pictures by remember { mutableStateOf(initial?.ticket?.images ?: true) }
    var lines by remember { mutableStateOf(initial?.ticket?.connectors ?: true) }
    var labels by remember { mutableStateOf(initial?.ticket?.linkLabels ?: false) }
    var archive by remember { mutableStateOf(initial?.archive ?: false) }
    var size by remember { mutableIntStateOf(initial?.ticket?.resolution ?: 1920) }
    var preparing by remember { mutableStateOf<Job?>(null) }
    var failed by remember { mutableStateOf(false) }
    var style by remember { mutableStateOf(initial?.ticket?.linkStyle ?: linkStyle) }
    val valid = order.isNotEmpty() && order.all { id -> frames.any { it.id == id } }
    val active = desk.proof
    val busy = desk.busy || preparing != null
    val selected = remember(state.nodes, order, valid) { if (valid) canvasPrintPages(state, order) else emptyList() }
    val posters = selected.count { it.frame.refObjectId != null }
    val hasCards = selected.any { it.frame.refObjectId == null }
    val titleOnly = selected.sumOf { page ->
        page.cards.count { card ->
            card.type in setOf(CanvasNodeType.IMAGE, CanvasNodeType.FILE) &&
                (!pictures || card.refObjectId?.let { state.printablePreview(it) } != true)
        }
    }
    fun back() {
        if (active == null) close() else { desk.reset(); failed = false }
    }
    EditorReview(stringResource(R.string.editor_print), ::back, if (active == null) stringResource(R.string.editor_print_prepare) else null,
        enabled = state.canEditBoard() && state.saveState == CanvasSaveState.SAVED && valid, busy = busy,
        onApply = {
            failed = false
            preparing = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    desk.prepare(CanvasPdfPlan(order, size, archive, pictures, lines, lines && labels, style.name),
                        expected = state)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { failed = true }
                catch (_: OutOfMemoryError) { failed = true }
                finally { preparing = null }
            }
            preparing?.start()
        }) {
        if (active != null) {
            CanvasPdfReview(model, state, active, busy, ::back)
        } else if (preparing != null) {
            Text(stringResource(R.string.editor_print_prepare))
            OutlinedButton({ preparing?.cancel() }) { Text(uiText("Cancel")) }
        } else {
            if (failed) Text(stringResource(R.string.editor_print_error), color = MaterialTheme.colorScheme.error)
            Text(stringResource(R.string.editor_print_pick, SCAN_PAGE_LIMIT), style = MaterialTheme.typography.bodyMedium)
            if (frames.isEmpty()) Text(stringResource(R.string.editor_print_need))
            if (order.isNotEmpty()) {
                Text(stringResource(R.string.editor_print_order) + "   " + order.size + " / " + SCAN_PAGE_LIMIT,
                    Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                order.forEachIndexed { index, id ->
                    val frame = frames.firstOrNull { it.id == id }
                    fun change(delta: Int) {
                        order = order.toMutableList().apply { add(index + delta, removeAt(index)) }
                    }
                    key(id) {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large) {
                            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${index + 1}   " + (frame?.let { canvasNodeLabel(it) } ?: stringResource(R.string.editor_changed)),
                                        Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    TextButton({ order = order - id }) { Text(uiText("Remove")) }
                                }
                                if (frame?.refObjectId != null) Text(stringResource(R.string.desk_print_poster),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                if (order.size > 1) EditorStrip {
                                    TextButton({ change(-1) }, enabled = index > 0) { Text(stringResource(R.string.editor_print_up)) }
                                    TextButton({ change(1) }, enabled = index < order.lastIndex) { Text(stringResource(R.string.editor_print_down)) }
                                }
                            }
                        }
                    }
                }
            }
            val candidates = frames.filterNot { it.id in order }
            if (candidates.isNotEmpty()) {
                Text(stringResource(R.string.editor_print_board), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                EditorResultPage(candidates) { frame ->
                    OutlinedButton({ order = order + frame.id }, modifier = Modifier.fillMaxWidth(),
                        enabled = order.size < SCAN_PAGE_LIMIT) { Text("+  " + canvasNodeLabel(frame)) }
                }
            }
            com.halo.app.cross.PdfFormatPicker(archive, !busy) { archive = it }
            Text(stringResource(R.string.editor_print_size), style = MaterialTheme.typography.labelLarge)
            EditorStrip {
                listOf(1080, 1920, 2560).forEach { px ->
                    FilterChip(size == px, { size = px }, label = { Text("$px px") })
                }
            }
            if (posters > 0) Text(stringResource(R.string.desk_poster_count, posters), style = MaterialTheme.typography.bodySmall)
            if (hasCards) Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(pictures, { pictures = it }, Modifier.semantics { contentDescription = context.getString(R.string.editor_print_images) })
                Text(stringResource(R.string.editor_print_images), Modifier.padding(start = 12.dp))
            }
            if (hasCards) Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(lines, { lines = it }, Modifier.semantics { contentDescription = context.getString(R.string.editor_print_lines) })
                Text(stringResource(R.string.editor_print_lines), Modifier.padding(start = 12.dp))
            }
            if (hasCards && lines) EditorStrip {
                CanvasLinkStyle.entries.forEach { option ->
                    FilterChip(style == option, { style = option }, label = { Text(stringResource(option.label)) })
                }
            }
            if (hasCards && lines) Row(verticalAlignment = Alignment.CenterVertically) {
                val caption = stringResource(R.string.desk_print_connections)
                Switch(labels, { labels = it }, Modifier.semantics { contentDescription = caption })
                Text(caption, Modifier.weight(1f).padding(start = 12.dp))
            }
            if (titleOnly > 0) Text(stringResource(R.string.editor_print_linked, titleOnly), color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.editor_print_info), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CanvasPdfReview(model: CanvasEditorViewModel, state: CanvasEditorUiState,
    current: CanvasPdfProof, busy: Boolean, back: () -> Unit) {
    val desk = model.printDesk
    val ticket = current.ticket
    val scope = rememberCoroutineScope()
    var stale by remember(current) { mutableStateOf(false) }
    var failed by remember(current) { mutableStateOf(false) }
    LaunchedEffect(current) {
        for ((_, page) in ticket.posters) launch {
            try {
                Graph.studioService.projects.observe(page.projectId).collectLatest { project ->
                    if (project?.revision != page.revision) stale = true
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { stale = true }
        }
    }
    LaunchedEffect(current, state.saveState) {
        try { desk.check(current) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { stale = true }
    }
    if ((stale || !ticket.current(state)) && !busy) {
        Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        OutlinedButton(back) { Text(stringResource(R.string.desk_print_edit)) }
        return
    }
    ImagePdfPreview(current.bytes, ticket.pages.indices.map { it + 1 }, saving = busy, onBack = back,
        backLabel = stringResource(R.string.desk_print_edit),
        labelForSource = { page -> "$page  " + ticket.pages[page - 1].frame.readableText().take(32) }) {
        LaunchedEffect(current) { current.reviewed = true }
        val saved = current.saved
        if (saved != null) {
            Text(saved.displayName, style = MaterialTheme.typography.titleMedium)
            WorkspaceExportButton(saved)
            WorkspaceContinueButton(saved.objectId.value, saved.version)
        } else {
            if (current.fits) Button({
                if (!desk.busy) scope.launch {
                    failed = false
                    try { desk.save(current) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                }
            }, Modifier.fillMaxWidth(), enabled = !busy && current.reviewed) {
                Text(stringResource(R.string.desk_keep_pdf))
            } else Text(stringResource(R.string.desk_pdf_large), style = MaterialTheme.typography.bodySmall)
            if (failed) Text(stringResource(R.string.desk_pdf_interrupted), color = MaterialTheme.colorScheme.error)
            if (!desk.saving) ExportCopy(current.bytes,
                if (current.archive) "Halo-Canvas-archive.pdf" else "Halo-Canvas.pdf", "application/pdf",
                originals = ticket.originals,
                label = if (current.archive) stringResource(R.string.editor_pdf_archive_save) else uiText("Save a copy"),
                onBusy = { desk.external = it }, checkSource = {
                    check(!desk.saving && desk.proof === current && ticket.current(model.uiState.value))
                }, checkBoundary = { desk.check(current) })
        }
    }
}
