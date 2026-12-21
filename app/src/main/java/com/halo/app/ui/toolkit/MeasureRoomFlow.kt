package com.halo.app.ui.toolkit

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.HaloMeasurement
import com.halo.app.data.toolkit.RoomWall
import java.text.DecimalFormatSymbols
import kotlin.math.abs

internal enum class RoomEntry(@param:StringRes val title: Int) {
    RECTANGLE(R.string.measure_room_rect),
    L_SHAPE(R.string.measure_room_l),
    WALL(R.string.measure_room_custom),
}

// A template or a multi-wall edit is one user action. Keep the saved history bounded.
internal data class RoomHistory(
    val current: List<RoomWall> = emptyList(),
    val past: List<List<RoomWall>> = emptyList(),
    val future: List<List<RoomWall>> = emptyList(),
) {
    fun commit(walls: List<RoomWall>) = if (current == walls) this
        else RoomHistory(walls, (past + listOf(current)).takeLast(12))

    fun undo() = if (past.isEmpty()) this
        else RoomHistory(past.last(), past.dropLast(1), future + listOf(current))

    fun redo() = if (future.isEmpty()) this
        else RoomHistory(future.last(), past + listOf(current), future.dropLast(1))
}

internal fun encodeWalls(walls: List<RoomWall>) = walls.map { if (it.left) -it.metres else it.metres }.toDoubleArray()
internal fun decodeWalls(lengths: DoubleArray) = lengths.map { RoomWall(abs(it), it < 0) }

internal val roomHistorySaver = listSaver<RoomHistory, DoubleArray>(
    save = { state ->
        listOf(doubleArrayOf(state.past.size.toDouble())) +
            (state.past + listOf(state.current) + state.future).map(::encodeWalls)
    },
    restore = { saved ->
        val index = saved.first().single().toInt()
        val plans = saved.drop(1).map(::decodeWalls)
        RoomHistory(plans[index], plans.take(index), plans.drop(index + 1))
    },
)

/** Clockwise outer rectangle with a rectangular cutout in the lower right. */
internal fun lRoomWalls(width: Double, depth: Double, cutWidth: Double, cutDepth: Double): List<RoomWall>? {
    if (!listOf(width, depth, cutWidth, cutDepth).all(HaloMeasurement::validWall)) return null
    // Keep 1 cm remainders valid even for inputs such as 10.00 minus 9.99.
    val bottom = (width.toBigDecimal() - cutWidth.toBigDecimal()).toDouble()
    val right = (depth.toBigDecimal() - cutDepth.toBigDecimal()).toDouble()
    if (!HaloMeasurement.validWall(bottom) || !HaloMeasurement.validWall(right)) return null
    return listOf(width, right, cutWidth, cutDepth, bottom, depth).mapIndexed { i, length ->
        RoomWall(length, left = i == 2)
    }
}

// Only prefill shapes which can be round-tripped without changing a wall or a turn.
internal fun roomDimensions(walls: List<RoomWall>): List<Double> {
    val lengths = walls.map(RoomWall::metres)
    if (lengths.size == 4 && walls.none(RoomWall::left) && lengths.take(2) == lengths.drop(2)) {
        return lengths.take(2)
    }
    if (lengths.size == 6 && lRoomWalls(lengths[0], lengths[5], lengths[2], lengths[3]) == walls) {
        return listOf(lengths[0], lengths[5], lengths[2], lengths[3])
    }
    return emptyList()
}

