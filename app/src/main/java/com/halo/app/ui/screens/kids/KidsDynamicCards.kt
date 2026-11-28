package com.halo.app.ui.screens.kids

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.data.study.StudySessionRecord
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
internal fun KidsBook(owner: KidsCardShelf, finishedLessons: List<StudySessionRecord>,
    canResume: Boolean, onResume: (LocalDate) -> Unit, onLesson: (String) -> Unit) {
    val shelf by owner.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val locale = androidx.compose.ui.platform.LocalResources.current.configuration.locales[0].toLanguageTag()
    var error by remember { mutableStateOf<String?>(null) }
    var openCard by rememberSaveable { mutableStateOf<String?>(null) }
    val audio by Graph.readAloud.state.collectAsStateWithLifecycle()
    fun load() {
        scope.launch {
            try { owner.load(); error = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Couldn’t load My Book. Try again." }
        }
    }
    LaunchedEffect(owner) { load() }
    DisposableEffect(Unit) {
        onDispose { if (Graph.readAloud.state.value?.id?.startsWith("kids-book:") == true) Graph.readAloud.stop() }
    }
    error?.let { Text(uiText(it), color = MaterialTheme.colorScheme.error) }
    val current = shelf
    if (current == null) {
        if (error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else TextButton(onClick = ::load) { Text(uiText("Retry loading My Book")) }
        return
    }
    val pages = current.adventures.filter { it.topic in current.topics && (it.stem != null || it.complete) }
    if (pages.isEmpty() && finishedLessons.isEmpty() && current.approvedAnswers.isEmpty()) {
        Text(uiText("Your daily lessons, finished Study lessons and grown-up picks will appear here."))
    }
    if (finishedLessons.isNotEmpty()) {
        var visible by rememberSaveable { mutableIntStateOf(12) }
        Text(uiText("Finished Study lessons"), style = MaterialTheme.typography.titleMedium)
        finishedLessons.take(visible).forEach { lesson ->
            OutlinedButton(onClick = { onLesson(lesson.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(lesson.goal?.takeIf(String::isNotBlank) ?: uiText("My lesson"))
            }
        }
        if (visible < finishedLessons.size) TextButton(onClick = { visible += 12 }) {
            Text(uiText("Show earlier Study lessons"))
        }
    }
    KidsAdventureBookPages(pages, onResume.takeIf { canResume })
    current.approvedAnswers.forEach { card ->
        val id = "kids-book:${card.id}"
        OutlinedButton(onClick = { openCard = if (openCard == card.id) null else card.id },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(card.title) }
        if (openCard == card.id) KidsCard {
            Text(card.text)
            Text(card.source, style = MaterialTheme.typography.labelMedium)
            val reading = audio?.let { it.id == id && (it.playing || it.preparing) } == true
            TextButton(onClick = {
                if (reading) Graph.readAloud.stop()
                else scope.launch {
                    error = if (readKidsText(id, card.text, locale, localOnly = true)) null else "Couldn’t read this page aloud."
                }
            }) { Text(uiText(if (reading) "Stop reading" else "Read aloud")) }
        }
    }
}


@Composable
internal fun KidsCardSettings(owner: KidsCardShelf, verify: () -> Unit) {
    val state by owner.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var failure by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(owner) {
        try { owner.load() } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failure = true }
    }
    fun change(update: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { update(); failure = false } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failure = true } finally { busy = false }
        }
    }
    Text(stringResource(R.string.kid_card_family_topics), style = MaterialTheme.typography.titleMedium)
    state?.let { current ->
        Text(uiText("Age"), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KidsAgeBand.entries.forEach { age ->
                FilterChip(selected = age == current.age, onClick = { change { owner.setAge(age, verify) } },
                    enabled = !busy, label = { Text(age.label) })
            }
        }
        if (current.dinosaurRequest) {
            Text(stringResource(R.string.kids_dinosaurs_pending))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { change { owner.decideDinosaurs(true, verify) } }, enabled = !busy) {
                    Text(stringResource(R.string.grownup_allow))
                }
                TextButton(onClick = { change { owner.decideDinosaurs(false, verify) } }, enabled = !busy) {
                    Text(stringResource(R.string.grownup_not_now))
                }
            }
        }
        KidsCardTopic.entries.filter { it != KidsCardTopic.DINOSAURS || it in current.topics }.forEach { topic ->
            val selected = topic in current.topics
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(selected, enabled = !busy, role = Role.Switch,
                onValueChange = { enabled -> change { owner.setTopic(topic, enabled, verify) } }), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(when (topic) {
                    KidsCardTopic.ANIMALS -> R.string.kid_card_topic_animals
                    KidsCardTopic.COUNTING -> R.string.kid_card_topic_counting
                    KidsCardTopic.NATURE -> R.string.kid_card_topic_nature
                    KidsCardTopic.DINOSAURS -> R.string.kids_dinosaurs_title
                }), Modifier.weight(1f))
                Switch(selected, onCheckedChange = null, enabled = !busy)
            }
        }
        current.approvedAnswers.forEach { approved ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(approved.title, Modifier.weight(1f))
                TextButton(onClick = { change { owner.removeApproved(approved.id) } }, enabled = !busy,
                    modifier = Modifier.heightIn(min = 52.dp)) { Text(uiText("Remove")) }
            }
        }
    }
    if (failure) Text(stringResource(R.string.kid_card_unavailable))
}
