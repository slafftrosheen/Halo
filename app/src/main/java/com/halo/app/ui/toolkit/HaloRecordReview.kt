package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon

/** All timestamps refer to the untrimmed source, just like captions and markers. */
internal fun recordJumpTarget(minutes: String, seconds: String, range: HaloRecordWindow): Int? {
    val min = minutes.toIntOrNull()?.takeIf { minutes.all(Char::isDigit) && it in 0..RECORD_MAX_SECONDS / 60 }
        ?: return null
    val parts = seconds.replace(',', '.').split('.', limit = 2)
    val whole = parts.first().toIntOrNull()?.takeIf { parts.first().all(Char::isDigit) && it in 0..59 }
        ?: return null
    val fraction = parts.getOrNull(1)
    if (fraction != null && (fraction.length !in 1..3 || !fraction.all(Char::isDigit))) return null
    val millis = fraction.orEmpty().padEnd(3, '0').toIntOrNull() ?: return null
    return (min * 60_000 + whole * 1000 + millis).takeIf { it in range.startMs until range.endMs }
}

internal fun recordTime(ms: Int): String {
    val at = ms.coerceAtLeast(0)
    val decimal = (at % 1000).toString().padStart(3, '0').trimEnd('0')
    return recordClock(at / 1000) + if (decimal.isEmpty()) "" else ".$decimal"
}

@Composable
internal fun RecordJumpDialog(range: HaloRecordWindow, position: Int, onDismiss: () -> Unit, onJump: (Int) -> Unit) {
    val initial = remember(range) { recordTime(position.coerceIn(range.startMs, range.endMs - 1)) }
    var minutes by rememberSaveable(range) { mutableStateOf(initial.substringBefore(':')) }
    var seconds by rememberSaveable(range) { mutableStateOf(initial.substringAfter(':')) }
    val target = recordJumpTarget(minutes, seconds, range)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rec_review_jump)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.rec_review_bounds, recordTime(range.startMs), recordTime(range.endMs - 1)))
                OutlinedTextField(minutes, { minutes = it }, Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.rec_review_minutes)) })
                OutlinedTextField(seconds, { seconds = it }, Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text(stringResource(R.string.rec_review_seconds)) })
                if (target == null) Text(stringResource(R.string.rec_review_invalid), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = { target?.let(onJump) }, enabled = target != null) {
                Text(stringResource(R.string.rec_review_go))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecordPlayback(
    transport: HaloRecordTransport, range: HaloRecordWindow, enabled: Boolean, onSpeed: () -> Unit,
) {
    // Keep frequent position updates inside the player, separate from transcript rendering.
    RecordPlaybackPanel(range, transport.position, transport.playing, transport.preparing, transport.speed,
        enabled, transport::toggle, { transport.seek(it) }, onSpeed)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecordPlaybackPanel(
    range: HaloRecordWindow, position: Int, playing: Boolean, preparing: Boolean, speed: Float,
    enabled: Boolean, onPlay: () -> Unit, onSeek: (Int) -> Unit, onSpeed: () -> Unit,
) {
    var jump by remember(range) { mutableStateOf(false) }
    var dragging by remember(range, enabled, preparing) { mutableStateOf<Int?>(null) }
    val canSeek = enabled && !preparing
    val at = (dragging ?: position).coerceIn(range.startMs, range.endMs - 1)
    val seekLabel = stringResource(R.string.rec_review_seek)
    val speedLabel = uiText("Playback speed") + " · $speed×"
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(recordTime(if (playing && dragging == null) (at / 100 * 100).coerceAtLeast(range.startMs) else at) +
            " / " + recordTime(range.endMs),
            style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
        Slider(value = at.toFloat(), onValueChange = { dragging = it.toInt() },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = seekLabel },
            enabled = canSeek, valueRange = range.startMs.toFloat()..range.endMs.toFloat(),
            onValueChangeFinished = {
                if (canSeek) dragging?.let { onSeek(it.coerceAtMost(range.endMs - 1)) }
                dragging = null
            })
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            val backward = stringResource(R.string.rec_review_earlier)
            val forward = stringResource(R.string.rec_review_later)
            IconButton(onClick = { onSeek((at - 10_000).coerceAtLeast(range.startMs)) },
                enabled = canSeek && at > range.startMs) {
                HaloIcon(R.drawable.halo_control_replay_10, backward)
            }
            FilledTonalButton(onClick = onPlay, enabled = canSeek, modifier = Modifier.heightIn(min = 48.dp)) {
                if (preparing) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                else HaloIcon(if (playing) HaloGlyph.PAUSE else HaloGlyph.PLAY, null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (preparing) stringResource(R.string.action_loading) else uiText(if (playing) "Pause" else "Play recording"))
            }
            IconButton(onClick = { onSeek((at + 10_000).coerceAtMost(range.endMs - 1)) },
                enabled = canSeek && at < range.endMs - 1) {
                HaloIcon(R.drawable.halo_control_forward_10, forward)
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = { jump = true }, enabled = canSeek) { Text(stringResource(R.string.rec_review_jump)) }
            TextButton(onClick = onSpeed, enabled = canSeek,
                modifier = Modifier.semantics { contentDescription = speedLabel }) {
                Text(if (LocalDensity.current.fontScale > 1.15f) "$speed×" else speedLabel)
            }
        }
    }
    if (jump && canSeek) RecordJumpDialog(range, at, onDismiss = { jump = false }) {
        jump = false
        onSeek(it)
    }
}
