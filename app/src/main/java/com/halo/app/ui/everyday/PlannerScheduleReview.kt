package com.halo.app.ui.everyday

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.everyday.organizer.*
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class SchedulePanel(val label: Int) {
    REPEAT(R.string.editor_repeat), ZONE(R.string.editor_zones), TRAVEL(R.string.editor_travel)
}

internal fun OrganizerDraft.scheduleRecord() = runCatching {
    copy(title = title.ifBlank { "…" }).record(Instant.EPOCH, 0, "preview")
}.getOrNull()

/** Keep clock time and preserve instant are different intents, especially across a DST overlap. */
internal fun OrganizerDraft.convertZone(newZone: ZoneId, device: ZoneId, keepInstant: Boolean): OrganizerDraft? {
    val clock = copy(zone = newZone.id, followZone = false)
    if (!keepInstant) return clock
    if (allDay || frequency.isNotBlank()) return null
    val current = scheduleRecord()?.time ?: return null
    val instant = current.instant(device)
    val end = current.endInstant(device)
    val first = instant.atZone(newZone)
    val last = end?.atZone(newZone)
    val next = clock.copy(date = first.toLocalDate().toString(), time = first.toLocalTime().toString(),
        endDate = last?.toLocalDate()?.toString() ?: first.toLocalDate().toString(),
        endTime = last?.toLocalTime()?.toString() ?: endTime)
    // Refuse rather than silently store the earlier offset of a repeated local time.
    val actual = next.scheduleRecord()?.time ?: return null
    return next.takeIf { actual.instant(device) == instant && actual.endInstant(device) == end }
}

@Composable
internal fun ScheduleTools(draft: OrganizerDraft, enabled: Boolean, open: (SchedulePanel) -> Unit) {
    if (draft.base.kind == OrganizerKind.TIMER || draft.freePhoneChecked != null ||
        draft.base.kind == OrganizerKind.TASK && !draft.dated) return
    EditorStrip {
        if (draft.occurrence == null && draft.base.studyExam == null) {
            FilterChip(draft.frequency.isNotBlank(), { open(SchedulePanel.REPEAT) }, enabled = enabled,
                label = { Text(stringResource(R.string.editor_repeat)) })
        }
        OutlinedButton({ open(SchedulePanel.ZONE) }, enabled = enabled) { Text(stringResource(R.string.editor_zones)) }
        if (draft.base.kind == OrganizerKind.EVENT && !draft.allDay && draft.occurrence == null) {
            FilterChip(draft.leaveLead.isNotBlank(), { open(SchedulePanel.TRAVEL) }, enabled = enabled,
                label = { Text(stringResource(R.string.editor_travel)) })
        }
    }
}

