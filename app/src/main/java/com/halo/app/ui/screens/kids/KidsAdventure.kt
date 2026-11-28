package com.halo.app.ui.screens.kids

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class AdventureArt(val learn: String, val make: String, val find: String, val tell: String = "💬")

private fun adventureArt(topic: KidsCardTopic): AdventureArt = when (topic) {
    KidsCardTopic.ANIMALS -> AdventureArt("🐱", "✏️", "🪶")
    KidsCardTopic.COUNTING -> AdventureArt("🍎", "🎨", "🪨")
    KidsCardTopic.NATURE -> AdventureArt("🌻", "☀️", "🍃")
    KidsCardTopic.DINOSAURS -> AdventureArt("🦖", "🦕", "🦴")
}

@StringRes internal fun adventureTitle(topic: KidsCardTopic): Int = when (topic) {
    KidsCardTopic.ANIMALS -> R.string.halo11_coach_adventure_animals
    KidsCardTopic.COUNTING -> R.string.halo11_coach_adventure_counts
    KidsCardTopic.NATURE -> R.string.halo11_coach_adventure_nature
    KidsCardTopic.DINOSAURS -> R.string.kids_dinosaurs_title
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KidsAdventureHome(owner: KidsCardShelf, requested: Boolean, requestedDay: String?,
    onRequestHandled: () -> Unit, onBook: () -> Unit) {
    val shelf by owner.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val locale = androidx.compose.ui.platform.LocalResources.current.configuration.locales[0].toLanguageTag()
    val today by produceState(LocalDate.now()) {
        while (true) { value = LocalDate.now(); delay(15_000) }
    }
    var openDay by rememberSaveable { mutableStateOf<String?>(null) }
    val day = openDay?.let { LocalDate.parse(it) }
    val current = day?.let { shelf?.adventureFor(it) }
    val daily = shelf?.adventureFor(today)
    var busy by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var operation by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun load() {
        scope.launch {
            try { owner.load(); loadError = false }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { loadError = true }
        }
    }
    LaunchedEffect(owner) { load() }
    LaunchedEffect(requested, requestedDay) {
        if (requested) {
            failure = null
            openDay = requestedDay ?: today.toString()
            onRequestHandled()
        }
    }
    fun runLessonAction(error: String, action: suspend (() -> Unit) -> Unit) {
        if (busy || !Graph.kidsPreferences.enabled.value || Graph.isHaloPaused()) return
        val revision = runCatching { Graph.kidsPreferences.presentationRevision() }.getOrNull() ?: return
        busy = true
        failure = null
        operation = scope.launch {
            try {
                action {
                    Graph.kidsPreferences.requirePresentation(revision)
                    check(Graph.kidsPreferences.enabled.value && !Graph.isHaloPaused() &&
                        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                }
            } catch (_: TimeoutCancellationException) { failure = error }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failure = error }
            finally { busy = false }
        }
    }
    fun generate() {
        val snapshot = shelf ?: return
        if (day != today || current != null || snapshot.topics.isEmpty() ||
            snapshot.adventures.any { it.day == today && it.stem?.hasGeneratedLesson == true }) return
        runLessonAction("Halo couldn’t generate today’s lesson with the available model. Try again when a model is ready.") { verify ->
            val lesson = generateKidsStemMission(snapshot, preferred = null, locale = locale)
            owner.startStemMission(today, snapshot.age, lesson, verify)
        }
    }
    LaunchedEffect(openDay, shelf != null) {
        if (!busy && day == today && failure == null) generate()
    }
    fun close() {
        operation?.cancel()
        if (Graph.readAloud.state.value?.id?.startsWith("kids-daily:") == true) Graph.readAloud.stop()
        openDay = null
    }
    DisposableEffect(Unit) {
        onDispose { if (Graph.readAloud.state.value?.id?.startsWith("kids-daily:") == true) Graph.readAloud.stop() }
    }

    KidsCard {
        KidsPrimaryButton(onClick = { failure = null; openDay = today.toString() }, modifier = Modifier.fillMaxWidth()) {
            Column {
                Text(uiText("Today’s STEM lesson"))
                daily?.let { Text(it.displayTitle(), style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
    if (day != null) ModalBottomSheet(onDismissRequest = ::close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 620.dp).verticalScroll(rememberScrollState())
            .navigationBarsPadding().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(current?.displayTitle() ?: uiText("Today’s STEM lesson"), style = MaterialTheme.typography.headlineSmall)
            when {
                loadError -> TextButton(onClick = ::load) { Text(uiText("Retry loading My Book")) }
                shelf == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                current != null -> {
                    val mission = requireNotNull(current.stem)
                    if (mission.hasGeneratedLesson) {
                        Text(mission.lesson, style = MaterialTheme.typography.bodyLarge)
                        TextButton(onClick = {
                            runLessonAction("Couldn’t read this lesson aloud.") {
                                check(readKidsText("kids-daily:${current.day}", mission.lesson, locale, localOnly = true))
                            }
                        }, enabled = !busy) { Text(uiText("Read lesson aloud")) }
                    }
                    if (current.complete) {
                        Text(uiText("Lesson saved in My Book"), style = MaterialTheme.typography.titleMedium)
                        if (current.observation.isNotBlank()) Text(current.observation)
                        AdventurePageTiles(current)
                        KidsPrimaryButton(onClick = { close(); onBook() }) { Text(uiText("Open My Book")) }
                    } else {
                        key(current.day) {
                            KidsStemMissionPanel(current, busy) { stop, answer, observation ->
                                runLessonAction("Couldn’t save this step. Try again.") { verify ->
                                    owner.finishAdventureStop(current.day, current.topic, stop, answer, observation, verify)
                                }
                            }
                        }
                    }
                }
                busy -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(uiText("Writing today’s lesson…"))
                }
                shelf?.topics.isNullOrEmpty() || shelf?.adventures.orEmpty().any { it.day == day && it.stem?.hasGeneratedLesson == true } ->
                    Text(uiText("Ask a grown-up to review which topics are available."))
                day == today -> KidsPrimaryButton(onClick = ::generate) { Text(uiText("Generate today’s lesson")) }
                else -> Text(uiText("This lesson is currently unavailable."))
            }
            failure?.let { Text(uiText(it), color = MaterialTheme.colorScheme.error) }
            if (KidsCardTopic.DINOSAURS !in shelf?.topics.orEmpty() && shelf != null && day == today) {
                TextButton(onClick = {
                    runLessonAction("Couldn’t send the topic request. Try again.") { verify -> owner.requestDinosaurs(verify) }
                }, enabled = !busy && shelf?.dinosaurRequest != true) {
                    Text(stringResource(if (shelf?.dinosaurRequest == true) R.string.kids_topic_asked else R.string.kids_dinosaurs_request))
                }
            }
            TextButton(onClick = ::close) { Text(uiText("Close")) }
        }
    }
}

@Composable
private fun KidsAdventurePage.displayTitle(): String =
    stem?.let { if (it.hasGeneratedLesson) it.title else uiText(it.activity.title) } ?: stringResource(adventureTitle(topic))


@Composable
private fun AdventurePageTiles(page: KidsAdventurePage) {
    val art = adventureArt(page.topic)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        page.age.stops.forEachIndexed { index, stop ->
            val finished = stop in page.done
            Surface(shape = MaterialTheme.shapes.medium, color = if (finished) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant) {
                Text(if (finished) listOf(art.learn, art.make, art.find, art.tell)[index] else "○",
                    Modifier.padding(10.dp), style = MaterialTheme.typography.headlineSmall)
            }
        }
    }
    if (page.drawing.isNotEmpty()) {
        val (copies, ink) = kidsLessonInk(page.drawing)
        com.halo.app.ui.screens.notebook.CanvasSketchPreview(ink, Modifier.fillMaxWidth().height(160.dp),
            mirrorCopies = copies, strokeWidthFraction = .06f)
    }
}

@Composable
internal fun KidsAdventureBookPages(pages: List<KidsAdventurePage>, onResume: ((LocalDate) -> Unit)?) {
    val locale = androidx.compose.ui.platform.LocalResources.current.configuration.locales[0]
    val date = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    var visible by rememberSaveable { mutableIntStateOf(12) }
    pages.sortedByDescending { it.day }.take(visible).forEach { page ->
        KidsCard {
            Text(page.displayTitle(), style = MaterialTheme.typography.titleMedium)
            Text(date.format(page.day), style = MaterialTheme.typography.labelMedium)
            if (page.stem?.hasGeneratedLesson == true) {
                Text(page.stem.lesson)
                if (page.stem.source.isNotEmpty()) {
                    Text(uiText("Lesson source: %s", page.stem.source), style = MaterialTheme.typography.labelMedium)
                }
            }
            if (page.observation.isNotBlank()) Text(page.observation, style = MaterialTheme.typography.bodySmall)
            AdventurePageTiles(page)
            if (page.stem?.hasGeneratedLesson == true && !page.complete && onResume != null) {
                TextButton(onClick = { onResume(page.day) }) { Text(uiText("Resume lesson")) }
            }
        }
    }
    if (visible < pages.size) TextButton(onClick = { visible += 12 }) { Text(uiText("Show earlier lessons")) }
}

internal fun kidsLessonInk(value: String): Pair<Int, String> {
    val copies = value.takeIf { it.startsWith("mirror:") }?.substringBefore(';')?.removePrefix("mirror:")?.toIntOrNull()
    return if (copies in setOf(2, 4, 6, 8)) requireNotNull(copies) to value.substringAfter(';') else 1 to value
}
