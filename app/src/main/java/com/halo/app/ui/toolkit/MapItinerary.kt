package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.HaloMapsStore
import com.halo.app.data.toolkit.HaloSavedPlace
import com.halo.app.ui.icons.HaloIcon

/** Draft coordinates only. Editing or reversing this list never writes to the saved places. */
internal data class MapItinerary(
    val fields: List<String> = listOf("", ""),
    val target: Int = 0,
) {
    val last get() = fields.lastIndex
    val hasStops get() = last > 1

    fun withField(index: Int, text: String) = copy(
        fields = fields.toMutableList().apply { set(index, text.take(48)) }, target = index)

    fun pick(place: HaloSavedPlace): MapItinerary {
        val next = withField(target, place.coordinate.toString())
        val nextTarget = (1..last).map { (target + it) % fields.size }
            .firstOrNull { parsedCoordinate(next.fields[it]) == null } ?: (target + 1) % fields.size
        return next.copy(target = nextTarget)
    }

    fun addStop() = MapItinerary(fields.toMutableList().apply { add(lastIndex, "") }, last)

    fun removeStop(index: Int): MapItinerary {
        if (index !in 1 until last) return this
        return MapItinerary(fields.filterIndexed { i, _ -> i != index }, if (target > index) target - 1 else target)
    }

    fun shift(index: Int, delta: Int): MapItinerary {
        val other = index + delta
        if (index !in 1 until last || other !in 1 until last) return this
        val nextTarget = when (target) { index -> other; other -> index; else -> target }
        val moved = fields.toMutableList()
        java.util.Collections.swap(moved, index, other)
        return MapItinerary(moved, nextTarget)
    }

    fun reverse() = MapItinerary(fields.reversed(), last - target)

    fun distances(): MapLegs? {
        val points = fields.map { parsedCoordinate(it) ?: return null }
        return MapLegs(points.zipWithNext(HaloMapsStore::straightLineKm),
            HaloMapsStore.straightLineKm(points.first(), points.last()))
    }
}

internal data class MapLegs(val lengthsKm: List<Double>, val directKm: Double)

internal data class MapEdits(
    val current: MapItinerary,
    val past: List<MapItinerary> = emptyList(),
    val future: List<MapItinerary> = emptyList(),
    val typing: Int? = null,
) {
    // Consecutive keystrokes in one field are a single edit.
    fun change(next: MapItinerary, field: Int? = null): MapEdits {
        if (current.fields == next.fields) return copy(current = next, typing = null)
        val history = if (field != null && field == typing) past else (past + current).takeLast(12)
        return MapEdits(next, history, typing = field)
    }
    fun undo() = if (past.isEmpty()) this else MapEdits(past.last(), past.dropLast(1), future + current)
    fun redo() = if (future.isEmpty()) this else MapEdits(future.last(), past + current, future.dropLast(1))
}

