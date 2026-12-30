package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.withTransaction
import com.halo.app.R
import com.halo.app.data.toolkit.HaloMapsStore
import com.halo.app.data.toolkit.HaloSavedPlace
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.*
import kotlinx.coroutines.*

internal fun orderedStops(ids: List<String>, places: Map<String, HaloSavedPlace>): List<HaloSavedPlace>? {
    if (ids.size !in 1..32 || ids.distinct().size != ids.size) return null
    return ids.map { places[it] ?: return null }
}

private enum class TripPanel(val title: Int) {
    PICK(R.string.halo11_tool_map_saved), ORDER(R.string.editor_map_picks), LISTS(R.string.editor_map_sets)
}

@Composable
internal fun MapPlaceLists(places: List<HaloSavedPlace>, initial: List<HaloSavedPlace>,
                           close: () -> Unit, measure: (MapItinerary) -> Unit) {
    val context = LocalContext.current.applicationContext
    val owner = remember { runCatching { HaloRecordAuthority.current(Graph.haloPause) }.getOrNull() }
    val scope = rememberCoroutineScope()
    val repo = Graph.notebookOrganizationRepository
    val collections by remember(repo) { repo.observeCollections() }.collectAsStateWithLifecycle(emptyList())
    val members by remember(repo) { repo.observeOrderedMembers() }.collectAsStateWithLifecycle(emptyMap())
    val index = remember(places) { places.associateBy { it.id } }
    var mode by remember { mutableStateOf(if (initial.size > 1) TripPanel.ORDER else TripPanel.PICK) }
    var stops by remember { mutableStateOf(initial.distinctBy { it.id }.take(32)) }
    var name by remember { mutableStateOf("") }
    var search by remember(mode) { mutableStateOf("") }
    var failed by remember(stops, name) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var saved by remember(stops) { mutableStateOf<String?>(null) }
    val ready = stops.isNotEmpty() && stops.all { index[it.id] == it }
    val plan = remember(stops) { MapItinerary(stops.map { it.coordinate.toString() }) }
    val distance = if (stops.size >= 2 && ready) plan.distances() else null
    fun confirm(keep: Boolean) {
        if (busy || !ready || owner == null) return
        busy = true
        failed = false
        val reviewed = stops
        val title = name
        scope.launch {
            try {
                val result = Graph.appDatabase.withTransaction {
                    owner.verify(context, Graph.haloPause)
                    check(reviewed.all { HaloMapsStore.readPlace(it.id) == it })
                    val copy = if (keep) repo.createOrderedCollection(title, reviewed.map { it.id }) else null
                    owner.verify(context, Graph.haloPause)
                    copy
                }
                if (result != null) { name = ""; saved = result.name }
                else if (reviewed == stops) measure(plan)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }
    EditorReview(stringResource(R.string.editor_map_sets), close,
        confirm = if (mode == TripPanel.ORDER) stringResource(R.string.editor_map_plan)
            else stringResource(R.string.editor_facts_review, stops.size),
        enabled = if (mode == TripPanel.ORDER) distance != null && owner != null else stops.isNotEmpty(),
        busy = busy, onApply = { if (mode == TripPanel.ORDER) confirm(false) else mode = TripPanel.ORDER }) {
        EditorStrip {
            TripPanel.entries.forEach { panel ->
                FilterChip(mode == panel, { mode = panel }, enabled = !busy, label = {
                    Text(stringResource(panel.title) + if (panel == TripPanel.ORDER) " · ${stops.size}" else "")
                })
            }
        }
        if (!ready && stops.isNotEmpty()) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        if (stops.isEmpty()) Text(stringResource(R.string.editor_map_list_empty))
        if (distance != null) Text(stringResource(R.string.editor_map_line, distance.lengthsKm.sum()),
            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        if (mode != TripPanel.ORDER) HaloTextField(search, { search = it }, kind = VoiceFieldKind.SEARCH,
            clearable = true, maxChars = 120, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(if (mode == TripPanel.PICK) R.string.halo11_tool_map_search else R.string.editor_sets_find)) })
        when (mode) {
            TripPanel.PICK -> {
                val matches = remember(places, search) { matchingSavedPlaces(places, search) }
                if (stops.size == 32) Text(stringResource(R.string.editor_map_too_many))
                if (matches.isEmpty()) Text(stringResource(R.string.editor_map_no_list))
                EditorResultPage(matches) { place ->
                    val order = stops.indexOfFirst { it.id == place.id }
                    val choose = order >= 0
                    val enabled = choose || stops.size < 32
                    Row(Modifier.fillMaxWidth().toggleable(choose, enabled, Role.Checkbox) {
                        stops = if (it) stops + place else stops.filterNot { old -> old.id == place.id }
                    }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Checkbox(choose, null, enabled = enabled)
                        Text(place.title, Modifier.weight(1f))
                        if (choose) Text((order + 1).toString(), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            TripPanel.ORDER -> {
                // All stop numbers stay visible while reordering, even across a page boundary.
                stops.forEachIndexed { i, point ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}  " + if (index[point.id] == point) point.title else stringResource(R.string.editor_map_missing),
                            Modifier.weight(1f))
                        fun move(delta: Int) {
                            stops = stops.toMutableList().apply { add(i + delta, removeAt(i)) }
                        }
                        IconButton({ move(-1) }, enabled = !busy && i > 0) {
                            HaloIcon(R.drawable.halo_control_arrow_up, stringResource(R.string.editor_map_earlier, i + 1))
                        }
                        IconButton({ move(1) }, enabled = !busy && i < stops.lastIndex) {
                            HaloIcon(R.drawable.halo_control_arrow_down, stringResource(R.string.editor_map_later, i + 1))
                        }
                        IconButton({ stops = stops - point }, enabled = !busy) {
                            HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.editor_map_remove, i + 1))
                        }
                    }
                }
                saved?.let { Text(stringResource(R.string.editor_sets_saved, it)) }
                HaloTextField(name, { name = it }, kind = VoiceFieldKind.TEXT, maxChars = 60, enabled = !busy,
                    label = { Text(stringResource(R.string.editor_sets_name)) }, modifier = Modifier.fillMaxWidth())
                val duplicate = collections.any { it.name == name.trim() }
                if (duplicate || failed) Text(stringResource(R.string.editor_map_lists_error), color = MaterialTheme.colorScheme.error)
                OutlinedButton({ confirm(true) }, Modifier.fillMaxWidth(),
                    enabled = ready && name.isNotBlank() && !duplicate && !busy && owner != null) {
                    Text(stringResource(R.string.editor_sets_keep))
                }
            }
            TripPanel.LISTS -> {
                val lists = remember(collections, members, index, search) {
                    collections.filter { it.name.contains(search.trim(), true) }.mapNotNull { item ->
                        val list = orderedStops(members[item.id].orEmpty(), index) ?: return@mapNotNull null
                        item.name to list
                    }
                }
                if (lists.isEmpty()) Text(stringResource(R.string.editor_map_no_list))
                EditorResultPage(lists) { (title, items) ->
                    Surface({ stops = items; mode = TripPanel.ORDER; name = "" }, shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text("$title · ${items.size}", style = MaterialTheme.typography.titleMedium)
                            Text(items.take(3).joinToString(" → ") { it.title } + if (items.size > 3) " …" else "",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
