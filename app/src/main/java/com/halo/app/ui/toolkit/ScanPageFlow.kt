package com.halo.app.ui.toolkit

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Source indices are stable while the user changes reading order. Never mutate a captured page. */
internal data class ScanPageSlot(val original: Int, val turns: Int = 0)

/** Only Document mode makes an existing scan visible as the destination of imported PDF pages. */
internal fun scanNeedsPdfReview(mode: HaloScanMode, pageCount: Int) =
    mode != HaloScanMode.DOCUMENT && pageCount > 0

internal data class ScanPagePlan(val pages: List<ScanPageSlot>, val selected: Int) {
    constructor(count: Int, selected: Int) : this(List(count) { ScanPageSlot(it) }, selected)

    init {
        require(pages.size in 1..SCAN_PAGE_LIMIT && selected in pages.indices)
        require(pages.distinctBy { it.original }.size == pages.size)
        require(pages.all { it.original in 0 until SCAN_PAGE_LIMIT && it.turns in 0..3 })
    }

    fun move(delta: Int): ScanPagePlan {
        val target = selected + delta
        if (target !in pages.indices) return this
        return ScanPagePlan(pages.toMutableList().apply { add(target, removeAt(selected)) }, target)
    }

    fun rotate(clockwise: Boolean = true): ScanPagePlan = copy(pages = pages.mapIndexed { i, page ->
        if (i == selected) page.copy(turns = (page.turns + if (clockwise) 1 else 3) % 4) else page
    })

    fun remove(): ScanPagePlan {
        if (pages.size == 1) return this
        return ScanPagePlan(pages.filterIndexed { i, _ -> i != selected }, selected.coerceAtMost(pages.lastIndex - 1))
    }

    // Rotation is only rendered on Apply. Reordering or removing pages just moves references.
    suspend fun render(source: List<Bitmap>): List<Bitmap> = withContext(Dispatchers.Default) {
        pages.map { slot ->
            currentCoroutineContext().ensureActive()
            val bitmap = source[slot.original]
            if (slot.turns == 0) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height,
                Matrix().apply { postRotate(slot.turns * 90f) }, true)
        }
    }
}

