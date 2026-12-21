package com.halo.app.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.design.HaloShapes
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.zone5.Zone5Icon
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

internal data class HomeWeather(val place: String, val temperatureC: Double)

@Composable
internal fun homeHeadingEdit(onEdit: () -> Unit): Modifier {
    val invoke by rememberUpdatedState(onEdit)
    val label = stringResource(R.string.home_start_edit)
    return Modifier.pointerInput(Unit) {
        detectTapGestures(onLongPress = { invoke() })
    }.semantics { onLongClick(label) { invoke(); true } }
}

@Composable
internal fun HomeGreetingLine(greeting: HomeGreeting, day: LocalDate, weather: HomeWeather?) {
    if (greeting == HomeGreeting.OFF) return
    val locale = LocalConfiguration.current.locales[0] ?: java.util.Locale.getDefault()
    val dayLabel = day.format(DateTimeFormatter.ofPattern(
        android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMM"), locale))
    val label = if (greeting == HomeGreeting.WEATHER && weather != null) {
        stringResource(R.string.home_start_day_with_weather, dayLabel, weather.place, weather.temperatureC.roundToInt())
    } else dayLabel
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun HomeStartHeader(
    greeting: HomeGreeting,
    hour: Int,
    day: LocalDate,
    weather: HomeWeather?,
    modifier: Modifier = Modifier,
) {
    val title = when {
        greeting == HomeGreeting.OFF -> com.halo.app.language.uiText("Home")
        hour < 12 -> stringResource(R.string.home_greeting_morning)
        hour < 18 -> stringResource(R.string.home_greeting_afternoon)
        else -> stringResource(R.string.home_greeting_evening)
    }
    Column(modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        HomeGreetingLine(greeting, day, weather)
    }
}

@Composable
internal fun HomeStartButtons(
    layout: HomeStartLayout,
    enabled: (HomeStart) -> Boolean,
    onOpen: (HomeStart) -> Unit,
) {
    val visual = com.halo.app.ui.theme.rememberVisualPreferences()
    val easy = visual.viewMode == com.halo.app.ui.theme.HaloViewMode.EASY
    val colors = MaterialTheme.colorScheme
    // Keep chat drafts in reach under four shortcuts. Easy mode and enlarged text retain full rows.
    if (!easy && LocalConfiguration.current.fontScale <= 1.25f && layout.starts.size > 1) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            layout.starts.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { start ->
                        Surface(onClick = { onOpen(start) }, enabled = enabled(start),
                            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp),
                            shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow,
                            border = BorderStroke(1.dp, if (visual.higherContrast) colors.outline else colors.outlineVariant)) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Zone5Icon(start.iconId, start.glyph, Modifier.size(20.dp), tint = colors.primary)
                                Text(stringResource(start.label), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        layout.starts.forEach { start ->
            Surface(onClick = { onOpen(start) }, enabled = enabled(start),
                modifier = Modifier.fillMaxWidth().heightIn(min = if (easy) 64.dp else 68.dp),
                shape = HaloShapes.card, color = colors.surfaceContainerLow.copy(alpha = if (visual.higherContrast) 1f else .82f),
                contentColor = colors.onSurface, border = BorderStroke(1.dp, colors.outlineVariant)) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = RoundedCornerShape(12.dp), color = colors.primary.copy(alpha = .12f),
                        contentColor = colors.onSurface) {
                        Box(Modifier.size(if (easy) 44.dp else 40.dp), contentAlignment = Alignment.Center) {
                            Zone5Icon(start.iconId, start.glyph, Modifier.size(22.dp), tint = colors.primary)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(start.label), style = MaterialTheme.typography.titleSmall)
                        if (!easy) Text(stringResource(start.detail), style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                    }
                    Zone5Icon("action_forward", HaloGlyph.NEXT, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun HomeStartEditor(
    layout: HomeStartLayout,
    saved: HomeStartLayout,
    previous: HomeStartLayout?,
    day: LocalDate,
    weather: HomeWeather?,
    saving: Boolean,
    error: Boolean,
    onChange: (HomeStartLayout) -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    val currentLayout by rememberUpdatedState(layout)
    val changeLayout by rememberUpdatedState(onChange)
    fun move(start: HomeStart, by: Int) = changeLayout(currentLayout.move(start, by))
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.home_start_title), style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.home_start_instructions), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                layout.starts.forEachIndexed { index, start -> key(start) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        HaloIcon(start.glyph, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(start.label), Modifier.weight(1f).padding(start = 8.dp),
                            style = MaterialTheme.typography.bodyLarge)
                        IconButton(enabled = !saving && index > 0, onClick = { move(start, -1) }) {
                            HaloIcon(HaloGlyph.NEXT, stringResource(R.string.home_start_move_up), Modifier.rotate(-90f))
                        }
                        IconButton(enabled = !saving && index < layout.starts.lastIndex, onClick = { move(start, 1) }) {
                            HaloIcon(HaloGlyph.NEXT, stringResource(R.string.home_start_move_down), Modifier.rotate(90f))
                        }
                        IconButton(enabled = !saving, onClick = { onChange(layout.copy(starts = layout.starts - start)) }) {
                            HaloIcon(HaloGlyph.TRASH, stringResource(R.string.home_start_remove, stringResource(start.label)))
                        }
                        if (!saving && layout.starts.size > 1) HomeStartDragHandle(start, ::move)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                } }
                if (layout.starts.size < HomeStartLayout.MAX_STARTS) {
                    Text(stringResource(R.string.home_start_add), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HomeStart.entries.filterNot { it in layout.starts }.forEach { start ->
                            FilterChip(selected = false, enabled = !saving,
                                onClick = { onChange(layout.copy(starts = layout.starts + start)) },
                                label = { Text(stringResource(start.label)) },
                                modifier = Modifier.heightIn(min = 48.dp))
                        }
                    }
                }
                Text(stringResource(R.string.home_start_greeting), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeGreeting.entries.forEach { option ->
                        FilterChip(selected = layout.greeting == option, enabled = !saving,
                            onClick = { onChange(layout.copy(greeting = option)) },
                            label = { Text(stringResource(option.label)) },
                            modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                HomeGreetingLine(layout.greeting, day, weather)
                if (previous != null && previous != layout) {
                    TextButton(onClick = { onChange(previous) }, enabled = !saving,
                        modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.home_start_restore)) }
                }
                if (error) Text(stringResource(R.string.home_start_save_error),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onChange(saved) }, enabled = !saving && layout != saved,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.home_start_undo))
                }
                Button(onClick = onApply, enabled = !saving, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.home_start_done))
                }
            }
        }
    }
}

@Composable
private fun HomeStartDragHandle(start: HomeStart, onMove: (HomeStart, Int) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val move by rememberUpdatedState(onMove)
    Canvas(Modifier.size(32.dp, 48.dp).pointerInput(start) {
        val rowHeight = 56.dp.toPx()
        var offset = 0f
        detectVerticalDragGestures(onDragStart = { offset = 0f }) { change, delta ->
            change.consume()
            offset += delta
            if (offset <= -rowHeight) {
                move(start, -1)
                offset += rowHeight
            } else if (offset >= rowHeight) {
                move(start, 1)
                offset -= rowHeight
            }
        }
    }) {
        val step = 5.dp.toPx()
        for (column in 0..1) for (row in -1..1) {
            drawCircle(ink, 1.4.dp.toPx(), Offset(center.x + (column - .5f) * step, center.y + row * step))
        }
    }
}
