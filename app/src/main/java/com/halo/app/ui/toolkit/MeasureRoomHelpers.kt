package com.halo.app.ui.toolkit

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.HaloMeasurement
import com.halo.app.data.toolkit.RoomWall
import com.halo.app.ui.icons.HaloIcon
import java.math.RoundingMode
import java.text.DecimalFormatSymbols

private val wallInput = Regex("""(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)""")

internal fun String.wallMetres(): Double? = trim().takeIf { wallInput.matches(it) }
    ?.replace(',', '.')?.toDoubleOrNull()?.takeIf(HaloMeasurement::validWall)

internal fun wallInputText(value: Double, decimal: Char) =
    value.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', decimal)

/** Only offer a length if adding it in the current direction makes a simple closed outline. */
internal fun closingWallMetres(walls: List<RoomWall>): Double? {
    if (walls.size !in 3..119) return null
    val current = HaloMeasurement.roomMeasurements(HaloMeasurement.roomPoints(walls))
    if (current.area != null) return null
    // Remove floating-point noise. Never round a measured gap to whole centimetres.
    val length = current.gap.toBigDecimal().setScale(10, RoundingMode.HALF_UP).toDouble()
    if (!HaloMeasurement.validWall(length)) return null
    val points = HaloMeasurement.roomPoints(walls + RoomWall(length, false))
    return length.takeIf { HaloMeasurement.roomMeasurements(points).area != null }
}

/** Resolve the direction from the same point sequence the drawing and typed tool use. */
@StringRes
internal fun nextWallDirection(walls: List<RoomWall>): Int {
    val points = HaloMeasurement.roomPoints(walls + RoomWall(1.0, false))
    val end = points.last()
    val start = points[points.lastIndex - 1]
    return when {
        end.x > start.x -> R.string.measure_go_right
        end.x < start.x -> R.string.measure_go_left
        end.y > start.y -> R.string.measure_go_down
        else -> R.string.measure_go_up
    }
}

@Composable
internal fun RoomReadout(summary: String, preview: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = if (preview) colors.surfaceContainer else colors.secondaryContainer,
        contentColor = if (preview) colors.onSurface else colors.onSecondaryContainer) {
        Text(summary, Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WallEntry(
    walls: List<RoomWall>, wall: String, enabled: Boolean, change: (String) -> Unit,
    commit: (List<RoomWall>) -> Unit,
) {
    val focus = LocalFocusManager.current
    val decimal = DecimalFormatSymbols.getInstance(LocalConfiguration.current.locales[0]).decimalSeparator
    val wallLength = wall.wallMetres()
    if (walls.size >= 120) {
        Text(stringResource(R.string.measure_room_limit))
    } else {
        val direction = remember(walls) { nextWallDirection(walls) }
        val closing = remember(walls) { closingWallMetres(walls) }
        val result = remember(walls, wallLength) {
            // The chosen turn only changes the direction of the following wall.
            wallLength?.let { HaloMeasurement.roomPoints(walls + RoomWall(it, false)) }
        }
        if (walls.isEmpty()) Text(stringResource(R.string.halo11_tool_measure_room_hint))
        Text(stringResource(R.string.measure_wall_next, walls.size + 1, stringResource(direction)),
            style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(wall, { change(it.take(12)) }, Modifier.fillMaxWidth(), singleLine = true,
            enabled = enabled, isError = wall.isNotBlank() && wallLength == null,
            label = { Text(stringResource(R.string.halo11_tool_measure_wall)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
        if (wall.isNotBlank() && wallLength == null) {
            Text(stringResource(R.string.room_length_range), color = MaterialTheme.colorScheme.error)
        }
        if (closing != null && wall.isBlank()) {
            val text = wallInputText(closing, decimal)
            FilledTonalButton({ change(text) }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.measure_fill_closing, text))
            }
        }
        if (result != null) {
            Text(stringResource(R.string.measure_room_preview), style = MaterialTheme.typography.labelLarge)
            RoomReadout(roomSummary(result), preview = true)
        }
        Text(stringResource(R.string.room_after_wall), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (left in listOf(true, false)) {
                OutlinedButton(onClick = {
                    if (wallLength != null) {
                        focus.clearFocus()
                        commit(walls + RoomWall(wallLength, left))
                    }
                }, modifier = Modifier.heightIn(min = 48.dp), enabled = enabled && wallLength != null) {
                    Text(stringResource(if (left) R.string.halo11_tool_measure_left else R.string.halo11_tool_measure_right))
                }
            }
        }
    }
    if (walls.isNotEmpty()) {
        TextButton({ commit(walls.dropLast(1)) }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            HaloIcon(R.drawable.halo_ic_trash, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.measure_last_wall))
        }
    }
}
