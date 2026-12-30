package com.halo.app.ui.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.cross.FilePaperReview
import com.halo.app.cross.PaperPrivacyReview
import com.halo.app.data.workspace.*
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.ui.screens.notebook.PdfPagePicture
import com.halo.app.ui.screens.notebook.PdfPageShelf
import com.halo.app.ui.toolkit.ScanPaperTextDraft
import kotlinx.coroutines.*

/** Page rasters and mask positions share one lifetime and the original authority check. */
internal class FilePdfSession(val file: WorkspaceFile, authority: () -> (() -> Unit)) {
    val guard = runCatching { authority().also { it() } }.getOrNull()
    val revoked = mutableStateOf(guard == null)
    val requested = mutableStateOf(false)
    val saved = mutableStateOf<WorkspaceFile?>(null)
    val focused = mutableIntStateOf(1)
    val order = mutableStateOf(PdfCopyOrder(listOf(PdfCopyPage(1))))
    val previous = mutableStateOf<List<PdfCopyOrder>>(emptyList())
    val range = mutableStateOf("1")
    val review = mutableStateOf<Pair<PdfCopyDraft, com.halo.app.cross.PaperEdits>?>(null)
}

@Composable
internal fun PdfCopyReview(
    session: FilePdfSession, state: WorkspaceFileToolsState, model: WorkspaceFileToolsViewModel,
    onPrepared: (WorkspaceFile) -> Unit, onClose: () -> Unit,
    onOpen: (WorkspaceFile) -> Unit, onExtract: () -> Unit,
) {
    val file = session.file
    val guard = session.guard
    val local = file.ownership == ContentOwnership.HALO_OWNED && file.sha256 != null
    val stale = file.objectId != state.file?.objectId || file.version == null || file.version != state.file?.version ||
        state.file?.availability !in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL)
    var revoked by session.revoked
    var requested by session.requested
    var saved by session.saved
    val title = stringResource(R.string.editor_pdf_desk)
    LaunchedEffect(guard) {
        if (guard != null) while (isActive) {
            if (runCatching { guard() }.isFailure) { session.review.value = null; revoked = true; break }
            delay(450)
        }
    }
    val output = saved
    val allowed = guard != null && !revoked && runCatching { guard.invoke() }.isSuccess
    when {
        !allowed || guard == null || stale && !state.busy -> EditorReview(title, onClose, busy = state.busy) {
            Text(stringResource(R.string.editor_pdf_changed), color = MaterialTheme.colorScheme.error)
            if (state.busy) TextButton(model::cancelOperation) { Text(uiText("Stop")) }
        }
        output != null -> EditorReview(title, onClose) {
            Text(output.displayName, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.editor_pdf_flat))
            Button({ onOpen(output) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.file52_open_saved)) }
        }
        !local -> EditorReview(title, onClose, stringResource(R.string.editor_pdf_prepare),
            enabled = file.sizeBytes == null || file.sizeBytes <= PDF_COPY_INPUT_LIMIT,
            busy = state.busy, onApply = {
                requested = true
                model.preparePdf(file, guard, onPrepared)
            }) {
            Text(file.displayName, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.editor_pdf_prep_hint))
            if (state.busy) TextButton(model::cancelOperation) { Text(uiText("Stop")) }
            if (requested && state.error || (file.sizeBytes ?: 0L) > PDF_COPY_INPUT_LIMIT)
                Text(stringResource(R.string.editor_pdf_retry), color = MaterialTheme.colorScheme.error)
            TextButton(onExtract, enabled = !state.busy) { Text(stringResource(R.string.file52_pdf_extract)) }
        }
        else -> PdfArrangePages(session, model, guard, onClose, onExtract, onSaved = {
            saved = it
            session.review.value = null
        })
    }
}

