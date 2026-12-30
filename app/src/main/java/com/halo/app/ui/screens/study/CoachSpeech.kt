package com.halo.app.ui.screens.study

import kotlin.math.*

// One point per tenth of a second. Only likely voiced windows contribute to the pitch trace.
internal data class CoachSpeech(
    val durationMs: Int, val activeMs: Int, val pauses: Int, val bars: List<Float>,
    val pitch: List<Int?>, val clipping: Boolean,
) {
    val medianHz: Int? = pitch.filterNotNull().sorted().takeIf { it.size >= 3 }?.let { it[it.size / 2] }
    fun wordsPerMinute(count: Int): Int? =
        if (count !in 1..300 || durationMs < 1000 || activeMs < 300) null
        else (count * 60000.0 / durationMs).roundToInt()
}

internal fun describeSpeech(samples: ShortArray, verify: () -> Unit = {}): CoachSpeech {
    require(samples.size in 8000..480000)
    val windows = samples.indices.step(1600).toList()
    val amplitudes = windows.map { start ->
        val stop = minOf(start + 1600, samples.size)
        var energy = 0.0
        for (i in start until stop) energy += samples[i].toDouble() * samples[i]
        sqrt(energy / (stop - start))
    }
    val peak = amplitudes.max()
    val floor = amplitudes.sorted()[windows.size / 8]
    val gate = maxOf(125.0, peak * .045, min(floor * 2.4, peak * .35))
    var pauses = 0
    var last = -1
    var active = 0
    val pitch = windows.mapIndexed { i, start ->
        if (i % 8 == 0) verify()
        if (amplitudes[i] < gate) null
        else {
            if (last >= 0 && i - last > 5) pauses++
            last = i
            active += min(1600, samples.size - start)
            fundamental(samples, start)
        }
    }
    return CoachSpeech(samples.size / 16, active / 16, pauses,
        amplitudes.map { sqrt(it / max(peak, 125.0)).toFloat() }, pitch,
        samples.count { abs(it.toInt()) >= 32600 } > samples.size / 250)
}

// Estimate periodicity on a 50 ms center window. Relative to the strongest peak, prefer the first good lag.
private fun fundamental(samples: ShortArray, start: Int): Int? {
    if (samples.size - start < 800) return null
    val offset = min(start + 400, samples.size - 800)
    val mean = (offset until offset + 800).sumOf { samples[it].toInt() } / 800.0
    val wave = DoubleArray(800) { samples[offset + it] - mean }
    val strength = DoubleArray(232)
    for (lag in 38..231) {
        var cross = 0.0
        var energy = 0.0
        for (at in 0 until 560 step 2) {
            val a = wave[at]
            val b = wave[at + lag]
            cross += a * b
            energy += a * a + b * b
        }
        strength[lag] = 2 * cross / max(1.0, energy)
    }
    val threshold = max(.64, strength.max() * .92)
    val first = (40..229).firstOrNull { lag ->
        val v = strength[lag]
        v >= threshold && v >= strength[lag - 1] && v > strength[lag + 1]
    } ?: return null
    return (16000.0 / first).roundToInt()
}
