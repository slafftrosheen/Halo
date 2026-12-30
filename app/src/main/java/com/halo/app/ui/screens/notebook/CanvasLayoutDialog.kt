package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import com.halo.app.data.notebook.CanvasBox
import androidx.compose.ui.draw.clip
import com.halo.app.data.notebook.CanvasLayoutIssue
import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.data.workspace.CanvasStitchSource
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.ui.instruments.EditorCompare
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.CANVAS_TIDY_LIMIT
import com.halo.app.data.notebook.CanvasLayout
import com.halo.app.data.notebook.CanvasTidyPlan
import com.halo.app.data.notebook.canvasTidyPlan
import com.halo.app.language.uiText

internal data class CanvasLayoutRequest(val selection: Set<String>? = null, val align: Boolean = false, val stack: Boolean = false)

@Composable
internal fun CanvasLayoutDialog(
    state: CanvasEditorUiState,
    selection: Set<String>?,
    onDismiss: () -> Unit,
    startAlignment: Boolean = false,
    startStack: Boolean = false,
    onApply: (CanvasTidyPlan) -> Unit,
) {
    var initial by remember(selection) { mutableStateOf(state) }
    var layout by remember(selection) { mutableStateOf(if (startAlignment) CanvasLayout.LEFT else if (startStack) CanvasLayout.COLUMN else CanvasLayout.GRID) }
    var gap by remember(selection) { mutableIntStateOf(24) }
    val plan = remember(initial, layout, gap) { canvasTidyPlan(initial.nodes, initial.edges, selection, layout, gap) }
    val sameTarget = selection == null || state.selectedNodeIds == selection
    val stale = !sameTarget || initial.nodes != state.nodes || initial.edges != state.edges
    val title = stringResource(when {
        plan.frame != null -> R.string.editor_inside_frame
        selection == null -> R.string.canvas_tidy_board
        else -> R.string.canvas_tidy_selection
    })
    EditorReview(title, onDismiss, uiText("Apply"),
        enabled = !stale && state.canEditBoard() && plan.movedIds.isNotEmpty(),
        onApply = { if (!stale) onApply(plan) }) {
        if (selection != null) {
            EditorStrip(Modifier.selectableGroup()) {
                FilterChip(!layout.isAlignment, { layout = CanvasLayout.GRID }, label = { Text(stringResource(R.string.editor_layout)) })
                FilterChip(layout.isAlignment, { layout = CanvasLayout.LEFT }, label = { Text(stringResource(R.string.editor_align)) })
            }
        }
        EditorStrip(Modifier.selectableGroup()) {
            CanvasLayout.entries.filter { it.isAlignment == layout.isAlignment }.forEach { option ->
                FilterChip(layout == option, { layout = option }, label = {
                    Text(when (option) {
                        CanvasLayout.GRID -> uiText("Grid")
                        CanvasLayout.ROW -> stringResource(R.string.canvas_tidy_row)
                        CanvasLayout.COLUMN -> stringResource(R.string.canvas_tidy_column)
                        else -> uiText(requireNotNull(option.action))
                    })
                })
            }
        }
        if (!layout.isAlignment) EditorStrip {
            Text(stringResource(R.string.editor_gap), style = MaterialTheme.typography.labelLarge)
            listOf(0, 8, 16, 24, 48, 72, 96).forEach { size ->
                FilterChip(gap == size, { gap = size }, label = { Text(size.toString()) })
            }
        }
        if (!stale && plan.targets.isNotEmpty()) {
            EditorCompare { after -> CanvasLayoutPreview(plan, initial, after) }
        }
        val message = when {
            stale -> stringResource(R.string.zone5_document_changed)
            plan.issue == CanvasLayoutIssue.FIXED -> stringResource(R.string.editor_fixed_cards)
            plan.issue == CanvasLayoutIssue.NO_SPACE -> stringResource(R.string.editor_frame_space)
            plan.issue == CanvasLayoutIssue.SELECTION -> stringResource(R.string.zone5_document_changed)
            plan.eligible > CANVAS_TIDY_LIMIT -> stringResource(R.string.canvas_tidy_limit, CANVAS_TIDY_LIMIT)
            plan.targets.isEmpty() && layout.minimum == 3 -> stringResource(R.string.editor_distribution)
            plan.targets.isEmpty() -> stringResource(R.string.canvas_tidy_minimum)
            plan.movedIds.isEmpty() -> stringResource(R.string.canvas_tidy_same)
            else -> stringResource(R.string.canvas_tidy_count, plan.movedIds.size, plan.before.size - plan.movedIds.size)
        }
        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall,
            color = if (stale || plan.issue != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        if (stale && sameTarget) TextButton(onClick = { initial = state }, enabled = state.canEditBoard()) {
            Text(stringResource(R.string.editor_refresh))
        }
        if (layout.isAlignment) {
            val overlap = remember(plan) { plan.targets.any { (id, a) ->
                plan.targets.any { (other, b) -> id != other && a.x < b.x + b.width && a.x + a.width > b.x &&
                    a.y < b.y + b.height && a.y + a.height > b.y }
            } }
            if (overlap) Text(stringResource(R.string.editor_overlap), color = MaterialTheme.colorScheme.error)
        } else if (plan.frame == null) {
            Text(stringResource(R.string.canvas_tidy_help), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun CanvasEditorUiState.layoutImage(node: CanvasNode): CanvasStitchSource? {
    val id = node.refObjectId ?: return null
    files[id]?.takeIf { it.mimeType.startsWith("image/") }?.let { return CanvasStitchSource.WorkspaceImage(it) }
    return images[id]?.takeIf { it.type == "IMAGE" }?.let { CanvasStitchSource.NoteImage(it) }
}

/** Before and after share the same scale. Distant, unselected objects cannot shrink the selection. */
@Composable
private fun CanvasLayoutPreview(plan: CanvasTidyPlan, state: CanvasEditorUiState, after: Boolean) {
    val scope = if (plan.selection == null) plan.before.keys else plan.targets.keys + listOfNotNull(plan.frame)

    CanvasPositionPreview(state, after, scope, plan.before, plan.targets, plan.movedIds)
}

@Composable
internal fun CanvasPositionPreview(
    state: CanvasEditorUiState, after: Boolean, scope: Set<String>,
    before: Map<String, CanvasBox>, targets: Map<String, CanvasBox>, movedIds: Set<String>,
) {
    val colors = MaterialTheme.colorScheme
    val bounds = scope.mapNotNull(before::get) + targets.values
    val left = bounds.minOf { it.x }
    val top = bounds.minOf { it.y }
    val width = (bounds.maxOf { it.x + it.width } - left).coerceAtLeast(1f)
    val height = (bounds.maxOf { it.y + it.height } - top).coerceAtLeast(1f)
    val boxes = if (after) before + targets else before
    BoxWithConstraints(Modifier.fillMaxWidth().height(192.dp).clip(MaterialTheme.shapes.large)
        .background(colors.surfaceContainerHigh).padding(10.dp)) {
        val scale = minOf(maxWidth.value / width, maxHeight.value / height)
        val ox = (maxWidth.value - width * scale) / 2f
        val oy = (maxHeight.value - height * scale) / 2f
        Canvas(Modifier.matchParentSize()) {
            boxes.entries.sortedBy { if (it.key in targets) 1 else 0 }.forEach { (id, box) ->
                val w = (box.width * scale).dp.toPx()
                val h = (box.height * scale).dp.toPx()
                val radius = minOf(5.dp.toPx(), w / 6f, h / 6f)
                val color = when (id) {
                    in movedIds -> colors.primary
                    in targets -> colors.secondary
                    else -> colors.outline.copy(alpha = .24f)
                }
                drawRoundRect(color, Offset((ox + (box.x - left) * scale).dp.toPx(),
                    (oy + (box.y - top) * scale).dp.toPx()), Size(w, h), CornerRadius(radius))
            }
        }
        val thumbnails = remember(targets.keys, state.nodes, state.files, state.images) {
            val sources = state.nodes.associateBy { it.id }
            targets.keys.mapNotNull { id -> sources[id]?.let(state::layoutImage)?.let { id to it } }.take(6)
        }
        for ((id, file) in thumbnails) key(id, file.sourceKey) {
            val rect = boxes.getValue(id)
            if (rect.width * scale > 12f && rect.height * scale > 12f) {
                CanvasStitchSourceThumbnail(file, Modifier.offset((ox + (rect.x - left) * scale).dp,
                    (oy + (rect.y - top) * scale).dp).size((rect.width * scale).dp, (rect.height * scale).dp)
                    .padding(2.dp).clip(MaterialTheme.shapes.extraSmall))
            }
        }
    }
}

@Composable
internal fun CanvasSelectionBar(
    count: Int,
    total: Int,
    enabled: Boolean,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onArrange: () -> Unit,
    onInspect: () -> Unit,
    onFit: (() -> Unit)?,
    onDone: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (count == 0) stringResource(R.string.canvas_selection_hint)
                    else stringResource(R.string.canvas_selection_count, count, total),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelLarge)
                if (count > 0) {
                    FilledTonalButton(onInspect, enabled = enabled) { Text(stringResource(R.string.editor_inspect)) }
                    if (onFit != null) TextButton(onFit) { Text(stringResource(R.string.editor_focus_selection)) }
                    TextButton(onArrange, enabled = enabled) { Text(stringResource(R.string.zone5_arrange)) }
                }
                if (count < total && (total <= 100 || count < 100)) {
                    TextButton(onSelectAll, enabled = enabled) {
                        Text(if (total > 100) stringResource(R.string.canvas_selection_first) else uiText("Select all"))
                    }
                }
                if (count > 0) TextButton(onClear, enabled = enabled) { Text(uiText("Clear selection")) }
            }
            TextButton(onDone, enabled = enabled) { Text(uiText("Done")) }
        }
    }
}
