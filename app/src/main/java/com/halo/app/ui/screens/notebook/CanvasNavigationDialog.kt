package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloAlertDialog
import java.text.NumberFormat

/** Button alternatives to pan, pinch and drag; all writes stay with the current Canvas owner. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CanvasNavigationDialog(state: CanvasEditorUiState, onPan: (Float, Float) -> Unit,
    onZoom: (Float) -> Unit, onMove: (Float, Float) -> Unit, onFit: () -> Unit, onReset: () -> Unit, onDismiss: () -> Unit,
    kidsMode: Boolean = false) {
    val target = if (kidsMode) 56.dp else 48.dp
    var fine by rememberSaveable { mutableStateOf(false) }
    val anchor = if (state.selectionMode) state.selectedNodeIds.firstOrNull() else state.selectedNodeId
    val movable = remember(anchor, state.nodes, state.edges, state.selectedNodeIds) {
        anchor != null && state.movableTargets(anchor).isNotEmpty()
    }
    val moveEnabled = state.canEditBoard() && movable
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val percent = remember(locale) { NumberFormat.getPercentInstance(locale) }
    HaloAlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.canvas_view_controls)) },
        text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.canvas_pan_view), style = MaterialTheme.typography.titleSmall)
            CanvasDirectionButtons(!state.loading && !state.missing, 48f, target, onPan)
            Text(stringResource(R.string.canvas_view_zoom_level, percent.format(state.viewportScale.toDouble())),
                style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onZoom(1.1f) }, enabled = state.viewportScale < 2.5f, modifier = Modifier.heightIn(min = target)) { Text(stringResource(R.string.canvas_zoom_in)) }
                TextButton(onClick = { onZoom(1f / 1.1f) }, enabled = state.viewportScale > .35f, modifier = Modifier.heightIn(min = target)) { Text(stringResource(R.string.canvas_zoom_out)) }
                TextButton(onClick = { onZoom(1f / state.viewportScale) }, enabled = state.viewportScale != 1f,
                    modifier = Modifier.heightIn(min = target)) { Text(stringResource(R.string.canvas_view_actual_size)) }
                TextButton(onClick = onFit, enabled = state.nodes.isNotEmpty(), modifier = Modifier.heightIn(min = target)) { Text(uiText("Fit all cards")) }
                TextButton(onClick = onReset, modifier = Modifier.heightIn(min = target)) { Text(uiText("Reset view")) }
            }
            HorizontalDivider()
            Text(stringResource(R.string.canvas_move_selected), style = MaterialTheme.typography.titleSmall)
            if (anchor == null) Text(stringResource(R.string.canvas_select_before_move))
            else if (!movable) Text(stringResource(R.string.canvas_view_locked_selection))
            FilterChip(selected = fine, onClick = { fine = !fine }, enabled = moveEnabled,
                label = { Text(stringResource(R.string.canvas_small_steps)) }, modifier = Modifier.heightIn(min = target))
            CanvasDirectionButtons(moveEnabled, if (fine) 1f else 12f, target, onMove)
        } }, confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = target)) { Text(uiText("Done")) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CanvasDirectionButtons(enabled: Boolean, step: Float, target: androidx.compose.ui.unit.Dp, onMove: (Float, Float) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple(R.string.canvas_left, -step, 0f), Triple(R.string.canvas_right, step, 0f),
            Triple(R.string.canvas_up, 0f, -step), Triple(R.string.canvas_down, 0f, step)).forEach { (label, x, y) ->
            OutlinedButton(onClick = { onMove(x, y) }, enabled = enabled, modifier = Modifier.heightIn(min = target)) { Text(stringResource(label)) }
        }
    }
}
