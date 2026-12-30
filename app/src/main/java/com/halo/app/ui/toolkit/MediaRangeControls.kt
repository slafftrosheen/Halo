package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorStrip
import java.util.Locale

internal fun clipClock(ms: Int) = String.format(Locale.ROOT, "%02d:%02d.%03d", ms / 60_000, ms / 1000 % 60, ms % 1000)

private val exactTime = Regex("""(\d{1,5}):([0-5]\d)(?:[.,](\d{1,3}))?""")

internal fun clipTime(text: String): Int? {
    val clock = exactTime.matchEntire(text.trim()) ?: return null
    val (minutes, seconds, fraction) = clock.destructured
    val ms = minutes.toLong() * 60_000 + seconds.toInt() * 1000 + fraction.padEnd(3, '0').toInt()
    return ms.takeIf { it <= Int.MAX_VALUE }?.toInt()
}

internal fun clipWindow(start: String, end: String, duration: Int, minimum: Int): HaloRecordWindow? {
    val from = clipTime(start) ?: return null
    val to = clipTime(end) ?: return null
    return HaloRecordWindow(from, to).takeIf { duration > 0 && to <= duration && it.durationMs >= minimum.coerceIn(1, duration) }
}

/** Only changes a caller-owned draft. Every media owner decides when to publish a new copy. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaRangeControls(
    selection: HaloRecordWindow, durationMs: Int, enabled: Boolean, playing: Boolean, positionMs: Int?,
    onChange: (HaloRecordWindow) -> Unit, onPlay: (Int) -> Unit, onStop: () -> Unit,
    minimum: Int = MIN_RECORD_TRIM_MS, canPlay: Boolean = true, onEditing: (Boolean) -> Unit = {},
) {
    val min = minOf(minimum, durationMs)
    var step by rememberSaveable { mutableIntStateOf(100) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var from by rememberSaveable { mutableStateOf("") }
    var to by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(editing) { onEditing(editing) }
    fun set(start: Int = selection.startMs, end: Int = selection.endMs) {
        if (start >= 0 && end <= durationMs && end - start >= min) {
            onStop()
            onChange(HaloRecordWindow(start, end))
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.halo_record_trim_duration, clipClock(selection.durationMs)),
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        RangeSlider(value = selection.startMs.toFloat()..selection.endMs.toFloat(), onValueChange = { handles ->
            val start = if (handles.start == selection.startMs.toFloat()) selection.startMs else haloRecordTrimHandle(handles.start, durationMs)
            val end = when (handles.endInclusive) {
                selection.endMs.toFloat() -> selection.endMs
                durationMs.toFloat() -> durationMs
                else -> haloRecordTrimHandle(handles.endInclusive, durationMs)
            }
            if (start != selection.startMs || end != selection.endMs) set(start, end)
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), valueRange = 0f..durationMs.toFloat(), enabled = enabled && !editing)
        if (editing) {
            val parsed = clipWindow(from, to, durationMs, min)
            Text(stringResource(R.string.editor_clip_exact), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(from, { from = it.take(14) }, Modifier.fillMaxWidth(), enabled = enabled,
                label = { Text(stringResource(R.string.editor_clip_in)) }, singleLine = true, placeholder = { Text("00:00.000") })
            OutlinedTextField(to, { to = it.take(14) }, Modifier.fillMaxWidth(), enabled = enabled,
                label = { Text(stringResource(R.string.editor_clip_out)) }, singleLine = true, placeholder = { Text(clipClock(durationMs)) })
            if (parsed == null) Text(stringResource(R.string.editor_clip_invalid, min), color = MaterialTheme.colorScheme.error)
            EditorStrip {
                FilledTonalButton({
                    if (parsed != null) { set(parsed.startMs, parsed.endMs); editing = false }
                }, enabled = enabled && parsed != null) { Text(stringResource(R.string.editor_clip_use)) }
                TextButton({ editing = false }, enabled = enabled) { Text(uiText("Cancel")) }
            }
        } else {
            EditorStrip {
                FilledTonalButton({ if (playing) onStop() else onPlay(selection.startMs) }, enabled = enabled && canPlay) {
                    Text(stringResource(if (playing) R.string.editor_preview_stop else R.string.editor_preview_play))
                }
                if (selection.durationMs > 3000) OutlinedButton({ onPlay(selection.endMs - 3000) },
                    enabled = enabled && canPlay && !playing) { Text(stringResource(R.string.editor_preview_end)) }
            }
            positionMs?.takeIf { playing && it in selection.startMs..selection.endMs }?.let { current ->
                LinearProgressIndicator(progress = { (current - selection.startMs).toFloat() / selection.durationMs },
                    modifier = Modifier.fillMaxWidth())
                EditorStrip {
                    Text(clipClock(current), fontFamily = FontFamily.Monospace)
                    TextButton({ set(start = current) }, enabled = enabled && current <= selection.endMs - min) {
                        Text(stringResource(R.string.editor_clip_mark_start))
                    }
                    TextButton({ set(end = current) }, enabled = enabled && current >= selection.startMs + min) {
                        Text(stringResource(R.string.editor_clip_mark_end))
                    }
                }
            }
            EditorStrip {
                Text(stringResource(R.string.editor_clip_step), style = MaterialTheme.typography.labelLarge)
                for (value in listOf(10, 100, 1000)) FilterChip(value == step, { step = value }, enabled = enabled,
                    label = { Text(stringResource(R.string.editor_clip_step_ms, value)) })
            }
            fun shift(start: Boolean, delta: Int) {
                if (start) set(start = (selection.startMs + delta).coerceIn(0, selection.endMs - min))
                else set(end = (selection.endMs + delta).coerceIn(selection.startMs + min, durationMs))
            }
            for (start in listOf(true, false)) EditorStrip {
                val at = if (start) selection.startMs else selection.endMs
                Text(stringResource(if (start) R.string.halo_record_trim_start else R.string.halo_record_trim_end, clipClock(at)),
                    style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                OutlinedButton({ shift(start, -step) }, enabled = enabled && (if (start) at > 0 else selection.durationMs > min)) {
                    Text("−$step")
                }
                OutlinedButton({ shift(start, step) }, enabled = enabled && (if (start) selection.durationMs > min else at < durationMs)) {
                    Text("+$step")
                }
            }
            EditorStrip {
                TextButton({ onStop(); from = clipClock(selection.startMs); to = clipClock(selection.endMs); editing = true },
                    enabled = enabled) { Text(stringResource(R.string.editor_clip_time)) }
                TextButton({ set(0, durationMs) }, enabled = enabled && selection.durationMs != durationMs) {
                    Text(stringResource(R.string.editor_clip_reset))
                }
            }
        }
    }
}
