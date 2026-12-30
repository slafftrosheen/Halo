package com.halo.app.ui.everyday

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.everyday.organizer.*
import com.halo.app.language.uiText
import java.time.*
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One bounded difference table for the year. Long events contribute once per covered day. */
internal suspend fun plannerYearCounts(
    year: Int, records: List<OrganizerRecord>, overrides: Map<String, List<OccurrenceOverride>>,
    zone: ZoneId, eventsOnly: Boolean,
): Map<LocalDate, Int> {
    val first = LocalDate.of(year, 1, 1)
    val limit = first.plusYears(1)
    val start = first.atStartOfDay(zone).toInstant()
    val end = limit.atStartOfDay(zone).toInstant()
    val totals = IntArray(first.lengthOfYear() + 1)
    for (record in records) {
        currentCoroutineContext().ensureActive()
        if (record.time == null || eventsOnly && record.kind != OrganizerKind.EVENT) continue
        for (row in OrganizerRecurrence.between(record, overrides[record.id].orEmpty(), start, end, zone, limit = 10000)) {
            if (row.completed) continue
            val a = maxOf(first, row.start.atZone(zone).toLocalDate())
            val b = minOf(limit.minusDays(1), (row.end?.minusNanos(1) ?: row.start).atZone(zone).toLocalDate())
            if (a <= b) {
                totals[a.dayOfYear - 1]++
                totals[b.dayOfYear]--
            }
        }
    }
    var running = 0
    return (0 until first.lengthOfYear()).associate { i ->
        running += totals[i]
        first.plusDays(i.toLong()) to running
    }
}

@Composable
internal fun PlannerView.displayName(): String = when (this) {
    PlannerView.THREE -> stringResource(R.string.editor_three_days)
    PlannerView.YEAR -> stringResource(R.string.editor_year_view)
    else -> uiText(label)
}

@Composable
internal fun PlannerYearOverview(
    date: LocalDate, today: LocalDate, counts: Map<LocalDate, Int>, locale: Locale,
    enabled: Boolean, pick: (LocalDate) -> Unit,
) {
    val year = date.year
    val scheme = MaterialTheme.colorScheme
    val months = remember(year) { Month.entries.map { YearMonth.of(year, it) } }
    Text(stringResource(R.string.editor_year_hint), style = MaterialTheme.typography.bodyMedium)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / (136.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))).toInt().coerceIn(1, 4)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            months.chunked(columns).forEach { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.forEach { month ->
                        val active = month == YearMonth.from(date)
                        val days = remember(month) { List(month.lengthOfMonth()) { month.atDay(it + 1) } }
                        val planned = days.count { (counts[it] ?: 0) > 0 }
                        Surface(onClick = { pick(month.atDay(minOf(date.dayOfMonth, month.lengthOfMonth()))) }, enabled = enabled,
                            shape = MaterialTheme.shapes.large,
                            color = if (active) scheme.secondaryContainer else scheme.surfaceContainerHigh,
                            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { selected = active }) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale),
                                    style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Canvas(Modifier.fillMaxWidth().height(64.dp)) {
                                    val cell = minOf(size.width / 7f, size.height / 6f)
                                    val offset = days.first().dayOfWeek.value - 1
                                    days.forEachIndexed { index, day ->
                                        val slot = offset + index
                                        val center = Offset((slot % 7 + .5f) * size.width / 7f, (slot / 7 + .5f) * cell)
                                        val count = counts[day] ?: 0
                                        if (day == today) drawCircle(scheme.tertiary, cell * .48f, center)
                                        val tint = when {
                                            day == date -> scheme.primary
                                            count > 0 -> scheme.primary.copy(alpha = (.35f + .15f * count).coerceAtMost(1f))
                                            else -> scheme.onSurface.copy(alpha = .16f)
                                        }
                                        drawCircle(tint, cell * (if (count > 0 || day == date) .35f else .21f), center)
                                    }
                                }
                                Text(stringResource(R.string.editor_year_days, planned), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun PlannerThreeDays(date: LocalDate, counts: Map<LocalDate, Int>, locale: Locale, onDay: (LocalDate) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PlannerView.THREE.dates(date).forEach { day ->
            val selectedDay = day == date
            Surface(onClick = { onDay(day) }, modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { selected = selectedDay },
                shape = MaterialTheme.shapes.large, color = if (selectedDay) colors.primaryContainer else colors.surfaceContainerHigh) {
                Column(Modifier.padding(10.dp)) {
                    Text(day.dayOfWeek.getDisplayName(TextStyle.SHORT, locale), style = MaterialTheme.typography.labelLarge)
                    Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.editor_period_count, counts[day] ?: 0), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
