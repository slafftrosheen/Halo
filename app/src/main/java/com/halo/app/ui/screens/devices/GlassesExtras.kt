package com.halo.app.ui.screens.devices

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.drivers.heycyan.protocol.BatteryState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun BatteryState?.needsCharge(now: Long = System.currentTimeMillis()): Boolean =
    this != null && !charging && level in 0..15 && now - timestampMs in 0L..600_000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GlassesClipOptions(duration: Int, clip: GlassesClip?, enabled: Boolean, change: (Int) -> Unit) {
    Text(stringResource(R.string.cyan_clip), style = MaterialTheme.typography.titleSmall)
    if (clip?.active != true) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (listOf(0) + GlassesClipTimer.durations).forEach { seconds ->
                FilterChip(duration == seconds, { change(seconds) }, enabled = enabled, label = {
                    Text(when {
                        seconds == 0 -> stringResource(R.string.cyan_manual)
                        seconds < 60 -> stringResource(R.string.cyan_seconds, seconds)
                        else -> stringResource(R.string.sp13_slot_minutes, seconds / 60)
                    })
                })
            }
        }
    }
    if (duration > 0) Text(stringResource(R.string.cyan_timer_help), style = MaterialTheme.typography.bodySmall)
    if (clip != null) {
        val label = when (clip.phase) {
            GlassesClip.Phase.STARTING -> R.string.cyan_starting
            GlassesClip.Phase.RUNNING -> R.string.cyan_countdown
            GlassesClip.Phase.STOPPING -> R.string.cyan_stopping
            GlassesClip.Phase.CHECK -> R.string.cyan_check
            GlassesClip.Phase.STOPPED -> R.string.cyan_stopped
        }
        Text(stringResource(label, clip.remaining), style = MaterialTheme.typography.titleSmall,
            color = if (clip.phase == GlassesClip.Phase.CHECK) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun GlassesVolume(volume: com.halo.drivers.heycyan.protocol.VolumeState) {
    Text(com.halo.app.language.uiText("Volume"), style = MaterialTheme.typography.titleSmall)
    VolumeReading(stringResource(R.string.cyan_music), volume.musicCurrent, volume.musicRange)
    VolumeReading(stringResource(R.string.cyan_calls), volume.callCurrent, volume.callRange)
    VolumeReading(stringResource(R.string.cyan_system), volume.systemCurrent, volume.systemRange)
    volume.activeType?.let { mode ->
        val label = when (mode) {
            1 -> stringResource(R.string.cyan_music)
            2 -> stringResource(R.string.cyan_calls)
            3 -> stringResource(R.string.cyan_system)
            else -> mode.toString()
        }
        Text(stringResource(R.string.cyan_mode, label),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun VolumeReading(label: String, current: Int, limits: IntRange?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(if (limits == null) "$current" else "$current  (${limits.first}–${limits.last})",
            style = MaterialTheme.typography.labelLarge)
    }
    if (limits != null && current in limits && limits.last > limits.first) {
        LinearProgressIndicator(progress = { (current - limits.first).toFloat() / (limits.last - limits.first) },
            modifier = Modifier.fillMaxWidth())
    }
}

@Composable
internal fun GlassesClockControl(id: String, enabled: Boolean, request: () -> (suspend () -> Boolean)?) {
    var pending by remember(id, enabled) { mutableStateOf<(suspend () -> Boolean)?>(null) }
    var sending by remember(id) { mutableStateOf(false) }
    var result by remember(id) { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    OutlinedButton({
        pending = request()
        result = if (pending == null) false else null
    }, enabled = enabled && !sending, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.cyan_clock))
    }
    if (sending) LinearProgressIndicator(Modifier.fillMaxWidth())
    result?.let { Text(stringResource(if (it) R.string.cyan_sent else R.string.cyan_error)) }
    pending?.let { action ->
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.cyan_clock)) },
            text = { Text(stringResource(R.string.cyan_clock_help, java.time.ZoneId.systemDefault().id)) },
            dismissButton = { TextButton({ pending = null }) { Text(stringResource(android.R.string.cancel)) } },
            confirmButton = {
                Button({
                    if (sending || pending == null) return@Button
                    pending = null
                    sending = true
                    scope.launch {
                        try { result = action() }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { result = false }
                        finally { sending = false }
                    }
                }, enabled = enabled) { Text(stringResource(R.string.cyan_clock)) }
            })
    }
}
