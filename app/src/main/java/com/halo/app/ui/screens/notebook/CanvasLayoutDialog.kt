package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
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

internal data class CanvasLayoutRequest(val selection: Set<String>? = null)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CanvasLayoutDialog(
    state: CanvasEditorUiState,
    selection: Set<String>?,
    onDismiss: () -> Unit,
    onApply: (CanvasTidyPlan) -> Unit,
) {
    val initial = remember(selection) { state }
    var layout by remember(selection) { mutableStateOf(CanvasLayout.GRID) }
    val plan = remember(initial, layout) { canvasTidyPlan(initial.nodes, initial.edges, selection, layout) }
    val stale = remember(plan, state.nodes, state.edges, state.selectedNodeIds) {
        (selection != null && state.selectedNodeIds != selection) ||
            plan != canvasTidyPlan(state.nodes, state.edges, selection, layout)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (selection == null) R.string.canvas_tidy_board else R.string.canvas_tidy_selection)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (plan.targets.isNotEmpty()) {
                    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CanvasLayout.entries.forEach { option ->
                            FilterChip(selected = layout == option, onClick = { layout = option }, label = {
                                Text(when (option) {
                                    CanvasLayout.GRID -> uiText("Grid")
                                    CanvasLayout.ROW -> stringResource(R.string.canvas_tidy_row)
                                    CanvasLayout.COLUMN -> stringResource(R.string.canvas_tidy_column)
                                })
                            })
                        }
                    }
                    CanvasLayoutPreview(plan)
                }
                Text(when {
                    stale -> stringResource(R.string.zone5_document_changed)
                    plan.eligible > CANVAS_TIDY_LIMIT -> stringResource(R.string.canvas_tidy_limit, CANVAS_TIDY_LIMIT)
                    plan.targets.isEmpty() -> stringResource(R.string.canvas_tidy_minimum)
                    plan.movedIds.isEmpty() -> stringResource(R.string.canvas_tidy_same)
                    else -> stringResource(R.string.canvas_tidy_count, plan.movedIds.size, plan.before.size - plan.movedIds.size)
                }, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.canvas_tidy_help), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button({ onApply(plan) }, enabled = !stale && state.canEditBoard() && plan.movedIds.isNotEmpty()) {
                Text(uiText("Apply"))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(uiText("Cancel")) } },
    )
}

@Composable
private fun CanvasLayoutPreview(plan: CanvasTidyPlan) {
    val colors = MaterialTheme.colorScheme
    val boxes = remember(plan) { plan.before + plan.targets }
    Canvas(Modifier.fillMaxWidth().height(144.dp).background(colors.surfaceContainerHigh, MaterialTheme.shapes.medium)
        .padding(12.dp)) {
        val left = boxes.values.minOf { it.x }
        val top = boxes.values.minOf { it.y }
        val width = boxes.values.maxOf { it.x + it.width } - left
        val height = boxes.values.maxOf { it.y + it.height } - top
        val scale = minOf(size.width / width.coerceAtLeast(1f), size.height / height.coerceAtLeast(1f))
        val origin = Offset((size.width - width * scale) / 2f, (size.height - height * scale) / 2f)
        boxes.forEach { (id, box) ->
            val w = box.width * scale
            val h = box.height * scale
            val radius = minOf(4.dp.toPx(), w / 6f, h / 6f)
            drawRoundRect(if (id in plan.targets) colors.primary else colors.outline.copy(alpha = .46f),
                origin + Offset((box.x - left) * scale, (box.y - top) * scale), Size(w, h), CornerRadius(radius))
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
                    FilledTonalButton(onArrange, enabled = enabled) { Text(stringResource(R.string.zone5_arrange)) }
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
