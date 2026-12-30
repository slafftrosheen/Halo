package com.halo.app.ui.screens.study

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.everyday.EverydayWriteAuthority
import com.halo.app.everyday.organizer.OrganizerKind
import com.halo.app.everyday.organizer.OrganizerLink
import com.halo.app.everyday.organizer.OrganizerTime
import com.halo.app.everyday.organizer.RepeatFrequency
import com.halo.app.everyday.organizer.RepeatRule
import com.halo.app.everyday.organizer.OccurrenceDisposition
import com.halo.app.everyday.organizer.OccurrenceOverride
import com.halo.app.everyday.organizer.OrganizerRecurrence
import com.halo.app.everyday.organizer.StudyExamLesson
import com.halo.app.everyday.organizer.StudyExamSchedule
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.zone6.Zone6ButtonSheet
import java.time.LocalDate
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun studyExamDates(exam: LocalDate, time: LocalTime, days: Int, now: ZonedDateTime): List<LocalDate> {
    require(days in 1..14)
    return (days downTo 1).map { exam.minusDays(it.toLong()) }.filter {
        it.atTime(time).atZone(now.zone).isAfter(now)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudyExamPlanSheet(courses: List<HaloStudyCollection>, initialCourse: String? = null,
    initialTitle: String = "", authority: () -> Unit, onDismiss: () -> Unit,
    onSaved: (String, java.time.Instant) -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val scope = rememberCoroutineScope()
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    var title by rememberSaveable { mutableStateOf(initialTitle.take(140)) }
    var examDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var minuteOfDay by rememberSaveable { mutableIntStateOf(18 * 60) }
    var days by rememberSaveable { mutableIntStateOf(5) }
    var minutes by rememberSaveable { mutableIntStateOf(25) }
    var restMask by rememberSaveable { mutableIntStateOf(96) }
    val restDays = DayOfWeek.entries.filter { restMask and (1 shl it.ordinal) != 0 }.toSet()
    var busy by remember { mutableStateOf(false) }
    var issue by remember { mutableIntStateOf(0) }
    var picker by remember { mutableStateOf<android.app.Dialog?>(null) }
    var courseId by rememberSaveable { mutableStateOf(initialCourse) }
    var showCourses by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { picker?.dismiss() } }

    val exam = examDay?.let(LocalDate::ofEpochDay)?.takeIf { it.year in 1970..2199 }
    val time = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
    val previewDates = exam?.let { studyExamDates(it, time, days, now) }.orEmpty()
    val dates = previewDates.filterNot { it.dayOfWeek in restDays }
    val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    val eventTitle = stringResource(R.string.study_exam_event, title.trim())
    val details = exam?.let { stringResource(R.string.study_exam_details, dateFormat.format(it)) }.orEmpty()
    val course = courses.firstOrNull { it.id == courseId }
    val lessonFallback = stringResource(R.string.study_exam_open_lesson)
    val plan = exam?.let { examDate -> StudyExamSchedule(examDate, course?.lessons.orEmpty().take(50).map {
        StudyExamLesson(it.id, it.goal?.trim()?.take(120)?.takeIf(String::isNotBlank) ?: lessonFallback, it.updatedAtEpochMs)
    }, restDays, quickReview = true) }

    Zone6ButtonSheet(stringResource(R.string.study_exam_plan), onDismiss = { if (!busy) onDismiss() }) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HaloTextField(title, { title = it.take(140); issue = 0 }, VoiceFieldKind.TEXT,
                modifier = Modifier.fillMaxWidth(), maxChars = 140, singleLine = true, enabled = !busy,
                label = { Text(stringResource(R.string.study_exam_name)) })
            if (courses.isNotEmpty() || courseId != null) Box {
                TextButton(onClick = { showCourses = true }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(course?.title ?: stringResource(R.string.study_exam_choose_course))
                }
                DropdownMenu(showCourses, onDismissRequest = { showCourses = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.study_exam_without_course)) }, onClick = {
                        courseId = null; showCourses = false; issue = 0
                    })
                    courses.forEach { choice -> DropdownMenuItem(text = { Text(choice.title) }, onClick = {
                        if (title.isBlank()) title = choice.title.take(140)
                        courseId = choice.id; showCourses = false; issue = 0
                    }) }
                }
            }
            TextButton(onClick = {
                val initial = exam ?: now.toLocalDate().plusWeeks(1)
                picker = DatePickerDialog(context, { _, year, month, day ->
                    examDay = LocalDate.of(year, month + 1, day).toEpochDay()
                    issue = 0
                }, initial.year, initial.monthValue - 1, initial.dayOfMonth).apply {
                    datePicker.minDate = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
                    datePicker.maxDate = LocalDate.of(2199, 12, 31).atStartOfDay(now.zone).toInstant().toEpochMilli()
                    show()
                }
            }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (exam == null) stringResource(R.string.study_exam_date)
                    else stringResource(R.string.study_exam_on_date, dateFormat.format(exam)))
            }
            TextButton(onClick = {
                picker = TimePickerDialog(context, { _, hour, minute -> minuteOfDay = hour * 60 + minute; issue = 0 },
                    time.hour, time.minute, DateFormat.is24HourFormat(context)).apply { show() }
            }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.study_exam_time, timeFormat.format(time)))
            }
            Text(stringResource(R.string.study_exam_days), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (count in listOf(3, 5, 7)) FilterChip(days == count, onClick = { days = count; issue = 0 },
                    enabled = !busy, label = { Text(count.toString()) })
            }
            Text(stringResource(R.string.ln13_test_rest), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DayOfWeek.entries.forEach { day ->
                    val rest = day in restDays
                    FilterChip(rest, onClick = { restMask = restMask xor (1 shl day.ordinal); issue = 0 },
                        enabled = !busy && (rest || restDays.size < 6),
                        label = { Text(day.getDisplayName(TextStyle.SHORT, locale)) })
                }
            }
            Text(stringResource(R.string.study_rehearsal_session_length), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (duration in listOf(15, 25, 40)) FilterChip(minutes == duration, onClick = { minutes = duration; issue = 0 },
                    enabled = !busy, label = { Text(duration.toString()) })
            }
            if (dates.isNotEmpty()) com.halo.app.ui.theme.v13.Halo13Animation(
                com.halo.app.ui.theme.v13.Halo13Motion.EXAM_PLAN,
                Modifier.fillMaxWidth().heightIn(min = 48.dp, max = 72.dp),
            )
            if (dates.isNotEmpty()) Text(stringResource(R.string.study_exam_preview,
                dateFormat.format(dates.first()), dateFormat.format(dates.last())), style = MaterialTheme.typography.bodyMedium)
            else if (exam != null) Text(stringResource(R.string.study_exam_no_days), style = MaterialTheme.typography.bodyMedium)
            if (plan != null) previewDates.forEach { date ->
                val whenLabel = dateFormat.format(date)
                when {
                    plan.isRest(date) -> Text("$whenLabel · ${stringResource(R.string.ln13_test_rest)}")
                    plan.isLight(date) -> Text("$whenLabel · ${stringResource(R.string.ln13_test_light)}")
                    else -> {
                        val lessons = plan.lessonsOn(date, previewDates)
                        Text(if (lessons.isEmpty()) whenLabel else "$whenLabel · ${lessons.joinToString { it.title }}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (courseId != null && (course == null || course.lessons.size > 50))
                Text(stringResource(R.string.study_exam_course_unavailable), style = MaterialTheme.typography.bodySmall)
            if (issue != 0) Text(stringResource(issue), color = MaterialTheme.colorScheme.error)
            Button(onClick = {
                val reviewedPlan = plan ?: return@Button
                if (busy || dates.isEmpty() || title.isBlank()) return@Button
                val reviewedNow = ZonedDateTime.now()
                if (reviewedNow.zone != now.zone || studyExamDates(reviewedPlan.examDate, time, days, reviewedNow) != previewDates) {
                    now = reviewedNow
                    issue = R.string.study_exam_changed
                    return@Button
                }
                busy = true
                issue = 0
                scope.launch {
                    try {
                        val start = dates.first().atTime(time)
                        val duration = if (dates.size == 1 && reviewedPlan.isLight(dates.first())) minOf(minutes, 10) else minutes
                        val end = start.atZone(reviewedNow.zone).plusMinutes(duration.toLong())
                        val span = java.time.temporal.ChronoUnit.DAYS.between(dates.first(), dates.last()).toInt() + 1
                        val quickReviewText = context.getString(R.string.ln13_test_light)
                        val saved = EverydayWriteAuthority.run(authority) {
                            val references = course?.lessons.orEmpty().flatMap { it.sourceObjectIds }.distinct()
                            require(references.size <= 50)
                            Graph.appDatabase.withTransaction {
                                authority()
                                course?.lessons.orEmpty().forEach { expected ->
                                    check(Graph.studyUseCases.getSession(expected.id) == expected)
                                }
                                val anchor = OrganizerTime(start, end.toLocalDateTime(), reviewedNow.zone.id, endOffset = end.offset)
                                var record = Graph.organizerUseCases.create(OrganizerKind.EVENT, eventTitle,
                                    details = if (duration != minutes) "$details\n$quickReviewText" else details, time = anchor,
                                    repeat = if (span > 1) RepeatRule(RepeatFrequency.DAILY, count = span) else null,
                                    links = references.map { OrganizerLink(it) }, studyExam = reviewedPlan)
                                if (span > 1) for (slot in OrganizerRecurrence.slots(anchor, record.repeat, reviewedNow.zone).take(span)) {
                                    val zonedStart = slot.identity.atZone(reviewedNow.zone)
                                    val day = zonedStart.toLocalDate()
                                    val edit = when {
                                        reviewedPlan.isRest(day) -> OccurrenceOverride(record.id, slot.identity, OccurrenceDisposition.CANCELLED)
                                        reviewedPlan.isLight(day) -> {
                                            val lightEnd = zonedStart.plusMinutes(minOf(minutes, 10).toLong())
                                            OccurrenceOverride(record.id, slot.identity, OccurrenceDisposition.REPLACED,
                                                anchor.copy(start = zonedStart.toLocalDateTime(), end = lightEnd.toLocalDateTime(),
                                                    startOffset = zonedStart.offset, endOffset = lightEnd.offset),
                                                replacementDetails = "$details\n$quickReviewText")
                                        }
                                        else -> null
                                    }
                                    if (edit != null) record = Graph.organizerRepository.saveOverride(edit, record.version)
                                }
                                authority()
                                record
                            }
                        }
                        authority()
                        onSaved(saved.id, requireNotNull(saved.time).instant(reviewedNow.zone))
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { issue = R.string.study_exam_save_failed }
                    finally { busy = false }
                }
            }, enabled = !busy && title.isNotBlank() && dates.isNotEmpty() &&
                (courseId == null || course != null && course.lessons.size <= 50), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.ln13_to_planner))
            }
        }
    }
}

@Composable
internal fun LessonExamPlan(
    state: StudyUiState, family: com.halo.app.ui.screens.kids.KidsPreferences, revision: Long, dismiss: () -> Unit,
    saved: (String, java.time.Instant) -> Unit,
) {
    val session = state.session ?: return
    if (session.learnerLevel != com.halo.sdk.runtime.study.StudyLearnerLevel.ADULT) return
    val current = HaloStudyCollection("lesson:${session.id}", stringResource(R.string.editor_study_current), listOf(session))
    val source = remember(session.id) { observeStudyCollections() }
    val courses by source.collectAsStateWithLifecycle(initialValue = emptyList())
    StudyExamPlanSheet(listOf(current) + courses.filter { group -> group.lessons.any { it.id == session.id } },
        initialCourse = current.id, initialTitle = session.goal.orEmpty(),
        authority = { family.requireAdultAction(revision); Graph.haloPause.requireActive() },
        onDismiss = dismiss, onSaved = saved)
}
