package com.halo.app.ui.toolkit

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorCompare
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import kotlinx.coroutines.*
import kotlin.math.roundToInt

internal enum class ScanPanel { EDGES, CORRECTION, FILTER, READ }

internal data class ScanCorrectionRequest(val input: ScanPageInput, val panel: ScanPanel)
internal data class ScanPageResult(val image: Bitmap, val lines: List<HaloScanLine>?)
internal data class ScanPageUndo(val prior: Bitmap, val after: Bitmap, val isUndo: Boolean = true)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScanPageInspector(
    request: ScanCorrectionRequest, current: Bitmap?, ready: Boolean,
    close: () -> Unit, apply: (ScanPageResult) -> Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val adult = remember { runCatching { requireAdultToolkit(context) }.getOrNull() }
    val session = request.input
    var recipe by remember { mutableStateOf(ScanPageCorrection()) }
    var tab by remember { mutableStateOf(request.panel) }
    var busy by remember { mutableStateOf(false) }
    var error by remember(recipe) { mutableStateOf(false) }
    var sampled by remember(recipe) { mutableStateOf<ScanPageResult?>(null) }
    val latest by rememberUpdatedState(current)
    val canWrite by rememberUpdatedState(ready)
    val valid = ready && session.matches(current) && adult != null
    fun verify() {
        check(canWrite && session.matches(latest) && !Graph.isHaloPaused())
        requireAdultToolkit(context, requireNotNull(adult))
    }
    val preview by key(recipe) {
        produceState<Bitmap?>(null) {
            val edit = recipe
            try {
                delay(85)
                verify()
                val bitmap = withContext(Dispatchers.Default) { edit.render(session.source, 920) }
                verify()
                value = bitmap
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = true }
            catch (_: OutOfMemoryError) { error = true }
        }
    }
    fun perform(read: Boolean) {
        if (!valid || busy) return
        val edit = recipe
        busy = true
        error = false
        scope.launch {
            try {
                verify()
                val result = sampled ?: run {
                    val full = withContext(Dispatchers.Default) { edit.render(session.source) }
                    verify()
                    ScanPageResult(full, if (read) scanPaperFrameText(full) { verify() } else null)
                }
                verify()
                check(edit == recipe)
                if (read) {
                    sampled = result
                    tab = ScanPanel.READ
                } else if (apply(result)) close() else error = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = true }
            catch (_: OutOfMemoryError) { error = true }
            finally { busy = false }
        }
    }
    val changed = recipe != ScanPageCorrection()
    val hasText = sampled?.lines?.isNotEmpty() == true
    EditorReview(stringResource(R.string.editor_scan_page), close,
        confirm = if (hasText && !changed) stringResource(R.string.editor_scan_preview_text) else stringResource(R.string.editor_scan_apply),
        enabled = valid && preview != null && (changed || hasText), busy = busy, onApply = { perform(false) }) {
        val (w, h) = recipe.size(session.source)
        EditorCompare { after ->
            val image = if (after) preview else session.source
            Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) {
                if (image != null) Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else if (!error) CircularProgressIndicator()
            }
            Text(if (after) "$w × $h" else "${session.source.width} × ${session.source.height}",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        EditorStrip {
            ScanPanel.entries.forEach { panel ->
                val label = when (panel) {
                    ScanPanel.EDGES -> R.string.editor_scan_edges
                    ScanPanel.CORRECTION -> R.string.editor_scan_correct
                    ScanPanel.FILTER -> R.string.editor_scan_filter
                    ScanPanel.READ -> R.string.editor_scan_ocr
                }
                FilterChip(tab == panel, { tab = panel }, enabled = !busy, label = { Text(stringResource(label)) })
            }
        }
        when (tab) {
            ScanPanel.EDGES -> {
                @Composable fun edges(label: Int, from: Int, to: Int, change: (Int, Int) -> Unit) {
                    Text(stringResource(label) + "  ·  ${from / 10f}% – ${to / 10f}%", style = MaterialTheme.typography.labelLarge)
                    RangeSlider(value = from.toFloat()..to.toFloat(), onValueChange = { v ->
                        val low = v.start.roundToInt().coerceIn(0, 900)
                        val high = v.endInclusive.roundToInt().coerceIn(100, 1000)
                        if (low != from) change(minOf(low, high - 100), high)
                        else change(low, maxOf(high, low + 100))
                    }, enabled = !busy, valueRange = 0f..1000f)
                }
                edges(R.string.editor_scan_horiz, recipe.left, recipe.right) { l, r -> recipe = recipe.copy(left = l, right = r) }
                edges(R.string.editor_scan_vert, recipe.top, recipe.bottom) { t, b -> recipe = recipe.copy(top = t, bottom = b) }
            }
            ScanPanel.CORRECTION -> {
                Text(stringResource(R.string.editor_scan_correct) + "  ·  ${recipe.tilt / 10f}°")
                Slider(recipe.tilt.toFloat(), { recipe = recipe.copy(tilt = it.roundToInt()) },
                    enabled = !busy, valueRange = -150f..150f)
                Text(stringResource(R.string.editor_scan_bend) + "  ·  ${recipe.bow / 10f}%")
                Slider(recipe.bow.toFloat(), { recipe = recipe.copy(bow = it.roundToInt()) },
                    enabled = !busy, valueRange = -120f..120f)
            }
            ScanPanel.FILTER -> EditorStrip {
                ScanPaperFilter.entries.forEach { filter ->
                    FilterChip(recipe.filter == filter, { recipe = recipe.copy(filter = filter) },
                        enabled = !busy, label = { Text(uiText(filter.label)) })
                }
            }
            ScanPanel.READ -> {
                val text = sampled?.lines?.toScanTranscription()
                if (text == null) FilledTonalButton({ perform(true) }, enabled = valid && preview != null && !busy) {
                    Text(stringResource(R.string.editor_scan_ocr_again))
                } else if (text.isBlank()) Text(stringResource(R.string.editor_scan_no_text))
                else SelectionContainer {
                    Text(text, Modifier.heightIn(max = 164.dp).verticalScroll(rememberScrollState()))
                }
            }
        }
        EditorStrip {
            TextButton({ recipe = ScanPageCorrection(); sampled = null }, enabled = !busy && (changed || sampled != null)) {
                Text(uiText("Reset"))
            }
            if (tab != ScanPanel.READ) TextButton({ perform(true) }, enabled = valid && preview != null && !busy) {
                Text(stringResource(R.string.editor_scan_ocr))
            }
        }
        if (!valid || error) Text(stringResource(if (valid) R.string.editor_scan_failed else R.string.editor_changed),
            color = MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun ScanPageRail(
    pages: List<Bitmap>, active: Int?, enabled: Boolean, select: (Int) -> Unit,
    add: () -> Unit, edit: () -> Unit, organize: () -> Unit, undo: (() -> Unit)?, redo: Boolean,
) {
    val scroll = rememberLazyListState()
    LaunchedEffect(active, pages.size) { if (active != null) scroll.animateScrollToItem((active - 1).coerceAtLeast(0)) }
    LazyRow(Modifier.fillMaxWidth(), state = scroll, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(pages) { index, image -> ScanTile(image, index, active == index, enabled, { select(index) }) }
    }
    EditorStrip {
        if (active != null) {
            FilledTonalButton(edit, enabled = enabled) { Text(stringResource(R.string.editor_scan_page)) }
            if (undo != null) OutlinedButton(undo, enabled = enabled) {
                Text(stringResource(if (redo) R.string.editor_scan_restore else R.string.editor_scan_undo))
            }
            if (scanHasRoom(pages.size)) TextButton(add, enabled = enabled) { Text(stringResource(R.string.capture_add_page)) }
            TextButton(organize, enabled = enabled) { Text(stringResource(R.string.capture_organize_pages)) }
        } else Text(stringResource(R.string.capture_view_pages, pages.size), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ScanTile(bitmap: Bitmap, index: Int, chosen: Boolean, enabled: Boolean, click: () -> Unit) {
    val label = stringResource(R.string.capture_page, index + 1)
    Surface(selected = chosen, onClick = click, enabled = enabled, shape = MaterialTheme.shapes.medium,
        border = if (chosen) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.semantics { contentDescription = label }) {
        Column(Modifier.width(75.dp).padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(bitmap.asImageBitmap(), null, Modifier.size(58.dp))
            Text((if (chosen) "✓  " else "") + (index + 1), style = MaterialTheme.typography.labelMedium)
        }
    }
}

internal data class ScanPublishRequest(
    val pages: List<Bitmap>, val index: Int, val paper: Boolean,
    val inputs: List<ScanPageInput> = pages.map { ScanPageInput(it) },
) {
    fun matches(current: Bitmap?, document: List<Bitmap>) =
        inputs[index].matches(current) && (!paper || inputs.size == document.size &&
            inputs.indices.all { inputs[it].matches(document[it]) })
}

@Composable
internal fun ScanPublishReview(
    request: ScanPublishRequest, valid: Boolean, busy: Boolean, failed: Boolean,
    close: () -> Unit, redact: (() -> Unit)?, save: (ScanPaperSelection, Boolean) -> Unit,
) {
    var selection by remember(request) { mutableStateOf(ScanPaperSelection(request.pages.size)) }
    var appendText by remember { mutableStateOf(false) }
    var focused by remember { mutableIntStateOf(request.index) }
    EditorReview(stringResource(R.string.editor_scan_save), close, stringResource(R.string.editor_scan_save),
        enabled = valid && selection.included.isNotEmpty(), busy = busy, onApply = { save(selection, appendText) }) {
        Image(request.pages[focused].asImageBitmap(), stringResource(R.string.capture_page, focused + 1),
            Modifier.fillMaxWidth().height(166.dp), contentScale = ContentScale.Fit)
        if (request.pages.size > 1) {
            EditorStrip {
                FilterChip(selection.included.size == request.pages.size, { selection = ScanPaperSelection(request.pages.size) },
                    enabled = !busy, label = { Text(stringResource(R.string.editor_pdf_all)) })
                FilterChip(selection.included == setOf(request.index), {
                    selection = ScanPaperSelection(request.pages.size, setOf(request.index))
                    focused = request.index
                }, enabled = !busy, label = { Text(stringResource(R.string.editor_scan_only_page)) })
            }
            Text(stringResource(R.string.editor_pdf_order_hint), style = MaterialTheme.typography.bodySmall)
            LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(request.pages) { index, bitmap ->
                    ScanTile(bitmap, index, index in selection.included, !busy) {
                        focused = index
                        selection = selection.toggle(index)
                    }
                }
            }
            Text(stringResource(R.string.editor_selected_count, selection.included.size), style = MaterialTheme.typography.labelLarge)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.editor_scan_text_pages), Modifier.weight(1f))
            Switch(appendText, { appendText = it }, enabled = !busy)
        }
        Text(stringResource(if (appendText) R.string.editor_scan_text_desc else R.string.editor_scan_image_desc),
            style = MaterialTheme.typography.bodyMedium)
        if (redact != null) OutlinedButton(redact, enabled = !busy) { Text(stringResource(R.string.editor_pdf_mask)) }
        if (!valid || failed) Text(stringResource(if (valid) R.string.editor_scan_failed else R.string.editor_changed),
            color = MaterialTheme.colorScheme.error)
    }
}
