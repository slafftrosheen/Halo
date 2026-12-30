package com.halo.app.ui.screens.study

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.study.StudyPracticeItem
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal enum class StudyDeckPanel(val title: Int) {
    SPACED(R.string.editor_study_spacing), SETS(R.string.editor_study_sets), SOURCES(R.string.editor_study_sources)
}

internal fun StudyPracticeItem.sourceChanged(state: StudyUiState): Boolean {
    val id = sourceObjectId ?: return false
    val current = state.sources.firstOrNull { it.objectId == id } ?: return true
    if (current.stale) return true
    return when {
        sourceVersion != null -> sourceVersion != current.version
        sourceRevision != null -> sourceRevision != current.revision
        else -> current.revision == null && current.version == null
    }
}

internal fun eligibleStudySet(
    state: StudyUiState, shelf: CardShelf, source: String?, query: String,
): List<StudyPracticeItem> {
    val due = state.dueReviewItems.mapTo(hashSetOf()) { it.id }
    return matchingQuestions(state.practiceItems.filter {
        it.accepted && it.sessionId == state.session?.id && !it.sourceChanged(state) &&
            (source == null || it.sourceObjectId.orEmpty() == source) && shelf.includes(it, due)
    }, query)
}

/** Owned by this lesson only. No question text, answers or queries enter saved instance bundles. */
internal class StudyDeckState {
    val shelf = mutableStateOf(CardShelf.ALL)
    val source = mutableStateOf<String?>(null)
    val query = mutableStateOf("")
    val amount = mutableIntStateOf(10)
    val shuffle = mutableStateOf(false)
    val run = mutableStateOf<List<StudyPracticeItem>>(emptyList())
    val position = mutableIntStateOf(0)
    val missed = mutableStateOf(listOf<String>())
    val revealed = mutableStateOf(false)

    fun begin(items: List<StudyPracticeItem>) {
        run.value = items
        position.intValue = 0
        missed.value = emptyList()
        revealed.value = false
    }
}

