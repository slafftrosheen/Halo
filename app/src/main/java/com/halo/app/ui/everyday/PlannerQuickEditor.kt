package com.halo.app.ui.everyday

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.everyday.organizer.*
import com.halo.app.everyday.organizer.android.*
import com.halo.app.language.uiText
import kotlinx.coroutines.CancellationException
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun OrganizerDraft.shiftStart(at: LocalDateTime): OrganizerDraft {
    val old = LocalDate.parse(date).atTime(LocalTime.parse(time))
    val length = if (hasEnd) Duration.between(old, LocalDate.parse(endDate).atTime(LocalTime.parse(endTime))) else Duration.ZERO
    val finish = at.plus(length)
    return copy(date = at.toLocalDate().toString(), time = at.toLocalTime().toString(),
        endDate = finish.toLocalDate().toString(), endTime = finish.toLocalTime().toString(),
        spokenDateGuess = false, spokenTimeGuess = null)
}

internal fun OrganizerDraft.validation(now: Instant): Int? {
    val row = runCatching { copy(title = title.ifBlank { "…" }).record(now, 0, "preview").also { it.validate() } }
        .getOrNull() ?: return R.string.plan_invalid
    val scheduled = row.time
    if (creating && scheduled != null && row.kind in setOf(OrganizerKind.ALARM, OrganizerKind.REMINDER)) {
        if (scheduled.instant(ZoneId.systemDefault()) <= now) return R.string.plan_future
        if (ZoneId.of(zone).rules.getValidOffsets(scheduled.start).isEmpty()) return R.string.plan_invalid
    }
    return null
}

