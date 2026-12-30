package com.halo.app.cross

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import com.halo.app.ui.instruments.EditorStrip
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.toolkit.*
import kotlinx.coroutines.*

internal data class PageMasks(
    val areas: List<Rect> = emptyList(),
    val included: Boolean = true,
    val reviewed: Boolean = false,
    val past: List<List<Rect>> = emptyList(),
    val future: List<List<Rect>> = emptyList()
) {
    fun edit(next: List<Rect>): PageMasks {
        if (areas == next) return this
        require(next.size <= 256)
        return copy(areas = next, reviewed = false, past = (past + listOf(areas)).takeLast(30), future = emptyList())
    }

    fun undo() = if (past.isEmpty()) this else copy(areas = past.last(), past = past.dropLast(1),
        future = future + listOf(areas), reviewed = false)
    fun redo() = if (future.isEmpty()) this else copy(areas = future.last(), future = future.dropLast(1),
        past = past + listOf(areas), reviewed = false)
    fun include(value: Boolean) = copy(included = value,reviewed = false)
}

internal fun reviewedPaper(source: List<Bitmap>, pages: List<PageMasks>, limit: Int = 0, archive: ImageOnlyPdf.Archive? = null, verify: () -> Unit): ByteArray {
    require(pages.size == source.size && pages.size in 1..SCAN_PAGE_LIMIT)
    require(limit in listOf(0, 900, 1200, 1500))
    val selected = pages.indices.filter { pages[it].included }
    require(selected.isNotEmpty() && selected.all { pages[it].reviewed })
    val reduce = selected.sumOf { source[it].width.toLong()*source[it].height } > 22_000_000L
    val bytes = ImageOnlyPdf.writePages(selected.size, archive) { position ->
        verify()
        val index = selected[position]
        val image = source[index]
        val bounds = Rect(0,0,image.width,image.height)
        require(pages[index].areas.all { !it.isEmpty && bounds.contains(it) })
        val masked = flattenPage(image,pages[index].areas)
        val edge = if (limit == 0 && reduce) 1500 else limit
        val scale = edge.toDouble() / maxOf(masked.width, masked.height)
        if (edge > 0 && scale < 1.0) {
            val scaled = Bitmap.createScaledBitmap(masked, (masked.width * scale).toInt().coerceAtLeast(1),
                (masked.height * scale).toInt().coerceAtLeast(1), true)
            if (scaled !== masked) masked.recycle()
            scaled
        } else masked
    }
    verify()
    return bytes
}

@Composable
internal fun PaperPrivacyButton(paper: ScanPaperTextDraft, initial: Int, originals: Set<android.net.Uri>) {
    var open by remember(paper) { mutableStateOf(false) }
    OutlinedButton({ open = true },Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(uiText("Redact multiple pages") + " · " + paper.pages.size)
    }
    if (open) key(paper) { PaperPrivacyReview(paper,initial,originals) { open = false } }
}

/** Retained only by the open editor that owns the exact decoded page set. */
internal class PaperEdits(count: Int, first: Int, compact: Boolean = false, archival: Boolean = false) {
    val pages = mutableStateOf(List(count) { PageMasks() })
    val selected = mutableIntStateOf(first.coerceIn(0, count - 1))
    val limit = mutableIntStateOf(if (compact) 1200 else 0)
    val archive = mutableStateOf(archival)
    val keepAttempted = mutableStateOf(false)
}

internal class FilePaperReview(
    val labels: List<Int>,
    val edits: PaperEdits,
    val verify: () -> Unit,
    val boundary: suspend () -> Unit,
    val keep: suspend (bytes: ByteArray, included: List<Int>, archival: Boolean, masked: Boolean) -> Unit,
)