@Composable
internal fun StudyDeckReview(
    model: StudyViewModel, state: StudyUiState, panel: StudyDeckPanel,
    close: () -> Unit, reviewDue: () -> Unit, sourceDetails: (String) -> Unit, openPractice: () -> Unit,
) = key(state.session?.id, panel) {
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(locale).withZone(ZoneId.systemDefault()) }
    val desk = model.deckState(panel)
    var shelf by desk.shelf
    var source by desk.source
    var query by desk.query
    var amount by desk.amount
    var shuffle by desk.shuffle
    val run by desk.run
    if (state.unavailable != null || state.session == null || state.loading) {
        EditorReview(stringResource(panel.title), close) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else Text(uiText("Unavailable"))
        }
    } else if (run.isNotEmpty()) {
        ExtraPractice(state, run, desk, leave = { desk.begin(emptyList()) }, repeat = desk::begin)
    } else {
        val session = state.session
        val accepted = state.practiceItems.filter { it.accepted && it.sessionId == session?.id }
        val set = remember(state.practiceItems, state.dueReviewItems, state.sources, source, shelf, query) {
            eligibleStudySet(state, shelf, source, query)
        }
        val due = state.dueReviewItems.mapTo(hashSetOf()) { it.id }
        val ready = !state.isSubmitting && !state.isGenerating && state.reviewing.isEmpty() && state.comparingCards.isEmpty()
        val schedule = panel == StudyDeckPanel.SPACED
        val selectedSource = state.sources.firstOrNull { it.objectId == source }
        EditorReview(stringResource(panel.title), close, confirm = stringResource(
            if (schedule) R.string.editor_study_now else R.string.editor_study_run),
            enabled = ready && (if (schedule) accepted.any { it.id in due && !it.sourceChanged(state) } else set.isNotEmpty()), onApply = {
                if (schedule) reviewDue() else desk.begin((if (shuffle) set.shuffled() else set).take(amount))
            }) {
            if (schedule) {
                Text(uiText("%1\$d cards due · %2\$d mastered", due.size, state.masteredCount), style = MaterialTheme.typography.titleMedium)
                ReviewIntensityRow(state.reviewIntensity, model)
                Text(stringResource(R.string.editor_study_later), style = MaterialTheme.typography.titleSmall)
                val timeline = accepted.sortedWith(compareBy<StudyPracticeItem> { it.id !in due }.thenBy {
                    state.mastery[it.id]?.dueAtEpochMs ?: it.dueAtEpochMs
                })
                EditorResultPage(timeline) { item ->
                    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.padding(12.dp)) {
                            Text(item.question, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            val whenDue = state.mastery[item.id]?.dueAtEpochMs ?: item.dueAtEpochMs
                            Text(when {
                                item.sourceChanged(state) -> stringResource(R.string.editor_study_stale)
                                item.id in due -> uiText("Due now")
                                item.mastered -> uiText("Mastered")
                                else -> date.format(Instant.ofEpochMilli(whenDue))
                            }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            } else {
                Text(stringResource(R.string.editor_study_extra), style = MaterialTheme.typography.bodyMedium)
                EditorStrip {
                    FilterChip(source == null, { source = null }, label = { Text(uiText("All")) })
                    for (id in (state.sources.map { it.objectId } + accepted.map { it.sourceObjectId.orEmpty() }).distinct()) {
                        val ref = state.sources.firstOrNull { it.objectId == id }
                        val label = when {
                            id.isEmpty() -> stringResource(R.string.editor_study_unlinked)
                            ref == null -> uiText("Unavailable")
                            else -> ref.title
                        }
                        FilterChip(source == id, { source = id }, label = {
                            Text("$label  ·  ${accepted.count { it.sourceObjectId.orEmpty() == id }}",
                                Modifier.widthIn(max = 225.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        })
                    }
                }
                if (selectedSource != null) {
                    val reference = selectedSource
                    if (!reference.stale) reference.excerpt?.let { Text(it, maxLines = 5, overflow = TextOverflow.Ellipsis) }
                    OutlinedButton({ sourceDetails(reference.objectId) }) { Text(uiText("Review source in Material")) }
                }
                if (accepted.any { (source == null || it.sourceObjectId.orEmpty() == source) && it.sourceChanged(state) })
                    Text(stringResource(R.string.editor_study_stale), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                EditorStrip {
                    listOf(CardShelf.ALL, CardShelf.AGAIN, CardShelf.DUE).forEach { filter ->
                        FilterChip(shelf == filter, { shelf = filter }, label = { Text(stringResource(filter.label)) })
                    }
                }
                OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(uiText("Find a question")) })
                if (set.isEmpty()) {
                    Text(stringResource(R.string.editor_study_no_match))
                    OutlinedButton(openPractice) { Text(uiText("Practice")) }
                } else {
                    EditorStrip {
                        for (n in listOf(5, 10, 20)) FilterChip(amount == n, { amount = n }, label = { Text(n.toString()) })
                        FilterChip(shuffle, { shuffle = !shuffle }, label = { Text(stringResource(R.string.editor_study_shuffle)) })
                    }
                    Text(stringResource(R.string.editor_study_count, minOf(set.size, amount), set.size), style = MaterialTheme.typography.titleSmall)
                    EditorResultPage(set) { item ->
                        Text(item.question, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        item.sourceLocator?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtraPractice(
    state: StudyUiState, items: List<StudyPracticeItem>, desk: StudyDeckState, leave: () -> Unit, repeat: (List<StudyPracticeItem>) -> Unit,
) = key(items) {
    var position by desk.position
    var missed by desk.missed
    var revealed by desk.revealed
    val current = items.getOrNull(position)
    val changed = items.any { it.sessionId != state.session?.id || !it.accepted || it !in state.practiceItems || it.sourceChanged(state) }
    fun next(known: Boolean) {
        if (current == null || changed || !revealed) return
        if (!known) missed = missed + current.id
        revealed = false
        position++
    }
    EditorReview(stringResource(R.string.editor_study_sets), leave) {
        if (changed) {
            Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
            TextButton(leave) { Text(uiText("Back")) }
        } else if (current != null) {
            Text(stringResource(R.string.editor_study_count, position + 1, items.size), style = MaterialTheme.typography.labelLarge)
            LinearProgressIndicator(progress = { position.toFloat() / items.size }, modifier = Modifier.fillMaxWidth())
            Text(current.question, style = MaterialTheme.typography.titleLarge)
            if (!revealed) {
                Button({ revealed = true }, Modifier.fillMaxWidth()) { Text(uiText("Show answer")) }
            } else {
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(current.answer, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge)
                }
                EditorStrip {
                    FilledTonalButton({ next(false) }) { Text(stringResource(R.string.editor_study_again)) }
                    Button({ next(true) }) { Text(stringResource(R.string.editor_study_solved)) }
                }
            }
        } else {
            Text(stringResource(R.string.editor_study_complete, items.size - missed.size, missed.size),
                style = MaterialTheme.typography.titleMedium)
            if (missed.isNotEmpty()) Button({
                val next = items.filter { it.id in missed }
                missed = emptyList()
                position = 0
                repeat(next)
            }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.editor_study_retry)) }
            OutlinedButton({ position = 0; missed = emptyList() }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.editor_study_replay))
            }
            TextButton(leave) { Text(uiText("Done")) }
        }
    }
}
