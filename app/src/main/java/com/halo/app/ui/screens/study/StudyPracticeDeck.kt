package com.halo.app.ui.screens.study

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.study.StudyPracticeItem
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.toolkit.normalizeToolQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class CardShelf(val label: Int) {
    ALL(R.string.study_deck_all), DUE(R.string.study_deck_due),
    AGAIN(R.string.study_deck_again), DRAFT(R.string.study_deck_drafts);

    fun includes(card: StudyPracticeItem, due: Set<String>) = when (this) {
        ALL -> true
        DUE -> card.accepted && card.id in due
        AGAIN -> card.accepted && card.reviewCount > 0 && card.knownStreak == 0 && !card.mastered
        DRAFT -> !card.accepted
    }
}

/** Match only fronts. A search must not disclose whether a guessed answer was right. */
internal fun matchingQuestions(cards: List<StudyPracticeItem>, input: String): List<StudyPracticeItem> {
    if (input.isBlank()) return cards
    val words = normalizeToolQuery(input).split(' ').filter(String::isNotEmpty)
    return cards.filter { card ->
        if (words.isEmpty()) input.trim() in card.question
        else normalizeToolQuery(card.question).let { front -> words.all { it in front } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudyPracticeDeck(
    cards: List<StudyPracticeItem>, due: Set<String>, canWrite: Boolean,
    save: suspend (String, String) -> StudyPracticeItem,
    item: @Composable (StudyPracticeItem) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var shelf by rememberSaveable { mutableStateOf(CardShelf.ALL) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var limit by remember(query, shelf) { mutableIntStateOf(6) }
    val found = remember(cards, query) { matchingQuestions(cards, query) }
    val matches = remember(found, due, shelf, selected) {
        found.filter { shelf.includes(it, due) }.sortedByDescending { it.id == selected }
    }
    if (editing) PracticeDraftDialog(canWrite, close = { editing = false }) { question, answer ->
        val saved = save(question, answer)
        shelf = CardShelf.ALL
        query = ""
        selected = saved.id
        editing = false
    }
    OutlinedButton(onClick = { editing = true }, enabled = canWrite,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        HaloIcon(R.drawable.halo_ic_add, null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.study_deck_write))
    }
    if (cards.isEmpty()) {
        Text(stringResource(R.string.study_deck_explain), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    if (cards.size > 1 || query.isNotEmpty()) {
        OutlinedTextField(query, { query = it.take(120) },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
            label = { Text(stringResource(R.string.study_deck_search)) },
            leadingIcon = { HaloIcon(R.drawable.halo_ic_search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.study_deck_reset_query))
                }
            })
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CardShelf.entries.forEach { option ->
            val count = found.count { option.includes(it, due) }
            if (count > 0 || option == shelf || option == CardShelf.ALL) {
                FilterChip(selected = option == shelf, onClick = { shelf = option },
                    label = { Text(stringResource(option.label, count)) })
            }
        }
    }
    if (matches.isEmpty()) {
        Text(stringResource(R.string.study_deck_empty), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        TextButton(onClick = { shelf = CardShelf.ALL; query = "" }) { Text(stringResource(R.string.study_deck_reset)) }
    } else if (shelf == CardShelf.AGAIN) {
        Text(stringResource(R.string.study_deck_again_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    matches.take(limit).forEach { card ->
        key(card.id) {
            Spacer(Modifier.height(10.dp))
            item(card)
        }
    }
    if (matches.size > limit) OutlinedButton(onClick = { limit += 6 },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.study_deck_more, matches.size - limit))
    }
}

@Composable
internal fun PracticeDraftDialog(
    enabled: Boolean, close: () -> Unit, save: suspend (String, String) -> Unit,
) {
    var question by rememberSaveable { mutableStateOf("") }
    var answer by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = { Text(stringResource(R.string.study_deck_write)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.study_deck_explain))
                OutlinedTextField(question, { question = it.take(600) }, enabled = !saving,
                    label = { Text(uiText("Question")) }, modifier = Modifier.fillMaxWidth(), maxLines = 4,
                    supportingText = { Text("${question.length} / 600") })
                OutlinedTextField(answer, { answer = it.take(2000) }, enabled = !saving,
                    label = { Text(uiText("Answer")) }, modifier = Modifier.fillMaxWidth(), maxLines = 6,
                    supportingText = { Text("${answer.length} / 2000") })
                if (failed) Text(uiText("Could not keep this card. Try again."), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        },
        dismissButton = { TextButton(close, enabled = !saving) { Text(uiText("Cancel")) } },
        confirmButton = {
            Button(onClick = {
                if (!saving) {
                    saving = true
                    failed = false
                    scope.launch {
                        try { save(question.trim(), answer.trim()) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { failed = true }
                        finally { saving = false }
                    }
                }
            }, enabled = enabled && !saving && question.isNotBlank() && answer.isNotBlank()) {
                Text(stringResource(R.string.study_deck_save))
            }
        })
}