internal val mapEditsSaver = listSaver<MapEdits, ArrayList<String>>(
    save = { edits ->
        listOf(arrayListOf(edits.past.size.toString())) +
            (edits.past + edits.current + edits.future).map { arrayListOf(it.target.toString()).apply { addAll(it.fields) } }
    },
    restore = { saved ->
        val pivot = saved.first().single().toInt()
        val plans = saved.drop(1).map { MapItinerary(it.drop(1), it.first().toInt()) }
        MapEdits(plans[pivot], plans.take(pivot), plans.drop(pivot + 1))
    },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MapDistance(places: List<HaloSavedPlace>, initial: HaloSavedPlace? = null, enabled: Boolean = true,
                         session: MutableState<MapEdits>? = null) {
    var edits by (session ?: rememberSaveable(stateSaver = mapEditsSaver) {
        mutableStateOf(MapEdits(initial?.let { MapItinerary().pick(it) } ?: MapItinerary()))
    })
    var miles by rememberSaveable { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var plot by rememberSaveable { mutableStateOf(false) }
    val plan = edits.current
    val legs = remember(plan.fields) { plan.distances() }
    val saved = remember(places) { places.groupBy { it.coordinate }.mapValues { it.value.singleOrNull() } }
    val labels = plan.fields.indices.map { index ->
        when (index) {
            0 -> stringResource(R.string.halo11_tool_map_origin)
            plan.last -> stringResource(R.string.halo11_tool_map_destination)
            else -> stringResource(R.string.map_trip_stop, index)
        }
    }
    fun choose(point: HaloSavedPlace) {
        if (enabled) edits = edits.change(plan.pick(point))
        picking = false
    }
    if (!enabled) LaunchedEffect(Unit) { picking = false }
    if (places.isNotEmpty()) {
        Text(stringResource(R.string.map_trip_pick), style = MaterialTheme.typography.bodyMedium)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            labels.forEachIndexed { index, label ->
                FilterChip(plan.target == index, {
                    edits = edits.copy(current = plan.copy(target = index), typing = null)
                }, enabled = enabled, label = { Text(label) })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { picking = true }, enabled = enabled) { Text(stringResource(R.string.map_pick_saved)) }
            FilterChip(plot, { plot = !plot }, enabled = enabled, label = { Text(stringResource(R.string.halo11_tool_map_local_plot)) })
        }
        if (picking && enabled) SavedPointPicker(places, { picking = false }, ::choose)
        if (plot && enabled) PlacePlot(places, parsedCoordinate(plan.fields[plan.target])?.let { saved[it]?.id }, ::choose)
    } else {
        Text(stringResource(R.string.map_trip_hint), style = MaterialTheme.typography.bodyMedium)
    }
    plan.fields.forEachIndexed { index, text ->
        val coordinate = parsedCoordinate(text)
        val label = when (index) {
            0 -> stringResource(R.string.halo11_tool_map_distance_from)
            plan.last -> stringResource(R.string.halo11_tool_map_distance_to)
            else -> labels[index]
        }
        val invalid = text.isNotBlank() && coordinate == null
        val hint = if (invalid) stringResource(R.string.halo11_tool_map_invalid) else coordinate?.let { saved[it]?.title }
        OutlinedTextField(text, { edits = edits.change(plan.withField(index, it), index) },
            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = enabled, isError = invalid,
            label = { Text(label) }, supportingText = if (hint == null) null else { { Text(hint) } })
        if (index in 1 until plan.last) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (plan.last > 2) {
                    IconButton(onClick = { edits = edits.change(plan.shift(index, -1)) }, enabled = enabled && index > 1) {
                        HaloIcon(R.drawable.halo_control_arrow_up, stringResource(R.string.map_trip_earlier, index))
                    }
                    IconButton(onClick = { edits = edits.change(plan.shift(index, 1)) }, enabled = enabled && index < plan.last - 1) {
                        HaloIcon(R.drawable.halo_control_arrow_down, stringResource(R.string.map_trip_later, index))
                    }
                }
                TextButton(onClick = { edits = edits.change(plan.removeStop(index)) }, enabled = enabled) {
                    Text(if (plan.last == 2) stringResource(R.string.beta_remove_stop)
                        else stringResource(R.string.map_trip_remove, index), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { edits = edits.change(plan.addStop()) }, enabled = enabled && plan.fields.size < 32) {
            Text(stringResource(R.string.beta_add_stop))
        }
        TextButton(onClick = { edits = edits.change(plan.reverse()) },
            enabled = enabled && plan.fields != plan.fields.asReversed()) { Text(stringResource(R.string.beta_reverse)) }
    }
    if (plan.fields.size >= 32) Text(stringResource(R.string.editor_map_too_many))
    if (edits.past.isNotEmpty() || edits.future.isNotEmpty() || plan.hasStops || plan.fields.any { it.isNotEmpty() }) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { edits = edits.undo() }, enabled = enabled && edits.past.isNotEmpty()) {
                Text(stringResource(R.string.file52_undo))
            }
            TextButton(onClick = { edits = edits.redo() }, enabled = enabled && edits.future.isNotEmpty()) {
                Text(stringResource(R.string.file52_redo))
            }
            if (plan.hasStops || plan.fields.any { it.isNotEmpty() }) {
                TextButton(onClick = { edits = edits.change(MapItinerary()) }, enabled = enabled) {
                    Text(stringResource(if (plan.hasStops) R.string.beta_clear_route else R.string.map_clear_points))
                }
            }
        }
    }
    if (legs != null) TripDistance(legs, labels, miles, { miles = it })
}

@Composable
private fun TripDistance(legs: MapLegs, labels: List<String>, miles: Boolean, changeUnit: (Boolean) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val unit = if (miles) "mi" else "km"
    fun distance(km: Double) = String.format(locale, "%.3f", if (miles) km / 1.609344 else km)
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(if (miles) R.string.beta_map_miles else R.string.halo11_tool_map_distance_result,
                distance(legs.lengthsKm.sum())), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!miles, { changeUnit(false) }, label = { Text("km") })
                FilterChip(miles, { changeUnit(true) }, label = { Text("mi") })
            }
            if (legs.lengthsKm.size > 1) {
                Text(stringResource(R.string.map_trip_direct, distance(legs.directKm), unit),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                HorizontalDivider()
                legs.lengthsKm.forEachIndexed { i, km ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${labels[i]} → ${labels[i + 1]}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text("${distance(km)} $unit", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
