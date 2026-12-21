package com.halo.app.ui.everyday

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.everyday.organizer.OrganizerKind
import com.halo.app.everyday.organizer.OrganizerOccurrence
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

internal enum class PlannerDayFilter(val title: Int) {
    ALL(R.string.planner_review_all), TASKS(R.string.planner_review_tasks), OVERLAPS(R.string.planner_review_overlaps)
}

internal data class PlannerDayReview(
    val rows: List<OrganizerOccurrence>,
    val tasks: List<OrganizerOccurrence>,
    val overlaps: List<OrganizerOccurrence>,
    val next: OrganizerOccurrence?,
) {
    val overlapKeys = overlaps.mapTo(hashSetOf()) { it.key }
    fun entries(filter: PlannerDayFilter) = when (filter) {
        PlannerDayFilter.ALL -> rows
        PlannerDayFilter.TASKS -> tasks
        PlannerDayFilter.OVERLAPS -> overlaps
    }
}

// Input is the selected date after the active search, visibility and occurrence rules.
internal fun plannerDayReview(rows: List<OrganizerOccurrence>, conflicts: Set<String>, now: Instant): PlannerDayReview {
    val tasks = rows.filter { !it.completed && it.record.kind == OrganizerKind.TASK }
    val overlaps = rows.filter { !it.completed && it.key in conflicts }
    val next = rows.asSequence().filter {
        !it.completed && !it.allDay && (it.start >= now || it.end?.isAfter(now) == true)
    }.minByOrNull { it.start }
    return PlannerDayReview(rows, tasks, overlaps, next)
}

@Composable
internal fun PlannerBrowseBar(
    kind: String, enabled: Boolean, onKind: (String) -> Unit, search: () -> Unit, view: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val choices = listOf("AGENDA" to "Agenda") +
        OrganizerKind.entries.map { it.name to organizerKindLabel(it) } + ("TRASH" to "Trash")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            OutlinedButton(onClick = { menu = true }, enabled = enabled,
                contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                Text(uiText(choices.firstOrNull { it.first == kind }?.second ?: "Agenda"), Modifier.weight(1f, fill = false))
                HaloIcon(R.drawable.halo_ic_chevron_down, null)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                choices.forEach { (key, label) ->
                    DropdownMenuItem(text = { Text(uiText(label)) }, enabled = enabled,
                        trailingIcon = { if (kind == key) HaloIcon(HaloGlyph.SUCCESS, uiText("Selected")) },
                        onClick = { menu = false; onKind(key) })
                }
            }
        }
        IconButton(onClick = search, enabled = enabled) {
            HaloIcon(HaloGlyph.SEARCH, stringResource(R.string.dailytool_plan_search))
        }
        IconButton(onClick = view, enabled = enabled) {
            HaloIcon(HaloGlyph.APPEARANCE, uiText("Planner view"))
        }
    }
}

@Composable
internal fun PlannerDayPreview(
    review: PlannerDayReview, day: LocalDate, now: Instant, zone: ZoneId, locale: Locale,
    enabled: Boolean, open: () -> Unit,
) {
    Surface(onClick = open, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(day)
                Text(date, style = MaterialTheme.typography.titleMedium)
                review.next?.let { row ->
                    val lead = stringResource(if (row.start <= now) R.string.planner_review_now else R.string.planner_review_next)
                    Text("$lead · ${plannerTime(row, locale, zone, day)}", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                    Text(row.record.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (review.overlaps.isNotEmpty()) Text(stringResource(R.string.planner_review_conflicts, review.overlaps.size),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                Text(stringResource(R.string.planner_review_open, review.rows.size), color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
            }
            HaloIcon(HaloGlyph.NEXT, null)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PlannerDaySheet(
    review: PlannerDayReview, date: LocalDate, locale: Locale, zone: ZoneId, loading: Boolean,
    busy: Boolean, query: String, eventsOnly: Boolean, onDate: (LocalDate) -> Unit,
    open: (OrganizerOccurrence) -> Unit, complete: (OrganizerOccurrence) -> Unit,
    onOccurrence: (OrganizerOccurrence) -> Unit, add: () -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(PlannerDayFilter.ALL) }
    val scroll = rememberLazyListState()
    LaunchedEffect(filter, date) { scroll.scrollToItem(0) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onDate(date.minusDays(1)) }, enabled = !busy) {
                HaloIcon(HaloGlyph.PREVIOUS, uiText("Previous day"))
            }
            Text(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date),
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
            IconButton(onClick = { onDate(date.plusDays(1)) }, enabled = !busy) {
                HaloIcon(HaloGlyph.NEXT, uiText("Next day"))
            }
            IconButton(onClick = onDismiss) { HaloIcon(R.drawable.halo_ic_close, uiText("Close")) }
        }
        LazyColumn(Modifier.fillMaxWidth(), state = scroll, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (query.isNotBlank()) item { Text(stringResource(R.string.dailytool_plan_filter, query)) }
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PlannerDayFilter.entries.forEach { group ->
                            if (!eventsOnly || group != PlannerDayFilter.TASKS) {
                                val label = if (group == PlannerDayFilter.ALL && eventsOnly) R.string.planner_review_events else group.title
                                FilterChip(selected = group == filter, onClick = { filter = group },
                                    label = { Text(stringResource(label, review.entries(group).size)) })
                            }
                        }
                    }
                }
                val rows = review.entries(filter)
                if (rows.isEmpty()) item {
                    Text(stringResource(R.string.planner_review_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(rows, key = { it.key }) { row ->
                    PlannerAgendaRow(row, plannerTime(row, locale, zone, date),
                        if (row.start.atZone(zone).toLocalDate() == date) plannerDeparture(row, locale, zone) else null,
                        row.key in review.overlapKeys, easy = false, canChange = !busy,
                        onOpen = { if (!busy) open(row) }, onToggle = { complete(row) },
                        onOccurrence = { onOccurrence(row) })
                }
                item {
                    OutlinedButton(onClick = add, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(uiText("Add item"))
                    }
                }
            }
        }
    }
}