@Composable
private fun PdfArrangePages(
    session: FilePdfSession, model: WorkspaceFileToolsViewModel, guard: () -> Unit, close: () -> Unit,
    extract: () -> Unit, onSaved: (WorkspaceFile) -> Unit,
) {
    val file = session.file
    val source = remember { WorkspaceFileVersion(file.objectId.value, requireNotNull(file.version)) }
    val copies = model.tools.media.pdfCopies
    val scope = rememberCoroutineScope()
    var pages by remember { mutableIntStateOf(0) }
    var focused by session.focused
    var order by session.order
    var previous by session.previous
    var range by session.range
    var jump by remember { mutableStateOf("") }
    var review by session.review
    var failed by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<Job?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val busy = task != null
    val valid = CanvasPdfPageSelection.parse(range, pages) == order.numbers && order.pages.isNotEmpty()
    val index = order.numbers.indexOf(focused)
    val selected = order.pages.getOrNull(index)
    fun update(next: PdfCopyOrder, format: Boolean = true) {
        if (busy) return
        if (next != order) previous = (previous + order).takeLast(24)
        if (format) range = next.numbers.joinToString(", ")
        order = next
        failed = false
    }
    LaunchedEffect(reload) {
        try {
            guard()
            val count = model.tools.media.pdfPageCount(source)
            require(count in 1..1_000_000)
            guard()
            pages = count
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { pages = -1 }
    }
    val editor = review
    if (editor != null) {
        val (ready, edits) = editor
        val paper = remember(ready) {
            ScanPaperTextDraft(ready.images, ready::checkCurrent, { it.toString() }, "",
                filePrivacyGuard = { copies.validate(ready) })
        }
        PaperPrivacyReview(paper, index.coerceAtLeast(0), setOf(file.uri),
            fileReview = FilePaperReview(ready.order.numbers, edits, ready::checkCurrent,
                boundary = { copies.validate(ready, checkBytes = true) },
                keep = { bytes, included, archive, masked ->
                    onSaved(model.keepReviewedPdf(ready, bytes, included, archive, masked))
                })) { review = null }
        return
    }
    EditorReview(stringResource(R.string.editor_pdf_make), close, stringResource(R.string.editor_pdf_review_order),
        enabled = valid && pages > 0, busy = busy, onApply = {
            if (task == null && valid) {
                val captured = order
                task = scope.launch(start = CoroutineStart.LAZY) {
                    failed = false
                    try {
                        val ready = copies.prepare(source, captured, guard)
                        ensureActive()
                        guard()
                        review = ready to com.halo.app.cross.PaperEdits(ready.images.size, index.coerceAtLeast(0))
                    }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                    finally { task = null }
                }
                task?.start()
            }
        }) {
        Text(file.displayName, style = MaterialTheme.typography.titleSmall)
        if (pages <= 0) {
            if (pages == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
            else {
                Text(stringResource(R.string.editor_pdf_retry), color = MaterialTheme.colorScheme.error)
                TextButton({ pages = 0; reload++ }) { Text(uiText("Retry")) }
            }
            return@EditorReview
        }
        Text(stringResource(R.string.editor_pdf_pick), style = MaterialTheme.typography.bodySmall)
        if (busy) TextButton({ task?.cancel() }) { Text(uiText("Stop")) }
        if (failed) Text(stringResource(R.string.editor_pdf_retry), color = MaterialTheme.colorScheme.error)
        PdfPageShelf(file, pages, focused, order.numbers, !busy) { focused = it }
        EditorStrip {
            Text(stringResource(R.string.capture_page_count, focused, pages), style = MaterialTheme.typography.titleSmall)
            OutlinedButton({ update(order.toggle(focused)) }, enabled = !busy &&
                (selected != null || order.pages.size < CanvasPdfPageSelection.MAX_PAGES)) {
                Text(stringResource(if (selected != null) R.string.editor_pdf_exclude else R.string.editor_pdf_select, focused))
            }
            if (selected != null) OutlinedButton({ update(order.rotate(focused)) }, enabled = !busy) {
                Text(stringResource(R.string.editor_pdf_rotate))
            }
        }
        PdfPagePicture(file, focused, Modifier.fillMaxWidth().height(220.dp), selected?.quarterTurns ?: 0)
        if (pages > 6) {
            val location = jump.toIntOrNull()?.takeIf { it in 1..pages }
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                HaloTextField(jump, { jump = it.filter(Char::isDigit).take(7) }, VoiceFieldKind.NUMBER,
                    modifier = Modifier.weight(1f), enabled = !busy, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.editor_pdf_jump)) })
                TextButton({ location?.let { focused = it; jump = "" } }, enabled = !busy && location != null) {
                    Text(uiText("Go"))
                }
            }
        }
        HorizontalDivider()
        Text(stringResource(R.string.editor_pdf_order, order.pages.size), style = MaterialTheme.typography.titleMedium)
        EditorStrip {
            order.pages.forEach { step ->
                FilterChip(step.page == focused, { focused = step.page }, enabled = !busy,
                    label = { Text(stringResource(R.string.editor_pdf_rotation, step.page, step.quarterTurns * 90)) })
            }
        }
        EditorStrip {
            OutlinedButton({ update(order.move(focused, -1)) }, enabled = !busy && index > 0) {
                Text(stringResource(R.string.editor_pdf_before))
            }
            OutlinedButton({ update(order.move(focused, 1)) }, enabled = !busy && index in 0 until order.pages.lastIndex) {
                Text(stringResource(R.string.editor_pdf_after))
            }
            TextButton({
                previous.lastOrNull()?.let { undo ->
                    previous = previous.dropLast(1)
                    order = undo
                    range = undo.numbers.joinToString(", ")
                    failed = false
                }
            }, enabled = !busy && previous.isNotEmpty()) { Text(uiText("Undo")) }
        }
        HaloTextField(range, { value ->
            range = value.filter { it.isDigit() || it in ",-– " }.take(90)
            if (range.isBlank()) update(PdfCopyOrder(), format = false)
            else CanvasPdfPageSelection.parse(range, pages)?.let { numbers ->
                update(order.arrange(numbers), format = false)
                focused = numbers.last()
            }
        }, VoiceFieldKind.STRUCTURED, Modifier.fillMaxWidth(), singleLine = true, enabled = !busy, isError = !valid,
            label = { Text(stringResource(R.string.editor_pdf_range)) })
        if (!valid) Text(stringResource(R.string.editor_pdf_pick_error), color = MaterialTheme.colorScheme.error)
        else Text(stringResource(R.string.editor_pdf_max, order.maxEdge), style = MaterialTheme.typography.bodySmall)
        TextButton(extract, enabled = !busy) { Text(stringResource(R.string.file52_pdf_extract)) }
    }
}
