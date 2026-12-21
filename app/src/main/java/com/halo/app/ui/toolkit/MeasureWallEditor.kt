package com.halo.app.ui.toolkit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.HaloMeasurement
import com.halo.app.data.toolkit.MeasurementPoint
import com.halo.app.data.toolkit.RoomWall
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import java.text.DecimalFormatSymbols

/** Project the tap onto each finite segment, ignoring taps far from a wall. */
internal fun roomWallAt(points: List<Offset>, tap: Offset, threshold: Float): Int? {
    var closest: Int? = null
    var best = threshold
    for (i in 0 until points.lastIndex) {
        val delta = points[i + 1] - points[i]
        val length = delta.getDistanceSquared()
        if (length == 0f) continue
        val relative = tap - points[i]
        val fraction = ((relative.x * delta.x + relative.y * delta.y) / length).coerceIn(0f, 1f)
        val distance = (relative - delta * fraction).getDistance()
        if (distance <= best) { closest = i; best = distance }
    }
    return closest
}

/** Draw only labels that fit on their own segment and do not obscure a nearby number. */
internal fun roomWallLabels(
    points: List<Offset>, width: Float, height: Float, radius: Float, selected: Int?,
): Map<Int, Offset> {
    val result = mutableMapOf<Int, Offset>()
    val indices = (0 until points.lastIndex).sortedBy { it != selected }
    for (i in indices) {
        val start = points[i]
        val end = points[i + 1]
        if ((end - start).getDistance() < radius * 2.5f) continue
        val center = (start + end) / 2f
        if (center.x !in radius..(width - radius) || center.y !in radius..(height - radius)) continue
        if (result.values.any { (it - center).getDistance() < radius * 2.2f }) continue
        result[i] = center
    }
    return result
}