@Composable
internal fun PaperPrivacyReview(
    paper: ScanPaperTextDraft, initial: Int, originals: Set<android.net.Uri>,
    compactCopy: Boolean = false, archival: Boolean = false, fileReview: FilePaperReview? = null, close: () -> Unit,
) {
    val context = LocalContext.current
    val labels = fileReview?.labels ?: paper.pages.indices.map { it + 1 }
    require(labels.size == paper.pages.size)
    val pause = Graph.haloPause
    val grant = remember { runCatching { HaloRecordAuthority.current(pause) }.getOrNull() }
    fun verify() {
        fileReview?.verify?.invoke()
        check(paper.unchanged())
        requireNotNull(grant).verify(context,pause)
    }
    val scope = rememberCoroutineScope()
    val retained = fileReview?.edits ?: remember(paper) {
        PaperEdits(paper.pages.size, initial, compactCopy, archival)
    }
    var pages by retained.pages
    var selected by retained.selected
    var job by remember { mutableStateOf<Job?>(null) }
    var current by remember { mutableIntStateOf(0) }
    var suggestions by remember { mutableStateOf<List<PagePrivacy>?>(null) }
    var archive by retained.archive
    var limit by retained.limit
    var output by remember { mutableStateOf<ByteArray?>(null) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var keepAttempted by retained.keepAttempted
    var discard by remember { mutableStateOf(false) }
    val active = pages[selected]
    val finding = suggestions?.get(selected)
    val pending = pages.indices.filter { pages[it].included && !pages[it].reviewed }
    val count = pages.count { it.included }
    val busy = job != null || saving
    val strip = rememberLazyListState()
    fun change(updated: PageMasks) {
        if (busy) return
        output = null
        failed = false
        pages = pages.toMutableList().apply { set(selected,updated) }
    }
    fun dismiss() {
        if (busy) return
        if (pages.any { it.areas.isNotEmpty() || !it.included }) discard = true else close()
    }
    fun work(action: suspend () -> Unit) {
        if (busy) return
        failed = false
        job = scope.launch(start = CoroutineStart.LAZY) {
            try { verify(); action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            catch (_: OutOfMemoryError) { failed = true }
            finally { current = 0; job = null }
        }
        job?.start()
    }
    val scroll = rememberScrollState()
    LaunchedEffect(selected) {
        strip.scrollToItem(selected)
        scroll.scrollTo(0)
    }
    Dialog(::dismiss,properties = DialogProperties(usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (archive) R.string.editor_pdf_archive else R.string.editor_pdf_mask),Modifier.weight(1f),style = MaterialTheme.typography.titleLarge)
                    TextButton(::dismiss,enabled = !busy, modifier = Modifier.weight(1f, fill = false)) {
                        Text(if (fileReview != null) stringResource(R.string.editor_pdf_return) else uiText("Close"))
                    }
                }
                val prepared = output
                if (prepared != null) {
                    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                        val included = pages.indices.filter { pages[it].included }.map { labels[it] }
                        ImagePdfPreview(prepared, included, saving = busy, onBack = { output = null }) {
                            if (fileReview != null) {
                                Button(onClick = {
                                    if (!keepAttempted) work {
                                        keepAttempted = true
                                        fileReview.keep(prepared, included, archive,
                                            pages.any { it.included && it.areas.isNotEmpty() })
                                    }
                                }, enabled = !busy && !keepAttempted, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    Text(stringResource(R.string.editor_pdf_keep_local))
                                }
                                if (failed || keepAttempted && job == null) {
                                    Text(stringResource(R.string.editor_pdf_write_check), color = MaterialTheme.colorScheme.error)
                                }
                            }
                            if (job != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else ExportCopy(prepared, if (archive) "Halo-archive.pdf" else "Halo-reviewed.pdf",
                                "application/pdf", originals = originals,
                                label = if (archive) stringResource(R.string.editor_pdf_archive_save) else uiText("Save a copy"),
                                checkSource = ::verify, onBusy = { saving = it },
                                checkBoundary = { fileReview?.boundary?.invoke() })
                        }
                    }
                    return@Column
                }
                LazyRow(state = strip,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(pages.size) { index ->
                        val state = pages[index]
                        FilterChip(index == selected,{ selected = index },enabled = !busy,
                            label = { Text(uiText("Page %d",labels[index]) + when {
                                !state.included -> "  −"
                                state.reviewed -> "  ✓"
                                else -> ""
                            }) })
                    }
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll),
                    horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    key(selected,active.included,busy) {
                        MarkImage(paper.pages[selected],Marking(active.areas),0) { rect ->
                            if (active.included && !busy && active.areas.size < 256) change(active.edit(active.areas + rect))
                        }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(active.included,{ change(active.include(!active.included)) },enabled = !busy,
                            label = { Text(uiText(if (active.included) "Included" else "Excluded")) })
                        key(selected) {
                            MaskInspectorButton(paper.pages[selected], active.areas, !busy && active.included) {
                                change(active.edit(it))
                            }
                        }
                        TextButton({ change(active.undo()) },enabled = !busy && active.included && active.past.isNotEmpty()) { Text(uiText("Undo")) }
                        TextButton({ change(active.redo()) }, enabled = !busy && active.included && active.future.isNotEmpty()) { Text(uiText("Redo")) }
                        TextButton({ change(active.edit(emptyList())) },enabled = !busy && active.included && active.areas.isNotEmpty()) { Text(uiText("Reset")) }
                    }
                    if (active.included) {
                        Text(stringResource(R.string.editor_mask_count, active.areas.size), style = MaterialTheme.typography.labelLarge)
                        Text(uiText("Drag over anything to hide. Check the whole image before saving."),style = MaterialTheme.typography.bodySmall)
                        if (finding != null) {
                            if (finding.unreadable || finding.missedLocations > 0) Text(
                                uiText("Some text could not be located. Check this page manually."),color = MaterialTheme.colorScheme.error)
                            Text(uiText("Suggested lines") + " · " + finding.boxes.size)
                            if (finding.boxes.isNotEmpty()) {
                                val all = (active.areas + finding.boxes).distinct()
                                FilledTonalButton({ change(active.edit(all)) },enabled = !busy && all != active.areas && all.size <= 256) {
                                    Text(uiText("Mask suggestions on this page"))
                                }
                                LazyRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(finding.boxes.size) { i ->
                                        val rect = finding.boxes[i]
                                        val applied = rect in active.areas
                                        FilterChip(applied,{
                                            change(active.edit(if (applied) active.areas - rect else active.areas + rect))
                                        },enabled = !busy && (applied || active.areas.size < 256),
                                            label = { Text(uiText("Line") + " " + (i+1) + " · y=" + rect.top) })
                                    }
                                }
                            }
                        }
                        if (suggestions == null || suggestions?.any { it.unreadable } == true) {
                            OutlinedButton({
                                work {
                                    val checked = paper.privacy { verify(); current = it }
                                    verify()
                                    suggestions = checked
                                    pages = pages.map { it.copy(reviewed = false) }
                                    output = null
                                }
                            },enabled = !busy) { Text(uiText("Find sensitive lines on all pages")) }
                        }
                    }
                    PdfFormatPicker(archive, !busy) { archive = it }
                    Text(stringResource(R.string.editor_pdf_quality), style = MaterialTheme.typography.labelLarge)
                    EditorStrip {
                        listOf(0, 1500, 1200, 900).forEach { size ->
                            FilterChip(limit == size, { limit = size }, enabled = !busy, label = {
                                Text(if (size == 0) uiText("Automatic") else stringResource(R.string.editor_pdf_reduce, size))
                            })
                        }
                    }
                    if (limit == 0 && pages.indices.filter { pages[it].included }.sumOf { paper.pages[it].width.toLong()*paper.pages[it].height } > 22_000_000L)
                        Text(uiText("Large pages will be reduced to 1500 pixels after masking."),style = MaterialTheme.typography.bodySmall)
                    if (failed) Text(uiText("Check access or include fewer pages."),color = MaterialTheme.colorScheme.error)
                }
                if (job != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (current > 0) uiText("Reading page %d of %d on this phone",current,pages.size)
                            else uiText("Preparing PDF"),Modifier.weight(1f))
                        TextButton({ job?.cancel() }) { Text(uiText("Stop")) }
                    }
                } else {
                    Text(uiText("Reviewed pages") + "  ${count-pending.size} / $count",style = MaterialTheme.typography.labelLarge)
                    if (pending.isEmpty()) {
                        Button({
                            val snapshot = pages
                            work {
                                fileReview?.boundary?.invoke()
                                val result = withContext(Dispatchers.Default) {
                                    val task = currentCoroutineContext()
                                    val mode = if (archive) ImageOnlyPdf.archive(context) else null
                                    reviewedPaper(paper.pages, snapshot, limit, mode) { task.ensureActive(); verify() }
                                }
                                verify()
                                check(snapshot == pages)
                                output = result
                            }
                        },Modifier.fillMaxWidth(),enabled = count > 0) { Text(uiText("Prepare PDF")) }
                    } else Button({
                        if (active.included && !active.reviewed) change(active.copy(reviewed = true))
                        val next = pending.firstOrNull { it > selected } ?: pending.firstOrNull { it != selected }
                        if (next != null) selected = next
                    },Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                        Text(uiText(if (active.included && !active.reviewed) "Mark page reviewed" else "Next unchecked page"))
                    }
                }
            }
        }
    }
    if (discard) AlertDialog(onDismissRequest = { discard = false },
        title = { Text(uiText("Discard page edits?")) },
        confirmButton = { TextButton(close) { Text(uiText("Discard")) } },
        dismissButton = { TextButton({ discard = false }) { Text(uiText("Cancel")) } })
}

@Composable
internal fun PdfFormatPicker(archive: Boolean, enabled: Boolean, choose: (Boolean) -> Unit) {
    EditorStrip {
        FilterChip(!archive, { choose(false) }, label = { Text("PDF") }, enabled = enabled)
        FilterChip(archive, { choose(true) }, label = { Text(stringResource(R.string.editor_pdf_archive)) }, enabled = enabled)
    }
    if (archive) Text(stringResource(R.string.editor_pdf_archive_info), style = MaterialTheme.typography.bodySmall)
}
