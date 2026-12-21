package com.halo.app.ui.toolkit

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal fun sleepTimerCommand(active: Boolean, muted: Boolean): Int = when {
    active -> R.string.halo_winddown_stop
    muted -> R.string.timer_silent_start
    else -> R.string.halo_winddown_play
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SleepTimerPanel(minutes: Int, active: Boolean, until: Long?, setMinutes: (Int) -> Unit,
    edit: () -> Unit, audioError: Boolean = false, tone: SleepSound = SleepSound.SOFT,
    chooseTone: ((SleepSound) -> Unit)? = null, level: Float = 1f,
    setLevel: ((Float) -> Unit)? = null, interrupted: Boolean = false, toggle: () -> Unit) {
    val total = minutes * 60_000L
    val remaining by produceState(total, until, total) {
        value = total
        if (until == null) return@produceState
        while (true) {
            value = (until - SystemClock.elapsedRealtime()).coerceIn(0L, total)
            if (value == 0L) break
            delay((value - 1L) % 1_000L + 1L)
        }
    }
    if (chooseTone != null) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.CenterHorizontally)) {
            SleepSound.entries.forEach { option ->
                FilterChip(selected = tone == option, onClick = { chooseTone(option) },
                    label = { Text(stringResource(option.label)) })
            }
        }
    }
    val muted = setLevel != null && level <= 0f
    if (audioError) Text(stringResource(R.string.toolbox_audio_error), color = MaterialTheme.colorScheme.error)
    FocusClock(minutes, if (until == null) total else remaining, rest = false, deadline = until,
        heading = when {
            active && muted -> stringResource(R.string.timer_muted_active)
            active && interrupted -> stringResource(R.string.timer_playback_paused)
            active -> stringResource(R.string.timer_playing_tone, stringResource(tone.label))
            muted -> stringResource(R.string.timer_muted_ready)
            else -> stringResource(R.string.halo_winddown_settings)
        })
    if (!active) {
        DurationPresets(minutes, listOf(5, 15, 30, 45, 60), true, setMinutes, edit)
    }
    TimerAction(stringResource(sleepTimerCommand(active, muted)), active, true, toggle)
    if (setLevel != null) {
        var previous by rememberSaveable { mutableFloatStateOf(level.takeIf { it > 0f } ?: .5f) }
        LaunchedEffect(level) { if (level > 0f) previous = level }
        val label = stringResource(R.string.timer_sleep_level)
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.timer_percent, (level * 100).roundToInt()),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Slider(value = level, onValueChange = setLevel, steps = 19,
                    modifier = Modifier.weight(1f).semantics { contentDescription = label })
                TextButton(onClick = {
                    if (muted) setLevel(previous) else {
                        previous = level
                        setLevel(0f)
                    }
                }, modifier = Modifier.heightIn(min = 48.dp).widthIn(max = 132.dp)) {
                    Text(stringResource(if (muted) R.string.timer_restore_sound else R.string.timer_mute))
                }
            }
        }
    }
    Text(stringResource(R.string.toolbox_sleep_hint), style = MaterialTheme.typography.bodyMedium)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SleepDurationEditor(minutes: Int, dismiss: () -> Unit, apply: (Int) -> Unit) {
    var draft by rememberSaveable(minutes) { mutableStateOf(minutes.toString()) }
    val valid = draft.toIntOrNull()?.takeIf { it in 1..120 }
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TimerMinuteField(stringResource(R.string.toolbox_custom_time), draft, { draft = it })
        Text(stringResource(R.string.dailytool_range), style = MaterialTheme.typography.bodyMedium,
            color = if (valid == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(dismiss) { Text(stringResource(android.R.string.cancel)) }
            Button(onClick = { valid?.let(apply) }, enabled = valid != null) {
                Text(stringResource(R.string.dailytool_apply))
            }
        }
    }
}