@Composable
internal fun RoomPlot(outline: List<MeasurementPoint>, selected: Int?, enabled: Boolean,
                      preview: Boolean = false, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val closed = remember(outline) { HaloMeasurement.roomMeasurements(outline).area != null }
    val choose by rememberUpdatedState(onSelect)
    val description = if (selected == null) stringResource(R.string.measure_plot, outline.lastIndex)
        else stringResource(R.string.room_wall_number, selected + 1, outline.lastIndex)
    val style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
    val measurer = rememberTextMeasurer()
    val numbers = remember(outline.size, measurer, style, preview) {
        if (preview) emptyList()
        else (1..outline.lastIndex).map { measurer.measure(it.toString(), style) }
    }
    Canvas(Modifier.fillMaxWidth().height(if (preview) 108.dp else if (selected == null) 180.dp else 128.dp)
        .background(colors.surfaceContainerHigh, MaterialTheme.shapes.medium)
        .semantics { contentDescription = description }
        .pointerInput(outline, enabled) {
            if (enabled) detectTapGestures { tap ->
                val points = measurePlot(outline, size.width.toFloat(), size.height.toFloat())
                roomWallAt(points, tap, 24.dp.toPx())?.let(choose)
            }
        }) {
        val points = measurePlot(outline, size.width, size.height)
        if (closed) drawPath(Path().apply {
            moveTo(points.first().x, points.first().y)
            for (p in points.drop(1)) lineTo(p.x, p.y)
            close()
        }, colors.primary.copy(alpha = .1f))
        points.zipWithNext().forEach { (start, end) ->
            drawLine(if (selected == null) colors.primary else colors.outline, start, end, 3.dp.toPx(), StrokeCap.Round)
        }
        if (selected == null) {
            drawCircle(colors.primary, 5.dp.toPx(), points.first())
            drawCircle(colors.primary, 4.dp.toPx(), points.last())
        } else {
            drawLine(colors.primary, points[selected], points[selected + 1], 6.dp.toPx(), StrokeCap.Round)
            drawCircle(colors.primary, 6.dp.toPx(), points[selected + 1])
        }
        if (numbers.isNotEmpty()) {
            val radius = maxOf(11.dp.toPx(), numbers.maxOf { maxOf(it.size.width, it.size.height) } / 2f + 2.dp.toPx())
            roomWallLabels(points, size.width, size.height, radius, selected).forEach { (index, center) ->
                val label = numbers[index]
                val highlighted = selected == null || index == selected
                drawCircle(if (highlighted) colors.primary else colors.outline, radius, center)
                drawText(label, color = if (highlighted) colors.onPrimary else colors.surface,
                    topLeft = center - Offset(label.size.width / 2f, label.size.height / 2f))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RoomSketch(walls: List<RoomWall>, outline: List<MeasurementPoint>, label: String?,
                        enabled: Boolean, onWalls: (List<RoomWall>) -> Unit) {
    var editing by rememberSaveable(walls) { mutableIntStateOf(-1) }
    var expanded by rememberSaveable(walls) { mutableStateOf(false) }
    RoomPlot(outline, null, enabled) { editing = it }
    label?.let { RoomReadout(it) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ editing = 0 }, Modifier.heightIn(min = 48.dp), enabled = enabled) {
            HaloIcon(R.drawable.halo_control_edit, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.room_edit_walls, walls.size))
        }
        TextButton({ expanded = !expanded }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(if (expanded) R.string.measure_hide_list else R.string.measure_wall_list))
        }
    }
    if (expanded) {
        val decimal = DecimalFormatSymbols.getInstance(LocalConfiguration.current.locales[0]).decimalSeparator
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
            itemsIndexed(walls) { index, wall ->
                TextButton({ editing = index }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.measure_wall_row, index + 1, wallInputText(wall.metres, decimal),
                        stringResource(if (wall.left) R.string.room_turn_left else R.string.room_turn_right)),
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    HaloIcon(R.drawable.halo_control_edit, null, Modifier.size(18.dp))
                }
            }
        }
    }
    if (editing in walls.indices) {
        MeasureWallEditor(walls, editing, enabled, { editing = -1 }) {
            editing = -1
            onWalls(it)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MeasureWallEditor(walls: List<RoomWall>, start: Int, enabled: Boolean,
                               cancel: () -> Unit, apply: (List<RoomWall>) -> Unit) {
    val decimal = DecimalFormatSymbols.getInstance(LocalConfiguration.current.locales[0]).decimalSeparator
    var draft by rememberSaveable(walls, stateSaver = roomWallSaver) { mutableStateOf(walls) }
    var index by rememberSaveable(walls) { mutableIntStateOf(start) }
    val selected = draft[index]
    var length by rememberSaveable(index) {
        mutableStateOf(wallInputText(selected.metres, decimal))
    }
    val outline = remember(draft) { HaloMeasurement.roomPoints(draft) }
    val valid = length.wallMetres() != null
    fun replace(wall: RoomWall) { draft = draft.toMutableList().also { it[index] = wall } }
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(stringResource(R.string.room_wall_number, index + 1, walls.size)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RoomPlot(outline, index, enabled && valid) { index = it }
                Text(stringResource(R.string.room_edit_hint), style = MaterialTheme.typography.bodySmall)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ index = (index - 1).coerceAtLeast(0) }, enabled = enabled && valid && index > 0) { Text(uiText("Previous")) }
                    TextButton({ index = (index + 1).coerceAtMost(draft.lastIndex) }, enabled = enabled && valid && index < draft.lastIndex) { Text(uiText("Next")) }
                }
                OutlinedTextField(length, { value ->
                    length = value.take(16)
                    length.wallMetres()?.let { replace(selected.copy(metres = it)) }
                }, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled, isError = !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text(stringResource(R.string.halo11_tool_measure_wall)) })
                if (!valid) Text(stringResource(R.string.room_length_range), color = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.room_after_wall), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (left in listOf(true, false)) {
                        FilterChip(selected.left == left, { replace(selected.copy(left = left)) }, enabled = enabled,
                            label = { Text(stringResource(if (left) R.string.room_turn_left else R.string.room_turn_right)) })
                    }
                }
                if (!valid || selected != walls[index]) {
                    TextButton(onClick = {
                        replace(walls[index])
                        length = wallInputText(walls[index].metres, decimal)
                    }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
                        HaloIcon(R.drawable.halo_ic_undo, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.measure_reset_wall))
                    }
                }
                if (valid) RoomReadout(roomSummary(outline), preview = true)
            }
        },
        confirmButton = {
            Button({ apply(draft) }, enabled = enabled && valid && draft != walls) { Text(uiText("Apply")) }
        },
        dismissButton = { TextButton(cancel) { Text(uiText("Cancel")) } },
    )
}
