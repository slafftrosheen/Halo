package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.EditorActions
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import kotlin.math.roundToInt

internal data class PageEdit(val frame: CanvasNode, val copy: Boolean)

@Composable
internal fun CanvasArtboards(model: CanvasEditorViewModel, state: CanvasEditorUiState, links: CanvasLinkStyle,
    close: () -> Unit, add: () -> Unit, print: () -> Unit, copied: () -> Unit, open: (String, Boolean) -> Unit) {
    val source = remember { state }
    val start = remember(source) { source.pages().map { it.id } }
    val frames = remember(source) { source.pages().associateBy { it.id } }
    val fixed = remember(source) { canvasLockedIds(source.nodes, source.edges) }
    var order by remember { mutableStateOf(start) }
    var selected by remember { mutableStateOf(source.selectedNodeId?.takeIf { it in frames } ?: start.firstOrNull()) }
    var editor by remember { mutableStateOf<PageEdit?>(null) }
    val current = selected?.let(frames::get)
    val index = if (current != null) order.indexOf(current.id) else -1
    val dirty = order != start
    val plan = remember(order) { if (dirty) CanvasLayerPlan.frameOrder(source.nodes, source.edges, order) else null }
    val fresh = state.nodes == source.nodes && state.edges.toSet() == source.edges.toSet()
    val ready = state.canEditBoard() && state.saveState == CanvasSaveState.SAVED && fresh
    val edit = editor
    if (edit != null) {
        CanvasPageEdit(model, state, links, edit, { editor = null }, {
            editor = null
            close()
            if (edit.copy) copied()
        })
        return
    }
    EditorReview(stringResource(R.string.editor_artboards), close,
        if (dirty) stringResource(R.string.desk_save_order) else null, enabled = ready && plan?.changed == true, onApply = {
            if (ready && plan != null && plan.changed) {
                close()
                model.arrangePages(plan)
            }
        }) {
        if (!fresh) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        if (!dirty) EditorStrip {
            FilledTonalButton(onClick = add, enabled = ready) { Text(stringResource(R.string.editor_add_frame)) }
            OutlinedButton(onClick = print, enabled = ready && canvasPrintFrames(state).isNotEmpty()) {
                Text(stringResource(R.string.editor_print))
            }
        }
        if (current == null) Text(stringResource(R.string.editor_no_frames))
        else {
            val position = stringResource(R.string.desk_step, index + 1, order.size)
            val list = rememberLazyListState()
            LaunchedEffect(index) {
                if (index >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
            }
            LazyRow(Modifier.fillMaxWidth(), state = list, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(order, key = { _, id -> id }) { i, id ->
                    val name = canvasNodeLabel(frames.getValue(id))
                    FilterChip(id == selected, { selected = id },
                        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = name },
                        label = { Text((i + 1).toString()) })
                }
            }
            Text(canvasNodeLabel(current), style = MaterialTheme.typography.titleLarge, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            Text("$position  ·  ${current.width.roundToInt()} × ${current.height.roundToInt()}" +
                if (current.refObjectId == null) "  ·  " + stringResource(R.string.editor_cards, current.pageCards(source.nodes).size)
                else "  ·  Studio", style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (fresh) key(current.id) {
                CanvasPageStage(model.canvasId, state, current, links, Modifier.fillMaxWidth().height(204.dp))
            }
            if (!dirty) EditorStrip {
                FilledTonalButton({ open(current.id, false) }, enabled = fresh) { Text(stringResource(R.string.editor_focus_selection)) }
                OutlinedButton({ open(current.id, true) }, enabled = fresh) { Text(stringResource(R.string.editor_present_here)) }
            }
            if (!dirty && current.refObjectId == null) EditorStrip {
                TextButton({ editor = PageEdit(current, false) }, enabled = ready && current.id !in fixed) { Text(uiText("Rename")) }
                TextButton({ editor = PageEdit(current, true) }, enabled = ready && current.id !in fixed) {
                    Text(stringResource(R.string.desk_copy_page))
                }
            }
            if (current.id in fixed) Text(stringResource(R.string.canvas_view_locked_selection))
            if (order.size > 1) {
                HorizontalDivider()
                Text(stringResource(R.string.desk_page_order), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.desk_frame_order_hint), style = MaterialTheme.typography.bodyMedium)
                EditorStrip {
                    for (step in listOf(-1, 1)) {
                        val destination = index + step
                        val candidate = remember(order, index, step) {
                            if (destination !in order.indices) null
                            else order.toMutableList().apply { add(destination, removeAt(index)) }.toList()
                                .takeIf { CanvasLayerPlan.frameOrder(source.nodes, source.edges, it) != null }
                        }
                        OutlinedButton(onClick = { if (candidate != null) order = candidate }, enabled = ready && candidate != null) {
                            Text(stringResource(if (step < 0) R.string.desk_earlier else R.string.desk_later))
                        }
                    }
                    if (dirty) TextButton({ order = start }) { Text(stringResource(R.string.desk_reset)) }
                }
                EditorResultPage(order) { id ->
                    val item = frames.getValue(id)
                    Surface(selected = id == selected, onClick = { selected = id }, shape = MaterialTheme.shapes.medium,
                        color = if (id == selected) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerLow) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text((order.indexOf(id) + 1).toString(), style = MaterialTheme.typography.labelLarge)
                            Text(canvasNodeLabel(item), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (id in fixed) Text(stringResource(R.string.studio_layer_locked_short), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CanvasPageEdit(model: CanvasEditorViewModel, state: CanvasEditorUiState, links: CanvasLinkStyle,
    edit: PageEdit, close: () -> Unit, applied: () -> Unit) {
    val source = remember(edit) { state }
    val frame = edit.frame
    val default = stringResource(R.string.desk_page_copy_name, frame.text.take(60)).take(80)
    var name by remember(edit) { mutableStateOf(if (edit.copy) default else frame.text) }
    var direction by remember(edit) { mutableStateOf(CanvasPageDirection.RIGHT) }
    val plan = remember(edit, direction) {
        if (edit.copy) CanvasPageCopy.plan(source.nodes, source.edges, frame.id, direction) else null
    }
    val current = frame in state.nodes && frame.id !in canvasLockedIds(state.nodes, state.edges) &&
        (!edit.copy || state.nodes == source.nodes && state.edges.toSet() == source.edges.toSet())
    val valid = state.canEditBoard() && state.saveState == CanvasSaveState.SAVED && current &&
        runCatching { name.frameTitle() }.isSuccess && (if (edit.copy) plan != null else name.trim() != frame.text)
    val action = if (edit.copy) stringResource(R.string.desk_copy_page) else uiText("Rename")
    EditorReview(action, close, if (edit.copy) stringResource(R.string.desk_duplicate) else uiText("Save"),
        enabled = valid, onApply = {
            if (valid) {
                if (edit.copy) model.duplicatePage(requireNotNull(plan), name) else model.renamePage(frame, name)
                applied()
            }
        }) {
        if (current) CanvasPageStage(model.canvasId, source, frame, links, Modifier.fillMaxWidth().height(150.dp))
        else Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        HaloTextField(name, { name = it.take(80) }, kind = VoiceFieldKind.SHORT,
            label = { Text(uiText("Title")) }, singleLine = true, maxChars = 80)
        if (edit.copy) {
            Text(stringResource(R.string.desk_copy_rules), style = MaterialTheme.typography.bodyMedium)
            EditorActions {
                CanvasPageDirection.entries.forEach { option ->
                    val caption = when (option) {
                        CanvasPageDirection.RIGHT -> R.string.editor_anchor_right
                        CanvasPageDirection.BELOW -> R.string.editor_anchor_bottom
                        CanvasPageDirection.LEFT -> R.string.editor_anchor_left
                        CanvasPageDirection.ABOVE -> R.string.editor_anchor_top
                    }
                    FilterChip(direction == option, { direction = option }, label = { Text(stringResource(caption)) },
                        modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            if (plan == null) Text(stringResource(R.string.desk_no_copy), color = MaterialTheme.colorScheme.error)
            else if (current) {
                Text(stringResource(R.string.desk_copy_summary, plan.cardCount, plan.groups, plan.links.size, plan.linked),
                    style = MaterialTheme.typography.labelLarge)
                val color = MaterialTheme.colorScheme
                val dx = plan.dx
                val dy = plan.dy
                Canvas(Modifier.fillMaxWidth().height(94.dp)) {
                    val left = minOf(frame.x, frame.x + dx)
                    val top = minOf(frame.y, frame.y + dy)
                    val width = frame.width + kotlin.math.abs(dx)
                    val height = frame.height + kotlin.math.abs(dy)
                    val ratio = minOf(size.width / width, size.height / height)
                    val x = (size.width - width * ratio) / 2f
                    val y = (size.height - height * ratio) / 2f
                    clipRect(x, y, x + width * ratio, y + height * ratio) {
                        for (node in source.nodes) {
                            drawRect(if (node.id == frame.id) color.outline else color.outlineVariant,
                                Offset(x + (node.x - left) * ratio, y + (node.y - top) * ratio),
                                Size(node.width * ratio, node.height * ratio))
                        }
                        drawRect(color.primary, Offset(x + (frame.x + dx - left) * ratio, y + (frame.y + dy - top) * ratio),
                            Size(frame.width * ratio, frame.height * ratio))
                    }
                }
                Text("X  ${(frame.x + dx).roundToInt()}    Y  ${(frame.y + dy).roundToInt()}",
                    style = MaterialTheme.typography.labelMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
    }
}
