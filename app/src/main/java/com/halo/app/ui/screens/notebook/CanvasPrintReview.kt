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
import com.halo.app.ui.toolkit.HaloRecordAuthority
import com.halo.app.ui.toolkit.SCAN_PAGE_LIMIT
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun CanvasPrintReview(model: CanvasEditorViewModel, state: CanvasEditorUiState, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val frames = remember(state.nodes) { canvasPrintFrames(state) }
    val start = remember { frames.filter { it.id in state.selectedNodeIds }.ifEmpty { frames.take(1) } }
    var order by remember { mutableStateOf(start.take(SCAN_PAGE_LIMIT).map { it.id }) }
    var pictures by remember { mutableStateOf(true) }
    var lines by remember { mutableStateOf(true) }
    var archive by remember { mutableStateOf(false) }
    var size by remember { mutableIntStateOf(1920) }
    var preparing by remember { mutableStateOf<Job?>(null) }
    var copying by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var proof by remember { mutableStateOf<Pair<CanvasPrintTicket, ByteArray>?>(null) }
    val valid = order.isNotEmpty() && order.all { id -> frames.any { it.id == id } }
    val active = proof
    val busy = copying || preparing != null
    val selected = remember(state.nodes, order, valid) { if (valid) canvasPrintPages(state, order) else emptyList() }
    val titleOnly = selected.sumOf { page ->
        page.cards.count { card ->
            card.type in setOf(CanvasNodeType.IMAGE, CanvasNodeType.FILE) &&
                (!pictures || card.refObjectId?.let { state.printablePreview(it) } != true)
        }
    }
    EditorReview(stringResource(R.string.editor_print), close, if (active == null) stringResource(R.string.editor_print_prepare) else null,
        enabled = state.canEditBoard() && state.saveState == CanvasSaveState.SAVED && valid, busy = busy,
        onApply = {
            failed = false
            preparing = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    val authority = HaloRecordAuthority.current(Graph.haloPause)
                    authority.verify(context, Graph.haloPause)
                    val ticket = model.printTicket(state, order, pictures, lines, size)
                    val bytes = ticket.render(context, model::printAttachment, archive) {
                        authority.verify(context, Graph.haloPause)
                        model.checkPrintTicket(ticket)
                    }
                    authority.verify(context, Graph.haloPause)
                    proof = ticket to bytes
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { failed = true }
                catch (_: OutOfMemoryError) { failed = true }
                finally { preparing = null }
            }
            preparing?.start()
        }) {
        if (active != null) {
            val (ticket, bytes) = active
            if (!ticket.current(state) && !copying) {
                Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
                OutlinedButton({ proof = null }) { Text(stringResource(R.string.editor_pdf_back)) }
            } else {
                ImagePdfPreview(bytes, ticket.pages.indices.map { it + 1 }, saving = copying, onBack = { proof = null },
                    labelForSource = { page -> "$page  " + ticket.pages[page - 1].frame.readableText().take(32) }) {
                    ExportCopy(bytes, if (archive) "Halo-Canvas-archive.pdf" else "Halo-Canvas.pdf", "application/pdf",
                        originals = ticket.originals, label = if (archive) stringResource(R.string.editor_pdf_archive_save) else uiText("Save a copy"),
                        onBusy = { copying = it }, checkSource = { check(ticket.current(model.uiState.value)) },
                        checkBoundary = { model.checkPrintTicket(ticket) })
                }
            }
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(pictures, { pictures = it }, Modifier.semantics { contentDescription = context.getString(R.string.editor_print_images) })
                Text(stringResource(R.string.editor_print_images), Modifier.padding(start = 12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(lines, { lines = it }, Modifier.semantics { contentDescription = context.getString(R.string.editor_print_lines) })
                Text(stringResource(R.string.editor_print_lines), Modifier.padding(start = 12.dp))
            }
            if (titleOnly > 0) Text(stringResource(R.string.editor_print_linked, titleOnly), color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.editor_print_info), style = MaterialTheme.typography.bodySmall)
        }
    }
}
