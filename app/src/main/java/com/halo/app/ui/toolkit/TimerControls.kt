package com.halo.app.ui.toolkit

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.icons.HaloIconBadge
import com.halo.app.ui.zone6.haloEditablePageTitle
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.util.Date

@Composable
internal fun TimerHeading(art: Int, title: String, subtitle: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HaloIconBadge(art, 44.dp)
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.haloEditablePageTitle().semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DurationPresets(minutes: Int, options: List<Int>, enabled: Boolean,
    choose: (Int) -> Unit, edit: () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        options.forEach { value ->
            FilterChip(selected = minutes == value, onClick = { choose(value) }, enabled = enabled,
                label = { Text(stringResource(R.string.dailytool_minutes, value)) })
        }
        FilterChip(selected = minutes !in options, onClick = edit, enabled = enabled,
            leadingIcon = { HaloIcon(R.drawable.halo_control_edit, null, Modifier.size(18.dp)) },
            label = { Text(stringResource(R.string.toolbox_custom_time)) })
    }
}

@Composable
internal fun TimerAction(label: String, running: Boolean, enabled: Boolean, action: () -> Unit) {
    Button(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        HaloIcon(if (running) HaloGlyph.STOP else HaloGlyph.PLAY, null, Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, textAlign = TextAlign.Center)
    }
}

/** Duration editing is local until Apply. Neither stepper starts a session or updates a running timer. */
@Composable
internal fun TimerMinuteField(label: String, draft: String, change: (String) -> Unit, next: Boolean = false) {
    val value = draft.toIntOrNull()?.takeIf { it in 1..120 }
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton(
                onClick = { if (value != null && value > 1) change((value - 1).toString()) },
                enabled = value != null && value > 1,
                modifier = Modifier.size(48.dp),
            ) {
                HaloIcon(R.drawable.halo_control_minus, stringResource(R.string.timer_decrease, label))
            }
            OutlinedTextField(
                value = draft, onValueChange = { change(it.take(8)) },
                modifier = Modifier.weight(1f).semantics { contentDescription = label },
                singleLine = true, isError = value == null,
                textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center, fontFeatureSettings = "tnum"),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number,
                    imeAction = if (next) ImeAction.Next else ImeAction.Done),
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) },
                    onDone = { focus.clearFocus() }),
            )
            FilledTonalIconButton(
                onClick = { if (value != null && value < 120) change((value + 1).toString()) },
                enabled = value != null && value < 120,
                modifier = Modifier.size(48.dp),
            ) {
                HaloIcon(R.drawable.halo_ic_add, stringResource(R.string.timer_increase, label))
            }
        }
    }
}

/** The endpoint comes from the same monotonic deadline as playback or Focus. */
internal fun timerEndMillis(wallMillis: Long, elapsedMillis: Long, deadline: Long?, duration: Long): Long =
    wallMillis + (deadline?.let { it - elapsedMillis } ?: duration).coerceIn(0L, duration)

@Composable
private fun TimerEndpoint(duration: Long, deadline: Long?) {
    val context = LocalContext.current
    val current by produceState(System.currentTimeMillis() to SystemClock.elapsedRealtime(), duration, deadline) {
        while (true) {
            val now = System.currentTimeMillis()
            value = now to SystemClock.elapsedRealtime()
            delay(60_000L - now % 60_000L)
        }
    }
    val end = timerEndMillis(current.first, current.second, deadline, duration)
    val time = remember(context, end) {
        DateFormat.getTimeFormat(context).format(Date(end))
    }
    val zone = ZoneId.systemDefault()
    val tomorrow = Instant.ofEpochMilli(end).atZone(zone).toLocalDate() !=
        Instant.ofEpochMilli(current.first).atZone(zone).toLocalDate()
    val until = if (tomorrow) stringResource(R.string.timer_tomorrow_at, time) else time
    Text(stringResource(if (deadline != null) R.string.timer_until else R.string.timer_if_now, until),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun FocusClock(minutes: Int, remaining: Long, rest: Boolean, deadline: Long? = null,
    heading: String? = null) {
    val total = minutes.coerceIn(1, 120) * 60_000L
    val left = remaining.coerceIn(0L, total)
    val seconds = (left + 999L) / 1000L
    val time = String.format(java.util.Locale.getDefault(), "%02d:%02d", seconds / 60, seconds % 60)
    val spoken = stringResource(R.string.timer_spoken_duration, seconds / 60, seconds % 60)
    val title = heading ?: stringResource(when {
        rest -> R.string.halo11_focus_rest
        deadline == null -> R.string.timer_focus_time
        else -> R.string.timer_focus_running
    })
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface, shape = MaterialTheme.shapes.large) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(12.dp)) {
            val stacked = maxWidth < 252.dp || LocalDensity.current.fontScale > 1.15f
            val details: @Composable () -> Unit = {
                Text(title, style = MaterialTheme.typography.titleMedium)
                TimerEndpoint(total, deadline)
            }
            val digits: @Composable () -> Unit = {
                Text(time, Modifier.semantics { contentDescription = spoken },
                    style = (if (!stacked && minutes >= 100) MaterialTheme.typography.titleLarge
                        else MaterialTheme.typography.headlineSmall).copy(fontFeatureSettings = "tnum"), maxLines = 1)
            }
            if (stacked) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    digits()
                    LinearProgressIndicator(progress = { left.toFloat() / total },
                        modifier = Modifier.fillMaxWidth().clearAndSetSemantics { })
                    details()
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(progress = { left.toFloat() / total },
                            modifier = Modifier.fillMaxSize().clearAndSetSemantics { }, strokeWidth = 6.dp)
                        digits()
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        details()
                    }
                }
            }
        }
    }
}
