package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.MeasurementPoint
import com.halo.app.ui.icons.HaloIcon

private val rulerDecimal = Regex("""(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)""")

/** Match supported reference units. Pasted input must be understood in full, never as a numeric prefix. */
internal fun rulerCentimetres(text: String): Double? = text.trim()
    .takeIf { it.length <= 16 && rulerDecimal.matches(it) }
    ?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 && it <= 100_000 }

/** In-memory only. A replacement edits one endpoint and leaves both line segments in their original order. */
internal data class RulerHistory(
    val points: List<MeasurementPoint> = emptyList(),
    val moving: Int? = null,
    val past: List<List<MeasurementPoint>> = emptyList(),
    val future: List<List<MeasurementPoint>> = emptyList(),
) {
    fun select(index: Int?) = copy(moving = index?.takeIf { it in points.indices && it != moving })

    fun tap(point: MeasurementPoint): RulerHistory {
        if (point.x !in 0.0..1.0 || point.y !in 0.0..1.0) return this
        val index = moving ?: return commit(appendRulerPoint(points, point))
        return commit(points.toMutableList().apply { set(index, point) })
    }

    fun commit(next: List<MeasurementPoint>): RulerHistory {
        if (next == points) return copy(moving = null)
        return RulerHistory(next, past = (past + listOf(points)).takeLast(32))
    }

    fun undo() = if (past.isEmpty()) this else RulerHistory(
        past.last(), past = past.dropLast(1), future = future + listOf(points))

    fun redo() = if (future.isEmpty()) this else RulerHistory(
        future.last(), past = past + listOf(points), future = future.dropLast(1))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RulerEndpointChooser(history: RulerHistory, enabled: Boolean, change: (RulerHistory) -> Unit) {
    if (history.points.isEmpty()) return
    val labels = listOf(R.string.measure_polish_ref_start, R.string.measure_polish_ref_end,
        R.string.measure_polish_start, R.string.measure_polish_end)
    val moving = history.moving
    Column(Modifier.fillMaxWidth()) {
        Text(if (moving == null) stringResource(R.string.measure_polish_adjust)
            else stringResource(R.string.measure_polish_move, moving + 1),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (index in history.points.indices) {
                FilterChip(selected = moving == index, onClick = { change(history.select(index)) }, enabled = enabled,
                    label = { Text(stringResource(labels[index])) }, modifier = Modifier.heightIn(min = 48.dp),
                    leadingIcon = if (moving == index) ({
                        HaloIcon(R.drawable.halo_control_edit, null, Modifier.size(16.dp))
                    }) else null)
            }
            if (moving != null) TextButton(onClick = { change(history.select(null)) },
                enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    }
}

@Composable
internal fun RulerReferenceInput(reference: String, enabled: Boolean, completed: Boolean, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val invalid = reference.isNotBlank() && rulerCentimetres(reference) == null
    val showHint = completed && reference.isBlank()
    OutlinedTextField(reference, change, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
        label = { Text(stringResource(R.string.halo11_tool_measure_reference)) }, isError = invalid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        supportingText = if (invalid || showHint) ({
            Text(stringResource(if (invalid) R.string.measure_polish_invalid else R.string.measure_polish_need_length))
        }) else null,
        trailingIcon = if (reference.isNotEmpty()) ({
            IconButton(onClick = { change("") }, enabled = enabled) {
                HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.measure_polish_clear))
            }
        }) else null)
}
