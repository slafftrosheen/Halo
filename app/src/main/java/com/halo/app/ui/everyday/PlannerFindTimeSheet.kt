package com.halo.app.ui.everyday

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.planner.v13.Slot
import com.halo.app.ui.planner.v13.PlannerWindow
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlannerFindTimeSheet(
    state: OrganizerPageState,
    locale: Locale,
    onFind: (Long, Int, Boolean, PlannerWindow) -> Unit,
    onSelect: (String, Slot) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var minutes by rememberSaveable { mutableLongStateOf(60) }
    var days by rememberSaveable { mutableIntStateOf(1) }
    var window by rememberSaveable { mutableStateOf(PlannerWindow.ANY) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val dates = remember(locale) { DateTimeFormatter.ofPattern("EEE d MMM", locale) }
    val times = remember(locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    val slots = state.freeSlots.takeIf { requested && !state.busy && state.error == null }
    val periods = listOf(PlannerWindow.ANY to R.string.slot_any, PlannerWindow.MORNING to R.string.slot_morning,
        PlannerWindow.AFTERNOON to R.string.slot_afternoon, PlannerWindow.EVENING to R.string.slot_evening)
    EverydaySheet({ if (!state.busy) onDismiss() }) {
        key(slots != null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.sp13_find_time), style = MaterialTheme.typography.headlineSmall)
                if (slots == null) {
                    Text(stringResource(R.string.slot_duration), style = MaterialTheme.typography.titleSmall)
                    SlotFilters(listOf(15L, 30L, 45L, 60L, 90L, 120L, 180L, 240L), 4, minutes, !state.busy,
                        { stringResource(R.string.sp13_slot_minutes, it) }) { minutes = it }
                    Text(stringResource(R.string.slot_dates), style = MaterialTheme.typography.titleSmall)
                    val datesToShow = mapOf(1 to R.string.sp13_planner_today, 0 to R.string.slot_tomorrow,
                        3 to R.string.sp13_three_days, 7 to R.string.sp13_next_week)
                    SlotFilters(datesToShow.keys.toList(), 2, days, !state.busy,
                        { stringResource(datesToShow.getValue(it)) }) { days = it }
                    Text(stringResource(R.string.slot_period) + "  ·  ${window.start} – ${window.end}",
                        style = MaterialTheme.typography.titleSmall)
                    SlotFilters(periods.map { it.first }, 2, window, !state.busy,
                        { value -> stringResource(periods.first { it.first == value }.second) }) { window = it }
                    Text(stringResource(R.string.slot_buffer), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button({
                        requested = true
                        onFind(minutes, maxOf(days, 1), days == 0, window)
                    }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.sp13_find_time))
                    }
                    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    state.error?.let { EverydayMessage(it, true) }
                } else {
                    Text(stringResource(R.string.sp13_slot_minutes, minutes) + "  ·  " +
                        stringResource(periods.first { it.first == window }.second), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(if (state.phoneChecked) R.string.plan_checked else R.string.sp13_free_time_scope),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    if (slots.isEmpty()) Text(stringResource(R.string.sp13_no_slots))
                    else {
                        OutlinedTextField(title, { title = it.take(200) }, modifier = Modifier.fillMaxWidth(),
                            label = { Text(uiText("Title")) }, singleLine = true)
                        Text(stringResource(R.string.sp13_review_slot), style = MaterialTheme.typography.bodyMedium)
                        slots.forEach { slot ->
                            FilledTonalButton({ onSelect(title, slot) }, shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
                                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(dates.format(slot.start), modifier = Modifier.padding(end = 8.dp))
                                    Text("${times.format(slot.start)} – ${times.format(slot.end)}",
                                        style = MaterialTheme.typography.titleSmall)
                                }
                            }
                        }
                    }
                    OutlinedButton({ requested = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.slot_edit))
                    }
                }
                TextButton(onDismiss, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(uiText("Cancel"))
                }
            }
        }
    }
}

@Composable
private fun <T> SlotFilters(options: List<T>, columns: Int, selected: T, enabled: Boolean,
    label: @Composable (T) -> String, choose: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { value ->
                    val active = value == selected
                    Surface(Modifier.weight(1f), shape = MaterialTheme.shapes.medium,
                        color = if (active) colors.primary else colors.surfaceContainerHigh,
                        contentColor = if (active) colors.onPrimary else colors.onSurface) {
                        Box(Modifier.selectable(active, enabled, Role.RadioButton) { choose(value) }
                            .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                            contentAlignment = androidx.compose.ui.Alignment.Center) {
                            Text(label(value), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}