@Composable
private fun DateTimeRow(label: String, at: LocalDateTime, allDay: Boolean, locale: Locale, enabled: Boolean,
    choose: (LocalDateTime) -> Unit) {
    val context = LocalContext.current
    var picker by rememberSaveable { mutableStateOf("") }
    Text(label, style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ picker = "date" }, Modifier.weight(1.5f).heightIn(min = 56.dp),
            contentPadding = PaddingValues(6.dp), enabled = enabled) {
            Text(at.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", locale)))
        }
        if (!allDay) FilledTonalButton({ picker = "time" }, Modifier.weight(1f).heightIn(min = 56.dp),
            contentPadding = PaddingValues(6.dp), enabled = enabled) {
            Text(at.toLocalTime().toString(), style = MaterialTheme.typography.titleLarge)
        }
    }
    if (picker.isNotEmpty() && enabled) DisposableEffect(picker) {
        val dialog: android.app.Dialog = if (picker == "date") DatePickerDialog(context, { _, y, m, d ->
            choose(LocalDate.of(y, m + 1, d).atTime(at.toLocalTime()))
        }, at.year, at.monthValue - 1, at.dayOfMonth) else TimePickerDialog(context, { _, h, m ->
            choose(at.toLocalDate().atTime(h, m))
        }, at.hour, at.minute, android.text.format.DateFormat.is24HourFormat(context))
        dialog.setOnDismissListener { picker = "" }
        dialog.show()
        onDispose { dialog.setOnDismissListener(null); dialog.dismiss() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlannerQuickEditor(draft: OrganizerDraft, locale: Locale, enabled: Boolean, change: (OrganizerDraft) -> Unit) {
    val context = LocalContext.current
    val kind = draft.base.kind
    val permissions = remember(context) { OrganizerPermissionAccess(context) }
    var access by remember(context) { mutableStateOf(permissions.current()) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner, permissions) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) access = permissions.current()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    OutlinedTextField(draft.title, { change(draft.copy(title = it.take(200))) }, enabled = enabled,
        label = { Text(uiText("Title")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
    if (kind == OrganizerKind.TIMER && draft.creating) {
        val seconds = draft.duration.toIntOrNull() ?: 0
        Text("%02d:%02d:%02d".format(Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60),
            style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1, 5, 10, 15, 25, 30, 60).forEach { n ->
                FilterChip(seconds == n * 60, { change(draft.copy(duration = (n * 60).toString())) }, enabled = enabled,
                    label = { Text(stringResource(R.string.plan_minutes, n)) })
            }
        }
        OutlinedTextField(draft.duration, { change(draft.copy(duration = it.filter(Char::isDigit).take(7))) },
            enabled = enabled, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text(stringResource(R.string.plan_seconds)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
    }
    if (kind == OrganizerKind.TASK) EverydayToggle(uiText("Due date"), draft.dated, enabled) { change(draft.copy(dated = it)) }
    if (kind != OrganizerKind.TIMER && (draft.dated || kind != OrganizerKind.TASK)) {
        val zone = if (draft.followZone) ZoneId.systemDefault() else ZoneId.of(draft.zone)
        val today = LocalDate.now(zone)
        val at = LocalDate.parse(draft.date).atTime(LocalTime.parse(draft.time))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(today to "Today", today.plusDays(1) to "Tomorrow").forEach { (date, label) ->
                FilterChip(date == at.toLocalDate(), { change(draft.shiftStart(date.atTime(at.toLocalTime()))) },
                    enabled = enabled, label = { Text(uiText(label)) })
            }
        }
        DateTimeRow(uiText("Start date") + " · " + zone.id, at, draft.allDay, locale, enabled) { next ->
            val start = if (kind == OrganizerKind.ALARM && draft.creating && next.toLocalDate() == today &&
                next.toLocalTime() != at.toLocalTime() && next <= LocalDateTime.now(zone)) next.plusDays(1) else next
            change(draft.shiftStart(start))
        }
        if (draft.hasEnd) {
            val end = LocalDate.parse(draft.endDate).atTime(LocalTime.parse(draft.endTime))
            if (!draft.allDay) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(15, 30, 60, 90).forEach { n ->
                    val finish = at.plusMinutes(n.toLong())
                    FilterChip(end == finish, { change(draft.copy(endDate = finish.toLocalDate().toString(), endTime = finish.toLocalTime().toString())) },
                        enabled = enabled, label = { Text(stringResource(R.string.plan_minutes, n)) })
                }
            }
            DateTimeRow(uiText(if (draft.allDay) "End date · first day after the event" else "End date"), end, draft.allDay, locale, enabled) {
                change(draft.copy(endDate = it.toLocalDate().toString(), endTime = it.toLocalTime().toString()))
            }
            if (kind == OrganizerKind.EVENT && PlannerCalendarSync.enabled(context)) {
                val conflict by produceState<Boolean?>(false, at, end, zone) {
                    value = try {
                        val days = java.time.temporal.ChronoUnit.DAYS.between(at.toLocalDate(), end.toLocalDate()) + 1
                        PlannerCalendarSync.read(context, at.toLocalDate(), days.coerceIn(1,7).toInt(), zone)
                            .orEmpty().any { it.start < end && it.end > at }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                }
                if (conflict != false) Text(stringResource(if (conflict == true) R.string.plan_overlap else R.string.plan_unavailable),
                    color = MaterialTheme.colorScheme.error)
            }
        }
        if (draft.freePhoneChecked == null && draft.occurrence == null && draft.creating && draft.interval == "1" && draft.count.isEmpty() && draft.until.isEmpty()) {
            val work = DayOfWeek.entries.take(5).toSet()
            val weekend = DayOfWeek.entries.drop(5).toSet()
            Text(uiText("Repeat"), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(stringResource(R.string.plan_once) to "", uiText("Daily") to "DAILY",
                    stringResource(R.string.plan_weekdays) to "WORK", stringResource(R.string.plan_weekend) to "REST").forEach { (label, rule) ->
                    val days = when (rule) { "WORK" -> work; "REST" -> weekend; else -> emptySet() }
                    val freq = if (days.isEmpty()) rule else "WEEKLY"
                    FilterChip(draft.frequency == freq && draft.weekdays == days, {
                        var next = at
                        while (days.isNotEmpty() && next.dayOfWeek !in days) next = next.plusDays(1)
                        change(draft.shiftStart(next).copy(frequency = freq, weekdays = days))
                    }, enabled = enabled, label = { Text(label) })
                }
            }
        } else if (draft.frequency.isNotBlank()) Text(uiText("Repeat") + " · " + draft.frequency)
        if (draft.occurrence == null && kind in setOf(OrganizerKind.EVENT, OrganizerKind.TASK)) {
            EverydayToggle(stringResource(R.string.plan_alert), draft.notify, enabled) { change(draft.copy(notify = it)) }
            if (draft.notify) OutlinedTextField(draft.lead, { change(draft.copy(lead = it.filter(Char::isDigit).take(5))) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = enabled,
                label = { Text(uiText("Minutes before · 0–10080")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
    }
    if (kind in setOf(OrganizerKind.ALARM, OrganizerKind.TIMER, OrganizerKind.REMINDER) || draft.notify) {
        Text(stringResource(if (!access.allows(kind)) R.string.plan_blocked else if (!access.exact) R.string.plan_late else R.string.plan_owned),
            color = if (access.allows(kind) && access.exact) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall)
        if (!access.allows(kind) || !access.exact) {
            var failed by remember { mutableStateOf(false) }
            OutlinedButton({
                failed = runCatching {
                    val intent = when {
                        !access.notifications -> permissions.notificationIntent()
                        !access.allows(kind) -> permissions.channelIntent(kind in setOf(OrganizerKind.ALARM, OrganizerKind.TIMER))
                        else -> permissions.exactIntent()
                    }
                    context.startActivity(intent)
                }.isFailure
            }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.plan_access)) }
            if (failed) EverydayMessage("Android could not open that settings page. Open Halo permissions in system settings.", true)
        }
    }
}
