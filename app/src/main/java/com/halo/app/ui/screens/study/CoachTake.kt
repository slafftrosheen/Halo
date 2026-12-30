package com.halo.app.ui.screens.study

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.instruments.EditorStrip
import kotlin.math.*

internal enum class ExplainView(val instrument: String, @StringRes val title: Int) {
    COMPARE("coach.record_compare", R.string.editor_coach_compare),
    PITCH("coach.pitch_line", R.string.editor_coach_pitch),
    PACE("coach.tempo", R.string.editor_coach_tempo),
    HELP("coach.gentle_feedback", R.string.editor_coach_feedback),
}

internal class CoachTake(val samples: ShortArray, val speech: CoachSpeech) {
    var words by mutableStateOf("")
    fun clear() { samples.fill(0); words = "" }
}

internal fun tenths(ms: Int) = "%.1f".format(ms / 1000.0)

@Composable
internal fun CoachTakeSummary(take: CoachTake, label: String, view: ExplainView, longest: Int,
    enabled: Boolean, playing: Boolean, fraction: Float, play: () -> Unit, clear: () -> Unit) {
    val speech = take.speech
    val pitch = view == ExplainView.PITCH
    val palette = MaterialTheme.colorScheme
    val color = if (label == "A") palette.primary else palette.tertiary
    Text(stringResource(R.string.editor_coach_take, label), style = MaterialTheme.typography.titleMedium, color = color)
    Text(stringResource(R.string.editor_coach_stats, tenths(speech.durationMs), speech.pauses),
        style = MaterialTheme.typography.labelLarge)
    Canvas(Modifier.fillMaxWidth().height(if (pitch) 98.dp else 52.dp)) {
        drawRect(palette.surfaceContainerHighest)
        val width = size.width * speech.durationMs / longest
        val step = width / speech.bars.size
        val middle = size.height / 2
        if (pitch) {
            fun y(hz: Int) = (400f - hz.coerceIn(70, 400)) / 330 * (size.height - 8f) + 4f
            speech.medianHz?.let { hz ->
                drawLine(color.copy(alpha = .35f), Offset(0f, y(hz)), Offset(width, y(hz)), 1.dp.toPx())
            }
            speech.pitch.forEachIndexed { index, hz ->
                if (hz != null) {
                    val point = Offset(step * (index + .5f), y(hz))
                    drawCircle(color, minOf(2.dp.toPx(), step * .7f).coerceAtLeast(1f), point)
                    speech.pitch.getOrNull(index - 1)?.let { previous ->
                        drawLine(color, Offset(point.x - step, y(previous)), point, 1.5.dp.toPx())
                    }
                }
            }
        } else speech.bars.forEachIndexed { i, level ->
            val x = step * (i + .5f)
            val h = maxOf(1f, level * middle * .92f)
            drawLine(color, Offset(x, middle - h), Offset(x, middle + h), maxOf(1f, step * .7f))
        }
        if (playing) drawLine(palette.onSurface, Offset(width * fraction, 0f), Offset(width * fraction, size.height), 2.dp.toPx())
    }
    when (view) {
        ExplainView.PITCH -> Text(speech.medianHz?.let { stringResource(R.string.editor_coach_median, it) }
            ?: stringResource(R.string.editor_coach_quiet))
        ExplainView.PACE -> {
            OutlinedTextField(take.words, { if (it.length <= 3 && it.all(Char::isDigit)) take.words = it },
                modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.editor_coach_words)) },
                enabled = enabled, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                isError = take.words.isNotEmpty() && take.words.toIntOrNull() !in 1..300)
            speech.wordsPerMinute(take.words.toIntOrNull() ?: 0)?.let { Text(stringResource(R.string.editor_coach_speed, it)) }
        }
        ExplainView.HELP -> Text(stringResource(when {
            speech.clipping -> R.string.editor_coach_peak
            speech.activeMs < 300 || speech.medianHz == null -> R.string.editor_coach_quiet
            speech.pauses == 0 && speech.durationMs >= 8000 -> R.string.editor_coach_breathe
            else -> R.string.editor_coach_reflect
        }))
        ExplainView.COMPARE -> Text(stringResource(R.string.editor_coach_timing,
            tenths(speech.activeMs), tenths(speech.durationMs - speech.activeMs)))
    }
    EditorStrip {
        Button(play, enabled = enabled || playing) {
            Text(if (playing) stringResource(R.string.editor_coach_stop) else stringResource(R.string.editor_coach_listen, label))
        }
        OutlinedButton(clear, enabled = enabled) { Text(stringResource(R.string.editor_coach_delete, label)) }
    }
}
