package com.halo.app.data.studio

import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlin.math.*

/** A proposal, never a classification. Infer only blue, top-connected sky. A tap can seed other colours. */
internal suspend fun skyCoverage(
    pixels: IntArray, w: Int, h: Int, selection: StudioSelectionRequest.Sky,
): ByteArray? {
    val result = ByteArray(pixels.size)
    val tolerance = selection.tolerance * 255 / 100
    val manual = selection.seed?.index(w, h)
    if (manual != null) {
        val tone = pixels[manual]
        if (tone ushr 24 < 32) return null
        floodStudioPixels(w, h, intArrayOf(manual),
            { pixels[it] ushr 24 >= 32 && studioPixelDistance(pixels[it], tone) <= tolerance }) { result[it] = -1 }
        return result
    }
    fun blue(index: Int): Boolean {
        val color = pixels[index]
        val red = color shr 16 and 255
        val green = color shr 8 and 255
        val blue = color and 255
        return color ushr 24 >= 180 && blue >= 105 && blue - red >= 16 && blue + 3 >= green && green >= red - 8
    }
    val upper = (0 until w).mapNotNull { x ->
        (0..(h * 2 / 5)).firstOrNull { y -> pixels[y * w + x] ushr 24 >= 32 }
            ?.let { it * w + x }?.takeIf(::blue)
    }
    if (upper.size < maxOf(1, w / 12)) return null
    val reference = upper.sortedBy { pixels[it] shr 8 and 255 }.let { pixels[it[it.size / 2]] }
    floodStudioPixels(w, h, upper.toIntArray(), { j ->
        blue(j) && studioPixelDistance(reference, pixels[j]) <= tolerance
    }) { result[it] = -1 }
    val visible = pixels.count { it ushr 24 >= 32 }
    val count = result.count { it.toInt() != 0 }
    return result.takeIf { count >= max(1, visible / 100) && count < visible * .91 }
}

internal suspend fun colourRangeCoverage(pixels: IntArray, width: Int, height: Int, pick: StudioSelectionRequest.Range): ByteArray {
    val colors = pick.samples.map { pixels[it.index(width, height)] }.distinct()
    val threshold = pick.tolerance * 255 / 100
    val fade = pick.falloff * 255 / 100
    return ByteArray(pixels.size) { i ->
        if (i % 8192 == 0) coroutineContext.ensureActive()
        val pixel = pixels[i]
        val distance = colors.minOf { studioPixelDistance(it, pixel) }
        when {
            distance <= threshold -> 255
            distance >= threshold + fade -> 0
            else -> (threshold + fade - distance) * 255 / fade
        }.toByte()
    }
}

/** Separable min/max filter with a sliding deque. Shift is in artboard pixels, not preview pixels. */
internal suspend fun refineCoverage(previous: StudioPixelMask?, width: Int, height: Int,
                                    shift: Int, artboardEdge: Int): ByteArray? {
    if (previous == null || !previous.hasSelection) return null
    val radius = (abs(shift) * max(width, height).toDouble() / artboardEdge).roundToInt().coerceAtLeast(1)
    val data = ByteArray(width * height) { previous.cover(it % width, it / width, width, height).toByte() }
    if (shift == 0) return data
    suspend fun pass(input: ByteArray, output: ByteArray, length: Int, lines: Int, stride: Int, row: Int) {
        val queue = IntArray(length)
        for (i in 0 until lines) {
            if (i % 32 == 0) coroutineContext.ensureActive()
            var head = 0
            var tail = 0
            var added = 0
            val base = i * row
            fun point(at: Int) = input[base + at * stride].toInt() and 255
            for (p in 0 until length) {
                while (head < tail && queue[head] < p - radius) head++
                while (added < minOf(length, p + radius + 1)) {
                    val next = point(added)
                    while (tail > head && (point(queue[tail - 1]) - next) * shift <= 0) tail--
                    queue[tail++] = added++
                }
                output[base + p * stride] = point(queue[head]).toByte()
            }
        }
    }
    val temp = ByteArray(data.size)
    pass(data, temp, width, height, 1, width)
    pass(temp, data, height, width, width, 1)
    return data
}
