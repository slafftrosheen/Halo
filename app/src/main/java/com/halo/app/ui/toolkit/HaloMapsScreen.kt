package com.halo.app.ui.toolkit

import com.halo.app.ui.icons.HaloIcon
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.halo.app.R
import com.halo.app.data.toolkit.HaloMapArrival
import com.halo.app.data.toolkit.HaloMapCoordinate
import com.halo.app.data.toolkit.HaloMapDeparture
import com.halo.app.data.toolkit.HaloMapsStore
import com.halo.app.data.toolkit.HaloSavedPlace
import com.halo.app.ui.workspace.WorkspaceAskHaloButton
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.HaloInstrumentAction
import com.halo.app.ui.instruments.HaloInstrumentBar
import com.halo.app.everyday.organizer.OrganizerOccurrence
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

internal enum class MapsPane(@StringRes val label: Int) {
    SEARCH(R.string.halo11_tool_map_saved), KEEP(R.string.halo11_tool_map_place), ROUTE(R.string.halo11_tool_map_route),
    DEPART(R.string.halo11_tool_map_leave), DISTANCE(R.string.halo11_tool_map_distance), PHOTOS(R.string.halo11_tool_map_photos),
    ARRIVED(R.string.halo11_tool_map_arrived), OFFLINE(R.string.halo11_tool_map_offline_area),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HaloMapsScreen(onBack: () -> Unit, placeId: String? = null, eventId: String? = null,
                            occurrenceStart: java.time.Instant? = null, startInPhotos: Boolean = false,
                            onGuidance: ((String?, OrganicMapsTravelMode, Boolean) -> Unit)? = null,
                            onOffline: (String?, Boolean, String?) -> Unit = { _, _, _ -> },
                            accessToken: String? = null) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val time = remember(locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(locale).withZone(ZoneId.systemDefault())
    }
    val scope = rememberCoroutineScope()
    val family = Graph.kidsPreferences
    val loaded by family.loadedState.collectAsStateWithLifecycle()
    val kids by family.enabled.collectAsStateWithLifecycle()
    val pause by Graph.haloPause.state.collectAsStateWithLifecycle()
    val adult = loaded && !kids
    var mode by rememberSaveable(eventId, occurrenceStart, startInPhotos) {
        mutableStateOf(when { eventId != null -> MapsPane.DEPART; startInPhotos -> MapsPane.PHOTOS; else -> MapsPane.SEARCH })
    }
    var selectedId by rememberSaveable(placeId) { mutableStateOf(placeId) }
    var query by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var coordinatesText by rememberSaveable { mutableStateOf("") }
    var draftCoordinates by rememberSaveable { mutableStateOf("") }
    val measure = rememberSaveable(stateSaver = mapEditsSaver) { mutableStateOf(MapEdits(MapItinerary())) }
    val distanceView = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var placeLists by remember { mutableStateOf(false) }
    var routeStartId by rememberSaveable { mutableStateOf<String?>(null) }
    var routeStartText by rememberSaveable { mutableStateOf("") }
    var travelMode by rememberSaveable { mutableStateOf(OrganicMapsTravelMode.WALK) }
    var wheel by rememberSaveable { mutableStateOf(accessToken != null) }
    var access by remember { mutableStateOf<MapAccessRequest?>(null) }
    val privacy by Graph.privacyModes.mode.collectAsStateWithLifecycle()
    val online = privacy == com.halo.app.ai.PrivacyMode.CLOUD && Graph.powerModeEnabled()
    var choosingStart by remember { mutableStateOf(false) }
    var showPlot by rememberSaveable { mutableStateOf(false) }
    var markedArrivalId by remember { mutableStateOf<String?>(null) }
    var reviewArrivalShare by remember { mutableIntStateOf(0) }
    var layerChoices by remember { mutableStateOf(false) }
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var locatePhotos by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableIntStateOf(0) }
    var failed by remember { mutableIntStateOf(0) }
    var reviewHome by remember { mutableStateOf<HaloSavedPlace?>(null) }
    var homeRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!foreground) locatePhotos = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val privateToolsAllowed = adult && foreground && !pause.paused
    LaunchedEffect(privateToolsAllowed) {
        if (!privateToolsAllowed) { access = null; reviewHome = null; choosingStart = false; placeLists = false }
    }
    var claimed by rememberSaveable(accessToken) { mutableStateOf(false) }
    LaunchedEffect(accessToken, privateToolsAllowed) {
        if (accessToken != null && !claimed && privateToolsAllowed) {
            claimed = true
            mode = MapsPane.ROUTE
            access = MapAccessReviews.claim(accessToken, context)
            if (access == null) failed = R.string.editor_map_step_expired
        }
    }
    val organicMapsInstalled = remember(context, foreground) { HaloOrganicMaps.isInstalled(context) }
    val photoToolsAllowed = privateToolsAllowed && locatePhotos && mode in setOf(MapsPane.PHOTOS, MapsPane.ARRIVED)
    val keepPhotosAuthorized by rememberUpdatedState(photoToolsAllowed)
    var photoError by remember { mutableStateOf(false) }
    val photoIndex by produceState<List<HaloMapPhoto>?>(null, photoToolsAllowed) {
        value = null
        photoError = false
        if (!photoToolsAllowed) return@produceState
        try { observeHaloMapPhotos(context.applicationContext) { keepPhotosAuthorized }.collect { value = it } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { photoError = true }
    }
    val photoRows = photoIndex.takeIf { photoToolsAllowed }
    val visible by produceState(emptyList<HaloSavedPlace>(), adult) {
        if (!adult) { value = emptyList(); return@produceState }
        try { HaloMapsStore.observePlaces().collect { value = it } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { value = emptyList(); failed = R.string.halo11_tool_map_read_failed }
    }
    val departure by produceState<HaloMapDeparture?>(null, mode, privateToolsAllowed, eventId, occurrenceStart) {
        if (!privateToolsAllowed || mode != MapsPane.DEPART) { value = null; return@produceState }
        while (true) {
            value = try { HaloMapsStore.nextDeparture(eventId = eventId, occurrenceStart = occurrenceStart) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = R.string.halo11_tool_map_read_failed; null }
            delay(30_000)
        }
    }
    LaunchedEffect(loaded, kids) {
        if (loaded && kids) {
            selectedId = null
            query = ""
            name = ""
            draftCoordinates = ""
            measure.value = MapEdits(MapItinerary())
            distanceView.removeState("measure")
            coordinatesText = ""
            routeStartId = null
            routeStartText = ""
            locatePhotos = false
            markedArrivalId = null
            notice = 0
            failed = 0
        }
    }
    LaunchedEffect(pause.version) { if (pause.paused) locatePhotos = false }
    val selected = visible.firstOrNull { it.id == selectedId }
    val homePlace by produceState<HaloSavedPlace?>(null, privateToolsAllowed, visible, homeRevision) {
        value = null
        if (privateToolsAllowed) {
            try { value = HaloMapsStore.homePlace() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { }
        }
    }
    val draftPoint = parsedCoordinate(draftCoordinates)
    val coordinates = parsedCoordinate(coordinatesText)
    val routeStart = visible.firstOrNull { it.id == routeStartId }
    val startCoordinates = if (routeStartId != null) routeStart?.coordinate else parsedCoordinate(routeStartText)
    val routeDestination = if (selectedId != null) selected?.coordinate else coordinates
    val currentStart by rememberUpdatedState(startCoordinates)
    val currentDestination by rememberUpdatedState(routeDestination)
    val startReady = (routeStartId == null && routeStartText.isBlank()) || startCoordinates != null
    val startLabel = stringResource(R.string.halo11_tool_map_origin)
    val destinationLabel = stringResource(R.string.halo11_tool_map_destination)
    val canShareArrival = privateToolsAllowed && !busy && routeDestination != null &&
        (selected == null || markedArrivalId != selected.id)
    val arrivalPlace = selected.takeIf { mode == MapsPane.ARRIVED && privateToolsAllowed }
    val arrival by produceState<Pair<HaloSavedPlace, HaloMapArrival>?>(null, arrivalPlace) {
        value = null
        val place = arrivalPlace ?: return@produceState
        while (true) {
            try { value = place to HaloMapsStore.arrived(place) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { value = null; failed = R.string.halo11_tool_map_read_failed }
            delay(30_000)
        }
    }

    fun show(next: MapsPane) {
        if (next == MapsPane.DISTANCE && selected != null && measure.value.current.fields.all { it.isBlank() } &&
            measure.value.past.isEmpty() && measure.value.future.isEmpty())
            measure.value = MapEdits(MapItinerary().pick(selected))
        mode = next
        failed = 0
        notice = 0
        if (next != MapsPane.ROUTE) {
            reviewArrivalShare = 0
            choosingStart = false
        }
    }
    fun isUnlockedForeground() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
    fun markArrival(place: HaloSavedPlace) {
        markedArrivalId = place.id
        show(MapsPane.ARRIVED)
    }
    fun keep() {
        val allowed = draftPoint ?: return
        if (!adult || busy || pause.paused || name.isBlank()) return
        busy = true
        scope.launch {
            try {
                selectedId = HaloMapsStore.keep(name, allowed).id
                query = ""
                name = ""
                draftCoordinates = ""
                mode = MapsPane.SEARCH
                notice = R.string.map_place_kept
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = R.string.halo11_tool_map_place_failed }
            finally { busy = false }
        }
    }
    fun dispatchRoute() {
        if (!privateToolsAllowed || busy || !startReady) return
        val place = selected
        val point = routeDestination ?: return
        val origin = routeStart
        val startPoint = startCoordinates
        val transport = travelMode
        val destination = OrganicMapsPoint(point, place?.title ?: destinationLabel)
        val start = startPoint?.let { OrganicMapsPoint(it, origin?.title ?: startLabel) }
        busy = true
        failed = 0
        scope.launch {
            try {
                val approval = family.adultActionRevision()
                val modeVersion = Graph.privacyModes.revision
                val pauseVersion = Graph.haloPause.state.value.version
                if (place != null) require(HaloMapsStore.readPlace(place.id) == place)
                if (origin != null) require(HaloMapsStore.readPlace(origin.id) == origin)
                family.requireAdultAction(approval)
                Graph.haloPause.requireActive()
                check(isUnlockedForeground() && mode == MapsPane.ROUTE && currentDestination == point && currentStart == startPoint &&
                    travelMode == transport && Graph.privacyModes.revision == modeVersion && Graph.haloPause.state.value.version == pauseVersion)
                check(!wheel)
                val uri = if (start == null) HaloOrganicMaps.destination(destination) else HaloOrganicMaps.route(start, destination, transport)
                HaloOrganicMaps.open(context, uri)
                if (markedArrivalId == place?.id) markedArrivalId = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: ActivityNotFoundException) { failed = R.string.halo11_tool_map_no_app }
            catch (_: Exception) { failed = R.string.halo11_tool_map_route_failed }
            finally { busy = false }
        }
    }
    fun proposeStepFree() {
        if (!privateToolsAllowed || busy || !wheel) return
        val from = startCoordinates ?: return
        val to = routeDestination ?: return
        try {
            access = MapAccessRequest(from, to, routeStart, selected, HaloRecordAuthority.current(Graph.haloPause))
            failed = 0
        } catch (_: Exception) { failed = R.string.editor_map_step_missing }
    }
    val approval = access
    if (approval != null && privateToolsAllowed) AccessibleRouteReview(approval, busy, online, { access = null }) {
        if (isUnlockedForeground() && !busy) {
            busy = true
            failed = 0
            scope.launch {
                try {
                    approval.recheck(context)
                    check(access === approval && wheel && isUnlockedForeground() && mode == MapsPane.ROUTE)
                    approval.launchAfterConfirmation(context)
                } catch (e: CancellationException) { throw e }
                catch (_: ActivityNotFoundException) { failed = R.string.halo11_tool_map_no_app }
                catch (_: Exception) { failed = R.string.editor_map_step_expired }
                finally { access = null; busy = false }
            }
        }
    }
    fun openProvider(send: () -> Unit) {
        if (!privateToolsAllowed || busy) return
        failed = 0
        try {
            family.adultActionRevision()
            check(isUnlockedForeground())
            Graph.haloPause.requireActive()
            send()
        } catch (_: ActivityNotFoundException) { failed = R.string.halo11_tool_map_no_app }
        catch (_: Exception) { failed = R.string.halo11_tool_map_route_failed }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Halo11ToolHeader(R.string.halo11_tool_maps_title, onBack)
        if (adult) MapsPaneChooser(mode, !busy, ::show)
        val scroll = MapsPane.entries.map { pane -> key(pane) { rememberScrollState() } }[mode.ordinal]
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (adult) {
                FieldSensors()
                TextButton({ onOffline(null, false, null) }, enabled = privateToolsAllowed) {
                    Text(stringResource(R.string.halo11_offline_title))
                }
                homePlace?.let { home ->
                    TextButton({ onOffline(home.id, false, null) }, enabled = privateToolsAllowed && !busy) {
                        Text(stringResource(R.string.halo11_map_go_home))
                    }
                }
                HaloOfflineMapCredits()
                when (mode) {
                    MapsPane.SEARCH -> {
                        HaloTextField(query, { query = it.take(120) }, modifier = Modifier.fillMaxWidth(),
                            kind = VoiceFieldKind.SEARCH, singleLine = true, clearable = true,
                            label = { Text(stringResource(R.string.halo11_tool_map_search)) })
                        if (query.isNotBlank()) {
                            TextButton({ onOffline(null, false, query.trim()) }, enabled = privateToolsAllowed) {
                                Text(stringResource(R.string.halo11_offline_search_places))
                            }
                        }
                        if (query.isNotBlank() && organicMapsInstalled) {
                            TextButton({
                                openProvider { HaloOrganicMaps.open(context, HaloOrganicMaps.search(query.trim(), locale.language)) }
                            }, enabled = privateToolsAllowed) { Text(stringResource(R.string.halo11_tool_map_provider_search)) }
                        }
                        val matches = remember(visible, query) { matchingSavedPlaces(visible, query) }
                        if (matches.isNotEmpty()) {
                            FilterChip(showPlot, { showPlot = !showPlot },
                                label = { Text(stringResource(R.string.halo11_tool_map_local_plot)) })
                            if (showPlot) PlacePlot(matches, selectedId) { selectedId = it.id }
                        }
                        SavedPlaceResults(matches, query, selectedId, homePlace?.id, privateToolsAllowed && !busy,
                            onSelect = { selectedId = it }, onNewPlace = { show(MapsPane.KEEP) },
                            onClear = { query = "" },
                            onRoute = { onOffline(it.id, false, null) }, onArrival = ::markArrival,
                            onReviewHome = { reviewHome = it },
                            onMeasure = {
                                measure.value = measure.value.change(measure.value.current.pick(it))
                                show(MapsPane.DISTANCE)
                            })
                    }
                    MapsPane.KEEP -> {
                        OutlinedTextField(name, { name = it.take(120) }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text(stringResource(R.string.halo11_tool_map_label)) }, enabled = !busy)
                        CoordinateField(draftCoordinates, { draftCoordinates = it }, R.string.halo11_tool_map_coordinates)
                        if (draftCoordinates.isNotBlank() && draftPoint == null) Text(stringResource(R.string.halo11_tool_map_invalid))
                        Button(::keep, enabled = draftPoint != null && name.isNotBlank() && privateToolsAllowed && !busy) {
                            Text(stringResource(R.string.halo11_tool_map_place))
                        }
                    }
                    MapsPane.ROUTE -> {
                        FilterChip(wheel, { wheel = !wheel }, enabled = !busy && privateToolsAllowed,
                            label = { Text(stringResource(R.string.editor_map_step)) })
                        Text(stringResource(if (wheel) R.string.editor_map_step_copy else R.string.halo11_tool_map_route_help))
                        if (selected != null) {
                            Text(selected.title, style = MaterialTheme.typography.titleLarge)
                            Text(selected.coordinate.toString())
                            TextButton({ selectedId = null }) { Text(stringResource(R.string.halo11_tool_map_select)) }
                        } else {
                            if (selectedId != null) Text(stringResource(R.string.editor_map_missing), color = MaterialTheme.colorScheme.error)
                            CoordinateField(coordinatesText, { coordinatesText = it; selectedId = null }, R.string.halo11_tool_map_coordinates)
                            if (coordinatesText.isNotBlank() && coordinates == null) Text(stringResource(R.string.halo11_tool_map_invalid))
                        }
                        Box {
                            if (visible.any { it.id != selected?.id }) {
                                TextButton({ choosingStart = true }, enabled = !busy && privateToolsAllowed) {
                                    Text(stringResource(R.string.halo11_tool_map_pick_origin))
                                }
                                if (choosingStart && privateToolsAllowed && !busy) SavedPointPicker(
                                    visible.filterNot { it.id == selected?.id }, { choosingStart = false },
                                    onPick = { source ->
                                        routeStartId = source.id
                                        routeStartText = ""
                                        choosingStart = false
                                    }, onProvider = {
                                        routeStartId = null
                                        routeStartText = ""
                                        choosingStart = false
                                    })
                            }
                        }
                        if (routeStart != null) {
                            Text(stringResource(R.string.halo11_tool_map_selected_origin, routeStart.title))
                            Text(routeStart.coordinate.toString())
                            TextButton({ routeStartId = null; routeStartText = "" }, enabled = !busy) {
                                Text(stringResource(R.string.halo11_tool_map_start_in_provider))
                            }
                        } else {
                            if (routeStartId != null) Text(stringResource(R.string.editor_map_missing), color = MaterialTheme.colorScheme.error)
                            CoordinateField(routeStartText, { routeStartId = null; routeStartText = it }, if (wheel) R.string.editor_map_step_from else R.string.halo11_tool_map_origin_optional)
                            if (!startReady) Text(stringResource(R.string.halo11_tool_map_invalid), color = MaterialTheme.colorScheme.error)
                        }
                        if (wheel) {
                            val set = startCoordinates != null && routeDestination != null && startCoordinates != routeDestination
                            if (!set || !online) Text(stringResource(if (!set) R.string.editor_map_step_missing else R.string.editor_map_step_power))
                            Button(::proposeStepFree, enabled = set && privateToolsAllowed && !busy) {
                                Text(stringResource(R.string.editor_map_review_step))
                            }
                        } else {
                        if (startCoordinates != null || selected != null && onGuidance != null) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OrganicMapsTravelMode.entries.forEach { type ->
                                    FilterChip(type == travelMode, { travelMode = type }, enabled = !busy,
                                        label = { Text(stringResource(type.label)) })
                                }
                            }
                        } else Text(stringResource(R.string.halo11_tool_map_provider_pick_start), style = MaterialTheme.typography.bodySmall)
                        if (selected != null && onGuidance != null && startCoordinates == null && startReady) {
                            FilledTonalButton({ onGuidance(selected.id, travelMode, false) }, enabled = privateToolsAllowed && !busy) {
                                Text(stringResource(R.string.editor_map_directions) + " · " + stringResource(travelMode.label))
                            }
                            Text(stringResource(R.string.halo11_tool_map_provider_pick_start), style = MaterialTheme.typography.bodySmall)
                        }
                        if (organicMapsInstalled) {
                            Button(::dispatchRoute, enabled = routeDestination != null && privateToolsAllowed && startReady && !busy) {
                                Text(stringResource(if (startCoordinates == null) R.string.halo11_tool_map_open else R.string.halo11_tool_map_provider_route))
                            }
                        } else {
                            Text(stringResource(R.string.halo11_tool_map_no_app))
                            TextButton({ show(MapsPane.OFFLINE) }, enabled = privateToolsAllowed) {
                                Text(stringResource(R.string.halo11_tool_map_offline_area))
                            }
                        }
                        }
                        if (selected != null) OutlinedButton({ markArrival(selected) }, enabled = privateToolsAllowed) {
                            Text(stringResource(R.string.halo11_tool_map_mark_arrived))
                        }
                        if (selected == null || markedArrivalId != selected.id) {
                            HaloMapShareArrival(canShareArrival, reviewArrivalShare)
                        }
                    }
                    MapsPane.DEPART -> {
                        val next = departure
                        if (next == null) Text(stringResource(R.string.halo11_tool_map_leave_none))
                        else {
                            Text(next.title, style = MaterialTheme.typography.titleLarge)
                            val leaveBy = stringResource(R.string.halo11_tool_map_leave_at, time.format(next.departAt))
                            Text(leaveBy)
                            next.destination?.let { destination ->
                                Text(destination, style = MaterialTheme.typography.bodyMedium)
                                Button(onClick = {
                                    busy = true
                                    scope.launch {
                                        try {
                                            check(isUnlockedForeground())
                                            val current = HaloMapsStore.nextDeparture(eventId = eventId, occurrenceStart = occurrenceStart)
                                            check(current == next && isUnlockedForeground())
                                            val saved = visible.singleOrNull { it.title.equals(destination, ignoreCase = true) }
                                            onOffline(saved?.id, false, destination.takeIf { saved == null })
                                        } catch (cancelled: CancellationException) { throw cancelled }
                                        catch (_: Exception) { failed = R.string.halo11_tool_map_route_failed }
                                        finally { busy = false }
                                    }
                                }, enabled = privateToolsAllowed && !busy) {
                                    Text(stringResource(R.string.halo11_tool_map_route))
                                }
                            }
                            val summary = stringResource(R.string.halo11_tool_map_summary, next.title, leaveBy)
                            key(next) {
                                HaloReviewedDeviceText(summary, locale.toLanguageTag(), privateToolsAllowed) {
                                    HaloMapsStore.nextDeparture(eventId = eventId, occurrenceStart = occurrenceStart) == next
                                }
                            }
                        }
                    }
                    MapsPane.DISTANCE -> distanceView.SaveableStateProvider("measure") {
                        OutlinedButton({ placeLists = true }, enabled = privateToolsAllowed && !busy && visible.isNotEmpty()) {
                            Text(stringResource(R.string.editor_map_sets))
                        }
                        MapDistance(visible, selected, privateToolsAllowed && !busy, measure)
                    }
                    MapsPane.OFFLINE -> {
                        Text(stringResource(R.string.halo11_tool_map_offline_area), style = MaterialTheme.typography.titleLarge)
                        Button({ onOffline(null, true, null) }, enabled = privateToolsAllowed) {
                            Text(stringResource(R.string.halo11_offline_search_regions))
                        }
                        Text(stringResource(R.string.halo11_tool_map_download_help))
                        Text(stringResource(R.string.halo11_tool_map_provider_capabilities), style = MaterialTheme.typography.bodySmall)
                        if (organicMapsInstalled) Button({
                            openProvider { HaloOrganicMaps.openOfflineAreas(context) }
                        }, enabled = privateToolsAllowed) { Text(stringResource(R.string.halo11_tool_map_open)) }
                        else Button({
                            openProvider { HaloOrganicMaps.openHomepage(context) }
                        }, enabled = privateToolsAllowed) { Text(stringResource(R.string.halo11_tool_map_get_provider)) }
                    }
                    MapsPane.PHOTOS -> MapPhotosPanel(
                        enabled = photoToolsAllowed,
                        mayEnable = privateToolsAllowed,
                        onToggle = { locatePhotos = it },
                        photos = photoRows,
                        failed = photoError,
                    )
                    MapsPane.ARRIVED -> {
                        val here = arrivalPlace
                        if (here == null) Text(stringResource(R.string.halo11_tool_map_arrived_unavailable))
                        else {
                            Text(here.title, style = MaterialTheme.typography.titleLarge)
                            Text(stringResource(R.string.halo11_tool_map_arrived_manual))
                            val recent = arrival?.takeIf { it.first == here }?.second
                            if (recent != null) {
                                MapArrivalEvents(R.string.halo11_tool_map_arrived_next, recent.upcoming, time)
                                MapArrivalEvents(R.string.halo11_tool_map_arrived_past, recent.previous, time)
                            } else if (failed == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                            val nearby = remember(here, photoRows) {
                                photoRows?.filter { HaloMapsStore.straightLineKm(here.coordinate, it.coordinate) <= .25 }
                            }
                            MapPhotosPanel(photoToolsAllowed, privateToolsAllowed, { locatePhotos = it }, nearby, photoError)
                        }
                    }
                }
            } else Text(stringResource(R.string.halo11_tool_map_disabled))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (notice != 0) Text(stringResource(notice))
            if (failed != 0) Text(stringResource(failed), color = MaterialTheme.colorScheme.error)
        }
        if (adult) {
            Box {
                DropdownMenu(layerChoices, onDismissRequest = { layerChoices = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.halo11_tool_map_saved)) }, onClick = {
                        show(MapsPane.SEARCH)
                        showPlot = true
                        layerChoices = false
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.halo11_tool_map_photos)) }, onClick = {
                        show(MapsPane.PHOTOS)
                        layerChoices = false
                    })
                }
            }
            HaloInstrumentBar("maps", mapOf(
                    "maps.offline_areas" to HaloInstrumentAction({ onOffline(null, true, null) }, privateToolsAllowed && !busy,
                unavailableReason = R.string.editor_map_need_unlock),
                "maps.saved_lists" to HaloInstrumentAction({ placeLists = true }, privateToolsAllowed && !busy && visible.isNotEmpty(),
                unavailableReason = if (visible.isEmpty()) R.string.editor_map_need_place else R.string.editor_map_need_unlock),
                "maps.bike_routes" to HaloInstrumentAction({
                    wheel = false
                travelMode = OrganicMapsTravelMode.BIKE
                if (startCoordinates != null || selectedId == null && coordinates != null) show(MapsPane.ROUTE)
                else onGuidance?.invoke(selected?.id, OrganicMapsTravelMode.BIKE, false)
            }, privateToolsAllowed && !busy && onGuidance != null, mode == MapsPane.ROUTE && travelMode == OrganicMapsTravelMode.BIKE,
                unavailableReason = R.string.editor_map_need_unlock),
                "maps.glasses_steps" to HaloInstrumentAction({ onGuidance?.invoke(selected?.id, travelMode, true) },
                privateToolsAllowed && !busy && onGuidance != null, unavailableReason = R.string.editor_map_need_unlock),
                "maps.step_free_routes" to HaloInstrumentAction({ show(MapsPane.ROUTE); wheel = true },
                    privateToolsAllowed && !busy, selected = mode == MapsPane.ROUTE && wheel, unavailableReason = R.string.editor_map_need_unlock),
                "maps.search" to HaloInstrumentAction({ show(MapsPane.SEARCH) }, !busy, mode == MapsPane.SEARCH),
                "maps.leave_by" to HaloInstrumentAction({ show(MapsPane.DEPART) }, !busy, mode == MapsPane.DEPART),
                "maps.route" to HaloInstrumentAction({ wheel = false; show(MapsPane.ROUTE) }, !busy, mode == MapsPane.ROUTE && !wheel),
                "maps.turn" to HaloInstrumentAction({ onOffline(selectedId, false, null) }, privateToolsAllowed && !busy),
                "maps.layers" to HaloInstrumentAction({ layerChoices = true }, !busy, showPlot || mode == MapsPane.PHOTOS),
                "maps.measure" to HaloInstrumentAction({ show(MapsPane.DISTANCE) }, !busy, mode == MapsPane.DISTANCE),
                "maps.save_place" to HaloInstrumentAction({ show(MapsPane.KEEP) }, !busy, mode == MapsPane.KEEP),
                "maps.photos_here" to HaloInstrumentAction({ show(MapsPane.PHOTOS) }, !busy, mode == MapsPane.PHOTOS),
                "maps.offline" to HaloInstrumentAction({ onOffline(null, true, null) }, privateToolsAllowed && !busy, mode == MapsPane.OFFLINE),
                "maps.share_arrival" to HaloInstrumentAction({ show(MapsPane.ROUTE); reviewArrivalShare++ }, canShareArrival),
            ), primary = "maps.search")
        }
    }
    if (placeLists && privateToolsAllowed) {
        val byPoint = remember(visible) { visible.groupBy { it.coordinate }.mapValues { it.value.singleOrNull() } }
        val fields = measure.value.current.fields.filter(String::isNotBlank)
        val points = fields.mapNotNull { byPoint[parsedCoordinate(it)] }.takeIf { it.size == fields.size }.orEmpty()
        MapPlaceLists(visible, points.ifEmpty { listOfNotNull(selected) }, { placeLists = false }) { plan ->
            measure.value = measure.value.change(plan)
            placeLists = false
            show(MapsPane.DISTANCE)
        }
    }
    reviewHome?.takeIf { privateToolsAllowed }?.let { home ->
        AlertDialog(onDismissRequest = { reviewHome = null },
            title = { Text(stringResource(R.string.halo11_map_set_home)) },
            text = { Text(stringResource(R.string.halo11_map_set_home_review, home.title)) },
            confirmButton = {
                TextButton(onClick = {
                    reviewHome = null
                    busy = true
                    scope.launch {
                        try {
                            HaloMapsStore.setHomePlace(home) { check(isUnlockedForeground()) }
                            homeRevision++
                            notice = R.string.halo11_map_home_saved
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { failed = R.string.halo11_tool_map_place_failed }
                        finally { busy = false }
                    }
                }, enabled = !busy) { Text(stringResource(R.string.halo11_map_set_home)) }
            },
            dismissButton = { TextButton(onClick = { reviewHome = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
}

@Composable
internal fun MapsPaneChooser(mode: MapsPane, enabled: Boolean, change: (MapsPane) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = enabled) {
            Text(stringResource(mode.label), Modifier.weight(1f))
            HaloIcon(R.drawable.halo_ic_chevron_down, null)
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            MapsPane.entries.filterNot { it == MapsPane.ARRIVED }.forEach { pane ->
                DropdownMenuItem(text = { Text(stringResource(pane.label)) },
                    modifier = Modifier.semantics { selected = mode == pane },
                    onClick = { expanded = false; if (mode != pane) change(pane) })
            }
        }
    }
}

internal fun matchingSavedPlaces(places: List<HaloSavedPlace>, query: String): List<HaloSavedPlace> {
    if (query.isBlank()) return places
    val words = normalizeToolQuery(query)
    if (words.isEmpty()) return places.filter { it.title.contains(query.trim()) }
    val tokens = words.split(' ')
    return places.filter { place ->
        val name = normalizeToolQuery(place.title)
        tokens.all { name.contains(it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SavedPlaceResults(places: List<HaloSavedPlace>, query: String, selectedId: String?, homeId: String?,
    enabled: Boolean, onSelect: (String?) -> Unit, onNewPlace: () -> Unit, onClear: () -> Unit,
    onRoute: (HaloSavedPlace) -> Unit, onArrival: (HaloSavedPlace) -> Unit, onReviewHome: (HaloSavedPlace) -> Unit,
    onMeasure: ((HaloSavedPlace) -> Unit)? = null) {
    if (places.isEmpty()) {
        Text(stringResource(if (query.isBlank()) R.string.map_saved_intro else R.string.halo11_tool_map_search_empty))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (query.isNotBlank()) TextButton(onClick = onClear) { Text(stringResource(R.string.find_clear)) }
            OutlinedButton(onClick = onNewPlace, enabled = enabled) { Text(stringResource(R.string.map_add_place)) }
        }
        return
    }
    var limit by remember(query) { mutableIntStateOf(40) }
    val selectedPlace = places.firstOrNull { it.id == selectedId }
    val displayed = places.take(limit).let { rows ->
        if (selectedPlace != null && selectedPlace !in rows) listOf(selectedPlace) + rows else rows
    }
    displayed.forEach { place ->
        val active = place.id == selectedId
        Card(onClick = { onSelect(if (active) null else place.id) }, enabled = enabled,
            modifier = Modifier.fillMaxWidth().semantics { selected = active }) {
            ListItem(headlineContent = { Text(place.title) }, supportingContent = { Text(place.coordinate.toString()) },
                trailingContent = { HaloIcon(R.drawable.halo_ic_chevron_down, null) },
                colors = ListItemDefaults.colors(containerColor = if (active)
                    MaterialTheme.colorScheme.secondaryContainer else Color.Transparent))
        }
        if (active) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onRoute(place) }, enabled = enabled) { Text(stringResource(R.string.halo11_tool_map_route)) }
            // Maps stores coordinates in local provenance only. Reuse its exact name-only note.
            WorkspaceAskHaloButton(title = stringResource(R.string.halo11_tool_map_place), body = place.title,
                question = stringResource(R.string.ask_more_place), enabled = enabled, existingId = place.id,
                notice = stringResource(R.string.ask_more_place_scope),
                checkSaved = { HaloMapsStore.readPlace(place.id) == place })
            if (onMeasure != null) OutlinedButton(onClick = { onMeasure(place) }, enabled = enabled) {
                Text(stringResource(R.string.halo11_tool_map_distance))
            }
            OutlinedButton(onClick = { onArrival(place) }, enabled = enabled) {
                Text(stringResource(R.string.halo11_tool_map_mark_arrived))
            }
            if (place.id != homeId) TextButton(onClick = { onReviewHome(place) }, enabled = enabled) {
                Text(stringResource(R.string.halo11_map_set_home))
            }
        }
    }
    if (displayed.size < places.size) TextButton(onClick = { limit += 40 }) { Text(stringResource(R.string.map_more_places)) }
}

@Composable
private fun CoordinateField(value: String, onValue: (String) -> Unit, @StringRes label: Int) {
    OutlinedTextField(value, { onValue(it.take(48)) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(label)) })
}

internal fun parsedCoordinate(value: String): HaloMapCoordinate? = runCatching { HaloMapsStore.coordinate(value) }.getOrNull()

@Composable
internal fun SavedPointPicker(places: List<HaloSavedPlace>, dismiss: () -> Unit,
    onPick: (HaloSavedPlace) -> Unit, onProvider: (() -> Unit)? = null) {
    var query by remember { mutableStateOf("") }
    val matches = remember(places, query) { matchingSavedPlaces(places, query) }
    Dialog(onDismissRequest = dismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HaloTextField(query, { query = it.take(120) }, VoiceFieldKind.SEARCH, Modifier.fillMaxWidth(),
                    clearable = true, singleLine = true, label = { Text(stringResource(R.string.halo11_tool_map_search)) })
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    if (onProvider != null && query.isBlank()) item {
                        TextButton(onClick = onProvider) { Text(stringResource(R.string.halo11_tool_map_start_in_provider)) }
                    }
                    if (matches.isEmpty()) item { Text(stringResource(R.string.halo11_tool_map_search_empty)) }
                    items(matches, key = { it.id }) { place ->
                        Surface(onClick = { onPick(place) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                            Column(Modifier.padding(8.dp)) {
                                Text(place.title, style = MaterialTheme.typography.titleSmall)
                                Text(place.coordinate.toString(), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) }
            }
        }
    }
}

@Composable
internal fun PlacePlot(places: List<HaloSavedPlace>, selectedId: String?, choose: (HaloSavedPlace) -> Unit) {
    val byId = remember(places) { places.associateBy { it.id } }
    val dots = remember(places) { places.map { MapPlotDot(it.id, it.coordinate) } }
    MapCoordinatePlot(dots, selectedId, stringResource(R.string.halo11_tool_map_local_plot)) { id ->
        byId[id]?.let(choose)
    }
}

private data class MapPlotDot(val id: String, val coordinate: HaloMapCoordinate)

@Composable
private fun MapCoordinatePlot(
    points: List<MapPlotDot>, selectedId: String?, label: String, choose: (String) -> Unit,
) {
    val dots = points.take(250)
    if (dots.isEmpty()) return
    val faint = MaterialTheme.colorScheme.outlineVariant
    val tint = MaterialTheme.colorScheme.primary
    val highlighted = MaterialTheme.colorScheme.tertiary
    val current by rememberUpdatedState(choose)
    val lowX = dots.minOf { it.coordinate.longitude }
    val highX = dots.maxOf { it.coordinate.longitude }
    val lowY = dots.minOf { it.coordinate.latitude }
    val highY = dots.maxOf { it.coordinate.latitude }
    fun plot(width: Float, height: Float): List<Offset> {
        val dx = (highX - lowX).coerceAtLeast(.0001)
        val dy = (highY - lowY).coerceAtLeast(.0001)
        return dots.map { dot ->
            val longitude = if (highX == lowX) .5 else (dot.coordinate.longitude - lowX) / dx
            val latitude = if (highY == lowY) .5 else 1 - (dot.coordinate.latitude - lowY) / dy
            Offset((width * (.1 + longitude * .8)).toFloat(), (height * (.1 + latitude * .8)).toFloat())
        }
    }
    Text(label, style = MaterialTheme.typography.labelMedium)
    Canvas(Modifier.fillMaxWidth().height(192.dp).pointerInput(dots) {
        detectTapGestures { tap ->
            val points = plot(size.width.toFloat(), size.height.toFloat())
            val chosen = points.indices.minByOrNull { (points[it] - tap).getDistance() }
            if (chosen != null && (points[chosen] - tap).getDistance() < 28.dp.toPx()) current(dots[chosen].id)
        }
    }) {
        (1..4).forEach { index ->
            val x = size.width * index / 5
            val y = size.height * index / 5
            drawLine(faint, Offset(x, 0f), Offset(x, size.height))
            drawLine(faint, Offset(0f, y), Offset(size.width, y))
        }
        plot(size.width, size.height).forEachIndexed { index, point ->
            val chosen = dots[index].id == selectedId
            drawCircle(if (chosen) highlighted else tint, if (chosen) 8.dp.toPx() else 5.dp.toPx(), point)
        }
    }
}

@Composable
private fun MapArrivalEvents(@StringRes heading: Int, events: List<OrganizerOccurrence>, time: DateTimeFormatter) {
    Text(stringResource(heading), style = MaterialTheme.typography.titleMedium)
    if (events.isEmpty()) Text(stringResource(R.string.halo11_tool_map_arrived_no_events))
    for (event in events) {
        ListItem(headlineContent = { Text(event.record.title) }, supportingContent = {
            Text(time.format(event.start))
        })
    }
}

@Composable
private fun MapPhotosPanel(
    enabled: Boolean, mayEnable: Boolean, onToggle: (Boolean) -> Unit, photos: List<HaloMapPhoto>?, failed: Boolean,
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(enabled) { if (!enabled) selectedId = null }
    Text(stringResource(R.string.halo11_tool_map_photos), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.halo11_tool_map_photos_privacy), style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Switch(enabled, onToggle, enabled = mayEnable)
        Text(stringResource(R.string.halo11_tool_map_photos_enable))
    }
    if (!enabled) return
    if (photos.isNullOrEmpty()) {
        when {
            failed -> Text(stringResource(R.string.halo11_tool_map_photos_error))
            photos == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> Text(stringResource(R.string.halo11_tool_map_photos_empty))
        }
        return
    }
    val dots = remember(photos) { photos.map { MapPlotDot(it.id, it.coordinate) } }
    MapCoordinatePlot(dots, selectedId, stringResource(R.string.halo11_tool_map_photos_plot)) { selectedId = it }
    val photo = photos.firstOrNull { it.id == selectedId }
    if (photo != null) {
        val context = LocalContext.current
        val request = remember(context, photo.uri) {
            ImageRequest.Builder(context).data(photo.uri).diskCachePolicy(CachePolicy.DISABLED)
                .memoryCachePolicy(CachePolicy.DISABLED).build()
        }
        AsyncImage(request, contentDescription = photo.title, modifier = Modifier.fillMaxWidth().height(200.dp))
    }
    for (item in photos.take(24)) {
        TextButton({ selectedId = item.id }) { Text(item.title) }
    }
}