/** A history entry contains only source indices and quarter turns. Browsing never consumes an edit. */
internal data class ScanPageHistory(
    val draft: ScanPagePlan,
    val past: List<ScanPagePlan> = emptyList(),
    val future: List<ScanPagePlan> = emptyList(),
) {
    fun select(index: Int) = copy(draft = draft.copy(selected = index))

    fun edit(next: ScanPagePlan): ScanPageHistory = if (next.pages == draft.pages) this
        else ScanPageHistory(next, (past + draft).takeLast(32))

    fun undo() = if (past.isEmpty()) this
        else ScanPageHistory(past.last(), past.dropLast(1), future + draft)

    fun redo() = if (future.isEmpty()) this
        else ScanPageHistory(future.last(), past + draft, future.dropLast(1))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScanPageOrderDialog(
    source: List<Bitmap>, current: Int, applying: Boolean, failed: Boolean,
    onClose: () -> Unit, onApply: (ScanPagePlan) -> Unit,
) {
    val locked by rememberUpdatedState(applying)
    ModalBottomSheet(onDismissRequest = { if (!applying) onClose() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { !locked || it != SheetValue.Hidden })) {
        ScanPageOrderPanel(source, current, applying, failed, onClose, onApply)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScanPageOrderPanel(
    source: List<Bitmap>, current: Int, applying: Boolean, failed: Boolean,
    onClose: () -> Unit, onApply: (ScanPagePlan) -> Unit,
) {
    val initial = remember(source, current) { ScanPagePlan(source.size, current) }
    var history by remember(initial, source) { mutableStateOf(ScanPageHistory(initial)) }
    val draft = history.draft
    val edited = draft.pages != initial.pages
    val slot = draft.pages[draft.selected]
    val title = stringResource(R.string.capture_page_count, draft.selected + 1, draft.pages.size)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite })
            IconButton(onClick = { history = history.undo() }, enabled = !applying && history.past.isNotEmpty()) {
                HaloIcon(R.drawable.halo_ic_undo, stringResource(R.string.scan_control_undo))
            }
            IconButton(onClick = { history = history.redo() }, enabled = !applying && history.future.isNotEmpty()) {
                HaloIcon(R.drawable.halo_ic_redo, stringResource(R.string.scan_control_redo))
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(source[slot.original].asImageBitmap(), null,
                        Modifier.size(156.dp).rotate(slot.turns * 90f))
                    Text(stringResource(R.string.scan_flow_preview, slot.original + 1, slot.turns * 90),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
            if (source.size > 1) {
                val strip = rememberLazyListState(initialFirstVisibleItemIndex = (draft.selected - 1).coerceAtLeast(0))
                LaunchedEffect(draft.selected, draft.pages.size) {
                    val view = strip.layoutInfo
                    if (view.visibleItemsInfo.none { it.index == draft.selected && it.offset >= 0 &&
                            it.offset + it.size <= view.viewportEndOffset }) {
                        strip.scrollToItem(draft.selected)
                    }
                }
                Text(stringResource(R.string.scan_flow_order), style = MaterialTheme.typography.bodyMedium)
                LazyRow(state = strip, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(draft.pages, key = { _, item -> item.original }) { index, item ->
                        val chosen = index == draft.selected
                        val description = stringResource(R.string.scan_flow_thumbnail, item.original + 1, index + 1)
                        Surface(selected = chosen, onClick = { history = history.select(index) },
                            enabled = !applying, shape = MaterialTheme.shapes.medium,
                            color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            border = if (chosen) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier.semantics { contentDescription = description }) {
                            Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Image(source[item.original].asImageBitmap(), null, Modifier.size(48.dp).rotate(item.turns * 90f))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (chosen) HaloIcon(R.drawable.halo_ic_check, null, Modifier.size(16.dp))
                                    Text((item.original + 1).toString(), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
            if (draft.pages.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(8.dp),
                        enabled = !applying && draft.selected > 0, onClick = { history = history.edit(draft.move(-1)) }) {
                        HaloIcon(R.drawable.halo_control_chevron_right, null, Modifier.size(18.dp).rotate(180f))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.scan_flow_earlier))
                    }
                    OutlinedButton(modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(8.dp),
                        enabled = !applying && draft.selected < draft.pages.lastIndex,
                        onClick = { history = history.edit(draft.move(1)) }) {
                        Text(stringResource(R.string.scan_flow_later), modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(4.dp))
                        HaloIcon(R.drawable.halo_control_chevron_right, null, Modifier.size(18.dp))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false, true).forEach { clockwise ->
                    FilledTonalButton(modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(8.dp),
                        enabled = !applying, onClick = { history = history.edit(draft.rotate(clockwise)) }) {
                        HaloIcon(R.drawable.ic_halo_studio_rotate, null, Modifier.size(20.dp).scale(if (clockwise) 1f else -1f, 1f))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(if (clockwise) R.string.scan_control_right else R.string.scan_control_left))
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (draft.pages.size > 1) TextButton(enabled = !applying, onClick = { history = history.edit(draft.remove()) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    HaloIcon(R.drawable.halo_ic_trash, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.scan_flow_remove))
                }
                if (edited) TextButton(enabled = !applying, onClick = { history = history.edit(initial) }) {
                    Text(stringResource(R.string.scan_flow_reset))
                }
            }
        }
        if (applying) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
        if (failed) Text(stringResource(R.string.scan_flow_failed), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onClose, enabled = !applying) { Text(stringResource(android.R.string.cancel)) }
            Button(onClick = { onApply(draft) }, enabled = !applying && draft != initial) {
                val count = source.size - draft.pages.size
                Text(when {
                    count > 0 -> stringResource(R.string.scan_flow_apply_removal, count)
                    !edited && draft.selected != current -> stringResource(R.string.scan_control_view, draft.selected + 1)
                    else -> stringResource(R.string.dailytool_apply)
                })
            }
        }
    }
}