@Composable
internal fun RoomTemplate(entry: RoomEntry, walls: List<RoomWall>, enabled: Boolean, commit: (List<RoomWall>) -> Unit) {
    val decimal = DecimalFormatSymbols.getInstance(LocalConfiguration.current.locales[0]).decimalSeparator
    val focus = LocalFocusManager.current
    val initial = remember(walls, decimal) { roomDimensions(walls).map { wallInputText(it, decimal) } }
    var width by rememberSaveable(walls) { mutableStateOf(initial.getOrNull(0).orEmpty()) }
    var depth by rememberSaveable(walls) { mutableStateOf(initial.getOrNull(1).orEmpty()) }
    var cutWidth by rememberSaveable(walls) { mutableStateOf(initial.getOrNull(2).orEmpty()) }
    var cutDepth by rememberSaveable(walls) { mutableStateOf(initial.getOrNull(3).orEmpty()) }
    val corner = entry == RoomEntry.L_SHAPE
    val w = width.wallMetres()
    val d = depth.wallMetres()
    val cw = cutWidth.wallMetres()
    val cd = cutDepth.wallMetres()
    val proposal = when {
        w == null || d == null -> null
        !corner -> listOf(w, d, w, d).map { RoomWall(it, false) }
        cw == null || cd == null -> null
        else -> lRoomWalls(w, d, cw, cd)
    }
    var replacing by remember(walls, proposal) { mutableStateOf(false) }
    val action = stringResource(if (corner) R.string.measure_room_draw_l else R.string.halo11_tool_measure_rect)
    if (corner) Text(stringResource(R.string.measure_room_corner), style = MaterialTheme.typography.bodyMedium)
    DimensionPair(width, depth, { width = it }, { depth = it },
        R.string.halo11_tool_measure_dimensions, R.string.halo11_tool_measure_depth, enabled, nextPair = corner)
    if (corner) DimensionPair(cutWidth, cutDepth, { cutWidth = it }, { cutDepth = it },
        R.string.measure_cut_width, R.string.measure_cut_depth, enabled)
    val fields = if (corner) listOf(width, depth, cutWidth, cutDepth) else listOf(width, depth)
    if (fields.any { it.isNotBlank() && it.wallMetres() == null }) {
        Text(stringResource(R.string.room_length_range), color = MaterialTheme.colorScheme.error)
    } else if (proposal == null && fields.all { it.isNotBlank() }) {
        Text(stringResource(R.string.measure_cut_limit), color = MaterialTheme.colorScheme.error)
    }
    if (proposal != null && proposal != walls) {
        val points = remember(proposal) { HaloMeasurement.roomPoints(proposal) }
        Text(stringResource(R.string.measure_room_preview), style = MaterialTheme.typography.labelLarge)
        RoomPlot(points, null, enabled = false, preview = true) {}
        RoomReadout(roomSummary(points), preview = true)
    }
    Button(onClick = {
        focus.clearFocus()
        if (walls.isNotEmpty()) replacing = true else proposal?.let(commit)
    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = enabled && proposal != null && proposal != walls) { Text(action) }
    if (replacing && proposal != null) {
        AlertDialog(onDismissRequest = { replacing = false },
            title = { Text(stringResource(R.string.room_replace)) },
            text = { Text(stringResource(R.string.measure_room_replace_hint)) },
            confirmButton = {
                Button(onClick = { replacing = false; commit(proposal) }, enabled = enabled) { Text(action) }
            },
            dismissButton = {
                TextButton(onClick = { replacing = false }) { Text(stringResource(android.R.string.cancel)) }
            })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DimensionPair(
    width: String, depth: String, onWidth: (String) -> Unit, onDepth: (String) -> Unit,
    @StringRes widthLabel: Int, @StringRes depthLabel: Int, enabled: Boolean, nextPair: Boolean = false,
) {
    val focus = LocalFocusManager.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodyLarge
    val longest = maxOf(
        measurer.measure(stringResource(widthLabel), style).size.width,
        measurer.measure(stringResource(depthLabel), style).size.width,
    )
    val requiredFieldWidth = with(LocalDensity.current) { longest.toDp() + 40.dp }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < maxOf(300.dp * LocalDensity.current.fontScale, requiredFieldWidth * 2 + 8.dp)
        val fieldWidth = if (stacked) maxWidth else (maxWidth - 8.dp) / 2
        @Composable fun Field(value: String, onChange: (String) -> Unit, @StringRes label: Int) {
            OutlinedTextField(value, { onChange(it.take(12)) }, Modifier.width(fieldWidth), singleLine = true,
                enabled = enabled, isError = value.isNotBlank() && value.wallMetres() == null,
                label = { Text(stringResource(label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal,
                    imeAction = if (label == widthLabel || nextPair) ImeAction.Next else ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Field(width, onWidth, widthLabel)
            Field(depth, onDepth, depthLabel)
        }
    }
}
