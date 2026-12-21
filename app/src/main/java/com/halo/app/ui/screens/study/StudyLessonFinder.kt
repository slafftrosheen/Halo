package com.halo.app.ui.screens.study

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.toolkit.normalizeToolQuery

internal data class LessonChoice(val id: String, val title: String, val materials: Int, val cards: Int?, val due: Int)

internal enum class LessonFilter(val label: Int) {
    ALL(R.string.learnhub_lesson_all), DUE(R.string.learnhub_lesson_due), MATERIAL(R.string.learnhub_lesson_source)
}

/** Match only supplied lesson titles, retaining the study owner's order and identity. */
internal fun matchingLessons(lessons: List<LessonChoice>, query: String, filter: LessonFilter): List<LessonChoice> {
    val words = normalizeToolQuery(query).split(' ').filter(String::isNotBlank)
    return lessons.filter { lesson ->
        val eligible = when (filter) {
            LessonFilter.ALL -> true
            LessonFilter.DUE -> lesson.due > 0
            LessonFilter.MATERIAL -> lesson.materials > 0
        }
        eligible && when {
            query.isBlank() -> true
            words.isEmpty() -> query.trim() in lesson.title
            else -> normalizeToolQuery(lesson.title).let { title -> words.all { it in title } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudyFinderSheet(
    lessons: List<LessonChoice>, dueAvailable: Boolean, busy: Boolean, close: () -> Unit,
    resume: (String) -> Unit, review: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        StudyLessonFinder(lessons, dueAvailable, busy, close, resume, review)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudyLessonFinder(
    lessons: List<LessonChoice>, dueAvailable: Boolean, busy: Boolean, close: () -> Unit,
    resume: (String) -> Unit, review: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable(dueAvailable) { mutableStateOf(LessonFilter.ALL) }
    val active = if (!dueAvailable && filter == LessonFilter.DUE) LessonFilter.ALL else filter
    val matches = remember(lessons, query, active) { matchingLessons(lessons, query, active) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 600.dp).imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("search") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.learnhub_lesson_title), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() })
                IconButton(onClick = close) {
                    HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.learnhub_lesson_close))
                }
            }
            HaloTextField(query, { query = it }, VoiceFieldKind.SEARCH, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.learnhub_lesson_find)) }, clearable = true, maxChars = 120,
                leadingIcon = { HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(20.dp)) })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LessonFilter.entries.filter { it != LessonFilter.DUE || dueAvailable }.forEach { option ->
                    FilterChip(active == option, { filter = option }, label = { Text(stringResource(option.label)) })
                }
            }
        }
        if (matches.isEmpty()) item("empty") {
            Text(stringResource(R.string.learnhub_lesson_empty))
            OutlinedButton(onClick = { query = ""; filter = LessonFilter.ALL }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.learnhub_lesson_clear))
            }
        }
        items(matches, key = { "lesson:${it.id}" }) { lesson ->
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(lesson.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    lesson.cards?.let { cards ->
                        Text(stringResource(R.string.learnhub_lesson_counts, lesson.materials, cards),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { resume(lesson.id) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.learnhub_lesson_resume))
                        }
                        if (dueAvailable && lesson.due > 0) OutlinedButton(onClick = { review(lesson.id) },
                            enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.learnhub_lesson_review, lesson.due))
                        }
                    }
                }
            }
        }
    }
}