@Composable
internal fun PlannerScheduleReview(
    draft: OrganizerDraft, panel: SchedulePanel, close: () -> Unit, apply: (OrganizerDraft) -> Unit,
) = key(draft, panel) {
    val locale = LocalConfiguration.current.locales[0]
    val device = ZoneId.systemDefault()
    var next by remember { mutableStateOf(draft) }
    var endMode by remember { mutableIntStateOf(if (draft.count.isNotEmpty()) 1 else if (draft.until.isNotBlank()) 2 else 0) }
    val completeEnd = panel != SchedulePanel.REPEAT || next.frequency.isEmpty() || when (endMode) {
        1 -> next.count.isNotBlank()
        2 -> next.until.isNotBlank()
        else -> true
    }
    var zoneFailed by remember { mutableStateOf(false) }
    val record = remember(next) { next.scheduleRecord() }
    val time = record?.time
    val zone = time?.zone(device) ?: device
    val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(locale)
    EditorReview(stringResource(panel.label), close, stringResource(R.string.editor_plan_apply),
        enabled = completeEnd && record != null && time != null && next != draft && !zoneFailed && next.validation(Instant.now()) == null,
        onApply = { apply(next) }) {
        if ((!draft.creating && draft.base.repeat != null) || next.frequency.isNotBlank()) {
            Text(stringResource(R.string.editor_plan_series), style = MaterialTheme.typography.bodySmall)
        }
        if (time != null) {
            val at = time.instant(device)
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(zone.id, style = MaterialTheme.typography.labelLarge)
                    Text(format.format(at.atZone(zone)), style = MaterialTheme.typography.titleMedium)
                    time.endInstant(device)?.let { Text(uiText("Ends %1\$s", format.format(it.atZone(zone)))) }
                    if (device != zone) Text(stringResource(R.string.editor_plan_phone) + " · " + format.format(at.atZone(device)))
                    record?.leaveBeforeMinutes?.let { min ->
                        Text(uiText("Leave by %s", format.format(at.minusSeconds(60L * min).atZone(zone))),
                            style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        if (zoneFailed) Text(stringResource(R.string.editor_plan_zone_invalid), color = MaterialTheme.colorScheme.error)
        else next.validation(Instant.now())?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        when (panel) {
            SchedulePanel.ZONE -> PlannerZonePicker(draft, next, device) { value ->
                zoneFailed = value == null
                if (value != null) next = value
            }
            SchedulePanel.REPEAT -> PlannerRepeatEditor(next, locale, record, device, endMode, { endMode = it }) { next = it }
            SchedulePanel.TRAVEL -> {
                TravelMinutes(next.leaveLead) { next = next.copy(leaveLead = it) }
                TextButton({ next = next.copy(leaveLead = "") }) { Text(uiText("Remove")) }
                Text(stringResource(R.string.editor_plan_no_alert), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (!draft.creating && draft.occurrence == null && draft.base.repeat != null && panel != SchedulePanel.TRAVEL) {
            EverydayToggle(uiText("Reset individual occurrence changes if the series schedule changes"),
                next.resetOccurrences, true) { next = next.copy(resetOccurrences = it) }
        }
        Text(stringResource(R.string.editor_plan_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun TravelMinutes(minutes: String, enabled: Boolean = true, change: (String) -> Unit) {
    val valid = minutes.toIntOrNull()?.let { it in 0..10080 } == true
    EditorStrip {
        listOf(5, 10, 15, 30, 45, 60, 90).forEach { amount ->
            FilterChip(minutes.toIntOrNull() == amount, { change(amount.toString()) }, enabled = enabled,
                label = { Text(stringResource(R.string.plan_minutes, amount)) })
        }
    }
    OutlinedTextField(minutes, { change(it.filter { c -> c in '0'..'9' }.take(5)) }, Modifier.fillMaxWidth(),
        enabled = enabled, label = { Text(uiText("Travel minutes")) }, singleLine = true,
        supportingText = { Text(uiText(if (minutes.isNotBlank() && !valid) "Enter 0 to 10080 minutes."
            else "Enter the travel time you want to allow.")) }, isError = minutes.isNotBlank() && !valid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

@Composable
private fun PlannerZonePicker(
    original: OrganizerDraft, next: OrganizerDraft, device: ZoneId, set: (OrganizerDraft?) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var keepInstant by remember { mutableStateOf(false) }
    var desired by remember { mutableStateOf(runCatching { ZoneId.of(original.zone) }.getOrDefault(device)) }
    val start = remember(original, device) { original.scheduleRecord()?.time?.instant(device) ?: Instant.now() }
    val zones = remember(device) {
        (listOf(device.id, original.zone, "UTC") + ZoneId.getAvailableZoneIds().sorted()).distinct().mapNotNull { runCatching { ZoneId.of(it) }.getOrNull() }
    }
    val candidates = remember(search, zones) {
        val token = search.trim().replace(' ', '_')
        zones.filter { it.id.contains(token, ignoreCase = true) || it.rules.getOffset(start).id.contains(token) }
    }
    if (!original.allDay && original.frequency.isBlank()) {
        EditorStrip {
            FilterChip(!keepInstant, { keepInstant = false; set(original.convertZone(desired, device, false)) },
                label = { Text(stringResource(R.string.editor_plan_clock)) })
            FilterChip(keepInstant, { keepInstant = true; set(original.convertZone(desired, device, true)) },
                label = { Text(stringResource(R.string.editor_plan_moment)) })
        }
    }
    if (!keepInstant && original.base.studyExam == null) {
        EverydayToggle(uiText("Follow the phone time zone when travelling"), next.followZone, true) {
            set(next.copy(followZone = it))
        }
    }
    OutlinedTextField(search, { search = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.editor_plan_zone_search)) })
    if (candidates.isEmpty()) Text(uiText("No matches"))
    EditorResultPage(candidates) { zone ->
        val offset = zone.rules.getOffset(start)
        FilterChip(!next.followZone && next.zone == zone.id, {
            desired = zone
            set(original.convertZone(zone, device, keepInstant))
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), label = {
            Text(zone.id.replace('_', ' ') + "  ·  UTC" + if (offset == ZoneOffset.UTC) "" else offset.id)
        })
    }
}

@Composable
private fun PlannerRepeatEditor(
    draft: OrganizerDraft, locale: Locale, record: OrganizerRecord?, device: ZoneId,
    endMode: Int, changeEnd: (Int) -> Unit, set: (OrganizerDraft) -> Unit,
) {
    EditorStrip {
        listOf("" to "Does not repeat", "DAILY" to "Daily", "WEEKLY" to "Weekly", "MONTHLY" to "Monthly",
            "YEARLY" to "Yearly").forEach { (key, title) ->
            FilterChip(draft.frequency == key, {
                if (key.isEmpty()) changeEnd(0)
                set(draft.copy(frequency = key, weekdays = if (key == "WEEKLY") draft.weekdays else emptySet(),
                    count = if (key.isEmpty()) "" else draft.count, until = if (key.isEmpty()) "" else draft.until))
            }, label = { Text(uiText(title)) })
        }
    }
    if (draft.frequency.isBlank()) return
    if (draft.frequency == "WEEKLY") EditorStrip {
        for (day in DayOfWeek.entries) {
            FilterChip(day in draft.weekdays, {
                set(draft.copy(weekdays = if (day in draft.weekdays) draft.weekdays - day else draft.weekdays + day))
            }, label = { Text(day.getDisplayName(TextStyle.SHORT, locale)) })
        }
    }
    OutlinedTextField(draft.interval, { set(draft.copy(interval = it.filter(Char::isDigit).take(3))) },
        Modifier.fillMaxWidth(), singleLine = true, label = { Text(uiText("Repeat interval · 1–366")) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    EditorStrip {
        FilterChip(endMode == 0, { changeEnd(0); set(draft.copy(until = "", count = "")) },
            label = { Text(stringResource(R.string.editor_plan_forever)) })
        FilterChip(endMode == 1, {
            changeEnd(1); set(draft.copy(until = "", count = draft.count.ifBlank { "5" }))
        }, label = { Text(stringResource(R.string.editor_plan_runs)) })
        FilterChip(endMode == 2, {
            changeEnd(2)
            val date = runCatching { LocalDate.parse(draft.date).plusMonths(1) }.getOrNull()
            set(draft.copy(count = "", until = draft.until.ifBlank { date?.toString().orEmpty() }))
        }, label = { Text(stringResource(R.string.editor_plan_end_date)) })
    }
    if (endMode == 1) OutlinedTextField(draft.count, { set(draft.copy(count = it.filter(Char::isDigit).take(5), until = "")) },
        label = { Text(uiText("Number of occurrences · optional, 1–10000")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    if (endMode == 2) EverydayDateField(stringResource(R.string.editor_plan_end_date), draft.until, true) {
        set(draft.copy(until = it, count = ""))
    }
    Text(stringResource(R.string.editor_plan_rule_hint), style = MaterialTheme.typography.bodySmall)
    val time = record?.time
    if (record != null && time != null) key(time, record.repeat, device) {
        val dates by produceState<List<Instant>?>(null) {
            val today = LocalDate.now(time.zone(device)).atStartOfDay(time.zone(device)).toInstant()
            value = withContext(Dispatchers.Default) {
                OrganizerRecurrence.slots(time, record.repeat, device).map { it.start }
                    .dropWhile { it < today }.take(4).toList()
            }
        }
        Text(stringResource(R.string.editor_next_days), style = MaterialTheme.typography.labelLarge)
        if (dates == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (dates?.isEmpty() == true) Text(stringResource(R.string.editor_plan_no_runs))
        else {
            val format = (if (time.allDay) DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
                else DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)).withLocale(locale).withZone(time.zone(device))
            dates.orEmpty().forEach { Text(format.format(it), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
