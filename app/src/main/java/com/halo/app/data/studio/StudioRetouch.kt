package com.halo.app.data.studio

import android.graphics.Bitmap
import kotlin.coroutines.coroutineContext
import kotlin.math.*
import kotlinx.coroutines.ensureActive

internal enum class StudioRetouchKind(val instrument: String) {
    PATCH("studio.patch"), PUSH("studio.liquify_gentle"),
    SOFTEN("studio.frequency_soften"), CUBE("studio.lut_import");
    val id: String get() = instrument.substringAfter('.')
}

internal data class StudioRetouch(
    val kind: StudioRetouchKind, val strength: Int, val radius: Int = 24,
    val points: List<StudioArtPoint> = emptyList(), val cube: StudioColourCube? = null,
    val source: StudioSource? = null,
) {
    init {
        require(strength in 1..100 && radius in 4..120)
        require((kind == StudioRetouchKind.CUBE) == (cube != null) && (source == null || cube != null))
        when (kind) {
            StudioRetouchKind.PATCH, StudioRetouchKind.PUSH -> require(points.size == 2 && points[0] != points[1])
            else -> require(points.isEmpty())
        }
    }
}

private fun mixPixel(original: Int, new: Int, amount: Float): Int {
    if (amount <= 0f || original == new) return original
    if (amount >= 1f) return new
    val one = (original ushr 24) * (1f - amount)
    val two = (new ushr 24) * amount
    val total = one + two
    if (total < .5f) return 0
    fun channel(shift: Int) = (((original shr shift and 255) * one + (new shr shift and 255) * two) /
        total).roundToInt().coerceIn(0, 255)
    return (total.roundToInt() shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

/** A local disc with a smooth boundary. Sample only from the untouched source neighbourhood. */
private suspend fun movePixels(
    bitmap: Bitmap, edit: StudioRetouch, radius: Int, mask: StudioPixelMask?,
): Boolean {
    val width = bitmap.width
    val height = bitmap.height
    val a = edit.points.first()
    val b = edit.points.last()
    val x0 = a.x * (width - 1)
    val y0 = a.y * (height - 1)
    val x1 = b.x * (width - 1)
    val y1 = b.y * (height - 1)
    val patch = edit.kind == StudioRetouchKind.PATCH
    val dx = x1 - x0
    val dy = y1 - y0
    val fraction = edit.strength / 100f
    // Keep a push gentle and prevent inverted folds from large drags.
    val push = if (patch) 1f else minOf(1f, radius * .55f / maxOf(1f, hypot(dx, dy))) * fraction
    val centerX = x0 + dx * push
    val centerY = y0 + dy * push
    val extent = if (patch) radius + 2 else radius * 2 + 2
    val sx = max(0, x0.toInt() - extent)
    val sy = max(0, y0.toInt() - extent)
    val sw = minOf(width, x0.toInt() + extent + 1) - sx
    val sh = minOf(height, y0.toInt() + extent + 1) - sy
    val pixels = IntArray(sw * sh)
    bitmap.getPixels(pixels, 0, sw, sx, sy, sw, sh)
    fun sample(x: Float, y: Float, original: Int): Int {
        if (x < sx || x > sx + sw - 1 || y < sy || y > sy + sh - 1) return original
        val fx = x - sx
        val fy = y - sy
        val left = fx.toInt()
        val right = min(sw - 1, left + 1)
        val top = fy.toInt()
        val bottom = min(sh - 1, top + 1)
        val c = mixPixel(pixels[top * sw + left], pixels[top * sw + right], fx - left)
        val d = mixPixel(pixels[bottom * sw + left], pixels[bottom * sw + right], fx - left)
        return mixPixel(c, d, fy - top)
    }
    val start = maxOf(0, centerX.toInt() - radius)
    val count = minOf(width, centerX.toInt() + radius + 2) - start
    val line = IntArray(count)
    var changed = false
    for (y in maxOf(0, centerY.toInt() - radius) until minOf(height, centerY.toInt() + radius + 2)) {
        coroutineContext.ensureActive()
        bitmap.getPixels(line, 0, count, start, y, count, 1)
        for (i in line.indices) {
            val x = start + i
            val distance = hypot(x - centerX, y - centerY) / radius
            if (distance >= 1f) continue
            val original = line[i]
            val m = (mask?.cover(x, y, width, height) ?: 255) / 255f
            val falloff = if (patch) ((1f - distance) * 3f).coerceIn(0f, 1f) else 1f - distance
            val weight = falloff * falloff * (3f - 2f * falloff)
            val delta = if (patch) 1f else weight * push
            val next = sample(x - dx * delta, y - dy * delta, original)
            val out = mixPixel(original, next, if (patch) fraction * m * weight else m)
            if (out != original) { line[i] = out; changed = true }
        }
        bitmap.setPixels(line, 0, count, start, y, count, 1)
    }
    return changed
}

/** Sliding box averages hold only a narrow band of rows. Both bands read ahead before either output is written. */
private class ToneBand(private val width: Int, private val radius: Int) {
    private val slots = Array(2 * radius + 1) { IntArray(width * 4) }
    private val sums = LongArray(width * 4)
    private var count = 0

    fun push(row: IntArray) {
        val slot = slots[count++ % slots.size]
        var alpha = 0
        var red = 0
        var green = 0
        var blue = 0
        fun add(index: Int, direction: Int) {
            if (index !in row.indices) return
            val c = row[index]
            val a = (c ushr 24) * direction
            alpha += a
            red += a * (c shr 16 and 255)
            green += a * (c shr 8 and 255)
            blue += a * (c and 255)
        }
        fun set(i: Int, value: Int) {
            sums[i] += (value - slot[i]).toLong()
            slot[i] = value
        }
        for (i in 0 until radius) add(i, 1)
        for (i in 0 until width) {
            add(i - radius - 1, -1)
            add(i + radius, 1)
            set(i * 4, alpha)
            set(i * 4 + 1, red)
            set(i * 4 + 2, green)
            set(i * 4 + 3, blue)
        }
    }
    fun channel(x: Int, offset: Int) = (sums[x * 4 + offset] / max(1L, sums[x * 4])).toInt()
}

/** Mid-frequency attenuation. Restore high-frequency texture and protect strong edges. */
internal suspend fun studioRetouchPixels(bitmap: Bitmap, edit: StudioRetouch, mask: StudioPixelMask?, edge: Int): Boolean {
    require(bitmap.isMutable && edge in 1..4096)
    val width = bitmap.width
    val height = bitmap.height
    val radius = (edit.radius * max(width, height).toFloat() / edge).roundToInt().coerceIn(1, 120)
    if (edit.kind == StudioRetouchKind.PATCH || edit.kind == StudioRetouchKind.PUSH)
        return movePixels(bitmap, edit, radius, mask)
    val soften = edit.kind == StudioRetouchKind.SOFTEN
    val broad = if (soften) ToneBand(width, radius) else null
    val fineRadius = radius / 5
    val fine = if (soften) ToneBand(width, fineRadius) else null
    val ahead = IntArray(width)
    fun source(y: Int): IntArray {
        bitmap.getPixels(ahead, 0, width, 0, y.coerceIn(0, height - 1), width, 1)
        return ahead
    }
    if (soften) {
        for (y in -radius until radius) broad?.push(source(y))
        for (y in -fineRadius until fineRadius) fine?.push(source(y))
    }
    var changed = false
    val row = IntArray(width)
    for (y in 0 until height) {
        coroutineContext.ensureActive()
        broad?.push(source(y + radius))
        fine?.push(source(y + fineRadius))
        bitmap.getPixels(row, 0, width, 0, y, width, 1)
        for (x in row.indices) {
            val original = row[x]
            if ((original ushr 24) == 0) continue
            val amount = (mask?.cover(x, y, width, height) ?: 255) * edit.strength / 25500f
            if (amount == 0f) continue
            val target = when {
                broad != null && fine != null -> {
                    val r = broad.channel(x, 1) - fine.channel(x, 1)
                    val g = broad.channel(x, 2) - fine.channel(x, 2)
                    val b = broad.channel(x, 3) - fine.channel(x, 3)
                    val contrast = maxOf(abs(r), abs(g), abs(b))
                    val protect = 1f / (1 + contrast * contrast / 1600f)
                    fun shifted(shift: Int, diff: Int) =
                        ((original shr shift and 255) + diff * protect).roundToInt().coerceIn(0, 255)
                    (original and -0x1000000) or (shifted(16, r) shl 16) or (shifted(8, g) shl 8) or shifted(0, b)
                }
                else -> checkNotNull(edit.cube).map(original)
            }
            val result = mixPixel(original, target, amount)
            if (original != result) { row[x] = result; changed = true }
        }
        bitmap.setPixels(row, 0, width, 0, y, width, 1)
    }
    return changed
}
